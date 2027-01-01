package com.xword.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.Capsule
import com.xword.app.XWordApp
import com.xword.app.data.OnlineDictService
import com.xword.app.data.SentenceItem
import com.xword.app.data.SrsScheduler
import com.xword.app.data.TranslationEngine
import com.xword.app.data.VocabEntry
import com.xword.app.ui.apple.AppleCard
import com.xword.app.ui.apple.AppleHairlineDivider
import com.xword.app.ui.apple.AppleSectionHeader
import com.xword.app.ui.apple.AppleSubPageScaffold
import com.xword.app.ui.apple.AppleTheme
import com.xword.app.ui.apple.SentenceSpeakPill
import com.xword.app.ui.apple.WordSpeakCircleButton
import com.xword.app.util.AnkiDroidSync
import com.xword.app.util.ComposeHighlightUtil
import com.xword.app.util.TextSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Composable
fun WordDetailSubPage(
    entry: VocabEntry,
    backLabel: String,
    onBack: () -> Unit,
    onSpeakWord: (String) -> Unit,
    onSpeakSentence: (String) -> Unit,
    onLookupSibling: (word: String, sentence: String) -> Unit,
    onSaveSentenceTranslation: (sentenceId: Long, sentenceText: String, translation: String, source: String) -> Unit,
    onAiNoteUpdated: () -> Unit,
    onPushToAnkiDroid: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = AppleTheme.colors
    val app = XWordApp.instance

    var aiLoading by remember(entry.id) { mutableStateOf(false) }
    var localAiNote by remember(entry.id, entry.aiNote) { mutableStateOf(entry.aiNote) }

    val sentences = remember(entry.sentences, entry.contextSentence, entry.updatedAt) {
        entry.sentences.ifEmpty {
            if (entry.contextSentence.isNotBlank()) {
                listOf(SentenceItem(0L, entry.contextSentence, "", entry.updatedAt))
            } else emptyList()
        }
    }

    // Silently prefetch primary sentence audio when opening word detail so tapping "朗读" is instant
    LaunchedEffect(entry.id) {
        val primaryText = sentences.firstOrNull()?.text.orEmpty()
        if (primaryText.isNotBlank()) {
            delay(200L)
            app.prefetchAudio(primaryText, isSentence = true)
        }
    }

    AppleSubPageScaffold(
        title = entry.word,
        backLabel = backLabel,
        onBack = onBack,
        trailing = {
            WordSpeakCircleButton(
                word = entry.word,
                size = 34.dp,
                iconSize = 17.dp,
                onClick = { onSpeakWord(entry.word) }
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Word summary card
            AppleCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp)) {
                    BasicText(
                        text = entry.word,
                        style = TextStyle(color = colors.label, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    )
                    Spacer(Modifier.height(4.dp))
                    val meta = buildString {
                        if (entry.phonetic.isNotBlank()) append("/${entry.phonetic}/ · ")
                        append("查 ${entry.lookupCount} 次 · ${SrsScheduler.formatStatusBadge(entry)}")
                    }
                    BasicText(
                        text = meta,
                        style = TextStyle(color = colors.accent, fontSize = 13.5.sp)
                    )
                    Spacer(Modifier.height(12.dp))
                    BasicText(
                        text = entry.translation.ifBlank { "暂无中文释义" },
                        style = TextStyle(color = colors.label, fontSize = 15.5.sp, lineHeight = 23.sp)
                    )
                }
            }

            // Per-word 7-stage Ebbinghaus memory bar
            WordMemoryStageBarCard(entry = entry)

            // Linked Sentences with on-demand dual-engine translation (clean, NO @author!)
            if (sentences.isNotEmpty()) {
                Column {
                    AppleSectionHeader(title = "例句 (${sentences.size})")
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        sentences.forEach { s ->
                            val sentenceKey = s.text.trim().lowercase()
                            key(entry.id, sentenceKey) {
                                SentenceDetailCard(
                                    sentence = s,
                                    focusWord = entry.word,
                                    onSpeakSentence = onSpeakSentence,
                                    onLookupSibling = onLookupSibling,
                                    onSaveTranslation = onSaveSentenceTranslation
                                )
                            }
                        }
                    }
                }
            }

            // AI Contextual Explanation
            Column {
                AppleSectionHeader(
                    title = "AI 语境解析",
                    trailing = {
                        BasicText(
                            text = if (aiLoading) "解析中..." else if (localAiNote.isBlank()) "生成解析" else "重新生成",
                            style = TextStyle(color = colors.indigo, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.clickable(enabled = !aiLoading) {
                                if (!app.prefs.isAiConfigured()) {
                                    Toast.makeText(context, "请先在「设置 → AI 服务」配置接口", Toast.LENGTH_LONG).show()
                                    return@clickable
                                }
                                aiLoading = true
                                scope.launch {
                                    val res = OnlineDictService.explainInContext(
                                        entry.word,
                                        sentences.firstOrNull()?.text.orEmpty(),
                                        app.prefs
                                    )
                                    aiLoading = false
                                    res.onSuccess { text ->
                                        localAiNote = text
                                        app.dbMutex.withLock {
                                            withContext(Dispatchers.IO) {
                                                app.vocabRepo.updateAiNote(entry.word, text)
                                            }
                                        }
                                        onAiNoteUpdated()
                                    }.onFailure { err ->
                                        Toast.makeText(context, err.message ?: "AI 解析失败", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        )
                    }
                )
                if (localAiNote.isNotBlank()) {
                    AppleCard(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = colors.aiTint
                    ) {
                        BasicText(
                            text = localAiNote,
                            style = TextStyle(color = colors.label, fontSize = 14.sp, lineHeight = 21.sp),
                            modifier = Modifier.padding(15.dp)
                        )
                    }
                }
            }

            // Keep Anki sync action only when AnkiDroid is installed; bulk master/delete lives in Wordbook long-press
            val ankiInstalled = remember { AnkiDroidSync.isAnkiDroidAvailable(context) }
            if (ankiInstalled) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(Capsule())
                        .background(colors.accent.copy(alpha = 0.14f))
                        .clickable(onClick = onPushToAnkiDroid)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = "推至 Anki",
                        style = TextStyle(color = colors.accent, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }
    }
}

@Composable
private fun SentenceDetailCard(
    sentence: SentenceItem,
    focusWord: String,
    onSpeakSentence: (String) -> Unit,
    onLookupSibling: (word: String, sentence: String) -> Unit,
    onSaveTranslation: (sentenceId: Long, sentenceText: String, translation: String, source: String) -> Unit
) {
    val colors = AppleTheme.colors
    val context = LocalContext.current
    val app = XWordApp.instance
    val scope = rememberCoroutineScope()
    val canTranslate = remember(sentence.text) { TextSanitizer.isTranslatableEnglishSentence(sentence.text) }

    val aiConfigured = app.prefs.isAiConfigured()
    val defaultEngine = if (TranslationEngine.fromId(app.prefs.defaultTranslationEngine) == TranslationEngine.AI && aiConfigured) {
        TranslationEngine.AI
    } else {
        TranslationEngine.GOOGLE
    }

    var localTranslation by remember(sentence.text) { mutableStateOf(sentence.translation) }
    var localSource by remember(sentence.text) { mutableStateOf(sentence.translationSource) }
    var translationVisible by remember(sentence.text) { mutableStateOf(sentence.translation.isNotBlank()) }
    var translationLoading by remember(sentence.text) { mutableStateOf(false) }
    var translationError by remember(sentence.text) { mutableStateOf<String?>(null) }
    var translationJob by remember(sentence.text) { mutableStateOf<Job?>(null) }

    // Sync persisted DB translation if loaded after initial render while no local edit is in progress
    LaunchedEffect(sentence.translation, sentence.translationSource) {
        if (!translationLoading && localTranslation.isBlank() && sentence.translation.isNotBlank()) {
            localTranslation = sentence.translation
            localSource = sentence.translationSource
        }
    }

    fun runTranslate(engine: TranslationEngine) {
        if (!canTranslate) {
            Toast.makeText(context, "例句不含英文，无需翻译", Toast.LENGTH_SHORT).show()
            return
        }
        translationJob?.cancel()
        translationVisible = true
        translationLoading = true
        translationError = null
        translationJob = scope.launch {
            val res = OnlineDictService.translateSentence(
                sentence = sentence.text,
                focusWord = focusWord,
                engine = engine,
                prefs = app.prefs
            )
            translationLoading = false
            res.onSuccess { text ->
                localTranslation = text
                localSource = engine.id
                translationError = null
                onSaveTranslation(sentence.id, sentence.text, text, engine.id)
            }.onFailure { err ->
                translationError = err.message ?: "翻译失败，请稍后重试"
            }
        }
    }

    val sibWords = remember(sentence.linkedWords, focusWord) {
        sentence.linkedWords.filter { !it.word.equals(focusWord, ignoreCase = true) }
    }
    val sibNames = remember(sibWords) { sibWords.map { it.word } }
    val highlighted = remember(sentence.text, focusWord, sibNames, colors.isDark) {
        ComposeHighlightUtil.highlightPrimaryAndSiblings(
            sentence = sentence.text,
            primaryWord = focusWord,
            siblingWords = sibNames,
            primaryColor = colors.accent,
            primaryBg = colors.accent.copy(alpha = 0.16f),
            siblingColor = colors.orange,
            siblingBg = colors.orange.copy(alpha = 0.12f)
        )
    }

    AppleCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
        Column(
            modifier = Modifier
                .padding(15.dp)
                .animateContentSize()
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
                if (canTranslate || localTranslation.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(Capsule())
                            .background(
                                if (translationVisible || translationLoading) {
                                    colors.accent.copy(alpha = 0.16f)
                                } else {
                                    colors.secondaryFill
                                }
                            )
                            .clickable(enabled = !translationLoading) {
                                when {
                                    translationVisible -> translationVisible = false
                                    localTranslation.isNotBlank() -> {
                                        translationError = null
                                        translationVisible = true
                                    }
                                    else -> runTranslate(defaultEngine)
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        BasicText(
                            text = if (translationLoading) "译…" else "译",
                            style = TextStyle(
                                color = if (translationVisible || translationLoading) colors.accent else colors.secondaryLabel,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                }
                SentenceSpeakPill(
                    text = sentence.text,
                    idleLabel = "朗读",
                    onClick = { onSpeakSentence(sentence.text) }
                )
            }
            Spacer(Modifier.height(7.dp))
            BasicText(
                text = highlighted,
                style = TextStyle(color = colors.label, fontSize = 14.5.sp, lineHeight = 22.sp)
            )

            if (translationVisible) {
                Spacer(Modifier.height(10.dp))
                AppleHairlineDivider()
                Spacer(Modifier.height(9.dp))
                when {
                    translationLoading -> {
                        BasicText(
                            text = "翻译中…",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 13.5.sp)
                        )
                    }
                    translationError != null -> {
                        BasicText(
                            text = translationError.orEmpty(),
                            style = TextStyle(color = colors.red, fontSize = 13.sp, lineHeight = 19.sp)
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BasicText(
                                text = "重新翻译",
                                style = TextStyle(color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                modifier = Modifier.clickable { runTranslate(defaultEngine) }
                            )
                            if (aiConfigured) {
                                val altEngine = if (defaultEngine == TranslationEngine.AI) {
                                    TranslationEngine.GOOGLE
                                } else {
                                    TranslationEngine.AI
                                }
                                BasicText(
                                    text = if (altEngine == TranslationEngine.AI) "改用 AI 译" else "改用谷歌译",
                                    style = TextStyle(color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                    modifier = Modifier.clickable { runTranslate(altEngine) }
                                )
                            }
                        }
                    }
                    localTranslation.isNotBlank() -> {
                        BasicText(
                            text = localTranslation,
                            style = TextStyle(color = colors.label, fontSize = 14.sp, lineHeight = 21.sp)
                        )
                        Spacer(Modifier.height(7.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val sourceLabel = when (localSource) {
                                TranslationEngine.GOOGLE.id -> "谷歌翻译"
                                TranslationEngine.AI.id -> "AI 翻译"
                                else -> "已保存译文"
                            }
                            BasicText(
                                text = sourceLabel,
                                style = TextStyle(color = colors.tertiaryLabel, fontSize = 11.5.sp),
                                modifier = Modifier.weight(1f)
                            )
                            if (aiConfigured) {
                                val altEngine = if (localSource == TranslationEngine.AI.id) {
                                    TranslationEngine.GOOGLE
                                } else {
                                    TranslationEngine.AI
                                }
                                BasicText(
                                    text = if (altEngine == TranslationEngine.AI) "改用 AI 译" else "改用谷歌译",
                                    style = TextStyle(color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                    modifier = Modifier.clickable { runTranslate(altEngine) }
                                )
                            } else {
                                BasicText(
                                    text = "重新翻译",
                                    style = TextStyle(color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                    modifier = Modifier.clickable { runTranslate(TranslationEngine.GOOGLE) }
                                )
                            }
                        }
                    }
                }
            }

            if (sibWords.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicText(
                        text = "同句生词:",
                        style = TextStyle(color = colors.secondaryLabel, fontSize = 11.5.sp)
                    )
                    sibWords.forEach { sib ->
                        Box(
                            modifier = Modifier
                                .clip(Capsule())
                                .background(colors.orange.copy(alpha = 0.16f))
                                .clickable { onLookupSibling(sib.word, sentence.text) }
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                        ) {
                            BasicText(
                                text = sib.word,
                                style = TextStyle(color = colors.orange, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WordMemoryStageBarCard(entry: VocabEntry) {
    val colors = AppleTheme.colors
    val stage = if (entry.mastered) SrsScheduler.MASTERED_STAGE else entry.stage.coerceIn(0, SrsScheduler.MASTERED_STAGE)
    val statusBadge = remember(entry.mastered, entry.stage, entry.nextReviewAt) {
        SrsScheduler.formatStatusBadge(entry)
    }

    AppleCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicText(
                    text = "艾宾浩斯记忆进度",
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f)
                )
                val stageLabel = SrsScheduler.stageLabel(stage)
                val progressText = if (stageLabel == statusBadge) stageLabel else "$stageLabel · $statusBadge"
                BasicText(
                    text = progressText,
                    style = TextStyle(
                        color = if (entry.mastered) colors.green else colors.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                for (i in 1..SrsScheduler.MASTERED_STAGE) {
                    val segColor = when {
                        stage >= SrsScheduler.MASTERED_STAGE -> colors.green
                        i < stage -> colors.green
                        i == stage -> colors.accent
                        else -> colors.secondaryFill
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(Capsule())
                            .background(segColor)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SrsScheduler.STAGE_SHORT_LABELS.drop(1).forEachIndexed { idx, label ->
                    val segStage = idx + 1
                    val isCurrent = segStage == stage
                    BasicText(
                        text = label,
                        style = TextStyle(
                            color = when {
                                isCurrent && stage >= SrsScheduler.MASTERED_STAGE -> colors.green
                                isCurrent -> colors.accent
                                segStage < stage -> colors.secondaryLabel
                                else -> colors.tertiaryLabel
                            },
                            fontSize = 10.sp,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal
                        )
                    )
                }
            }
        }
    }
}
