package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.roundToInt

/**
 * Flowing liquid Aurora background ported from PC AuroraBackground.cs:
 * - Reuses a single 54×96 (portrait) or 96×54 (landscape) ARGB_8888 Bitmap stretched smoothly.
 * - Throttled to ~30 fps and driven strictly in the draw phase (zero per-frame recompositions).
 * - Automatically stops when the screen turns off, the app is backgrounded, or this composable
 *   leaves composition (Now Playing closed).
 * - Renders still (fading cleanly over ~1 s on song change) in performance mode / animations off.
 */
@Composable
fun AuroraBackground(
    colors: List<Color>,
    modifier: Modifier = Modifier,
    motionEnabled: Boolean = true,
    alpha: Float = 1f,
    veilStrength: Float = 1f
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val engine = remember { AuroraEngine(initialLandscape = false) }
    val bitmapHolder = remember {
        object {
            var width = engine.width
            var height = engine.height
            var bitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            var imageBitmap = bitmap.asImageBitmap()

            fun syncSize(w: Int, h: Int) {
                if (w == width && h == height) return
                width = w
                height = h
                bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                imageBitmap = bitmap.asImageBitmap()
            }

            fun upload(pixels: IntArray) {
                if (!bitmap.isRecycled) {
                    bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
                }
            }
        }
    }

    // Track real container dimensions without triggering recomposition on tiny layout jitters
    val sizeHolder = remember {
        object {
            var widthPx = 1080
            var heightPx = 1920
        }
    }

    var frameTick by remember { mutableLongStateOf(0L) }
    var paletteRevision by remember { mutableLongStateOf(0L) }

    LaunchedEffect(colors) {
        if (colors.isNotEmpty()) {
            engine.setPalette(colors)
            paletteRevision++
        }
    }

    val latestMotionEnabled by rememberUpdatedState(motionEnabled)

    // Lifecycle-scoped 30 fps frame loop: pauses immediately on background/screen-off/NP close
    LaunchedEffect(lifecycleOwner, motionEnabled, paletteRevision) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val isLandscape = sizeHolder.widthPx >= sizeHolder.heightPx
            if (engine.ensureOrientation(isLandscape)) {
                bitmapHolder.syncSize(engine.width, engine.height)
            }
            val aspect = if (sizeHolder.heightPx > 0) {
                sizeHolder.widthPx.toDouble() / sizeHolder.heightPx.toDouble()
            } else {
                0.5625
            }

            // Ensure at least one immediate frame is uploaded when entering or changing palette
            if (engine.hasColors && (engine.dirty || frameTick == 0L)) {
                engine.step(dtSeconds = 0.0, aspectRatio = aspect, motionEnabled = false)
                bitmapHolder.upload(engine.pixels)
                frameTick++
            }

            var lastStepNano = 0L
            while (engine.needsFrames(latestMotionEnabled)) {
                withFrameNanos { nowNano ->
                    if (lastStepNano != 0L && nowNano - lastStepNano < AuroraEngine.MIN_FRAME_INTERVAL_NANOS) {
                        return@withFrameNanos
                    }
                    val dt = if (lastStepNano == 0L) {
                        0.033
                    } else {
                        (nowNano - lastStepNano) / 1_000_000_000.0
                    }
                    lastStepNano = nowNano

                    val nowLandscape = sizeHolder.widthPx >= sizeHolder.heightPx
                    if (engine.ensureOrientation(nowLandscape)) {
                        bitmapHolder.syncSize(engine.width, engine.height)
                    }
                    val nowAspect = if (sizeHolder.heightPx > 0) {
                        sizeHolder.widthPx.toDouble() / sizeHolder.heightPx.toDouble()
                    } else {
                        0.5625
                    }

                    if (engine.step(dt, nowAspect, latestMotionEnabled)) {
                        bitmapHolder.upload(engine.pixels)
                        frameTick++
                    }
                }
            }
        }
    }

    val veilTopAlpha = (0x10 / 255f) * veilStrength.coerceIn(0f, 1f)
    val veilBottomAlpha = (0x44 / 255f) * veilStrength.coerceIn(0f, 1f)
    val veilBrush = remember(veilTopAlpha, veilBottomAlpha) {
        Brush.verticalGradient(
            colors = listOf(
                Color.Black.copy(alpha = veilTopAlpha),
                Color.Black.copy(alpha = veilBottomAlpha)
            )
        )
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { measured ->
                if (measured.width > 0 && measured.height > 0) {
                    val orientationChanged = (measured.width >= measured.height) != (sizeHolder.widthPx >= sizeHolder.heightPx)
                    sizeHolder.widthPx = measured.width
                    sizeHolder.heightPx = measured.height
                    if (orientationChanged) {
                        engine.markDirty()
                        paletteRevision++
                    }
                }
            }
    ) {
        val tick = frameTick
        if (tick <= 0L) return@Canvas

        drawImage(
            image = bitmapHolder.imageBitmap,
            dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)),
            alpha = alpha.coerceIn(0f, 1f),
            filterQuality = FilterQuality.Low // Smooth bilinear upscale of the tiny 54×96 / 96×54 buffer
        )

        if (veilStrength > 0.005f) {
            drawRect(brush = veilBrush)
        }
    }
}
