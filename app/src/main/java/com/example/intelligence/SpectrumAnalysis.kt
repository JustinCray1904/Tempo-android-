package com.example.intelligence

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Song's frequency content over time: [BANDS] log-spaced bands (bass .. treble),
 * quantized 0..255 (unsigned byte), one frame every 1/[FRAMES_PER_SECOND] s.
 * Ported directly from PC SpectrumAnalysis.cs.
 */
class SpectrumData(
    val values: ByteArray,
    val frames: Int,
    val bands: Int = BANDS,
    val framesPerSecond: Int = FRAMES_PER_SECOND
) {
    /** Returns normalized band magnitude (0f..1f) at [frameIndex], [bandIndex]. */
    fun bandValue(frameIndex: Int, bandIndex: Int): Float {
        if (frames <= 0 || bands <= 0) return 0f
        val f = frameIndex.coerceIn(0, frames - 1)
        val b = bandIndex.coerceIn(0, bands - 1)
        val idx = f * bands + b
        if (idx !in values.indices) return 0f
        return (values[idx].toInt() and 0xFF) / 255f
    }

    companion object {
        const val BANDS = 48
        const val FRAMES_PER_SECOND = 30
    }
}

/**
 * Turns decoded mono samples into [SpectrumData]: a 2048-sample Hann-windowed FFT
 * every 1/30 s, grouped into 48 log-spaced bands (40 Hz..14000 Hz), tilted +3.5 dB/octave
 * above 500 Hz, and scaled per song using the 8th (0) and 98.5th (1) percentiles with
 * a minimum 6 dB dynamic span.
 */
class SpectrumBuilder(sampleRate: Int) {

    private val sr = sampleRate.coerceAtLeast(8000)
    private val hop = (sr / SpectrumData.FRAMES_PER_SECOND).coerceAtLeast(1)
    private val ring = FloatArray(FFT_SIZE)
    private val window = FloatArray(FFT_SIZE)
    private val re = DoubleArray(FFT_SIZE)
    private val im = DoubleArray(FFT_SIZE)
    private val bandLo = IntArray(SpectrumData.BANDS)
    private val bandHi = IntArray(SpectrumData.BANDS)
    private val tilt = DoubleArray(SpectrumData.BANDS)

    // Dynamic primitive float buffer to avoid boxing millions of Float objects on long songs
    private var dbBuf = FloatArray(SpectrumData.BANDS * 1024)
    private var dbSize = 0
    private var ringPos = 0
    private var monoCount = 0L
    private var sinceFrame = 0
    var frameCount: Int = 0
        private set

    init {
        for (i in 0 until FFT_SIZE) {
            window[i] = (0.5 - 0.5 * cos(2.0 * PI * i / (FFT_SIZE - 1))).toFloat()
        }
        val binHz = sr.toDouble() / FFT_SIZE
        val top = min(HIGH_HZ, sr / 2.0 - binHz).coerceAtLeast(LOW_HZ * 2.0)
        val halfMinusOne = FFT_SIZE / 2 - 1
        for (b in 0 until SpectrumData.BANDS) {
            val f0 = LOW_HZ * (top / LOW_HZ).pow(b.toDouble() / SpectrumData.BANDS)
            val f1 = LOW_HZ * (top / LOW_HZ).pow((b + 1).toDouble() / SpectrumData.BANDS)
            val lo = (f0 / binHz).roundToInt().coerceIn(1, halfMinusOne)
            val hi = (f1 / binHz).roundToInt().coerceIn(lo, halfMinusOne)
            bandLo[b] = lo
            bandHi[b] = hi
            tilt[b] = 3.5 * log2(sqrt(f0 * f1) / 500.0)
        }
    }

    /** Feeds one mono sample (-1f..1f); analyses a frame every hop once the window fills. */
    fun push(sample: Float) {
        ring[ringPos] = sample
        ringPos = (ringPos + 1) and (FFT_SIZE - 1)
        monoCount++
        sinceFrame++
        if (sinceFrame >= hop) {
            sinceFrame = 0
            if (monoCount >= FFT_SIZE) analyseFrame()
        }
    }

    private fun ensureDbCapacity(needed: Int) {
        if (dbSize + needed <= dbBuf.size) return
        var next = dbBuf.size
        while (next < dbSize + needed) next = next shl 1
        dbBuf = dbBuf.copyOf(next)
    }

    private fun analyseFrame() {
        for (i in 0 until FFT_SIZE) {
            re[i] = (ring[(ringPos + i) and (FFT_SIZE - 1)] * window[i]).toDouble()
            im[i] = 0.0
        }
        fft(re, im)

        ensureDbCapacity(SpectrumData.BANDS)
        val normDiv = FFT_SIZE / 4.0
        for (b in 0 until SpectrumData.BANDS) {
            var sum = 0.0
            val lo = bandLo[b]
            val hi = bandHi[b]
            for (k in lo..hi) {
                val r = re[k]
                val ii = im[k]
                sum += r * r + ii * ii
            }
            val mag = sqrt(sum / (hi - lo + 1)) / normDiv
            dbBuf[dbSize++] = (20.0 * log10(mag + 1e-7) + tilt[b]).toFloat()
        }
        frameCount++
    }

    /** Scales every band to 0..255 using this song's 8th and 98.5th percentiles (>= 6 dB span). */
    fun build(): SpectrumData? {
        if (frameCount < MIN_FRAMES) return null

        val len = dbSize
        val step = (len / 20_000).coerceAtLeast(1)
        val sampleCount = (len + step - 1) / step
        val sample = FloatArray(sampleCount)
        var si = 0
        var i = 0
        while (i < len) {
            sample[si++] = dbBuf[i]
            i += step
        }
        sample.sort(0, si)

        val floorIdx = (si * 0.08).toInt().coerceIn(0, (si - 1).coerceAtLeast(0))
        val ceilIdx = (si * 0.985).toInt().coerceIn(0, (si - 1).coerceAtLeast(0))
        val floor = sample[floorIdx].toDouble()
        var ceil = sample[ceilIdx].toDouble()
        if (ceil - floor < 6.0) ceil = floor + 6.0
        val range = ceil - floor

        val bytes = ByteArray(len)
        for (k in 0 until len) {
            val v = (dbBuf[k].toDouble() - floor) / range
            bytes[k] = (v * 255.0).roundToInt().coerceIn(0, 255).toByte()
        }
        return SpectrumData(bytes, frameCount)
    }

    companion object {
        const val FFT_SIZE = 2048
        const val LOW_HZ = 40.0
        const val HIGH_HZ = 14000.0
        const val MIN_FRAMES = 10

        /** In-place radix-2 Cooley-Tukey FFT (length must be a power of two). */
        internal fun fft(re: DoubleArray, im: DoubleArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while ((j and bit) != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j xor bit
                if (i < j) {
                    val tr = re[i]; re[i] = re[j]; re[j] = tr
                    val ti = im[i]; im[i] = im[j]; im[j] = ti
                }
            }

            var len = 2
            while (len <= n) {
                val ang = -2.0 * PI / len
                val wRe = cos(ang)
                val wIm = sin(ang)
                val half = len shr 1
                var i = 0
                while (i < n) {
                    var curRe = 1.0
                    var curIm = 0.0
                    for (k in 0 until half) {
                        val a = i + k
                        val b = a + half
                        val tRe = re[b] * curRe - im[b] * curIm
                        val tIm = re[b] * curIm + im[b] * curRe
                        re[b] = re[a] - tRe
                        im[b] = im[a] - tIm
                        re[a] += tRe
                        im[a] += tIm
                        val nRe = curRe * wRe - curIm * wIm
                        curIm = curRe * wIm + curIm * wRe
                        curRe = nRe
                    }
                    i += len
                }
                len = len shl 1
            }
        }
    }
}
