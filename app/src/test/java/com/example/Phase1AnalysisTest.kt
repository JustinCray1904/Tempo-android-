package com.example

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.example.data.model.Track
import com.example.intelligence.AudioAnalysisEntry
import com.example.intelligence.AudioContextIntelligence
import com.example.intelligence.GaplessTagParser
import com.example.intelligence.LoudnessMeter
import com.example.intelligence.SilenceBoundsDetector
import com.example.intelligence.SpectrumBuilder
import com.example.intelligence.SpectrumCache
import com.example.intelligence.SpectrumData
import com.example.playback.TempoEffectsAudioProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

class Phase1AnalysisTest {

    @Test
    fun spectrumBuilderCapturesSinePeakAndEnforcesMinFramesAndBands() {
        val sr = 44100
        val builder = SpectrumBuilder(sr)
        // 1 second of 1 kHz sine wave
        for (i in 0 until sr) {
            val s = (0.5 * sin(2.0 * PI * 1000.0 * i / sr)).toFloat()
            builder.push(s)
        }
        val spec = builder.build()
        assertNotNull("Expected valid SpectrumData for 1s tone", spec)
        spec!!
        assertEquals(SpectrumData.BANDS, spec.bands)
        assertEquals(SpectrumData.FRAMES_PER_SECOND, spec.framesPerSecond)
        assertTrue("Expected ~28-30 frames for 1s, got ${spec.frames}", spec.frames >= 25)

        val midFrame = spec.frames / 2
        var peakBand = 0
        var peakVal = -1f
        for (b in 0 until spec.bands) {
            val v = spec.bandValue(midFrame, b)
            if (v > peakVal) {
                peakVal = v
                peakBand = b
            }
        }
        // 1 kHz sits around band ~26 in 48 log bands from 40 Hz..14 kHz
        assertTrue("Expected 1kHz peak band near 24..28, got $peakBand", peakBand in 22..30)
        assertTrue("Peak band should be strong (> 0.8), got $peakVal", peakVal > 0.8f)
        assertTrue(
            "Low bass band should stay well below 1kHz peak",
            spec.bandValue(midFrame, 2) < 0.4f
        )

        // Short input (< 10 frames) returns null
        val shortBuilder = SpectrumBuilder(sr)
        repeat(sr / 10) { shortBuilder.push(0.2f) }
        assertNull(shortBuilder.build())
    }

    @Test
    fun spectrumBuilderHandlesConstantSilenceWithoutNaN() {
        val builder = SpectrumBuilder(44100)
        repeat(44100) { builder.push(0f) }
        val spec = builder.build()
        assertNotNull(spec)
        assertEquals(SpectrumData.BANDS * spec!!.frames, spec.values.size)
        assertTrue(spec.values.all { (it.toInt() and 0xFF) in 0..255 })
    }

    @Test
    fun loudnessMeterMeasuresBs1770AndAppliesRelativeGating() {
        val sr = 48000
        // 1. Stereo 1 kHz sine @ peak 0.1 (-20 dBFS per channel) -> ~ -20.69 LUFS in BS.1770
        val meter = LoudnessMeter(sr, channelCount = 2)
        for (i in 0 until sr * 2) {
            val s = (0.1 * sin(2.0 * PI * 1000.0 * i / sr)).toFloat()
            meter.pushFrame(s, s)
        }
        val lufs = meter.computeIntegratedLufs()
        assertNotNull(lufs)
        assertEquals(-20.69f, lufs!!, 1.5f)
        assertEquals(0.1f, meter.samplePeakLinear, 0.005f)

        // 2. Absolute gate drops pure silence
        val silentMeter = LoudnessMeter(sr, channelCount = 2)
        repeat(sr) { silentMeter.pushFrame(0f, 0f) }
        assertNull(silentMeter.computeIntegratedLufs())

        // 3. Relative gate ignores quiet section > 10 LU below loud section
        val gatedMeter = LoudnessMeter(sr, channelCount = 2)
        for (i in 0 until sr * 3) {
            val s = (0.2 * sin(2.0 * PI * 1000.0 * i / sr)).toFloat()
            gatedMeter.pushFrame(s, s)
        }
        for (i in 0 until sr * 3) {
            val s = (0.01 * sin(2.0 * PI * 1000.0 * i / sr)).toFloat()
            gatedMeter.pushFrame(s, s)
        }
        val gatedLufs = gatedMeter.computeIntegratedLufs()!!
        // Loud-only 0.2 amplitude 1 kHz stereo sine is ~ -14.67 LUFS; quiet -40 dB must NOT drag it down
        assertTrue("Relative gating should keep LUFS close to loud segment (~-14.7), got $gatedLufs", gatedLufs > -16.2f)
    }

    @Test
    fun loudnessGainPrioritizesReplayGainClampsAndCapsPeak() {
        // ReplayGain (-18 LUFS ref) adjusted to -16 LUFS target (+2 dB offset)
        val rgGain = LoudnessMeter.computeTargetGainDb(
            measuredLufs = -10f,
            samplePeakLinear = 0.5f,
            replayGainDb = -4.0f
        )
        assertEquals(-2.0f, rgGain, 0.01f)

        // Clamps to +6 dB max
        val maxGain = LoudnessMeter.computeTargetGainDb(
            measuredLufs = -30f,
            samplePeakLinear = 0.1f,
            replayGainDb = null
        )
        assertEquals(6.0f, maxGain, 0.01f)

        // Clamps to -6 dB min
        val minGain = LoudnessMeter.computeTargetGainDb(
            measuredLufs = -5f,
            samplePeakLinear = 0.99f,
            replayGainDb = null
        )
        assertEquals(-6.0f, minGain, 0.01f)

        // Peak cap: quiet -24 LUFS track whose peak is already 0.8 (-1.94 dBFS) cannot exceed -1 dBFS (+0.94 dB)
        val capped = LoudnessMeter.computeTargetGainDb(
            measuredLufs = -24f,
            samplePeakLinear = 0.8f,
            replayGainDb = null
        )
        val resultingPeakDbfs = 20.0 * kotlin.math.log10(0.8) + capped
        assertTrue("Resulting peak must be <= -1.0 dBFS, got $resultingPeakDbfs", resultingPeakDbfs <= -0.99)
        assertTrue("Expected positive capped gain (~+0.94 dB), got $capped", capped in 0.8f..1.1f)
    }

    @Test
    fun silenceBoundsDetectsLeadingAndTrailingOnlyAndPreservesMiddleSilence() {
        val sr = 40000
        val detector = SilenceBoundsDetector(sr)

        fun pushMs(ms: Long, amp: Float) {
            val count = (sr * ms / 1000L).toInt()
            for (i in 0 until count) {
                detector.pushMono((amp * sin(2.0 * PI * 440.0 * i / sr)).toFloat())
            }
        }

        // 300 ms silence, 500 ms sound, 400 ms middle silence, 500 ms sound, 350 ms trailing silence
        pushMs(300, 0f)
        pushMs(500, 0.25f)
        pushMs(400, 0f)
        pushMs(500, 0.25f)
        pushMs(350, 0f)

        val bounds = detector.build()
        assertEquals(300L, bounds.leadingSilenceMs)
        assertEquals(350L, bounds.trailingSilenceMs)
        assertFalse(bounds.hasSoundInFirst250Ms)
        assertFalse(bounds.hasSoundInLast250Ms)
        assertTrue(bounds.tailIsQuiet)

        // Continuous audio from start to end
        val continuous = SilenceBoundsDetector(sr)
        val total = sr // 1s
        for (i in 0 until total) {
            continuous.pushMono((0.1 * sin(2.0 * PI * 440.0 * i / sr)).toFloat())
        }
        val contBounds = continuous.build()
        assertEquals(0L, contBounds.leadingSilenceMs)
        assertEquals(0L, contBounds.trailingSilenceMs)
        assertTrue(contBounds.hasSoundInFirst250Ms)
        assertTrue(contBounds.hasSoundInLast250Ms)
        assertFalse(contBounds.tailIsQuiet)

        // Sub-threshold (-55 dBFS) counts as silence
        val quietAmp = 10.0.pow(-55.0 / 20.0).toFloat()
        val sub = SilenceBoundsDetector(sr)
        for (i in 0 until sr / 2) sub.pushMono(quietAmp)
        assertFalse(sub.build().hasSoundInFirst250Ms)
    }

    @Test
    fun gaplessTagParserDetectsTextAndMp4PgapAtom() {
        assertTrue(GaplessTagParser.hasExplicitGaplessTag("TXXX\u0000GAPLESS=1\u0000".toByteArray(Charsets.ISO_8859_1)))
        assertTrue(GaplessTagParser.hasExplicitGaplessTag("GAPLESS=true".toByteArray(Charsets.ISO_8859_1)))
        assertTrue(GaplessTagParser.hasExplicitGaplessTag("GAPLESS:yes".toByteArray(Charsets.ISO_8859_1)))
        assertFalse(GaplessTagParser.hasExplicitGaplessTag("GAPLESS=0".toByteArray(Charsets.ISO_8859_1)))

        fun pgapBox(value: Byte): ByteArray {
            val buf = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN)
            buf.putInt(28)
            buf.put("pgap".toByteArray(Charsets.ISO_8859_1))
            buf.putInt(17)
            buf.put("data".toByteArray(Charsets.ISO_8859_1))
            buf.putInt(0x15) // uint8 type
            buf.putInt(0)    // locale
            buf.put(value)
            return buf.array()
        }
        assertTrue(GaplessTagParser.hasExplicitGaplessTag(pgapBox(1)))
        assertFalse(GaplessTagParser.hasExplicitGaplessTag(pgapBox(0)))
    }

    @Test
    fun ordinaryAlbumCrossfadesWhileLiveContinuousAlbumDoesNot() {
        val ordinary1 = Track("o1", "u://o1", "Track 1", "Band", "Ordinary LP", durationMs = 180_000L, trackNumber = 1)
        val ordinary2 = Track("o2", "u://o2", "Track 2", "Band", "Ordinary LP", durationMs = 180_000L, trackNumber = 2)

        // Ordinary album: same album, sequential, shuffle off, BUT silent ending (last 250ms quiet) -> MUST crossfade
        val ordinary1Analysis = AudioAnalysisEntry("o1", hasSoundInFirst250Ms = false, hasSoundInLast250Ms = false)
        val ordinary2Analysis = AudioAnalysisEntry("o2", hasSoundInFirst250Ms = false, hasSoundInLast250Ms = false)
        assertFalse(
            "Ordinary album with silent boundary MUST crossfade (not gapless)",
            AudioContextIntelligence.isContinuousGaplessPair(
                crossfadeSeconds = 6,
                outgoing = ordinary1,
                incoming = ordinary2,
                shuffleEnabled = false,
                outgoingAnalysis = ordinary1Analysis,
                incomingAnalysis = ordinary2Analysis
            )
        )

        // Even if only ONE side has sound in its 250 ms edge, same album in order is NOT enough on its own
        assertFalse(
            "Sound in outgoing last 250ms alone must still crossfade",
            AudioContextIntelligence.isContinuousGaplessPair(
                crossfadeSeconds = 6,
                outgoing = ordinary1,
                incoming = ordinary2,
                shuffleEnabled = false,
                outgoingAnalysis = AudioAnalysisEntry("o1", hasSoundInLast250Ms = true),
                incomingAnalysis = AudioAnalysisEntry("o2", hasSoundInFirst250Ms = false)
            )
        )

        // Live/continuous album: same album, sequential, shuffle off, sound in last 250ms AND first 250ms -> MUST NOT crossfade
        val live1 = Track("l1", "u://l1", "Intro (Live)", "Band", "Live at Arena", durationMs = 180_000L, trackNumber = 1)
        val live2 = Track("l2", "u://l2", "Opener (Live)", "Band", "Live at Arena", durationMs = 180_000L, trackNumber = 2)
        val live1Analysis = AudioAnalysisEntry("l1", hasSoundInFirst250Ms = true, hasSoundInLast250Ms = true)
        val live2Analysis = AudioAnalysisEntry("l2", hasSoundInFirst250Ms = true, hasSoundInLast250Ms = true)
        assertTrue(
            "Live continuous album MUST NOT crossfade or trim",
            AudioContextIntelligence.isContinuousGaplessPair(
                crossfadeSeconds = 6,
                outgoing = live1,
                incoming = live2,
                shuffleEnabled = false,
                outgoingAnalysis = live1Analysis,
                incomingAnalysis = live2Analysis
            )
        )

        // Shuffle ON breaks continuity (must crossfade) unless explicitly gapless-tagged
        assertFalse(
            AudioContextIntelligence.isContinuousGaplessPair(
                crossfadeSeconds = 6,
                outgoing = live1,
                incoming = live2,
                shuffleEnabled = true,
                outgoingAnalysis = live1Analysis,
                incomingAnalysis = live2Analysis
            )
        )

        // Explicit gapless tag counts even without sound flags or with shuffle on
        assertTrue(
            AudioContextIntelligence.isContinuousGaplessPair(
                crossfadeSeconds = 6,
                outgoing = ordinary1,
                incoming = ordinary2,
                shuffleEnabled = true,
                outgoingAnalysis = AudioAnalysisEntry("o1", explicitGaplessTag = true, hasSoundInLast250Ms = false),
                incomingAnalysis = AudioAnalysisEntry("o2", hasSoundInFirst250Ms = false)
            )
        )

        // Non-consecutive track numbers must crossfade
        assertFalse(
            AudioContextIntelligence.isContinuousGaplessPair(
                crossfadeSeconds = 6,
                outgoing = live1,
                incoming = live2.copy(trackNumber = 3),
                shuffleEnabled = false,
                outgoingAnalysis = live1Analysis,
                incomingAnalysis = live2Analysis
            )
        )

        // Unanalyzed tracks must NOT be treated as continuous from album name alone
        assertFalse(
            AudioContextIntelligence.isContinuousGaplessPair(
                crossfadeSeconds = 6,
                outgoing = live1,
                incoming = live2,
                shuffleEnabled = false,
                outgoingAnalysis = null,
                incomingAnalysis = null
            )
        )

        // crossfadeSeconds == 0 stays strictly gapless
        assertTrue(
            AudioContextIntelligence.isContinuousGaplessPair(
                crossfadeSeconds = 0,
                outgoing = ordinary1,
                incoming = ordinary2,
                shuffleEnabled = true,
                outgoingAnalysis = null,
                incomingAnalysis = null
            )
        )
    }

    @Test
    fun spectrumCacheWritesAtomicallyInvalidatesKeysAndEvictsOldEntries() {
        val dir = kotlin.io.path.createTempDirectory("tempo_spec_cache_test").toFile()
        try {
            val cache = SpectrumCache(dir, maxBytes = 1200L)
            val key1 = SpectrumCache.buildCacheKey("u://song1", 1000L, 5000L, 3)
            val key2 = SpectrumCache.buildCacheKey("u://song1", 1001L, 5000L, 3)
            val key3 = SpectrumCache.buildCacheKey("u://song1", 1000L, 5000L, 4)
            assertNotEquals(key1, key2)
            assertNotEquals(key1, key3)

            val payload1 = ByteArray(48 * 15) { (it % 256).toByte() } // 720 bytes + 20 header = 740
            val spec1 = SpectrumData(payload1, frames = 15)
            assertTrue(cache.save(key1, spec1))
            assertTrue("No .tmp files should remain after atomic save", dir.listFiles().orEmpty().none { it.name.contains(".tmp") })

            val loaded1 = cache.load(key1)
            assertNotNull(loaded1)
            assertEquals(15, loaded1!!.frames)
            assertArrayEquals(payload1, loaded1.values)

            // Backdate first file so eviction deterministically drops it when adding second entry
            File(dir, "$key1.spec").setLastModified(System.currentTimeMillis() - 10_000L)
            val payload2 = ByteArray(48 * 15) { ((it * 3) % 256).toByte() }
            assertTrue(cache.save(key2, SpectrumData(payload2, frames = 15)))

            assertNull("Oldest entry should be evicted when cache cap is exceeded", cache.load(key1))
            assertNotNull("Newest entry should remain cached", cache.load(key2))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun audioProcessorSmoothlyRampsMidSongGainChanges() {
        val processor = TempoEffectsAudioProcessor()
        processor.configure(AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        processor.flush()
        processor.setNormalizationGain(1.0f, snap = true)
        processor.setNormalizationGain(1.8f, snap = false)

        val frames = 1024
        val input = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(frames) {
            input.putShort(8000)
            input.putShort(8000)
        }
        input.flip()
        processor.queueInput(input)
        val out = processor.output.order(ByteOrder.LITTLE_ENDIAN)

        val firstSample = abs(out.getShort(0).toInt())
        val lastSample = abs(out.getShort((frames - 1) * 4).toInt())
        assertTrue(
            "Mid-song gain change must ramp smoothly: first sample ($firstSample) should start near 8000, not snap to 14400",
            firstSample < 9000
        )
        assertTrue(
            "Gain should ramp upward across buffer: last ($lastSample) > first ($firstSample)",
            lastSample > firstSample + 300
        )
    }
}
