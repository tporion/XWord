package com.xword.app.ui.apple

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.Capsule
import com.xword.app.XWordApp
import com.xword.app.util.WordAudioPlayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Tri-state reactive sentence speak capsule ("朗读" / "合成中…" / "停止").
 *
 * - Debounces the loading state by 150ms so locally cached 1ms audio never flickers.
 * - Filters playbackState per key so scrolling 1,000+ rows never triggers global recomposition.
 * - Tapping while loading or playing toggles cleanly to STOP (handled in WordAudioPlayer).
 */
@Composable
fun SentenceSpeakPill(
    text: String,
    idleLabel: String = "朗读",
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppleTheme.colors
    val normalizedKey = remember(text) { WordAudioPlayer.AudioPlaybackState.normalizeKey(text) }
    val phaseForKey by remember(normalizedKey) {
        XWordApp.instance.audioPlayer.playbackState
            .map { state ->
                if (state.phase != WordAudioPlayer.PlaybackPhase.IDLE &&
                    normalizedKey.isNotEmpty() &&
                    state.activeKey == normalizedKey
                ) {
                    state.phase
                } else {
                    WordAudioPlayer.PlaybackPhase.IDLE
                }
            }
            .distinctUntilChanged()
    }.collectAsState(initial = WordAudioPlayer.PlaybackPhase.IDLE)
    val isRawLoading = phaseForKey == WordAudioPlayer.PlaybackPhase.LOADING
    val isPlaying = phaseForKey == WordAudioPlayer.PlaybackPhase.PLAYING

    var showLoading by remember(normalizedKey) { mutableStateOf(false) }
    LaunchedEffect(isRawLoading) {
        if (isRawLoading) {
            delay(150L)
            showLoading = true
        } else {
            showLoading = false
        }
    }

    val pulseAlpha = if (showLoading) {
        val infinite = rememberInfiniteTransition(label = "tts_loading_pulse")
        val a by infinite.animateFloat(
            initialValue = 0.52f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 680, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "tts_loading_alpha"
        )
        a
    } else {
        1f
    }

    val bgColor by animateColorAsState(
        targetValue = when {
            isPlaying -> colors.accent
            showLoading -> colors.accent.copy(alpha = 0.20f)
            else -> colors.accent.copy(alpha = 0.12f)
        },
        animationSpec = tween(160),
        label = "speak_pill_bg"
    )
    val fgColor by animateColorAsState(
        targetValue = if (isPlaying) Color.White else colors.accent,
        animationSpec = tween(160),
        label = "speak_pill_fg"
    )

    val labelText = when {
        isPlaying -> "停止"
        showLoading -> "合成中…"
        else -> idleLabel
    }

    Row(
        modifier = modifier
            .defaultMinSize(minWidth = 56.dp)
            .clip(Capsule())
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .alpha(pulseAlpha),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
    ) {
        if (isPlaying) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
        BasicText(
            text = labelText,
            style = TextStyle(
                color = fgColor,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        )
    }
}

/**
 * Tri-state circular speaker button for single words (home flashcard, word detail, lookup popup, wordbook).
 * Filters playbackState per key so only the active row recomposes.
 */
@Composable
fun WordSpeakCircleButton(
    word: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    iconSize: Dp = 19.dp
) {
    val colors = AppleTheme.colors
    val normalizedKey = remember(word) { WordAudioPlayer.AudioPlaybackState.normalizeKey(word) }
    val phaseForKey by remember(normalizedKey) {
        XWordApp.instance.audioPlayer.playbackState
            .map { state ->
                if (state.phase != WordAudioPlayer.PlaybackPhase.IDLE &&
                    normalizedKey.isNotEmpty() &&
                    state.activeKey == normalizedKey
                ) {
                    state.phase
                } else {
                    WordAudioPlayer.PlaybackPhase.IDLE
                }
            }
            .distinctUntilChanged()
    }.collectAsState(initial = WordAudioPlayer.PlaybackPhase.IDLE)
    val isRawLoading = phaseForKey == WordAudioPlayer.PlaybackPhase.LOADING
    val isPlaying = phaseForKey == WordAudioPlayer.PlaybackPhase.PLAYING

    var showLoading by remember(normalizedKey) { mutableStateOf(false) }
    LaunchedEffect(isRawLoading) {
        if (isRawLoading) {
            delay(150L)
            showLoading = true
        } else {
            showLoading = false
        }
    }

    val pulseAlpha = if (showLoading) {
        val infinite = rememberInfiniteTransition(label = "word_loading_pulse")
        val a by infinite.animateFloat(
            initialValue = 0.45f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(650, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "word_loading_alpha"
        )
        a
    } else {
        1f
    }

    val bgColor by animateColorAsState(
        targetValue = when {
            isPlaying -> colors.accent
            showLoading -> colors.accent.copy(alpha = 0.22f)
            else -> colors.accent.copy(alpha = 0.12f)
        },
        animationSpec = tween(160),
        label = "word_btn_bg"
    )
    val iconColor by animateColorAsState(
        targetValue = if (isPlaying) Color.White else colors.accent,
        animationSpec = tween(160),
        label = "word_btn_fg"
    )

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bgColor)
            .clickable(onClick = onClick)
            .alpha(pulseAlpha),
        contentAlignment = Alignment.Center
    ) {
        Image(
            imageVector = AppleIcons.Speaker,
            contentDescription = if (isPlaying) "停止朗读" else "播放发音",
            colorFilter = ColorFilter.tint(iconColor),
            modifier = Modifier.size(iconSize)
        )
    }
}
