package com.xword.app.util

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.Base64
import android.widget.Toast
import com.xword.app.data.OnlineDictService
import com.xword.app.data.Prefs
import com.xword.app.data.TtsProtocol
import com.xword.app.data.TtsScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale

/**
 * Triple-engine English pronunciation player:
 * 1. Optional AI TTS (OpenAI /v1/audio/speech or Gemini native TTS) with local disk cache.
 *    Controlled by TtsScope (SENTENCE_ONLY recommended to save quota & eliminate robotic sentence voice).
 * 2. Default Youdao / Google Dictionary studio MP3 (instant for words & short phrases).
 * 3. Android system TextToSpeech fallback (offline & long sentences when AI TTS is disabled/unavailable).
 */
class WordAudioPlayer(context: Context) {

    private val appContext = context.applicationContext
    private val cacheDir = File(appContext.cacheDir, "audio_cache").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var mediaPlayer: MediaPlayer? = null
    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false

    init {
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
                }
            }
        } catch (_: Throwable) {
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

    private val cacheLock = Any()

    fun getCacheStats(): AudioCacheStats = synchronized(cacheLock) {
        val files = cacheDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }.orEmpty()
        AudioCacheStats(
            fileCount = files.size,
            totalBytes = files.sumOf { it.length() }
        )
    }

    fun clearCache(): Int = synchronized(cacheLock) {
        val files = cacheDir.listFiles().orEmpty()
        var deleted = 0
        for (f in files) {
            if (f.isFile && f.delete()) deleted++
        }
        deleted
    }

    fun enforceCacheLimit(maxMb: Int) {
        if (maxMb <= 0) return
        val maxBytes = maxMb.toLong() * 1024L * 1024L
        synchronized(cacheLock) {
            val files = cacheDir.listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".tmp") }
                ?.sortedBy { it.lastModified() }
                .orEmpty()
            var total = files.sumOf { it.length() }
            if (total <= maxBytes) return
            for (f in files) {
                if (total <= maxBytes) break
                val size = f.length()
                if (f.delete()) {
                    total -= size
                }
            }
        }
    }

    private fun touchCacheFile(file: File) {
        try {
            file.setLastModified(System.currentTimeMillis())
        } catch (_: Throwable) {
        }
    }

    fun speak(
        rawText: String,
        isSentence: Boolean,
        prefs: Prefs,
        onStart: (() -> Unit)? = null,
        onDone: (() -> Unit)? = null
    ) {
        val text = rawText.trim()
        if (text.isEmpty()) return

        mainHandler.post { onStart?.invoke() }

        val accentType = prefs.accentType
        val cacheLimitMb = prefs.audioCacheLimitMb
        val useAi = prefs.isAiTtsConfigured() && (prefs.aiTtsScope == TtsScope.ALL.id || isSentence)
        val ttsProtocol = TtsProtocol.fromId(prefs.aiTtsProtocol)
        val ttsBase = prefs.effectiveTtsBaseUrl()
        val ttsKey = prefs.effectiveTtsApiKey()
        val ttsModel = prefs.aiTtsModel
        val ttsVoice = prefs.aiTtsVoice

        scope.launch {
            if (useAi) {
                val aiFile = getOrSynthesizeAiAudio(
                    text = text,
                    protocol = ttsProtocol,
                    baseUrl = ttsBase,
                    apiKey = ttsKey,
                    model = ttsModel,
                    voice = ttsVoice,
                    cacheLimitMb = cacheLimitMb
                ).getOrNull()
                if (aiFile != null && aiFile.exists() && aiFile.length() > 400L) {
                    withContext(Dispatchers.Main) {
                        if (playFile(aiFile, onDone)) return@withContext
                        fallbackDefaultOrTts(text, accentType, cacheLimitMb, onDone)
                    }
                    return@launch
                }
            }

            // Default studio audio (Youdao / Google MP3)
            val cached = getOrDownloadDefaultAudio(text, accentType, cacheLimitMb)
            if (cached != null && cached.exists() && cached.length() > 400L) {
                withContext(Dispatchers.Main) {
                    val ok = playFile(cached, onDone)
                    if (!ok) {
                        fallbackTts(text, accentType, onDone)
                    }
                }
            } else {
                withContext(Dispatchers.Main) {
                    fallbackTts(text, accentType, onDone)
                }
            }
        }
    }

    private suspend fun fallbackDefaultOrTts(
        text: String,
        accentType: Int,
        cacheLimitMb: Int,
        onDone: (() -> Unit)?
    ) {
        val cached = withContext(Dispatchers.IO) { getOrDownloadDefaultAudio(text, accentType, cacheLimitMb) }
        if (cached != null && cached.exists() && cached.length() > 400L) {
            if (playFile(cached, onDone)) return
        }
        fallbackTts(text, accentType, onDone)
    }

    /**
     * Tests AI TTS directly without silently falling back so the user sees exact latency or HTTP errors.
     */
    suspend fun testAiTts(
        sampleText: String,
        protocol: TtsProtocol,
        baseUrl: String,
        apiKey: String,
        model: String,
        voice: String,
        cacheLimitMb: Int = 50
    ): Result<String> = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank() || apiKey.isBlank() || model.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("请先完整填写接口地址、API Key 和 TTS 模型名称"))
        }
        val start = System.currentTimeMillis()
        val fileRes = getOrSynthesizeAiAudio(sampleText.trim(), protocol, baseUrl, apiKey, model, voice, cacheLimitMb)
        val elapsed = System.currentTimeMillis() - start
        fileRes.fold(
            onSuccess = { file ->
                withContext(Dispatchers.Main) {
                    playFile(file, null)
                }
                Result.success("试听成功 · ${elapsed}ms（已缓存本地）")
            },
            onFailure = { err -> Result.failure(err) }
        )
    }

    private fun getOrSynthesizeAiAudio(
        text: String,
        protocol: TtsProtocol,
        baseUrl: String,
        apiKey: String,
        model: String,
        voice: String,
        cacheLimitMb: Int
    ): Result<File> {
        val keyHash = sha1("aitts_${protocol.id}_${model.trim()}_${voice.trim()}_$text")
        val cachedMp3 = File(cacheDir, "$keyHash.mp3")
        val cachedWav = File(cacheDir, "$keyHash.wav")
        if (cachedMp3.exists() && cachedMp3.length() > 400L) {
            touchCacheFile(cachedMp3)
            return Result.success(cachedMp3)
        }
        if (cachedWav.exists() && cachedWav.length() > 400L) {
            touchCacheFile(cachedWav)
            return Result.success(cachedWav)
        }

        val res = when (protocol) {
            TtsProtocol.OPENAI -> synthesizeOpenAiTts(text, baseUrl, apiKey, model, voice, cachedMp3)
            TtsProtocol.GEMINI -> synthesizeGeminiTts(text, baseUrl, apiKey, model, voice, keyHash)
        }
        if (res.isSuccess) {
            enforceCacheLimit(cacheLimitMb)
        }
        return res
    }

    private fun synthesizeOpenAiTts(
        text: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        voice: String,
        targetMp3: File
    ): Result<File> {
        var conn: HttpURLConnection? = null
        return try {
            val endpoint = "${OnlineDictService.normalizeOpenAiBase(baseUrl)}/audio/speech"
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 25000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
            }
            val payload = JSONObject().apply {
                put("model", model.trim())
                put("input", text)
                put("voice", voice.trim().ifBlank { "alloy" })
                put("response_format", "mp3")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = conn.errorStream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } }.orEmpty()
                return Result.failure(RuntimeException("OpenAI TTS 失败 ($code): ${errBody.take(140)}"))
            }
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size < 400) {
                return Result.failure(RuntimeException("AI TTS 返回音频过短"))
            }
            val tmp = File(cacheDir, "${targetMp3.name}.tmp")
            tmp.writeBytes(bytes)
            if (targetMp3.exists()) targetMp3.delete()
            tmp.renameTo(targetMp3)
            Result.success(targetMp3)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    private fun synthesizeGeminiTts(
        text: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        voice: String,
        keyHash: String
    ): Result<File> {
        var conn: HttpURLConnection? = null
        return try {
            val encodedModel = URLEncoder.encode(model.trim().removePrefix("models/"), "UTF-8")
            val endpoint = "${OnlineDictService.normalizeGeminiBase(baseUrl)}/models/$encodedModel:generateContent"
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 30000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-goog-api-key", apiKey.trim())
            }
            val genConfig = JSONObject().apply {
                put("responseModalities", JSONArray().put("AUDIO"))
                val cleanVoice = voice.trim()
                if (cleanVoice.isNotEmpty()) {
                    put("speechConfig", JSONObject().apply {
                        put("voiceConfig", JSONObject().apply {
                            put("prebuiltVoiceConfig", JSONObject().apply {
                                put("voiceName", cleanVoice)
                            })
                        })
                    })
                }
            }
            val payload = JSONObject().apply {
                put("contents", JSONArray().apply {
                    put(JSONObject().apply {
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply { put("text", text) })
                        })
                    })
                })
                put("generationConfig", genConfig)
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val respText = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } }.orEmpty()
            if (code !in 200..299) {
                return Result.failure(RuntimeException("Gemini TTS 失败 ($code): ${respText.take(140)}"))
            }

            val parts = JSONObject(respText)
                .optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
            var b64Data = ""
            var mimeType = ""
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val inline = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                    val d = inline.optString("data")
                    if (d.isNotEmpty()) {
                        b64Data = d
                        mimeType = inline.optString("mimeType")
                        break
                    }
                }
            }
            if (b64Data.isEmpty()) {
                return Result.failure(RuntimeException("Gemini TTS 未返回音频数据"))
            }

            val decoded = Base64.decode(b64Data, Base64.DEFAULT)
            val isRiff = decoded.size >= 4 &&
                decoded[0] == 'R'.code.toByte() &&
                decoded[1] == 'I'.code.toByte() &&
                decoded[2] == 'F'.code.toByte() &&
                decoded[3] == 'F'.code.toByte()
            val isMp3 = mimeType.contains("mpeg", ignoreCase = true) || mimeType.contains("mp3", ignoreCase = true)

            val outFile: File
            val finalBytes: ByteArray
            when {
                isRiff -> {
                    outFile = File(cacheDir, "$keyHash.wav")
                    finalBytes = decoded
                }
                isMp3 -> {
                    outFile = File(cacheDir, "$keyHash.mp3")
                    finalBytes = decoded
                }
                else -> {
                    val rateMatch = Regex("rate=(\\d+)").find(mimeType)
                    val sampleRate = rateMatch?.groupValues?.get(1)?.toIntOrNull() ?: 24000
                    outFile = File(cacheDir, "$keyHash.wav")
                    finalBytes = wrapPcmAsWav(decoded, sampleRate = sampleRate, channels = 1, bitsPerSample = 16)
                }
            }

            val tmp = File(cacheDir, "${outFile.name}.tmp")
            tmp.writeBytes(finalBytes)
            if (outFile.exists()) outFile.delete()
            tmp.renameTo(outFile)
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    private fun wrapPcmAsWav(
        pcmData: ByteArray,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + pcmData.size)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1.toShort()) // AudioFormat PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcmData.size)
        }.array()
        return header + pcmData
    }

    private fun getOrDownloadDefaultAudio(text: String, accentType: Int, cacheLimitMb: Int): File? {
        val key = sha1("${accentType}_${text.lowercase(Locale.ROOT)}")
        val target = File(cacheDir, "$key.mp3")
        if (target.exists() && target.length() > 400L) {
            touchCacheFile(target)
            return target
        }

        val encoded = URLEncoder.encode(text, "UTF-8")
        val urls = buildList {
            add("https://dict.youdao.com/dictvoice?audio=$encoded&type=$accentType")
            if (!text.contains(' ') && text.all { it.isLetter() || it == '-' }) {
                val w = text.lowercase(Locale.ROOT)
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
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Android) XWord/0.4")
                }
                if (conn.responseCode in 200..299) {
                    val bytes = conn.inputStream.use { it.readBytes() }
                    if (bytes.size > 400) {
                        val tmp = File(cacheDir, "$key.tmp")
                        tmp.writeBytes(bytes)
                        if (target.exists()) target.delete()
                        tmp.renameTo(target)
                        enforceCacheLimit(cacheLimitMb)
                        return target
                    }
                }
            } catch (_: Throwable) {
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    private fun playFile(file: File, onDone: (() -> Unit)?): Boolean {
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
                    onDone?.invoke()
                }
                setOnErrorListener { _, _, _ ->
                    stopMediaPlayer()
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
            false
        }
    }

    private fun fallbackTts(text: String, accentType: Int, onDone: (() -> Unit)?) {
        val engine = tts
        if (engine != null && ttsReady) {
            try {
                engine.language = if (accentType == 1) Locale.UK else Locale.US
            } catch (_: Throwable) {
            }
            val code = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "xword_${System.nanoTime()}")
            if (code == TextToSpeech.SUCCESS) {
                mainHandler.postDelayed({ onDone?.invoke() }, 900L)
                return
            }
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
        scope.cancel()
        mainHandler.post { stopMediaPlayer() }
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
