package com.example

import com.example.data.model.Track
import com.example.intelligence.SmartStatsCodec
import com.example.intelligence.SmartStatsEngine
import com.example.intelligence.SmartStatsSnapshot
import com.example.intelligence.TrackListenStats
import com.example.playback.TempoPlaybackService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Round4FixesTest {

    private fun track(id: String, title: String = "Track $id", artist: String = "Artist"): Track = Track(
        id = id,
        uri = "content://media/external/audio/media/$id",
        title = title,
        artist = artist,
        album = "Album",
        durationMs = 200_000L,
        dateAdded = 1_000L
    )

    @Test
    fun listenOutcome_thresholds_at10_50_90_percent() {
        val h10 = "hash_10"
        val h50 = "hash_50"
        val h90 = "hash_90"
        var snap = SmartStatsSnapshot()

        // Picking another song at 10%: early skip, NOT a play, NOT recently heard
        snap = SmartStatsEngine.recordListenOutcome(snap, h10, listenRatio = 0.10f, nowMs = 1_000L, manualOutroSkip = true)
        val s10 = snap.statsByHash[h10]!!
        assertEquals(0, s10.playCount)
        assertEquals(1, s10.earlySkips)
        assertEquals(0L, s10.lastHeardMs)

        // Picking another song at 50%: counts as a play AND recently heard
        snap = SmartStatsEngine.recordListenOutcome(snap, h50, listenRatio = 0.50f, nowMs = 2_000L, manualOutroSkip = true)
        val s50 = snap.statsByHash[h50]!!
        assertEquals(1, s50.playCount)
        assertEquals(0, s50.earlySkips)
        assertEquals(2_000L, s50.lastHeardMs)

        // Picking another song at 90%: counts as a play, outro skip (not penalized), AND recently heard
        snap = SmartStatsEngine.recordListenOutcome(snap, h90, listenRatio = 0.90f, nowMs = 3_000L, manualOutroSkip = true)
        val s90 = snap.statsByHash[h90]!!
        assertEquals(1, s90.playCount)
        assertEquals(1, s90.outroSkips)
        assertEquals(0, s90.earlySkips)
        assertEquals(3_000L, s90.lastHeardMs)
    }

    @Test
    fun mostPlayedList_excludes4Plays_includes5Plays_capsAt50() {
        val tracks = (1..60).map { track(it.toString(), "Song $it") }
        val statsMap = mutableMapOf<String, TrackListenStats>()
        // Song 1 has 4 plays -> MUST be excluded
        statsMap["1"] = TrackListenStats(contentHash = "1", playCount = 4, lastPlayedMs = 100L, lastHeardMs = 100L)
        // Songs 2..60 have 5..63 plays -> included, top 50 returned descending
        for (i in 2..60) {
            statsMap[i.toString()] = TrackListenStats(
                contentHash = i.toString(),
                playCount = i + 3,
                lastPlayedMs = i * 100L,
                lastHeardMs = i * 100L
            )
        }
        val snap = SmartStatsSnapshot(statsByHash = statsMap)
        val result = SmartStatsEngine.mostPlayedList(tracks, snap, { it.id }, minPlayCount = 5, limit = 50)

        assertEquals(50, result.size)
        assertTrue(result.none { it.first.id == "1" })
        assertEquals("60", result.first().first.id)
        assertEquals(63, result.first().second.playCount)
        assertEquals("11", result.last().first.id)
        assertEquals(14, result.last().second.playCount)

        // Exact boundary check: 4 excluded, 5 included
        val boundaryTracks = listOf(track("four"), track("five"))
        val boundarySnap = SmartStatsSnapshot(
            statsByHash = mapOf(
                "four" to TrackListenStats("four", playCount = 4, lastHeardMs = 10L),
                "five" to TrackListenStats("five", playCount = 5, lastHeardMs = 20L)
            )
        )
        val boundaryResult = SmartStatsEngine.mostPlayedList(boundaryTracks, boundarySnap, { it.id })
        assertEquals(listOf("five"), boundaryResult.map { it.first.id })
    }

    @Test
    fun recentlyPlayedList_enforces15Percent_newestFirst_dedups_capsAt100() {
        val tEarly = track("early")
        val tAt15 = track("at15")
        val tMid = track("mid")
        val tDupA = track("dupA", title = "Dup")
        val tDupB = track("dupB", title = "Dup")
        val hashOf = { t: Track -> if (t.id.startsWith("dup")) "dup_hash" else t.id }

        var snap = SmartStatsSnapshot()
        snap = SmartStatsEngine.recordListenOutcome(snap, "early", 0.14f, nowMs = 5_000L)
        snap = SmartStatsEngine.recordListenOutcome(snap, "at15", 0.15f, nowMs = 2_000L)
        snap = SmartStatsEngine.recordListenOutcome(snap, "mid", 0.35f, nowMs = 3_000L)
        snap = SmartStatsEngine.recordListenOutcome(snap, "dup_hash", 0.60f, nowMs = 4_000L)

        val recent = SmartStatsEngine.recentlyPlayedList(
            tracks = listOf(tEarly, tAt15, tMid, tDupA, tDupB),
            snapshot = snap,
            hashFor = hashOf,
            limit = 100
        )
        assertEquals(listOf("dup_hash", "mid", "at15"), recent.map(hashOf))

        // Cap at 100
        val manyTracks = (1..120).map { track(it.toString()) }
        val manyStats = (1..120).associate { i ->
            i.toString() to TrackListenStats(
                contentHash = i.toString(),
                lastPlayedMs = i * 1000L,
                lastHeardMs = i * 1000L
            )
        }
        val capped = SmartStatsEngine.recentlyPlayedList(
            tracks = manyTracks,
            snapshot = SmartStatsSnapshot(statsByHash = manyStats),
            hashFor = { it.id },
            limit = 100
        )
        assertEquals(100, capped.size)
        assertEquals("120", capped.first().id)
        assertEquals("21", capped.last().id)
    }

    @Test
    fun legacyStatsJson_preservesPlayCountsWithoutLastHeardMs() {
        val legacyJson = """
            {
              "statsByHash": {
                "legacy_hash": {
                  "contentHash": "legacy_hash",
                  "playCount": 12,
                  "earlySkips": 1,
                  "completions": 10,
                  "outroSkips": 1,
                  "totalScore": 18.5,
                  "lastPlayedMs": 99999,
                  "firstSeenMs": 10000
                }
              },
              "vibeEdges": {},
              "analysisByHash": {},
              "uriMappings": {}
            }
        """.trimIndent()
        val decoded = SmartStatsCodec.decode(legacyJson)
        val entry = decoded.statsByHash["legacy_hash"]!!
        assertEquals(12, entry.playCount)
        assertEquals(0L, entry.lastHeardMs)

        val tracks = listOf(track("legacy_hash"))
        val mp = SmartStatsEngine.mostPlayedList(tracks, decoded, { it.id })
        assertEquals(1, mp.size)
        assertEquals(12, mp.first().second.playCount)

        val rec = SmartStatsEngine.recentlyPlayedList(tracks, decoded, { it.id })
        assertEquals(listOf("legacy_hash"), rec.map { it.id })
    }

    @Test
    fun queueArtworkUri_prefersFetchedThenAlbumThenDefault() {
        assertEquals(
            "content://com.example.fileprovider/artwork_cache/fetched_1.img",
            TempoPlaybackService.resolveQueueArtworkUri(
                fetchedArtworkUri = "content://com.example.fileprovider/artwork_cache/fetched_1.img",
                albumArtUri = "file:///files/artwork/art_1.jpg",
                defaultArtworkUri = "content://com.example.fileprovider/artwork_cache/default_artwork.png"
            )
        )
        assertEquals(
            "file:///files/artwork/art_1.jpg",
            TempoPlaybackService.resolveQueueArtworkUri(
                fetchedArtworkUri = null,
                albumArtUri = "file:///files/artwork/art_1.jpg",
                defaultArtworkUri = "content://com.example.fileprovider/artwork_cache/default_artwork.png"
            )
        )
        assertEquals(
            "content://com.example.fileprovider/artwork_cache/default_artwork.png",
            TempoPlaybackService.resolveQueueArtworkUri(
                fetchedArtworkUri = null,
                albumArtUri = null,
                defaultArtworkUri = "content://com.example.fileprovider/artwork_cache/default_artwork.png"
            )
        )
    }
}
