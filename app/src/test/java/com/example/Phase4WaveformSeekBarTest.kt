package com.example

import com.example.data.local.AppPreferences
import com.example.data.model.SeekBarStyle
import com.example.intelligence.AudioAnalysisEntry
import com.example.intelligence.SmartStatsCodec
import com.example.intelligence.WaveformBuilder
import com.example.intelligence.WaveformCache
import com.example.intelligence.WaveformPeaks
import com.example.ui.components.waveformSplitX
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.math.pow

class Phase4WaveformSeekBarTest {

    @Test
    fun seekBarStyleDefaultsToNormal() {
        val prefs = AppPreferences()
        assertEquals(SeekBarStyle.NORMAL, prefs.seekBarStyle)
        assertEquals(listOf(SeekBarStyle.NORMAL, SeekBarStyle.WAVEFORM), SeekBarStyle.entries)
    }

    @Test
    fun normalizeAppliesPowerCurveAndRejectsSilence() {
        assertNull(WaveformPeaks.normalize(floatArrayOf()))
        assertNull(WaveformPeaks.normalize(floatArrayOf(0f, 0.00005f, 0f)))

        val normalized = WaveformPeaks.normalize(floatArrayOf(0f, 0.25f, 0.5f, 1.0f))
        assertNotNull(normalized)
        assertEquals(0f, normalized!![0], 0.0001f)
        assertEquals(0.25.pow(0.8).toFloat(), normalized[1], 0.0005f)
        assertEquals(0.5.pow(0.8).toFloat(), normalized[2], 0.0005f)
        assertEquals(1f, normalized[3], 0.0001f)
    }

    @Test
    fun downsampleForBarsUsesMaxPeakAndFloor() {
        val empty = WaveformPeaks.downsampleForBars(null, 12)
        assertEquals(12, empty.size)
        assertTrue(empty.all { it == WaveformPeaks.PLACEHOLDER_PEAK })

        val peaks = FloatArray(300) { 0.01f }
        peaks[12] = 0.92f // falls in bar 2 when downsampling 300 -> 60 (bucket size 5)
        val bars = WaveformPeaks.downsampleForBars(peaks, 60)
        assertEquals(60, bars.size)
        assertEquals(WaveformPeaks.MIN_BAR_PEAK, bars[0], 0.0001f)
        assertEquals(0.92f, bars[2], 0.0001f)
    }

    @Test
    fun waveformBuilderCompactsLongStreamsAndPreservesPeak() {
        val silent = WaveformBuilder(targetBuckets = 300, initialChunkFrames = 4)
        repeat(200) { silent.pushMono(0f) }
        assertNull(silent.build())

        val builder = WaveformBuilder(targetBuckets = 300, initialChunkFrames = 2)
        val totalFrames = 10_000 // forces multiple adaptive compactions (> 1200 chunks)
        val spikeFrame = totalFrames / 2
        for (i in 0 until totalFrames) {
            val sample = if (i == spikeFrame) 0.95f else 0.10f
            builder.pushMono(sample)
        }
        val peaks = builder.build()
        assertNotNull(peaks)
        assertEquals(WaveformPeaks.BUCKETS, peaks!!.size)
        val maxIdx = peaks.indices.maxByOrNull { peaks[it] } ?: -1
        assertEquals(1f, peaks[maxIdx], 0.0001f)
        assertTrue("Expected spike near middle bucket, got $maxIdx", maxIdx in 140..160)
    }

    @Test
    fun waveformCacheRoundTripsAndDiscardsCorruption() {
        val dir: File = Files.createTempDirectory("tempo_wf_test").toFile()
        try {
            val cache = WaveformCache(dir)
            val key1 = WaveformCache.buildCacheKey("content://audio/1", 1000L, 2000L, AudioAnalysisEntry.ANALYSIS_VERSION)
            val keySizeChanged = WaveformCache.buildCacheKey("content://audio/1", 1001L, 2000L, AudioAnalysisEntry.ANALYSIS_VERSION)
            val keyTimeChanged = WaveformCache.buildCacheKey("content://audio/1", 1000L, 2001L, AudioAnalysisEntry.ANALYSIS_VERSION)
            assertNotEquals(key1, keySizeChanged)
            assertNotEquals(key1, keyTimeChanged)

            val expected = FloatArray(WaveformPeaks.BUCKETS) { i -> (i.toFloat() / WaveformPeaks.BUCKETS).coerceIn(0f, 1f) }
            assertTrue(cache.save(key1, expected))
            assertTrue(cache.exists(key1))

            val loaded = cache.load(key1)
            assertNotNull(loaded)
            assertEquals(WaveformPeaks.BUCKETS, loaded!!.size)
            for (i in expected.indices) {
                assertEquals(expected[i], loaded[i], 0.0001f)
            }

            // Wrong length rejected
            assertFalse(cache.save("bad_len", FloatArray(10)))

            // Corrupt file is discarded and returns null
            val corruptKey = "corrupt_entry"
            val corruptFile = File(dir, "$corruptKey.wf")
            corruptFile.writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x04))
            assertNull(cache.load(corruptKey))
            assertFalse(corruptFile.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun waveformSplitXSnapsToBarGaps() {
        assertEquals(0f, waveformSplitX(0f, 10, 2f, 4f, 2.4f, 44f), 0.0001f)
        assertEquals(44f, waveformSplitX(1f, 10, 2f, 4f, 2.4f, 44f), 0.0001f)
        // At 0.5 of 10 bars -> 5 played bars (0..4). Bar 4 spans [18, 20.4]; midpoint of gap to bar 5 (22) is 21.2.
        assertEquals(21.2f, waveformSplitX(0.5f, 10, 2f, 4f, 2.4f, 44f), 0.001f)
    }

    @Test
    fun legacyAnalysisJsonDecodesWithoutWaveformFields() {
        val legacyJson = """
            {
              "analysisByHash": {
                "abc123": {
                  "contentHash": "abc123",
                  "rmsLevel": 0.2,
                  "gainDbOffset": -1.5,
                  "analysisVersion": 3
                }
              }
            }
        """.trimIndent()
        val decoded = SmartStatsCodec.decode(legacyJson)
        val entry = decoded.analysisByHash["abc123"]
        assertNotNull(entry)
        assertFalse(entry!!.hasWaveform)
        assertNull(entry.waveformKey)
    }
}
