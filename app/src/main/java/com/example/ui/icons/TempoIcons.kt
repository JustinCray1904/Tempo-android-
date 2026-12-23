package com.example.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Bespoke modern rounded stroke icons complementing Material Symbols Rounded
 * for Tempo's signature audio concepts (Audio Mod Studio, Tape mode, Crossfade).
 */
object TempoIcons {

    val TapeReel: ImageVector by lazy {
        ImageVector.Builder(
            name = "TapeReel",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                // Cassette rounded body
                moveTo(4f, 6f)
                lineTo(20f, 6f)
                quadTo(22f, 6f, 22f, 8f)
                lineTo(22f, 16f)
                quadTo(22f, 18f, 20f, 18f)
                lineTo(4f, 18f)
                quadTo(2f, 18f, 2f, 16f)
                lineTo(2f, 8f)
                quadTo(2f, 6f, 4f, 6f)
                close()
                // Left spool
                moveTo(10.2f, 12f)
                arcTo(2.2f, 2.2f, 0f, true, true, 5.8f, 12f)
                arcTo(2.2f, 2.2f, 0f, true, true, 10.2f, 12f)
                // Right spool
                moveTo(18.2f, 12f)
                arcTo(2.2f, 2.2f, 0f, true, true, 13.8f, 12f)
                arcTo(2.2f, 2.2f, 0f, true, true, 18.2f, 12f)
                // Tape bridge
                moveTo(8f, 14.2f)
                lineTo(16f, 14.2f)
            }
        }.build()
    }

    val CrossfadeOverlap: ImageVector by lazy {
        ImageVector.Builder(
            name = "CrossfadeOverlap",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                // Incoming ramp up
                moveTo(3f, 18f)
                curveTo(9f, 18f, 11f, 6f, 21f, 6f)
                // Outgoing ramp down
                moveTo(3f, 6f)
                curveTo(11f, 6f, 14f, 18f, 21f, 18f)
            }
        }.build()
    }

    val AudioModWave: ImageVector by lazy {
        ImageVector.Builder(
            name = "AudioModWave",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3f, 12f)
                lineTo(5.5f, 12f)
                lineTo(8f, 6f)
                lineTo(11.5f, 18f)
                lineTo(15f, 4.5f)
                lineTo(17.5f, 14.5f)
                lineTo(19.2f, 12f)
                lineTo(21f, 12f)
            }
        }.build()
    }
}
