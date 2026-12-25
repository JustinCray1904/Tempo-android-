package com.example.intelligence

import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure EBU R128 / ITU-R BS.1770-4 K-weighted gated integrated loudness and sample-peak meter.
 * Designs exact bilinear-transform K-weighting filters for any sample rate >= 8 kHz.
 */
class LoudnessMeter(sampleRate: Int, channelCount: Int = 2) {

    private val sr = sampleRate.coerceAtLeast(8000).toDouble()
    private val channels = channelCount.coerceIn(1, 2)
    private val hopSamples = (sr * 0.1).toInt().coerceAtLeast(1) // 100 ms hop (75% overlap on 400 ms block)

    private val shelfCoeffs = computePreFilterCoeffs(sr)
    private val hpCoeffs = computeRlbHighPassCoeffs(sr)
    private val shelfL = Biquad(shelfCoeffs)
    private val shelfR = Biquad(shelfCoeffs)
    private val hpL = Biquad(hpCoeffs)
    private val hpR = Biquad(hpCoeffs)

    // Rolling 4 x 100 ms sub-block mean-square energies (summed across channels per BS.1770)
    private val subBlockEnergies = DoubleArray(4)
    private var subBlockIndex = 0
    private var subBlockFilled = 0
    private var currentSubSqSum = 0.0
    private var currentSubCount = 0

    // Store 400 ms block energies for two-pass EBU R128 gating
    private var blockEnergies = DoubleArray(4096)
    private var blockCount = 0

    var samplePeakLinear: Float = 0f
        private set

    fun pushFrame(left: Float, right: Float = left) {
        val peak = if (channels == 1) abs(left) else maxOf(abs(left), abs(right))
        if (peak > samplePeakLinear) samplePeakLinear = peak

        val yL = hpL.process(shelfL.process(left.toDouble()))
        val sqSum = if (channels == 1) {
            yL * yL
        } else {
            val yR = hpR.process(shelfR.process(right.toDouble()))
            yL * yL + yR * yR
        }

        currentSubSqSum += sqSum
        currentSubCount++
        if (currentSubCount >= hopSamples) {
            flushSubBlock()
        }
    }

    private fun flushSubBlock() {
        if (currentSubCount <= 0) return
        val meanSq = currentSubSqSum / currentSubCount
        currentSubSqSum = 0.0
        currentSubCount = 0

        subBlockEnergies[subBlockIndex] = meanSq
        subBlockIndex = (subBlockIndex + 1) and 3
        if (subBlockFilled < 4) subBlockFilled++

        if (subBlockFilled == 4) {
            val blockMean = 0.25 * (
                subBlockEnergies[0] +
                    subBlockEnergies[1] +
                    subBlockEnergies[2] +
                    subBlockEnergies[3]
                )
            appendBlock(blockMean)
        }
    }

    private fun appendBlock(energy: Double) {
        if (blockCount == blockEnergies.size) {
            blockEnergies = blockEnergies.copyOf(blockEnergies.size shl 1)
        }
        blockEnergies[blockCount++] = energy
    }

    /**
     * Computes gated integrated loudness in LUFS, or null if the track is shorter than 400 ms
     * or completely below the -70 LUFS absolute gate.
     */
    fun computeIntegratedLufs(): Float? {
        if (blockCount == 0 && subBlockFilled > 0) {
            var sum = 0.0
            for (i in 0 until subBlockFilled) sum += subBlockEnergies[i]
            appendBlock(sum / subBlockFilled)
        } else if (blockCount == 0 && currentSubCount > 0) {
            appendBlock(currentSubSqSum / currentSubCount)
        }
        if (blockCount == 0) return null

        // Pass 1: Absolute gate (-70 LUFS)
        var absSum = 0.0
        var absCount = 0
        for (i in 0 until blockCount) {
            val z = blockEnergies[i]
            if (z > 0.0 && energyToLufs(z) > ABSOLUTE_GATE_LUFS) {
                absSum += z
                absCount++
            }
        }
        if (absCount == 0) return null

        // Pass 2: Relative gate (10 LU below ungated mean above absolute gate)
        val relativeThresholdLufs = energyToLufs(absSum / absCount) - 10.0
        val effectiveGate = maxOf(ABSOLUTE_GATE_LUFS, relativeThresholdLufs)

        var gatedSum = 0.0
        var gatedCount = 0
        for (i in 0 until blockCount) {
            val z = blockEnergies[i]
            if (z > 0.0 && energyToLufs(z) > effectiveGate) {
                gatedSum += z
                gatedCount++
            }
        }
        if (gatedCount == 0) return null
        return energyToLufs(gatedSum / gatedCount).toFloat()
    }

    private data class Coeffs(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a1: Double,
        val a2: Double
    )

    private class Biquad(private val c: Coeffs) {
        private var z1 = 0.0
        private var z2 = 0.0

        fun process(x: Double): Double {
            val y = c.b0 * x + z1
            z1 = c.b1 * x - c.a1 * y + z2
            z2 = c.b2 * x - c.a2 * y
            return y
        }
    }

    companion object {
        const val ABSOLUTE_GATE_LUFS = -70.0
        const val TARGET_LUFS = -16.0f
        const val REPLAYGAIN_REF_LUFS = -18.0f
        const val MIN_GAIN_DB = -6.0f
        const val MAX_GAIN_DB = 6.0f
        const val MAX_PEAK_DBFS = -1.0f

        private fun energyToLufs(z: Double): Double = -0.691 + 10.0 * log10(z)

        /** Stage 1 BS.1770 high-shelf pre-filter (+3.99984385397 dB @ 1681.97 Hz, Q = 0.707175). */
        private fun computePreFilterCoeffs(sr: Double): Coeffs {
            val dbGain = 3.999843853973347
            val f0 = 1681.974450955533
            val q = 0.7071752369554196
            val k = tan(Math.PI * f0 / sr)
            val vh = 10.0.pow(dbGain / 20.0)
            val vb = vh.pow(0.4996667741545416)
            val a0 = 1.0 + k / q + k * k
            return Coeffs(
                b0 = (vh + vb * k / q + k * k) / a0,
                b1 = 2.0 * (k * k - vh) / a0,
                b2 = (vh - vb * k / q + k * k) / a0,
                a1 = 2.0 * (k * k - 1.0) / a0,
                a2 = (1.0 - k / q + k * k) / a0
            )
        }

        /** Stage 2 BS.1770 RLB high-pass weighting filter (38.135 Hz, Q = 0.500327). */
        private fun computeRlbHighPassCoeffs(sr: Double): Coeffs {
            val f0 = 38.13547087602444
            val q = 0.5003270373238773
            val k = tan(Math.PI * f0 / sr)
            val a0 = 1.0 + k / q + k * k
            return Coeffs(
                b0 = 1.0 / a0,
                b1 = -2.0 / a0,
                b2 = 1.0 / a0,
                a1 = 2.0 * (k * k - 1.0) / a0,
                a2 = (1.0 - k / q + k * k) / a0
            )
        }

        /**
         * Computes the final clamped normalization gain in dB:
         * - Targets [TARGET_LUFS] (-16 LUFS).
         * - Prioritizes [replayGainDb] when present (converted from -18 LUFS ref -> +2 dB offset).
         * - Clamps to [-6, +6] dB.
         * - Caps so post-gain sample peak never exceeds [-1.0 dBFS].
         */
        fun computeTargetGainDb(
            measuredLufs: Float?,
            samplePeakLinear: Float,
            replayGainDb: Float? = null,
            targetLufs: Float = TARGET_LUFS
        ): Float {
            val rawDb = when {
                replayGainDb != null -> replayGainDb + (targetLufs - REPLAYGAIN_REF_LUFS)
                measuredLufs != null -> targetLufs - measuredLufs
                else -> 0f
            }
            var gainDb = rawDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
            if (samplePeakLinear > 1e-6f) {
                val peakDbfs = 20.0 * log10(samplePeakLinear.toDouble())
                val maxSafeDb = (MAX_PEAK_DBFS - peakDbfs).toFloat()
                gainDb = min(gainDb, maxSafeDb).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
            }
            return gainDb
        }
    }
}

data class SilenceBoundsResult(
    val leadingSilenceMs: Long,
    val trailingSilenceMs: Long,
    val hasSoundInFirst250Ms: Boolean,
    val hasSoundInLast250Ms: Boolean,
    val totalDurationMs: Long
) {
    val tailIsQuiet: Boolean get() = trailingSilenceMs >= SilenceBoundsDetector.BOUNDARY_WINDOW_MS
}

/**
 * Measures leading and trailing silence using 50 ms windows at -50 dBFS RMS.
 * Never trims middle silence. Also tracks exact first-250 ms and last-250 ms activity
 * flags used by the revised gapless album continuity rule.
 */
class SilenceBoundsDetector(
    sampleRate: Int,
    private val thresholdDbfs: Float = SILENCE_THRESHOLD_DBFS
) {
    private val sr = sampleRate.coerceAtLeast(8000)
    private val windowSamples = (sr * WINDOW_MS / 1000L).toInt().coerceAtLeast(1)
    private val thresholdRmsSq = 10.0.pow(thresholdDbfs / 10.0)

    private var currentWinSqSum = 0.0
    private var currentWinCount = 0
    private var windowIndex = 0L

    private var firstActiveWindow = -1L
    private var lastActiveWindow = -1L
    private var totalSamples = 0L

    // Also track exact RMS over first 250 ms and a ring over the last 250 ms windows
    private val boundaryWindows = (BOUNDARY_WINDOW_MS / WINDOW_MS).toInt().coerceAtLeast(1)
    private var hasSoundInFirstBoundary = false
    private val recentActiveFlags = BooleanArray(boundaryWindows)
    private var recentPos = 0
    private var completedWindows = 0L

    fun pushMono(sample: Float) {
        totalSamples++
        val s = sample.toDouble()
        currentWinSqSum += s * s
        currentWinCount++
        if (currentWinCount >= windowSamples) {
            finalizeWindow()
        }
    }

    private fun finalizeWindow() {
        if (currentWinCount <= 0) return
        val meanSq = currentWinSqSum / currentWinCount
        val active = meanSq > thresholdRmsSq
        currentWinSqSum = 0.0
        currentWinCount = 0

        if (active) {
            if (firstActiveWindow < 0L) firstActiveWindow = windowIndex
            lastActiveWindow = windowIndex
            if (windowIndex < boundaryWindows) {
                hasSoundInFirstBoundary = true
            }
        }
        recentActiveFlags[recentPos] = active
        recentPos = (recentPos + 1) % boundaryWindows
        windowIndex++
        completedWindows++
    }

    fun build(): SilenceBoundsResult {
        if (currentWinCount > 0) finalizeWindow()

        val totalMs = (totalSamples * 1000L) / sr
        if (firstActiveWindow < 0L) {
            return SilenceBoundsResult(
                leadingSilenceMs = totalMs,
                trailingSilenceMs = totalMs,
                hasSoundInFirst250Ms = false,
                hasSoundInLast250Ms = false,
                totalDurationMs = totalMs
            )
        }

        val leadingMs = (firstActiveWindow * WINDOW_MS).coerceIn(0L, totalMs)
        val trailingWindows = (completedWindows - 1L - lastActiveWindow).coerceAtLeast(0L)
        val trailingMs = (trailingWindows * WINDOW_MS).coerceIn(0L, totalMs)

        val checkCount = min(completedWindows, boundaryWindows.toLong()).toInt()
        var hasSoundInLast = false
        for (i in 0 until checkCount) {
            val idx = (recentPos - 1 - i + boundaryWindows) % boundaryWindows
            if (recentActiveFlags[idx]) {
                hasSoundInLast = true
                break
            }
        }

        return SilenceBoundsResult(
            leadingSilenceMs = leadingMs,
            trailingSilenceMs = trailingMs,
            hasSoundInFirst250Ms = hasSoundInFirstBoundary,
            hasSoundInLast250Ms = hasSoundInLast,
            totalDurationMs = totalMs
        )
    }

    companion object {
        const val WINDOW_MS = 50L
        const val SILENCE_THRESHOLD_DBFS = -50.0f
        const val BOUNDARY_WINDOW_MS = 250L
    }
}

/**
 * Pure helper detecting explicit gapless metadata tags from raw header/tail bytes:
 * - MP4/M4A `pgap` atom with value byte 1
 * - ID3 / Vorbis / FLAC `GAPLESS` tag set to `1`, `true`, or `yes`
 */
object GaplessTagParser {

    private val GAPLESS_TEXT_REGEX = Regex(
        "GAPLESS[=:\\x00\\s]{1,8}(1|true|yes)",
        RegexOption.IGNORE_CASE
    )
    private val PGAP_MARKER = byteArrayOf('p'.code.toByte(), 'g'.code.toByte(), 'a'.code.toByte(), 'p'.code.toByte())

    fun hasExplicitGaplessTag(bytes: ByteArray, length: Int = bytes.size): Boolean {
        val len = length.coerceIn(0, bytes.size)
        if (len <= 0) return false
        val text = String(bytes, 0, len, Charsets.ISO_8859_1)
        if (GAPLESS_TEXT_REGEX.containsMatchIn(text)) return true
        return hasMp4PgapAtom(bytes, len)
    }

    /**
     * Scans for an MP4/iTunes `pgap` box containing a `data` atom whose uint8 payload equals 1.
     */
    private fun hasMp4PgapAtom(bytes: ByteArray, len: Int): Boolean {
        var i = 0
        val limit = len - 24
        while (i <= limit) {
            if (bytes[i] == PGAP_MARKER[0] &&
                bytes[i + 1] == PGAP_MARKER[1] &&
                bytes[i + 2] == PGAP_MARKER[2] &&
                bytes[i + 3] == PGAP_MARKER[3]
            ) {
                // Inside pgap -> data atom: [size:4][data:4][type:4][locale:4][value:1+]
                val dataOffset = i + 8
                if (dataOffset + 12 < len &&
                    bytes[dataOffset] == 'd'.code.toByte() &&
                    bytes[dataOffset + 1] == 'a'.code.toByte() &&
                    bytes[dataOffset + 2] == 't'.code.toByte() &&
                    bytes[dataOffset + 3] == 'a'.code.toByte()
                ) {
                    val dataSize = ByteBuffer.wrap(bytes, dataOffset - 4, 4).int
                    val payloadOffset = dataOffset + 12
                    if (dataSize in 17..32 && payloadOffset < len) {
                        val valByte = bytes[payloadOffset].toInt() and 0xFF
                        if (valByte == 1) return true
                    }
                }
            }
            i++
        }
        return false
    }
}
