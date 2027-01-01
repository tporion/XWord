package com.xword.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.xword.app.XWordApp
import com.xword.app.data.VocabEntry
import com.xword.app.ui.apple.AppSubPage
import com.xword.app.ui.apple.AppleIcons
import com.xword.app.ui.apple.ApplePushNavigator
import com.xword.app.ui.apple.AppleShapes
import com.xword.app.ui.apple.AppleTheme
import com.xword.app.ui.apple.AppleThemeRoot
import com.xword.app.ui.apple.LiquidGlassCircleButton
import com.xword.app.ui.apple.LiquidGlassTab
import com.xword.app.ui.apple.LiquidGlassTabBar
import com.xword.app.ui.screens.AboutSubPage
import com.xword.app.ui.screens.AiConfigSubPage
import com.xword.app.ui.screens.CurveWordListSubPage
import com.xword.app.ui.screens.DailyLimitSubPage
import com.xword.app.ui.screens.ExportSubPage
import com.xword.app.ui.screens.FlashcardHomeScreen
import com.xword.app.ui.screens.MemoryCurveSubPage
import com.xword.app.ui.screens.ModuleInfoSubPage
import com.xword.app.ui.screens.PronunciationSubPage
import com.xword.app.ui.screens.ReminderTimeSubPage
import com.xword.app.ui.screens.SettingsScreen
import com.xword.app.ui.screens.UnifiedSearchSubPage
import com.xword.app.ui.screens.WordDetailSubPage
import com.xword.app.ui.screens.WordbookScreen
import com.xword.app.util.AnkiDroidSync
import com.xword.app.util.ExportFormat
import com.xword.app.util.VocabExporter

class MainActivity : ComponentActivity() {

    private lateinit var viewModel: MainViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        viewModel = ViewModelProvider(this)[MainViewModel::class.java]

        setContent {
            AppleThemeRoot {
                XWordAppleRoot(
                    viewModel = viewModel,
                    onSpeak = { text, isSentence, toggleIfActive ->
                        XWordApp.instance.speakWord(
                            text = text,
                            isSentence = isSentence,
                            toggleIfActive = toggleIfActive
                        )
                    },
                    onOpenPopup = { word, ctx, author -> launchPopup(word, ctx, author) }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::viewModel.isInitialized) {
            viewModel.refreshOnResume(force = false)
        }
    }

    override fun onStop() {
        super.onStop()
        XWordApp.instance.stopAudio()
    }

    private fun launchPopup(word: String, context: String, author: String) {
        startActivity(Intent(this, LookupPopupActivity::class.java).apply {
            action = "com.xword.app.ACTION_LOOKUP"
            putExtra("word", word)
            putExtra("context", context)
            putExtra("author", author)
        })
    }
}

@Composable
private fun XWordAppleRoot(
    viewModel: MainViewModel,
    onSpeak: (text: String, isSentence: Boolean, toggleIfActive: Boolean) -> Unit,
    onOpenPopup: (word: String, context: String, author: String) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val colors = AppleTheme.colors

    val selectedTab by viewModel.selectedTab.collectAsState()
    val subPageStack by viewModel.subPageStack.collectAsState()
    val hookActive by viewModel.hookActive.collectAsState()
    val homeState by viewModel.homeState.collectAsState()
    val wordbookState by viewModel.wordbookState.collectAsState()
    val allSummaries by viewModel.allSummaries.collectAsState()
    val curveData by viewModel.curveState.collectAsState()
    val activeWordDetail by viewModel.activeWordDetail.collectAsState()
    val settingsState by viewModel.settingsState.collectAsState()
    val undoDeleteBanner by viewModel.undoDeleteBanner.collectAsState()

    LaunchedEffect(viewModel) {
        viewModel.toastEvents.collect { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    // Notification runtime permission launcher (Android 13+)
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.setReminderEnabled(true)
        } else {
            viewModel.setReminderEnabled(false)
            Toast.makeText(context, "未授予通知权限，无法发送每日提醒", Toast.LENGTH_LONG).show()
        }
    }

    // SAF JSON Backup Import launcher
    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importBackupFromUri(uri)
        }
    }

    // AnkiDroid API permission launcher
    var pendingAnkiEntries by remember { mutableStateOf<List<VocabEntry>?>(null) }
    val ankiPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val toSync = pendingAnkiEntries
        pendingAnkiEntries = null
        if (granted && !toSync.isNullOrEmpty()) {
            viewModel.executeAnkiSync(toSync)
        } else if (!granted) {
            Toast.makeText(context, "未授予 AnkiDroid 数据库权限，无法直接写入", Toast.LENGTH_LONG).show()
        }
    }

    fun triggerAnkiSync(entries: List<VocabEntry>) {
        if (settingsState.ankiSyncing) {
            Toast.makeText(context, "正在同步到 AnkiDroid，请稍候…", Toast.LENGTH_SHORT).show()
            return
        }
        if (entries.isEmpty()) {
            Toast.makeText(context, "当前没有可同步的生词", Toast.LENGTH_SHORT).show()
            return
        }
        if (!AnkiDroidSync.isAnkiDroidAvailable(context)) {
            Toast.makeText(context, "未检测到 AnkiDroid，请先安装 AnkiDroid 或使用下方 .tsv 导出", Toast.LENGTH_LONG).show()
            return
        }
        if (!AnkiDroidSync.hasPermission(context)) {
            pendingAnkiEntries = entries
            ankiPermLauncher.launch(AnkiDroidSync.READ_WRITE_PERMISSION)
            return
        }
        viewModel.executeAnkiSync(entries)
    }

    val canvasBg = colors.background
    val backdrop = rememberLayerBackdrop {
        drawRect(canvasBg)
        drawContent()
    }
    val dockOffsetPx = with(density) { 120.dp.toPx() }
    val hideDockForSelection = selectedTab == 1 && wordbookState.selectionMode

    Box(modifier = Modifier.fillMaxSize()) {
        ApplePushNavigator(
            backStack = subPageStack,
            onPop = { viewModel.popSubPage() },
            baseContent = { coverProgress ->
                Box(modifier = Modifier.fillMaxSize()) {
                    // Recorded GPU backdrop layer for floating Liquid Glass dock
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .layerBackdrop(backdrop)
                            .background(canvasBg)
                    ) {
                        when (selectedTab) {
                            0 -> FlashcardHomeScreen(
                                sessionQueue = homeState.sessionQueue,
                                summary = homeState.summary,
                                totalVocabCount = homeState.totalVocabCount,
                                learningCount = homeState.learningCount,
                                isPracticeMode = homeState.isPracticeMode,
                                practiceTotal = homeState.practiceTotal,
                                autoSpeakOnFlashcard = homeState.autoSpeakOnFlashcard,
                                canUndo = homeState.canUndo,
                                cardTurnNonce = homeState.cardTurnNonce,
                                cardEnterMode = homeState.cardEnterMode,
                                hookActive = hookActive,
                                onSpeakWord = { word, toggle -> onSpeak(word, false, toggle) },
                                onSpeakSentence = { onSpeak(it, true, true) },
                                onRateCard = { card, rating -> viewModel.rateCard(card, rating) },
                                onUndoLast = { viewModel.undoLastReview() },
                                onAddExtraBatch = { viewModel.addExtraBatch(it) },
                                onStartPracticeMode = { viewModel.startPracticeMode() },
                                onExitPracticeMode = { viewModel.exitPracticeMode() },
                                onOpenMemoryCurve = { viewModel.pushSubPage(AppSubPage.MemoryCurve) },
                                onOpenWordDetail = { entry ->
                                    viewModel.pushSubPage(AppSubPage.WordDetail(entry.id, backLabel = "复习"))
                                },
                                onOpenPopup = onOpenPopup,
                                onGoToSettings = { viewModel.selectTab(2) }
                            )

                            1 -> WordbookScreen(
                                sections = wordbookState.sections,
                                flatItems = wordbookState.flatItems,
                                totalFilteredCount = wordbookState.totalFilteredCount,
                                useDateGrouping = wordbookState.useDateGrouping,
                                collapsedSections = wordbookState.collapsedSections,
                                stats = wordbookState.stats,
                                selectedFilter = wordbookState.selectedFilter,
                                selectedSort = wordbookState.selectedSort,
                                selectionMode = wordbookState.selectionMode,
                                selectedIds = wordbookState.selectedIds,
                                onToggleSection = { viewModel.toggleSectionCollapsed(it) },
                                onSelectFilter = { viewModel.selectFilter(it) },
                                onSelectSort = { viewModel.selectSort(it) },
                                onEnterSelection = { viewModel.enterSelectionMode(it) },
                                onToggleSelect = { viewModel.toggleWordSelection(it) },
                                onSelectAllVisible = { viewModel.selectAllVisible() },
                                onExitSelection = { viewModel.exitSelectionMode() },
                                onBatchMaster = { viewModel.batchMarkMastered(it) },
                                onBatchDelete = { viewModel.batchDeleteSelected() },
                                onSpeakWord = { onSpeak(it, false, true) },
                                onOpenWordDetail = { summary ->
                                    viewModel.pushSubPage(AppSubPage.WordDetail(summary.id, backLabel = "词本"))
                                }
                            )

                            else -> SettingsScreen(
                                hookActive = hookActive,
                                stats = wordbookState.stats,
                                dailyLimit = settingsState.dailyLimit,
                                reminderEnabled = settingsState.reminderEnabled,
                                reminderTimeLabel = "%02d:%02d".format(
                                    settingsState.reminderHour,
                                    settingsState.reminderMinute
                                ),
                                pronunciationLabel = settingsState.pronunciationLabel,
                                aiStatusLabel = settingsState.aiStatusLabel,
                                onOpenDailyLimit = { viewModel.pushSubPage(AppSubPage.DailyLimit) },
                                onToggleReminder = { enabled ->
                                    if (enabled) {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                            ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.POST_NOTIFICATIONS
                                            ) != PackageManager.PERMISSION_GRANTED
                                        ) {
                                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            viewModel.setReminderEnabled(true)
                                        }
                                    } else {
                                        viewModel.setReminderEnabled(false)
                                    }
                                },
                                onOpenReminderTime = { viewModel.pushSubPage(AppSubPage.ReminderTime) },
                                onOpenPronunciation = { viewModel.pushSubPage(AppSubPage.Pronunciation) },
                                onOpenModuleInfo = { viewModel.pushSubPage(AppSubPage.ModuleInfo) },
                                onOpenAiConfig = { viewModel.pushSubPage(AppSubPage.AiConfig) },
                                onOpenExport = { viewModel.pushSubPage(AppSubPage.Export) },
                                onOpenAbout = { viewModel.pushSubPage(AppSubPage.About) }
                            )
                        }
                    }

                    // ==================== FLOATING iOS 26 LIQUID GLASS DOCK ====================
                    if (coverProgress < 0.99f && !hideDockForSelection) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .graphicsLayer {
                                    translationY = dockOffsetPx * coverProgress
                                    alpha = (1f - coverProgress).coerceIn(0f, 1f)
                                }
                                .navigationBarsPadding()
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val tabIconColor = colors.label

                            LiquidGlassTabBar(
                                selectedTabIndex = { selectedTab },
                                onTabSelected = { viewModel.selectTab(it) },
                                backdrop = backdrop,
                                tabsCount = 3,
                                modifier = Modifier.weight(1f)
                            ) {
                                LiquidGlassTab(onClick = { viewModel.selectTab(0) }) {
                                    Image(
                                        imageVector = if (selectedTab == 0) AppleIcons.CardsFilled else AppleIcons.Cards,
                                        contentDescription = "复习",
                                        colorFilter = ColorFilter.tint(if (selectedTab == 0) colors.accent else tabIconColor),
                                        modifier = Modifier.size(22.dp)
                                    )
                                    BasicText(
                                        text = "复习",
                                        style = TextStyle(
                                            color = if (selectedTab == 0) colors.accent else tabIconColor,
                                            fontSize = 11.sp,
                                            fontWeight = if (selectedTab == 0) FontWeight.SemiBold else FontWeight.Medium
                                        )
                                    )
                                }

                                LiquidGlassTab(onClick = { viewModel.selectTab(1) }) {
                                    Image(
                                        imageVector = if (selectedTab == 1) AppleIcons.BookFilled else AppleIcons.Book,
                                        contentDescription = "词本",
                                        colorFilter = ColorFilter.tint(if (selectedTab == 1) colors.accent else tabIconColor),
                                        modifier = Modifier.size(22.dp)
                                    )
                                    BasicText(
                                        text = "词本",
                                        style = TextStyle(
                                            color = if (selectedTab == 1) colors.accent else tabIconColor,
                                            fontSize = 11.sp,
                                            fontWeight = if (selectedTab == 1) FontWeight.SemiBold else FontWeight.Medium
                                        )
                                    )
                                }

                                LiquidGlassTab(onClick = { viewModel.selectTab(2) }) {
                                    Image(
                                        imageVector = AppleIcons.Settings,
                                        contentDescription = "设置",
                                        colorFilter = ColorFilter.tint(if (selectedTab == 2) colors.accent else tabIconColor),
                                        modifier = Modifier.size(22.dp)
                                    )
                                    BasicText(
                                        text = "设置",
                                        style = TextStyle(
                                            color = if (selectedTab == 2) colors.accent else tabIconColor,
                                            fontSize = 11.sp,
                                            fontWeight = if (selectedTab == 2) FontWeight.SemiBold else FontWeight.Medium
                                        )
                                    )
                                }
                            }

                            LiquidGlassCircleButton(
                                onClick = { viewModel.pushSubPage(AppSubPage.Search) },
                                backdrop = backdrop,
                                size = 62.dp
                            ) {
                                Image(
                                    imageVector = AppleIcons.Search,
                                    contentDescription = "搜词与查词",
                                    colorFilter = ColorFilter.tint(tabIconColor),
                                    modifier = Modifier.size(23.dp)
                                )
                            }
                        }
                    }
                }
            },
            subPageContent = { page ->
                when (page) {
                    AppSubPage.DailyLimit -> DailyLimitSubPage(
                        currentLimit = settingsState.dailyLimit,
                        onSelect = { viewModel.setDailyLimit(it) },
                        onBack = { viewModel.popSubPage(page) }
                    )

                    AppSubPage.ReminderTime -> ReminderTimeSubPage(
                        currentHour = settingsState.reminderHour,
                        currentMinute = settingsState.reminderMinute,
                        onSelectTime = { h, m -> viewModel.setReminderTime(h, m) },
                        onBack = { viewModel.popSubPage(page) }
                    )

                    AppSubPage.Pronunciation -> PronunciationSubPage(
                        onSaved = { viewModel.syncSettingsLabels() },
                        onBack = { viewModel.popSubPage(page) }
                    )

                    AppSubPage.AiConfig -> AiConfigSubPage(
                        onSaved = { viewModel.syncSettingsLabels() },
                        onBack = { viewModel.popSubPage(page) }
                    )

                    AppSubPage.Export -> ExportSubPage(
                        stats = wordbookState.stats,
                        onlyLearning = settingsState.exportOnlyLearning,
                        importingBackup = settingsState.importingBackup,
                        onOnlyLearningChange = { viewModel.setExportOnlyLearning(it) },
                        onExportJsonBackup = {
                            viewModel.prepareJsonBackupFile { file ->
                                VocabExporter.launchShareIntent(context, file, ExportFormat.JSON_BACKUP)
                            }
                        },
                        onImportJsonBackup = {
                            if (!settingsState.importingBackup) {
                                importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            }
                        },
                        onSyncAnkiDroid = {
                            viewModel.loadEntriesForAnki(settingsState.exportOnlyLearning) { entries ->
                                triggerAnkiSync(entries)
                            }
                        },
                        onExport = { fmt, asFile ->
                            viewModel.prepareExport(
                                format = fmt,
                                onlyLearning = settingsState.exportOnlyLearning,
                                asFile = asFile,
                                onFileReady = { file -> VocabExporter.launchShareIntent(context, file, fmt) }
                            )
                        },
                        onBack = { viewModel.popSubPage(page) }
                    )

                    AppSubPage.ModuleInfo -> ModuleInfoSubPage(
                        hookActive = hookActive,
                        onTestPopup = {
                            onOpenPopup(
                                "volume",
                                "I'd be disappointed if solar didn't begin volume production within 12 months",
                                ""
                            )
                        },
                        onBack = { viewModel.popSubPage(page) }
                    )

                    AppSubPage.About -> AboutSubPage(
                        onBack = { viewModel.popSubPage(page) }
                    )

                    AppSubPage.MemoryCurve -> MemoryCurveSubPage(
                        data = curveData,
                        onOpenWordDetail = { summary ->
                            viewModel.pushSubPage(AppSubPage.WordDetail(summary.id, backLabel = "曲线"))
                        },
                        onOpenCurveWordList = { title, stageFilter, dayOffset ->
                            viewModel.pushSubPage(AppSubPage.CurveWordList(title, stageFilter, dayOffset))
                        },
                        onBack = { viewModel.popSubPage(page) }
                    )

                    is AppSubPage.CurveWordList -> {
                        val words = remember(curveData, page.stageFilter, page.dayOffset) {
                            when {
                                page.stageFilter != null ->
                                    curveData.stageBuckets.firstOrNull { it.stage == page.stageFilter }?.words.orEmpty()
                                page.dayOffset != null ->
                                    curveData.upcoming7Days.firstOrNull { it.dayOffset == page.dayOffset }?.words.orEmpty()
                                else -> emptyList()
                            }
                        }
                        CurveWordListSubPage(
                            title = page.title,
                            words = words,
                            onOpenWordDetail = { summary ->
                                viewModel.pushSubPage(AppSubPage.WordDetail(summary.id, backLabel = "列表"))
                            },
                            onSpeakWord = { onSpeak(it, false, true) },
                            onBack = { viewModel.popSubPage(page) }
                        )
                    }

                    AppSubPage.Search -> UnifiedSearchSubPage(
                        allSummaries = allSummaries,
                        onBack = { viewModel.popSubPage(page) },
                        onLookupDictionary = { word ->
                            viewModel.popSubPage(AppSubPage.Search)
                            onOpenPopup(word, "", "")
                        },
                        onSelectSavedWord = { summary ->
                            viewModel.pushSubPage(AppSubPage.WordDetail(summary.id, backLabel = "搜词"))
                        }
                    )

                    is AppSubPage.WordDetail -> {
                        val entry = activeWordDetail?.takeIf { it.id == page.wordId }
                        if (entry != null) {
                            WordDetailSubPage(
                                entry = entry,
                                backLabel = page.backLabel,
                                onBack = { viewModel.popSubPage(page) },
                                onSpeakWord = { onSpeak(it, false, true) },
                                onSpeakSentence = { onSpeak(it, true, true) },
                                onLookupSibling = { word, sentence ->
                                    onOpenPopup(word, sentence, "")
                                },
                                onSaveSentenceTranslation = { sentenceId, sentenceText, translation, source ->
                                    viewModel.saveSentenceTranslation(
                                        sentenceId = sentenceId,
                                        sentenceText = sentenceText,
                                        vocabId = entry.id,
                                        translation = translation,
                                        source = source
                                    )
                                },
                                onAiNoteUpdated = { viewModel.onAiNoteUpdated() },
                                onPushToAnkiDroid = { triggerAnkiSync(listOf(entry)) }
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(colors.background)
                            )
                        }
                    }
                }
            }
        )

        // Floating Undo Delete Pill (4.5s window above dock / bottom safe area)
        val banner = undoDeleteBanner
        AnimatedVisibility(
            visible = banner != null,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    bottom = if (subPageStack.isEmpty() && !hideDockForSelection) 92.dp else 20.dp
                )
        ) {
            if (banner != null) {
                Row(
                    modifier = Modifier
                        .shadow(
                            elevation = if (colors.isDark) 8.dp else 14.dp,
                            shape = AppleShapes.Pill,
                            ambientColor = Color.Black.copy(alpha = 0.22f),
                            spotColor = Color.Black.copy(alpha = 0.22f)
                        )
                        .clip(AppleShapes.Pill)
                        .background(if (colors.isDark) Color(0xFF2C2C2E) else Color(0xFF1C1C1E))
                        .border(0.6.dp, Color.White.copy(alpha = 0.14f), AppleShapes.Pill)
                        .padding(start = 18.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicText(
                        text = banner.message,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(12.dp))
                    Box(
                        modifier = Modifier
                            .clip(AppleShapes.Pill)
                            .background(colors.accent)
                            .clickable { viewModel.undoDelete() }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        BasicText(
                            text = "撤销",
                            maxLines = 1,
                            style = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
            }
        }
    }
}
