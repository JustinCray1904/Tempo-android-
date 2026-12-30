package com.example.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.min

/**
 * Pure JVM geometry helpers for the mini player's top-edge-only rounded-corner progress arc.
 * Starts at the lower tangent of the top-left corner, follows the top edge across, and finishes
 * at the lower tangent of the top-right corner. Never draws on sides below corners or bottom.
 */
object MiniPlayerProgressGeometry {
    fun clampedFraction(positionMs: Long, durationMs: Long): Float {
        if (durationMs <= 0L) return 0f
        return (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    /** Effective corner radius in pixels, clamped to half the container width and full height. */
    fun effectiveCornerRadiusPx(widthPx: Float, heightPx: Float, desiredRadiusPx: Float, strokeWidthPx: Float): Float {
        if (widthPx <= 0f || heightPx <= 0f) return 0f
        val inset = strokeWidthPx * 0.5f
        val maxR = min(
            (widthPx - strokeWidthPx) * 0.5f,
            (heightPx - inset).coerceAtLeast(0f)
        ).coerceAtLeast(0f)
        return desiredRadiusPx.coerceIn(0f, maxR)
    }

    /** Total stroke length along top-left arc + straight top segment + top-right arc. */
    fun totalPathLengthPx(widthPx: Float, heightPx: Float, desiredRadiusPx: Float, strokeWidthPx: Float): Float {
        if (widthPx <= strokeWidthPx) return 0f
        val r = effectiveCornerRadiusPx(widthPx, heightPx, desiredRadiusPx, strokeWidthPx)
        val innerRadius = (r - strokeWidthPx * 0.5f).coerceAtLeast(0f)
        val straightTop = (widthPx - 2f * r).coerceAtLeast(0f)
        val twoQuarterArcs = (PI * innerRadius).toFloat()
        return straightTop + twoQuarterArcs
    }

    /**
     * Populates [outPath] with the top-edge-only rounded progress path:
     * start = `(inset, r)` -> top-left arc -> straight top edge -> top-right arc -> end = `(w - inset, r)`.
     */
    fun buildTopEdgePath(
        widthPx: Float,
        heightPx: Float,
        desiredRadiusPx: Float,
        strokeWidthPx: Float,
        outPath: Path
    ) {
        outPath.reset()
        if (widthPx <= 0f || heightPx <= 0f) return
        val inset = strokeWidthPx * 0.5f
        val r = effectiveCornerRadiusPx(widthPx, heightPx, desiredRadiusPx, strokeWidthPx)
        if (r <= inset + 0.5f) {
            outPath.moveTo(inset, inset)
            outPath.lineTo((widthPx - inset).coerceAtLeast(inset), inset)
            return
        }
        val innerR = (r - inset).coerceAtLeast(0f)
        val arcDiameter = innerR * 2f

        // Start at lower tangent of top-left rounded corner (9 o'clock)
        outPath.moveTo(inset, r)
        outPath.arcTo(
            rect = Rect(
                offset = Offset(inset, inset),
                size = Size(arcDiameter, arcDiameter)
            ),
            startAngleDegrees = 180f,
            sweepAngleDegrees = 90f,
            forceMoveTo = false
        )
        // Straight across top edge to start of top-right corner
        outPath.lineTo(widthPx - r, inset)
        // Top-right rounded corner ending at lower tangent (3 o'clock)
        outPath.arcTo(
            rect = Rect(
                offset = Offset(widthPx - r - innerR, inset),
                size = Size(arcDiameter, arcDiameter)
            ),
            startAngleDegrees = 270f,
            sweepAngleDegrees = 90f,
            forceMoveTo = false
        )
    }
}

/**
 * Display-only mini player progress drawn purely in the draw phase (`drawWithContent`),
 * reading [positionMsFlow] updates exclusively inside the draw lambda so playback ticks
 * never trigger recomposition of the mini player.
 */
fun Modifier.miniPlayerTopEdgeProgress(
    positionMsFlow: StateFlow<Long>,
    durationMs: Long,
    trackColor: Color,
    activeColor: Color,
    cornerRadius: Dp,
    strokeWidth: Dp = 3.dp
): Modifier = composed {
    val positionState = remember(positionMsFlow) { mutableLongStateOf(positionMsFlow.value) }
    LaunchedEffect(positionMsFlow) {
        positionMsFlow.collect { pos ->
            positionState.longValue = pos
        }
    }
    val trackPath = remember { Path() }
    val playedPath = remember { Path() }
    val pathMeasure = remember { PathMeasure() }

    drawWithContent {
        drawContent()
        val strokePx = strokeWidth.toPx()
        val radiusPx = cornerRadius.toPx()
        val strokeStyle = Stroke(
            width = strokePx,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )

        MiniPlayerProgressGeometry.buildTopEdgePath(
            widthPx = size.width,
            heightPx = size.height,
            desiredRadiusPx = radiusPx,
            strokeWidthPx = strokePx,
            outPath = trackPath
        )

        drawPath(
            path = trackPath,
            color = trackColor,
            style = strokeStyle
        )

        // Read positionState strictly inside the draw phase so updates only invalidate drawing
        val fraction = MiniPlayerProgressGeometry.clampedFraction(positionState.longValue, durationMs)
        if (fraction > 0.002f) {
            pathMeasure.setPath(trackPath, forceClosed = false)
            val totalLen = pathMeasure.length
            if (totalLen > 0f) {
                playedPath.reset()
                pathMeasure.getSegment(
                    startDistance = 0f,
                    stopDistance = (totalLen * fraction).coerceIn(0f, totalLen),
                    destination = playedPath,
                    startWithMoveTo = true
                )
                drawPath(
                    path = playedPath,
                    color = activeColor,
                    style = strokeStyle
                )
            }
        }
    }
}
