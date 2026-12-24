package com.example

import com.example.data.lyrics.LrcParser
import com.example.data.model.AudioSortOrder
import com.example.data.model.VideoSortOrder
import com.example.util.FuzzySearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TempoEnhancementsTest {

    @Test
    fun lrcParser_parsesSyncedLinesSkipsMetadataAndSorts() {
        val raw = """
            [ti:Sample Track]
            [ar:Sample Artist]
            [01:02.50]Second line
            [00:10.125][01:30.0]Chorus line
        """.trimIndent()

        val lines = LrcParser.parse(raw)
        assertEquals(3, lines.size)
        assertEquals(10_125L, lines[0].timeMs)
        assertEquals("Chorus line", lines[0].text)
        assertEquals(62_500L, lines[1].timeMs)
        assertEquals("Second line", lines[1].text)
        assertEquals(90_000L, lines[2].timeMs)
        assertEquals("Chorus line", lines[2].text)
    }

    @Test
    fun lrcParser_plainTextFallsBackToUnsynced() {
        val raw = "First verse line\nSecond verse line\n"
        val lines = LrcParser.parse(raw)
        assertEquals(2, lines.size)
        assertTrue(lines.all { it.timeMs == -1L })
        assertEquals("First verse line", lines[0].text)
        assertEquals("Second verse line", lines[1].text)
    }

    @Test
    fun lrcParser_blankInputReturnsEmpty() {
        assertTrue(LrcParser.parse("   \n\t ").isEmpty())
    }

    @Test
    fun fuzzySearch_ranksExactPrefixBoundaryAndRejectsUnrelated() {
        val exact = FuzzySearch.score("tempo", "Tempo")
        val prefix = FuzzySearch.score("temp", "Tempo Mix")
        val boundary = FuzzySearch.score("mix", "Tempo Mix")
        val substring = FuzzySearch.score("emp", "Tempo")
        assertTrue(exact > prefix)
        assertTrue(prefix > boundary)
        assertTrue(boundary > substring)
        assertTrue(substring > 0)

        assertEquals(0, FuzzySearch.score("banana", "Midnight City"))
        assertFalse(FuzzySearch.isMatch("zzzz", "Ben 10 Theme"))
    }

    @Test
    fun fuzzySearch_handlesMultiTokenTyposAndAcronyms() {
        assertTrue(FuzzySearch.isMatch("midnigt city", "Midnight City"))
        assertTrue(FuzzySearch.isMatch("blnding", "Blinding Lights"))
        assertTrue(FuzzySearch.isMatch("mj", "Michael Jackson"))
        assertFalse(FuzzySearch.isMatch("cat dog", "Midnight City"))
    }

    @Test
    fun sortOrders_exposeExpectedEntries() {
        assertTrue(AudioSortOrder.entries.contains(AudioSortOrder.MOST_PLAYED))
        assertTrue(AudioSortOrder.entries.contains(AudioSortOrder.DATE_ADDED_DESC))
        assertTrue(VideoSortOrder.entries.contains(VideoSortOrder.DATE_DESC))
        assertTrue(VideoSortOrder.entries.contains(VideoSortOrder.SIZE_DESC))
    }
}
