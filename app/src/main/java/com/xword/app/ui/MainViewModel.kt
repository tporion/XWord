package com.xword.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xword.app.XWordApp
import com.xword.app.data.DbSignature
import com.xword.app.data.MemoryCurveData
import com.xword.app.data.NeuralVoice
import com.xword.app.data.Prefs
import com.xword.app.data.ReviewRating
import com.xword.app.data.ReviewUndoSnapshot
import com.xword.app.data.StudyDayClock
import com.xword.app.data.TodayReviewSummary
import com.xword.app.data.VocabEntry
import com.xword.app.data.VocabFilter
import com.xword.app.data.VocabStats
import com.xword.app.data.VocabSummary
import com.xword.app.data.WordSortOrder
import com.xword.app.data.WordbookOrganizer
import com.xword.app.data.WordbookSection
import com.xword.app.data.toSummary
import com.xword.app.ui.apple.AppSubPage
import com.xword.app.ui.screens.CardEnterMode
import com.xword.app.util.AnkiDroidSync
import com.xword.app.util.ExportFormat
import com.xword.app.util.ReviewReminderManager
import com.xword.app.util.VocabExporter
import com.xword.app.xposed.XWordHookStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class HomeUiState(
    val sessionQueue: List<VocabEntry> = emptyList(),
    val summary: TodayReviewSummary = TodayReviewSummary(0, 0, 20, 0),
    val totalVocabCount: Int = 0,
    val learningCount: Int = 0,
    val isPracticeMode: Boolean = false,
    val practiceTotal: Int = 0,
    val autoSpeakOnFlashcard: Boolean = false,
    val canUndo: Boolean = false,
    val cardTurnNonce: Int = 0,
    val cardEnterMode: CardEnterMode = CardEnterMode.NONE,
    val dailyLimit: Int = 20
)

data class WordbookUiState(
    val sections: List<WordbookSection> = emptyList(),
    val flatItems: List<VocabSummary> = emptyList(),
    val totalFilteredCount: Int = 0,
    val useDateGrouping: Boolean = true,
    val collapsedSections: Set<String> = emptySet(),
    val stats: VocabStats = VocabStats(0, 0, 0, 0, 0, 0),
    val selectedFilter: VocabFilter = VocabFilter.ALL,
    val selectedSort: WordSortOrder = WordSortOrder.RECENT,
    val selectionMode: Boolean = false,
    val selectedIds: Set<Long> = emptySet()
)

data class SettingsUiState(
    val dailyLimit: Int = 20,
    val reminderEnabled: Boolean = false,
    val reminderHour: Int = 21,
    val reminderMinute: Int = 0,
    val pronunciationLabel: String = "",
    val aiStatusLabel: String = "未配置",
    val exportOnlyLearning: Boolean = true,
    val importingBackup: Boolean = false,
    val ankiSyncing: Boolean = false
)

data class UndoDeleteBanner(
    val message: String,
    val backup: List<VocabEntry>,
    val nonce: Int
)

/**
 * Sliced-state ViewModel surviving configuration changes and eliminating full-DB reloads on every swipe.
 * Coordinates all SQLite writes through [XWordApp.dbMutex] so MainActivity and LookupPopupActivity
 * never race.
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app: XWordApp = application as XWordApp
    private val prefs: Prefs = app.prefs
    private val repo = app.vocabRepo
    private val dbMutex = app.dbMutex

    private val _selectedTab = MutableStateFlow(0)
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()

    private val _subPageStack = MutableStateFlow<List<AppSubPage>>(emptyList())
    val subPageStack: StateFlow<List<AppSubPage>> = _subPageStack.asStateFlow()

    private val _hookActive = MutableStateFlow(XWordHookStatus.isModuleActive())
    val hookActive: StateFlow<Boolean> = _hookActive.asStateFlow()

    private val _homeState = MutableStateFlow(
        HomeUiState(
            summary = TodayReviewSummary(0, 0, prefs.dailyReviewLimit, 0),
            autoSpeakOnFlashcard = prefs.autoSpeakOnFlashcard,
            dailyLimit = prefs.dailyReviewLimit
        )
    )
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    private val _wordbookState = MutableStateFlow(WordbookUiState())
    val wordbookState: StateFlow<WordbookUiState> = _wordbookState.asStateFlow()

    private val _allSummaries = MutableStateFlow<List<VocabSummary>>(emptyList())
    val allSummaries: StateFlow<List<VocabSummary>> = _allSummaries.asStateFlow()

    private val _curveState = MutableStateFlow(
        MemoryCurveData(
            stageBuckets = emptyList(),
            upcoming7Days = emptyList(),
            recent14Days = emptyList(),
            totalWords = 0,
            masteredWords = 0,
            learningWords = 0,
            dueNow = 0,
            reviewedToday = 0,
            streakDays = 0,
            nextUpcomingLabel = ""
        )
    )
    val curveState: StateFlow<MemoryCurveData> = _curveState.asStateFlow()

    private val _activeWordDetail = MutableStateFlow<VocabEntry?>(null)
    val activeWordDetail: StateFlow<VocabEntry?> = _activeWordDetail.asStateFlow()

    private val _settingsState = MutableStateFlow(
        SettingsUiState(
            dailyLimit = prefs.dailyReviewLimit,
            reminderEnabled = prefs.reminderEnabled,
            reminderHour = prefs.reminderHour,
            reminderMinute = prefs.reminderMinute,
            pronunciationLabel = buildPronunciationLabel(prefs),
            aiStatusLabel = buildAiStatusLabel(prefs)
        )
    )
    val settingsState: StateFlow<SettingsUiState> = _settingsState.asStateFlow()

    private val _undoDeleteBanner = MutableStateFlow<UndoDeleteBanner?>(null)
    val undoDeleteBanner: StateFlow<UndoDeleteBanner?> = _undoDeleteBanner.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private var lastDbSignature: DbSignature? = null
    private var lastLoadedStudyDayKey: String? = null
    private var lastUndoSnapshot: ReviewUndoSnapshot? = null
    private var extraBatchBonus: Int = 0
    private var bannerNonceCounter: Int = 0
    private var bannerDismissJob: Job? = null
    private var lastReviewWriteJob: Job? = null
    private var reloadJob: Job? = null
    private var detailLoadJob: Job? = null
    private var wordbookOrganizeJob: Job? = null
    private var initialized = false

    // Persistent user overrides for collapsed section headers (true = collapsed, false = expanded)
    private val userSectionCollapseOverrides = HashMap<String, Boolean>()

    init {
        refreshOnResume(force = true)
    }

    fun selectTab(tab: Int) {
        if (tab != 1 && _wordbookState.value.selectionMode) {
            exitSelectionMode()
        }
        _selectedTab.value = tab
    }

    fun pushSubPage(page: AppSubPage) {
        val current = _subPageStack.value
        if (current.lastOrNull() == page) return
        _subPageStack.value = current + page
        if (page is AppSubPage.WordDetail) {
            loadWordDetail(page.wordId, popIfMissing = true)
        }
    }

    fun popSubPage(expected: AppSubPage? = null) {
        val current = _subPageStack.value
        if (current.isEmpty()) return
        if (expected != null && current.lastOrNull() != expected) return
        val next = current.dropLast(1)
        _subPageStack.value = next
        val newTop = next.lastOrNull()
        if (newTop is AppSubPage.WordDetail) {
            loadWordDetail(newTop.wordId, popIfMissing = true)
        } else {
            detailLoadJob?.cancel()
            _activeWordDetail.value = null
        }
    }

    fun refreshOnResume(force: Boolean = false) {
        _hookActive.value = XWordHookStatus.isModuleActive()
        syncSettingsLabels()
        val shouldForce = force || !initialized
        initialized = true
        reloadFromDbIfChanged(force = shouldForce, rebuildQueue = true)
    }

    fun syncSettingsLabels() {
        val daily = prefs.dailyReviewLimit
        _settingsState.update {
            it.copy(
                dailyLimit = daily,
                reminderEnabled = prefs.reminderEnabled,
                reminderHour = prefs.reminderHour,
                reminderMinute = prefs.reminderMinute,
                pronunciationLabel = buildPronunciationLabel(prefs),
                aiStatusLabel = buildAiStatusLabel(prefs)
            )
        }
        _homeState.update {
            it.copy(
                dailyLimit = daily,
                autoSpeakOnFlashcard = prefs.autoSpeakOnFlashcard
            )
        }
    }

    private fun reloadFromDbIfChanged(force: Boolean, rebuildQueue: Boolean) {
        reloadJob?.cancel()
        val currentDayKey = StudyDayClock.studyDayKey()
        val dayRolledOver = lastLoadedStudyDayKey != null && lastLoadedStudyDayKey != currentDayKey
        if (dayRolledOver) {
            extraBatchBonus = 0
        }
        val effectiveForce = force || dayRolledOver
        val dailyLimit = prefs.dailyReviewLimit
        val isPractice = _homeState.value.isPracticeMode
        val bonus = extraBatchBonus

        reloadJob = viewModelScope.launch {
            val loaded = dbMutex.withLock {
                withContext(Dispatchers.IO) {
                    val sig = repo.getDbSignature()
                    if (!effectiveForce && sig == lastDbSignature) {
                        return@withContext null
                    }
                    val summaries = repo.queryAllSummaries()
                    val stats = repo.getStats()
                    val todaySum = repo.getTodaySummary(dailyLimit)
                    val curve = repo.getMemoryCurveData(summaries)
                    val queue = if (rebuildQueue && !isPractice) {
                        repo.queryTodayReviewQueue(dailyLimit, bonus)
                    } else {
                        null
                    }
                    LoadedState(sig, summaries, stats, todaySum, curve, queue)
                }
            } ?: return@launch

            lastDbSignature = loaded.signature
            lastLoadedStudyDayKey = currentDayKey
            _allSummaries.value = loaded.summaries
            _curveState.value = loaded.curve
            recomputeWordbook(loaded.summaries, loaded.stats)

            _homeState.update { h ->
                val queueChanged = loaded.queue != null
                h.copy(
                    summary = loaded.todaySummary,
                    totalVocabCount = loaded.stats.total,
                    learningCount = loaded.stats.learning,
                    dailyLimit = dailyLimit,
                    sessionQueue = loaded.queue ?: h.sessionQueue,
                    cardEnterMode = if (queueChanged) CardEnterMode.NONE else h.cardEnterMode,
                    cardTurnNonce = if (queueChanged) h.cardTurnNonce + 1 else h.cardTurnNonce,
                    canUndo = if (queueChanged) false else h.canUndo
                )
            }
            if (loaded.queue != null) {
                lastUndoSnapshot = null
            }

            // Refresh active WordDetail if one is currently on top
            val topPage = _subPageStack.value.lastOrNull()
            if (topPage is AppSubPage.WordDetail) {
                loadWordDetail(topPage.wordId, popIfMissing = true)
            }
        }
    }

    private fun refreshLightweightAfterMutation(rebuildQueue: Boolean) {
        reloadFromDbIfChanged(force = true, rebuildQueue = rebuildQueue)
    }

    private fun loadWordDetail(wordId: Long, popIfMissing: Boolean) {
        detailLoadJob?.cancel()
        detailLoadJob = viewModelScope.launch {
            val detail = withContext(Dispatchers.IO) {
                repo.findById(wordId)
            }
            val currentTop = _subPageStack.value.lastOrNull()
            if (currentTop is AppSubPage.WordDetail && currentTop.wordId == wordId) {
                if (detail == null && popIfMissing) {
                    _activeWordDetail.value = null
                    popSubPage(currentTop)
                } else {
                    _activeWordDetail.value = detail
                }
            }
        }
    }

    private fun recomputeWordbook(
        summaries: List<VocabSummary> = _allSummaries.value,
        stats: VocabStats = _wordbookState.value.stats
    ) {
        val currentWb = _wordbookState.value
        val filter = currentWb.selectedFilter
        val sort = currentWb.selectedSort
        wordbookOrganizeJob?.cancel()
        wordbookOrganizeJob = viewModelScope.launch {
            val organized = withContext(Dispatchers.Default) {
                val filtered = WordbookOrganizer.filterAndSort(summaries, filter, sort)
                val useDateGrouping = sort == WordSortOrder.RECENT && filter != VocabFilter.FREQUENT
                val sections = if (useDateGrouping) WordbookOrganizer.groupByDate(filtered) else emptyList()
                val defaults = if (useDateGrouping) {
                    WordbookOrganizer.defaultCollapsedKeys(sections, summaries.size)
                } else {
                    emptySet()
                }
                val resolvedCollapsed = buildSet {
                    for (sec in sections) {
                        val override = userSectionCollapseOverrides[sec.key]
                        if (override == true || (override == null && sec.key in defaults)) {
                            add(sec.key)
                        }
                    }
                }
                Triple(filtered, sections, resolvedCollapsed) to useDateGrouping
            }
            val (triple, useDateGrouping) = organized
            val (filtered, sections, collapsed) = triple
            val validIds = if (_wordbookState.value.selectionMode) {
                filtered.map { it.id }.toHashSet()
            } else {
                emptySet()
            }
            _wordbookState.update { wb ->
                wb.copy(
                    sections = sections,
                    flatItems = filtered,
                    totalFilteredCount = filtered.size,
                    useDateGrouping = useDateGrouping,
                    collapsedSections = collapsed,
                    stats = stats,
                    selectedIds = if (wb.selectionMode) wb.selectedIds.intersect(validIds) else emptySet()
                )
            }
        }
    }

    // ==================== FLASHCARD SRS ACTIONS ====================

    fun rateCard(card: VocabEntry, rating: ReviewRating) {
        val h = _homeState.value
        val queueSnapshot = h.sessionQueue
        val wasSingleCard = queueSnapshot.size == 1
        val rest = queueSnapshot.filter { it.id != card.id }.toMutableList()
        if (rating == ReviewRating.FORGOT) {
            val reinsertAt = minOf(3, rest.size)
            val updatedCard = if (h.isPracticeMode) card else card.copy(stage = 0, mastered = false)
            rest.add(reinsertAt, updatedCard)
        }

        val enterMode = if (rating == ReviewRating.FORGOT && wasSingleCard) {
            CardEnterMode.REQUEUE_SAME
        } else {
            CardEnterMode.PROMOTE
        }

        if (h.isPracticeMode) {
            lastUndoSnapshot = null
            _homeState.update {
                it.copy(
                    sessionQueue = rest,
                    cardEnterMode = enterMode,
                    cardTurnNonce = it.cardTurnNonce + 1,
                    canUndo = false
                )
            }
            return
        }

        val optimisticDayKey = if (rating == ReviewRating.GOOD) StudyDayClock.studyDayKey() else ""
        lastUndoSnapshot = ReviewUndoSnapshot(
            entryBefore = card,
            rating = rating,
            queueBefore = queueSnapshot,
            loggedDayKey = optimisticDayKey
        )

        val nextSummary = if (rating == ReviewRating.GOOD) {
            h.summary.copy(
                reviewedToday = h.summary.reviewedToday + 1,
                dueTotal = (h.summary.dueTotal - 1).coerceAtLeast(0),
                streakDays = maxOf(h.summary.streakDays, 1)
            )
        } else {
            h.summary
        }

        _homeState.update {
            it.copy(
                sessionQueue = rest,
                summary = nextSummary,
                cardEnterMode = enterMode,
                cardTurnNonce = it.cardTurnNonce + 1,
                canUndo = true
            )
        }

        val priorWrite = lastReviewWriteJob
        lastReviewWriteJob = viewModelScope.launch {
            priorWrite?.join()
            val pair = dbMutex.withLock {
                withContext(Dispatchers.IO) {
                    repo.recordReviewWithDayKey(card.id, rating)
                }
            } ?: return@launch

            val (updatedEntry, exactDayKey) = pair
            // Update snapshot's loggedDayKey with exact transaction day key (4:00 AM boundary safe)
            val snap = lastUndoSnapshot
            if (snap != null && snap.entryBefore.id == card.id && snap.rating == rating) {
                lastUndoSnapshot = snap.copy(loggedDayKey = exactDayKey)
            }

            // Optimistically update summary list & curve in memory (zero full sentence graph reloads!)
            applySingleSummaryUpdate(updatedEntry)
        }
    }

    fun undoLastReview() {
        if (_homeState.value.isPracticeMode) return
        val snap = lastUndoSnapshot ?: return
        lastUndoSnapshot = null

        val enterMode = if (snap.rating == ReviewRating.GOOD) {
            CardEnterMode.UNDO_FROM_RIGHT
        } else {
            CardEnterMode.UNDO_FROM_LEFT
        }
        _homeState.update { h ->
            val nextSummary = if (snap.rating == ReviewRating.GOOD) {
                h.summary.copy(
                    reviewedToday = (h.summary.reviewedToday - 1).coerceAtLeast(0),
                    dueTotal = h.summary.dueTotal + 1
                )
            } else {
                h.summary
            }
            h.copy(
                sessionQueue = snap.queueBefore,
                summary = nextSummary,
                cardEnterMode = enterMode,
                cardTurnNonce = h.cardTurnNonce + 1,
                canUndo = false
            )
        }

        val priorWrite = lastReviewWriteJob
        lastReviewWriteJob = viewModelScope.launch {
            priorWrite?.join()
            val decrementKey = if (snap.rating == ReviewRating.GOOD) snap.loggedDayKey else null
            dbMutex.withLock {
                withContext(Dispatchers.IO) {
                    repo.restoreReviewSnapshot(
                        entryBefore = snap.entryBefore,
                        decrementDayKey = decrementKey
                    )
                }
            }
            applySingleSummaryUpdate(snap.entryBefore)
        }
    }

    private suspend fun applySingleSummaryUpdate(updatedEntry: VocabEntry) {
        val summaryCopy = updatedEntry.toSummary()
        val currentList = _allSummaries.value
        val updatedList = currentList.map { if (it.id == summaryCopy.id) summaryCopy else it }
        _allSummaries.value = updatedList

        val dailyLimit = prefs.dailyReviewLimit
        val (sig, stats, todaySum, curve) = withContext(Dispatchers.IO) {
            val s = repo.getDbSignature()
            val st = repo.getStats()
            val ts = repo.getTodaySummary(dailyLimit)
            val cv = repo.getMemoryCurveData(updatedList)
            LoadedStatsBundle(s, st, ts, cv)
        }
        lastDbSignature = sig
        _curveState.value = curve
        recomputeWordbook(updatedList, stats)
        _homeState.update { h ->
            h.copy(
                summary = todaySum,
                totalVocabCount = stats.total,
                learningCount = stats.learning
            )
        }
    }

    fun addExtraBatch(count: Int) {
        extraBatchBonus += count
        reloadFromDbIfChanged(force = true, rebuildQueue = true)
    }

    fun startPracticeMode() {
        viewModelScope.launch {
            val practiceQueue = dbMutex.withLock {
                withContext(Dispatchers.IO) {
                    repo.queryPracticeQueue(limit = 20)
                }
            }
            if (practiceQueue.isEmpty()) {
                _toastEvents.tryEmit("暂无可巩固的未掌握生词")
            } else {
                lastUndoSnapshot = null
                _homeState.update {
                    it.copy(
                        isPracticeMode = true,
                        practiceTotal = practiceQueue.size,
                        sessionQueue = practiceQueue,
                        canUndo = false,
                        cardEnterMode = CardEnterMode.NONE,
                        cardTurnNonce = it.cardTurnNonce + 1
                    )
                }
            }
        }
    }

    fun exitPracticeMode() {
        lastUndoSnapshot = null
        _homeState.update {
            it.copy(
                isPracticeMode = false,
                practiceTotal = 0,
                canUndo = false
            )
        }
        reloadFromDbIfChanged(force = true, rebuildQueue = true)
    }

    // ==================== WORDBOOK FILTER / SORT / COLLAPSE / MULTI-SELECT ====================

    fun selectFilter(filter: VocabFilter) {
        _wordbookState.update { it.copy(selectedFilter = filter) }
        recomputeWordbook()
    }

    fun selectSort(sort: WordSortOrder) {
        _wordbookState.update { it.copy(selectedSort = sort) }
        recomputeWordbook()
    }

    fun toggleSectionCollapsed(sectionKey: String) {
        val current = _wordbookState.value.collapsedSections
        val nowCollapsed = sectionKey !in current
        userSectionCollapseOverrides[sectionKey] = nowCollapsed
        val next = if (nowCollapsed) current + sectionKey else current - sectionKey
        _wordbookState.update { it.copy(collapsedSections = next) }
    }

    fun enterSelectionMode(initialId: Long? = null) {
        _wordbookState.update {
            it.copy(
                selectionMode = true,
                selectedIds = if (initialId != null) setOf(initialId) else emptySet()
            )
        }
    }

    fun toggleWordSelection(id: Long) {
        _wordbookState.update { wb ->
            val next = if (id in wb.selectedIds) wb.selectedIds - id else wb.selectedIds + id
            wb.copy(selectedIds = next)
        }
    }

    fun selectAllVisible() {
        _wordbookState.update { wb ->
            val allVisible = if (wb.useDateGrouping) {
                wb.sections.flatMap { sec -> if (sec.key in wb.collapsedSections) emptyList() else sec.items }
                    .map { it.id }
                    .toSet()
            } else {
                wb.flatItems.map { it.id }.toSet()
            }
            val next = if (wb.selectedIds.size == allVisible.size && allVisible.isNotEmpty()) {
                emptySet()
            } else {
                allVisible
            }
            wb.copy(selectedIds = next)
        }
    }

    fun exitSelectionMode() {
        _wordbookState.update { it.copy(selectionMode = false, selectedIds = emptySet()) }
    }

    fun batchMarkMastered(mastered: Boolean) {
        val ids = _wordbookState.value.selectedIds.toList()
        if (ids.isEmpty()) return
        exitSelectionMode()
        viewModelScope.launch {
            val count = dbMutex.withLock {
                withContext(Dispatchers.IO) {
                    repo.setMasteredBatch(ids, mastered)
                }
            }
            _toastEvents.tryEmit(if (mastered) "已将 $count 词标为掌握" else "已将 $count 词移回待复习")
            refreshLightweightAfterMutation(rebuildQueue = !_homeState.value.isPracticeMode)
        }
    }

    fun batchDeleteSelected() {
        val ids = _wordbookState.value.selectedIds.toList()
        if (ids.isEmpty()) return
        exitSelectionMode()
        deleteWords(ids)
    }

    fun deleteWords(ids: Collection<Long>, popDetailIfDeleted: AppSubPage? = null) {
        val uniqueIds = ids.distinct()
        if (uniqueIds.isEmpty()) return
        val idSet = uniqueIds.toHashSet()
        viewModelScope.launch {
            val backup = dbMutex.withLock {
                withContext(Dispatchers.IO) {
                    repo.deleteByIdsWithBackup(uniqueIds)
                }
            }
            if (backup.isEmpty()) return@launch

            if (popDetailIfDeleted != null) {
                popSubPage(popDetailIfDeleted)
            } else {
                val top = _subPageStack.value.lastOrNull()
                if (top is AppSubPage.WordDetail && top.wordId in idSet) {
                    popSubPage(top)
                }
            }

            _homeState.update { h ->
                val filteredQueue = h.sessionQueue.filterNot { it.id in idSet }
                h.copy(
                    sessionQueue = filteredQueue,
                    canUndo = if (filteredQueue.size != h.sessionQueue.size) false else h.canUndo
                )
            }
            lastUndoSnapshot = null

            val msg = if (backup.size == 1) {
                "已删除「${backup[0].word}」"
            } else {
                "已删除 ${backup.size} 个生词"
            }
            showUndoDeleteBanner(msg, backup)
            refreshLightweightAfterMutation(rebuildQueue = false)
        }
    }

    private fun showUndoDeleteBanner(message: String, backup: List<VocabEntry>) {
        val nonce = ++bannerNonceCounter
        _undoDeleteBanner.value = UndoDeleteBanner(message = message, backup = backup, nonce = nonce)
        bannerDismissJob?.cancel()
        bannerDismissJob = viewModelScope.launch {
            delay(4500L)
            if (_undoDeleteBanner.value?.nonce == nonce) {
                _undoDeleteBanner.value = null
            }
        }
    }

    fun dismissUndoBanner() {
        bannerDismissJob?.cancel()
        _undoDeleteBanner.value = null
    }

    fun undoDelete() {
        val banner = _undoDeleteBanner.value ?: return
        bannerDismissJob?.cancel()
        _undoDeleteBanner.value = null
        viewModelScope.launch {
            val restored = dbMutex.withLock {
                withContext(Dispatchers.IO) {
                    repo.restoreDeletedEntries(banner.backup)
                }
            }
            if (restored > 0) {
                _toastEvents.tryEmit("已恢复 $restored 个生词")
                refreshLightweightAfterMutation(rebuildQueue = !_homeState.value.isPracticeMode)
            }
        }
    }

    // ==================== WORD DETAIL ACTIONS ====================

    fun saveSentenceTranslation(
        sentenceId: Long,
        sentenceText: String,
        vocabId: Long,
        translation: String,
        source: String
    ) {
        viewModelScope.launch {
            dbMutex.withLock {
                withContext(Dispatchers.IO) {
                    repo.updateSentenceTranslation(
                        sentenceId = sentenceId,
                        sentenceText = sentenceText,
                        vocabId = vocabId,
                        translation = translation,
                        source = source
                    )
                }
            }
            val top = _subPageStack.value.lastOrNull()
            if (top is AppSubPage.WordDetail && top.wordId == vocabId) {
                loadWordDetail(vocabId, popIfMissing = false)
            }
        }
    }

    fun onAiNoteUpdated() {
        refreshLightweightAfterMutation(rebuildQueue = false)
    }

    // ==================== SETTINGS / EXPORT / IMPORT / ANKI ====================

    fun setDailyLimit(limit: Int) {
        prefs.dailyReviewLimit = limit
        extraBatchBonus = 0
        _homeState.update { it.copy(isPracticeMode = false, practiceTotal = 0, dailyLimit = limit) }
        _settingsState.update { it.copy(dailyLimit = limit) }
        reloadFromDbIfChanged(force = true, rebuildQueue = true)
    }

    fun setReminderEnabled(enabled: Boolean) {
        prefs.reminderEnabled = enabled
        _settingsState.update { it.copy(reminderEnabled = enabled) }
        if (enabled) {
            ReviewReminderManager.syncSchedule(app)
            _toastEvents.tryEmit("已开启每日 ${prefs.formattedReminderTime()} 复习提醒")
        } else {
            ReviewReminderManager.cancel(app)
        }
    }

    fun setReminderTime(hour: Int, minute: Int) {
        prefs.reminderHour = hour
        prefs.reminderMinute = minute
        _settingsState.update { it.copy(reminderHour = hour, reminderMinute = minute) }
        ReviewReminderManager.syncSchedule(app)
        _toastEvents.tryEmit("提醒时间已更新为 %02d:%02d".format(hour, minute))
    }

    fun setExportOnlyLearning(onlyLearning: Boolean) {
        _settingsState.update { it.copy(exportOnlyLearning = onlyLearning) }
    }

    fun importBackupFromUri(uri: Uri) {
        if (_settingsState.value.importingBackup) return
        _settingsState.update { it.copy(importingBackup = true) }
        viewModelScope.launch {
            try {
                val parsed = withContext(Dispatchers.IO) {
                    VocabExporter.readBackupFromUri(app, uri)
                }
                parsed.onSuccess { backup ->
                    val res = dbMutex.withLock {
                        withContext(Dispatchers.IO) {
                            repo.importBackup(backup)
                        }
                    }
                    _homeState.update { it.copy(isPracticeMode = false, practiceTotal = 0) }
                    reloadFromDbIfChanged(force = true, rebuildQueue = true)
                    val msg = buildString {
                        append("恢复完成：新增 ${res.addedWords} 词")
                        if (res.mergedWords > 0) append("，合并 ${res.mergedWords} 词")
                        if (res.mergedReviewDays > 0) append("，同步 ${res.mergedReviewDays} 天打卡")
                    }
                    _toastEvents.tryEmit(msg)
                }.onFailure { err ->
                    _toastEvents.tryEmit(err.message ?: "备份文件导入失败")
                }
            } finally {
                _settingsState.update { it.copy(importingBackup = false) }
            }
        }
    }

    fun prepareJsonBackupFile(onReady: (File) -> Unit) {
        viewModelScope.launch {
            val (entries, logs) = withContext(Dispatchers.IO) {
                repo.query(VocabFilter.ALL) to repo.getAllReviewLogs()
            }
            if (entries.isEmpty() && logs.isEmpty()) {
                _toastEvents.tryEmit("当前词本为空，暂无可备份内容")
                return@launch
            }
            val file = withContext(Dispatchers.IO) {
                VocabExporter.prepareExportFile(
                    context = app,
                    entries = entries,
                    format = ExportFormat.JSON_BACKUP,
                    reviewLogs = logs
                )
            }
            onReady(file)
        }
    }

    fun prepareExport(
        format: ExportFormat,
        onlyLearning: Boolean,
        asFile: Boolean,
        onFileReady: (File) -> Unit
    ) {
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) {
                repo.query(if (onlyLearning) VocabFilter.LEARNING else VocabFilter.ALL)
            }
            if (entries.isEmpty()) {
                _toastEvents.tryEmit("当前没有可导出的生词")
                return@launch
            }
            if (asFile) {
                val file = withContext(Dispatchers.IO) {
                    VocabExporter.prepareExportFile(app, entries, format)
                }
                onFileReady(file)
            } else {
                val rendered = withContext(Dispatchers.IO) {
                    VocabExporter.render(entries, format)
                }
                VocabExporter.copyToClipboard(app, rendered, format.label)
                _toastEvents.tryEmit("已复制 ${entries.size} 个单词")
            }
        }
    }

    fun executeAnkiSync(entries: List<VocabEntry>) {
        if (_settingsState.value.ankiSyncing) return
        _settingsState.update { it.copy(ankiSyncing = true) }
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    AnkiDroidSync.syncEntries(app, entries)
                }
                res.onSuccess { sr ->
                    val msg = buildString {
                        append("已同步 ${sr.added} 词至 AnkiDroid「${sr.deckName}」")
                        if (sr.skipped > 0) append("（跳过 ${sr.skipped} 重复）")
                        if (sr.failed > 0) append("，失败 ${sr.failed}")
                    }
                    _toastEvents.tryEmit(msg)
                }.onFailure { err ->
                    _toastEvents.tryEmit(err.message ?: "同步到 AnkiDroid 失败")
                }
            } finally {
                _settingsState.update { it.copy(ankiSyncing = false) }
            }
        }
    }

    fun loadEntriesForAnki(onlyLearning: Boolean, onLoaded: (List<VocabEntry>) -> Unit) {
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) {
                repo.query(if (onlyLearning) VocabFilter.LEARNING else VocabFilter.ALL)
            }
            onLoaded(entries)
        }
    }

    private data class LoadedState(
        val signature: DbSignature,
        val summaries: List<VocabSummary>,
        val stats: VocabStats,
        val todaySummary: TodayReviewSummary,
        val curve: MemoryCurveData,
        val queue: List<VocabEntry>?
    )

    private data class LoadedStatsBundle(
        val signature: DbSignature,
        val stats: VocabStats,
        val todaySummary: TodayReviewSummary,
        val curve: MemoryCurveData
    )

    companion object {
        fun buildAiStatusLabel(prefs: Prefs): String {
            if (!prefs.isAiConfigured()) return "未配置"
            return prefs.aiModel
        }

        fun buildPronunciationLabel(prefs: Prefs): String {
            if (prefs.neuralTtsEnabled) {
                return NeuralVoice.fromShortName(prefs.neuralVoice).shortBadge
            }
            val accent = if (prefs.accentType == 1) "英音" else "美音"
            return "词典与系统 · $accent"
        }
    }
}
