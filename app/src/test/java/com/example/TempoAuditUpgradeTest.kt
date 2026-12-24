package com.example

import com.example.data.artwork.CoverArtFetcher
import com.example.data.cache.TempoAssetCache
import com.example.data.model.Track
import com.example.intelligence.AudioContextIntelligence
import com.example.intelligence.HarmonicProfile
import com.example.intelligence.SmartMoodCategory
import com.example.intelligence.SmartQueueEngine
import com.example.intelligence.TrackListenStats
import com.example.playback.AudioRouteMonitor
import com.example.playback.PlaybackQueueCoordinator
import com.example.playback.TempoDspMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class TempoAuditUpgradeTest {

    @Test
    fun simpleFftBarsOutputs32BandsAndThrottlesAtHopCount1024() {
        val fft = TempoDspMath.SimpleFftBars(hopCount = TempoDspMath.SimpleFftBars.DEFAULT_HOP_COUNT)
        assertEquals(1024, TempoDspMath.SimpleFftBars.DEFAULT_HOP_COUNT)

        var emissions = 0
        var lastBands: FloatArray? = null
        val totalSamples = 4096 // expect exactly 4 emissions with hopCount = 1024
        val sampleRate = 44100f
        val freq = 220f

        for (i in 0 until totalSamples) {
            val sample = sin(2.0 * PI * freq * i / sampleRate).toFloat() * 0.8f
            fft.pushMonoSample(sample) { emitted ->
                emissions++
                lastBands = emitted
            }
        }

        assertEquals("Should emit strictly at hopCount = 1024 (~43 fps at 44.1kHz)", 4, emissions)
        assertNotNull(lastBands)
        assertEquals(TempoDspMath.SimpleFftBars.BAND_COUNT, lastBands!!.size)
        assertTrue("Expected positive energy in at least one FFT band", lastBands!!.maxOrNull()!! > 0.05f)
        assertTrue("All FFT bands must be normalized in 0..1", lastBands!!.all { it in 0f..1f })
    }

    @Test
    fun dbToLinearGainSupportsFullBoostWithSoftLimiter() {
        assertEquals(0.5f, AudioContextIntelligence.dbToLinearGain(-6f), 0.01f)
        assertEquals(1.0f, AudioContextIntelligence.dbToLinearGain(0f), 0.01f)
        assertEquals(2.0f, AudioContextIntelligence.dbToLinearGain(6f), 0.02f)

        val boostedPeak = TempoDspMath.softLimit(0.95f * AudioContextIntelligence.dbToLinearGain(6f))
        assertTrue("softLimit must protect output peaks < 1.0f, got $boostedPeak", boostedPeak < 1.0f)
    }

    @Test
    fun vibeRadioRewardsHighScoreAndPenalizesChronicSkips() {
        val seed = Track("s", "u://s", "Seed Song", "Artist A", "Alb", durationMs = 180_000L)
        val loved = Track("l", "u://l", "Loved Song", "Artist B", "Alb", durationMs = 180_000L)
        val skipped = Track("k", "u://k", "Skipped Song", "Artist C", "Alb", durationMs = 180_000L)

        val stats = mapOf(
            "l" to TrackListenStats(contentHash = "l", playCount = 10, completions = 10, earlySkips = 0, totalScore = 10f),
            "k" to TrackListenStats(contentHash = "k", playCount = 6, completions = 0, earlySkips = 5, totalScore = -5f)
        )
        val moods = mapOf(
            "s" to SmartMoodCategory.ALL,
            "l" to SmartMoodCategory.ALL,
            "k" to SmartMoodCategory.ALL
        )
        val queue = SmartQueueEngine.buildVibeRadioQueue(
            seed = seed,
            pool = listOf(seed, skipped, loved),
            vibeEdges = emptyMap(),
            moodByHash = moods,
            profiles = emptyMap(),
            statsByHash = stats,
            hashFor = { it.id }
        )
        val lovedIdx = queue.indexOfFirst { it.id == "l" }
        val skippedIdx = queue.indexOfFirst { it.id == "k" }
        assertTrue("Loved track must rank ahead of chronically skipped track", lovedIdx in 1 until skippedIdx)
    }

    @Test
    fun djFlowFallsBackWhenHarmonicProfileIsEmpty() {
        val seed = Track("t1", "u://1", "Track 120BPM", "A", "X", durationMs = 180_000L)
        val match = Track("t2", "u://2", "Track 122BPM", "B", "X", durationMs = 180_000L)
        // Stored entries have NO known data — must fall back to estimateHarmonicProfile()
        val emptyProfiles = mapOf(
            "t1" to HarmonicProfile(null, null),
            "t2" to HarmonicProfile(null, null)
        )
        val res = SmartQueueEngine.buildDjFlowResult(
            seed = seed,
            pool = listOf(seed, match),
            profiles = emptyProfiles,
            hashFor = { it.id }
        )
        assertTrue("Expected DJ Flow to recognize BPM fallback from title", res.hasEnoughData)
        assertEquals(2, res.tracksWithHarmonicData)
    }

    @Test
    fun queueCoordinatorUsesTrueShuffleWhenEnabled() {
        val tracks = listOf(
            Track("1", "u://1", "A1", "Artist A", "Alb", durationMs = 1000),
            Track("2", "u://2", "A2", "Artist A", "Alb", durationMs = 1000),
            Track("3", "u://3", "A3", "Artist A", "Alb", durationMs = 1000),
            Track("4", "u://4", "B1", "Artist B", "Alb", durationMs = 1000),
            Track("5", "u://5", "C1", "Artist C", "Alb", durationMs = 1000),
            Track("6", "u://6", "D1", "Artist D", "Alb", durationMs = 1000)
        )
        val coordinator = PlaybackQueueCoordinator(
            random = Random(42),
            useTrueShuffleProvider = { true }
        )
        coordinator.setQueue(tracks, startIndex = 0)
        coordinator.setShuffleEnabled(true)
        assertEquals("Anchor track should remain first after enabling shuffle", "1", coordinator.currentTrack?.id)
        val nextArtist = coordinator.activeQueue.getOrNull(1)?.artist
        assertFalse(
            "True Shuffle should avoid back-to-back same artist when alternatives exist",
            nextArtist == "Artist A"
        )
    }

    @Test
    fun assetCacheSanitizesTraversalHashesAndExtractsYouTubeIds() {
        val traversal = TempoAssetCache.sanitizeHash("../../etc/passwd")
        assertFalse("Sanitized hash must not contain slashes", traversal.contains('/'))
        assertFalse("Sanitized hash must not contain dots", traversal.contains('.'))
        assertTrue(traversal.matches(Regex("^[a-zA-Z0-9_-]+$")))

        val valid = TempoAssetCache.sanitizeHash("abc123_def-456")
        assertEquals("abc123_def-456", valid)

        assertEquals("dQw4w9WgXcQ", CoverArtFetcher.extractYouTubeVideoId("Song Name [dQw4w9WgXcQ].mp3"))
        assertEquals("abcDEF123_-", CoverArtFetcher.extractYouTubeVideoId("Track (abcDEF123_-).m4a"))
        assertEquals(null, CoverArtFetcher.extractYouTubeVideoId("Regular Song Title.mp3"))

        assertEquals(400L, AudioRouteMonitor.DEBOUNCE_MS)
        assertEquals(2600L, AudioRouteMonitor.AUTO_DISMISS_MS)
    }
}
