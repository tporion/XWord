package com.xword.app.ui.apple

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

sealed interface AppSubPage {
    data object DailyLimit : AppSubPage
    data object ReminderTime : AppSubPage
    data object Pronunciation : AppSubPage
    data object AiConfig : AppSubPage
    data object Export : AppSubPage
    data object ModuleInfo : AppSubPage
    data object About : AppSubPage
    data object MemoryCurve : AppSubPage
    data class CurveWordList(
        val title: String,
        val stageFilter: Int? = null,
        val dayOffset: Int? = null
    ) : AppSubPage
    data class WordDetail(val wordId: Long, val backLabel: String) : AppSubPage
    data object Search : AppSubPage
}

/**
 * Multi-level Apple horizontal push navigator enhanced with native Android 14+
 * rounded-corner Predictive Back gestures (Option A):
 * - Pushing a page slides cleanly from the right with underlying parallax & scrim.
 * - Tapping the `< Back` button pops with a crisp iOS spring slide.
 * - Swiping from the left or right screen edge interactively scales down the foreground page
 *   into a floating rounded-corner card (0dp -> 32dp) shifting away from the swipe edge,
 *   live-revealing the underlying page (including nested Search -> WordDetail stacks and the
 *   floating Liquid Glass dock).
 */
@Composable
fun ApplePushNavigator(
    backStack: List<AppSubPage>,
    onPop: () -> Unit,
    baseContent: @Composable (coverProgress: Float) -> Unit,
    subPageContent: @Composable (AppSubPage) -> Unit
) {
    val scope = rememberCoroutineScope()
    val latestBackStack by rememberUpdatedState(backStack)
    val latestOnPop by rememberUpdatedState(onPop)

    val pushAnim = remember { Animatable(if (backStack.isEmpty()) 0f else 1f) }
    val gestureAnim = remember { Animatable(0f) }
    val commitExitAnim = remember { Animatable(0f) }

    var activeTopPage by remember { mutableStateOf(backStack.lastOrNull()) }
    var prevStackSize by remember { mutableIntStateOf(backStack.size) }
    var gestureMode by remember { mutableStateOf(false) }
    var gestureEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var committingGesturePop by remember { mutableStateOf(false) }
    var exitAnimToken by remember { mutableIntStateOf(0) }
    var commitExitJob by remember { mutableStateOf<Job?>(null) }

    // Synchronize push & programmatic pop animations when backStack changes
    LaunchedEffect(backStack) {
        val newSize = backStack.size
        val oldSize = prevStackSize
        prevStackSize = newSize

        when {
            newSize > oldSize -> {
                // Cancel any active gesture exit so its finally block never pops/corrupts the new page
                exitAnimToken++
                commitExitJob?.cancel()
                commitExitJob = null
                committingGesturePop = false
                gestureMode = false
                gestureAnim.snapTo(0f)
                commitExitAnim.snapTo(0f)
                activeTopPage = backStack.last()
                pushAnim.snapTo(0f)
                pushAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.88f, stiffness = 360f)
                )
            }

            committingGesturePop -> {
                // The in-progress gesture exit owns this pop animation and reconciliation
                return@LaunchedEffect
            }

            newSize < oldSize -> {
                // Programmatic pop (top bar `< Back`, Save, or deletion)
                gestureMode = false
                gestureAnim.snapTo(0f)
                commitExitAnim.snapTo(0f)
                pushAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.92f, stiffness = 420f)
                )
                val current = latestBackStack
                if (current.isNotEmpty()) {
                    activeTopPage = current.last()
                    pushAnim.snapTo(1f)
                } else {
                    activeTopPage = null
                }
            }

            else -> {
                // Same stack size (initial composition or post-gesture reconciliation)
                val current = latestBackStack
                activeTopPage = current.lastOrNull()
                if (activeTopPage == null) {
                    gestureMode = false
                    pushAnim.snapTo(0f)
                }
            }
        }
    }

    // Native Android 14+ interactive Predictive Back handler
    PredictiveBackHandler(enabled = backStack.isNotEmpty()) { backEvents ->
        if (committingGesturePop) return@PredictiveBackHandler
        var sawProgress = false
        try {
            backEvents.collect { event ->
                sawProgress = true
                gestureMode = true
                gestureEdge = event.swipeEdge
                gestureAnim.snapTo(event.progress.coerceIn(0f, 1f))
            }
            // Gesture committed (or instant back press on Android <=13 / 3-button nav)
            if (sawProgress && gestureAnim.value > 0.01f) {
                val myToken = ++exitAnimToken
                committingGesturePop = true
                val nextSize = (latestBackStack.size - 1).coerceAtLeast(0)
                prevStackSize = nextSize
                // Update stack synchronously BEFORE the 180ms exit fade/slide runs so immediate taps
                // on the newly revealed page never collide with a delayed pop.
                latestOnPop()
                commitExitJob?.cancel()
                commitExitJob = scope.launch {
                    try {
                        commitExitAnim.snapTo(0f)
                        commitExitAnim.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(durationMillis = 180, easing = FastOutLinearInEasing)
                        )
                    } finally {
                        if (exitAnimToken == myToken) {
                            val current = latestBackStack
                            activeTopPage = current.lastOrNull()
                            pushAnim.snapTo(if (current.isNotEmpty()) 1f else 0f)
                            gestureMode = false
                            gestureAnim.snapTo(0f)
                            commitExitAnim.snapTo(0f)
                            committingGesturePop = false
                            commitExitJob = null
                        }
                    }
                }
            } else {
                gestureMode = false
                latestOnPop()
            }
        } catch (ce: CancellationException) {
            // User cancelled predictive back by sliding finger back toward the edge
            if (!committingGesturePop) {
                scope.launch {
                    gestureAnim.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f)
                    )
                    gestureMode = false
                }
            }
            throw ce
        }
    }

    val density = LocalDensity.current
    val edgeShadowWidthPx = with(density) { 18.dp.toPx() }
    val maxCornerRadiusDp = 32.dp
    val maxCardShadowPx = with(density) { 18.dp.toPx() }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)

        val gRaw = gestureAnim.value.coerceIn(0f, 1f)
        // Decelerated progress curve for natural finger-resistance feel
        val gEased = 1f - (1f - gRaw) * (1f - gRaw)
        val exitP = commitExitAnim.value.coerceIn(0f, 1f)

        // Normalized foreground coverage (1f = fully covered, 0f = completely revealed)
        val effectiveCover: Float = if (gestureMode) {
            ((1f - gEased) * (1f - exitP)).coerceIn(0f, 1f)
        } else {
            pushAnim.value.coerceIn(0f, 1f)
        }

        // Determine which underlying subpage (if any) sits directly below activeTopPage.
        val underlyingSubPage: AppSubPage? = when {
            activeTopPage == null -> null
            backStack.lastOrNull() == activeTopPage -> backStack.getOrNull(backStack.size - 2)
            else -> backStack.lastOrNull()
        }

        // Only reveal the Liquid Glass dock on baseContent when we are at depth <= 1
        val baseCoverProgress: Float = when {
            activeTopPage == null -> 0f
            underlyingSubPage != null -> 1f
            else -> effectiveCover
        }

        // Layer 0: Base Tabs + Liquid Glass Dock
        val baseParallaxDirection = if (gestureMode && gestureEdge == BackEventCompat.EDGE_RIGHT) 0.08f else -0.22f
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (underlyingSubPage == null) {
                        translationX = baseParallaxDirection * widthPx * effectiveCover
                    }
                }
        ) {
            baseContent(baseCoverProgress)

            if (underlyingSubPage == null && effectiveCover > 0.005f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.16f * effectiveCover))
                )
            }
        }

        // Layer 1: Underlying nested subpage (e.g. Search sitting live beneath WordDetail)
        if (underlyingSubPage != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = baseParallaxDirection * widthPx * effectiveCover
                    }
            ) {
                subPageContent(underlyingSubPage)

                if (effectiveCover > 0.005f) {
                    val consumeModifier = if (effectiveCover > 0.05f) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                    } else {
                        Modifier
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.16f * effectiveCover))
                            .then(consumeModifier)
                    )
                }
            }
        }

        // Layer 2: Active foreground subpage (Push slide OR Option A rounded-corner predictive back card)
        val topPage = activeTopPage
        if (topPage != null && (effectiveCover > 0.002f || gestureMode || backStack.isNotEmpty())) {
            val isExitingForeground = committingGesturePop || (!gestureMode && backStack.lastOrNull() != topPage)
            val cornerProgress = if (gestureMode) (gRaw / 0.22f).coerceIn(0f, 1f) else 0f
            val cornerDp = maxCornerRadiusDp * cornerProgress
            val edgeSign = if (gestureEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f

            val fgScale = if (gestureMode) {
                (1f - 0.11f * gEased) - (0.05f * exitP)
            } else {
                1f
            }
            val fgTranslationX = if (gestureMode) {
                edgeSign * widthPx * (0.26f * gEased + 0.36f * exitP)
            } else {
                (1f - pushAnim.value) * widthPx
            }
            val fgAlpha = if (gestureMode) {
                (1f - exitP).coerceIn(0f, 1f)
            } else {
                1f
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = fgScale
                        scaleY = fgScale
                        translationX = fgTranslationX
                        alpha = fgAlpha
                        if (cornerProgress > 0.01f) {
                            shape = RoundedCornerShape(cornerDp)
                            clip = true
                            shadowElevation = maxCardShadowPx * cornerProgress * (1f - exitP)
                        }
                    }
            ) {
                // Soft left-edge elevation shadow during standard horizontal push/pop
                if (!gestureMode && pushAnim.value > 0.005f) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(18.dp)
                            .graphicsLayer { translationX = -edgeShadowWidthPx }
                            .background(
                                Brush.horizontalGradient(
                                    0f to Color.Transparent,
                                    1f to Color.Black.copy(alpha = 0.12f * pushAnim.value)
                                )
                            )
                    )
                }
                subPageContent(topPage)
                if (isExitingForeground) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                    )
                }
            }
        }
    }
}

/**
 * Standard Apple iOS navigation bar + full-screen background for pushed secondary pages.
 */
@Composable
fun AppleSubPageScaffold(
    title: String,
    backLabel: String,
    onBack: () -> Unit,
    trailing: @Composable (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = AppleTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .statusBarsPadding()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 8.dp)
        ) {
            // Left back button (< 设置)
            Row(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(end = 96.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onBack
                    )
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    imageVector = AppleIcons.ChevronLeft,
                    contentDescription = "返回",
                    colorFilter = ColorFilter.tint(colors.accent),
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(2.dp))
                BasicText(
                    text = backLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = colors.accent,
                        fontSize = 16.5.sp,
                        fontWeight = FontWeight.Normal
                    )
                )
            }

            // Centered navigation title
            BasicText(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = colors.label,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 92.dp)
            )

            // Optional trailing action
            if (trailing != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 6.dp)
                ) {
                    trailing()
                }
            }
        }

        AppleHairlineDivider(startIndent = 0.dp)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            content = content
        )
    }
}
