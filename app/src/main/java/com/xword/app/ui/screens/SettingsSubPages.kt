package com.xword.app.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import com.xword.app.XWordApp
import com.xword.app.data.AiProtocol
import com.xword.app.data.NeuralVoice
import com.xword.app.data.OnlineDictService
import com.xword.app.data.TranslationEngine
import com.xword.app.data.TtsScope
import com.xword.app.ui.apple.AppleCard
import com.xword.app.ui.apple.AppleHairlineDivider
import com.xword.app.ui.apple.AppleIcons
import com.xword.app.ui.apple.AppleSectionHeader
import com.xword.app.ui.apple.AppleSegmentedControl
import com.xword.app.ui.apple.AppleSubPageScaffold
import com.xword.app.ui.apple.AppleSwitch
import com.xword.app.ui.apple.AppleTheme
import com.xword.app.util.WordAudioPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings secondary pages: DailyLimit, ReminderTime, Pronunciation, AiConfig, ModuleInfo.
 * Larger dedicated screens (MemoryCurve, WordDetail, UnifiedSearch, Export, About) live in their own files.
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
                text = "按艾宾浩斯遗忘曲线优先安排到期词，完成后可随时加练或自由巩固。",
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
    var autoSpeakCard by remember { mutableStateOf(prefs.autoSpeakOnFlashcard) }

    val cacheLimitOptions = listOf(30, 50, 100, 0)
    val cacheLimitLabels = listOf("30 MB", "50 MB", "100 MB", "不限")
    var cacheLimitIndex by remember {
        mutableIntStateOf(cacheLimitOptions.indexOf(prefs.audioCacheLimitMb).let { if (it >= 0) it else 1 })
    }
    var cacheStats by remember { mutableStateOf(WordAudioPlayer.AudioCacheStats(0, 0L)) }

    // Load disk cache stats off the main UI thread
    LaunchedEffect(Unit) {
        cacheStats = withContext(Dispatchers.IO) {
            XWordApp.instance.audioPlayer.getCacheStats()
        }
    }

    var loadingVoice by remember { mutableStateOf<NeuralVoice?>(null) }
    var auditionJob by remember { mutableStateOf<Job?>(null) }
    var errorBanner by remember { mutableStateOf<String?>(null) }
    var lastError by remember { mutableStateOf("") }

    fun auditionVoice(voice: NeuralVoice) {
        auditionJob?.cancel()
        loadingVoice = null
        errorBanner = null
        auditionJob = scope.launch {
            val indicatorJob = launch {
                delay(150L)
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
            } catch (e: CancellationException) {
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

                    AppleHairlineDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                autoSpeakCard = !autoSpeakCard
                                prefs.autoSpeakOnFlashcard = autoSpeakCard
                                onSaved()
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            BasicText(
                                text = "切复习卡片时自动读单词",
                                style = TextStyle(color = colors.label, fontSize = 15.5.sp)
                            )
                            BasicText(
                                text = "刷磁卡进入下一张时自动播放英语读音",
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        AppleSwitch(
                            checked = autoSpeakCard,
                            onCheckedChange = { checked ->
                                autoSpeakCard = checked
                                prefs.autoSpeakOnFlashcard = checked
                                onSaved()
                            }
                        )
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
 * Uses modern state-based BasicTextField / BasicSecureTextField with zero deprecation warnings.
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
    val draftUrls = remember {
        mutableStateMapOf<AiProtocol, String>().apply {
            protocols.forEach { put(it, prefs.getAiBaseUrl(it)) }
        }
    }
    val draftKeys = remember {
        mutableStateMapOf<AiProtocol, String>().apply {
            protocols.forEach { put(it, prefs.getAiApiKey(it)) }
        }
    }
    val draftModels = remember {
        mutableStateMapOf<AiProtocol, String>().apply {
            protocols.forEach { put(it, prefs.getAiModel(it)) }
        }
    }
    val initialProtocol = protocols[protocolIndex]
    val baseUrlState = rememberTextFieldState(initialText = draftUrls[initialProtocol].orEmpty())
    val apiKeyState = rememberTextFieldState(initialText = draftKeys[initialProtocol].orEmpty())
    val modelState = rememberTextFieldState(initialText = draftModels[initialProtocol].orEmpty())
    var aiAuto by remember { mutableStateOf(prefs.aiAutoExplain) }

    val translationEngines = TranslationEngine.entries
    var translationEngineIndex by remember {
        mutableIntStateOf(
            translationEngines.indexOfFirst { it.id == prefs.defaultTranslationEngine }.coerceAtLeast(0)
        )
    }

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
        title = "AI 服务",
        backLabel = "设置",
        onBack = onBack,
        trailing = {
            BasicText(
                text = "保存",
                style = TextStyle(color = colors.accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                modifier = Modifier
                    .clickable {
                        draftUrls[selectedProtocol] = baseUrlState.text.toString()
                        draftKeys[selectedProtocol] = apiKeyState.text.toString()
                        draftModels[selectedProtocol] = modelState.text.toString()
                        protocols.forEach { protocol ->
                            prefs.saveAiProfile(
                                protocol = protocol,
                                baseUrl = draftUrls[protocol].orEmpty(),
                                apiKey = draftKeys[protocol].orEmpty(),
                                model = draftModels[protocol].orEmpty()
                            )
                        }
                        prefs.aiProtocol = selectedProtocol.id
                        prefs.aiAutoExplain = aiAuto
                        prefs.defaultTranslationEngine = translationEngines[translationEngineIndex].id
                        onSaved()
                        Toast.makeText(context, "AI 服务配置已保存", Toast.LENGTH_SHORT).show()
                        onBack()
                    }
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            BasicText(
                text = "离线已内置 30 万+ 词库与短语；三种协议配置彼此独立保存，用于语境解析与例句 AI 翻译。",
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
                                if (idx != protocolIndex) {
                                    val prev = protocols[protocolIndex]
                                    draftUrls[prev] = baseUrlState.text.toString()
                                    draftKeys[prev] = apiKeyState.text.toString()
                                    draftModels[prev] = modelState.text.toString()

                                    val next = protocols[idx]
                                    val nextUrl = draftUrls[next].orEmpty()
                                    val nextKey = draftKeys[next].orEmpty()
                                    val nextModel = draftModels[next].orEmpty()
                                    baseUrlState.edit { replace(0, length, nextUrl) }
                                    apiKeyState.edit { replace(0, length, nextKey) }
                                    modelState.edit { replace(0, length, nextModel) }

                                    protocolIndex = idx
                                    fetchedModels = emptyList()
                                    statusBanner = null
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    SubPageInputField(
                        label = "API Base URL",
                        state = baseUrlState,
                        placeholder = urlPlaceholder
                    )

                    SubPageInputField(
                        label = "API Key",
                        state = apiKeyState,
                        placeholder = keyPlaceholder,
                        isPassword = true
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
                                if (modelState.text.isEmpty()) {
                                    BasicText(
                                        text = "手填模型 ID 或点右侧拉取",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = TextStyle(color = colors.tertiaryLabel, fontSize = 13.5.sp)
                                    )
                                }
                                BasicTextField(
                                    state = modelState,
                                    lineLimits = TextFieldLineLimits.SingleLine,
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
                                                selectedProtocol,
                                                baseUrlState.text.toString(),
                                                apiKeyState.text.toString()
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
                                val currentModel = modelState.text.toString()
                                fetchedModels.take(40).forEachIndexed { idx, id ->
                                    val selected = id == currentModel
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                modelState.edit { replace(0, length, id) }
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
                            text = "关闭则仅在手动点击语境解析时调用",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    AppleSwitch(checked = aiAuto, onCheckedChange = { aiAuto = it })
                }
            }

            Column {
                AppleSectionHeader(title = "例句默认翻译")
                AppleCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppleSegmentedControl(
                            items = translationEngines.map { it.label },
                            selectedIndex = translationEngineIndex,
                            onSelect = { translationEngineIndex = it },
                            modifier = Modifier.fillMaxWidth()
                        )
                        BasicText(
                            text = if (translationEngines[translationEngineIndex] == TranslationEngine.AI) {
                                "在单词详情页默认调用当前启用的 AI 服务翻译例句；未配置时自动回退谷歌翻译。"
                            } else {
                                "免配置使用谷歌翻译；若已配置 AI 服务，可在译文下方一键切换对比。"
                            },
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp, lineHeight = 17.sp),
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                    }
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
                                selectedProtocol,
                                baseUrlState.text.toString(),
                                apiKeyState.text.toString(),
                                modelState.text.toString()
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

@Composable
private fun SubPageInputField(
    label: String,
    state: TextFieldState,
    placeholder: String,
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
            if (state.text.isEmpty()) {
                BasicText(
                    text = placeholder,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.tertiaryLabel, fontSize = 13.5.sp)
                )
            }
            if (isPassword) {
                BasicSecureTextField(
                    state = state,
                    textObfuscationMode = TextObfuscationMode.Hidden,
                    textStyle = TextStyle(color = colors.label, fontSize = 14.sp),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                BasicTextField(
                    state = state,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = TextStyle(color = colors.label, fontSize = 14.sp),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
