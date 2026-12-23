package com.example.playback

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure Kotlin DSP math utilities shared by the real-time AudioProcessor,
 * crossfade mixer, beat detector, and unit tests.
 */
object TempoDspMath {

    /**
     * Equal-power crossfade curve so perceived loudness stays constant across
     * the entire transition between Deck A (outgoing) and Deck B (incoming).
     */
    fun equalPowerGains(progress: Float): Pair<Float, Float> {
        val t = progress.coerceIn(0f, 1f)
        val angle = t * (PI / 2.0)
        return cos(angle).toFloat() to sin(angle).toFloat()
    }

    /**
     * Linear fade-out gain multiplier for the final 5 seconds of the sleep timer.
     */
    fun sleepFadeGain(remainingMs: Long, fadeWindowMs: Long = 5_000L): Float {
        if (fadeWindowMs <= 0L || remainingMs >= fadeWindowMs) return 1f
        if (remainingMs <= 0L) return 0f
        return (remainingMs.toFloat() / fadeWindowMs.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Soft-knee peak limiter preventing digital clipping on heavy Bass Boost + EQ + Reverb.
     */
    fun softLimit(sample: Float): Float {
        val absVal = abs(sample)
        if (absVal <= 0.85f) return sample
        val sign = if (sample >= 0f) 1f else -1f
        val excess = absVal - 0.85f
        val compressed = 0.85f + 0.14f * tanh(excess / 0.14f)
        return (sign * compressed).coerceIn(-0.99f, 0.99f)
    }

    /**
     * Warm tape-style analog saturation curve blended by [amount] (0..1).
     */
    fun saturate(sample: Float, amount: Float): Float {
        if (amount <= 0.001f) return sample
        val drive = 1f + amount * 2.4f
        val wet = tanh(sample * drive) / tanh(drive)
        return sample * (1f - amount) + wet * amount
    }

    /**
     * Fast low-pass (~140 Hz) sub-bass onset / beat energy tracker for live visualizers.
     * Tracks sudden kick/bass transients above rolling bass energy so visualizers pulse on the beat.
     */
    class BeatTracker(sampleRate: Int = 44100) {
        private var lpCoeff = computeLpCoeff(sampleRate.coerceAtLeast(8000), 140f)
        private var lowLp = 0f
        private var avgLowEnergy = 0.02f
        private var beatEnvelope = 0f

        fun configure(sampleRate: Int) {
            lpCoeff = computeLpCoeff(sampleRate.coerceAtLeast(8000), 140f)
            reset()
        }

        fun reset() {
            lowLp = 0f
            avgLowEnergy = 0.02f
            beatEnvelope = 0f
        }

        /**
         * Processes a PCM chunk's mono amplitude samples (in -1f..1f) and returns a punchy
         * normalized beat/energy value in 0f..1f.
         */
        fun processFrame(peakOverall: Float, bassEnergySum: Float, sampleCount: Int): Float {
            if (sampleCount <= 0) return beatEnvelope.coerceIn(0f, 1f)
            val frameBass = (bassEnergySum / sampleCount).coerceIn(0f, 1.5f)
            // Update slow baseline low-frequency energy
            avgLowEnergy = avgLowEnergy * 0.90f + frameBass * 0.10f
            val ratio = (frameBass / (avgLowEnergy + 0.015f))
            // Onset spike when low energy jumps >= 1.28x rolling bass baseline
            val transient = ((ratio - 1.15f) * 0.85f).coerceIn(0f, 1f)
            val combined = (peakOverall * 0.42f + frameBass * 1.45f + transient * 0.85f).coerceIn(0f, 1f)
            beatEnvelope = if (combined > beatEnvelope) {
                beatEnvelope * 0.25f + combined * 0.75f // snappy attack
            } else {
                beatEnvelope * 0.78f + combined * 0.22f // musical exponential decay
            }
            return beatEnvelope.coerceIn(0f, 1f)
        }

        fun stepLowPass(monoSample: Float): Float {
            lowLp += lpCoeff * (monoSample - lowLp)
            return abs(lowLp)
        }

        private fun computeLpCoeff(sr: Int, cutoffHz: Float): Float {
            val rc = 1.0f / (2f * PI.toFloat() * cutoffHz)
            val dt = 1.0f / sr.toFloat()
            return (dt / (rc + dt)).coerceIn(0.001f, 0.5f)
        }
    }

    /**
     * Transposed Direct Form II Biquad filter (zero allocations per sample).
     */
    class Biquad {
        private var b0 = 1f
        private var b1 = 0f
        private var b2 = 0f
        private var a1 = 0f
        private var a2 = 0f
        private var z1 = 0f
        private var z2 = 0f

        fun reset() {
            z1 = 0f
            z2 = 0f
        }

        fun setBypass() {
            b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f
        }

        fun setLowPass(sampleRate: Float, cutoffHz: Float, q: Float = 0.7071f) {
            val fc = cutoffHz.coerceIn(60f, sampleRate * 0.45f)
            val w0 = (2.0 * PI * fc / sampleRate)
            val cosW = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = ((1.0 - cosW) / 2.0 / a0).toFloat()
            b1 = ((1.0 - cosW) / a0).toFloat()
            b2 = ((1.0 - cosW) / 2.0 / a0).toFloat()
            a1 = (-2.0 * cosW / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun setHighPass(sampleRate: Float, cutoffHz: Float, q: Float = 0.7071f) {
            val fc = cutoffHz.coerceIn(20f, sampleRate * 0.4f)
            val w0 = (2.0 * PI * fc / sampleRate)
            val cosW = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = ((1.0 + cosW) / 2.0 / a0).toFloat()
            b1 = (-(1.0 + cosW) / a0).toFloat()
            b2 = ((1.0 + cosW) / 2.0 / a0).toFloat()
            a1 = (-2.0 * cosW / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun setLowShelf(sampleRate: Float, freqHz: Float, gainDb: Float, slope: Float = 0.9f) {
            if (abs(gainDb) < 0.05f) {
                setBypass()
                return
            }
            val a = 10.0.pow(gainDb / 40.0)
            val fc = freqHz.coerceIn(40f, sampleRate * 0.25f)
            val w0 = 2.0 * PI * fc / sampleRate
            val cosW = cos(w0)
            val sinW = sin(w0)
            val alpha = sinW / 2.0 * sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0)
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1.0) + (a - 1.0) * cosW + twoSqrtAAlpha
            b0 = (a * ((a + 1.0) - (a - 1.0) * cosW + twoSqrtAAlpha) / a0).toFloat()
            b1 = (2.0 * a * ((a - 1.0) - (a + 1.0) * cosW) / a0).toFloat()
            b2 = (a * ((a + 1.0) - (a - 1.0) * cosW - twoSqrtAAlpha) / a0).toFloat()
            a1 = (-2.0 * ((a - 1.0) + (a + 1.0) * cosW) / a0).toFloat()
            a2 = (((a + 1.0) + (a - 1.0) * cosW - twoSqrtAAlpha) / a0).toFloat()
        }

        /**
         * Constant-Q Peaking EQ filter for multi-band graphic equalizer.
         */
        fun setPeakingEq(sampleRate: Float, centerHz: Float, gainDb: Float, q: Float = 1.41f) {
            if (abs(gainDb) < 0.05f) {
                setBypass()
                return
            }
            val fc = centerHz.coerceIn(25f, sampleRate * 0.44f)
            val a = 10.0.pow(gainDb.coerceIn(-12f, 12f) / 40.0)
            val w0 = 2.0 * PI * fc / sampleRate
            val cosW = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha / a
            b0 = ((1.0 + alpha * a) / a0).toFloat()
            b1 = ((-2.0 * cosW) / a0).toFloat()
            b2 = ((1.0 - alpha * a) / a0).toFloat()
            a1 = ((-2.0 * cosW) / a0).toFloat()
            a2 = ((1.0 - alpha / a) / a0).toFloat()
        }

        fun process(x: Float): Float {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }
    }
}
