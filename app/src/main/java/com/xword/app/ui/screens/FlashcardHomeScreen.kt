package com.xword.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import com.xword.app.XWordApp
import com.xword.app.data.ReviewRating
import com.xword.app.data.SrsScheduler
import com.xword.app.data.TodayReviewSummary
import com.xword.app.data.VocabEntry
import com.xword.app.ui.apple.AppleCard
import com.xword.app.ui.apple.AppleIcons
import com.xword.app.ui.apple.AppleTheme
import com.xword.app.ui.apple.SentenceSpeakPill
import com.xword.app.ui.apple.WordSpeakCircleButton
import com.xword.app.util.ComposeHighlightUtil
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

enum class CardEnterMode {
    NONE,
    PROMOTE,
    REQUEUE_SAME,
    UNDO_FROM_RIGHT,
    UNDO_FROM_LEFT
}

/**
 * Tab 1 (Home): Minimalist Apple Ebbinghaus SRS Magnetic Flashcard Deck (今日复习)
 * - Binary swipe workflow: left = 不认识 (re-queue this round), right = 记住了 (schedule SM-2 interval)
 * - Sleek circular icon controls below the card (✕ / ↺ undo / ✓) instead of bulky colored blocks.
 * - Fluid, flash-free deck transitions: live back-card promotion, smooth completion reveal,
 *   direction-aware undo fly-back, and monotonic cardTurnNonce so re-queuing the last single card
 *   never locks input.
 */
@Composable
fun FlashcardHomeScreen(
    sessionQueue: List<VocabEntry>,
    summary: TodayReviewSummary,
    totalVocabCount: Int,
    learningCount: Int,
    isPracticeMode: Boolean,
    practiceTotal: Int,
    autoSpeakOnFlashcard: Boolean,
    canUndo: Boolean,
    cardTurnNonce: Int,
    cardEnterMode: CardEnterMode,
    hookActive: Boolean,
    onSpeakWord: (word: String, toggleIfActive: Boolean) -> Unit,
    onSpeakSentence: (String) -> Unit,
    onRateCard: (VocabEntry, ReviewRating) -> Unit,
    onUndoLast: () -> Unit,
    onAddExtraBatch: (Int) -> Unit,
    onStartPracticeMode: () -> Unit,
    onExitPracticeMode: () -> Unit,
    onOpenMemoryCurve: () -> Unit,
    onOpenWordDetail: (VocabEntry) -> Unit,
    onOpenPopup: (word: String, context: String, author: String) -> Unit,
    onGoToSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppleTheme.colors
    val scope = rememberCoroutineScope()
    val densityObj = LocalDensity.current

    val currentCard = sessionQueue.firstOrNull()
    val nextCard = sessionQueue.getOrNull(1)

    // Optional auto-speak word when moving to a new flashcard + silent sentence prefetch
    LaunchedEffect(currentCard?.id, cardTurnNonce) {
        val card = currentCard ?: return@LaunchedEffect
        if (autoSpeakOnFlashcard) {
            delay(180L)
            onSpeakWord(card.word, false)
        }
        val sentence = card.primarySentence?.text?.ifBlank { card.contextSentence } ?: card.contextSentence
        if (sentence.isNotBlank()) {
            delay(if (autoSpeakOnFlashcard) 260L else 250L)
            XWordApp.instance.prefetchAudio(sentence, isSentence = true)
        }
    }

    // Keep track of last valid stage label solely so the 150ms fade-out of the bottom
    // controls when transitioning to the empty state never flickers.
    var lastCardStage by remember { mutableIntStateOf(0) }
    if (currentCard != null) {
        lastCardStage = currentCard.stage
    }

    var pendingActionRating by remember { mutableStateOf<ReviewRating?>(null) }
    var pendingActionTick by remember { mutableIntStateOf(0) }
    var isCardFlyingOut by remember(cardTurnNonce) { mutableStateOf(false) }
    val activeDragFraction = remember(cardTurnNonce) { mutableFloatStateOf(0f) }

    // True today plan denominator: uses actual planned count (never leaves a 15% stub bar when "已完成"!)
    val todayPlannedTotal = if (isPracticeMode) {
        practiceTotal.coerceAtLeast(1)
    } else {
        summary.reviewedToday + sessionQueue.size
    }
    val showProgressBar = if (isPracticeMode) {
        practiceTotal > 0
    } else {
        totalVocabCount > 0 && todayPlannedTotal > 0
    }
    val rawProgress = if (isPracticeMode) {
        val done = (practiceTotal - sessionQueue.size).coerceAtLeast(0)
        (done.toFloat() / practiceTotal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    } else if (todayPlannedTotal > 0) {
        (summary.reviewedToday.toFloat() / todayPlannedTotal.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 320f),
        label = "daily_progress"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(bottom = 104.dp)
    ) {
        // Apple Large Header with balanced top-right Memory Curve pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                BasicText(
                    text = if (isPracticeMode) "自由巩固" else "今日复习",
                    style = TextStyle(
                        color = colors.label,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.6).sp
                    )
                )
                Spacer(Modifier.height(2.dp))
                val subtitleText = if (isPracticeMode) {
                    "练习模式 · 不影响排期"
                } else {
                    buildString {
                        when {
                            totalVocabCount == 0 -> append("暂无生词")
                            todayPlannedTotal > 0 -> {
                                append("今日 ${summary.reviewedToday}/$todayPlannedTotal")
                                if (summary.streakDays > 0) {
                                    append(" · 连续 ${summary.streakDays} 天")
                                } else if (summary.dueTotal > 0) {
                                    append(" · 待复习 ${summary.dueTotal}")
                                }
                            }
                            else -> {
                                append("今日已清空")
                                if (summary.streakDays > 0) {
                                    append(" · 连续 ${summary.streakDays} 天")
                                }
                            }
                        }
                    }
                }
                BasicText(
                    text = subtitleText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = colors.secondaryLabel,
                        fontSize = 13.sp
                    )
                )
            }

            Spacer(Modifier.width(10.dp))

            if (isPracticeMode) {
                Box(
                    modifier = Modifier
                        .clip(Capsule())
                        .background(colors.secondaryFill)
                        .clickable(onClick = onExitPracticeMode)
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    BasicText(
                        text = "退出巩固",
                        style = TextStyle(
                            color = colors.label,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .clip(Capsule())
                        .background(colors.secondaryFill)
                        .clickable(onClick = onOpenMemoryCurve)
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Image(
                        imageVector = AppleIcons.ChartCurve,
                        contentDescription = "记忆曲线",
                        colorFilter = ColorFilter.tint(colors.accent),
                        modifier = Modifier.size(15.dp)
                    )
                    BasicText(
                        text = "曲线",
                        style = TextStyle(
                            color = colors.label,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    )
                }
            }
        }

        // Compact Xposed inactive warning pill (only shown when inactive)
        if (!hookActive && !isPracticeMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp)
                    .clip(RoundedRectangle(14.dp))
                    .background(colors.orange.copy(alpha = 0.14f))
                    .clickable(onClick = onGoToSettings)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(colors.orange)
                )
                Spacer(Modifier.width(8.dp))
                BasicText(
                    text = "Xposed 模块尚未激活，轻点前往设置",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.label, fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                    modifier = Modifier.weight(1f)
                )
                Image(
                    imageVector = AppleIcons.ChevronRight,
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(colors.secondaryLabel),
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // Daily Progress Strip (clean 4dp bar; fills 100% when today's actual plan completes)
        if (showProgressBar) {
            val isCompleted = sessionQueue.isEmpty()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(Capsule())
                        .background(colors.secondaryFill)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(if (isCompleted) 1f else animatedProgress)
                            .height(4.dp)
                            .clip(Capsule())
                            .background(if (isCompleted) colors.green else colors.accent)
                    )
                }
                BasicText(
                    text = if (sessionQueue.isNotEmpty()) {
                        if (isPracticeMode) "剩 ${sessionQueue.size} 词" else "本组剩 ${sessionQueue.size}"
                    } else {
                        "已完成"
                    },
                    maxLines = 1,
                    style = TextStyle(
                        color = if (isCompleted) colors.green else colors.secondaryLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                )
            }
        }

        // Main Area: Smooth coordinated transition between Active Deck and Completion Card
        AnimatedContent(
            targetState = currentCard != null,
            transitionSpec = {
                if (!targetState) {
                    // Deck -> Completion card (last card already flew off-screen)
                    (fadeIn(tween(260, delayMillis = 30)) +
                        scaleIn(
                            initialScale = 0.93f,
                            animationSpec = spring(dampingRatio = 0.84f, stiffness = 340f)
                        )) togetherWith fadeOut(tween(140))
                } else {
                    // Completion card -> Deck (Undo or Extra Batch)
                    fadeIn(tween(200)) togetherWith
                        (fadeOut(tween(130)) + scaleOut(targetScale = 0.95f, animationSpec = tween(130)))
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            label = "deck_completion_transition"
        ) { hasCards ->
            if (!hasCards) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AppleCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 28.dp) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 26.dp, vertical = 34.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(
                                        (if (totalVocabCount == 0) colors.accent else colors.green).copy(alpha = 0.15f)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    imageVector = if (totalVocabCount == 0) AppleIcons.Cards else AppleIcons.Check,
                                    contentDescription = null,
                                    colorFilter = ColorFilter.tint(if (totalVocabCount == 0) colors.accent else colors.green),
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                            Spacer(Modifier.height(18.dp))

                            val headline = when {
                                isPracticeMode -> "本轮自由巩固已完成"
                                totalVocabCount == 0 -> "词本还是空的"
                                summary.reviewedToday > 0 && summary.dueTotal > 0 -> "今日目标已达成"
                                else -> "今日到期生词已清空"
                            }
                            val subtext = when {
                                isPracticeMode ->
                                    "已完成这一轮未掌握生词的额外练习，原有遗忘曲线排期未受影响。"
                                totalVocabCount == 0 ->
                                    "在 X 推文中长按不认识的英文单词点「查词」，\n单词和完整例句会自动排入遗忘曲线磁卡。"
                                summary.dueTotal > 0 ->
                                    "今天已完成 ${summary.reviewedToday} 个生词的复习，记忆曲线中还有 ${summary.dueTotal} 词待巩固，可明天继续或现在加练一组。"
                                else ->
                                    "所有生词已按艾宾浩斯遗忘曲线排好下次复习时间。\n去 X 刷几条英文推文收集新词吧！"
                            }

                            BasicText(
                                text = headline,
                                style = TextStyle(color = colors.label, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                            )
                            if (!isPracticeMode && totalVocabCount > 0 && summary.dueTotal == 0 && summary.nextUpcomingLabel.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(Capsule())
                                        .background(colors.accent.copy(alpha = 0.12f))
                                        .padding(horizontal = 12.dp, vertical = 5.dp)
                                ) {
                                    BasicText(
                                        text = "下次复习 · ${summary.nextUpcomingLabel}",
                                        maxLines = 1,
                                        style = TextStyle(
                                            color = colors.accent,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            BasicText(
                                text = subtext,
                                style = TextStyle(
                                    color = colors.secondaryLabel,
                                    fontSize = 14.sp,
                                    lineHeight = 21.sp,
                                    textAlign = TextAlign.Center
                                )
                            )
                            Spacer(Modifier.height(22.dp))

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (canUndo && !isPracticeMode) {
                                        Box(
                                            modifier = Modifier
                                                .clip(Capsule())
                                                .background(colors.secondaryFill)
                                                .clickable(onClick = onUndoLast)
                                                .padding(horizontal = 18.dp, vertical = 11.dp)
                                        ) {
                                            BasicText(
                                                text = "撤回上一张",
                                                style = TextStyle(color = colors.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                            )
                                        }
                                    }
                                    when {
                                        isPracticeMode -> {
                                            Box(
                                                modifier = Modifier
                                                    .clip(Capsule())
                                                    .background(colors.accent)
                                                    .clickable(onClick = onExitPracticeMode)
                                                    .padding(horizontal = 24.dp, vertical = 11.dp)
                                            ) {
                                                BasicText(
                                                    text = "返回今日复习",
                                                    style = TextStyle(color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                                                )
                                            }
                                        }
                                        summary.dueTotal > 0 -> {
                                            Box(
                                                modifier = Modifier
                                                    .clip(Capsule())
                                                    .background(colors.accent)
                                                    .clickable { onAddExtraBatch(10) }
                                                    .padding(horizontal = 24.dp, vertical = 11.dp)
                                            ) {
                                                BasicText(
                                                    text = "再加练 10 词",
                                                    style = TextStyle(color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                                                )
                                            }
                                        }
                                        learningCount > 0 -> {
                                            Box(
                                                modifier = Modifier
                                                    .clip(Capsule())
                                                    .background(colors.accent.copy(alpha = 0.14f))
                                                    .clickable(onClick = onStartPracticeMode)
                                                    .padding(horizontal = 18.dp, vertical = 11.dp)
                                            ) {
                                                BasicText(
                                                    text = "自由巩固",
                                                    style = TextStyle(color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                                )
                                            }
                                        }
                                        totalVocabCount == 0 -> {
                                            Box(
                                                modifier = Modifier
                                                    .clip(Capsule())
                                                    .background(colors.accent)
                                                    .clickable {
                                                        onOpenPopup(
                                                            "volume",
                                                            "I'd be disappointed if solar didn't begin volume production within 12 months",
                                                            ""
                                                        )
                                                    }
                                                    .padding(horizontal = 22.dp, vertical = 11.dp)
                                            ) {
                                                BasicText(
                                                    text = "体验例句查词",
                                                    style = TextStyle(color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                                                )
                                            }
                                        }
                                    }
                                }

                                if (totalVocabCount > 0 && !isPracticeMode) {
                                    BasicText(
                                        text = "查看遗忘曲线与排期 ›",
                                        style = TextStyle(
                                            color = colors.accent,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        modifier = Modifier
                                            .clip(Capsule())
                                            .clickable(onClick = onOpenMemoryCurve)
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Magnetic Card Stack
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (nextCard != null && currentCard != null) {
                            val dragP = activeDragFraction.floatValue
                            val backScale = 0.94f + 0.06f * dragP
                            val backOffsetY = with(densityObj) { (16.dp.toPx()) * (1f - dragP) }
                            val baseAlpha = if (colors.isDark) 0.55f else 0.72f
                            val backAlpha = baseAlpha + (1f - baseAlpha) * dragP
                            val backShape = RoundedRectangle(28.dp)

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(bottom = 14.dp)
                                    .graphicsLayer {
                                        scaleX = backScale
                                        scaleY = backScale
                                        translationY = backOffsetY
                                        alpha = backAlpha
                                    }
                                    .clip(backShape)
                                    .background(colors.card)
                                    .border(
                                        0.5.dp,
                                        if (colors.isDark) Color.White.copy(0.06f) else Color.Black.copy(0.04f),
                                        backShape
                                    )
                            )
                        }

                        if (currentCard != null) {
                            key(currentCard.id, cardTurnNonce) {
                                val flyOutPx = with(densityObj) { 440.dp.toPx() }
                                val undoStartPx = with(densityObj) { 300.dp.toPx() }

                                val initialX = when (cardEnterMode) {
                                    CardEnterMode.UNDO_FROM_RIGHT -> undoStartPx
                                    CardEnterMode.UNDO_FROM_LEFT -> -undoStartPx
                                    else -> 0f
                                }
                                val initialScale = when (cardEnterMode) {
                                    CardEnterMode.PROMOTE -> 0.97f
                                    CardEnterMode.REQUEUE_SAME -> 0.91f
                                    CardEnterMode.UNDO_FROM_RIGHT, CardEnterMode.UNDO_FROM_LEFT -> 0.95f
                                    CardEnterMode.NONE -> 1f
                                }
                                val initialAlpha = when (cardEnterMode) {
                                    CardEnterMode.REQUEUE_SAME,
                                    CardEnterMode.UNDO_FROM_RIGHT,
                                    CardEnterMode.UNDO_FROM_LEFT -> 0f
                                    else -> 1f
                                }

                                var flipped by remember { mutableStateOf(false) }
                                var swipingOut by remember { mutableStateOf(false) }
                                var lastConsumedTick by remember { mutableIntStateOf(pendingActionTick) }
                                val dragX = remember { Animatable(initialX) }
                                val enterScale = remember { Animatable(initialScale) }
                                val enterAlpha = remember { Animatable(initialAlpha) }

                                // Smooth entrance animation according to how this card arrived
                                LaunchedEffect(Unit) {
                                    if (cardEnterMode != CardEnterMode.NONE) {
                                        launch {
                                            dragX.animateTo(
                                                0f,
                                                spring(dampingRatio = 0.80f, stiffness = 360f)
                                            )
                                        }
                                        launch {
                                            enterScale.animateTo(
                                                1f,
                                                spring(dampingRatio = 0.82f, stiffness = 380f)
                                            )
                                        }
                                        launch {
                                            enterAlpha.animateTo(1f, tween(180))
                                        }
                                    }
                                }

                                // Drive back-card promotion smoothly as top card is dragged
                                LaunchedEffect(Unit) {
                                    snapshotFlow { dragX.value }.collect { x ->
                                        activeDragFraction.floatValue = (abs(x) / 280f).coerceIn(0f, 1f)
                                    }
                                }

                                fun swipeRate(rating: ReviewRating) {
                                    if (swipingOut) return
                                    swipingOut = true
                                    isCardFlyingOut = true
                                    scope.launch {
                                        val target = if (rating == ReviewRating.GOOD) flyOutPx else -flyOutPx
                                        launch {
                                            enterAlpha.animateTo(0f, tween(190, easing = FastOutLinearInEasing))
                                        }
                                        dragX.animateTo(target, tween(210, easing = FastOutLinearInEasing))
                                        // MainActivity updates sessionQueue & increments cardTurnNonce
                                        // synchronously, cleanly disposing this outgoing card without
                                        // ever snapping back to 0f.
                                        onRateCard(currentCard, rating)
                                    }
                                }

                                // React to external circular button taps below the deck
                                LaunchedEffect(pendingActionTick) {
                                    val requested = pendingActionRating
                                    if (pendingActionTick > lastConsumedTick && requested != null) {
                                        lastConsumedTick = pendingActionTick
                                        pendingActionRating = null
                                        swipeRate(requested)
                                    }
                                }

                                val rotationY by animateFloatAsState(
                                    targetValue = if (flipped) 180f else 0f,
                                    animationSpec = spring(dampingRatio = 0.76f, stiffness = 340f),
                                    label = "card_flip"
                                )
                                val density = densityObj.density
                                val swipeProgress = (dragX.value / 280f).coerceIn(-1f, 1f)
                                val cardShape = RoundedRectangle(28.dp)

                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(bottom = 14.dp)
                                        .offset { IntOffset(dragX.value.roundToInt(), 0) }
                                        .graphicsLayer {
                                            scaleX = enterScale.value
                                            scaleY = enterScale.value
                                            alpha = enterAlpha.value
                                            rotationZ = swipeProgress * 7f
                                            this.rotationY = rotationY
                                            cameraDistance = 14f * density
                                        }
                                        .shadow(
                                            elevation = if (colors.isDark) 0.dp else 14.dp,
                                            shape = cardShape,
                                            ambientColor = Color.Black.copy(alpha = 0.12f),
                                            spotColor = Color.Black.copy(alpha = 0.12f)
                                        )
                                        .clip(cardShape)
                                        .background(colors.card)
                                        .border(
                                            width = 0.7.dp,
                                            color = when {
                                                swipeProgress > 0.25f -> colors.green.copy(alpha = abs(swipeProgress))
                                                swipeProgress < -0.25f -> colors.red.copy(alpha = abs(swipeProgress))
                                                colors.isDark -> Color.White.copy(alpha = 0.10f)
                                                else -> Color.Black.copy(alpha = 0.05f)
                                            },
                                            shape = cardShape
                                        )
                                        .pointerInput(currentCard.id, cardTurnNonce) {
                                            detectHorizontalDragGestures(
                                                onDragEnd = {
                                                    if (swipingOut) return@detectHorizontalDragGestures
                                                    when {
                                                        dragX.value > 200f -> swipeRate(ReviewRating.GOOD)
                                                        dragX.value < -200f -> swipeRate(ReviewRating.FORGOT)
                                                        else -> scope.launch {
                                                            dragX.animateTo(
                                                                0f,
                                                                spring(dampingRatio = 0.72f, stiffness = 420f)
                                                            )
                                                        }
                                                    }
                                                },
                                                onDragCancel = {
                                                    if (swipingOut) return@detectHorizontalDragGestures
                                                    scope.launch {
                                                        dragX.animateTo(
                                                            0f,
                                                            spring(dampingRatio = 0.72f, stiffness = 420f)
                                                        )
                                                    }
                                                },
                                                onHorizontalDrag = { _, dragAmount ->
                                                    if (!swipingOut) {
                                                        scope.launch { dragX.snapTo(dragX.value + dragAmount) }
                                                    }
                                                }
                                            )
                                        }
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = { if (!swipingOut) flipped = !flipped }
                                        )
                                ) {
                                    if (rotationY <= 90f) {
                                        FlashcardFrontContent(
                                            entry = currentCard,
                                            onSpeakWord = { onSpeakWord(it, true) },
                                            onSpeakSentence = onSpeakSentence
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .graphicsLayer { this.rotationY = 180f }
                                        ) {
                                            FlashcardBackContent(
                                                entry = currentCard,
                                                onSpeakWord = { onSpeakWord(it, true) },
                                                onSpeakSentence = onSpeakSentence,
                                                onOpenWordDetail = { onOpenWordDetail(currentCard) },
                                                onLookupSibling = { siblingWord, sentence ->
                                                    onOpenPopup(siblingWord, sentence, "")
                                                }
                                            )
                                        }
                                    }

                                    if (abs(swipeProgress) > 0.2f && rotationY <= 90f && enterAlpha.value > 0.4f) {
                                        val isRight = swipeProgress > 0
                                        val badgeLabel = if (isRight) {
                                            if (isPracticeMode) "已巩固 · 下一张"
                                            else "记住了 · ${SrsScheduler.previewLabel(currentCard.stage, ReviewRating.GOOD)}"
                                        } else {
                                            "不认识 · 本轮重现"
                                        }
                                        Box(
                                            modifier = Modifier
                                                .align(if (isRight) Alignment.TopStart else Alignment.TopEnd)
                                                .padding(20.dp)
                                                .clip(Capsule())
                                                .background(
                                                    (if (isRight) colors.green else colors.red)
                                                        .copy(alpha = (abs(swipeProgress) * 0.9f).coerceIn(0f, 0.95f))
                                                )
                                                .padding(horizontal = 14.dp, vertical = 6.dp)
                                        ) {
                                            BasicText(
                                                text = badgeLabel,
                                                style = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Minimalist Circular Icon Action Row (✕ / ↺ / ✓)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(28.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Forget (left swipe)
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(colors.red.copy(alpha = 0.12f))
                                    .clickable(enabled = !isCardFlyingOut && currentCard != null) {
                                        isCardFlyingOut = true
                                        pendingActionRating = ReviewRating.FORGOT
                                        pendingActionTick++
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    imageVector = AppleIcons.Close,
                                    contentDescription = "不认识",
                                    colorFilter = ColorFilter.tint(colors.red),
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            // Undo last card
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .alpha(if (canUndo && !isCardFlyingOut && !isPracticeMode) 1f else 0.38f)
                                    .clip(CircleShape)
                                    .background(colors.secondaryFill)
                                    .clickable(enabled = canUndo && !isCardFlyingOut && !isPracticeMode, onClick = onUndoLast),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    imageVector = AppleIcons.Undo,
                                    contentDescription = "撤回",
                                    colorFilter = ColorFilter.tint(colors.label),
                                    modifier = Modifier.size(19.dp)
                                )
                            }

                            // Remembered (right swipe)
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(colors.green.copy(alpha = 0.13f))
                                    .clickable(enabled = !isCardFlyingOut && currentCard != null) {
                                        isCardFlyingOut = true
                                        pendingActionRating = ReviewRating.GOOD
                                        pendingActionTick++
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    imageVector = AppleIcons.Check,
                                    contentDescription = "记住了",
                                    colorFilter = ColorFilter.tint(colors.green),
                                    modifier = Modifier.size(23.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(7.dp))
                        val stageForHint = currentCard?.stage ?: lastCardStage
                        BasicText(
                            text = if (isPracticeMode) {
                                "自由巩固 · 左滑本轮重现 · 右滑下一张"
                            } else {
                                "左滑不认识 · 右滑记住了 (${SrsScheduler.previewLabel(stageForHint, ReviewRating.GOOD)})"
                            },
                            style = TextStyle(color = colors.tertiaryLabel, fontSize = 11.5.sp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FlashcardFrontContent(
    entry: VocabEntry,
    onSpeakWord: (String) -> Unit,
    onSpeakSentence: (String) -> Unit
) {
    val colors = AppleTheme.colors
    val primarySentence = entry.primarySentence
    val sentenceText = primarySentence?.text?.ifBlank { entry.contextSentence } ?: entry.contextSentence
    val siblingWords = remember(primarySentence) {
        primarySentence?.linkedWords?.map { it.word }.orEmpty()
    }
    val highlightedSentence = remember(sentenceText, entry.word, siblingWords, colors.isDark) {
        if (sentenceText.isBlank()) null
        else ComposeHighlightUtil.highlightPrimaryAndSiblings(
            sentence = sentenceText,
            primaryWord = entry.word,
            siblingWords = siblingWords,
            primaryColor = colors.accent,
            primaryBg = colors.accent.copy(alpha = 0.16f),
            siblingColor = colors.orange,
            siblingBg = colors.orange.copy(alpha = 0.12f),
            clozePrimary = false
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(22.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val stageText = if (entry.stage == 0) "新词" else "第 ${entry.stage} 阶"
                Box(
                    modifier = Modifier
                        .clip(Capsule())
                        .background(colors.secondaryFill)
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    BasicText(
                        text = stageText,
                        style = TextStyle(color = colors.secondaryLabel, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    )
                }
                if (entry.lookupCount > 1) {
                    Box(
                        modifier = Modifier
                            .clip(Capsule())
                            .background(colors.accent.copy(alpha = 0.12f))
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        BasicText(
                            text = "查 ${entry.lookupCount} 次",
                            style = TextStyle(color = colors.accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
            }

            WordSpeakCircleButton(
                word = entry.word,
                size = 40.dp,
                iconSize = 20.dp,
                onClick = { onSpeakWord(entry.word) }
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BasicText(
                text = entry.word,
                style = TextStyle(
                    color = colors.label,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp,
                    textAlign = TextAlign.Center
                )
            )
            if (entry.phonetic.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                BasicText(
                    text = "/${entry.phonetic}/",
                    style = TextStyle(color = colors.accent, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                )
            }

            if (highlightedSentence != null) {
                Spacer(Modifier.height(26.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedRectangle(18.dp))
                        .background(colors.contextTint)
                        .padding(16.dp)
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
                        SentenceSpeakPill(
                            text = sentenceText,
                            idleLabel = "朗读",
                            onClick = { onSpeakSentence(sentenceText) }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    BasicText(
                        text = highlightedSentence,
                        style = TextStyle(color = colors.label, fontSize = 15.5.sp, lineHeight = 23.sp)
                    )
                }
            }
        }

        BasicText(
            text = "轻点翻面查看释义",
            style = TextStyle(color = colors.tertiaryLabel, fontSize = 12.sp, textAlign = TextAlign.Center),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun FlashcardBackContent(
    entry: VocabEntry,
    onSpeakWord: (String) -> Unit,
    onSpeakSentence: (String) -> Unit,
    onOpenWordDetail: () -> Unit,
    onLookupSibling: (String, String) -> Unit
) {
    val colors = AppleTheme.colors
    val primarySentence = entry.primarySentence
    val sentenceText = primarySentence?.text?.ifBlank { entry.contextSentence } ?: entry.contextSentence
    val siblings = remember(primarySentence, entry.word) {
        primarySentence?.linkedWords
            ?.filter { !it.word.equals(entry.word, ignoreCase = true) }
            .orEmpty()
    }
    val siblingNames = remember(siblings) { siblings.map { it.word } }
    val highlightedSentence = remember(sentenceText, entry.word, siblingNames, colors.isDark) {
        if (sentenceText.isBlank()) null
        else ComposeHighlightUtil.highlightPrimaryAndSiblings(
            sentence = sentenceText,
            primaryWord = entry.word,
            siblingWords = siblingNames,
            primaryColor = colors.accent,
            primaryBg = colors.accent.copy(alpha = 0.16f),
            siblingColor = colors.orange,
            siblingBg = colors.orange.copy(alpha = 0.12f)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(22.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                BasicText(
                    text = entry.word,
                    style = TextStyle(color = colors.label, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                )
                if (entry.phonetic.isNotBlank()) {
                    BasicText(
                        text = "/${entry.phonetic}/",
                        style = TextStyle(color = colors.accent, fontSize = 14.sp)
                    )
                }
            }
            WordSpeakCircleButton(
                word = entry.word,
                size = 38.dp,
                iconSize = 19.dp,
                onClick = { onSpeakWord(entry.word) }
            )
        }

        Spacer(Modifier.height(14.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BasicText(
                text = entry.translation.ifBlank { "暂无中文释义" },
                style = TextStyle(color = colors.label, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium)
            )

            if (highlightedSentence != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedRectangle(16.dp))
                        .background(colors.contextTint)
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = "例句",
                            style = TextStyle(color = colors.accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.weight(1f)
                        )
                        SentenceSpeakPill(
                            text = sentenceText,
                            idleLabel = "朗读",
                            onClick = { onSpeakSentence(sentenceText) }
                        )
                    }
                    Spacer(Modifier.height(7.dp))
                    BasicText(
                        text = highlightedSentence,
                        style = TextStyle(color = colors.label, fontSize = 14.sp, lineHeight = 21.sp)
                    )
                    if (siblings.isNotEmpty()) {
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
                            siblings.forEach { sib ->
                                Box(
                                    modifier = Modifier
                                        .clip(Capsule())
                                        .background(colors.orange.copy(alpha = 0.16f))
                                        .clickable { onLookupSibling(sib.word, sentenceText) }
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

            if (entry.aiNote.isNotBlank()) {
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
                        text = entry.aiNote,
                        style = TextStyle(color = colors.label, fontSize = 13.5.sp, lineHeight = 20.sp)
                    )
                }
            }

            if (entry.userNote.isNotBlank()) {
                BasicText(
                    text = "笔记：${entry.userNote}",
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp, lineHeight = 19.sp)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                text = if (entry.sentences.size > 1) "关联 ${entry.sentences.size} 条例句" else "轻点翻回正面",
                style = TextStyle(color = colors.tertiaryLabel, fontSize = 12.sp)
            )
            BasicText(
                text = "查看详情 ›",
                style = TextStyle(color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.clickable(onClick = onOpenWordDetail)
            )
        }
    }
}
