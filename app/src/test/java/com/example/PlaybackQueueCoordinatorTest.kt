package com.example

import com.example.data.model.RepeatMode
import com.example.data.model.Track
import com.example.playback.PlaybackQueueCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PlaybackQueueCoordinatorTest {

    private fun makeTracks(count: Int): List<Track> = (1..count).map { i ->
        Track(
            id = "t$i",
            uri = "content://media/$i",
            title = "Track $i",
            artist = "Artist $i",
            album = "Album $i",
            durationMs = 180_000L
        )
    }

    /**
     * Full matrix requested by audit Phase 1:
     * crossfade (0, 2, 12s) × repeat (OFF, ONE, ALL) × shuffle (false, true) × queue size (1, 2, 10)
     */
    @Test
    fun fullMatrixCrossfadeRepeatShuffleQueueSize() {
        val crossfadeOptions = listOf(0, 2, 12)
        val repeatOptions = listOf(RepeatMode.OFF, RepeatMode.ONE, RepeatMode.ALL)
        val shuffleOptions = listOf(false, true)
        val sizes = listOf(1, 2, 10)

        for (cf in crossfadeOptions) {
            for (rep in repeatOptions) {
                for (shuf in shuffleOptions) {
                    for (size in sizes) {
                        val tracks = makeTracks(size)
                        val coord = PlaybackQueueCoordinator(Random(1234))
                        coord.setQueue(tracks, startIndex = 0, shuffle = shuf, repeat = rep)

                        // Active queue must always contain exact same track set with no loss or duplication
                        assertEquals(size, coord.size)
                        assertEquals(
                            tracks.map { it.uri }.toSet(),
                            coord.activeQueue.map { it.uri }.toSet()
                        )
                        // Start track always stays anchored at currentIndex
                        assertEquals(tracks.first().uri, coord.currentTrack?.uri)

                        val fadeMs = cf * 1000L
                        val positionInWindow = 180_000L - fadeMs
                        val cfTarget = coord.crossfadeTarget(
                            crossfadeSeconds = cf,
                            durationMs = 180_000L,
                            positionMs = positionInWindow,
                            isCrossfading = false,
                            sleepEndOfTrack = false,
                            tailIsQuiet = false
                        )

                        val expectedCanCrossfade = cf > 0 && rep != RepeatMode.ONE && size > 1
                        if (expectedCanCrossfade) {
                            assertNotNull(
                                "Expected crossfade for cf=$cf rep=$rep shuf=$shuf size=$size",
                                cfTarget
                            )
                            assertEquals(fadeMs, cfTarget!!.second)
                            assertTrue(cfTarget.first in 0 until size)
                            assertTrue(cfTarget.first != coord.currentIndex)
                        } else {
                            assertNull(
                                "Did NOT expect crossfade for cf=$cf rep=$rep shuf=$shuf size=$size",
                                cfTarget
                            )
                        }

                        // Natural end (STATE_ENDED) behavior
                        val naturalNext = coord.resolveNaturalEndIndex(sleepEndOfTrack = false)
                        when {
                            rep == RepeatMode.ONE -> assertEquals(coord.currentIndex, naturalNext)
                            rep == RepeatMode.ALL && size == 1 -> assertEquals(0, naturalNext)
                            rep == RepeatMode.ALL -> assertEquals((coord.currentIndex + 1) % size, naturalNext)
                            size == 1 -> assertNull(naturalNext)
                            else -> assertEquals(coord.currentIndex + 1, naturalNext)
                        }

                        // Walk to the last track and verify end-of-queue handling
                        val lastIdx = size - 1
                        coord.jumpTo(lastIdx)
                        val endResult = coord.resolveNaturalEndIndex(sleepEndOfTrack = false)
                        when (rep) {
                            RepeatMode.OFF -> assertNull("Expected stop at end for OFF size=$size", endResult)
                            RepeatMode.ONE -> assertEquals(lastIdx, endResult)
                            RepeatMode.ALL -> assertEquals(0, endResult)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun crossfadeBlendsQuietTailAndCapsShortTrackWhileSkippingTooShortOrUnknownOrSleepEnd() {
        val coord = PlaybackQueueCoordinator(Random(7))
        coord.setQueue(makeTracks(4), startIndex = 0, shuffle = false, repeat = RepeatMode.ALL)

        assertEquals(
            1 to 6_000L,
            coord.crossfadeTarget(
                crossfadeSeconds = 6,
                durationMs = 180_000L,
                positionMs = 175_000L,
                isCrossfading = false,
                sleepEndOfTrack = false,
                tailIsQuiet = true
            )
        )
        assertNull(
            coord.crossfadeTarget(
                crossfadeSeconds = 12,
                durationMs = 3_500L, // below 4s minimum crossfade track length
                positionMs = 2_000L,
                isCrossfading = false,
                sleepEndOfTrack = false,
                tailIsQuiet = false
            )
        )
        assertNull(
            coord.crossfadeTarget(
                crossfadeSeconds = 6,
                durationMs = 0L, // unknown duration
                positionMs = 0L,
                isCrossfading = false,
                sleepEndOfTrack = false,
                tailIsQuiet = false
            )
        )
        assertNull(
            coord.crossfadeTarget(
                crossfadeSeconds = 6,
                durationMs = 180_000L,
                positionMs = 175_000L,
                isCrossfading = false,
                sleepEndOfTrack = true,
                tailIsQuiet = false
            )
        )
        assertNull(coord.resolveNaturalEndIndex(sleepEndOfTrack = true))
    }

    @Test
    fun unshuffleRestoresOriginalOrderAnchoredOnCurrentTrack() {
        val tracks = makeTracks(8)
        val coord = PlaybackQueueCoordinator(Random(99))
        coord.setQueue(tracks, startIndex = 2, shuffle = false, repeat = RepeatMode.OFF)
        assertEquals("t3", coord.currentTrack?.id)

        coord.setShuffleEnabled(true)
        assertEquals("t3", coord.currentTrack?.id)
        assertEquals(0, coord.currentIndex)

        coord.jumpTo(3)
        val currentWhileShuffled = coord.currentTrack!!.uri

        coord.setShuffleEnabled(false)
        assertEquals(tracks.map { it.uri }, coord.activeQueue.map { it.uri })
        assertEquals(currentWhileShuffled, coord.currentTrack?.uri)
    }

    @Test
    fun enqueueNextInsertsRightAfterCurrentAndSurvivesUnshuffle() {
        val tracks = makeTracks(5)
        val injected = Track(id = "next", uri = "content://media/next", title = "Next Up", artist = "X", album = "Y", durationMs = 120_000L)
        val coord = PlaybackQueueCoordinator(Random(11))
        coord.setQueue(tracks, startIndex = 1, shuffle = false, repeat = RepeatMode.OFF)
        coord.enqueueNext(injected)

        assertEquals(injected.uri, coord.activeQueue[coord.currentIndex + 1].uri)
        assertEquals(6, coord.size)

        coord.setShuffleEnabled(true)
        coord.setShuffleEnabled(false)
        assertTrue(coord.activeQueue.any { it.uri == injected.uri })
    }

    @Test
    fun enqueueMultipleNextInsertsBatchAfterCurrentTrack() {
        val tracks = makeTracks(4)
        val batch = listOf(
            Track(id = "b1", uri = "content://media/b1", title = "Batch 1", artist = "X", album = "Y", durationMs = 120_000L),
            Track(id = "b2", uri = "content://media/b2", title = "Batch 2", artist = "X", album = "Y", durationMs = 120_000L)
        )
        val coord = PlaybackQueueCoordinator(Random(21))
        coord.setQueue(tracks, startIndex = 1, shuffle = false, repeat = RepeatMode.OFF)
        coord.enqueueMultipleNext(batch)

        assertEquals(6, coord.size)
        assertEquals("t2", coord.currentTrack?.id)
        assertEquals("b1", coord.activeQueue[2].id)
        assertEquals("b2", coord.activeQueue[3].id)
        assertEquals("t3", coord.activeQueue[4].id)
    }

    @Test
    fun removingCurrentOrEarlierTrackUpdatesIndexSafely() {
        val tracks = makeTracks(3)
        val coord = PlaybackQueueCoordinator(Random(3))
        coord.setQueue(tracks, startIndex = 1, shuffle = false, repeat = RepeatMode.OFF)

        val beforeRemove = coord.removeAt(0)
        assertEquals(false, beforeRemove.removedCurrent)
        assertEquals("t2", coord.currentTrack?.id)
        assertEquals(0, coord.currentIndex)

        val currentRemove = coord.removeAt(0)
        assertEquals(true, currentRemove.removedCurrent)
        assertEquals(false, currentRemove.queueNowEmpty)
        assertEquals("t3", currentRemove.newCurrentTrack?.id)

        val finalRemove = coord.removeAt(0)
        assertEquals(true, finalRemove.queueNowEmpty)
        assertNull(finalRemove.newCurrentTrack)
    }

    @Test
    fun sleepEndOfTrackHoldsCurrentTrackUntilResumeThenTargetsNextTrack() {
        val tracks = makeTracks(4)
        val coord = PlaybackQueueCoordinator(Random(17))
        coord.setQueue(tracks, startIndex = 0, shuffle = false, repeat = RepeatMode.OFF)

        // While sleep timer end-of-track is armed, natural end stays on the finished track
        assertNull(coord.resolveNaturalEndIndex(sleepEndOfTrack = true))
        assertEquals(0, coord.currentIndex)

        // Once the user presses Play after sleep-at-end paused, resume targets the next track
        assertEquals(1, coord.resolveResumeAfterSleepEndIndex())

        // With RepeatMode.ALL at the final track, resume wraps cleanly to track 0
        coord.setRepeatMode(RepeatMode.ALL)
        coord.jumpTo(3)
        assertNull(coord.resolveNaturalEndIndex(sleepEndOfTrack = true))
        assertEquals(0, coord.resolveResumeAfterSleepEndIndex())

        // With RepeatMode.OFF at the final track, resume returns null so player restarts track 0/position 0
        coord.setRepeatMode(RepeatMode.OFF)
        assertNull(coord.resolveResumeAfterSleepEndIndex())
    }

    @Test
    fun videoResumeRestoresShuffledQueueWithoutReshufflingOrLosingOriginalOrder() {
        val tracks = makeTracks(10)
        val coord = PlaybackQueueCoordinator(Random(42))
        coord.setQueue(tracks, startIndex = 0, shuffle = true, repeat = RepeatMode.OFF)

        val shuffledOrderBeforeVideo = coord.activeQueue.map { it.uri }
        val activeTrackUri = shuffledOrderBeforeVideo[3]
        coord.jumpTo(3)

        // Simulated exitVideoMode restoration uses jumpTo instead of setQueue
        val restoreIdx = coord.activeQueue.indexOfFirst { it.uri == activeTrackUri }
        coord.jumpTo(restoreIdx)

        assertEquals(shuffledOrderBeforeVideo, coord.activeQueue.map { it.uri })
        assertEquals(activeTrackUri, coord.currentTrack?.uri)

        // Turning shuffle off afterwards still restores the true original unshuffled order
        coord.setShuffleEnabled(false)
        assertEquals(tracks.map { it.uri }, coord.activeQueue.map { it.uri })
        assertEquals(activeTrackUri, coord.currentTrack?.uri)
    }

    @Test
    fun periodicPlaybackPositionSaveRespectsFiveSecondInterval() {
        val interval = com.example.playback.TempoPlaybackService.PERIODIC_SAVE_INTERVAL_MS
        assertEquals(5_000L, interval)
        assertEquals(
            false,
            com.example.playback.TempoPlaybackService.shouldSavePeriodicPlayback(
                lastSavedAtMs = 10_000L,
                nowMs = 14_999L
            )
        )
        assertTrue(
            com.example.playback.TempoPlaybackService.shouldSavePeriodicPlayback(
                lastSavedAtMs = 10_000L,
                nowMs = 15_000L
            )
        )
        assertTrue(
            com.example.playback.TempoPlaybackService.shouldSavePeriodicPlayback(
                lastSavedAtMs = 0L,
                nowMs = 5_000L
            )
        )
    }
}
