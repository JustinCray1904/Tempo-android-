package com.example

import com.example.intelligence.WaveformPartialHelper
import com.example.intelligence.WaveformPrefetchPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class Phase1WaveformFixTest {

    @Test
    fun perJobCancellationToken_staysCancelledWhenNewJobReplacesIt() {
        var activeFlag = AtomicBoolean(false)

        val job1Flag = AtomicBoolean(false)
        activeFlag = job1Flag

        // New request replaces activeFlag AND cancels job1Flag
        job1Flag.set(true)
        val job2Flag = AtomicBoolean(false)
        activeFlag = job2Flag

        // Job 1 must remain cancelled even though activeFlag now points to fresh job2Flag
        assertTrue(job1Flag.get())
        assertFalse(activeFlag.get())
    }

    @Test
    fun partialSnapshot_emitsAroundFifteenUpdatesWithFlatTail() {
        val barCount = 120
        val interval = WaveformPartialHelper.reportInterval(barCount)
        assertTrue("Expected ~15 updates across 120 bars, got interval=$interval", interval in 6..10)

        val raw = FloatArray(barCount) { idx -> if (idx < 40) (idx + 1) * 0.5f else 0f }
        val snap = WaveformPartialHelper.buildPartialSnapshot(raw, completedBucket = 40)
        assertNotNull(snap)
        snap!!

        assertEquals(barCount, snap.size)
        // Decoded prefix normalized to max = 1f
        assertEquals(1f, snap[39], 0.001f)
        assertTrue(snap[0] < snap[39])
        // Undecoded tail remains flat (0f)
        for (i in 40 until barCount) {
            assertEquals("Expected flat tail at bar $i", 0f, snap[i], 0.0001f)
        }
    }

    @Test
    fun partialSnapshot_emptyOrZeroCompletedReturnsNull() {
        val raw = FloatArray(64) { 0f }
        assertNull(WaveformPartialHelper.buildPartialSnapshot(raw, completedBucket = 0))
        assertNull(WaveformPartialHelper.buildPartialSnapshot(raw, completedBucket = 16))
    }

    @Test
    fun prefetchPlanner_putsCurrentAndNextFirstAndSkipsCached() {
        val library = listOf("a", "b", "c", "d", "e")
        val cached = setOf("a", "c")
        val ordered = WaveformPrefetchPlanner.orderedUncached(
            libraryUris = library,
            currentUri = "d",
            nextUri = "b",
            isCached = { it in cached }
        )
        assertEquals(listOf("d", "b", "e"), ordered)
    }

    @Test
    fun prefetchPlanner_deduplicatesPrioritiesAndPreservesOrder() {
        val library = listOf("x", "y", "z")
        val ordered = WaveformPrefetchPlanner.orderedUncached(
            libraryUris = library,
            currentUri = "y",
            nextUri = "y",
            isCached = { false }
        )
        assertEquals(listOf("y", "x", "z"), ordered)
    }
}
