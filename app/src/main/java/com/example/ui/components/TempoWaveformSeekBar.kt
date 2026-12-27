package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.example.data.model.formatDuration
import com.example.intelligence.WaveformPeaks
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoTimeStyle
import kotlin.math.floor
import kotlin.math.max

/**
 * Pure bar-geometry helper for [TempoWaveformSeekBar].
 * Computes exact snapped cutoff X for the played portion so bars stay crisp
 * (either fully solid or fully faded) without slicing a rounded capsule mid-bar.
 */
internal fun waveformSplitX(
    progress: Float,
    barCount: Int,
    padPx: Float,
    pitchPx: Float,
    barWidthPx: Float,
    totalWidthPx: Float
): Float {
    val p = progress.coerceIn(0f, 1f)
    if (p <= 0f) return 0f
    if (p >= 1f || barCount <= 0) return totalWidthPx
    val playedCount = floor(p * barCount).toInt().coerceIn(0, barCount)
    if (playedCount <= 0) return 0f
    if (playedCount >= barCount) return totalWidthPx
    val lastBarRight = padPx + (playedCount - 1) * pitchPx + barWidthPx
    val gapHalf = max(0f, (pitchPx - barWidthPx) * 0.5f)
    return (lastBarRight + gapHalf).coerceIn(0f, totalWidthPx)
}

/**
 * Waveform seek bar following `WaveformBar.cs` and design image 2:
 * - Thin rounded vertical bars centered vertically, played solid and rest faded.
 * - Uses [drawWithCache] to build the rounded-bar [Path] **once** per `(width, height, peaks)`;
 *   playback ticks only enter `onDrawBehind` to move the `clipRect` boundary (2 draw calls, 0 allocations).
 * - Supports tap and drag to seek with a floating tabular-mono time preview pill.
 * - Exposes full TalkBack accessibility (`progressBarRangeInfo`, `stateDescription`, `setProgress`).
 */
@Composable
fun TempoWaveformSeekBar(
    peaks: FloatArray,
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = LocalTempoPalette.current.primary,
    showTimestamps: Boolean = true,
    elapsedColor: Color? = null,
    remainingColor: Color? = null
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }

    val rawFraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val displayFraction = if (isDragging) dragFraction else rawFraction
    val displayMs = if (isDragging) (dragFraction * durationMs).toLong() else positionMs

    // Clean Light uses dark crisp ink for played bars; other themes use the active cover accent.
    val playedColor = if (palette.isCleanLight) palette.inkPrimary else activeColor
    val unplayedColor = if (palette.isCleanLight) {
        palette.inkPrimary.copy(alpha = 0.22f)
    } else {
        palette.inkPrimary.copy(alpha = if (palette.isLight) 0.20f else 0.26f)
    }

    val safeDuration = durationMs.coerceAtLeast(0L)
    val accessibleTimeLabel = if (safeDuration > 0L) {
        "${formatDuration(displayMs)} of ${formatDuration(safeDuration)}"
    } else {
        "0:00"
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Floating time preview pill during drag
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visible = isDragging && safeDuration > 0L,
                enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.85f),
                exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.85f),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = palette.surfaceHigh,
                    border = BorderStroke(1.dp, playedColor.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = formatDuration(displayMs),
                        style = MonoTimeStyle,
                        color = playedColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
                    )
                }
            }
        }

        // Cached-geometry waveform canvas inside a 48.dp interactive touch target
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1).toFloat() }
                .semantics(mergeDescendants = true) {
                    contentDescription = "Waveform seek bar"
                    stateDescription = accessibleTimeLabel
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = displayFraction,
                        range = 0f..1f
                    )
                    if (safeDuration > 0L) {
                        setProgress(label = "Seek") { target ->
                            val clamped = target.coerceIn(0f, 1f)
                            onSeek((clamped * safeDuration).toLong())
                            true
                        }
                    }
                }
                .pointerInput(safeDuration) {
                    detectTapGestures { offset ->
                        if (safeDuration > 0L) {
                            val f = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                            motion.tick(haptics)
                            onSeek((f * safeDuration).toLong())
                        }
                    }
                }
                .pointerInput(safeDuration) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            if (safeDuration > 0L) {
                                isDragging = true
                                dragFraction = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                                motion.tick(haptics)
                            }
                        },
                        onDragEnd = {
                            if (isDragging && safeDuration > 0L) {
                                onSeek((dragFraction * safeDuration).toLong())
                            }
                            isDragging = false
                        },
                        onDragCancel = { isDragging = false },
                        onHorizontalDrag = { change, _ ->
                            if (safeDuration > 0L) {
                                change.consume()
                                dragFraction = (change.position.x / trackWidthPx).coerceIn(0f, 1f)
                            }
                        }
                    )
                }
                .testTag("waveform_seek_bar"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .drawWithCache {
                        val width = size.width
                        val height = size.height
                        val pitchPx = 4.dp.toPx()
                        val barWidthPx = 2.4.dp.toPx()
                        val padPx = 2.dp.toPx()
                        val minBarH = 3.dp.toPx()
                        val maxBarH = (height - 4.dp.toPx()).coerceAtLeast(minBarH)
                        val barCount = if (width < 12f || height < 8f) {
                            0
                        } else {
                            max(1, ((width - padPx * 2f) / pitchPx).toInt())
                        }

                        val sampled = if (barCount > 0) {
                            WaveformPeaks.downsampleForBars(peaks, barCount)
                        } else FloatArray(0)

                        val barsPath = Path()
                        val radius = CornerRadius(barWidthPx * 0.5f, barWidthPx * 0.5f)
                        for (i in 0 until barCount) {
                            val barH = max(minBarH, sampled[i] * maxBarH)
                            val x = padPx + i * pitchPx
                            val topY = (height - barH) * 0.5f
                            barsPath.addRoundRect(
                                RoundRect(
                                    rect = Rect(
                                        left = x,
                                        top = topY,
                                        right = x + barWidthPx,
                                        bottom = topY + barH
                                    ),
                                    cornerRadius = radius
                                )
                            )
                        }

                        // Only displayFraction is read inside onDrawBehind — bar Path stays cached!
                        onDrawBehind {
                            if (barCount <= 0) return@onDrawBehind
                            val splitX = waveformSplitX(
                                progress = displayFraction,
                                barCount = barCount,
                                padPx = padPx,
                                pitchPx = pitchPx,
                                barWidthPx = barWidthPx,
                                totalWidthPx = width
                            )
                            if (splitX < width) {
                                clipRect(left = splitX, top = 0f, right = width, bottom = height) {
                                    drawPath(path = barsPath, color = unplayedColor)
                                }
                            }
                            if (splitX > 0f) {
                                clipRect(left = 0f, top = 0f, right = splitX, bottom = height) {
                                    drawPath(path = barsPath, color = playedColor)
                                }
                            }
                        }
                    }
            )
        }

        if (showTimestamps) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatDuration(displayMs),
                    style = MonoTimeStyle,
                    color = if (isDragging) playedColor else (elapsedColor ?: palette.inkSecondary)
                )
                val remaining = (safeDuration - displayMs).coerceAtLeast(0L)
                Text(
                    text = if (safeDuration > 0L) "-${formatDuration(remaining)}" else "0:00",
                    style = MonoTimeStyle,
                    color = remainingColor ?: palette.inkMuted
                )
            }
        }
    }
}
