package com.example.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.data.model.AudioModParams
import com.example.data.model.EqualizerParams
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Real-time in-process stereo AudioProcessor running directly inside ExoPlayer's
 * audio render chain — handles 5-band Equalizer, Audio Mod DSP, sub-bass
 * BeatTracker telemetry, and optional trailing-silence detection for crossfades.
 */
@OptIn(UnstableApi::class)
class TempoEffectsAudioProcessor(
    private val onEnergySample: ((Float) -> Unit)? = null,
    private val onVisualizerBands: ((FloatArray) -> Unit)? = null,
    private val onQuietEndingDetected: (() -> Unit)? = null,
    private val shouldComputeVisualizer: () -> Boolean = { true }
) : BaseAudioProcessor() {

    @Volatile
    private var targetParams: AudioModParams = AudioModParams.Neutral

    @Volatile
    private var targetEq: EqualizerParams = EqualizerParams()

    @Volatile
    private var normalizationGain: Float = 1.0f

    private var currentNormGain: Float = 1.0f
    private var normGainStep: Float = 1.0f / (44100f * 0.25f)

    @Volatile
    private var forceBypassForVideo: Boolean = false

    private var lastAppliedParams: AudioModParams = AudioModParams.Neutral
    private var lastAppliedEq: EqualizerParams = EqualizerParams()
    private var sampleRate = 44100
    private var channelCount = 2

    // Per-channel biquad filters for Audio Mod
    private val bassL = TempoDspMath.Biquad()
    private val bassR = TempoDspMath.Biquad()
    private val lpL = TempoDspMath.Biquad()
    private val lpR = TempoDspMath.Biquad()
    private val hpL = TempoDspMath.Biquad()
    private val hpR = TempoDspMath.Biquad()

    // 5-band graphic EQ biquads (60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz)
    private val eqBandsL = Array(5) { TempoDspMath.Biquad() }
    private val eqBandsR = Array(5) { TempoDspMath.Biquad() }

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

    // Beat tracker, FFT band analyzer, trailing-silence detector & telemetry throttling
    private val beatTracker = TempoDspMath.BeatTracker(44100)
    private val fftBars = TempoDspMath.SimpleFftBars()
    private val tailSilenceDetector = TailSilenceDetector()
    @Volatile
    private var tailSilenceDetectionEnabled: Boolean = false
    private var energyAccum = 0f
    private var energyCount = 0

    fun updateParams(params: AudioModParams) {
        targetParams = params
    }

    fun updateEqualizer(eq: EqualizerParams) {
        targetEq = eq
    }

    /**
     * Linear loudness normalization gain (-6 dB..+6 dB -> 0.5f..2.0f), applied pre-limiter.
     * When [snap] is false, ramps smoothly over ~250 ms to avoid clicks when analysis completes mid-song.
     */
    fun setNormalizationGain(gain: Float, snap: Boolean = false) {
        val clamped = gain.coerceIn(0.5f, 2.0f)
        normalizationGain = clamped
        if (snap) {
            currentNormGain = clamped
        }
    }

    fun setVideoBypass(bypass: Boolean) {
        forceBypassForVideo = bypass
    }

    fun setTailSilenceDetectionEnabled(enabled: Boolean) {
        if (tailSilenceDetectionEnabled != enabled) {
            tailSilenceDetectionEnabled = enabled
            if (!enabled) {
                tailSilenceDetector.reset()
            }
        }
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
        normGainStep = 1.0f / (sampleRate * 0.25f).coerceAtLeast(1f)
        beatTracker.configure(sampleRate)
        tailSilenceDetector.configure(sampleRate)
        initBuffers(sampleRate)
        recomputeFilters(targetParams)
        recomputeEqFilters(targetEq)
        return inputAudioFormat
    }


    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val outputBuffer = replaceOutputBuffer(remaining)
        outputBuffer.order(ByteOrder.LITTLE_ENDIAN)
        inputBuffer.order(ByteOrder.LITTLE_ENDIAN)

        val params = targetParams
        val eq = targetEq
        val activeMod = params.enabled && !forceBypassForVideo
        val activeEq = !eq.isEffectivelyFlat && !forceBypassForVideo

        if (params !== lastAppliedParams) {
            recomputeFilters(params)
            lastAppliedParams = params
        }
        if (eq !== lastAppliedEq) {
            recomputeEqFilters(eq)
            lastAppliedEq = eq
        }

        val hasDspMod = activeMod && (
            params.reverbAmount > 0 ||
                params.echoAmount > 0 ||
                params.bassBoostAmount > 0 ||
                params.lowPassHz > 0 ||
                params.highPassHz > 0 ||
                params.saturationAmount > 0
            )

        val targetNormGain = if (forceBypassForVideo) 1f else normalizationGain
        val hasNormGain = abs(targetNormGain - 1f) > 0.005f || abs(currentNormGain - targetNormGain) > 0.001f
        val bandsCallback = if (forceBypassForVideo || !shouldComputeVisualizer()) null else onVisualizerBands
        val detectTailSilence = tailSilenceDetectionEnabled && !forceBypassForVideo && onQuietEndingDetected != null

        // Fast pass-through when AudioMod DSP, 5-band EQ, and loudness gain are all inactive/flat
        if (!hasDspMod && !activeEq && !hasNormGain) {
            val startPos = inputBuffer.position()
            var localPeak = 0f
            var bassSum = 0f
            var beatSamples = 0
            if (channelCount == 2) {
                var idx = 0
                while (inputBuffer.remaining() >= 4) {
                    val sL = inputBuffer.short
                    val sR = inputBuffer.short
                    outputBuffer.putShort(sL)
                    outputBuffer.putShort(sR)
                    val mono = (sL + sR) / 65536f
                    if (bandsCallback != null) {
                        fftBars.pushMonoSample(mono, bandsCallback)
                    }
                    if (detectTailSilence && tailSilenceDetector.pushSample(mono)) {
                        onQuietEndingDetected?.invoke()
                    }
                    if ((idx and 3) == 0) {
                        val absMono = abs(mono)
                        if (absMono > localPeak) localPeak = absMono
                        bassSum += beatTracker.stepLowPass(mono)
                        beatSamples++
                    }
                    idx++
                }
            }
            while (inputBuffer.remaining() >= 2) {
                val s = inputBuffer.short
                outputBuffer.putShort(s)
                val norm = s / 32768f
                if (bandsCallback != null) {
                    fftBars.pushMonoSample(norm, bandsCallback)
                }
                if (detectTailSilence && tailSilenceDetector.pushSample(norm)) {
                    onQuietEndingDetected?.invoke()
                }
                val absNorm = abs(norm)
                if (absNorm > localPeak) localPeak = absNorm
                bassSum += beatTracker.stepLowPass(norm)
                beatSamples++
            }
            while (inputBuffer.hasRemaining()) {
                outputBuffer.put(inputBuffer.get())
            }
            inputBuffer.position(inputBuffer.limit().coerceAtLeast(startPos))
            val beatEnergy = beatTracker.processFrame(localPeak, bassSum, beatSamples)
            reportEnergy(beatEnergy)
            outputBuffer.flip()
            return
        }

        val reverbWet = if (activeMod) AudioModParams.perceptualReverbWet(params.reverbAmount) else 0f
        val reverbActive = activeMod && params.reverbAmount > 0 && combsL.isNotEmpty()
        val roomFeedback = 0.72f + (params.reverbAmount / 100f) * 0.22f
        val echoMix = if (activeMod) (params.echoAmount / 100f) * 0.55f else 0f
        val echoFeedback = 0.34f + (params.echoAmount / 100f) * 0.26f
        val echoActive = activeMod && params.echoAmount > 0 && delayBufL.size > 1
        val satAmt = if (activeMod) (params.saturationAmount / 100f) * 0.85f else 0f
        val bassActive = activeMod && params.bassBoostAmount > 0
        val lpActive = activeMod && params.lowPassHz > 0
        val hpActive = activeMod && params.highPassHz > 0
        val limiter = if (activeMod) params.peakLimiterEnabled else true

        val positiveEqPeakDb = if (activeEq) eq.bandsDb.maxOrNull()?.coerceAtLeast(0f) ?: 0f else 0f
        val eqHeadroom = 1f / (1f + (positiveEqPeakDb / 24f) * 0.22f)
        val modGain = 1f / (1f + reverbWet * 0.26f + (if (bassActive) (params.bassBoostAmount / 100f) * 0.14f else 0f))
        val compGain = eqHeadroom * modGain

        var framePeak = 0f
        var bassSum = 0f
        var beatSamples = 0
        var sampleIdx = 0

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
                if (activeEq) {
                    for (b in 0 until 5) {
                        l = eqBandsL[b].process(l)
                        r = eqBandsR[b].process(r)
                    }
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

                // Pre-limiter loudness normalization (-6..+6 dB) with smooth mid-song ramp
                if (currentNormGain != targetNormGain) {
                    val diff = targetNormGain - currentNormGain
                    currentNormGain = if (abs(diff) <= normGainStep) targetNormGain
                    else currentNormGain + if (diff > 0f) normGainStep else -normGainStep
                }
                val totalGain = compGain * currentNormGain
                l *= totalGain
                r *= totalGain
                if (limiter) {
                    l = TempoDspMath.softLimit(l)
                    r = TempoDspMath.softLimit(r)
                } else {
                    l = l.coerceIn(-1f, 1f)
                    r = r.coerceIn(-1f, 1f)
                }

                val monoOut = (l + r) * 0.5f
                if (bandsCallback != null) {
                    fftBars.pushMonoSample(monoOut, bandsCallback)
                }
                if (detectTailSilence && tailSilenceDetector.pushSample(monoOut)) {
                    onQuietEndingDetected?.invoke()
                }
                val p = maxOf(abs(l), abs(r))
                if (p > framePeak) framePeak = p
                if ((sampleIdx and 3) == 0) {
                    bassSum += beatTracker.stepLowPass(monoOut)
                    beatSamples++
                }
                sampleIdx++

                outputBuffer.putShort((l * 32767f).toInt().toShort())
                outputBuffer.putShort((r * 32767f).toInt().toShort())
            }
        } else {
            while (inputBuffer.remaining() >= 2) {
                var m = inputBuffer.short / 32768f
                if (hpActive) m = hpL.process(m)
                if (bassActive) m = bassL.process(m)
                if (activeEq) {
                    for (b in 0 until 5) {
                        m = eqBandsL[b].process(m)
                    }
                }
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
                if (currentNormGain != targetNormGain) {
                    val diff = targetNormGain - currentNormGain
                    currentNormGain = if (abs(diff) <= normGainStep) targetNormGain
                    else currentNormGain + if (diff > 0f) normGainStep else -normGainStep
                }
                m *= compGain * currentNormGain
                m = if (limiter) TempoDspMath.softLimit(m) else m.coerceIn(-1f, 1f)
                if (bandsCallback != null) {
                    fftBars.pushMonoSample(m, bandsCallback)
                }
                if (detectTailSilence && tailSilenceDetector.pushSample(m)) {
                    onQuietEndingDetected?.invoke()
                }
                val p = abs(m)
                if (p > framePeak) framePeak = p
                if ((sampleIdx and 3) == 0) {
                    bassSum += beatTracker.stepLowPass(m)
                    beatSamples++
                }
                sampleIdx++
                outputBuffer.putShort((m * 32767f).toInt().toShort())
            }
        }

        val beatEnergy = beatTracker.processFrame(framePeak, bassSum, beatSamples)
        reportEnergy(beatEnergy)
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
        if (energyCount >= 2) {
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

    private fun recomputeEqFilters(eq: EqualizerParams) {
        val sr = sampleRate.toFloat()
        val freqs = EqualizerParams.BAND_FREQUENCIES_HZ
        for (i in 0 until 5) {
            val gain = if (eq.enabled) eq.bandsDb.getOrElse(i) { 0f } else 0f
            eqBandsL[i].setPeakingEq(sr, freqs[i], gain, q = 1.41f)
            eqBandsR[i].setPeakingEq(sr, freqs[i], gain, q = 1.41f)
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

        delaySamples = (sr * 0.34f).toInt().coerceAtLeast(128)
        delayBufL = FloatArray(delaySamples)
        delayBufR = FloatArray(delaySamples)
        delayWritePos = 0
    }

    private fun clearDelayLines() {
        beatTracker.reset()
        fftBars.reset()
        tailSilenceDetector.reset()
        bassL.reset(); bassR.reset()
        lpL.reset(); lpR.reset()
        hpL.reset(); hpR.reset()
        eqBandsL.forEach { it.reset() }
        eqBandsR.forEach { it.reset() }
        combsL.forEach { it.clear() }
        combsR.forEach { it.clear() }
        allpassL.forEach { it.clear() }
        allpassR.forEach { it.clear() }
        delayBufL.fill(0f)
        delayBufR.fill(0f)
        delayWritePos = 0
    }

    /**
     * Rolling RMS silence detector for track endings: returns true exactly once when
     * rolling 50ms RMS stays below [rmsThreshold] (~-38 dB) for [holdDurationSec] continuously.
     */
    class TailSilenceDetector(
        private val rmsThreshold: Float = DEFAULT_RMS_THRESHOLD,
        private val holdDurationSec: Float = DEFAULT_HOLD_DURATION_SEC
    ) {
        private var sampleRate = 44100
        private var windowSamples = 2205
        private var requiredQuietSamples = 41895
        private var sumSq = 0.0
        private var windowCount = 0
        private var quietAccumSamples = 0
        private var triggered = false

        fun configure(sr: Int) {
            sampleRate = sr.coerceAtLeast(8000)
            windowSamples = (sampleRate * 0.05f).toInt().coerceAtLeast(64)
            requiredQuietSamples = (sampleRate * holdDurationSec).toInt().coerceAtLeast(windowSamples)
            reset()
        }

        fun reset() {
            sumSq = 0.0
            windowCount = 0
            quietAccumSamples = 0
            triggered = false
        }

        fun pushSample(monoSample: Float): Boolean {
            if (triggered) return false
            val s = monoSample.toDouble()
            sumSq += s * s
            windowCount++
            if (windowCount >= windowSamples) {
                val rms = sqrt(sumSq / windowCount).toFloat()
                sumSq = 0.0
                if (rms < rmsThreshold) {
                    quietAccumSamples += windowCount
                    if (quietAccumSamples >= requiredQuietSamples) {
                        triggered = true
                        windowCount = 0
                        return true
                    }
                } else {
                    quietAccumSamples = 0
                }
                windowCount = 0
            }
            return false
        }

        companion object {
            const val DEFAULT_RMS_THRESHOLD = 0.012f
            const val DEFAULT_HOLD_DURATION_SEC = 0.95f
        }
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
