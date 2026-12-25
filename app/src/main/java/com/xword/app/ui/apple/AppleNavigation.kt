package com.xword.app.ui.apple

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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

sealed interface AppSubPage {
    data object DailyLimit : AppSubPage
    data object ReminderTime : AppSubPage
    data object Pronunciation : AppSubPage
    data object AiConfig : AppSubPage
    data object Export : AppSubPage
    data object ModuleInfo : AppSubPage
    data class WordDetail(val wordId: Long, val backLabel: String) : AppSubPage
    data object Search : AppSubPage
}

/**
 * Native iOS UINavigationController-style horizontal push transition with parallax background
 * shift, subtle scrim, left edge drop shadow, and smooth spring animations on both push & pop.
 */
@Composable
fun ApplePushNavigator(
    subPage: AppSubPage?,
    onBack: () -> Unit,
    baseContent: @Composable () -> Unit,
    subPageContent: @Composable (AppSubPage) -> Unit
) {
    BackHandler(enabled = subPage != null) { onBack() }

    val progress = remember { Animatable(0f) }
    var retainedPage by remember { mutableStateOf<AppSubPage?>(null) }

    LaunchedEffect(subPage) {
        if (subPage != null) {
            retainedPage = subPage
            progress.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.88f, stiffness = 360f)
            )
        } else {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.92f, stiffness = 420f)
            )
            retainedPage = null
        }
    }

    val density = LocalDensity.current
    val edgeShadowWidthPx = with(density) { 18.dp.toPx() }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val p = progress.value

        // Base content with iOS parallax shift + dimming scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = -0.24f * widthPx * p
                }
        ) {
            baseContent()

            if (p > 0.005f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.16f * p))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onBack
                        )
                )
            }
        }

        // Pushed full-screen subpage sliding cleanly from right
        val pageToRender = subPage ?: retainedPage
        if (pageToRender != null && (p > 0.005f || subPage != null)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = (1f - p) * widthPx
                    }
            ) {
                // Soft left-edge elevation shadow
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(18.dp)
                        .graphicsLayer { translationX = -edgeShadowWidthPx }
                        .background(
                            Brush.horizontalGradient(
                                0f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.12f * p)
                            )
                        )
                )
                subPageContent(pageToRender)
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
