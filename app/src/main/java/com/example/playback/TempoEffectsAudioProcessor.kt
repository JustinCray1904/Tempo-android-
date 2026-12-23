package com.example.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.data.model.AudioModParams
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Real-time in-process stereo AudioProcessor running directly inside ExoPlayer's
 * audio render chain — zero read-ahead lag, zero silence gap on toggle, and
 * automatic pass-through bypass when playing video or neutral audio.
 */
@OptIn(UnstableApi::class)
class TempoEffectsAudioProcessor(
    private val onEnergySample: ((Float) -> Unit)? = null
) : BaseAudioProcessor() {

    @Volatile
    private var targetParams: AudioModParams = AudioModParams.Neutral

    @Volatile
    private var forceBypassForVideo: Boolean = false

    private var lastAppliedParams: AudioModParams = AudioModParams.Neutral
    private var sampleRate = 44100
    private var channelCount = 2

    // Per-channel biquad filters
    private val bassL = TempoDspMath.Biquad()
    private val bassR = TempoDspMath.Biquad()
    private val lpL = TempoDspMath.Biquad()
    private val lpR = TempoDspMath.Biquad()
    private val hpL = TempoDspMath.Biquad()
    private val hpR = TempoDspMath.Biquad()

    // Schroeder / Freeverb-style stereo reverb network (4 combs + 2 allpass per channel)
    private var combsL: Array<CombFilter> = emptyArray()
    private var combsR: Array<CombFilter> = emptyArray()
    private var allpassL: Array<AllPassFilter> = emptyArray()
    private var allpassR: Array<AllPassFilter> = emptyArray()

    // Stereo ping-pong echo delay buffers
    private var delayBufL = FloatArray(1)
    private var delayBufR = FloatArray(1)
    private var delayWritePos = 0
    private var delaySamples = 1

    // Visualizer energy meter throttling
    private var energyAccum = 0f
    private var energyCount = 0

    fun updateParams(params: AudioModParams) {
        targetParams = params
    }

    fun setVideoBypass(bypass: Boolean) {
        forceBypassForVideo = bypass
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        if (inputAudioFormat.channelCount < 1 || inputAudioFormat.channelCount > 2) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        channelCount = inputAudioFormat.channelCount
        initBuffers(sampleRate)
        recomputeFilters(targetParams)
        return inputAudioFormat
    }

    override fun isActive(): Boolean {
        return super.isActive() && inputAudioFormat.encoding == C.ENCODING_PCM_16BIT
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val outputBuffer = replaceOutputBuffer(remaining)
        outputBuffer.order(ByteOrder.LITTLE_ENDIAN)
        inputBuffer.order(ByteOrder.LITTLE_ENDIAN)

        val params = targetParams
        val activeMod = params.enabled && !forceBypassForVideo

        if (params !== lastAppliedParams) {
            recomputeFilters(params)
            lastAppliedParams = params
        }

        // Fast pass-through when bypassed or fully neutral (zero processing cost)
        if (!activeMod || (
                params.reverbAmount == 0 &&
                    params.echoAmount == 0 &&
                    params.bassBoostAmount == 0 &&
                    params.lowPassHz == 0 &&
                    params.highPassHz == 0 &&
                    params.saturationAmount == 0
                )
        ) {
            // Still compute lightweight RMS energy for visualizer when audio plays
            val startPos = inputBuffer.position()
            var localPeak = 0f
            var samples = 0
            while (inputBuffer.remaining() >= 2) {
                val s = inputBuffer.short
                outputBuffer.putShort(s)
                if ((samples and 15) == 0) {
                    val norm = abs(s / 32768f)
                    if (norm > localPeak) localPeak = norm
                }
                samples++
            }
            // Handle any trailing odd byte defensively
            while (inputBuffer.hasRemaining()) {
                outputBuffer.put(inputBuffer.get())
            }
            inputBuffer.position(inputBuffer.limit().coerceAtLeast(startPos))
            reportEnergy(localPeak)
            outputBuffer.flip()
            return
        }

        val reverbWet = AudioModParams.perceptualReverbWet(params.reverbAmount)
        val reverbActive = params.reverbAmount > 0 && combsL.isNotEmpty()
        val roomFeedback = 0.72f + (params.reverbAmount / 100f) * 0.22f
        val echoMix = (params.echoAmount / 100f) * 0.55f
        val echoFeedback = 0.34f + (params.echoAmount / 100f) * 0.26f
        val echoActive = params.echoAmount > 0 && delayBufL.size > 1
        val satAmt = (params.saturationAmount / 100f) * 0.85f
        val bassActive = params.bassBoostAmount > 0
        val lpActive = params.lowPassHz > 0
        val hpActive = params.highPassHz > 0
        val limiter = params.peakLimiterEnabled

        // Gentle loudness compensation so turning reverb/bass on doesn't feel louder
        val compGain = 1f / (1f + reverbWet * 0.26f + (params.bassBoostAmount / 100f) * 0.14f)

        var framePeak = 0f
        if (channelCount == 2) {
            while (inputBuffer.remaining() >= 4) {
                var l = inputBuffer.short / 32768f
                var r = inputBuffer.short / 32768f

                if (hpActive) {
                    l = hpL.process(l)
                    r = hpR.process(r)
                }
                if (bassActive) {
                    l = bassL.process(l)
                    r = bassR.process(r)
                }
                if (lpActive) {
                    l = lpL.process(l)
                    r = lpR.process(r)
                }
                if (satAmt > 0f) {
                    l = TempoDspMath.saturate(l, satAmt)
                    r = TempoDspMath.saturate(r, satAmt)
                }
                if (echoActive) {
                    val dL = delayBufL[delayWritePos]
                    val dR = delayBufR[delayWritePos]
                    delayBufL[delayWritePos] = l + dR * echoFeedback
                    delayBufR[delayWritePos] = r + dL * echoFeedback
                    delayWritePos++
                    if (delayWritePos >= delaySamples) delayWritePos = 0
                    l += dL * echoMix
                    r += dR * echoMix
                }
                if (reverbActive) {
                    val revInput = (l + r) * 0.5f
                    var wetL = 0f
                    var wetR = 0f
                    for (i in combsL.indices) {
                        wetL += combsL[i].process(revInput, roomFeedback)
                        wetR += combsR[i].process(revInput, roomFeedback)
                    }
                    wetL *= 0.25f
                    wetR *= 0.25f
                    for (i in allpassL.indices) {
                        wetL = allpassL[i].process(wetL)
                        wetR = allpassR[i].process(wetR)
                    }
                    l = l * (1f - reverbWet * 0.22f) + wetL * reverbWet
                    r = r * (1f - reverbWet * 0.22f) + wetR * reverbWet
                }

                l *= compGain
                r *= compGain
                if (limiter) {
                    l = TempoDspMath.softLimit(l)
                    r = TempoDspMath.softLimit(r)
                } else {
                    l = l.coerceIn(-1f, 1f)
                    r = r.coerceIn(-1f, 1f)
                }

                val p = maxOf(abs(l), abs(r))
                if (p > framePeak) framePeak = p

                outputBuffer.putShort((l * 32767f).toInt().toShort())
                outputBuffer.putShort((r * 32767f).toInt().toShort())
            }
        } else {
            while (inputBuffer.remaining() >= 2) {
                var m = inputBuffer.short / 32768f
                if (hpActive) m = hpL.process(m)
                if (bassActive) m = bassL.process(m)
                if (lpActive) m = lpL.process(m)
                if (satAmt > 0f) m = TempoDspMath.saturate(m, satAmt)
                if (echoActive) {
                    val d = delayBufL[delayWritePos]
                    delayBufL[delayWritePos] = m + d * echoFeedback
                    delayWritePos++
                    if (delayWritePos >= delaySamples) delayWritePos = 0
                    m += d * echoMix
                }
                if (reverbActive) {
                    var wet = 0f
                    for (i in combsL.indices) {
                        wet += combsL[i].process(m, roomFeedback)
                    }
                    wet *= 0.25f
                    for (i in allpassL.indices) {
                        wet = allpassL[i].process(wet)
                    }
                    m = m * (1f - reverbWet * 0.22f) + wet * reverbWet
                }
                m *= compGain
                m = if (limiter) TempoDspMath.softLimit(m) else m.coerceIn(-1f, 1f)
                val p = abs(m)
                if (p > framePeak) framePeak = p
                outputBuffer.putShort((m * 32767f).toInt().toShort())
            }
        }

        reportEnergy(framePeak)
        outputBuffer.flip()
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        clearDelayLines()
    }

    override fun onReset() {
        clearDelayLines()
        combsL = emptyArray()
        combsR = emptyArray()
        allpassL = emptyArray()
        allpassR = emptyArray()
        delayBufL = FloatArray(1)
        delayBufR = FloatArray(1)
    }

    private fun reportEnergy(peak: Float) {
        energyAccum += peak
        energyCount++
        if (energyCount >= 3) {
            val avg = (energyAccum / energyCount).coerceIn(0f, 1f)
            onEnergySample?.invoke(avg)
            energyAccum = 0f
            energyCount = 0
        }
    }

    private fun recomputeFilters(params: AudioModParams) {
        val sr = sampleRate.toFloat()
        val bassDb = (params.bassBoostAmount / 100f) * 10.5f
        bassL.setLowShelf(sr, 92f, bassDb)
        bassR.setLowShelf(sr, 92f, bassDb)

        if (params.lowPassHz > 0) {
            lpL.setLowPass(sr, params.lowPassHz.toFloat(), 0.78f)
            lpR.setLowPass(sr, params.lowPassHz.toFloat(), 0.78f)
        } else {
            lpL.setBypass()
            lpR.setBypass()
        }

        if (params.highPassHz > 0) {
            hpL.setHighPass(sr, params.highPassHz.toFloat(), 0.72f)
            hpR.setHighPass(sr, params.highPassHz.toFloat(), 0.72f)
        } else {
            hpL.setBypass()
            hpR.setBypass()
        }
    }

    private fun initBuffers(sr: Int) {
        val scale = sr / 44100f
        val combSizesL = intArrayOf(1116, 1188, 1277, 1356).map { (it * scale).toInt().coerceAtLeast(64) }
        val combSizesR = combSizesL.map { it + (23 * scale).toInt().coerceAtLeast(4) }
        val apSizesL = intArrayOf(556, 441).map { (it * scale).toInt().coerceAtLeast(32) }
        val apSizesR = apSizesL.map { it + (23 * scale).toInt().coerceAtLeast(4) }

        combsL = Array(combSizesL.size) { CombFilter(combSizesL[it]) }
        combsR = Array(combSizesR.size) { CombFilter(combSizesR[it]) }
        allpassL = Array(apSizesL.size) { AllPassFilter(apSizesL[it]) }
        allpassR = Array(apSizesR.size) { AllPassFilter(apSizesR[it]) }

        // ~340ms stereo ping-pong delay
        delaySamples = (sr * 0.34f).toInt().coerceAtLeast(128)
        delayBufL = FloatArray(delaySamples)
        delayBufR = FloatArray(delaySamples)
        delayWritePos = 0
    }

    private fun clearDelayLines() {
        bassL.reset(); bassR.reset()
        lpL.reset(); lpR.reset()
        hpL.reset(); hpR.reset()
        combsL.forEach { it.clear() }
        combsR.forEach { it.clear() }
        allpassL.forEach { it.clear() }
        allpassR.forEach { it.clear() }
        delayBufL.fill(0f)
        delayBufR.fill(0f)
        delayWritePos = 0
    }

    private class CombFilter(size: Int) {
        private val buffer = FloatArray(size)
        private var index = 0
        private var filterStore = 0f

        fun process(input: Float, feedback: Float, damp: Float = 0.28f): Float {
            val output = buffer[index]
            filterStore = output * (1f - damp) + filterStore * damp
            buffer[index] = input + filterStore * feedback
            index++
            if (index >= buffer.size) index = 0
            return output
        }

        fun clear() {
            buffer.fill(0f)
            index = 0
            filterStore = 0f
        }
    }

    private class AllPassFilter(size: Int) {
        private val buffer = FloatArray(size)
        private var index = 0

        fun process(input: Float, feedback: Float = 0.5f): Float {
            val buffered = buffer[index]
            val output = -input + buffered
            buffer[index] = input + buffered * feedback
            index++
            if (index >= buffer.size) index = 0
            return output
        }

        fun clear() {
            buffer.fill(0f)
            index = 0
        }
    }
}
