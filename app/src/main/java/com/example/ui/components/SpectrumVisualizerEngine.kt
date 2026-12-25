package com.example.ui.components

import com.example.intelligence.SpectrumData
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pure, allocation-free radial spectrum visualizer engine ported directly from
 * PC CircleVisualizer.cs.
 *
 * - 96 mirrored bars (48 per side, bass at the bottom, treble at the top).
 * - Linear interpolation across SpectrumData frames & bands with a tunable 40 ms look-ahead.
 * - Falls back cleanly to live FFT bands when SpectrumData is unavailable, undecodable, or >25 min.
 * - Elapsed-time exponential attack (0.04 s) and release (0.22 s).
 * - Spatial smoothing with 0.25 / 0.5 / 0.25 kernel and mirrored ends (no harmonic blend or boost).
 * - Lowest 5 bass positions drive ring expansion and cover swell.
 */
class SpectrumVisualizerEngine {

    val bands = DoubleArray(HALF + 1)
    val shaped = DoubleArray(HALF + 3)

    var level: Double = 0.0
        private set
    var bass: Double = 0.0
        private set
    var pulse: Double = 0.0
        private set
    var coverScale: Float = 1.0f
        private set

    val live: Double
        get() = 0.2 + 0.8 * level

    val hasActiveEnergy: Boolean
        get() = level > 0.005 || pulse > 0.002 || bands[0] > 0.004

    // Pre-computed trig and mirror tables for all 96 radial bars (zero per-frame trig/allocations)
    val cosTable = FloatArray(BAR_COUNT)
    val sinTable = FloatArray(BAR_COUNT)
    val mirrorIndex = IntArray(BAR_COUNT)

    init {
        for (i in 0 until BAR_COUNT) {
            mirrorIndex[i] = if (i <= HALF) i else BAR_COUNT - i
            val angle = PI / 2.0 + 2.0 * PI * i.toDouble() / BAR_COUNT.toDouble()
            cosTable[i] = cos(angle).toFloat()
            sinTable[i] = sin(angle).toFloat()
        }
    }

    fun reset() {
        bands.fill(0.0)
        shaped.fill(0.0)
        level = 0.0
        bass = 0.0
        pulse = 0.0
        coverScale = 1.0f
    }

    /** Returns spatially smoothed magnitude at logical position [d] (0 = bass, [HALF] = treble). */
    fun smoothedAt(d: Int): Double = shaped[d.coerceIn(0, HALF) + 1]

    /**
     * Advances smoothing, spatial shaping, bass average, and cover pulse by [dtSeconds].
     */
    fun step(
        dtSeconds: Double,
        isPlaying: Boolean,
        positionSeconds: Double,
        durationSeconds: Double,
        spectrum: SpectrumData?,
        liveFftBands: FloatArray?,
        strength: Float = 1.0f,
        lookAheadSeconds: Double = LOOK_AHEAD_SECONDS
    ) {
        val dt = dtSeconds.coerceIn(MIN_DT_SECONDS, MAX_DT_SECONDS)
        val intensity = strength.coerceIn(0.2f, 2.0f).toDouble()

        val targetLevel = if (isPlaying) 1.0 else 0.0
        level += (targetLevel - level) * min(1.0, dt * 5.0)

        val attack = 1.0 - exp(-dt / ATTACK_TIME_SECONDS)
        val release = 1.0 - exp(-dt / RELEASE_TIME_SECONDS)

        val haveSpectrum = spectrum != null && spectrum.frames > 0 && durationSeconds > 0.0
        val sampleSeconds = (positionSeconds + lookAheadSeconds).coerceAtLeast(0.0)
        val haveLiveFft = liveFftBands != null && liveFftBands.isNotEmpty()

        for (d in 0..HALF) {
            val target = when {
                !isPlaying -> 0.0
                haveSpectrum -> {
                    val u = d.toDouble() / HALF.toDouble() * (spectrum.bands - 1)
                    val b0 = floor(u).toInt().coerceIn(0, spectrum.bands - 1)
                    val b1 = min(spectrum.bands - 1, b0 + 1)
                    val frac = u - b0
                    val v = spectrumAt(spectrum, sampleSeconds, b0) * (1.0 - frac) +
                        spectrumAt(spectrum, sampleSeconds, b1) * frac
                    v.coerceIn(0.0, 1.0).pow(SPECTRUM_GAMMA)
                }
                haveLiveFft -> {
                    val arr = liveFftBands
                    val u = d.toDouble() / HALF.toDouble() * (arr.size - 1)
                    val b0 = floor(u).toInt().coerceIn(0, arr.size - 1)
                    val b1 = min(arr.size - 1, b0 + 1)
                    val frac = u - b0
                    val v = (arr[b0].toDouble() * (1.0 - frac) + arr[b1].toDouble() * frac).coerceIn(0.0, 1.0)
                    v.pow(SPECTRUM_GAMMA)
                }
                else -> 0.0
            }
            val k = if (target > bands[d]) attack else release
            bands[d] += (target - bands[d]) * k
        }

        // Spatial smoothing: 0.25 / 0.5 / 0.25 mirrored at both ends (no seam)
        for (d in 0..HALF) {
            val prev = bands[(d - 1).coerceAtLeast(0)]
            val next = bands[(d + 1).coerceAtMost(HALF)]
            shaped[d + 1] = prev * 0.25 + bands[d] * 0.5 + next * 0.25
        }
        shaped[0] = shaped[2]
        shaped[HALF + 2] = shaped[HALF]

        // Lowest 5 bass positions drive ring expansion & cover pulse
        bass = (bands[0] + bands[1] + bands[2] + bands[3] + bands[4]) / 5.0
        val pulseTarget = if (isPlaying) bass * live * min(intensity, 1.5) else 0.0
        val pulseAlpha = 1.0 - exp(-dt / PULSE_TIME_SECONDS)
        pulse += (pulseTarget - pulse) * pulseAlpha
        coverScale = (1.0 + 0.032 * pulse).toFloat()
    }

    /**
     * Linearly interpolated band value (0..1) from [spectrum] at [seconds].
     */
    internal fun spectrumAt(spectrum: SpectrumData, seconds: Double, band: Int): Double {
        val maxFrame = (spectrum.frames - 1.001).coerceAtLeast(0.0)
        val pos = (seconds * spectrum.framesPerSecond).coerceIn(0.0, maxFrame)
        val f0 = pos.toInt().coerceIn(0, spectrum.frames - 1)
        val f1 = min(spectrum.frames - 1, f0 + 1)
        val t = pos - f0
        val b = band.coerceIn(0, spectrum.bands - 1)
        val v0 = (spectrum.values[f0 * spectrum.bands + b].toInt() and 0xFF).toDouble()
        val v1 = (spectrum.values[f1 * spectrum.bands + b].toInt() and 0xFF).toDouble()
        return (v0 * (1.0 - t) + v1 * t) / 255.0
    }

    companion object {
        const val HALF = 48
        const val BAR_COUNT = HALF * 2

        /** Tunable look-ahead offset (seconds) to compensate audio output latency on phones/BT. */
        const val LOOK_AHEAD_SECONDS = 0.04

        const val ATTACK_TIME_SECONDS = 0.04
        const val RELEASE_TIME_SECONDS = 0.22
        const val PULSE_TIME_SECONDS = 0.04
        const val SPECTRUM_GAMMA = 1.1

        const val MIN_DT_SECONDS = 0.001
        const val MAX_DT_SECONDS = 0.1
    }
}
