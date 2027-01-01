package com.xword.app.util

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import com.xword.app.data.NeuralVoice
import com.xword.app.data.Prefs
import com.xword.app.data.TtsScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Commercial-grade, zero-config triple-tier English pronunciation player:
 * 1. Free Microsoft Edge Neural TTS (natural human-like US/UK voices, unified across words & sentences).
 * 2. Youdao / Google Dictionary studio MP3 (fast fallback for words/short phrases).
 * 3. Android system TextToSpeech (offline fallback with real UtteranceProgressListener).
 *
 * Reliability guarantees:
 * - Single-flight playback: rapid taps never queue duplicate synthesis jobs or overlap audio.
 * - Toggle-to-stop: tapping the same currently loading/playing button stops it immediately.
 * - Per-key in-flight network deduplication: silent prefetch and active user taps share one request.
 * - Atomic temp-file writes with cacheLock and strict LRU disk cap enforcement.
 * - Automatic emoji/URL/symbol speech sanitization so TTS never reads pictograph names aloud.
 */
class WordAudioPlayer(context: Context) {

    enum class PlaybackPhase {
        IDLE,
        LOADING,
        PLAYING
    }

    data class AudioPlaybackState(
        val phase: PlaybackPhase = PlaybackPhase.IDLE,
        val activeKey: String = ""
    ) {
        fun isLoadingKey(rawText: String): Boolean =
            phase == PlaybackPhase.LOADING && activeKey.isNotEmpty() && activeKey == normalizeKey(rawText)

        fun isPlayingKey(rawText: String): Boolean =
            phase == PlaybackPhase.PLAYING && activeKey.isNotEmpty() && activeKey == normalizeKey(rawText)

        fun isActiveKey(rawText: String): Boolean =
            phase != PlaybackPhase.IDLE && activeKey.isNotEmpty() && activeKey == normalizeKey(rawText)

        companion object {
            fun normalizeKey(rawText: String): String = rawText.trim()
        }
    }

    data class AudioCacheStats(
        val fileCount: Int,
        val totalBytes: Long
    ) {
        fun formattedSize(): String = when {
            totalBytes < 1024L -> "$totalBytes B"
            totalBytes < 1024L * 1024L -> "%.1f KB".format(totalBytes / 1024.0)
            else -> "%.1f MB".format(totalBytes / (1024.0 * 1024.0))
        }
    }

    private val appContext = context.applicationContext
    private val cacheDir = File(appContext.cacheDir, "audio_cache").apply { mkdirs() }
    private val cacheLock = Any()
    private var cacheStatsLoaded = false
    private var cachedFileCount = 0
    private var cachedTotalBytes = 0L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _playbackState = MutableStateFlow(AudioPlaybackState())
    val playbackState: StateFlow<AudioPlaybackState> = _playbackState.asStateFlow()

    private val activeToken = AtomicLong(0L)
    @Volatile
    private var currentSpeakJob: Job? = null
    @Volatile
    private var currentPrefetchJob: Job? = null

    /** Deduplicates concurrent synthesis requests (e.g., prefetch + immediate user click). */
    private val inFlightNeural = ConcurrentHashMap<String, Deferred<Result<File>>>()

    private var mediaPlayer: MediaPlayer? = null
    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false
    @Volatile
    private var activeTtsUtteranceId: String? = null
    @Volatile
    private var activeTtsOnDone: (() -> Unit)? = null

    init {
        cleanupStaleTmpFiles()
        try {
            tts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val engine = tts ?: return@TextToSpeech
                    val locales = listOf(Locale.US, Locale.UK, Locale.ENGLISH)
                    for (loc in locales) {
                        val res = engine.setLanguage(loc)
                        if (res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED) {
                            ttsReady = true
                            break
                        }
                    }
                    if (!ttsReady) {
                        ttsReady = true
                    }
                    try {
                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) = Unit
                            override fun onDone(utteranceId: String?) {
                                handleTtsFinished(utteranceId)
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                handleTtsFinished(utteranceId)
                            }

                            override fun onError(utteranceId: String?, errorCode: Int) {
                                handleTtsFinished(utteranceId)
                            }
                        })
                    } catch (_: Throwable) {
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun handleTtsFinished(utteranceId: String?) {
        if (utteranceId == null || utteranceId != activeTtsUtteranceId) return
        val doneCb = activeTtsOnDone
        activeTtsUtteranceId = null
        activeTtsOnDone = null
        mainHandler.post {
            _playbackState.value = AudioPlaybackState()
            doneCb?.invoke()
        }
    }

    private fun cleanupStaleTmpFiles() {
        scope.launch {
            synchronized(cacheLock) {
                cacheDir.listFiles()
                    ?.filter { it.isFile && it.name.endsWith(".tmp") }
                    ?.forEach { it.delete() }
            }
        }
    }

    private fun ensureCacheStatsLoadedLocked() {
        if (cacheStatsLoaded) return
        val files = cacheDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }.orEmpty()
        cachedFileCount = files.size
        cachedTotalBytes = files.sumOf { it.length() }
        cacheStatsLoaded = true
    }

    fun getCacheStats(): AudioCacheStats = synchronized(cacheLock) {
        ensureCacheStatsLoadedLocked()
        AudioCacheStats(
            fileCount = cachedFileCount,
            totalBytes = cachedTotalBytes
        )
    }

    fun clearCache(): Int = synchronized(cacheLock) {
        val files = cacheDir.listFiles().orEmpty()
        var deleted = 0
        for (f in files) {
            if (f.isFile && f.delete()) deleted++
        }
        cachedFileCount = 0
        cachedTotalBytes = 0L
        cacheStatsLoaded = true
        deleted
    }

    fun enforceCacheLimit(maxMb: Int) {
        if (maxMb <= 0) return
        val maxBytes = maxMb.toLong() * 1024L * 1024L
        synchronized(cacheLock) {
            ensureCacheStatsLoadedLocked()
            if (cachedTotalBytes <= maxBytes) return
            val files = cacheDir.listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".tmp") }
                ?.sortedBy { it.lastModified() }
                .orEmpty()
            var total = files.sumOf { it.length() }
            var count = files.size
            for (f in files) {
                if (total <= maxBytes) break
                val size = f.length()
                if (f.delete()) {
                    total -= size
                    count = (count - 1).coerceAtLeast(0)
                }
            }
            cachedFileCount = count
            cachedTotalBytes = total.coerceAtLeast(0L)
        }
    }

    private fun deleteCorruptFile(file: File) {
        synchronized(cacheLock) {
            if (file.exists()) {
                val size = file.length()
                if (file.delete() && cacheStatsLoaded) {
                    cachedFileCount = (cachedFileCount - 1).coerceAtLeast(0)
                    cachedTotalBytes = (cachedTotalBytes - size).coerceAtLeast(0L)
                }
            }
        }
    }

    private fun touchCacheFile(file: File) {
        try {
            val now = System.currentTimeMillis()
            if (now - file.lastModified() >= 6L * 3600L * 1000L) {
                file.setLastModified(now)
            }
        } catch (_: Throwable) {
        }
    }

    /**
     * Immediately stops any active synthesis wait, MediaPlayer, or system TTS playback
     * and resets global playback state to IDLE.
     */
    fun stop() {
        activeToken.incrementAndGet()
        currentSpeakJob?.cancel()
        currentSpeakJob = null
        activeTtsUtteranceId = null
        activeTtsOnDone = null
        _playbackState.value = AudioPlaybackState()
        mainHandler.post {
            stopMediaPlayer()
            try {
                tts?.stop()
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Speaks [rawText] (word or sentence).
     * - If the exact same [rawText] is already loading or playing (and [toggleIfActive] is true),
     *   stops playback immediately instead of stacking duplicate requests.
     * - Automatically cancels any prior in-flight playback job before starting the new one.
     */
    fun speak(
        rawText: String,
        isSentence: Boolean,
        prefs: Prefs,
        toggleIfActive: Boolean = true,
        onStart: (() -> Unit)? = null,
        onDone: (() -> Unit)? = null
    ) {
        val uiKey = AudioPlaybackState.normalizeKey(rawText)
        if (uiKey.isEmpty()) return

        // Toggle-to-stop when user taps the currently loading/playing button again
        val current = _playbackState.value
        if (toggleIfActive && current.phase != PlaybackPhase.IDLE && current.activeKey == uiKey) {
            stop()
            return
        }

        val spokenText = TextSanitizer.cleanForSpeech(rawText)
        if (spokenText.isEmpty()) {
            mainHandler.post {
                Toast.makeText(appContext, "没有可朗读的英文内容", Toast.LENGTH_SHORT).show()
            }
            return
        }

        // Cancel any previous playback immediately (single-flight guarantee)
        val token = activeToken.incrementAndGet()
        currentSpeakJob?.cancel()
        activeTtsUtteranceId = null
        activeTtsOnDone = null
        mainHandler.post {
            stopMediaPlayer()
            try {
                tts?.stop()
            } catch (_: Throwable) {
            }
            onStart?.invoke()
        }

        _playbackState.value = AudioPlaybackState(PlaybackPhase.LOADING, uiKey)

        val voice = NeuralVoice.fromShortName(prefs.neuralVoice)
        val accentType = if (prefs.neuralTtsEnabled) voice.accentType else prefs.accentType
        val cacheLimitMb = prefs.audioCacheLimitMb
        val useNeural = prefs.neuralTtsEnabled && (prefs.neuralTtsScope == TtsScope.ALL.id || isSentence)

        currentSpeakJob = scope.launch {
            try {
                // Tier 1: Free Microsoft Edge Neural TTS (with in-flight deduplication)
                if (useNeural) {
                    val neuralFile = getOrSynthesizeNeuralAudio(spokenText, voice.shortName, cacheLimitMb).getOrNull()
                    if (!isActive || activeToken.get() != token) return@launch
                    if (neuralFile != null && neuralFile.exists() && neuralFile.length() > 400L) {
                        withContext(Dispatchers.Main) {
                            if (activeToken.get() != token) return@withContext
                            _playbackState.value = AudioPlaybackState(PlaybackPhase.PLAYING, uiKey)
                            if (playFile(neuralFile, token, onDone)) return@withContext
                            fallbackDefaultOrTts(spokenText, accentType, cacheLimitMb, token, uiKey, onDone)
                        }
                        return@launch
                    }
                }

                // Tier 2: Dictionary studio MP3 (words & short phrases)
                if (!isSentence) {
                    val cached = getOrDownloadDefaultAudio(spokenText, accentType, cacheLimitMb)
                    if (!isActive || activeToken.get() != token) return@launch
                    if (cached != null && cached.exists() && cached.length() > 400L) {
                        withContext(Dispatchers.Main) {
                            if (activeToken.get() != token) return@withContext
                            _playbackState.value = AudioPlaybackState(PlaybackPhase.PLAYING, uiKey)
                            if (playFile(cached, token, onDone)) return@withContext
                            fallbackTts(spokenText, accentType, token, uiKey, onDone)
                        }
                        return@launch
                    }
                }

                // Tier 3: System offline TTS fallback
                if (!isActive || activeToken.get() != token) return@launch
                withContext(Dispatchers.Main) {
                    if (activeToken.get() != token) return@withContext
                    fallbackTts(spokenText, accentType, token, uiKey, onDone)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (activeToken.get() == token) {
                    withContext(Dispatchers.Main) {
                        if (activeToken.get() == token) {
                            _playbackState.value = AudioPlaybackState()
                            onDone?.invoke()
                        }
                    }
                }
            }
        }
    }

    /**
     * Silently warms the local disk cache for [rawText] in the background (single-slot, cancellable).
     * Never plays audio, never shows errors, and shares the same in-flight Deferred if the user
     * taps "朗读" before prefetch finishes.
     */
    fun prefetch(rawText: String, isSentence: Boolean, prefs: Prefs) {
        if (!prefs.neuralTtsEnabled) return
        if (!isSentence && prefs.neuralTtsScope != TtsScope.ALL.id) return

        val spokenText = TextSanitizer.cleanForSpeech(rawText)
        if (spokenText.isEmpty()) return

        val voice = NeuralVoice.fromShortName(prefs.neuralVoice)
        val cacheLimitMb = prefs.audioCacheLimitMb
        val keyHash = neuralCacheKey(voice.shortName, spokenText)
        val target = File(cacheDir, "$keyHash.mp3")
        if (target.exists() && target.length() > 400L) return
        if (inFlightNeural.size >= 2) return

        currentPrefetchJob?.cancel()
        currentPrefetchJob = scope.launch {
            try {
                getOrSynthesizeNeuralAudio(spokenText, voice.shortName, cacheLimitMb)
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Previews a specific built-in neural voice directly (used in PronunciationSubPage).
     */
    suspend fun previewNeuralVoice(
        sampleText: String,
        voice: NeuralVoice,
        cacheLimitMb: Int = 50
    ): Result<String> = withContext(Dispatchers.IO) {
        val spoken = TextSanitizer.cleanForSpeech(sampleText)
        if (spoken.isEmpty()) return@withContext Result.failure(IllegalArgumentException("试听文本为空"))

        val token = activeToken.incrementAndGet()
        currentSpeakJob?.cancel()
        val start = System.currentTimeMillis()
        val fileRes = getOrSynthesizeNeuralAudio(spoken, voice.shortName, cacheLimitMb)
        val elapsed = System.currentTimeMillis() - start
        fileRes.fold(
            onSuccess = { file ->
                if (activeToken.get() == token) {
                    withContext(Dispatchers.Main) {
                        if (activeToken.get() == token) {
                            _playbackState.value = AudioPlaybackState(PlaybackPhase.PLAYING, sampleText.trim())
                            playFile(file, token, null)
                        }
                    }
                }
                Result.success("播放成功 · ${voice.shortBadge}（${elapsed}ms，已缓存）")
            },
            onFailure = { err ->
                Result.failure(RuntimeException("在线神经语音连接失败：${err.message ?: "请检查网络"}"))
            }
        )
    }

    private suspend fun fallbackDefaultOrTts(
        spokenText: String,
        accentType: Int,
        cacheLimitMb: Int,
        token: Long,
        uiKey: String,
        onDone: (() -> Unit)?
    ) {
        val cached = withContext(Dispatchers.IO) { getOrDownloadDefaultAudio(spokenText, accentType, cacheLimitMb) }
        if (activeToken.get() != token) return
        if (cached != null && cached.exists() && cached.length() > 400L) {
            _playbackState.value = AudioPlaybackState(PlaybackPhase.PLAYING, uiKey)
            if (playFile(cached, token, onDone)) return
        }
        fallbackTts(spokenText, accentType, token, uiKey, onDone)
    }

    private fun neuralCacheKey(voiceShortName: String, spokenText: String): String =
        sha1("edge_${voiceShortName}_$spokenText")

    private suspend fun getOrSynthesizeNeuralAudio(
        spokenText: String,
        voiceShortName: String,
        cacheLimitMb: Int
    ): Result<File> {
        val keyHash = neuralCacheKey(voiceShortName, spokenText)
        val target = File(cacheDir, "$keyHash.mp3")
        synchronized(cacheLock) {
            if (target.exists() && target.length() > 400L) {
                touchCacheFile(target)
                return Result.success(target)
            }
        }

        // Deduplicate concurrent requests for the exact same (voice, text) key
        val existing = inFlightNeural[keyHash]
        if (existing != null && existing.isActive) {
            return existing.await()
        }

        lateinit var deferred: Deferred<Result<File>>
        deferred = scope.async(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                val mp3Res = EdgeNeuralTtsClient.synthesizeMp3(spokenText, voiceShortName)
                mp3Res.mapCatching { bytes ->
                    writeCacheAtomically(keyHash, bytes, cacheLimitMb)
                }
            } finally {
                inFlightNeural.remove(keyHash, deferred)
            }
        }
        val raced = inFlightNeural.putIfAbsent(keyHash, deferred)
        val activeDeferred = if (raced != null && raced.isActive) {
            deferred.cancel()
            raced
        } else {
            if (raced != null) {
                // Previous entry already completed/cancelled; atomically swap in ours
                inFlightNeural.replace(keyHash, raced, deferred)
            }
            deferred.start()
            deferred
        }
        return activeDeferred.await()
    }

    private fun writeCacheAtomically(keyHash: String, bytes: ByteArray, cacheLimitMb: Int): File {
        val tmp = File(cacheDir, "$keyHash.${System.nanoTime()}.tmp")
        val target = File(cacheDir, "$keyHash.mp3")
        var needsEvict = false
        try {
            tmp.writeBytes(bytes)
            synchronized(cacheLock) {
                val existed = target.exists()
                val oldSize = if (existed) target.length() else 0L
                if (existed) target.delete()
                if (!tmp.renameTo(target)) {
                    target.writeBytes(bytes)
                    tmp.delete()
                }
                if (cacheStatsLoaded) {
                    cachedTotalBytes = (cachedTotalBytes - oldSize + bytes.size.toLong()).coerceAtLeast(0L)
                    if (!existed) cachedFileCount++
                }
                needsEvict = cacheLimitMb > 0 &&
                    (!cacheStatsLoaded || cachedTotalBytes > cacheLimitMb.toLong() * 1024L * 1024L)
            }
            if (needsEvict) {
                enforceCacheLimit(cacheLimitMb)
            }
            return target
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }

    private fun getOrDownloadDefaultAudio(spokenText: String, accentType: Int, cacheLimitMb: Int): File? {
        val key = sha1("${accentType}_${spokenText.lowercase(Locale.ROOT)}")
        val target = File(cacheDir, "$key.mp3")
        synchronized(cacheLock) {
            if (target.exists() && target.length() > 400L) {
                touchCacheFile(target)
                return target
            }
        }

        val encoded = URLEncoder.encode(spokenText, "UTF-8")
        val urls = buildList {
            add("https://dict.youdao.com/dictvoice?audio=$encoded&type=$accentType")
            if (!spokenText.contains(' ') && spokenText.all { it.isLetter() || it == '-' }) {
                val w = spokenText.lowercase(Locale.ROOT)
                val suffix = if (accentType == 1) "gb" else "us"
                add("https://ssl.gstatic.com/dictionary/static/sounds/20200429/${w}--_${suffix}_1.mp3")
            }
        }

        for (urlStr in urls) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 4000
                    readTimeout = 5000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Android) XWord/0.5")
                }
                if (conn.responseCode in 200..299) {
                    val bytes = conn.inputStream.use { readBoundedBytes(it, maxBytes = 2 * 1024 * 1024) }
                    if (bytes != null && bytes.size > 400) {
                        return writeCacheAtomically(key, bytes, cacheLimitMb)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    private fun readBoundedBytes(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun playFile(file: File, token: Long, onDone: (() -> Unit)?): Boolean {
        return try {
            stopMediaPlayer()
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    stopMediaPlayer()
                    if (activeToken.get() == token) {
                        _playbackState.value = AudioPlaybackState()
                    }
                    onDone?.invoke()
                }
                setOnErrorListener { _, _, _ ->
                    stopMediaPlayer()
                    deleteCorruptFile(file)
                    if (activeToken.get() == token) {
                        _playbackState.value = AudioPlaybackState()
                    }
                    onDone?.invoke()
                    true
                }
                prepare()
                start()
            }
            mediaPlayer = mp
            true
        } catch (_: Throwable) {
            stopMediaPlayer()
            deleteCorruptFile(file)
            false
        }
    }

    private fun fallbackTts(
        spokenText: String,
        accentType: Int,
        token: Long,
        uiKey: String,
        onDone: (() -> Unit)?
    ) {
        val engine = tts
        if (engine != null && ttsReady) {
            try {
                engine.language = if (accentType == 1) Locale.UK else Locale.US
            } catch (_: Throwable) {
            }
            val uttId = "xword_${token}_${System.nanoTime()}"
            activeTtsUtteranceId = uttId
            activeTtsOnDone = onDone
            _playbackState.value = AudioPlaybackState(PlaybackPhase.PLAYING, uiKey)
            val code = engine.speak(spokenText, TextToSpeech.QUEUE_FLUSH, null, uttId)
            if (code == TextToSpeech.SUCCESS) {
                return
            }
            activeTtsUtteranceId = null
            activeTtsOnDone = null
        }
        if (activeToken.get() == token) {
            _playbackState.value = AudioPlaybackState()
        }
        onDone?.invoke()
        Toast.makeText(appContext, "发音失败：请检查网络连接或安装系统英语语音包", Toast.LENGTH_SHORT).show()
    }

    private fun stopMediaPlayer() {
        try {
            mediaPlayer?.apply {
                if (isPlaying) stop()
                reset()
                release()
            }
        } catch (_: Throwable) {
        }
        mediaPlayer = null
    }

    fun shutdown() {
        stop()
        currentPrefetchJob?.cancel()
        scope.cancel()
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Throwable) {
        }
        tts = null
    }

    private fun sha1(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
