package com.example

import com.example.data.model.Track
import com.example.intelligence.SmartMoodCategory
import com.example.intelligence.SmartQueueEngine
import com.example.intelligence.TrackMetadataIntelligence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class Phase0FixesTest {

    private fun parse(title: String) = SmartQueueEngine.estimateHarmonicProfile(
        contentHash = "test_hash",
        title = title,
        durationMs = 180_000L,
        mood = SmartMoodCategory.MUSIC
    )

    @Test
    fun djFlowRejectsPlainEnglishWordsAndAmbiguousBareTokensAsKeys() {
        val titlesWithoutExplicitKey = listOf(
            "Am I Wrong",
            "I Am Ready",
            "Embrace",
            "Dm for Promo",
            "Intro (Am I Wrong)",
            "Track 1A Demo",
            "Section 2B",
            "Beat 100 And More",
            "Track 120 Miles"
        )
        for (title in titlesWithoutExplicitKey) {
            val profile = parse(title)
            assertNull("Expected no key for '$title', got ${profile.camelotKey}", profile.camelotKey)
        }

        // Plain English title must also not be misclassified as BEATS by mood classifier
        val amIWrong = Track(
            id = "t1",
            uri = "file:///music/am_i_wrong.mp3",
            title = "Am I Wrong",
            artist = "Nico & Vinz",
            album = "Black Star Elephant",
            durationMs = 245_000L
        )
        assertEquals(SmartMoodCategory.MUSIC, TrackMetadataIntelligence.classifyMood(amIWrong))

        val tracks = listOf(
            amIWrong,
            Track("t2", "file:///music/i_am_ready.mp3", "I Am Ready", "Artist B", "Album", durationMs = 200_000L)
        )
        val djResult = SmartQueueEngine.buildDjFlowResult(tracks.first(), tracks, emptyMap()) { it.id }
        assertFalse(djResult.hasEnoughData)
        assertEquals(0, djResult.tracksWithHarmonicData)
    }

    @Test
    fun djFlowAcceptsExplicitBracketedMusicalAndCamelotKeys() {
        assertEquals("8A", parse("Me and You (Am)").camelotKey)
        assertEquals("8A", parse("Beat [A min]").camelotKey)
        assertEquals("8A", parse("Club Cut [8A]").camelotKey)
        assertEquals("8A", parse("Track [8a]").camelotKey)
        assertEquals("12B", parse("Song (12B)").camelotKey)
        assertEquals("6B", parse("Track (Bb maj)").camelotKey)
        assertEquals("11A", parse("Track [F#m]").camelotKey)
    }

    @Test
    fun djFlowAcceptsExplicitKeysAdjacentToBpm() {
        val cases = listOf(
            Triple("Song 120 bpm Am", 120, "8A"),
            Triple("Song Am 120 bpm", 120, "8A"),
            Triple("Demo 140bpm F#min", 140, "11A"),
            Triple("Track (128 bpm, Em)", 128, "9A"),
            Triple("Track 120 Am", 120, "8A"),
            Triple("Track 120 - Am", 120, "8A"),
            Triple("Track 128 bpm 8A", 128, "8A"),
            Triple("Track 8A 128 bpm", 128, "8A"),
            Triple("Track 128bpm C# min", 128, "12A"),
            Triple("(loop) green bean 136 bmin @prod.r", 136, "10A"),
            Triple("Track [Am/120bpm]", 120, "8A"),
            Triple("Track 120bpm (Em)", 120, "9A")
        )
        for ((title, expectedBpm, expectedKey) in cases) {
            val profile = parse(title)
            assertEquals("BPM mismatch for '$title'", expectedBpm, profile.bpm)
            assertEquals("Key mismatch for '$title'", expectedKey, profile.camelotKey)
        }

        val bpmOnly = parse("Track 120 bpm")
        assertEquals(120, bpmOnly.bpm)
        assertNull(bpmOnly.camelotKey)
    }
}
