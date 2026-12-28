package com.example.ui.theme

import android.graphics.Bitmap
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.IntSize
import androidx.core.view.drawToBitmap
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Snapshot state for the circular theme-switch reveal.
 * The previous screen bitmap is drawn on top of the newly switched theme and uncovered
 * from [origin] via a growing circular clip (or faded out in performance mode).
 */
@Immutable
data class ThemeRevealState(
    val bitmap: Bitmap,
    val origin: Offset,
    val useCrossfade: Boolean
)

/**
 * Safely captures a software bitmap of [view] for the circular reveal snapshot.
 * Returns null if the view is not laid out or allocation fails.
 */
fun captureThemeSnapshot(view: View): Bitmap? {
    if (view.width <= 0 || view.height <= 0 || !view.isLaidOut) return null
    return runCatching {
        view.drawToBitmap(Bitmap.Config.ARGB_8888)
    }.getOrNull()
}

/**
 * Computes the minimum radius from [origin] required to uncover every corner of a
 * rectangle sized ([width] x [height]).
 */
fun circularRevealMaxRadius(width: Float, height: Float, origin: Offset): Float {
    val dx = maxOf(origin.x, width - origin.x).coerceAtLeast(0f)
    val dy = maxOf(origin.y, height - origin.y).coerceAtLeast(0f)
    return hypot(dx, dy)
}

/**
 * Draws the previous theme snapshot over the live new-theme UI.
 * In normal mode it punches a growing circular hole from [state.origin] using
 * [ClipOp.Difference] (zero glowing ring, zero color fading). In performance mode
 * it crossfades out smoothly by alpha.
 */
@Composable
fun ThemeRevealOverlay(
    state: ThemeRevealState,
    progressProvider: () -> Float,
    modifier: Modifier = Modifier
) {
    val imageBitmap = remember(state.bitmap) { state.bitmap.asImageBitmap() }
    val clipPath = remember { Path() }

    DisposableEffect(state.bitmap) {
        onDispose {
            if (!state.bitmap.isRecycled) {
                state.bitmap.recycle()
            }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val p = progressProvider().coerceIn(0f, 1f)
        if (p >= 1f || state.bitmap.isRecycled) return@Canvas
        val dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
        if (state.useCrossfade) {
            drawImage(
                image = imageBitmap,
                dstSize = dstSize,
                alpha = 1f - p
            )
        } else {
            val maxR = circularRevealMaxRadius(size.width, size.height, state.origin)
            val radius = (maxR * p).coerceAtLeast(0f)
            clipPath.reset()
            clipPath.addOval(
                androidx.compose.ui.geometry.Rect(
                    left = state.origin.x - radius,
                    top = state.origin.y - radius,
                    right = state.origin.x + radius,
                    bottom = state.origin.y + radius
                )
            )
            clipPath(clipPath, clipOp = ClipOp.Difference) {
                drawImage(
                    image = imageBitmap,
                    dstSize = dstSize,
                    alpha = 1f
                )
            }
        }
    }
}
