package com.example

import com.example.data.model.RepeatMode
import com.example.data.model.Track
import com.example.intelligence.HarmonicProfile
import com.example.intelligence.SmartMoodCategory
import com.example.intelligence.SmartQueueEngine
import com.example.intelligence.SmartStatsCodec
import com.example.intelligence.SmartStatsEngine
import com.example.intelligence.SmartStatsSnapshot
import com.example.intelligence.TrackListenStats
import com.example.playback.PlaybackQueueCoordinator
import com.example.util.FuzzySearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class Phase6IntelligenceTest {

    private fun makeTrack(
        id: String,
        title: String = "Track $id",
        artist: String = "Artist $id",
        album: String = "Album $id"
    ) = Track(
        id = id,
        uri = "content://media/$id",
        title = title,
        artist = artist,
        album = album,
        durationMs = 180_000L
    )

    @Test
    fun smartStatsRecordTrackStartedPreservesExistingStatsAndPersistsAcrossRestart() {
        val initial = SmartStatsSnapshot(
            statsByHash = mapOf(
                "hash_a" to TrackListenStats(
                    contentHash = "hash_a",
                    playCount = 12,
                    earlySkips = 1,
                    completions = 10,
                    outroSkips = 1,
                    totalScore = 18.5f,
                    lastPlayedMs = 1_000L,
                    firstSeenMs = 500L
                )
            )
        )

        val updated = SmartStatsEngine.recordTrackStarted(initial, "hash_a", nowMs = 50_000L)
        val encoded = SmartStatsCodec.encode(updated)
        val restored = SmartStatsCodec.decode(encoded)

        val stats = restored.statsByHash["hash_a"]!!
        assertEquals(50_000L, stats.lastPlayedMs)
        assertEquals(12, stats.playCount)
        assertEquals(10, stats.completions)
        assertEquals(1, stats.earlySkips)
        assertEquals(18.5f, stats.totalScore, 0.001f)
    }

    @Test
    fun trueShufflePlaysAllOnceBiasesOlderOrUnplayedEarlierAndIgnoresUnknownArtist() {
        val freshTracks = (1..20).map { i ->
            makeTrack("fresh_$i", artist = "Artist $i")
        }
        val recentTracks = (1..20).map { i ->
            makeTrack("recent_$i", artist = "Artist ${20 + i}")
        }
        val allTracks = freshTracks + recentTracks
        val lastPlayedMap = buildMap {
            freshTracks.forEachIndexed { idx, t ->
                put(t.uri, if (idx % 2 == 0) 0L else 100L + idx)
            }
            recentTracks.forEachIndexed { idx, t ->
                put(t.uri, 10_000_000L + idx * 1000L)
            }
        }

        var freshMeanIndexSum = 0.0
        var recentMeanIndexSum = 0.0
        val trials = 12
        for (seed in 1..trials) {
            val shuffled = SmartQueueEngine.trueShuffle(
                tracks = allTracks,
                artistCooldown = 2,
                lastPlayedMsFor = { lastPlayedMap[it.uri] ?: 0L },
                random = Random(seed)
            )
            assertEquals(allTracks.size, shuffled.size)
            assertEquals(allTracks.map { it.uri }.toSet(), shuffled.map { it.uri }.toSet())

            freshMeanIndexSum += shuffled.withIndex()
                .filter { it.value.id.startsWith("fresh_") }
                .map { it.index }
                .average()
            recentMeanIndexSum += shuffled.withIndex()
                .filter { it.value.id.startsWith("recent_") }
                .map { it.index }
                .average()
        }

        assertTrue(
            "Unplayed/older tracks should tend to appear earlier ($freshMeanIndexSum vs $recentMeanIndexSum)",
            freshMeanIndexSum < recentMeanIndexSum
        )

        // Unknown artist variants must never be treated as a single artist for cooldown
        assertTrue(SmartQueueEngine.isUnknownArtist("Unknown Artist"))
        assertTrue(SmartQueueEngine.isUnknownArtist("<unknown>"))
        assertTrue(SmartQueueEngine.isUnknownArtist(""))
        assertFalse(SmartQueueEngine.isUnknownArtist("Juice WRLD"))

        val unknownMix = listOf(
            makeTrack("u1", artist = "Unknown Artist"),
            makeTrack("u2", artist = "<unknown>"),
            makeTrack("u3", artist = ""),
            makeTrack("a1", artist = "Artist A"),
            makeTrack("a2", artist = "Artist A"),
            makeTrack("b1", artist = "Artist B")
        )
        val spaced = SmartQueueEngine.trueShuffle(unknownMix, startWith = unknownMix[3], random = Random(9))
        assertEquals(unknownMix.size, spaced.size)
        // Artist A shouldn't repeat back-to-back because Unknown Artist doesn't steal cooldown slots
        for (i in 1 until spaced.size) {
            val cur = spaced[i].artist
            val prev = spaced[i - 1].artist
            if (!SmartQueueEngine.isUnknownArtist(cur) && !SmartQueueEngine.isUnknownArtist(prev)) {
                assertNotEquals("Named artist should stay spaced: $cur", cur, prev)
            }
        }
    }

    @Test
    fun singleQueueOrderConsistencyForPlayingUpNextAndPlayNext() {
        val tracks = (1..8).map { makeTrack("t$it", artist = "Artist $it") }
        val lastPlayed = mapOf(tracks[0].uri to 9_000L, tracks[1].uri to 8_000L)
        val coord = PlaybackQueueCoordinator(
            random = Random(123),
            useTrueShuffleProvider = { true },
            lastPlayedMsProvider = { lastPlayed[it.uri] ?: 0L }
        )

        coord.setQueue(tracks, startIndex = 0, shuffle = true, repeat = RepeatMode.ALL)
        val upNextBeforeInsert = coord.activeQueue.map { it.uri }
        assertEquals(tracks.size, upNextBeforeInsert.size)
        assertEquals(tracks[0].uri, coord.currentTrack?.uri)

        val playNextSong = makeTrack("play_next", title = "Priority Next", artist = "Z")
        coord.enqueueNext(playNextSong)

        // Playing order, Up Next display order, and natural advance all agree on activeQueue[currentIndex + 1]
        assertEquals(playNextSong.uri, coord.activeQueue[coord.currentIndex + 1].uri)
        val naturalNextIdx = coord.resolveNaturalEndIndex(sleepEndOfTrack = false)!!
        assertEquals(playNextSong.uri, coord.activeQueue[naturalNextIdx].uri)

        // Turning shuffle off preserves injected track inside restored original order
        coord.setShuffleEnabled(false)
        assertTrue(coord.activeQueue.any { it.uri == playNextSong.uri })
    }

    @Test
    fun trueShuffleFiveThousandTracksStaysFast() {
        val tracks = (1..5000).map { i ->
            val artist = if (i % 10 == 0) "Unknown Artist" else "Artist ${i % 120}"
            makeTrack("lib_$i", artist = artist)
        }
        val t0 = System.nanoTime()
        val shuffled = SmartQueueEngine.trueShuffle(
            tracks = tracks,
            startWith = tracks.first(),
            artistCooldown = 2,
            lastPlayedMsFor = { if (it.id.hashCode() % 3 == 0) 0L else 1000L },
            random = Random(7)
        )
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L

        assertEquals(5000, shuffled.size)
        assertEquals(5000, shuffled.map { it.uri }.toSet().size)
        assertTrue("Expected 5000-track trueShuffle < 1000ms, took ${elapsedMs}ms", elapsedMs < 1000L)
    }

    @Test
    fun smartRadioUsesWeightedRandomWithFixedSeedVarietyAndDemotesSkippedSongs() {
        val seed = makeTrack("seed", artist = "Seed Artist", album = "Same Album")
        val topPool = (1..8).map { i ->
            makeTrack("top_$i", artist = "Artist $i", album = "Same Album")
        }
        val skipped = makeTrack("bad", artist = "Bad Artist")

        val stats = buildMap {
            topPool.forEach { t ->
                put(t.id, TrackListenStats(t.id, playCount = 5, completions = 4, earlySkips = 0, totalScore = 5f))
            }
            put("bad", TrackListenStats("bad", playCount = 6, completions = 0, earlySkips = 5, totalScore = -5f))
        }
        val moods = (listOf(seed, skipped) + topPool).associate { it.id to SmartMoodCategory.CHILL }
        val pool = listOf(seed, skipped) + topPool

        val runSeed42A = SmartQueueEngine.buildVibeRadioQueue(
            seed = seed,
            pool = pool,
            vibeEdges = emptyMap(),
            moodByHash = moods,
            profiles = emptyMap(),
            hashFor = { it.id },
            statsByHash = stats,
            random = Random(42)
        )
        val runSeed42B = SmartQueueEngine.buildVibeRadioQueue(
            seed = seed,
            pool = pool,
            vibeEdges = emptyMap(),
            moodByHash = moods,
            profiles = emptyMap(),
            hashFor = { it.id },
            statsByHash = stats,
            random = Random(42)
        )
        assertEquals(
            "Fixed random seed must reproduce exact radio queue",
            runSeed42A.map { it.id },
            runSeed42B.map { it.id }
        )
        assertEquals("bad", runSeed42A.last().id)

        val distinctOrders = (1..10).map { s ->
            SmartQueueEngine.buildVibeRadioQueue(
                seed = seed,
                pool = pool,
                vibeEdges = emptyMap(),
                moodByHash = moods,
                profiles = emptyMap(),
                hashFor = { it.id },
                statsByHash = stats,
                random = Random(s)
            ).drop(1).dropLast(1).map { it.id }
        }.toSet()
        assertTrue("Different seeds should produce varied radio queues", distinctOrders.size >= 3)
    }

    @Test
    fun fuzzySearchMatchesJuceWrldEnforcesWordLengthBudgetsAndSwapsCostOne() {
        assertTrue(FuzzySearch.isMatch("juce wrld", "Juice WRLD"))
        assertTrue(FuzzySearch.score("juce wrld", "Juice WRLD") > 0)

        // Adjacent transposition costs 1 edit (Damerau-Levenshtein)
        assertEquals(1, FuzzySearch.damerauLevenshteinBounded("wrdl", "wrld", 2))
        assertEquals(1, FuzzySearch.damerauLevenshteinBounded("mcihael", "michael", 2))
        assertTrue(FuzzySearch.isMatch("mcihael", "Michael Jackson"))

        // 1-3 chars -> 0 typos allowed
        assertFalse(FuzzySearch.isMatch("abc", "abd"))
        assertFalse(FuzzySearch.isMatch("cat", "car"))
        assertTrue(FuzzySearch.isMatch("cat", "Catamaran")) // exact prefix still matches!

        // 4-7 chars -> 1 typo allowed, 2 typos rejected
        assertTrue(FuzzySearch.isMatch("banxna", "Banana"))
        assertFalse(FuzzySearch.isMatch("bxnxna", "Banana"))

        // 8+ chars -> 2 typos allowed, 3 typos rejected
        assertTrue(FuzzySearch.isMatch("elctronc", "Electronic")) // 2 deletions in 8-char query -> allowed
        assertFalse(FuzzySearch.isMatch("xlctronz", "Electronic")) // length 8, distance 3 -> rejected

        // Exact & prefix outrank substring & typos
        val exact = FuzzySearch.score("juice", "Juice")
        val prefix = FuzzySearch.score("jui", "Juice")
        val wordBoundary = FuzzySearch.score("wrld", "Juice WRLD")
        val substring = FuzzySearch.score("uic", "Juice")
        val typo = FuzzySearch.score("juce", "Juice")
        assertTrue(exact > prefix)
        assertTrue(prefix > wordBoundary)
        assertTrue(wordBoundary > substring)
        assertTrue(substring > typo)
        assertTrue(typo > 0)
    }

    @Test
    fun fuzzySearchHandlesAllScriptsPreservesCombiningMarksAndRunsFastOverFiveThousandSongs() {
        // Devanagari combining marks must stay distinct (दिन != दान)
        assertEquals(0, FuzzySearch.score("दिन", "दान"))
        assertTrue(FuzzySearch.score("दिन", "दिन") > 0)

        // Cyrillic + transposition + CJK + Latin accent folding
        assertTrue(FuzzySearch.isMatch("привте", "Привет мир"))
        assertTrue(FuzzySearch.isMatch("夜に", "夜に駆ける"))
        assertTrue(FuzzySearch.isMatch("beyonce", "Beyoncé"))

        val library = (1..5000).map { i ->
            if (i == 4200) makeTrack("target", title = "Lucid Dreams", artist = "Juice WRLD")
            else makeTrack("s$i", title = "Midnight Runner $i", artist = "Neon Artist ${i % 90}")
        }

        val t0 = System.nanoTime()
        val hits = library.filter {
            FuzzySearch.score("juce wrld", it.title) > 0 ||
                FuzzySearch.score("juce wrld", it.artist) > 0
        }
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L

        assertEquals(1, hits.size)
        assertEquals("target", hits.first().id)
        assertTrue("Expected 5000-track fuzzy search < 500ms, took ${elapsedMs}ms", elapsedMs < 500L)
    }
}
