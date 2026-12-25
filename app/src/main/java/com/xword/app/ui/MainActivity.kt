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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.xword.app.XWordApp
import com.xword.app.data.NeuralVoice
import com.xword.app.data.Prefs
import com.xword.app.data.ReviewRating
import com.xword.app.data.ReviewUndoSnapshot
import com.xword.app.data.TodayReviewSummary
import com.xword.app.data.VocabEntry
import com.xword.app.data.VocabFilter
import com.xword.app.data.VocabStats
import com.xword.app.ui.apple.AppSubPage
import com.xword.app.ui.apple.AppleIcons
import com.xword.app.ui.apple.ApplePushNavigator
import com.xword.app.ui.apple.AppleTheme
import com.xword.app.ui.apple.AppleThemeRoot
import com.xword.app.ui.apple.LiquidGlassCircleButton
import com.xword.app.ui.apple.LiquidGlassTab
import com.xword.app.ui.apple.LiquidGlassTabBar
import com.xword.app.ui.screens.AboutSubPage
import com.xword.app.ui.screens.AiConfigSubPage
import com.xword.app.ui.screens.CardEnterMode
import com.xword.app.ui.screens.DailyLimitSubPage
import com.xword.app.ui.screens.ExportSubPage
import com.xword.app.ui.screens.FlashcardHomeScreen
import com.xword.app.ui.screens.ModuleInfoSubPage
import com.xword.app.ui.screens.PronunciationSubPage
import com.xword.app.ui.screens.ReminderTimeSubPage
import com.xword.app.ui.screens.SettingsScreen
import com.xword.app.ui.screens.UnifiedSearchSubPage
import com.xword.app.ui.screens.WordDetailSubPage
import com.xword.app.ui.screens.WordbookScreen
import com.xword.app.util.AnkiDroidSync
import com.xword.app.util.ReviewReminderManager
import com.xword.app.util.VocabExporter
import com.xword.app.xposed.XWordHookStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            AppleThemeRoot {
                XWordAppleRoot(
                    refreshSignal = resumeTick.intValue,
                    onSpeak = { text, isSentence ->
                        XWordApp.instance.speakWord(text, isSentence = isSentence)
                    },
                    onOpenPopup = { word, ctx, author -> launchPopup(word, ctx, author) }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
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
    refreshSignal: Int,
    onSpeak: (text: String, isSentence: Boolean) -> Unit,
    onOpenPopup: (word: String, context: String, author: String) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val app = XWordApp.instance
    val prefs = app.prefs
    val colors = AppleTheme.colors

    // Tab 0 = 首页 SRS 磁卡复习, Tab 1 = 词本, Tab 2 = 设置
    var selectedTab by remember { mutableIntStateOf(0) }
    var vocabList by remember { mutableStateOf<List<VocabEntry>>(emptyList()) }
    var allVocabList by remember { mutableStateOf<List<VocabEntry>>(emptyList()) }
    var stats by remember { mutableStateOf(VocabStats(0, 0, 0, 0, 0, 0)) }
    var hookActive by remember { mutableStateOf(XWordHookStatus.isModuleActive()) }

    // Scientific SRS Session Queue & Daily Goal state
    var dailyLimit by remember { mutableIntStateOf(prefs.dailyReviewLimit) }
    var extraBatchBonus by remember { mutableIntStateOf(0) }
    var sessionQueue by remember { mutableStateOf<List<VocabEntry>>(emptyList()) }
    var todaySummary by remember { mutableStateOf(TodayReviewSummary(0, 0, dailyLimit, 0)) }
    var lastUndoSnapshot by remember { mutableStateOf<ReviewUndoSnapshot?>(null) }
    var cardTurnNonce by remember { mutableIntStateOf(0) }
    var cardEnterMode by remember { mutableStateOf(CardEnterMode.NONE) }
    val dbMutex = remember { Mutex() }

    // Reminder, Pronunciation & AI display states
    var reminderEnabled by remember { mutableStateOf(prefs.reminderEnabled) }
    var reminderHour by remember { mutableIntStateOf(prefs.reminderHour) }
    var reminderMinute by remember { mutableIntStateOf(prefs.reminderMinute) }
    var pronunciationLabel by remember { mutableStateOf(buildPronunciationLabel(prefs)) }
    var aiStatusLabel by remember { mutableStateOf(buildAiStatusLabel(prefs)) }

    // Wordbook filter & export states
    var selectedFilter by remember { mutableStateOf(VocabFilter.ALL) }
    var exportOnlyLearning by remember { mutableStateOf(true) }
    var localRefresh by remember { mutableIntStateOf(0) }
    var queueReloadTick by remember { mutableIntStateOf(0) }

    // Multi-level full-screen horizontal push & predictive-back stack
    var subPageStack by remember { mutableStateOf<List<AppSubPage>>(emptyList()) }

    fun pushSubPage(page: AppSubPage) {
        if (subPageStack.lastOrNull() == page) return
        subPageStack = subPageStack + page
    }

    fun popSubPage(expected: AppSubPage? = null) {
        if (subPageStack.isEmpty()) return
        if (expected != null && subPageStack.lastOrNull() != expected) return
        subPageStack = subPageStack.dropLast(1)
    }

    // Notification runtime permission launcher (Android 13+)
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            prefs.reminderEnabled = true
            reminderEnabled = true
            ReviewReminderManager.syncSchedule(context)
            Toast.makeText(context, "已开启每日 ${prefs.formattedReminderTime()} 复习提醒", Toast.LENGTH_SHORT).show()
        } else {
            prefs.reminderEnabled = false
            reminderEnabled = false
            Toast.makeText(context, "未授予通知权限，无法发送每日提醒", Toast.LENGTH_LONG).show()
        }
    }

    // AnkiDroid API permission launcher & sync helper (guarded against duplicate concurrent syncs)
    var pendingAnkiEntries by remember { mutableStateOf<List<VocabEntry>?>(null) }
    var ankiSyncing by remember { mutableStateOf(false) }

    fun executeAnkiSync(entries: List<VocabEntry>) {
        if (ankiSyncing) return
        ankiSyncing = true
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    AnkiDroidSync.syncEntries(context, entries)
                }
                res.onSuccess { sr ->
                    val msg = if (sr.skipped > 0) {
                        "已同步 ${sr.added} 词至 AnkiDroid「${sr.deckName}」（跳过 ${sr.skipped} 个重复词）"
                    } else {
                        "已同步 ${sr.added} 词至 AnkiDroid「${sr.deckName}」"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    Toast.makeText(context, err.message ?: "同步到 AnkiDroid 失败", Toast.LENGTH_LONG).show()
                }
            } finally {
                ankiSyncing = false
            }
        }
    }

    val ankiPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val toSync = pendingAnkiEntries
        pendingAnkiEntries = null
        if (granted && !toSync.isNullOrEmpty()) {
            executeAnkiSync(toSync)
        } else if (!granted) {
            Toast.makeText(context, "未授予 AnkiDroid 数据库权限，无法直接写入", Toast.LENGTH_LONG).show()
        }
    }

    fun triggerAnkiSync(entries: List<VocabEntry>) {
        if (ankiSyncing) {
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
        executeAnkiSync(entries)
    }

    fun reloadAll(alsoRebuildQueue: Boolean = false) {
        localRefresh++
        if (alsoRebuildQueue) queueReloadTick++
    }

    // Load wordbook, stats, and daily summary (serialized with DB writes via dbMutex)
    LaunchedEffect(refreshSignal, localRefresh, selectedFilter, dailyLimit) {
        hookActive = XWordHookStatus.isModuleActive()
        aiStatusLabel = buildAiStatusLabel(prefs)
        pronunciationLabel = buildPronunciationLabel(prefs)
        val result = dbMutex.withLock {
            withContext(Dispatchers.IO) {
                val filtered = app.vocabRepo.query(selectedFilter, "")
                val all = app.vocabRepo.query(VocabFilter.ALL, "")
                val st = app.vocabRepo.getStats()
                val sum = app.vocabRepo.getTodaySummary(dailyLimit)
                Triple(filtered to all, st, sum)
            }
        }
        vocabList = result.first.first
        allVocabList = result.first.second
        stats = result.second
        todaySummary = result.third
    }

    // Rebuild SRS session queue on resume, daily limit change, or extra batch request
    LaunchedEffect(refreshSignal, queueReloadTick, dailyLimit, extraBatchBonus) {
        val loadedQueue = dbMutex.withLock {
            withContext(Dispatchers.IO) {
                app.vocabRepo.queryTodayReviewQueue(dailyLimit, extraBatchBonus)
            }
        }
        cardEnterMode = CardEnterMode.NONE
        cardTurnNonce++
        sessionQueue = loadedQueue
        lastUndoSnapshot = null
    }

    val canvasBg = colors.background
    val backdrop = rememberLayerBackdrop {
        drawRect(canvasBg)
        drawContent()
    }

    val dockOffsetPx = with(density) { 120.dp.toPx() }

    ApplePushNavigator(
        backStack = subPageStack,
        onPop = { popSubPage() },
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
                            sessionQueue = sessionQueue,
                            summary = todaySummary,
                            totalVocabCount = stats.total,
                            canUndo = lastUndoSnapshot != null,
                            cardTurnNonce = cardTurnNonce,
                            cardEnterMode = cardEnterMode,
                            hookActive = hookActive,
                            onSpeakWord = { onSpeak(it, false) },
                            onSpeakSentence = { onSpeak(it, true) },
                            onRateCard = { card, rating ->
                                // Synchronous optimistic queue update prevents any post-swipe
                                // frame flash or lockup on the last remaining card.
                                val queueSnapshot = sessionQueue
                                val wasSingleCard = queueSnapshot.size == 1
                                val rest = queueSnapshot.filter { it.id != card.id }.toMutableList()
                                if (rating == ReviewRating.FORGOT) {
                                    val reinsertAt = minOf(3, rest.size)
                                    rest.add(reinsertAt, card.copy(stage = 0, mastered = false))
                                }

                                lastUndoSnapshot = ReviewUndoSnapshot(
                                    entryBefore = card,
                                    rating = rating,
                                    queueBefore = queueSnapshot
                                )
                                cardEnterMode = if (rating == ReviewRating.FORGOT && wasSingleCard) {
                                    CardEnterMode.REQUEUE_SAME
                                } else {
                                    CardEnterMode.PROMOTE
                                }
                                cardTurnNonce++
                                sessionQueue = rest

                                if (rating == ReviewRating.GOOD) {
                                    todaySummary = todaySummary.copy(
                                        reviewedToday = todaySummary.reviewedToday + 1,
                                        dueTotal = (todaySummary.dueTotal - 1).coerceAtLeast(0),
                                        streakDays = maxOf(todaySummary.streakDays, 1)
                                    )
                                }

                                scope.launch {
                                    dbMutex.withLock {
                                        withContext(Dispatchers.IO) {
                                            app.vocabRepo.recordReview(card.id, rating)
                                        }
                                    }
                                    reloadAll(alsoRebuildQueue = false)
                                }
                            },
                            onUndoLast = {
                                val snap = lastUndoSnapshot ?: return@FlashcardHomeScreen
                                lastUndoSnapshot = null
                                cardEnterMode = if (snap.rating == ReviewRating.GOOD) {
                                    CardEnterMode.UNDO_FROM_RIGHT
                                } else {
                                    CardEnterMode.UNDO_FROM_LEFT
                                }
                                cardTurnNonce++
                                sessionQueue = snap.queueBefore

                                if (snap.rating == ReviewRating.GOOD) {
                                    todaySummary = todaySummary.copy(
                                        reviewedToday = (todaySummary.reviewedToday - 1).coerceAtLeast(0),
                                        dueTotal = todaySummary.dueTotal + 1
                                    )
                                }

                                scope.launch {
                                    dbMutex.withLock {
                                        withContext(Dispatchers.IO) {
                                            app.vocabRepo.restoreReviewSnapshot(
                                                entryBefore = snap.entryBefore,
                                                decrementTodayLog = snap.rating == ReviewRating.GOOD
                                            )
                                        }
                                    }
                                    reloadAll(alsoRebuildQueue = false)
                                }
                            },
                            onAddExtraBatch = { count ->
                                extraBatchBonus += count
                            },
                            onOpenWordDetail = { entry ->
                                pushSubPage(AppSubPage.WordDetail(entry.id, backLabel = "复习"))
                            },
                            onOpenPopup = onOpenPopup,
                            onGoToSettings = { selectedTab = 2 }
                        )

                        1 -> WordbookScreen(
                            vocabList = vocabList,
                            stats = stats,
                            selectedFilter = selectedFilter,
                            onSelectFilter = { selectedFilter = it },
                            onSpeakWord = { onSpeak(it, false) },
                            onOpenWordDetail = { entry ->
                                pushSubPage(AppSubPage.WordDetail(entry.id, backLabel = "词本"))
                            }
                        )

                        else -> SettingsScreen(
                            hookActive = hookActive,
                            stats = stats,
                            dailyLimit = dailyLimit,
                            reminderEnabled = reminderEnabled,
                            reminderTimeLabel = "%02d:%02d".format(reminderHour, reminderMinute),
                            pronunciationLabel = pronunciationLabel,
                            aiStatusLabel = aiStatusLabel,
                            onOpenDailyLimit = { pushSubPage(AppSubPage.DailyLimit) },
                            onToggleReminder = { enabled ->
                                if (enabled) {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                    ) {
                                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        prefs.reminderEnabled = true
                                        reminderEnabled = true
                                        ReviewReminderManager.syncSchedule(context)
                                        Toast.makeText(context, "已开启每日 ${prefs.formattedReminderTime()} 复习提醒", Toast.LENGTH_SHORT).show()
                                    }
                                } else {
                                    prefs.reminderEnabled = false
                                    reminderEnabled = false
                                    ReviewReminderManager.cancel(context)
                                }
                            },
                            onOpenReminderTime = { pushSubPage(AppSubPage.ReminderTime) },
                            onOpenPronunciation = { pushSubPage(AppSubPage.Pronunciation) },
                            onOpenModuleInfo = { pushSubPage(AppSubPage.ModuleInfo) },
                            onOpenAiConfig = { pushSubPage(AppSubPage.AiConfig) },
                            onOpenExport = { pushSubPage(AppSubPage.Export) },
                            onOpenAbout = { pushSubPage(AppSubPage.About) }
                        )
                    }
                }

                // ==================== FLOATING iOS 26 LIQUID GLASS DOCK ====================
                if (coverProgress < 0.99f) {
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
                            onTabSelected = { selectedTab = it },
                            backdrop = backdrop,
                            tabsCount = 3,
                            modifier = Modifier.weight(1f)
                        ) {
                            LiquidGlassTab(onClick = { selectedTab = 0 }) {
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

                            LiquidGlassTab(onClick = { selectedTab = 1 }) {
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

                            LiquidGlassTab(onClick = { selectedTab = 2 }) {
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

                        // Detached Liquid Glass Search Circle (Unified Wordbook Search + Dictionary Lookup)
                        LiquidGlassCircleButton(
                            onClick = { pushSubPage(AppSubPage.Search) },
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
                    currentLimit = dailyLimit,
                    onSelect = { limit ->
                        prefs.dailyReviewLimit = limit
                        dailyLimit = limit
                        extraBatchBonus = 0
                        reloadAll(alsoRebuildQueue = true)
                    },
                    onBack = { popSubPage(page) }
                )

                AppSubPage.ReminderTime -> ReminderTimeSubPage(
                    currentHour = reminderHour,
                    currentMinute = reminderMinute,
                    onSelectTime = { h, m ->
                        prefs.reminderHour = h
                        prefs.reminderMinute = m
                        reminderHour = h
                        reminderMinute = m
                        ReviewReminderManager.syncSchedule(context)
                        Toast.makeText(context, "提醒时间已更新为 %02d:%02d".format(h, m), Toast.LENGTH_SHORT).show()
                    },
                    onBack = { popSubPage(page) }
                )

                AppSubPage.Pronunciation -> PronunciationSubPage(
                    onSaved = {
                        pronunciationLabel = buildPronunciationLabel(prefs)
                    },
                    onBack = { popSubPage(page) }
                )

                AppSubPage.AiConfig -> AiConfigSubPage(
                    onSaved = {
                        aiStatusLabel = buildAiStatusLabel(prefs)
                        pronunciationLabel = buildPronunciationLabel(prefs)
                    },
                    onBack = { popSubPage(page) }
                )

                AppSubPage.Export -> ExportSubPage(
                    stats = stats,
                    onlyLearning = exportOnlyLearning,
                    onOnlyLearningChange = { exportOnlyLearning = it },
                    onSyncAnkiDroid = {
                        scope.launch {
                            val entries = withContext(Dispatchers.IO) {
                                app.vocabRepo.query(if (exportOnlyLearning) VocabFilter.LEARNING else VocabFilter.ALL)
                            }
                            triggerAnkiSync(entries)
                        }
                    },
                    onExport = { fmt, asFile ->
                        scope.launch {
                            val entries = withContext(Dispatchers.IO) {
                                app.vocabRepo.query(if (exportOnlyLearning) VocabFilter.LEARNING else VocabFilter.ALL)
                            }
                            if (entries.isEmpty()) {
                                Toast.makeText(context, "当前没有可导出的生词", Toast.LENGTH_SHORT).show()
                            } else if (asFile) {
                                val file = withContext(Dispatchers.IO) {
                                    VocabExporter.prepareExportFile(context, entries, fmt)
                                }
                                VocabExporter.launchShareIntent(context, file, fmt)
                            } else {
                                val rendered = withContext(Dispatchers.IO) {
                                    VocabExporter.render(entries, fmt)
                                }
                                VocabExporter.copyToClipboard(context, rendered, fmt.label)
                                Toast.makeText(context, "已复制 ${entries.size} 个单词", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onBack = { popSubPage(page) }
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
                    onBack = { popSubPage(page) }
                )

                AppSubPage.About -> AboutSubPage(
                    onBack = { popSubPage(page) }
                )

                AppSubPage.Search -> UnifiedSearchSubPage(
                    allWords = allVocabList,
                    onBack = { popSubPage(page) },
                    onLookupDictionary = { word ->
                        popSubPage(AppSubPage.Search)
                        onOpenPopup(word, "", "")
                    },
                    onSelectSavedWord = { entry ->
                        pushSubPage(AppSubPage.WordDetail(entry.id, backLabel = "搜词"))
                    }
                )

                is AppSubPage.WordDetail -> {
                    val entry = allVocabList.firstOrNull { it.id == page.wordId }
                    if (entry != null) {
                        WordDetailSubPage(
                            entry = entry,
                            backLabel = page.backLabel,
                            onBack = { popSubPage(page) },
                            onSpeakWord = { onSpeak(it, false) },
                            onSpeakSentence = { onSpeak(it, true) },
                            onLookupSibling = { word, sentence ->
                                onOpenPopup(word, sentence, "")
                            },
                            onToggleMastered = {
                                scope.launch {
                                    dbMutex.withLock {
                                        withContext(Dispatchers.IO) {
                                            app.vocabRepo.setMastered(entry.id, !entry.mastered)
                                        }
                                    }
                                    reloadAll(alsoRebuildQueue = true)
                                }
                            },
                            onSaveUserNote = { note ->
                                scope.launch {
                                    dbMutex.withLock {
                                        withContext(Dispatchers.IO) {
                                            app.vocabRepo.updateUserNote(entry.id, note)
                                        }
                                    }
                                    reloadAll(alsoRebuildQueue = false)
                                    Toast.makeText(context, "笔记已保存", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onAiNoteUpdated = {
                                reloadAll(alsoRebuildQueue = false)
                            },
                            onPushToAnkiDroid = {
                                triggerAnkiSync(listOf(entry))
                            },
                            onDelete = {
                                scope.launch {
                                    dbMutex.withLock {
                                        withContext(Dispatchers.IO) {
                                            app.vocabRepo.deleteById(entry.id)
                                        }
                                    }
                                    popSubPage(page)
                                    reloadAll(alsoRebuildQueue = true)
                                    Toast.makeText(context, "已删除 ${entry.word}", Toast.LENGTH_SHORT).show()
                                }
                            }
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
}

private fun buildAiStatusLabel(prefs: Prefs): String {
    if (!prefs.isAiConfigured()) return "未配置"
    return prefs.aiModel
}

private fun buildPronunciationLabel(prefs: Prefs): String {
    if (prefs.neuralTtsEnabled) {
        return NeuralVoice.fromShortName(prefs.neuralVoice).shortBadge
    }
    val accent = if (prefs.accentType == 1) "英音" else "美音"
    return "词典与系统 · $accent"
}
