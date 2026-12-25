package com.example

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.RepeatMode
import com.example.data.model.Track
import com.example.data.model.VideoItem
import com.example.playback.PlaybackEngineBridge
import com.example.playback.PlaybackSnapshot
import com.example.ui.TempoViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import kotlinx.coroutines.flow.first
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TempoRequestedFixesTest {

    @After
    fun tearDown() {
        PlaybackEngineBridge.serviceInstance = null
        PlaybackEngineBridge.activePlayerRef = null
        PlaybackEngineBridge.clearSavedMusicState()
        PlaybackEngineBridge.updatePosition(0L)
        PlaybackEngineBridge.updateState { PlaybackSnapshot() }
    }

    @Test
    fun `item1 playVideo preserves music queue index position shuffle repeat and restores paused when closed`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val tracks = listOf(
            Track("t1", "file:///music/1.mp3", "Song One", "Artist A", "Album 1", durationMs = 180_000L),
            Track("t2", "file:///music/2.mp3", "Song Two", "Artist B", "Album 1", durationMs = 200_000L),
            Track("t3", "file:///music/3.mp3", "Song Three", "Artist C", "Album 1", durationMs = 210_000L)
        )
        PlaybackEngineBridge.updatePosition(42_500L)
        PlaybackEngineBridge.updateState {
            PlaybackSnapshot(
                currentTrack = tracks[1],
                queue = tracks,
                currentIndex = 1,
                isPlaying = true,
                durationMs = 200_000L,
                shuffleEnabled = true,
                repeatMode = RepeatMode.ALL
            )
        }

        val viewModel = TempoViewModel(app)
        val video1 = VideoItem(
            id = "v1",
            uri = "file:///videos/clip1.mp4",
            title = "Clip One",
            durationMs = 60_000L,
            folderName = "Videos"
        )
        val video2 = VideoItem(
            id = "v2",
            uri = "file:///videos/clip2.mp4",
            title = "Clip Two",
            durationMs = 90_000L,
            folderName = "Videos"
        )

        viewModel.playVideo(video1)

        // Video plays notification-free and clears active music session
        assertEquals(video1, viewModel.videoSnapshot.value.activeVideo)
        assertNull(PlaybackEngineBridge.state.value.currentTrack)
        assertTrue(PlaybackEngineBridge.state.value.queue.isEmpty())
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertEquals(0, Shadows.shadowOf(nm).allNotifications.size)

        // Switching to a second video must not overwrite saved music state
        viewModel.playVideo(video2)
        assertEquals(video2, viewModel.videoSnapshot.value.activeVideo)

        viewModel.closeVideoPlayer()

        // Music queue, index, position, shuffle, and repeat must be restored paused
        val restored = PlaybackEngineBridge.state.value
        assertNull(viewModel.videoSnapshot.value.activeVideo)
        assertEquals(tracks.map { it.uri }, restored.queue.map { it.uri })
        assertEquals(1, restored.currentIndex)
        assertEquals(tracks[1].uri, restored.currentTrack?.uri)
        assertEquals(42_500L, PlaybackEngineBridge.positionMs.value)
        assertTrue(restored.shuffleEnabled)
        assertEquals(RepeatMode.ALL, restored.repeatMode)
        assertFalse("Restored music queue must be paused", restored.isPlaying)
    }

    @Test
    fun `item2 SessionRoutingPlayer overrides isCommandAvailable and reports same commands to listeners`() {
        val controller = org.robolectric.Robolectric.buildService(com.example.playback.TempoPlaybackService::class.java)
        val service = controller.create().get()
        try {
            val sessionPlayer = service.sessionPlayerForTesting
            val deckPlayer = service.wrappedDeckPlayerForTesting
            val expectedCommands = listOf(
                androidx.media3.common.Player.COMMAND_PLAY_PAUSE,
                androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT,
                androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                androidx.media3.common.Player.COMMAND_SEEK_TO_PREVIOUS,
                androidx.media3.common.Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                androidx.media3.common.Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM
            )

            // 1. isCommandAvailable must agree with getAvailableCommands
            val available = sessionPlayer.availableCommands
            for (cmd in expectedCommands) {
                assertTrue("getAvailableCommands should contain $cmd", available.contains(cmd))
                assertEquals(
                    "isCommandAvailable($cmd) must match availableCommands.contains($cmd)",
                    available.contains(cmd),
                    sessionPlayer.isCommandAvailable(cmd)
                )
            }

            // 2. Listener onAvailableCommandsChanged must report the exact same commands
            val received = mutableListOf<androidx.media3.common.Player.Commands>()
            val listener = object : androidx.media3.common.Player.Listener {
                override fun onAvailableCommandsChanged(availableCommands: androidx.media3.common.Player.Commands) {
                    received.add(availableCommands)
                }
            }
            sessionPlayer.addListener(listener)
            // Trigger an ExoPlayer command change by setting media items and then clearing
            deckPlayer.setMediaItems(
                listOf(
                    androidx.media3.common.MediaItem.fromUri("file:///music/1.mp3"),
                    androidx.media3.common.MediaItem.fromUri("file:///music/2.mp3")
                )
            )
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            deckPlayer.clearMediaItems()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

            assertTrue("Expected listener to receive onAvailableCommandsChanged", received.isNotEmpty())
            val latestReported = received.last()
            for (cmd in expectedCommands) {
                assertTrue("Listener must receive command $cmd in onAvailableCommandsChanged", latestReported.contains(cmd))
            }
            assertEquals(sessionPlayer.availableCommands, latestReported)

            sessionPlayer.removeListener(listener)
            val countBefore = received.size
            deckPlayer.setMediaItem(androidx.media3.common.MediaItem.fromUri("file:///music/3.mp3"))
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals("Removed listener must no longer be notified", countBefore, received.size)
        } finally {
            controller.destroy()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `item3 normalizeKey preserves Unicode combining marks so दिन and दान stay separate`() {
        val keyDin = com.example.intelligence.TrackMetadataIntelligence.normalizeKey("दिन")
        val keyDaan = com.example.intelligence.TrackMetadataIntelligence.normalizeKey("दान")
        org.junit.Assert.assertNotEquals(
            "Devanagari vowel signs (\\p{M}) must be preserved so दिन and दान stay separate",
            keyDin,
            keyDaan
        )
        assertEquals("दिन", keyDin)
        assertEquals("दान", keyDaan)
    }

    @Test
    fun `item4 saveCustomMod does not silently overwrite existing preset without confirmation`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = com.example.data.repository.TempoRepository(app)
        val viewModel = TempoViewModel(app)
        val originalParams = com.example.data.model.AudioModParams(enabled = true, speedPercent = 110)
        val updatedParams = com.example.data.model.AudioModParams(enabled = true, speedPercent = 145)

        kotlinx.coroutines.runBlocking {
            val firstSave = repo.saveCustomMod("Night Drive Test", originalParams)
            assertTrue("First save should succeed", firstSave.isSuccess)

            // Attempting to save again under same name without overwrite confirmation must be rejected
            val secondSave = repo.saveCustomMod("Night Drive Test", updatedParams)
            assertTrue("Saving over existing custom mod without confirmation must fail", secondSave.isFailure)

            val existingBefore = repo.dao.getCustomModByName("Night Drive Test")
            assertNotNull(existingBefore)
            assertEquals("Existing mod must keep original speed until confirmed", 110, existingBefore!!.speedPercent)

            // ViewModel saveCustomMod must also not overwrite silently
            viewModel.updateAudioModParams { updatedParams }
            viewModel.saveCustomMod("Night Drive Test")

            // Wait for VM to receive ModAlreadyExistsException and set pendingSaveOverwrite
            var pending: com.example.ui.PendingSaveModOverwrite? = null
            val start = System.currentTimeMillis()
            while (pending == null && System.currentTimeMillis() - start < 3000L) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                pending = viewModel.pendingSaveOverwrite.value
                if (pending != null) break
                Thread.sleep(25)
            }
            assertNotNull("pendingSaveOverwrite must be populated", pending)
            assertEquals("Night Drive Test", pending!!.name)

            val afterVmSave = repo.dao.getCustomModByName("Night Drive Test")
            assertEquals("ViewModel saveCustomMod must not overwrite before user confirms", 110, afterVmSave!!.speedPercent)

            // Confirming overwrite applies the new tuning
            viewModel.confirmOverwriteSaveCustomMod()
            val startConfirm = System.currentTimeMillis()
            var speedAfterConfirm = repo.dao.getCustomModByName("Night Drive Test")?.speedPercent ?: 0
            while (speedAfterConfirm != 145 && System.currentTimeMillis() - startConfirm < 3000L) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                speedAfterConfirm = repo.dao.getCustomModByName("Night Drive Test")?.speedPercent ?: 0
                if (speedAfterConfirm == 145) break
                Thread.sleep(25)
            }
            assertEquals(145, speedAfterConfirm)
            assertNull(viewModel.pendingSaveOverwrite.value)

            // Cleanup
            repo.deleteCustomMod(existingBefore.id)
        }
    }

    @Test
    fun `item5 CoverArtFetcher normalizeMatchTokens supports all scripts and rejects candidates when no tokens to compare`() {
        // 1. Verify support for all scripts (Devanagari, Cyrillic, CJK)
        val hindiTokens = com.example.data.artwork.CoverArtFetcher.normalizeMatchTokens("दिन दान")
        assertEquals("Devanagari tokens must be preserved in full", listOf("दिन", "दान"), hindiTokens)

        val cyrillicTokens = com.example.data.artwork.CoverArtFetcher.normalizeMatchTokens("Привет Мир")
        assertEquals("Cyrillic tokens must be preserved", listOf("привет", "мир"), cyrillicTokens)

        val japaneseTokens = com.example.data.artwork.CoverArtFetcher.normalizeMatchTokens("夜に駆ける")
        assertEquals("Japanese tokens must be preserved", listOf("夜に駆ける"), japaneseTokens)

        // 2. Reject candidates when there are no tokens to compare (empty token list should NOT score 100)
        val scoreEmptyExpected = com.example.data.artwork.CoverArtFetcher.scoreStrictTitleCandidate(
            candidateTitle = "Some Song",
            candidateArtist = "Some Artist",
            expectedTitle = "---",
            expectedArtist = ""
        )
        assertNull("Empty tokens on expectedTitle must reject candidates, returning null instead of 100", scoreEmptyExpected)

        val scoreEmptyCandidate = com.example.data.artwork.CoverArtFetcher.scoreStrictTitleCandidate(
            candidateTitle = "...",
            candidateArtist = "",
            expectedTitle = "Actual Song",
            expectedArtist = ""
        )
        assertNull("Empty tokens on candidateTitle must reject candidates, returning null", scoreEmptyCandidate)
    }

    @Test
    fun `item6 LyricsRepository keeps remix, validates search results, and resolves content uri sidecar lrc`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = com.example.data.lyrics.LyricsRepository(app)

        // 1. cleanTrackTitle MUST keep "remix"
        val titleWithRemix = repo.cleanTrackTitle("Agora Hills Remix")
        assertTrue("cleanTrackTitle must preserve 'Remix': was '$titleWithRemix'", titleWithRemix.contains("Remix", ignoreCase = true))

        val titleWithBracketRemix = repo.cleanTrackTitle("Agora Hills (Official Remix)")
        assertTrue("cleanTrackTitle must preserve remix even inside brackets: was '$titleWithBracketRemix'", titleWithBracketRemix.contains("Remix", ignoreCase = true))

        // 2. pickBestSearchLyrics must verify title, artist, and duration, rejecting mismatches
        val searchJson = """
            [
                {
                    "trackName": "Paint The Town Red",
                    "artistName": "Doja Cat",
                    "duration": 230,
                    "syncedLyrics": "[00:01.00] Wrong Song Lyrics"
                },
                {
                    "trackName": "Agora Hills",
                    "artistName": "Tribute Band",
                    "duration": 260,
                    "syncedLyrics": "[00:01.00] Wrong Artist Lyrics"
                },
                {
                    "trackName": "Agora Hills",
                    "artistName": "Doja Cat",
                    "duration": 600,
                    "syncedLyrics": "[00:01.00] Wrong Duration Lyrics"
                },
                {
                    "trackName": "Agora Hills",
                    "artistName": "Doja Cat",
                    "duration": 265,
                    "syncedLyrics": "[00:01.00] Correct Matching Synced Lyrics"
                }
            ]
        """.trimIndent()

        val bestLyrics = repo.pickBestSearchLyrics(
            searchJson = searchJson,
            expectedTitle = "Agora Hills",
            expectedArtist = "Doja Cat",
            durationSeconds = 265
        )
        assertEquals("[00:01.00] Correct Matching Synced Lyrics", bestLyrics)

        // Mismatched results only must be rejected (return null)
        val mismatchOnlyJson = """
            [
                {
                    "trackName": "Completely Different Song",
                    "artistName": "Another Artist",
                    "duration": 180,
                    "syncedLyrics": "[00:01.00] Mismatch"
                }
            ]
        """.trimIndent()
        val rejectedLyrics = repo.pickBestSearchLyrics(
            searchJson = mismatchOnlyJson,
            expectedTitle = "Agora Hills",
            expectedArtist = "Doja Cat",
            durationSeconds = 265
        )
        assertNull("Mismatched search results must be rejected and return null", rejectedLyrics)

        // 3. Sidecar .lrc resolution for content:// tracks where permissions allow
        val testDir = File(app.cacheDir, "lyrics_sidecar_test").apply { mkdirs() }
        val audioFile = File(testDir, "sample_track.mp3").apply { writeText("dummy audio") }
        val sidecarLrc = File(testDir, "sample_track.lrc").apply { writeText("[00:00.00] Sibling lyrics") }

        val testContentUri = Uri.parse("content://com.example.tempo.test/audio/99999")
        val cursor = object : org.robolectric.fakes.BaseCursor() {
            override fun getCount(): Int = 1
            override fun moveToFirst(): Boolean = true
            override fun getColumnIndex(columnName: String?): Int =
                if (columnName == android.provider.MediaStore.Audio.Media.DATA) 0 else -1
            override fun getString(columnIndex: Int): String? =
                if (columnIndex == 0) audioFile.absolutePath else null
            override fun close() {}
        }
        org.robolectric.Shadows.shadowOf(app.contentResolver).setCursor(testContentUri, cursor)

        val resolvedSibling = repo.findSiblingLyricsFile(testContentUri.toString())
        assertNotNull("findSiblingLyricsFile must resolve sidecar .lrc for content:// when MediaStore DATA is readable", resolvedSibling)
        assertEquals(sidecarLrc.absolutePath, resolvedSibling!!.absolutePath)

        // Cleanup
        audioFile.delete()
        sidecarLrc.delete()
        testDir.delete()
    }

    @Test
    fun `item7 covers loaded on demand through Coil and video keeps screen on when playing`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dummyBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val testHash = "demand_cover_test_123"
        val requestedHashes = mutableListOf<String>()
        val fakeDiskCache = mapOf(testHash to dummyBytes)

        // 1. Verify TempoCoverFetcher.Factory matches tempo://artwork/* and rejects other schemes
        val factory = com.example.data.artwork.TempoCoverFetcher.Factory(app)
        val loader = coil.ImageLoader.Builder(app).build()
        try {
            val options = coil.request.Options(app)
            assertNotNull(
                "Factory must create fetcher for tempo://artwork/{hash}",
                factory.create(Uri.parse("tempo://artwork/$testHash"), options, loader)
            )
            assertNull(
                "Factory must ignore non-tempo schemes",
                factory.create(Uri.parse("https://example.com/$testHash"), options, loader)
            )

            // 2. Verify TempoCoverFetcher extracts hash from URI path (not host "artwork") and returns bytes on demand
            val fetcher = com.example.data.artwork.TempoCoverFetcher(
                data = Uri.parse("tempo://artwork/$testHash"),
                options = options,
                coverBytesProvider = { h ->
                    requestedHashes.add(h)
                    fakeDiskCache[h]
                }
            )
            kotlinx.coroutines.runBlocking {
                val result = fetcher.fetch()
                assertNotNull("TempoCoverFetcher must resolve cached cover on demand", result)
                assertEquals("Fetcher must request hash from path, not URI host", listOf(testHash), requestedHashes)
                assertTrue("Result must be SourceResult", result is coil.fetch.SourceResult)
                val source = (result as coil.fetch.SourceResult).source
                val fetchedBytes = source.source().readByteArray()
                assertTrue("Fetched bytes must match disk cache", dummyBytes.contentEquals(fetchedBytes))

                val emptyResult = com.example.data.artwork.TempoCoverFetcher(
                    data = Uri.parse("tempo://artwork/"),
                    options = options,
                    coverBytesProvider = { h -> fakeDiskCache[h] }
                ).fetch()
                assertNull("TempoCoverFetcher must return null for empty hash", emptyResult)
            }
        } finally {
            loader.shutdown()
        }

        // 3. ViewModel must NOT hold every cover's bytes in memory via fetchedCoversByHash
        val hasBulkCoverMap = TempoViewModel::class.java.declaredFields.any {
            it.name.contains("fetchedCoversByHash", ignoreCase = true)
        }
        assertFalse("TempoViewModel must not retain fetchedCoversByHash byte map in memory", hasBulkCoverMap)

        // 4. When video is playing, keep screen from turning off (FLAG_KEEP_SCREEN_ON)
        val activityController = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        try {
            val window = activityController.get().window
            com.example.ui.screens.applyVideoKeepScreenOn(window, isPlaying = true)
            val flags = window.attributes.flags
            val isKeepOn = (flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
            assertTrue("Screen must be kept on when video is playing", isKeepOn)

            com.example.ui.screens.applyVideoKeepScreenOn(window, isPlaying = false)
            val flagsAfterPause = window.attributes.flags
            val isKeepOnAfterPause = (flagsAfterPause and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
            assertFalse("Screen keep-on must be cleared when video pauses", isKeepOnAfterPause)
        } finally {
            activityController.destroy()
        }
    }

    private fun assertNotNull(obj: Any?) = org.junit.Assert.assertNotNull(obj)
    private fun assertNotNull(message: String, obj: Any?) = org.junit.Assert.assertNotNull(message, obj)
    private fun assertTrue(condition: Boolean) = org.junit.Assert.assertTrue(condition)
    private fun assertTrue(message: String, condition: Boolean) = org.junit.Assert.assertTrue(message, condition)
}
