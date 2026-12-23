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
    fun crossfadeSkipsOnQuietTailShortTrackUnknownDurationAndSleepEndOfTrack() {
        val coord = PlaybackQueueCoordinator(Random(7))
        coord.setQueue(makeTracks(4), startIndex = 0, shuffle = false, repeat = RepeatMode.ALL)

        assertNull(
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
                durationMs = 13_000L, // too short for 12s blend + 2s guard
                positionMs = 5_000L,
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
}
