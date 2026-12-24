package com.example

import com.example.data.artwork.CoverArtFetcher
import com.example.data.cache.TempoAssetCache
import com.example.data.lyrics.LrcParser
import com.example.data.lyrics.LyricsRepository
import com.example.data.model.Track
import com.example.intelligence.AudioContextIntelligence
import com.example.intelligence.HarmonicProfile
import com.example.intelligence.SmartMoodCategory
import com.example.intelligence.SmartQueueEngine
import com.example.intelligence.TrackListenStats
import com.example.playback.AudioRouteMonitor
import com.example.playback.PlaybackQueueCoordinator
import com.example.playback.TempoDspMath
import com.example.playback.TempoEffectsAudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class TempoAuditUpgradeTest {

    @Test
    fun simpleFftBarsOutputs32BandsAndThrottlesAtHopCount512WithAsymmetricSmoothing() {
        val fft = TempoDspMath.SimpleFftBars(hopCount = TempoDspMath.SimpleFftBars.DEFAULT_HOP_COUNT)
        assertEquals(512, TempoDspMath.SimpleFftBars.DEFAULT_HOP_COUNT)
        assertEquals(0.85f, TempoDspMath.SimpleFftBars.ATTACK_LERP, 0.001f)
        assertEquals(0.35f, TempoDspMath.SimpleFftBars.DECAY_LERP, 0.001f)

        var emissions = 0
        var lastBands: FloatArray? = null
        val totalSamples = 4096 // expect exactly 8 emissions with hopCount = 512
        val sampleRate = 44100f
        val freq = 220f

        for (i in 0 until totalSamples) {
            val sample = sin(2.0 * PI * freq * i / sampleRate).toFloat() * 0.8f
            fft.pushMonoSample(sample) { emitted ->
                emissions++
                lastBands = emitted
            }
        }

        assertEquals("Should emit strictly at hopCount = 512 (~86 fps at 44.1kHz)", 8, emissions)
        assertNotNull(lastBands)
        val emittedBands = lastBands!!
        assertEquals(TempoDspMath.SimpleFftBars.BAND_COUNT, emittedBands.size)
        val peakBeforeSilence = emittedBands.maxOrNull()!!
        assertTrue("Expected positive energy in at least one FFT band", peakBeforeSilence > 0.05f)
        assertTrue("All FFT bands must be normalized in 0..1", emittedBands.all { it in 0f..1f })

        // Verify slower decay (0.35f) retains lingering tail energy right after silence begins
        var afterOneSilentHop: FloatArray? = null
        repeat(512) {
            fft.pushMonoSample(0f) { emitted -> afterOneSilentHop = emitted }
        }
        val decayPeak = afterOneSilentHop?.maxOrNull() ?: 0f
        assertTrue("Asymmetric decay should smoothly taper energy rather than dropping instantly to 0", decayPeak > 0.01f && decayPeak < peakBeforeSilence)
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

    @Test
    fun coverArtCleanQueryStripsExtensionsSiteTagsAndBitrateNoise() {
        val cleaned = CoverArtFetcher.cleanQuery(
            "Burna Boy - Last Last [dQw4w9WgXcQ] (Official Audio) 320kbps 128BPM Latestnaijamusic.com.mp3"
        )
        assertFalse("Should strip .mp3 extension: $cleaned", cleaned.contains(".mp3", ignoreCase = true))
        assertFalse("Should strip YouTube ID: $cleaned", cleaned.contains("dQw4w9WgXcQ"))
        assertFalse("Should strip site tag: $cleaned", cleaned.contains("latestnaijamusic", ignoreCase = true))
        assertFalse("Should strip bitrate: $cleaned", cleaned.contains("320kbps", ignoreCase = true))
        assertTrue("Should preserve artist & title: $cleaned", cleaned.contains("Burna Boy", ignoreCase = true) && cleaned.contains("Last Last", ignoreCase = true))
    }

    @Test
    fun pickBestYouTubeVideoIdPrefersRegularVideoRendererOverShorts() {
        val html = """
            {"reelWatchEndpoint":{"videoId":"shortID1234"}}
            {"videoRenderer":{"videoId":"goodVid5678","title":{"runs":[{"text":"Full Song"}]}}}
        """.trimIndent()
        assertEquals("goodVid5678", CoverArtFetcher.pickBestYouTubeVideoId(html))
        assertNull(CoverArtFetcher.pickBestYouTubeVideoId(""))
    }

    @Test
    fun coverArtBuildSearchQueryStripsJunkArtistsAndRejectsSpamYouTubeTitles() {
        assertEquals(
            "Agora Hills",
            CoverArtFetcher.buildSearchQuery("Agora Hills.mp3", "y2mate.com", forYouTubeFallback = false)
        )
        assertEquals(
            "Agora Hills official audio",
            CoverArtFetcher.buildSearchQuery("Agora Hills (Official Video) [320kbps]", "y2mate.com", forYouTubeFallback = true)
        )
        assertEquals(
            "Flex",
            CoverArtFetcher.buildSearchQuery("Flex | JustNaija.com.mp3", "Downloads", forYouTubeFallback = false)
        )
        assertEquals(
            "Flex",
            CoverArtFetcher.buildSearchQuery("Flex (Lyrics)", "naijalord.com.ng", forYouTubeFallback = false)
        )
        assertEquals(
            "Flex",
            CoverArtFetcher.buildSearchQuery("Flex", "Soundcitiz.com", forYouTubeFallback = false)
        )
        assertEquals(
            "Polo G Flex",
            CoverArtFetcher.buildSearchQuery("Flex (Audio) Bazenation.com", "Polo G ft. Juice WRLD", forYouTubeFallback = false)
        )

        val spamHtml = """
            {"videoRenderer":{"videoId":"spamVid1234","title":{"runs":[{"text":"Y2mate YouTube MP3 Downloader Converter"}]}}}
            {"videoRenderer":{"videoId":"realVid5678","title":{"runs":[{"text":"Doja Cat - Agora Hills (Official Audio)"}]}}}
        """.trimIndent()
        assertEquals("realVid5678", CoverArtFetcher.pickBestYouTubeVideoId(spamHtml))

        val onlySpamHtml = """
            {"videoRenderer":{"videoId":"onlySpam123","title":{"runs":[{"text":"Download Video Fast Converter"}]}}}
        """.trimIndent()
        assertNull(CoverArtFetcher.pickBestYouTubeVideoId(onlySpamHtml))
    }

    @Test
    fun pickBestYouTubeVideoIdRejectsMismatchedSongTitlesAndSelectsMatchingCover() {
        val holdMeHtml = """
            {"videoRenderer":{"videoId":"wrongNoMe11","title":{"runs":[{"text":"Anuel AA, Rvssian, Juice WRLD - No Me Ame (Official Video)"}]}}}
            {"videoRenderer":{"videoId":"rightHold22","title":{"runs":[{"text":"Juice WRLD - Hold Me, Don't Leave (Official Audio)"}]}}}
        """.trimIndent()
        assertEquals(
            "rightHold22",
            CoverArtFetcher.pickBestYouTubeVideoId(holdMeHtml, expectedTitle = "Hold me, Don't leave", expectedArtist = "Juice WRLD")
        )

        val goAwayHtml = """
            {"videoRenderer":{"videoId":"wrongFace11","title":{"runs":[{"text":"Juice WRLD - Face 2 Face (Official Audio)"}]}}}
            {"videoRenderer":{"videoId":"rightAway22","title":{"runs":[{"text":"Go Away Girl (Audio)"}]}}}
        """.trimIndent()
        assertEquals(
            "rightAway22",
            CoverArtFetcher.pickBestYouTubeVideoId(goAwayHtml, expectedTitle = "Go Away Girl", expectedArtist = "")
        )

        val allMismatchHtml = """
            {"videoRenderer":{"videoId":"wrongNoMe11","title":{"runs":[{"text":"No Me Ame"}]}}}
            {"videoRenderer":{"videoId":"wrongFace11","title":{"runs":[{"text":"Face 2 Face"}]}}}
        """.trimIndent()
        assertNull(
            CoverArtFetcher.pickBestYouTubeVideoId(allMismatchHtml, expectedTitle = "Go Away Girl", expectedArtist = "")
        )
    }

    @Test
    fun pickBestYouTubeVideoIdRejectsMismatchedSongTitlesAndSelectsMatchingCover() {
        val holdMeHtml = """
            {"videoRenderer":{"videoId":"wrongNoMe11","title":{"runs":[{"text":"Anuel AA, Rvssian, Juice WRLD - No Me Ame (Official Video)"}]}}}
            {"videoRenderer":{"videoId":"rightHold22","title":{"runs":[{"text":"Juice WRLD - Hold Me, Don't Leave (Official Audio)"}]}}}
        """.trimIndent()
        assertEquals(
            "rightHold22",
            CoverArtFetcher.pickBestYouTubeVideoId(holdMeHtml, expectedTitle = "Hold me, Don't leave", expectedArtist = "Juice WRLD")
        )

        val goAwayHtml = """
            {"videoRenderer":{"videoId":"wrongFace11","title":{"runs":[{"text":"Juice WRLD - Face 2 Face (Official Audio)"}]}}}
            {"videoRenderer":{"videoId":"rightAway22","title":{"runs":[{"text":"Go Away Girl (Audio)"}]}}}
        """.trimIndent()
        assertEquals(
            "rightAway22",
            CoverArtFetcher.pickBestYouTubeVideoId(goAwayHtml, expectedTitle = "Go Away Girl", expectedArtist = "")
        )

        val allMismatchHtml = """
            {"videoRenderer":{"videoId":"wrongNoMe11","title":{"runs":[{"text":"No Me Ame"}]}}}
            {"videoRenderer":{"videoId":"wrongFace11","title":{"runs":[{"text":"Face 2 Face"}]}}}
        """.trimIndent()
        assertNull(
            CoverArtFetcher.pickBestYouTubeVideoId(allMismatchHtml, expectedTitle = "Go Away Girl", expectedArtist = "")
        )
    }

    @Test
    fun lrcParserAndLyricsValidationRejectLiteralNullAndBlanks() {
        assertFalse(LyricsRepository.isValidLyricsText(null))
        assertFalse(LyricsRepository.isValidLyricsText(""))
        assertFalse(LyricsRepository.isValidLyricsText("   "))
        assertFalse(LyricsRepository.isValidLyricsText("null"))
        assertFalse(LyricsRepository.isValidLyricsText("NULL"))
        assertTrue(LyricsRepository.isValidLyricsText("Hello world"))

        val parsed = LrcParser.parse(
            """
            [00:01.00] null
            [00:02.00] NULL
            [00:03.00]   
            [00:04.00] Real lyric line
            """.trimIndent()
        )
        assertEquals(1, parsed.size)
        assertEquals("Real lyric line", parsed.first().text)
    }

    @Test
    fun tailSilenceDetectorFiresOnceAfterSustainedQuietAndResetsOnLoudAudio() {
        val detector = TempoEffectsAudioProcessor.TailSilenceDetector(
            rmsThreshold = 0.012f,
            holdDurationSec = 0.25f
        )
        detector.configure(8000)

        var triggerCount = 0
        // Loud signal should never trigger
        repeat(4000) {
            if (detector.pushSample(0.25f)) triggerCount++
        }
        assertEquals(0, triggerCount)

        // Sustained quiet signal (~0.5s > 0.25s hold) should trigger exactly once
        repeat(4000) {
            if (detector.pushSample(0.001f)) triggerCount++
        }
        assertEquals(1, triggerCount)

        // Reset allows firing again after another sustained quiet segment
        detector.reset()
        var secondTriggers = 0
        repeat(4000) {
            if (detector.pushSample(0.001f)) secondTriggers++
        }
        assertEquals(1, secondTriggers)
    }

    @Test
    fun crossfadeTargetSupportsShortTracksAndBlendsQuietTails() {
        val tracks = listOf(
            Track("1", "u://1", "Short 1", "A", "Alb", durationMs = 6_000L),
            Track("2", "u://2", "Short 2", "B", "Alb", durationMs = 6_000L)
        )
        val coordinator = PlaybackQueueCoordinator(random = Random(7))
        coordinator.setQueue(tracks, startIndex = 0)

        // Short 6s track caps 8s request to duration / 3 = 2000ms
        val shortTarget = coordinator.crossfadeTarget(
            crossfadeSeconds = 8,
            durationMs = 6_000L,
            positionMs = 4_200L,
            isCrossfading = false,
            sleepEndOfTrack = false,
            tailIsQuiet = false
        )
        assertNotNull("Short tracks >= 4s should crossfade with capped duration", shortTarget)
        assertEquals(1, shortTarget!!.first)
        assertEquals(2_000L, shortTarget.second)

        // Quiet tail triggers earlier (>= 5s window) instead of suppressing crossfade
        val quietTarget = coordinator.crossfadeTarget(
            crossfadeSeconds = 3,
            durationMs = 20_000L,
            positionMs = 15_500L,
            isCrossfading = false,
            sleepEndOfTrack = false,
            tailIsQuiet = true
        )
        assertNotNull("Quiet tail should trigger crossfade earlier", quietTarget)
        assertEquals(1, quietTarget!!.first)
        assertEquals(3_000L, quietTarget.second)
    }

    @Test
    fun vibeRadioPrioritizesLearnedTransitionAndCompletionRate() {
        val seed = Track("s", "u://s", "Seed", "A", "Alb", durationMs = 180_000L)
        val transitioned = Track("t", "u://t", "Transitioned", "B", "Alb", durationMs = 180_000L)
        val neutral = Track("n", "u://n", "Neutral", "C", "Alb", durationMs = 180_000L)
        val earlySkipped = Track("k", "u://k", "Skipped", "D", "Alb", durationMs = 180_000L)

        val stats = mapOf(
            "t" to TrackListenStats(contentHash = "t", playCount = 4, completions = 4, earlySkips = 0, totalScore = 4f),
            "n" to TrackListenStats(contentHash = "n", playCount = 2, completions = 1, earlySkips = 0, totalScore = 1f),
            "k" to TrackListenStats(contentHash = "k", playCount = 4, completions = 1, earlySkips = 2, totalScore = -1f)
        )
        val edges = mapOf("s" to mapOf("t" to 3))
        val queue = SmartQueueEngine.buildVibeRadioQueue(
            seed = seed,
            pool = listOf(seed, earlySkipped, neutral, transitioned),
            vibeEdges = edges,
            moodByHash = emptyMap(),
            profiles = emptyMap(),
            statsByHash = stats,
            hashFor = { it.id }
        )
        assertEquals("Transitioned track should rank right after seed", "t", queue[1].id)
        assertEquals("Early-skipped track should rank last", "k", queue.last().id)
    }
}
