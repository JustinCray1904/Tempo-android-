package com.example.ui.components

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Pure-Kotlin liquid Aurora renderer ported directly from PC AuroraBackground.cs.
 *
 * - 6 wandering colour points with the exact PC speeds, phases, wave warps, and 1/d2² falloff.
 * - Reuses a tiny pixel buffer: 54×96 in portrait or 96×54 in landscape (zero per-frame allocs).
 * - Uses the real container aspect ratio (so phones are never stretched to desktop 16:9).
 * - Smoothly eases colours toward the target palette over ~1 second (`1 - exp(-dt * 3)`).
 * - When [motionEnabled] is false, finishes any active colour fade and stops redrawing.
 */
class AuroraEngine(initialLandscape: Boolean = false) {

    var width: Int = if (initialLandscape) LONG_EDGE else SHORT_EDGE
        private set
    var height: Int = if (initialLandscape) SHORT_EDGE else LONG_EDGE
        private set

    var pixels: IntArray = IntArray(width * height)
        private set

    private var sx = DoubleArray(width)
    private var sy = DoubleArray(height)
    private val cx = DoubleArray(POINTS)
    private val cy = DoubleArray(POINTS)

    private val current = DoubleArray(POINTS * 3)
    private val target = DoubleArray(POINTS * 3)

    var hasColors: Boolean = false
        private set
    var dirty: Boolean = true
        private set
    var timeSeconds: Double = 0.0
        private set
    var lastColorDelta: Double = 0.0
        private set

    /**
     * Switches buffer orientation between 54×96 (portrait) and 96×54 (landscape)
     * only when orientation actually changes. Returns true if the buffer was reallocated.
     */
    fun ensureOrientation(isLandscape: Boolean): Boolean {
        val nextW = if (isLandscape) LONG_EDGE else SHORT_EDGE
        val nextH = if (isLandscape) SHORT_EDGE else LONG_EDGE
        if (nextW == width && nextH == height) return false
        width = nextW
        height = nextH
        pixels = IntArray(width * height)
        sx = DoubleArray(width)
        sy = DoubleArray(height)
        dirty = true
        return true
    }

    /**
     * Updates target colours from [colors]. The first assignment snaps immediately;
     * subsequent changes ease smoothly over ~1 second in [step].
     */
    fun setPalette(colors: List<Color>) {
        if (colors.isEmpty()) return
        for (i in 0 until POINTS) {
            val c = colors[i % colors.size]
            target[i * 3] = (c.red * 255.0).coerceIn(0.0, 255.0)
            target[i * 3 + 1] = (c.green * 255.0).coerceIn(0.0, 255.0)
            target[i * 3 + 2] = (c.blue * 255.0).coerceIn(0.0, 255.0)
        }
        if (!hasColors) {
            target.copyInto(current)
            hasColors = true
            lastColorDelta = 0.0
        } else {
            lastColorDelta = computeColorDelta()
        }
        dirty = true
    }

    /** Forces a re-render on the next [step] (e.g. after resize or orientation change). */
    fun markDirty() {
        dirty = true
    }

    /** Returns the current interpolated RGB triple (`0..255`) for point [pointIndex] (`0..5`). */
    fun currentPointRgb(pointIndex: Int): Triple<Double, Double, Double> {
        val idx = pointIndex.coerceIn(0, POINTS - 1) * 3
        return Triple(current[idx], current[idx + 1], current[idx + 2])
    }

    /** Returns true while animation or a colour fade still needs frames. */
    fun needsFrames(motionEnabled: Boolean): Boolean =
        hasColors && (motionEnabled || dirty || lastColorDelta >= STILL_EPSILON)

    /**
     * Advances colour fade and motion by [dtSeconds] (clamped to `0..0.1 s`) and renders into
     * [pixels] when needed. Returns true if [pixels] was updated and should be presented.
     */
    fun step(
        dtSeconds: Double,
        aspectRatio: Double,
        motionEnabled: Boolean
    ): Boolean {
        if (!hasColors) return false
        val dt = dtSeconds.coerceIn(0.0, MAX_DT_SECONDS)

        // Ease colours toward target over ~1 second (exact PC formula: 1 - exp(-dt * 3))
        val k = 1.0 - exp(-dt * FADE_RATE)
        var deltaSum = 0.0
        for (i in current.indices) {
            val d = target[i] - current[i]
            current[i] += d * k
            deltaSum += abs(d)
        }
        lastColorDelta = deltaSum

        if (motionEnabled) {
            timeSeconds += dt
        } else if (deltaSum < STILL_EPSILON && !dirty) {
            return false
        }

        dirty = false
        render(aspectRatio.coerceIn(MIN_ASPECT, MAX_ASPECT))
        return true
    }

    /** Renders the 6-point wave-warped liquid field directly into the reused [pixels] array. */
    fun render(aspectRatio: Double) {
        val aspect = aspectRatio.coerceIn(MIN_ASPECT, MAX_ASPECT)
        val t = timeSeconds
        val w = width
        val h = height

        for (i in 0 until POINTS) {
            cx[i] = aspect * (0.5 + 0.46 * sin(SPEED_X[i] * t * 1.6 + PHASE_X[i]))
            cy[i] = 0.5 + 0.46 * sin(SPEED_Y[i] * t * 1.6 + PHASE_Y[i])
        }

        // 1D wave tables per column and row (exact PC AuroraBackground.cs equations)
        for (x in 0 until w) {
            val u = (x + 0.5) / w * aspect
            sx[x] = 0.20 * sin(2.3 * u - 0.50 * t + 0.7) + 0.10 * sin(4.4 * u + 0.80 * t)
        }
        for (y in 0 until h) {
            val v = (y + 0.5) / h
            sy[y] = 0.20 * sin(2.6 * v + 0.55 * t) + 0.10 * sin(4.7 * v - 0.75 * t + 1.3)
        }

        val out = pixels
        for (y in 0 until h) {
            val v = (y + 0.5) / h
            val bendX = sy[y]
            val rowOff = y * w
            for (x in 0 until w) {
                val u = (x + 0.5) / w * aspect
                val qx = u + bendX
                val qy = v + sx[x]

                var sw = 0.0
                var sr = 0.0
                var sg = 0.0
                var sb = 0.0
                for (i in 0 until POINTS) {
                    val dx = qx - cx[i]
                    val dy = qy - cy[i]
                    val d2 = dx * dx + dy * dy + SOFTENING
                    val weight = 1.0 / (d2 * d2)
                    val cIdx = i * 3
                    sw += weight
                    sr += weight * current[cIdx]
                    sg += weight * current[cIdx + 1]
                    sb += weight * current[cIdx + 2]
                }
                val r = (sr / sw).toInt().coerceIn(0, 255)
                val g = (sg / sw).toInt().coerceIn(0, 255)
                val b = (sb / sw).toInt().coerceIn(0, 255)
                out[rowOff + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    private fun computeColorDelta(): Double {
        var sum = 0.0
        for (i in current.indices) {
            sum += abs(target[i] - current[i])
        }
        return sum
    }

    companion object {
        const val LONG_EDGE = 96
        const val SHORT_EDGE = 54
        const val POINTS = 6
        const val SOFTENING = 0.012
        const val FADE_RATE = 3.0
        const val STILL_EPSILON = 0.5
        const val MAX_DT_SECONDS = 0.1
        const val MIN_ASPECT = 0.35
        const val MAX_ASPECT = 3.5

        /** Target 30 fps matching PC AuroraBackground.cs 33 ms timer. */
        const val MIN_FRAME_INTERVAL_NANOS = 33_000_000L

        val SPEED_X = doubleArrayOf(0.21, 0.17, 0.26, 0.19, 0.23, 0.15)
        val SPEED_Y = doubleArrayOf(0.18, 0.25, 0.16, 0.22, 0.14, 0.27)
        val PHASE_X = doubleArrayOf(0.0, 1.9, 3.7, 5.1, 2.6, 4.4)
        val PHASE_Y = doubleArrayOf(2.2, 0.4, 4.9, 1.3, 3.3, 5.8)
    }
}
