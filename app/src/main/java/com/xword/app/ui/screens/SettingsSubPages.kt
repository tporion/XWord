package com.xword.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import com.xword.app.BuildConfig
import com.xword.app.R
import com.xword.app.XWordApp
import com.xword.app.data.AiProtocol
import com.xword.app.data.OnlineDictService
import com.xword.app.data.SentenceItem
import com.xword.app.data.SrsScheduler
import com.xword.app.data.NeuralVoice
import com.xword.app.data.TtsScope
import com.xword.app.data.VocabEntry
import com.xword.app.data.VocabStats
import com.xword.app.ui.apple.AppleCard
import com.xword.app.ui.apple.AppleHairlineDivider
import com.xword.app.ui.apple.AppleIcons
import com.xword.app.ui.apple.AppleSectionHeader
import com.xword.app.ui.apple.AppleSegmentedControl
import com.xword.app.ui.apple.AppleSubPageScaffold
import com.xword.app.ui.apple.AppleSwitch
import com.xword.app.ui.apple.AppleTheme
import com.xword.app.ui.apple.SentenceSpeakPill
import com.xword.app.ui.apple.WordSpeakCircleButton
import com.xword.app.util.AnkiDroidSync
import com.xword.app.util.AppUpdateChecker
import com.xword.app.util.ComposeHighlightUtil
import com.xword.app.util.ExportFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen Apple pushed secondary pages replacing all bulky bottom modal sheets.
 */

@Composable
fun DailyLimitSubPage(
    currentLimit: Int,
    onSelect: (Int) -> Unit,
    onBack: () -> Unit
) {
    val colors = AppleTheme.colors
    val options = listOf(
        10 to "轻松 · 每天 10 词",
        20 to "推荐 · 每天 20 词",
        30 to "进阶 · 每天 30 词",
        50 to "冲刺 · 每天 50 词",
        0 to "不设上限（全部到期词）"
    )
    AppleSubPageScaffold(title = "每日复习量", backLabel = "设置", onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BasicText(
                text = "按艾宾浩斯遗忘曲线优先安排到期词，完成后可随时加练一组。",
                style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp, lineHeight = 19.sp),
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            AppleCard(modifier = Modifier.fillMaxWidth()) {
                options.forEachIndexed { idx, (value, label) ->
                    val selected = value == currentLimit
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelect(value)
                                onBack()
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = label,
                            style = TextStyle(
                                color = if (selected) colors.accent else colors.label,
                                fontSize = 15.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        if (selected) {
                            Image(
                                imageVector = AppleIcons.Check,
                                contentDescription = null,
                                colorFilter = ColorFilter.tint(colors.accent),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (idx < options.lastIndex) AppleHairlineDivider()
                }
            }
        }
    }
}

@Composable
fun ReminderTimeSubPage(
    currentHour: Int,
    currentMinute: Int,
    onSelectTime: (hour: Int, minute: Int) -> Unit,
    onBack: () -> Unit
) {
    val colors = AppleTheme.colors
    val presets = listOf(
        Triple(8, 30, "08:30 · 通勤早读"),
        Triple(12, 30, "12:30 · 午休片刻"),
        Triple(19, 0, "19:00 · 晚饭后"),
        Triple(21, 0, "21:00 · 睡前黄金记忆（推荐）"),
        Triple(22, 30, "22:30 · 睡前复习")
    )
    AppleSubPageScaffold(title = "提醒时间", backLabel = "设置", onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BasicText(
                text = "仅在当天有到期生词时发送轻量提醒，绝不打扰。",
                style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp, lineHeight = 19.sp),
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            AppleCard(modifier = Modifier.fillMaxWidth()) {
                presets.forEachIndexed { idx, (h, m, label) ->
                    val selected = h == currentHour && m == currentMinute
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectTime(h, m)
                                onBack()
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = label,
                            style = TextStyle(
                                color = if (selected) colors.accent else colors.label,
                                fontSize = 15.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        if (selected) {
                            Image(
                                imageVector = AppleIcons.Check,
                                contentDescription = null,
                                colorFilter = ColorFilter.tint(colors.accent),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (idx < presets.lastIndex) AppleHairlineDivider()
                }
            }
        }
    }
}

@Composable
fun PronunciationSubPage(
    onSaved: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = AppleTheme.colors
    val prefs = XWordApp.instance.prefs

    var neuralEnabled by remember { mutableStateOf(prefs.neuralTtsEnabled) }
    var selectedVoice by remember { mutableStateOf(NeuralVoice.fromShortName(prefs.neuralVoice)) }
    val scopes = TtsScope.entries
    var scopeIndex by remember {
        mutableIntStateOf(scopes.indexOfFirst { it.id == prefs.neuralTtsScope }.coerceAtLeast(0))
    }
    var accentIndex by remember { mutableIntStateOf(if (prefs.accentType == 1) 1 else 0) }

    val cacheLimitOptions = listOf(30, 50, 100, 0)
    val cacheLimitLabels = listOf("30 MB", "50 MB", "100 MB", "不限")
    var cacheLimitIndex by remember {
        mutableIntStateOf(cacheLimitOptions.indexOf(prefs.audioCacheLimitMb).let { if (it >= 0) it else 1 })
    }
    var cacheStats by remember { mutableStateOf(XWordApp.instance.audioPlayer.getCacheStats()) }

    var loadingVoice by remember { mutableStateOf<NeuralVoice?>(null) }
    var auditionJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var errorBanner by remember { mutableStateOf<String?>(null) }
    var lastError by remember { mutableStateOf("") }

    fun auditionVoice(voice: NeuralVoice) {
        auditionJob?.cancel()
        loadingVoice = null
        errorBanner = null
        auditionJob = scope.launch {
            val indicatorJob = launch {
                kotlinx.coroutines.delay(150L)
                loadingVoice = voice
            }
            try {
                val res = XWordApp.instance.audioPlayer.previewNeuralVoice(
                    sampleText = "You can't regulate intelligence.",
                    voice = voice,
                    cacheLimitMb = cacheLimitOptions[cacheLimitIndex]
                )
                indicatorJob.cancel()
                loadingVoice = null
                cacheStats = withContext(Dispatchers.IO) {
                    XWordApp.instance.audioPlayer.getCacheStats()
                }
                res.onFailure { err ->
                    val msg = err.message ?: "试听失败，请检查网络"
                    lastError = msg
                    errorBanner = msg
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                indicatorJob.cancel()
                throw e
            }
        }
    }

    AppleSubPageScaffold(
        title = "朗读与发音",
        backLabel = "设置",
        onBack = onBack
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Section 1: Built-in Zero-Config Neural Voice Engine
            Column {
                AppleSectionHeader(title = "语音引擎")
                AppleCard(modifier = Modifier.fillMaxWidth().animateContentSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val next = !neuralEnabled
                                neuralEnabled = next
                                prefs.neuralTtsEnabled = next
                                errorBanner = null
                                onSaved()
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            BasicText(
                                text = "在线自然神经语音",
                                style = TextStyle(color = colors.label, fontSize = 15.5.sp)
                            )
                            BasicText(
                                text = "免费免配置（微软 Edge 神经语音），自动缓存本地",
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        AppleSwitch(
                            checked = neuralEnabled,
                            onCheckedChange = { checked ->
                                neuralEnabled = checked
                                prefs.neuralTtsEnabled = checked
                                errorBanner = null
                                onSaved()
                            }
                        )
                    }

                    if (neuralEnabled) {
                        AppleHairlineDivider()
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column {
                                BasicText(
                                    text = "使用范围",
                                    style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                    modifier = Modifier.padding(start = 4.dp, bottom = 5.dp)
                                )
                                AppleSegmentedControl(
                                    items = listOf("单词与例句统一（推荐）", "仅例句"),
                                    selectedIndex = scopeIndex,
                                    onSelect = { idx ->
                                        scopeIndex = idx
                                        prefs.neuralTtsScope = scopes[idx].id
                                        onSaved()
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            Column {
                                AnimatedVisibility(
                                    visible = errorBanner != null,
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut()
                                ) {
                                    BasicText(
                                        text = errorBanner ?: lastError,
                                        style = TextStyle(color = colors.red, fontSize = 12.5.sp, lineHeight = 18.sp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 12.dp)
                                            .clip(RoundedRectangle(10.dp))
                                            .background(colors.red.copy(alpha = 0.12f))
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }

                                val isSynthesizing = loadingVoice != null
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(Capsule())
                                        .background(colors.accent.copy(alpha = 0.14f))
                                        .clickable { auditionVoice(selectedVoice) }
                                        .padding(vertical = 11.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    BasicText(
                                        text = if (isSynthesizing) {
                                            "正在合成试听（${loadingVoice?.shortBadge ?: selectedVoice.shortBadge}）..."
                                        } else {
                                            "试听例句朗读（${selectedVoice.shortBadge}）"
                                        },
                                        style = TextStyle(color = colors.accent, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                                    )
                                }
                            }
                        }
                    } else {
                        AppleHairlineDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BasicText(
                                text = "口音偏好",
                                style = TextStyle(color = colors.label, fontSize = 15.5.sp),
                                modifier = Modifier.weight(1f)
                            )
                            AppleSegmentedControl(
                                items = listOf("美式 US", "英式 UK"),
                                selectedIndex = accentIndex,
                                onSelect = { idx ->
                                    accentIndex = idx
                                    prefs.accentType = if (idx == 1) 1 else 2
                                    onSaved()
                                },
                                modifier = Modifier.width(164.dp)
                            )
                        }
                        AppleHairlineDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    prefs.accentType = if (accentIndex == 1) 1 else 2
                                    XWordApp.instance.speakWord("volume", isSentence = false)
                                }
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BasicText(
                                text = "试听词典发音 (volume)",
                                style = TextStyle(color = colors.accent, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                                modifier = Modifier.weight(1f)
                            )
                            Image(
                                imageVector = AppleIcons.Speaker,
                                contentDescription = null,
                                colorFilter = ColorFilter.tint(colors.accent),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                BasicText(
                    text = "免费直连微软 Edge 神经语音，单词与例句共享同一自然人声；断网或服务波动时自动回退词典与系统离线语音。",
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp, lineHeight = 17.sp),
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
            }

            // Section 2: Built-in Neural Voice Picker
            if (neuralEnabled) {
                Column {
                    AppleSectionHeader(title = "发音音色（点选即可切换并试听）")
                    AppleCard(modifier = Modifier.fillMaxWidth()) {
                        val voices = NeuralVoice.entries
                        voices.forEachIndexed { idx, voice ->
                            val isSelected = voice == selectedVoice
                            val isSynthesizingRow = loadingVoice == voice
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedVoice = voice
                                        accentIndex = if (voice.accentType == 1) 1 else 0
                                        prefs.neuralVoice = voice.shortName
                                        prefs.accentType = voice.accentType
                                        onSaved()
                                        auditionVoice(voice)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    BasicText(
                                        text = voice.displayName,
                                        style = TextStyle(
                                            color = if (isSelected) colors.accent else colors.label,
                                            fontSize = 15.5.sp,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    )
                                    BasicText(
                                        text = if (isSynthesizingRow) "正在合成..." else voice.subtitle,
                                        style = TextStyle(
                                            color = if (isSynthesizingRow) colors.accent else colors.secondaryLabel,
                                            fontSize = 12.sp
                                        )
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                if (isSynthesizingRow) {
                                    Image(
                                        imageVector = AppleIcons.Speaker,
                                        contentDescription = null,
                                        colorFilter = ColorFilter.tint(colors.accent),
                                        modifier = Modifier.size(18.dp)
                                    )
                                } else if (isSelected) {
                                    Image(
                                        imageVector = AppleIcons.Check,
                                        contentDescription = null,
                                        colorFilter = ColorFilter.tint(colors.accent),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            if (idx < voices.lastIndex) AppleHairlineDivider()
                        }
                    }
                }
            }

            // Section 3: Local Audio Cache Cap, Clear Button & System Offline TTS
            Column {
                AppleSectionHeader(title = "缓存与离线兜底")
                AppleCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        BasicText(
                            text = "音频缓存上限（LRU 自动清理最旧音频）",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        )
                        AppleSegmentedControl(
                            items = cacheLimitLabels,
                            selectedIndex = cacheLimitIndex,
                            onSelect = { idx ->
                                cacheLimitIndex = idx
                                val limitMb = cacheLimitOptions[idx]
                                prefs.audioCacheLimitMb = limitMb
                                scope.launch {
                                    val updated = withContext(Dispatchers.IO) {
                                        XWordApp.instance.audioPlayer.enforceCacheLimit(limitMb)
                                        XWordApp.instance.audioPlayer.getCacheStats()
                                    }
                                    cacheStats = updated
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    AppleHairlineDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            BasicText(
                                text = "本地音频缓存",
                                style = TextStyle(color = colors.label, fontSize = 15.5.sp)
                            )
                            BasicText(
                                text = if (cacheStats.fileCount == 0) {
                                    "当前暂无缓存文件"
                                } else {
                                    "已占用 ${cacheStats.formattedSize()} · ${cacheStats.fileCount} 条音频（不影响单词与例句）"
                                },
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        val hasFiles = cacheStats.fileCount > 0
                        Box(
                            modifier = Modifier
                                .clip(Capsule())
                                .background(
                                    if (hasFiles) colors.red.copy(alpha = 0.13f)
                                    else colors.secondaryFill
                                )
                                .clickable(enabled = hasFiles) {
                                    scope.launch {
                                        val deleted = withContext(Dispatchers.IO) {
                                            XWordApp.instance.audioPlayer.clearCache()
                                        }
                                        cacheStats = withContext(Dispatchers.IO) {
                                            XWordApp.instance.audioPlayer.getCacheStats()
                                        }
                                        Toast.makeText(context, "已清除 $deleted 条音频缓存", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                .padding(horizontal = 13.dp, vertical = 7.dp)
                        ) {
                            BasicText(
                                text = "清除缓存",
                                style = TextStyle(
                                    color = if (hasFiles) colors.red else colors.tertiaryLabel,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                        }
                    }

                    AppleHairlineDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                try {
                                    context.startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                                } catch (_: Throwable) {
                                    Toast.makeText(context, "无法打开系统语音设置", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            BasicText(
                                text = "系统离线语音设置",
                                style = TextStyle(color = colors.label, fontSize = 15.5.sp)
                            )
                            BasicText(
                                text = "无网络时自动回退至本机 TTS 引擎",
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Image(
                            imageVector = AppleIcons.ChevronRight,
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(colors.tertiaryLabel),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Pure Custom Multi-Protocol AI Configuration SubPage (OpenAI compatible / Anthropic / Gemini native).
 * Zero vendor presets or outdated hardcoded models.
 */
@Composable
fun AiConfigSubPage(
    onSaved: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = AppleTheme.colors
    val prefs = XWordApp.instance.prefs

    val protocols = AiProtocol.entries
    var protocolIndex by remember {
        mutableIntStateOf(protocols.indexOfFirst { it.id == prefs.aiProtocol }.coerceAtLeast(0))
    }
    var baseUrl by remember { mutableStateOf(prefs.aiBaseUrl) }
    var apiKey by remember { mutableStateOf(prefs.aiApiKey) }
    var modelName by remember { mutableStateOf(prefs.aiModel) }
    var aiAuto by remember { mutableStateOf(prefs.aiAutoExplain) }

    var fetchedModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var fetchingModels by remember { mutableStateOf(false) }
    var testingConn by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var lastBanner by remember { mutableStateOf(true to "") }

    val selectedProtocol = protocols[protocolIndex]
    val urlPlaceholder = when (selectedProtocol) {
        AiProtocol.OPENAI -> "如 https://api.openai.com/v1"
        AiProtocol.ANTHROPIC -> "如 https://api.anthropic.com"
        AiProtocol.GEMINI -> "如 https://generativelanguage.googleapis.com/v1beta"
    }
    val keyPlaceholder = when (selectedProtocol) {
        AiProtocol.OPENAI -> "sk-..."
        AiProtocol.ANTHROPIC -> "sk-ant-..."
        AiProtocol.GEMINI -> "AIza..."
    }

    AppleSubPageScaffold(
        title = "AI 语境解析",
        backLabel = "设置",
        onBack = onBack,
        trailing = {
            BasicText(
                text = "保存",
                style = TextStyle(color = colors.accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                modifier = Modifier
                    .clickable {
                        prefs.aiProtocol = selectedProtocol.id
                        prefs.aiBaseUrl = baseUrl
                        prefs.aiApiKey = apiKey
                        prefs.aiModel = modelName
                        prefs.aiAutoExplain = aiAuto
                        onSaved()
                        Toast.makeText(context, "AI 配置已保存", Toast.LENGTH_SHORT).show()
                        onBack()
                    }
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            BasicText(
                text = "离线已内置 30 万+ 词库与短语；自定义任意服务商的接口协议、Base URL 与模型，用于解释熟词僻义和地道表达。",
                style = TextStyle(color = colors.secondaryLabel, fontSize = 12.5.sp, lineHeight = 18.sp),
                modifier = Modifier.padding(horizontal = 4.dp)
            )

            AppleCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column {
                        BasicText(
                            text = "接口协议",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                            modifier = Modifier.padding(start = 4.dp, bottom = 5.dp)
                        )
                        AppleSegmentedControl(
                            items = protocols.map { it.label },
                            selectedIndex = protocolIndex,
                            onSelect = { idx ->
                                protocolIndex = idx
                                fetchedModels = emptyList()
                                statusBanner = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    SubPageInputField(
                        label = "API Base URL",
                        value = baseUrl,
                        placeholder = urlPlaceholder,
                        onValueChange = { baseUrl = it }
                    )

                    SubPageInputField(
                        label = "API Key",
                        value = apiKey,
                        placeholder = keyPlaceholder,
                        isPassword = true,
                        onValueChange = { apiKey = it }
                    )

                    Column {
                        BasicText(
                            text = "模型名称 (Model)",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedRectangle(12.dp))
                                    .background(colors.secondaryFill)
                                    .padding(horizontal = 12.dp, vertical = 11.dp)
                            ) {
                                if (modelName.isEmpty()) {
                                    BasicText(
                                        text = "手填模型 ID 或点右侧拉取",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = TextStyle(color = colors.tertiaryLabel, fontSize = 13.5.sp)
                                    )
                                }
                                BasicTextField(
                                    value = modelName,
                                    onValueChange = { modelName = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = colors.label, fontSize = 14.sp),
                                    cursorBrush = SolidColor(colors.accent),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .clip(RoundedRectangle(12.dp))
                                    .background(colors.accent.copy(alpha = 0.14f))
                                    .clickable(enabled = !fetchingModels) {
                                        fetchingModels = true
                                        scope.launch {
                                            val res = OnlineDictService.fetchAvailableModels(
                                                selectedProtocol, baseUrl, apiKey
                                            )
                                            fetchingModels = false
                                            res.onSuccess { list ->
                                                fetchedModels = list
                                                val next = true to "已拉取 ${list.size} 个可用模型，轻点下方选用"
                                                lastBanner = next
                                                statusBanner = next
                                            }.onFailure { err ->
                                                val next = false to (err.message ?: "拉取失败")
                                                lastBanner = next
                                                statusBanner = next
                                            }
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 11.dp)
                            ) {
                                BasicText(
                                    text = if (fetchingModels) "拉取中..." else "拉取模型",
                                    style = TextStyle(color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = fetchedModels.isNotEmpty(),
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        AppleCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 14.dp,
                            containerColor = colors.background
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                fetchedModels.take(40).forEachIndexed { idx, id ->
                                    val selected = id == modelName
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                modelName = id
                                                fetchedModels = emptyList()
                                            }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        BasicText(
                                            text = id,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = TextStyle(
                                                color = if (selected) colors.accent else colors.label,
                                                fontSize = 13.5.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (selected) {
                                            Image(
                                                imageVector = AppleIcons.Check,
                                                contentDescription = null,
                                                colorFilter = ColorFilter.tint(colors.accent),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    if (idx < minOf(fetchedModels.size, 40) - 1) {
                                        AppleHairlineDivider(startIndent = 14.dp)
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = statusBanner != null,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        val (ok, msg) = statusBanner ?: lastBanner
                        val tint = if (ok) colors.green else colors.red
                        BasicText(
                            text = msg,
                            style = TextStyle(color = tint, fontSize = 12.5.sp, lineHeight = 18.sp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedRectangle(10.dp))
                                .background(tint.copy(alpha = 0.12f))
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                AppleHairlineDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { aiAuto = !aiAuto }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        BasicText(
                            text = "抓到例句时自动解析",
                            style = TextStyle(color = colors.label, fontSize = 15.sp)
                        )
                        BasicText(
                            text = "关闭则仅在手动点「AI 语境解析」时调用",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    AppleSwitch(checked = aiAuto, onCheckedChange = { aiAuto = it })
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(Capsule())
                    .background(colors.secondaryFill)
                    .clickable(enabled = !testingConn) {
                        testingConn = true
                        scope.launch {
                            val res = OnlineDictService.testConnection(
                                selectedProtocol, baseUrl, apiKey, modelName
                            )
                            testingConn = false
                            res.onSuccess { msg ->
                                val next = true to msg
                                lastBanner = next
                                statusBanner = next
                            }.onFailure { err ->
                                val next = false to (err.message ?: "连接失败")
                                lastBanner = next
                                statusBanner = next
                            }
                        }
                    }
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    text = if (testingConn) "正在测试连通..." else "测试连通性",
                    style = TextStyle(color = colors.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                )
            }
        }
    }
}

@Composable
fun ExportSubPage(
    stats: VocabStats,
    onlyLearning: Boolean,
    onOnlyLearningChange: (Boolean) -> Unit,
    onSyncAnkiDroid: () -> Unit,
    onExport: (format: ExportFormat, asFile: Boolean) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = AppleTheme.colors
    val ankiInstalled = remember { AnkiDroidSync.isAnkiDroidAvailable(context) }
    val formats = listOf(
        Triple(ExportFormat.PLAIN_WORDS, "纯单词列表 (.txt)", "墨墨背单词 / 欧路词典 / 百词斩"),
        Triple(ExportFormat.ANKI_TSV, "AnkiDroid 卡片 (.tsv)", "含全部例句高亮与 AI 解析"),
        Triple(ExportFormat.CSV, "Excel / Notion 表格 (.csv)", "UTF-8 BOM，含音标与多条例句"),
        Triple(ExportFormat.MARKDOWN, "Markdown 笔记 (.md)", "Obsidian / Notion 排版友好")
    )

    AppleSubPageScaffold(title = "导出生词本", backLabel = "设置", onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            AppleCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOnlyLearningChange(!onlyLearning) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        BasicText(
                            text = "仅导出待复习生词",
                            style = TextStyle(color = colors.label, fontSize = 15.5.sp)
                        )
                        BasicText(
                            text = if (onlyLearning) "当前将导出 ${stats.learning} 词" else "当前将导出全部 ${stats.total} 词",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp)
                        )
                    }
                    AppleSwitch(checked = onlyLearning, onCheckedChange = onOnlyLearningChange)
                }
            }

            // One-tap direct AnkiDroid API sync card
            Column {
                AppleSectionHeader(title = "AnkiDroid 直连")
                AppleCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            BasicText(
                                text = "一键同步到 AnkiDroid",
                                style = TextStyle(color = colors.label, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                            )
                            Spacer(Modifier.height(2.dp))
                            BasicText(
                                text = if (ankiInstalled) {
                                    "直接写入「XWord」牌组（含高亮例句与 AI 解析，自动跳过已存在单词）"
                                } else {
                                    "未检测到 AnkiDroid；安装后可免导文件直接制卡"
                                },
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp, lineHeight = 17.sp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .clip(Capsule())
                                .background(
                                    if (ankiInstalled) colors.accent
                                    else colors.secondaryFill
                                )
                                .clickable(onClick = onSyncAnkiDroid)
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            BasicText(
                                text = "一键同步",
                                style = TextStyle(
                                    color = if (ankiInstalled) Color.White else colors.secondaryLabel,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                        }
                    }
                }
            }

            Column {
                AppleSectionHeader(title = "导出格式（可直接分享文件或复制）")
                AppleCard(modifier = Modifier.fillMaxWidth()) {
                    formats.forEachIndexed { idx, (fmt, title, sub) ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 13.dp)
                        ) {
                            BasicText(
                                text = title,
                                style = TextStyle(color = colors.label, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                            )
                            Spacer(Modifier.height(2.dp))
                            BasicText(
                                text = sub,
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(Capsule())
                                        .background(colors.accent.copy(alpha = 0.14f))
                                        .clickable { onExport(fmt, true) }
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                ) {
                                    BasicText(
                                        text = "分享文件",
                                        style = TextStyle(color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(Capsule())
                                        .background(colors.secondaryFill)
                                        .clickable { onExport(fmt, false) }
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                ) {
                                    BasicText(
                                        text = "复制内容",
                                        style = TextStyle(color = colors.label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    )
                                }
                            }
                        }
                        if (idx < formats.lastIndex) AppleHairlineDivider()
                    }
                }
            }
        }
    }
}

@Composable
fun ModuleInfoSubPage(
    hookActive: Boolean,
    onTestPopup: () -> Unit,
    onBack: () -> Unit
) {
    val colors = AppleTheme.colors
    val prefs = XWordApp.instance.prefs
    var debugBanner by remember { mutableStateOf(prefs.debugCaptureBanner) }

    AppleSubPageScaffold(title = "模块状态", backLabel = "设置", onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            AppleCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (hookActive) colors.green else colors.orange)
                        )
                        Spacer(Modifier.width(8.dp))
                        BasicText(
                            text = if (hookActive) "模块已激活" else "模块尚未激活",
                            style = TextStyle(color = colors.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    BasicText(
                        text = "启用步骤：\n" +
                            "1. 在 LSPosed / Vector 中启用「XWord」并勾选作用域 X (com.twitter.android)\n" +
                            "2. 更新或重装后，强行停止并重新打开 X\n" +
                            "3. 长按推文单词点「查词」即可同步抓原句",
                        style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp, lineHeight = 20.sp)
                    )
                }
            }

            Column {
                AppleSectionHeader(title = "排查与体验")
                AppleCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                debugBanner = !debugBanner
                                prefs.debugCaptureBanner = debugBanner
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            BasicText(
                                text = "抓取诊断信息",
                                style = TextStyle(color = colors.label, fontSize = 15.5.sp)
                            )
                            BasicText(
                                text = "在查词弹窗底部显示例句命中来源（排查用）",
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp)
                            )
                        }
                        AppleSwitch(
                            checked = debugBanner,
                            onCheckedChange = {
                                debugBanner = it
                                prefs.debugCaptureBanner = it
                            }
                        )
                    }
                    AppleHairlineDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onTestPopup)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = "预览推文查词弹窗",
                            style = TextStyle(color = colors.accent, fontSize = 15.5.sp, fontWeight = FontWeight.Medium),
                            modifier = Modifier.weight(1f)
                        )
                        Image(
                            imageVector = AppleIcons.ChevronRight,
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(colors.tertiaryLabel),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

private sealed interface UpdateCheckUiState {
    data class Available(val info: AppUpdateChecker.ReleaseInfo) : UpdateCheckUiState
    data object UpToDate : UpdateCheckUiState
    data class Error(val message: String) : UpdateCheckUiState
}

@Composable
fun AboutSubPage(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = AppleTheme.colors
    val currentVersion = BuildConfig.VERSION_NAME

    var checking by remember { mutableStateOf(false) }
    var resultState by remember { mutableStateOf<UpdateCheckUiState?>(null) }
    var lastResult by remember { mutableStateOf<UpdateCheckUiState>(UpdateCheckUiState.UpToDate) }

    fun runUpdateCheck() {
        if (checking) return
        checking = true
        scope.launch {
            val res = AppUpdateChecker.checkLatestRelease(currentVersion)
            checking = false
            val next = res.fold(
                onSuccess = { info ->
                    if (info.hasUpdate) UpdateCheckUiState.Available(info)
                    else UpdateCheckUiState.UpToDate
                },
                onFailure = { err ->
                    UpdateCheckUiState.Error(err.message ?: "检查更新失败")
                }
            )
            lastResult = next
            resultState = next
        }
    }

    AppleSubPageScaffold(title = "关于 XWord", backLabel = "设置", onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Hero card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val iconShape = RoundedRectangle(18.dp)
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .shadow(
                            elevation = if (colors.isDark) 4.dp else 14.dp,
                            shape = iconShape,
                            ambientColor = Color.Black.copy(alpha = 0.14f),
                            spotColor = Color.Black.copy(alpha = 0.14f)
                        )
                        .clip(iconShape)
                        .background(
                            Brush.linearGradient(
                                listOf(Color.White, Color(0xFFECEEF4))
                            )
                        )
                        .border(0.6.dp, Color.Black.copy(alpha = 0.06f), iconShape),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_fg),
                        contentDescription = "XWord 图标",
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Spacer(Modifier.height(14.dp))

                BasicText(
                    text = "XWord",
                    style = TextStyle(
                        color = colors.label,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp
                    )
                )
                Spacer(Modifier.height(4.dp))
                BasicText(
                    text = "版本 v$currentVersion",
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 13.5.sp)
                )
                Spacer(Modifier.height(4.dp))
                BasicText(
                    text = "刷 X 划词查词、原句收藏与艾宾浩斯复习",
                    style = TextStyle(color = colors.tertiaryLabel, fontSize = 12.5.sp)
                )
            }

            // Version update card
            Column {
                AppleSectionHeader(title = "版本更新")
                AppleCard(modifier = Modifier.fillMaxWidth().animateContentSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !checking) { runUpdateCheck() }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = "检查更新",
                            style = TextStyle(
                                color = if (checking) colors.secondaryLabel else colors.label,
                                fontSize = 15.5.sp
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        BasicText(
                            text = if (checking) "检查中…" else "v$currentVersion",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 14.sp),
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        Image(
                            imageVector = AppleIcons.ChevronRight,
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(colors.tertiaryLabel),
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    AnimatedVisibility(
                        visible = resultState != null,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        val state = resultState ?: lastResult
                        Column(modifier = Modifier.fillMaxWidth()) {
                            AppleHairlineDivider()
                            when (state) {
                                is UpdateCheckUiState.Available -> {
                                    val info = state.info
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(colors.green)
                                            )
                                            Spacer(Modifier.width(7.dp))
                                            BasicText(
                                                text = "发现新版本 ${info.tagName}",
                                                style = TextStyle(
                                                    color = colors.green,
                                                    fontSize = 14.5.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            )
                                        }
                                        val notes = info.body.trim().take(360)
                                        if (notes.isNotEmpty()) {
                                            BasicText(
                                                text = notes,
                                                style = TextStyle(
                                                    color = colors.secondaryLabel,
                                                    fontSize = 12.5.sp,
                                                    lineHeight = 18.sp
                                                )
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(Capsule())
                                                    .background(colors.accent)
                                                    .clickable {
                                                        openExternalUrl(context, info.apkDownloadUrl ?: info.htmlUrl)
                                                    }
                                                    .padding(vertical = 10.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                BasicText(
                                                    text = "直接下载 APK",
                                                    style = TextStyle(
                                                        color = Color.White,
                                                        fontSize = 13.5.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(Capsule())
                                                    .background(colors.secondaryFill)
                                                    .clickable { openExternalUrl(context, info.htmlUrl) }
                                                    .padding(vertical = 10.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                BasicText(
                                                    text = "前往发布页",
                                                    style = TextStyle(
                                                        color = colors.label,
                                                        fontSize = 13.5.sp,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }

                                UpdateCheckUiState.UpToDate -> {
                                    BasicText(
                                        text = "当前已是最新版本（v$currentVersion）",
                                        style = TextStyle(
                                            color = colors.green,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp)
                                    )
                                }

                                is UpdateCheckUiState.Error -> {
                                    BasicText(
                                        text = state.message,
                                        style = TextStyle(
                                            color = colors.red,
                                            fontSize = 13.sp,
                                            lineHeight = 18.sp
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Open source & project links
            Column {
                AppleSectionHeader(title = "开源与项目")
                AppleCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { openExternalUrl(context, AppUpdateChecker.REPO_URL) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = "GitHub 主页",
                            style = TextStyle(color = colors.label, fontSize = 15.5.sp),
                            modifier = Modifier.weight(1f)
                        )
                        BasicText(
                            text = "${AppUpdateChecker.REPO_OWNER}/${AppUpdateChecker.REPO_NAME}",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 14.sp),
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        Image(
                            imageVector = AppleIcons.ChevronRight,
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(colors.tertiaryLabel),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    AppleHairlineDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { openExternalUrl(context, AppUpdateChecker.RELEASES_URL) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = "版本发布记录",
                            style = TextStyle(color = colors.label, fontSize = 15.5.sp),
                            modifier = Modifier.weight(1f)
                        )
                        BasicText(
                            text = "Releases",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 14.sp),
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        Image(
                            imageVector = AppleIcons.ChevronRight,
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(colors.tertiaryLabel),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    AppleHairlineDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = "开源协议",
                            style = TextStyle(color = colors.label, fontSize = 15.5.sp),
                            modifier = Modifier.weight(1f)
                        )
                        BasicText(
                            text = "MIT License",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 14.sp)
                        )
                    }
                }
            }
        }
    }
}

private fun openExternalUrl(context: Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Throwable) {
        Toast.makeText(context, "未找到可用浏览器打开链接", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun WordDetailSubPage(
    entry: VocabEntry,
    backLabel: String,
    onBack: () -> Unit,
    onSpeakWord: (String) -> Unit,
    onSpeakSentence: (String) -> Unit,
    onLookupSibling: (word: String, sentence: String) -> Unit,
    onToggleMastered: () -> Unit,
    onSaveUserNote: (String) -> Unit,
    onAiNoteUpdated: () -> Unit,
    onPushToAnkiDroid: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = AppleTheme.colors
    val app = XWordApp.instance

    var noteDraft by remember(entry.id) { mutableStateOf(entry.userNote) }
    var aiLoading by remember(entry.id) { mutableStateOf(false) }
    var localAiNote by remember(entry.id, entry.aiNote) { mutableStateOf(entry.aiNote) }
    var deleting by remember(entry.id) { mutableStateOf(false) }

    val sentences = entry.sentences.ifEmpty {
        if (entry.contextSentence.isNotBlank()) {
            listOf(SentenceItem(0L, entry.contextSentence, "", entry.updatedAt))
        } else emptyList()
    }

    // Silently prefetch primary sentence audio when opening word detail so tapping "朗读" is instant
    androidx.compose.runtime.LaunchedEffect(entry.id) {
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
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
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

            // Linked Sentences (clean, NO @author!)
            if (sentences.isNotEmpty()) {
                Column {
                    AppleSectionHeader(title = "例句 (${sentences.size})")
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        sentences.forEach { s ->
                            val sibWords = s.linkedWords.filter { !it.word.equals(entry.word, ignoreCase = true) }
                            AppleCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
                                Column(modifier = Modifier.padding(15.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        BasicText(
                                            text = "例句",
                                            style = TextStyle(color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                            modifier = Modifier.weight(1f)
                                        )
                                        SentenceSpeakPill(
                                            text = s.text,
                                            idleLabel = "朗读",
                                            onClick = { onSpeakSentence(s.text) }
                                        )
                                    }
                                    Spacer(Modifier.height(7.dp))
                                    BasicText(
                                        text = ComposeHighlightUtil.highlightPrimaryAndSiblings(
                                            sentence = s.text,
                                            primaryWord = entry.word,
                                            siblingWords = sibWords.map { it.word },
                                            primaryColor = colors.accent,
                                            primaryBg = colors.accent.copy(alpha = 0.16f),
                                            siblingColor = colors.orange,
                                            siblingBg = colors.orange.copy(alpha = 0.12f)
                                        ),
                                        style = TextStyle(color = colors.label, fontSize = 14.5.sp, lineHeight = 22.sp)
                                    )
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
                                                        .clickable { onLookupSibling(sib.word, s.text) }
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
                                    Toast.makeText(context, "请先在「设置 → AI 语境解析」配置接口", Toast.LENGTH_LONG).show()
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
                                        withContext(Dispatchers.IO) {
                                            app.vocabRepo.updateAiNote(entry.word, text)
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

            // Personal note
            Column {
                AppleSectionHeader(title = "记忆笔记")
                AppleCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedRectangle(12.dp))
                                .background(colors.secondaryFill)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            if (noteDraft.isEmpty()) {
                                BasicText(
                                    text = "添加记忆技巧、搭配或心得...",
                                    style = TextStyle(color = colors.tertiaryLabel, fontSize = 14.sp)
                                )
                            }
                            BasicTextField(
                                value = noteDraft,
                                onValueChange = { noteDraft = it },
                                textStyle = TextStyle(color = colors.label, fontSize = 14.sp),
                                cursorBrush = SolidColor(colors.accent),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(Capsule())
                                .background(colors.accent.copy(alpha = 0.14f))
                                .clickable { onSaveUserNote(noteDraft) }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            BasicText(
                                text = "保存",
                                style = TextStyle(color = colors.accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                }
            }

            // Actions
            val ankiInstalled = remember { AnkiDroidSync.isAnkiDroidAvailable(context) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(Capsule())
                        .background(if (entry.mastered) colors.secondaryFill else colors.green.copy(alpha = 0.15f))
                        .clickable(onClick = onToggleMastered)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = if (entry.mastered) "标为待复习" else "标为已掌握",
                        style = TextStyle(
                            color = if (entry.mastered) colors.label else colors.green,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    )
                }
                if (ankiInstalled) {
                    Box(
                        modifier = Modifier
                            .clip(Capsule())
                            .background(colors.accent.copy(alpha = 0.14f))
                            .clickable(onClick = onPushToAnkiDroid)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        BasicText(
                            text = "推至 Anki",
                            style = TextStyle(color = colors.accent, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(Capsule())
                        .background(colors.red.copy(alpha = 0.13f))
                        .clickable(enabled = !deleting) {
                            deleting = true
                            onDelete()
                        }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = "删除",
                        style = TextStyle(color = colors.red, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }
    }
}

@Composable
fun UnifiedSearchSubPage(
    allWords: List<VocabEntry>,
    onBack: () -> Unit,
    onLookupDictionary: (String) -> Unit,
    onSelectSavedWord: (VocabEntry) -> Unit
) {
    val colors = AppleTheme.colors
    var query by remember { mutableStateOf("") }

    val matches = remember(query, allWords) {
        val q = query.trim()
        if (q.isEmpty()) {
            allWords.take(10)
        } else {
            allWords.filter { e ->
                e.word.contains(q, ignoreCase = true) ||
                    e.translation.contains(q, ignoreCase = true) ||
                    e.contextSentence.contains(q, ignoreCase = true)
            }.take(25)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Inline iOS search bar header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedRectangle(13.dp))
                    .background(colors.secondaryFill)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    imageVector = AppleIcons.Search,
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(colors.secondaryLabel),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        BasicText(
                            text = "搜索词本或查新词...",
                            style = TextStyle(color = colors.tertiaryLabel, fontSize = 15.sp)
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = colors.label, fontSize = 15.sp),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (query.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(19.dp)
                            .clip(CircleShape)
                            .background(colors.tertiaryLabel.copy(alpha = 0.4f))
                            .clickable { query = "" },
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            imageVector = AppleIcons.Close,
                            contentDescription = "清除",
                            colorFilter = ColorFilter.tint(Color.White),
                            modifier = Modifier.size(11.dp)
                        )
                    }
                }
            }

            BasicText(
                text = "取消",
                style = TextStyle(color = colors.accent, fontSize = 16.sp, fontWeight = FontWeight.Medium),
                modifier = Modifier
                    .clickable(onClick = onBack)
                    .padding(horizontal = 4.dp, vertical = 6.dp)
            )
        }

        AppleHairlineDivider(startIndent = 0.dp)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (query.trim().isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(Capsule())
                        .background(colors.accent)
                        .clickable { onLookupDictionary(query.trim()) }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = "在词典中查询「${query.trim()}」",
                        style = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    )
                }
            }

            if (matches.isNotEmpty()) {
                Column {
                    AppleSectionHeader(title = if (query.isBlank()) "最近收录" else "词本匹配 (${matches.size})")
                    AppleCard(modifier = Modifier.fillMaxWidth()) {
                        matches.forEachIndexed { idx, entry ->
                            val shortDef = entry.translation.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectSavedWord(entry) }
                                    .padding(horizontal = 16.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    BasicText(
                                        text = entry.word,
                                        style = TextStyle(color = colors.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    )
                                    BasicText(
                                        text = shortDef.ifBlank { "查看详情" },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp)
                                    )
                                }
                                BasicText(
                                    text = SrsScheduler.formatStatusBadge(entry),
                                    style = TextStyle(color = colors.tertiaryLabel, fontSize = 11.5.sp)
                                )
                            }
                            if (idx < matches.lastIndex) AppleHairlineDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubPageInputField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    isPassword: Boolean = false
) {
    val colors = AppleTheme.colors
    Column {
        BasicText(
            text = label,
            style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp, fontWeight = FontWeight.Medium),
            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedRectangle(12.dp))
                .background(colors.secondaryFill)
                .padding(horizontal = 12.dp, vertical = 11.dp)
        ) {
            if (value.isEmpty()) {
                BasicText(
                    text = placeholder,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.tertiaryLabel, fontSize = 13.5.sp)
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = colors.label, fontSize = 14.sp),
                cursorBrush = SolidColor(colors.accent),
                visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
