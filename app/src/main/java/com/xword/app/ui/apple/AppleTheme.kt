package com.xword.app.ui.apple

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle

@Immutable
data class AppleColors(
    val isDark: Boolean,
    val background: Color,
    val card: Color,
    val elevatedCard: Color,
    val secondaryFill: Color,
    val tertiaryFill: Color,
    val separator: Color,
    val label: Color,
    val secondaryLabel: Color,
    val tertiaryLabel: Color,
    val accent: Color,
    val green: Color,
    val orange: Color,
    val red: Color,
    val indigo: Color,
    val contextTint: Color,
    val aiTint: Color,
)

private val LightAppleColors = AppleColors(
    isDark = false,
    background = Color(0xFFF2F2F7),
    card = Color(0xFFFFFFFF),
    elevatedCard = Color(0xFFFFFFFF),
    secondaryFill = Color(0x18787880),
    tertiaryFill = Color(0x10767680),
    separator = Color(0x1F3C3C43),
    label = Color(0xFF000000),
    secondaryLabel = Color(0x993C3C43),
    tertiaryLabel = Color(0x663C3C43),
    accent = Color(0xFF007AFF),
    green = Color(0xFF34C759),
    orange = Color(0xFFFF9500),
    red = Color(0xFFFF3B30),
    indigo = Color(0xFF5856D6),
    contextTint = Color(0x10007AFF),
    aiTint = Color(0x125856D6)
)

private val DarkAppleColors = AppleColors(
    isDark = true,
    background = Color(0xFF000000),
    card = Color(0xFF1C1C1E),
    elevatedCard = Color(0xFF2C2C2E),
    secondaryFill = Color(0x47787880),
    tertiaryFill = Color(0x33767680),
    separator = Color(0x52545458),
    label = Color(0xFFFFFFFF),
    secondaryLabel = Color(0x99EBEBF5),
    tertiaryLabel = Color(0x66EBEBF5),
    accent = Color(0xFF0A84FF),
    green = Color(0xFF30D158),
    orange = Color(0xFFFF9F0A),
    red = Color(0xFFFF453A),
    indigo = Color(0xFF5E5CE6),
    contextTint = Color(0x1F0A84FF),
    aiTint = Color(0x225E5CE6)
)

val LocalAppleColors = staticCompositionLocalOf { LightAppleColors }

object AppleTheme {
    val colors: AppleColors
        @Composable get() = LocalAppleColors.current
}

object AppleDimens {
    val ScreenHorizontalPadding: Dp = 16.dp
    val CardRadius: Dp = 20.dp
    val SectionSpacing: Dp = 18.dp
    val RowMinHeight: Dp = 52.dp
    val DockBottomClearance: Dp = 104.dp
}

object AppleShapes {
    val Card28: Shape = RoundedRectangle(28.dp)
    val Card22: Shape = RoundedRectangle(22.dp)
    val Card20: Shape = RoundedRectangle(20.dp)
    val Card16: Shape = RoundedRectangle(16.dp)
    val Card14: Shape = RoundedRectangle(14.dp)
    val Card12: Shape = RoundedRectangle(12.dp)
    val Card10: Shape = RoundedRectangle(10.dp)
    val Pill: Shape = Capsule()

    val GroupedSingle: Shape = RoundedRectangle(AppleDimens.CardRadius)
    val GroupedFirst: Shape = RoundedCornerShape(
        topStart = AppleDimens.CardRadius,
        topEnd = AppleDimens.CardRadius,
        bottomStart = 0.dp,
        bottomEnd = 0.dp
    )
    val GroupedMiddle: Shape = RectangleShape
    val GroupedLast: Shape = RoundedCornerShape(
        topStart = 0.dp,
        topEnd = 0.dp,
        bottomStart = AppleDimens.CardRadius,
        bottomEnd = AppleDimens.CardRadius
    )

    fun cardFor(cornerRadius: Dp): Shape = when (cornerRadius) {
        28.dp -> Card28
        22.dp -> Card22
        20.dp -> Card20
        16.dp -> Card16
        14.dp -> Card14
        12.dp -> Card12
        10.dp -> Card10
        else -> RoundedRectangle(cornerRadius)
    }
}

enum class AppleRowPosition {
    SINGLE, FIRST, MIDDLE, LAST
}

fun appleRowPosition(index: Int, count: Int): AppleRowPosition = when {
    count <= 1 -> AppleRowPosition.SINGLE
    index <= 0 -> AppleRowPosition.FIRST
    index >= count - 1 -> AppleRowPosition.LAST
    else -> AppleRowPosition.MIDDLE
}

@Composable
fun AppleThemeRoot(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) DarkAppleColors else LightAppleColors
    CompositionLocalProvider(LocalAppleColors provides palette) {
        content()
    }
}

/**
 * Apple HIG Inset Grouped Card using cached Kyant0 continuous squircle corners.
 */
@Composable
fun AppleCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = AppleDimens.CardRadius,
    containerColor: Color = AppleTheme.colors.card,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = AppleTheme.colors
    val shape = remember(cornerRadius) { AppleShapes.cardFor(cornerRadius) }
    Column(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .then(
                if (colors.isDark) {
                    Modifier.border(0.5.dp, Color.White.copy(alpha = 0.08f), shape)
                } else {
                    Modifier.border(0.5.dp, Color.Black.copy(alpha = 0.04f), shape)
                }
            ),
        content = content
    )
}

/**
 * Row wrapper matching Apple Inset Grouped cards while allowing true LazyColumn virtualization.
 */
@Composable
fun AppleGroupedRowContainer(
    position: AppleRowPosition,
    modifier: Modifier = Modifier,
    containerColor: Color = AppleTheme.colors.card,
    dividerIndent: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = when (position) {
        AppleRowPosition.SINGLE -> AppleShapes.GroupedSingle
        AppleRowPosition.FIRST -> AppleShapes.GroupedFirst
        AppleRowPosition.MIDDLE -> AppleShapes.GroupedMiddle
        AppleRowPosition.LAST -> AppleShapes.GroupedLast
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(containerColor)
    ) {
        content()
        if (position == AppleRowPosition.FIRST || position == AppleRowPosition.MIDDLE) {
            AppleHairlineDivider(startIndent = dividerIndent)
        }
    }
}

@Composable
fun AppleHairlineDivider(
    modifier: Modifier = Modifier,
    startIndent: Dp = 16.dp
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = startIndent)
            .height(0.5.dp)
            .background(AppleTheme.colors.separator)
    )
}

@Composable
fun AppleSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(
            text = title,
            style = TextStyle(
                color = AppleTheme.colors.secondaryLabel,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.2.sp
            ),
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}

/**
 * Authentic iOS Segmented Control with spring-sliding elevated pill thumb.
 */
@Composable
fun AppleSegmentedControl(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppleTheme.colors
    val trackShape = Capsule()
    BoxWithConstraints(
        modifier = modifier
            .height(36.dp)
            .clip(trackShape)
            .background(colors.secondaryFill)
            .padding(3.dp)
    ) {
        val segmentWidth = maxWidth / items.size.coerceAtLeast(1)
        val thumbOffset by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 480f),
            label = "seg_thumb"
        )

        // Sliding thumb
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .shadow(
                    elevation = if (colors.isDark) 0.dp else 2.dp,
                    shape = Capsule(),
                    ambientColor = Color.Black.copy(alpha = 0.14f),
                    spotColor = Color.Black.copy(alpha = 0.14f)
                )
                .clip(Capsule())
                .background(if (colors.isDark) Color(0xFF636366) else Color.White)
        )

        Row(modifier = Modifier.fillMaxSize()) {
            items.forEachIndexed { idx, title ->
                val selected = idx == selectedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSelect(idx) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            color = if (selected) colors.label else colors.secondaryLabel,
                            fontSize = 13.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    )
                }
            }
        }
    }
}

/**
 * Authentic iOS Toggle Switch (Apple green track + smooth spring white thumb).
 */
@Composable
fun AppleSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppleTheme.colors
    val trackColor by animateColorAsState(
        targetValue = if (checked) colors.green else colors.secondaryFill,
        label = "switch_track"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 500f),
        label = "switch_thumb"
    )

    Box(
        modifier = modifier
            .width(50.dp)
            .height(30.dp)
            .clip(Capsule())
            .background(trackColor)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onCheckedChange(!checked) }
            )
            .padding(2.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(26.dp)
                .shadow(2.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}
