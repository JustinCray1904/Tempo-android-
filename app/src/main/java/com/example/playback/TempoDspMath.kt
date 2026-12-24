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

    /**
     * Zero-allocation 512-sample Hann-windowed radix-2 FFT producing 32 perceptually
     * smoothed frequency bands (0f..1f) with snappy asymmetric smoothing (0.85f attack /
     * 0.35f decay). Emits strictly once per [hopCount] samples (~50–86 fps at 44.1 / 48 kHz)
     * directly from ExoPlayer's AudioProcessor with no RECORD_AUDIO permission needed.
     */
    class SimpleFftBars(
        private val hopCount: Int = DEFAULT_HOP_COUNT
    ) {
        private val ring = FloatArray(FFT_SIZE)
        private val hann = FloatArray(FFT_SIZE) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))).toFloat()
        }
        private val real = FloatArray(FFT_SIZE)
        private val imag = FloatArray(FFT_SIZE)
        private val smoothed = FloatArray(BAND_COUNT)
        private val bandEdges = IntArray(BAND_COUNT + 1).apply {
            val halfBins = FFT_SIZE / 2
            val maxActiveBin = (halfBins * 0.56).toInt().coerceIn(BAND_COUNT + 1, halfBins)
            this[0] = 1
            for (b in 1..BAND_COUNT) {
                val frac = b.toDouble() / BAND_COUNT.toDouble()
                val bin = (1.0 * (maxActiveBin.toDouble() / 1.0).pow(frac)).toInt().coerceIn(this[b - 1] + 1, maxActiveBin)
                this[b] = bin
            }
            // Clamp monotonically so every band maps to at least one active FFT bin
            for (b in 1..BAND_COUNT) {
                if (this[b] <= this[b - 1]) this[b] = (this[b - 1] + 1).coerceAtMost(maxActiveBin)
            }
            this[BAND_COUNT] = maxActiveBin
        }

        private var writePos = 0
        private var samplesSinceEmit = 0

        fun reset() {
            ring.fill(0f)
            real.fill(0f)
            imag.fill(0f)
            smoothed.fill(0f)
            writePos = 0
            samplesSinceEmit = 0
        }

        /**
         * Feeds one mono PCM sample in -1f..1f. Invokes [onBandsReady] with a fresh
         * 32-float snapshot strictly once per [hopCount] samples.
         */
        fun pushMonoSample(sample: Float, onBandsReady: ((FloatArray) -> Unit)?) {
            ring[writePos] = sample.coerceIn(-1f, 1f)
            writePos = (writePos + 1) and (FFT_SIZE - 1)
            samplesSinceEmit++
            if (samplesSinceEmit >= hopCount) {
                samplesSinceEmit = 0
                computeBands()
                onBandsReady?.invoke(smoothed.copyOf())
            }
        }

        /** Exposed for direct frame tests without requiring exact hop accumulation. */
        internal fun currentBandsCopy(): FloatArray = smoothed.copyOf()

        private fun computeBands() {
            // Load ring buffer chronologically with Hann window
            for (i in 0 until FFT_SIZE) {
                val srcIdx = (writePos + i) and (FFT_SIZE - 1)
                real[i] = ring[srcIdx] * hann[i]
                imag[i] = 0f
            }

            // Bit-reversal permutation
            var j = 0
            for (i in 1 until FFT_SIZE) {
                var bit = FFT_SIZE shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j xor bit
                if (i < j) {
                    val tr = real[i]; real[i] = real[j]; real[j] = tr
                    val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
                }
            }

            // Iterative Cooley-Tukey radix-2 FFT
            var len = 2
            while (len <= FFT_SIZE) {
                val half = len shr 1
                val angle = -2.0 * PI / len
                val wLenR = cos(angle).toFloat()
                val wLenI = sin(angle).toFloat()
                var start = 0
                while (start < FFT_SIZE) {
                    var wr = 1f
                    var wi = 0f
                    for (k in 0 until half) {
                        val uIdx = start + k
                        val vIdx = uIdx + half
                        val ur = real[uIdx]
                        val ui = imag[uIdx]
                        val vr = real[vIdx] * wr - imag[vIdx] * wi
                        val vi = real[vIdx] * wi + imag[vIdx] * wr
                        real[uIdx] = ur + vr
                        imag[uIdx] = ui + vi
                        real[vIdx] = ur - vr
                        imag[vIdx] = ui - vi
                        val nextWr = wr * wLenR - wi * wLenI
                        wi = wr * wLenI + wi * wLenR
                        wr = nextWr
                    }
                    start += len
                }
                len = len shl 1
            }

            // Aggregate positive bins into 32 perceptual bands with attack/decay smoothing
            val halfBins = FFT_SIZE / 2
            val normScale = 2.0f / FFT_SIZE
            for (b in 0 until BAND_COUNT) {
                val startBin = bandEdges[b].coerceIn(1, halfBins - 1)
                val endBin = bandEdges[b + 1].coerceIn(startBin + 1, halfBins)
                var peakMag = 0f
                var sumMag = 0f
                var count = 0
                for (bin in startBin until endBin) {
                    val r = real[bin]
                    val im = imag[bin]
                    val mag = sqrt(r * r + im * im) * normScale
                    sumMag += mag
                    if (mag > peakMag) peakMag = mag
                    count++
                }
                val avgMag = if (count > 0) sumMag / count else 0f
                val bandFrac = b.toFloat() / BAND_COUNT.toFloat()
                // Balanced perceptual tilt across active musical spectrum (no dead ultra-high air)
                val tilt = 1.05f + (1f - bandFrac) * 0.35f + bandFrac * 1.45f
                val rawEnergy = (peakMag * 0.58f + avgMag * 0.42f) * 5.2f * tilt
                val compressed = rawEnergy / (1f + rawEnergy * 0.42f)
                val target = sqrt(compressed.coerceAtLeast(0f)).coerceIn(0f, 1f)
                val lerpRate = if (target > smoothed[b]) ATTACK_LERP else DECAY_LERP
                smoothed[b] = smoothed[b] + (target - smoothed[b]) * lerpRate
            }
        }

        companion object {
            const val FFT_SIZE = 512
            const val BAND_COUNT = 32
            const val DEFAULT_HOP_COUNT = 512
            const val ATTACK_LERP = 0.85f
            const val DECAY_LERP = 0.35f
        }
    }
}
