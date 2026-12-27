package com.example

import android.app.Application
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.test.core.app.ApplicationProvider
import com.example.data.artwork.CoverArtFetchResult
import com.example.data.artwork.CoverArtFetcher
import com.example.data.artwork.YouTubeCovers
import com.example.data.cache.TempoAssetCache
import com.example.data.matching.SongCandidate
import com.example.data.matching.SongHttpBytesResponse
import com.example.data.matching.SongHttpClient
import com.example.data.matching.SongHttpResponse
import com.example.data.matching.SongMatcher
import com.example.data.matching.SongQuery
import com.example.data.matching.SongResolver
import com.example.data.model.Track
import com.example.intelligence.AudioContextIntelligence
import com.example.intelligence.SmartMoodCategory
import com.example.intelligence.StackedTrack
import com.example.intelligence.TempoIntelligenceStore
import com.example.playback.PlaybackEngineBridge
import com.example.playback.PlaybackSnapshot
import com.example.playback.TempoEffectsAudioProcessor
import com.example.playback.TempoPlaybackService
import com.example.playback.VideoPlaybackController
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase1StabilityTest {

    @After
    fun tearDown() {
        PlaybackEngineBridge.playbackActiveCheckerForTesting = null
        PlaybackEngineBridge.resetVisualizerConsumersForTesting()
        PlaybackEngineBridge.serviceInstance = null
        PlaybackEngineBridge.activePlayerRef = null
        PlaybackEngineBridge.clearSavedMusicState()
        PlaybackEngineBridge.updatePosition(0L)
        PlaybackEngineBridge.updateState { PlaybackSnapshot() }
    }

    @Test
    fun sessionRoutingPlayer_preservesSingleInstanceAcrossDeckSwapAndNotifiesListeners() {
        val controller = Robolectric.buildService(TempoPlaybackService::class.java)
        val service = controller.create().get()
        try {
            val persistentPlayer = service.sessionPlayerForTesting
            val standbyDeck = service.standbyDeckPlayerForTesting
            val transitions = mutableListOf<Int>()
            val commandUpdates = mutableListOf<Player.Commands>()

            persistentPlayer.addListener(object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    transitions.add(reason)
                }

                override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
                    commandUpdates.add(availableCommands)
                }
            })

            standbyDeck.setMediaItem(MediaItem.fromUri("file:///music/next_deck.mp3"))
            service.rebindSession(standbyDeck, forceNotify = true)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertTrue(
                "SessionRoutingPlayer must remain the exact same instance across deck swaps",
                service.sessionPlayerForTesting === persistentPlayer
            )
            assertTrue("Session player should route reads to new deck", service.wrappedDeckPlayerForTesting === standbyDeck)
            assertTrue("Listeners must be notified on deck swap", transitions.isNotEmpty())
            assertTrue("Command listeners must be notified on deck swap", commandUpdates.isNotEmpty())
        } finally {
            controller.destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun onTaskRemoved_stopsServiceWhenIdle_andTickersStayInactiveWhenPaused() {
        val controller = Robolectric.buildService(TempoPlaybackService::class.java)
        val service = controller.create().get()
        try {
            assertFalse(
                "Position ticker must remain inactive while service is paused/idle",
                service.isPositionTickerActiveForTesting
            )
            service.onTaskRemoved(null)
            assertTrue(
                "Swiping away while paused/idle should stop the playback service",
                Shadows.shadowOf(service).isStoppedBySelf
            )
        } finally {
            controller.destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }

        val app = ApplicationProvider.getApplicationContext<Application>()
        val videoController = VideoPlaybackController(app) { _, _ -> }
        try {
            assertFalse(
                "Video position ticker must be inactive before playback",
                videoController.isPositionTickerActiveForTesting
            )
            videoController.stopAndClear()
            assertFalse(
                "Video position ticker must stay inactive after stopAndClear",
                videoController.isPositionTickerActiveForTesting
            )
        } finally {
            videoController.release()
        }
    }

    @Test
    fun audioProcessor_skipsFftVisualizerWorkWhenConsumerInvisible() {
        var visualizerActive = true
        var callbackCount = 0
        val processor = TempoEffectsAudioProcessor(
            onVisualizerBands = { callbackCount++ },
            shouldComputeVisualizer = { visualizerActive }
        )
        processor.configure(AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        processor.flush()

        fun feedPcmSeconds(frames: Int) {
            val buf = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until frames) {
                val sample = (sin(2.0 * PI * 220.0 * i / 44100.0) * 16000.0).toInt().toShort()
                buf.putShort(sample)
                buf.putShort(sample)
            }
            buf.flip()
            processor.queueInput(buf)
        }

        // Active consumer -> FFT runs and emits bands
        feedPcmSeconds(4096)
        assertTrue("Expected FFT callbacks when visualizer is visible", callbackCount > 0)

        // Occluded / backgrounded -> zero FFT band emissions
        val countBeforeHidden = callbackCount
        visualizerActive = false
        feedPcmSeconds(8192)
        assertEquals(
            "FFT visualizer must not emit or compute when shouldComputeVisualizer() is false",
            countBeforeHidden,
            callbackCount
        )
    }

    @Test
    fun backgroundLibraryScan_pausesWhilePlaybackActive_andBatteryInspectionWorks() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val status = AudioContextIntelligence.inspectBatteryRestrictions(app)
        assertTrue(status.toLogString().contains("powerSave="))

        val tempAudio = File(app.cacheDir, "phase1_pause_scan_test.mp3").apply {
            writeBytes(ByteArray(128) { 0x1A })
        }
        try {
            PlaybackEngineBridge.playbackActiveCheckerForTesting = { true }
            val store = TempoIntelligenceStore.getInstance(app)
            val track = Track(
                id = "p1_scan_pause",
                uri = tempAudio.toURI().toString(),
                title = "Pause Scan Test",
                artist = "Tester",
                album = "Phase 1",
                durationMs = 120_000L
            )
            store.scheduleLibraryScan(listOf(StackedTrack(track, SmartMoodCategory.MUSIC, "MP3")))

            val deadline = System.currentTimeMillis() + 1500L
            var sawPausedLabel = false
            while (System.currentTimeMillis() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (store.scannerStatusText.value.startsWith("Paused during playback")) {
                    sawPausedLabel = true
                    break
                }
                Thread.sleep(20L)
            }
            assertTrue(
                "Expected background scanner to pause while playback is active, got '${store.scannerStatusText.value}'",
                sawPausedLabel
            )
        } finally {
            PlaybackEngineBridge.playbackActiveCheckerForTesting = null
            tempAudio.delete()
        }
    }

    @Test
    fun coverArtFetcher_neverCachesNoCoverOnYouTubeHttpErrorOrConsentHtml() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cache = TempoAssetCache(app)

        var ytResponse = SongHttpResponse(429, null)
        val fake = object : SongHttpClient {
            override suspend fun getText(url: String, headers: Map<String, String>): SongHttpResponse {
                return when {
                    url.contains("api.deezer.com") -> SongHttpResponse(200, """{"data":[]}""")
                    url.contains("itunes.apple.com") -> SongHttpResponse(200, """{"results":[]}""")
                    url.contains("musicbrainz.org") -> SongHttpResponse(200, """{"recordings":[]}""")
                    url.contains("youtube.com") -> ytResponse
                    else -> SongHttpResponse(404, null)
                }
            }

            override suspend fun getBytes(
                url: String,
                maxBytes: Int,
                headers: Map<String, String>
            ): SongHttpBytesResponse = SongHttpBytesResponse(404, null)
        }

        val yt = YouTubeCovers(fake, cropper = { it })
        val fetcher = CoverArtFetcher(
            context = app,
            assetCache = cache,
            httpClient = fake,
            songResolver = SongResolver(fake),
            youTubeCovers = yt,
            isOnlineCheck = { true },
            imageProcessor = { it }
        )

        val track = Track(
            id = "p1_cov_1",
            uri = "/music/Unknown Rare Song.mp3",
            title = "Unknown Rare Song",
            artist = "Indie Artist",
            album = "Rare Album",
            durationMs = 180_000L
        )

        // 1. YouTube HTTP 429 must NEVER write .none
        ytResponse = SongHttpResponse(429, null)
        val r429 = fetcher.fetchAndCacheCover(track, "p1_yt_429_hash", youtubeFallbackEnabled = true)
        assertTrue(r429 is CoverArtFetchResult.NotFound)
        assertFalse("YouTube HTTP 429 must NOT be cached as .none", cache.isRecentlyNoCover("p1_yt_429_hash"))

        // 2. YouTube 200 consent/CAPTCHA HTML must be detected & NEVER write .none
        val consentHtml = "<html><title>Before you continue to YouTube</title><body>consent.youtube.com</body></html>"
        assertTrue(YouTubeCovers.isUnreadableOrBlockedHtml(consentHtml))
        ytResponse = SongHttpResponse(200, consentHtml)
        val rConsent = fetcher.fetchAndCacheCover(track, "p1_yt_consent_hash", youtubeFallbackEnabled = true)
        assertTrue(rConsent is CoverArtFetchResult.NotFound)
        assertFalse("YouTube consent HTML must NOT be cached as .none", cache.isRecentlyNoCover("p1_yt_consent_hash"))

        // 3. Valid ytInitialData page with genuinely 0 matching videos -> IS cached as .none
        val emptyResultsHtml = """<html><script>var ytInitialData = {"contents":{}};</script></html>"""
        assertFalse(YouTubeCovers.isUnreadableOrBlockedHtml(emptyResultsHtml))
        ytResponse = SongHttpResponse(200, emptyResultsHtml)
        val rRealMiss = fetcher.fetchAndCacheCover(track, "p1_yt_empty_ok_hash", youtubeFallbackEnabled = true)
        assertTrue(rRealMiss is CoverArtFetchResult.NotFound)
        assertTrue("Genuine empty YouTube results should be cached as .none", cache.isRecentlyNoCover("p1_yt_empty_ok_hash"))
    }

    @Test
    fun songMatcher_evaluateCandidate_reportsAccurateRejectionReasons() {
        val q = SongQuery("Polo G", "Flex", 160.0, "Polo G - Flex")

        val (_, lowCoverageReason) = SongMatcher.evaluateCandidate(
            q,
            SongCandidate("Flex", "Other Rapper", "Album", 160.0, null, 0)
        )
        assertTrue(lowCoverageReason.startsWith("low_coverage:"))

        val multiWordQ = SongQuery("Drake", "One Two Three", 160.0, "Drake - One Two Three")
        val (_, wrongArtistReason) = SongMatcher.evaluateCandidate(
            multiWordQ,
            SongCandidate("One Two Three", "Someone Else", "Album", 160.0, null, 0)
        )
        assertTrue(wrongArtistReason.startsWith("artist_mismatch"))

        val (_, missingWordReason) = SongMatcher.evaluateCandidate(
            q,
            SongCandidate("Flex Extended", "Polo G", "Album", 160.0, null, 0)
        )
        assertEquals("missing_title_word:extended", missingWordReason)

        val (acceptedScore, acceptedReason) = SongMatcher.evaluateCandidate(
            q,
            SongCandidate("Flex", "Polo G", "THE GOAT", 160.0, "https://cdn/cover.jpg", 0)
        )
        assertNotNull(acceptedScore)
        assertTrue(acceptedReason.startsWith("accepted:"))
    }
}
