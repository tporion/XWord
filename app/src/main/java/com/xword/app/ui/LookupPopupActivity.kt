package com.xword.app.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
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
import com.xword.app.util.ComposeHighlightUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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

        setContent {
            AppleThemeRoot {
                val req = requestState.value
                if (req != null) {
                    AppleLookupPopupSheet(
                        request = req,
                        onSpeak = { text, isSentence -> XWordApp.instance.speakWord(text, isSentence = isSentence) },
                        onSwitchWordInSameContext = { nextWord ->
                            requestState.value = LookupRequest(
                                word = nextWord,
                                context = req.context,
                                author = req.author,
                                captureSource = "同句速查",
                                requestId = nextReqId++
                            )
                        },
                        onOpenVocab = {
                            startActivity(Intent(this, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            })
                            finish()
                        },
                        onDismiss = { finish() }
                    )
                }
            }
        }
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

        val cleaned = XWordApp.instance.offlineDict.cleanQuery(rawWord)
        if (cleaned.isEmpty()) {
            Toast.makeText(this, "未选中有效单词", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val fallbackSource = when (intent.action) {
            Intent.ACTION_PROCESS_TEXT -> "系统 PROCESS_TEXT（无原句）"
            Intent.ACTION_SEND -> "系统分享"
            else -> intent.getStringExtra("capture_source").orEmpty()
        }

        requestState.value = LookupRequest(
            word = cleaned,
            context = intent.getStringExtra("context")?.trim().orEmpty(),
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

    var entry by remember(request.requestId) { mutableStateOf<DictEntry?>(null) }
    var metaText by remember(request.requestId) { mutableStateOf("查询中...") }
    var isSaved by remember(request.requestId) { mutableStateOf(false) }
    var lookupCount by remember(request.requestId) { mutableIntStateOf(0) }
    var linkedSiblings by remember(request.requestId) { mutableStateOf<List<LinkedWordBrief>>(emptyList()) }
    var detectedPhrases by remember(request.requestId) { mutableStateOf<List<String>>(emptyList()) }
    var aiNote by remember(request.requestId) { mutableStateOf("") }
    var aiLoading by remember(request.requestId) { mutableStateOf(false) }

    val tappableContextWords = remember(request.context, request.word) {
        if (request.context.isNotBlank()) {
            ComposeHighlightUtil.extractTappableWords(request.context, request.word)
        } else {
            emptyList()
        }
    }

    fun triggerAiExplain(silentIfPresent: Boolean = false) {
        if (!app.prefs.isAiConfigured()) {
            if (!silentIfPresent) {
                Toast.makeText(context, "请先在「设置 → AI 语境解析」配置 API Key 和模型", Toast.LENGTH_LONG).show()
            }
            return
        }
        if (silentIfPresent && aiNote.isNotBlank()) return
        aiLoading = true
        aiNote = "正在结合推文语境分析..."
        scope.launch {
            val res = OnlineDictService.explainInContext(request.word, request.context, app.prefs)
            aiLoading = false
            res.onSuccess { text ->
                aiNote = text
                if (isSaved) {
                    withContext(Dispatchers.IO) {
                        app.vocabRepo.updateAiNote(request.word, text)
                    }
                }
            }.onFailure { err ->
                aiNote = err.message ?: "AI 请求失败"
            }
        }
    }

    LaunchedEffect(request.requestId) {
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
        detectedPhrases = phrases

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
        entry = resolved

        val (vocab, siblings) = withContext(Dispatchers.IO) {
            val v = if (app.prefs.autoSaveOnLookup) {
                app.vocabRepo.upsertLookup(
                    word = request.word,
                    phonetic = resolved.phonetic,
                    translation = resolved.translation,
                    tags = resolved.tags.joinToString(" "),
                    contextSentence = request.context,
                    author = request.author
                )
            } else {
                app.vocabRepo.findByWord(request.word)
            }
            val sib = if (request.context.isNotBlank()) {
                app.vocabRepo.getLinkedWordsForSentenceText(request.context)
            } else {
                emptyList()
            }
            v to sib
        }

        linkedSiblings = siblings
        if (vocab != null) {
            isSaved = true
            lookupCount = vocab.lookupCount
            metaText = "${resolved.source} · 第 ${vocab.lookupCount} 次查询"
            if (vocab.aiNote.isNotBlank()) {
                aiNote = vocab.aiNote
            }
        } else {
            isSaved = false
            lookupCount = 0
            metaText = resolved.source
        }

        if (app.prefs.aiAutoExplain && app.prefs.isAiConfigured() && request.context.isNotBlank()) {
            triggerAiExplain(silentIfPresent = true)
        }
    }

    val savedLowerSet = remember(linkedSiblings) {
        linkedSiblings.map { it.word.lowercase() }.toSet()
    }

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

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicText(
                    text = request.word,
                    style = TextStyle(
                        color = colors.label,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp
                    ),
                    modifier = Modifier.weight(1f)
                )

                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(colors.accent.copy(alpha = 0.12f))
                        .clickable { onSpeak(request.word, false) },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        imageVector = AppleIcons.Speaker,
                        contentDescription = "播放发音",
                        colorFilter = ColorFilter.tint(colors.accent),
                        modifier = Modifier.size(19.dp)
                    )
                }

                Spacer(Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .clip(Capsule())
                        .background(
                            if (isSaved) colors.green.copy(alpha = 0.15f)
                            else colors.accent.copy(alpha = 0.14f)
                        )
                        .clickable {
                            scope.launch {
                                if (isSaved) {
                                    withContext(Dispatchers.IO) {
                                        app.vocabRepo.deleteByWord(request.word)
                                    }
                                    isSaved = false
                                    Toast.makeText(context, "已从词本移除", Toast.LENGTH_SHORT).show()
                                } else {
                                    val e = entry ?: DictEntry(word = request.word)
                                    val saved = withContext(Dispatchers.IO) {
                                        app.vocabRepo.upsertLookup(
                                            word = request.word,
                                            phonetic = e.phonetic,
                                            translation = e.translation,
                                            tags = e.tags.joinToString(" "),
                                            contextSentence = request.context,
                                            author = request.author
                                        )
                                    }
                                    isSaved = true
                                    lookupCount = saved.lookupCount
                                    Toast.makeText(context, "已保存到词本", Toast.LENGTH_SHORT).show()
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
                        style = TextStyle(color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    )
                    Spacer(Modifier.width(10.dp))
                }
                BasicText(
                    text = metaText,
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp)
                )
            }

            val tags = entry?.tags.orEmpty()
            if (tags.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    tags.forEach { tag ->
                        val isXHot = tag == "X高频"
                        Box(
                            modifier = Modifier
                                .clip(Capsule())
                                .background(if (isXHot) colors.accent.copy(alpha = 0.14f) else colors.secondaryFill)
                                .padding(horizontal = 9.dp, vertical = 3.5.dp)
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
                        .padding(top = 9.dp)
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
                                    // If user just selected a partial single word (e.g. "go") and
                                    // switches directly to its detected phrase ("go out"), clean up
                                    // the accidental 1st-time single-word save so wordbook stays tidy.
                                    if (isSaved && lookupCount <= 1 && !request.word.contains(' ')) {
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                app.vocabRepo.deleteByWord(request.word)
                                            }
                                            onSwitchWordInSameContext(phrase)
                                        }
                                    } else {
                                        onSwitchWordInSameContext(phrase)
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 4.5.dp)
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

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .heightIn(max = 370.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val translation = entry?.translation.orEmpty()
                if (translation.isNotBlank()) {
                    BasicText(
                        text = translation,
                        style = TextStyle(color = colors.label, fontSize = 15.5.sp, lineHeight = 23.sp)
                    )
                }

                val engDef = entry?.definition.orEmpty()
                if (engDef.isNotBlank()) {
                    BasicText(
                        text = engDef,
                        style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp, lineHeight = 19.sp)
                    )
                }

                if (request.context.isNotBlank()) {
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
                                style = TextStyle(color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .clip(Capsule())
                                    .background(colors.accent.copy(alpha = 0.12f))
                                    .clickable { onSpeak(request.context, true) }
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                BasicText(
                                    text = "朗读例句",
                                    style = TextStyle(color = colors.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }

                        Spacer(Modifier.height(7.dp))

                        BasicText(
                            text = ComposeHighlightUtil.highlightPrimaryAndSiblings(
                                sentence = request.context,
                                primaryWord = request.word,
                                siblingWords = linkedSiblings.map { it.word },
                                primaryColor = colors.accent,
                                primaryBg = colors.accent.copy(alpha = 0.16f),
                                siblingColor = colors.orange,
                                siblingBg = colors.orange.copy(alpha = 0.14f)
                            ),
                            style = TextStyle(color = colors.label, fontSize = 14.sp, lineHeight = 21.sp)
                        )

                        if (tappableContextWords.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            BasicText(
                                text = "同句还有生词？轻点直接查并关联到本句：",
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 11.sp)
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                tappableContextWords.forEach { token ->
                                    val alreadySaved = token.lowercase() in savedLowerSet
                                    Box(
                                        modifier = Modifier
                                            .clip(Capsule())
                                            .background(
                                                if (alreadySaved) colors.orange.copy(alpha = 0.18f)
                                                else colors.card.copy(alpha = 0.85f)
                                            )
                                            .clickable { onSwitchWordInSameContext(token) }
                                            .padding(horizontal = 10.dp, vertical = 4.5.dp)
                                    ) {
                                        BasicText(
                                            text = if (alreadySaved) "✓ $token" else token,
                                            style = TextStyle(
                                                color = if (alreadySaved) colors.orange else colors.label,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (aiNote.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedRectangle(16.dp))
                            .background(colors.aiTint)
                            .padding(14.dp)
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
                        Spacer(Modifier.height(5.dp))
                        BasicText(
                            text = aiNote,
                            style = TextStyle(color = colors.label, fontSize = 13.5.sp, lineHeight = 20.sp)
                        )
                    }
                }

                // Optional diagnostic chip for troubleshooting X capture
                if (app.prefs.debugCaptureBanner && request.captureSource.isNotBlank()) {
                    BasicText(
                        text = "抓取诊断：${request.captureSource}",
                        style = TextStyle(color = colors.tertiaryLabel, fontSize = 11.sp),
                        modifier = Modifier
                            .clip(RoundedRectangle(8.dp))
                            .background(colors.secondaryFill)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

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
