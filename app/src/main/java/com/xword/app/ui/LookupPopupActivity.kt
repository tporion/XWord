package com.xword.app.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import com.xword.app.XWordApp
import com.xword.app.data.DictEntry
import com.xword.app.data.LinkedWordBrief
import com.xword.app.data.OnlineDictService
import com.xword.app.ui.apple.AppleIcons
import com.xword.app.ui.apple.AppleTheme
import com.xword.app.ui.apple.AppleThemeRoot
import com.xword.app.ui.apple.SentenceSpeakPill
import com.xword.app.ui.apple.WordSpeakCircleButton
import com.xword.app.util.ComposeHighlightUtil
import com.xword.app.util.TextSanitizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private data class LookupRequest(
    val word: String,
    val context: String,
    val author: String,
    val captureSource: String,
    val requestId: Int
)

class LookupPopupActivity : ComponentActivity() {

    private val requestState = mutableStateOf<LookupRequest?>(null)
    private var nextReqId = 1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        parseIntent(intent)
        if (isFinishing) return

        setContent {
            AppleThemeRoot {
                val req = requestState.value
                if (req != null) {
                    AppleLookupPopupSheet(
                        request = req,
                        onSpeak = { text, isSentence -> XWordApp.instance.speakWord(text, isSentence = isSentence) },
                        onSwitchWordInSameContext = { nextWord ->
                            val validation = TextSanitizer.validateEnglishLookupQuery(nextWord)
                            if (!validation.isValid) {
                                Toast.makeText(
                                    this,
                                    validation.rejectReason?.userMessage ?: "未选中有效英文单词",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else if (!validation.cleanedWord.equals(req.word, ignoreCase = true)) {
                                requestState.value = LookupRequest(
                                    word = validation.cleanedWord,
                                    context = req.context,
                                    author = req.author,
                                    captureSource = "例句点词",
                                    requestId = nextReqId++
                                )
                            }
                        },
                        onOpenVocab = {
                            XWordApp.instance.stopAudio()
                            startActivity(Intent(this, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            })
                            finish()
                        },
                        onDismiss = {
                            XWordApp.instance.stopAudio()
                            finish()
                        }
                    )
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        XWordApp.instance.stopAudio()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseIntent(intent)
    }

    private fun parseIntent(intent: Intent) {
        val rawWord = when (intent.action) {
            Intent.ACTION_PROCESS_TEXT ->
                intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty()
            Intent.ACTION_SEND ->
                intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            else ->
                intent.getStringExtra("word").orEmpty()
        }

        val validation = TextSanitizer.validateEnglishLookupQuery(rawWord)
        if (!validation.isValid) {
            XWordApp.instance.stopAudio()
            requestState.value = null
            Toast.makeText(
                this,
                validation.rejectReason?.userMessage ?: "未选中有效英文单词",
                Toast.LENGTH_SHORT
            ).show()
            finish()
            return
        }
        val cleaned = validation.cleanedWord

        val rawContext = intent.getStringExtra("context").orEmpty()
        val cleanContext = if (rawContext.isNotBlank()) {
            TextSanitizer.extractFocusedEnglishSentence(
                fullText = rawContext,
                selectedWord = cleaned
            ).ifBlank { TextSanitizer.cleanSentence(rawContext) }
        } else {
            ""
        }

        val fallbackSource = when (intent.action) {
            Intent.ACTION_PROCESS_TEXT -> "系统 PROCESS_TEXT（无原句）"
            Intent.ACTION_SEND -> "系统分享"
            else -> intent.getStringExtra("capture_source").orEmpty()
        }

        requestState.value = LookupRequest(
            word = cleaned,
            context = cleanContext,
            author = intent.getStringExtra("author")?.trim().orEmpty(),
            captureSource = fallbackSource,
            requestId = nextReqId++
        )
    }
}

@Composable
private fun AppleLookupPopupSheet(
    request: LookupRequest,
    onSpeak: (text: String, isSentence: Boolean) -> Unit,
    onSwitchWordInSameContext: (String) -> Unit,
    onOpenVocab: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val app = XWordApp.instance
    val colors = AppleTheme.colors

    // Retain state across same-sentence word switches so the sheet NEVER flashes empty or jumps vertically
    var entry by remember { mutableStateOf<DictEntry?>(null) }
    var metaText by remember { mutableStateOf("查询中...") }
    var isSaved by remember { mutableStateOf(false) }
    var lookupCount by remember { mutableIntStateOf(0) }
    var linkedSiblings by remember { mutableStateOf<List<LinkedWordBrief>>(emptyList()) }
    var detectedPhrases by remember { mutableStateOf<List<String>>(emptyList()) }
    var aiNote by remember { mutableStateOf("") }
    var aiNoteIsValid by remember { mutableStateOf(false) }
    var aiLoading by remember { mutableStateOf(false) }
    var aiJob by remember { mutableStateOf<Job?>(null) }
    var savingToggle by remember(request.requestId) { mutableStateOf(false) }

    val defScrollState = rememberScrollState()
    val sentenceScrollState = rememberScrollState()

    fun triggerAiExplain(silentIfPresent: Boolean = false) {
        if (!app.prefs.isAiConfigured()) {
            if (!silentIfPresent) {
                Toast.makeText(context, "请先在「设置 → AI 服务」配置 API Key 和模型", Toast.LENGTH_LONG).show()
            }
            return
        }
        if (silentIfPresent && aiNoteIsValid && aiNote.isNotBlank()) return
        aiJob?.cancel()
        val targetWord = entry?.word?.takeIf { it.equals(request.word, ignoreCase = true) } ?: request.word
        val targetContext = request.context
        val targetReqId = request.requestId
        aiLoading = true
        aiNoteIsValid = false
        aiNote = "正在结合推文语境分析..."
        aiJob = scope.launch {
            val res = OnlineDictService.explainInContext(targetWord, targetContext, app.prefs)
            if (request.requestId != targetReqId) return@launch
            aiLoading = false
            res.onSuccess { text ->
                aiNote = text
                aiNoteIsValid = text.isNotBlank()
                if (isSaved && text.isNotBlank()) {
                    app.dbMutex.withLock {
                        withContext(Dispatchers.IO) {
                            app.vocabRepo.updateAiNote(targetWord, text)
                        }
                    }
                }
            }.onFailure { err ->
                aiNoteIsValid = false
                aiNote = err.message ?: "AI 请求失败"
            }
        }
    }

    // Silently prefetch sentence audio 250ms after popup opens so tapping "朗读例句" is instant
    LaunchedEffect(request.context) {
        if (request.context.isNotBlank()) {
            delay(250L)
            app.prefetchAudio(request.context, isSentence = true)
        }
    }

    LaunchedEffect(request.requestId) {
        aiJob?.cancel()
        aiLoading = false
        defScrollState.scrollTo(0)

        if (app.prefs.autoSpeakOnLookup) {
            onSpeak(request.word, false)
        }

        val (offline, phrases) = withContext(Dispatchers.IO) {
            val d = app.offlineDict.lookup(request.word)
            val p = if (request.context.isNotBlank()) {
                app.offlineDict.detectContextPhrases(request.context, request.word)
            } else {
                emptyList()
            }
            d to p
        }

        val resolved = if (offline != null) {
            offline
        } else {
            metaText = "离线未收录，正在联网查词..."
            OnlineDictService.lookupOnline(request.word) ?: DictEntry(
                word = request.word,
                translation = "未找到释义（可点击下方「AI 语境解析」结合推文解释）",
                source = "未收录"
            )
        }

        val canonicalWord = withContext(Dispatchers.IO) {
            app.offlineDict.normalizeWordCasing(request.word, resolved)
        }.ifBlank { request.word }
        val normalizedResolved = if (resolved.word.equals(canonicalWord, ignoreCase = true)) {
            resolved.copy(word = canonicalWord)
        } else {
            resolved
        }

        val (vocab, siblings) = app.dbMutex.withLock {
            withContext(Dispatchers.IO) {
                val v = if (app.prefs.autoSaveOnLookup) {
                    app.vocabRepo.upsertLookup(
                        word = canonicalWord,
                        phonetic = normalizedResolved.phonetic,
                        translation = normalizedResolved.translation,
                        tags = normalizedResolved.tags.joinToString(" "),
                        contextSentence = request.context,
                        author = request.author
                    )
                } else {
                    app.vocabRepo.findByWord(canonicalWord)
                }
                val sib = if (request.context.isNotBlank()) {
                    app.vocabRepo.getLinkedWordsForSentenceText(request.context)
                } else {
                    emptyList()
                }
                v to sib
            }
        }

        // Apply all state updates atomically in one composition pass (zero flicker!)
        entry = normalizedResolved
        detectedPhrases = phrases
        linkedSiblings = siblings
        if (vocab != null) {
            isSaved = true
            lookupCount = vocab.lookupCount
            metaText = "${resolved.source} · 第 ${vocab.lookupCount} 次查询"
            aiNote = vocab.aiNote
            aiNoteIsValid = vocab.aiNote.isNotBlank()
        } else {
            isSaved = false
            lookupCount = 0
            metaText = resolved.source
            aiNote = ""
            aiNoteIsValid = false
        }

        if (app.prefs.aiAutoExplain && app.prefs.isAiConfigured() && request.context.isNotBlank()) {
            triggerAiExplain(silentIfPresent = true)
        }
    }

    val density = LocalDensity.current
    val backProgress = remember { Animatable(0f) }
    val maxSheetDropPx = with(density) { 120.dp.toPx() }

    PredictiveBackHandler(enabled = true) { backEvents ->
        try {
            backEvents.collect { event ->
                backProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            backProgress.animateTo(1f, tween(130))
            onDismiss()
        } catch (ce: CancellationException) {
            scope.launch {
                backProgress.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 420f))
            }
            throw ce
        }
    }

    val bp = backProgress.value.coerceIn(0f, 1f)
    val hasContext = request.context.isNotBlank()

    // Lock the definition zone height when a sentence is shown so tapping different words inside
    // the sentence NEVER shifts the sentence box vertically under the user's finger!
    val lockedDefZoneHeight by animateDpAsState(
        targetValue = if (aiNote.isNotBlank()) 218.dp else 156.dp,
        animationSpec = tween(180),
        label = "popup_def_height"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val scale = 1f - 0.045f * bp
                    scaleX = scale
                    scaleY = scale
                    translationY = maxSheetDropPx * bp
                    alpha = (1f - 0.35f * bp).coerceIn(0f, 1f)
                }
                .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                .background(colors.elevatedCard)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(Capsule())
                    .background(colors.tertiaryLabel.copy(alpha = 0.45f))
            )

            Spacer(Modifier.height(14.dp))

            // Word Header Row (Fixed height regardless of word definition)
            val displayWord = entry?.word?.takeIf { it.equals(request.word, ignoreCase = true) } ?: request.word
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicText(
                    text = displayWord,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = colors.label,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp
                    ),
                    modifier = Modifier.weight(1f)
                )

                Spacer(Modifier.width(8.dp))

                WordSpeakCircleButton(
                    word = displayWord,
                    size = 38.dp,
                    iconSize = 19.dp,
                    onClick = { onSpeak(displayWord, false) }
                )

                Spacer(Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .clip(Capsule())
                        .background(
                            if (isSaved) colors.green.copy(alpha = 0.15f)
                            else colors.accent.copy(alpha = 0.14f)
                        )
                        .clickable(enabled = !savingToggle) {
                            val targetReqId = request.requestId
                            val targetWord = displayWord
                            val targetContext = request.context
                            val targetAuthor = request.author
                            val targetEntry = entry
                            val wasSaved = isSaved
                            val noteToSave = if (!aiLoading && aiNoteIsValid && aiNote.isNotBlank()) aiNote else ""
                            savingToggle = true
                            scope.launch {
                                try {
                                    if (wasSaved) {
                                        app.dbMutex.withLock {
                                            withContext(Dispatchers.IO) {
                                                app.vocabRepo.deleteByWord(targetWord)
                                            }
                                        }
                                        if (request.requestId == targetReqId) {
                                            isSaved = false
                                            linkedSiblings = linkedSiblings.filterNot {
                                                it.word.equals(targetWord, ignoreCase = true)
                                            }
                                            Toast.makeText(context, "已从词本移除", Toast.LENGTH_SHORT).show()
                                        }
                                    } else {
                                        val e = targetEntry ?: DictEntry(word = targetWord)
                                        val saveWord = e.word.ifBlank { targetWord }
                                        val (saved, sib) = app.dbMutex.withLock {
                                            withContext(Dispatchers.IO) {
                                                val s = app.vocabRepo.upsertLookup(
                                                    word = saveWord,
                                                    phonetic = e.phonetic,
                                                    translation = e.translation,
                                                    tags = e.tags.joinToString(" "),
                                                    contextSentence = targetContext,
                                                    author = targetAuthor,
                                                    aiNote = noteToSave
                                                )
                                                val linked = if (targetContext.isNotBlank()) {
                                                    app.vocabRepo.getLinkedWordsForSentenceText(targetContext)
                                                } else emptyList()
                                                s to linked
                                            }
                                        }
                                        if (request.requestId == targetReqId) {
                                            isSaved = true
                                            lookupCount = saved.lookupCount
                                            linkedSiblings = sib
                                            Toast.makeText(context, "已保存到词本", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                } finally {
                                    if (request.requestId == targetReqId) {
                                        savingToggle = false
                                    }
                                }
                            }
                        }
                        .padding(horizontal = 13.dp, vertical = 7.dp)
                ) {
                    BasicText(
                        text = if (isSaved) "已收录" else "+ 收录",
                        style = TextStyle(
                            color = if (isSaved) colors.green else colors.accent,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    )
                }
            }

            // Phonetic + Meta Line (Fixed single line)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val phonetic = entry?.phonetic.orEmpty()
                if (phonetic.isNotBlank()) {
                    BasicText(
                        text = "/$phonetic/",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    )
                    Spacer(Modifier.width(10.dp))
                }
                BasicText(
                    text = metaText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp)
                )
            }

            Spacer(Modifier.height(10.dp))

            // Zone 1: Scrollable Definition / Tags / Phrases / AI Note (Locked height when sentence present)
            val defZoneModifier = if (hasContext) {
                Modifier
                    .fillMaxWidth()
                    .height(lockedDefZoneHeight)
                    .verticalScroll(defScrollState)
            } else {
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 110.dp, max = 320.dp)
                    .animateContentSize()
                    .verticalScroll(defScrollState)
            }

            Column(
                modifier = defZoneModifier,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val tags = entry?.tags.orEmpty()
                if (tags.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        tags.forEach { tag ->
                            val isXHot = tag == "X高频"
                            Box(
                                modifier = Modifier
                                    .clip(Capsule())
                                    .background(if (isXHot) colors.accent.copy(alpha = 0.14f) else colors.secondaryFill)
                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                            ) {
                                BasicText(
                                    text = tag,
                                    style = TextStyle(
                                        color = if (isXHot) colors.accent else colors.secondaryLabel,
                                        fontSize = 11.sp,
                                        fontWeight = if (isXHot) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                )
                            }
                        }
                    }
                }

                // Smart contextual phrase suggestions (e.g., selected "go" in "go out" -> one-tap switch)
                if (detectedPhrases.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = "识别短语",
                            style = TextStyle(
                                color = colors.secondaryLabel,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        )
                        detectedPhrases.forEach { phrase ->
                            Box(
                                modifier = Modifier
                                    .clip(Capsule())
                                    .background(colors.accent.copy(alpha = 0.12f))
                                    .clickable {
                                        if (savingToggle) return@clickable
                                        val targetWord = displayWord
                                        val targetReqId = request.requestId
                                        if (isSaved && lookupCount <= 1 && !targetWord.contains(' ')) {
                                            savingToggle = true
                                            scope.launch {
                                                try {
                                                    app.dbMutex.withLock {
                                                        withContext(Dispatchers.IO) {
                                                            app.vocabRepo.deleteByWord(targetWord)
                                                        }
                                                    }
                                                    if (request.requestId == targetReqId) {
                                                        onSwitchWordInSameContext(phrase)
                                                    }
                                                } finally {
                                                    if (request.requestId == targetReqId) {
                                                        savingToggle = false
                                                    }
                                                }
                                            }
                                        } else {
                                            onSwitchWordInSameContext(phrase)
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                BasicText(
                                    text = "切换查「$phrase」",
                                    style = TextStyle(
                                        color = colors.accent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                )
                            }
                        }
                    }
                }

                val translation = entry?.translation.orEmpty()
                if (translation.isNotBlank()) {
                    BasicText(
                        text = translation,
                        style = TextStyle(color = colors.label, fontSize = 15.5.sp, lineHeight = 22.5.sp)
                    )
                }

                val engDef = entry?.definition.orEmpty()
                if (engDef.isNotBlank()) {
                    BasicText(
                        text = engDef,
                        style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp, lineHeight = 19.sp)
                    )
                }

                if (aiNote.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedRectangle(14.dp))
                            .background(colors.aiTint)
                            .padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                imageVector = AppleIcons.Sparkles,
                                contentDescription = null,
                                colorFilter = ColorFilter.tint(colors.indigo),
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            BasicText(
                                text = "AI 语境解析",
                                style = TextStyle(color = colors.indigo, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        BasicText(
                            text = aiNote,
                            style = TextStyle(color = colors.label, fontSize = 13.5.sp, lineHeight = 20.sp)
                        )
                    }
                }
            }

            // Zone 2: Pinned Tap-Any-Word Example Sentence Card (NEVER jumps when switching words!)
            if (hasContext) {
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedRectangle(18.dp))
                        .background(colors.contextTint)
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = "例句",
                            style = TextStyle(color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        )
                        Spacer(Modifier.width(6.dp))
                        BasicText(
                            text = "· 轻点句中任意词即查",
                            style = TextStyle(color = colors.tertiaryLabel, fontSize = 11.sp),
                            modifier = Modifier.weight(1f)
                        )
                        SentenceSpeakPill(
                            text = request.context,
                            idleLabel = "朗读例句",
                            onClick = { onSpeak(request.context, true) }
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    var textLayoutResult by remember(request.context) { mutableStateOf<TextLayoutResult?>(null) }
                    val annotatedSentence = remember(request.context, request.word, linkedSiblings, colors) {
                        ComposeHighlightUtil.highlightPrimaryAndSiblings(
                            sentence = request.context,
                            primaryWord = request.word,
                            siblingWords = linkedSiblings.map { it.word },
                            primaryColor = colors.accent,
                            primaryBg = colors.accent.copy(alpha = 0.16f),
                            siblingColor = colors.orange,
                            siblingBg = colors.orange.copy(alpha = 0.14f)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 185.dp)
                            .verticalScroll(sentenceScrollState)
                    ) {
                        BasicText(
                            text = annotatedSentence,
                            style = TextStyle(color = colors.label, fontSize = 14.5.sp, lineHeight = 22.5.sp),
                            onTextLayout = { textLayoutResult = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(request.context) {
                                    detectTapGestures { tapOffset ->
                                        val layout = textLayoutResult ?: return@detectTapGestures
                                        val charIndex = layout.getOffsetForPosition(tapOffset)
                                        val tappedWord = ComposeHighlightUtil.extractWordAtOffset(
                                            request.context,
                                            charIndex
                                        )
                                        if (tappedWord != null) {
                                            onSwitchWordInSameContext(tappedWord)
                                        }
                                    }
                                }
                        )
                    }
                }
            }

            if (app.prefs.debugCaptureBanner && request.captureSource.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                BasicText(
                    text = "抓取诊断：${request.captureSource}",
                    style = TextStyle(color = colors.tertiaryLabel, fontSize = 11.sp),
                    modifier = Modifier
                        .clip(RoundedRectangle(8.dp))
                        .background(colors.secondaryFill)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(Capsule())
                        .background(colors.indigo.copy(alpha = 0.13f))
                        .clickable(enabled = !aiLoading) { triggerAiExplain(silentIfPresent = false) }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    BasicText(
                        text = if (aiLoading) "分析中..." else "AI 语境解析",
                        style = TextStyle(color = colors.indigo, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(Capsule())
                        .background(colors.secondaryFill)
                        .clickable(onClick = onOpenVocab)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    BasicText(
                        text = "词本",
                        style = TextStyle(color = colors.label, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    )
                }

                Spacer(Modifier.weight(1f))

                Box(
                    modifier = Modifier
                        .clip(Capsule())
                        .background(colors.accent)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    BasicText(
                        text = "继续刷 X",
                        style = TextStyle(color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
