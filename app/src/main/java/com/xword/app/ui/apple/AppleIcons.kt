package com.xword.app.ui.apple

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Clean SF-Symbols-inspired vector icon set for Apple iOS 26 UI.
 */
object AppleIcons {

    val Cards: ImageVector by lazy {
        ImageVector.Builder("Cards", 24.dp, 24.dp, 24f, 24f).apply {
            // Back stacked card outline
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(6.5f, 4.5f)
                horizontalLineTo(17.5f)
                arcToRelative(2f, 2f, 0f, false, true, 2f, 2f)
                verticalLineTo(7.2f)
            }
            // Main front rounded card
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4f, 9.2f)
                arcToRelative(2.2f, 2.2f, 0f, false, true, 2.2f, -2.2f)
                horizontalLineTo(17.8f)
                arcToRelative(2.2f, 2.2f, 0f, false, true, 2.2f, 2.2f)
                verticalLineTo(17.8f)
                arcToRelative(2.2f, 2.2f, 0f, false, true, -2.2f, 2.2f)
                horizontalLineTo(6.2f)
                arcToRelative(2.2f, 2.2f, 0f, false, true, -2.2f, -2.2f)
                close()
            }
            // Inner lines
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(8f, 12.2f)
                horizontalLineTo(16f)
                moveTo(8f, 15.6f)
                horizontalLineTo(13f)
            }
        }.build()
    }

    val CardsFilled: ImageVector by lazy {
        ImageVector.Builder("CardsFilled", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6.5f, 3.8f)
                horizontalLineTo(17.5f)
                arcToRelative(2.2f, 2.2f, 0f, false, true, 2.1f, 1.6f)
                horizontalLineTo(4.4f)
                arcToRelative(2.2f, 2.2f, 0f, false, true, 2.1f, -1.6f)
                close()
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(6.2f, 7f)
                horizontalLineTo(17.8f)
                arcToRelative(2.4f, 2.4f, 0f, false, true, 2.4f, 2.4f)
                verticalLineTo(17.8f)
                arcToRelative(2.4f, 2.4f, 0f, false, true, -2.4f, 2.4f)
                horizontalLineTo(6.2f)
                arcToRelative(2.4f, 2.4f, 0f, false, true, -2.4f, -2.4f)
                verticalLineTo(9.4f)
                arcToRelative(2.4f, 2.4f, 0f, false, true, 2.4f, -2.4f)
                close()
            }
        }.build()
    }

    val Book: ImageVector by lazy {
        ImageVector.Builder("Book", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4.5f, 5.2f)
                arcToRelative(2.2f, 2.2f, 0f, false, true, 2.2f, -2.2f)
                horizontalLineTo(18.5f)
                arcToRelative(1f, 1f, 0f, false, true, 1f, 1f)
                verticalLineTo(19f)
                arcToRelative(1f, 1f, 0f, false, true, -1f, 1f)
                horizontalLineTo(6.7f)
                arcToRelative(2.2f, 2.2f, 0f, false, true, -2.2f, -2.2f)
                close()
                moveTo(4.5f, 17.5f)
                arcToRelative(2f, 2f, 0f, false, true, 2f, -2f)
                horizontalLineTo(19.5f)
            }
        }.build()
    }

    val BookFilled: ImageVector by lazy {
        ImageVector.Builder("BookFilled", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6.7f, 3f)
                horizontalLineTo(18.5f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, 1.5f, 1.5f)
                verticalLineTo(19.5f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, -1.5f, 1.5f)
                horizontalLineTo(6.7f)
                arcToRelative(2.7f, 2.7f, 0f, false, true, -2.7f, -2.7f)
                verticalLineTo(5.7f)
                arcToRelative(2.7f, 2.7f, 0f, false, true, 2.7f, -2.7f)
                close()
                moveTo(6.7f, 16.5f)
                arcToRelative(1.2f, 1.2f, 0f, false, false, 0f, 2.4f)
                horizontalLineTo(17.8f)
                verticalLineTo(16.5f)
                close()
            }
        }.build()
    }

    val Settings: ImageVector by lazy {
        ImageVector.Builder("Settings", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.85f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 15.2f)
                arcToRelative(3.2f, 3.2f, 0f, true, false, 0f, -6.4f)
                arcToRelative(3.2f, 3.2f, 0f, true, false, 0f, 6.4f)
                close()
                moveTo(19.4f, 15f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, 0.33f, 1.82f)
                lineToRelative(0.06f, 0.06f)
                arcToRelative(2f, 2f, 0f, true, true, -2.83f, 2.83f)
                lineToRelative(-0.06f, -0.06f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, -1.82f, -0.33f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, -1f, 1.51f)
                verticalLineTo(21f)
                arcToRelative(2f, 2f, 0f, true, true, -4f, 0f)
                verticalLineToRelative(-0.09f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, -1.08f, -1.51f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, -1.82f, 0.33f)
                lineToRelative(-0.06f, 0.06f)
                arcToRelative(2f, 2f, 0f, true, true, -2.83f, -2.83f)
                lineToRelative(0.06f, -0.06f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, 0.33f, -1.82f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, -1.51f, -1f)
                horizontalLineTo(3f)
                arcToRelative(2f, 2f, 0f, true, true, 0f, -4f)
                horizontalLineToRelative(0.09f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, 1.51f, -1.08f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, -0.33f, -1.82f)
                lineToRelative(-0.06f, -0.06f)
                arcToRelative(2f, 2f, 0f, true, true, 2.83f, -2.83f)
                lineToRelative(0.06f, 0.06f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, 1.82f, 0.33f)
                horizontalLineToRelative(0.08f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, 1f, -1.51f)
                verticalLineTo(3f)
                arcToRelative(2f, 2f, 0f, true, true, 4f, 0f)
                verticalLineToRelative(0.09f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, 1f, 1.51f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, 1.82f, -0.33f)
                lineToRelative(0.06f, -0.06f)
                arcToRelative(2f, 2f, 0f, true, true, 2.83f, 2.83f)
                lineToRelative(-0.06f, 0.06f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, -0.33f, 1.82f)
                verticalLineToRelative(0.08f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, 1.51f, 1f)
                horizontalLineTo(21f)
                arcToRelative(2f, 2f, 0f, true, true, 0f, 4f)
                horizontalLineToRelative(-0.09f)
                arcToRelative(1.65f, 1.65f, 0f, false, false, -1.51f, 1f)
                close()
            }
        }.build()
    }

    val Search: ImageVector by lazy {
        ImageVector.Builder("Search", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.1f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(10.8f, 17.6f)
                arcToRelative(6.8f, 6.8f, 0f, true, false, 0f, -13.6f)
                arcToRelative(6.8f, 6.8f, 0f, true, false, 0f, 13.6f)
                close()
                moveTo(15.8f, 15.8f)
                lineTo(20.2f, 20.2f)
            }
        }.build()
    }

    val Speaker: ImageVector by lazy {
        ImageVector.Builder("Speaker", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(4f, 9.2f)
                horizontalLineTo(7.4f)
                lineTo(12.2f, 5.2f)
                arcToRelative(0.7f, 0.7f, 0f, false, true, 1.15f, 0.54f)
                verticalLineTo(18.26f)
                arcToRelative(0.7f, 0.7f, 0f, false, true, -1.15f, 0.54f)
                lineTo(7.4f, 14.8f)
                horizontalLineTo(4f)
                arcToRelative(1f, 1f, 0f, false, true, -1f, -1f)
                verticalLineTo(10.2f)
                arcToRelative(1f, 1f, 0f, false, true, 1f, -1f)
                close()
            }
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(16.2f, 8.8f)
                arcToRelative(4.5f, 4.5f, 0f, false, true, 0f, 6.4f)
                moveTo(18.9f, 6.2f)
                arcToRelative(8.2f, 8.2f, 0f, false, true, 0f, 11.6f)
            }
        }.build()
    }

    val Eye: ImageVector by lazy {
        ImageVector.Builder("Eye", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(2.5f, 12f)
                curveTo(4.6f, 7.6f, 8.1f, 5.5f, 12f, 5.5f)
                curveTo(15.9f, 5.5f, 19.4f, 7.6f, 21.5f, 12f)
                curveTo(19.4f, 16.4f, 15.9f, 18.5f, 12f, 18.5f)
                curveTo(8.1f, 18.5f, 4.6f, 16.4f, 2.5f, 12f)
                close()
                moveTo(12f, 14.8f)
                arcToRelative(2.8f, 2.8f, 0f, true, false, 0f, -5.6f)
                arcToRelative(2.8f, 2.8f, 0f, true, false, 0f, 5.6f)
                close()
            }
        }.build()
    }

    val EyeOff: ImageVector by lazy {
        ImageVector.Builder("EyeOff", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3.5f, 3.5f)
                lineTo(20.5f, 20.5f)
                moveTo(10.2f, 5.7f)
                curveTo(10.8f, 5.55f, 11.4f, 5.5f, 12f, 5.5f)
                curveTo(15.9f, 5.5f, 19.4f, 7.6f, 21.5f, 12f)
                curveTo(20.7f, 13.7f, 19.6f, 15.1f, 18.3f, 16.2f)
                moveTo(6.3f, 7.5f)
                curveTo(4.7f, 8.7f, 3.4f, 10.2f, 2.5f, 12f)
                curveTo(4.6f, 16.4f, 8.1f, 18.5f, 12f, 18.5f)
                curveTo(13.4f, 18.5f, 14.7f, 18.2f, 15.9f, 17.6f)
            }
        }.build()
    }

    val ChevronRight: ImageVector by lazy {
        ImageVector.Builder("ChevronRight", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(9.5f, 6.5f)
                lineTo(15f, 12f)
                lineTo(9.5f, 17.5f)
            }
        }.build()
    }

    val Close: ImageVector by lazy {
        ImageVector.Builder("Close", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.1f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(6.5f, 6.5f)
                lineTo(17.5f, 17.5f)
                moveTo(17.5f, 6.5f)
                lineTo(6.5f, 17.5f)
            }
        }.build()
    }

    val Check: ImageVector by lazy {
        ImageVector.Builder("Check", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.3f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(5f, 12.5f)
                lineTo(9.6f, 17.1f)
                lineTo(19f, 7.3f)
            }
        }.build()
    }

    val Sparkles: ImageVector by lazy {
        ImageVector.Builder("Sparkles", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 2.8f)
                lineTo(14.1f, 8.9f)
                lineTo(20.2f, 11f)
                lineTo(14.1f, 13.1f)
                lineTo(12f, 19.2f)
                lineTo(9.9f, 13.1f)
                lineTo(3.8f, 11f)
                lineTo(9.9f, 8.9f)
                close()
                moveTo(18.5f, 15.5f)
                lineTo(19.4f, 18.1f)
                lineTo(22f, 19f)
                lineTo(19.4f, 19.9f)
                lineTo(18.5f, 22.5f)
                lineTo(17.6f, 19.9f)
                lineTo(15f, 19f)
                lineTo(17.6f, 18.1f)
                close()
            }
        }.build()
    }

    val ChevronLeft: ImageVector by lazy {
        ImageVector.Builder("ChevronLeft", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.3f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(15f, 5.5f)
                lineTo(8.5f, 12f)
                lineTo(15f, 18.5f)
            }
        }.build()
    }

    val Undo: ImageVector by lazy {
        ImageVector.Builder("Undo", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(8.5f, 5.2f)
                lineTo(4.5f, 9.2f)
                lineTo(8.5f, 13.2f)
                moveTo(5.2f, 9.2f)
                horizontalLineTo(13.8f)
                arcToRelative(5.1f, 5.1f, 0f, false, true, 0f, 10.2f)
                horizontalLineTo(10.2f)
            }
        }.build()
    }

    val Filter: ImageVector by lazy {
        ImageVector.Builder("Filter", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(4f, 7f)
                horizontalLineTo(20f)
                moveTo(7f, 12f)
                horizontalLineTo(17f)
                moveTo(10f, 17f)
                horizontalLineTo(14f)
            }
        }.build()
    }

    val ChartCurve: ImageVector by lazy {
        ImageVector.Builder("ChartCurve", 24.dp, 24.dp, 24f, 24f).apply {
            // Subtle baseline axis
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3.5f, 19f)
                horizontalLineTo(20.5f)
            }
            // Ebbinghaus rising-retention waveform curve
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4.5f, 14.5f)
                curveTo(6.5f, 7.5f, 8.5f, 15.5f, 10.5f, 12.5f)
                curveTo(12.2f, 9.8f, 13.8f, 11.2f, 15.5f, 8.2f)
                curveTo(17.2f, 5.8f, 18.8f, 6.2f, 20f, 5.2f)
            }
        }.build()
    }
}

