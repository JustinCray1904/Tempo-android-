package com.example

import android.app.Application
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.data.artwork.CoverArtFetchResult
import com.example.data.artwork.CoverArtFetcher
import com.example.data.artwork.YouTubeCovers
import com.example.data.cache.TempoAssetCache
import com.example.data.lyrics.LyricsFetchResult
import com.example.data.lyrics.LyricsRepository
import com.example.data.matching.DisplayNames
import com.example.data.matching.LocalTagInfo
import com.example.data.matching.SongCandidate
import com.example.data.matching.SongHttpBytesResponse
import com.example.data.matching.SongHttpClient
import com.example.data.matching.SongHttpResponse
import com.example.data.matching.SongMatcher
import com.example.data.matching.SongQuery
import com.example.data.matching.SongResolver
import com.example.data.matching.SongText
import com.example.data.matching.TextMatch
import com.example.data.model.Track
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Phase5MatchingTest {

    private class FakeHttpClient(
        private val textHandler: (String) -> SongHttpResponse = { SongHttpResponse(404, null) },
        private val bytesHandler: (String) -> SongHttpBytesResponse = { SongHttpBytesResponse(404, null) }
    ) : SongHttpClient {
        val requestedUrls = mutableListOf<String>()

        override suspend fun getText(url: String, headers: Map<String, String>): SongHttpResponse {
            requestedUrls.add(url)
            return textHandler(url)
        }

        override suspend fun getBytes(
            url: String,
            maxBytes: Int,
            headers: Map<String, String>
        ): SongHttpBytesResponse {
            requestedUrls.add(url)
            return bytesHandler(url)
        }
    }

    private fun bestMatch(
        artist: String,
        title: String,
        seconds: Double,
        raw: String,
        vararg entries: SongCandidate
    ): String? {
        val q = SongQuery(artist, title, seconds, raw)
        var best: SongCandidate? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (e in entries) {
            val s = SongMatcher.tryScore(q, e)
            if (s != null && s > bestScore) {
                best = e
                bestScore = s
            }
        }
        return best?.let { "${it.title} / ${it.artist}" }
    }

    private fun cand(
        title: String,
        artist: String,
        seconds: Double,
        rank: Int = 0,
        album: String = "x"
    ) = SongCandidate(title, artist, album, seconds, null, rank)

    // ---- DisplayNamesTests ----

    @Test
    fun displayNames_tidyRemovesSiteNamesAndQualityTags() {
        val cases = listOf(
            "yt1z.net - Polo G - Flex (Official Audio) ft. Juice WRLD (320 KBps)" to "Polo G - Flex ft. Juice WRLD",
            "y2mate.com - Ouse  Her Little Dance w Svar" to "Ouse Her Little Dance w Svar",
            "Nemzzz - 4AM | Lyrics [CwfqtPzTzsA]" to "Nemzzz - 4AM",
            "AnDee - Come &amp; Go (Lyrics)" to "AnDee - Come & Go",
            "Juice WRLD - Lose Myself [prod. Bisenas]" to "Juice WRLD - Lose Myself",
            "Artist - Title 320kbps" to "Artist - Title"
        )
        for ((raw, expected) in cases) {
            assertEquals("Failed for: $raw", expected, DisplayNames.tidy(raw))
        }
    }

    @Test
    fun displayNames_tidyRemovesNoiseNotInBrackets() {
        val cases = listOf(
            "Polo G - Flex Official Music Video" to "Polo G - Flex",
            "Polo G - Flex - Official Audio" to "Polo G - Flex",
            "Polo G - Flex (Visualizer)" to "Polo G - Flex",
            "Polo G - Flex Visualizer" to "Polo G - Flex",
            "Polo G - Flex Lyric Video" to "Polo G - Flex",
            "Polo G - Flex | HD" to "Polo G - Flex",
            "Polo G - Flex Audio" to "Polo G - Flex",
            "Polo G - Flex - Audio" to "Polo G - Flex",
            "Polo G - Flex Official Music Video HD" to "Polo G - Flex",
            "Polo G - Flex (Official Video) #shorts" to "Polo G - Flex",
            "Davido - Unavailable (Visualizer) ft. Musa Keys" to "Davido - Unavailable ft. Musa Keys"
        )
        for ((raw, expected) in cases) {
            assertEquals("Failed for: $raw", expected, DisplayNames.tidy(raw))
        }
    }

    @Test
    fun displayNames_keepsRealTitlesAndNeverReturnsNothing() {
        val unchanged = listOf(
            "India.Arie - Video",
            "Lana Del Rey - Video Games",
            "Artist - #1 Crush",
            "Taylor Swift - Love Story (Taylor's Version)",
            "Zenitsu Uk Drill Kaigaku Diss (Demon Slayer Rap)",
            "Dr. Dre - Still DRE",
            "Plain Title",
            "(Official Audio)",
            ""
        )
        for (name in unchanged) {
            assertEquals(name, DisplayNames.tidy(name))
        }
        assertTrue(DisplayNames.cleanFileName("yt1z.net - Polo G - Flex (320 KBps).mp3").endsWith(".mp3"))
    }

    // ---- TextMatchTests ----

    @Test
    fun textMatch_sameTitleAndSameArtist() {
        assertTrue(TextMatch.sameTitle("Flex", "Flex (Official Audio)"))
        assertTrue(TextMatch.sameTitle("Flex", "flex"))
        assertTrue(TextMatch.sameTitle("Flex ft. Juice WRLD", "Flex"))
        assertTrue(TextMatch.sameTitle("Don't Stop", "Dont Stop"))
        assertTrue(TextMatch.sameTitle("Lose Myself", "Lose Myself [prod. Bisenas]"))

        assertFalse(TextMatch.sameTitle("Flex", "Flexible"))
        assertFalse(TextMatch.sameTitle("Stay", "Stay With Me"))
        assertFalse(TextMatch.sameTitle("Ashes", "Burning Memories"))
        assertFalse(TextMatch.sameTitle("", "Flex"))

        assertTrue(TextMatch.sameTitle("Lucid Dreams", "Lucid Dreamz"))
        assertFalse(TextMatch.sameTitle("Hide", "Hive"))

        assertTrue(TextMatch.sameArtist("Juice WRLD", "Juice WRLD & Young Thug"))
        assertTrue(TextMatch.sameArtist("Polo G", "Polo G ft. Juice WRLD"))
        assertTrue(TextMatch.sameArtist("juicewrld", "Juice WRLD"))
        assertTrue(TextMatch.sameArtist("", "Anyone"))
        assertFalse(TextMatch.sameArtist("Juice WRLD", "Trippie Redd"))
        assertFalse(TextMatch.sameArtist("Juice WRLD", ""))

        assertEquals("Flex", TextMatch.stripFeature("Flex ft. Juice WRLD"))
        assertEquals("Flex", TextMatch.stripFeature("Flex (feat. Juice WRLD)"))
        assertEquals("Flex", TextMatch.stripFeature("Flex featuring Juice WRLD"))
        assertEquals("Soft Landing", TextMatch.stripFeature("Soft Landing"))

        assertEquals(1.0, TextMatch.similarity("abc", "abc"), 1e-6)
        assertTrue(TextMatch.similarity("abcdef", "uvwxyz") < 0.2)
    }

    // ---- Multi-script combining marks rule ----

    @Test
    fun multiScript_preservesCombiningMarksAndRejectsEmptyTokens() {
        assertEquals(listOf("दिन", "दान"), SongText.tokens("दिन दान"))
        assertFalse("दिन and दान must NOT match", TextMatch.sameTitle("दिन", "दान"))
        assertFalse(
            "Devanagari दिन candidate must NOT match दान query",
            bestMatch("", "दान", 180.0, "दान", cand("दिन", "Artist", 180.0)) != null
        )
        assertEquals(
            "दिन / Artist",
            bestMatch("Artist", "दिन", 180.0, "Artist - दिन", cand("दिन", "Artist", 180.0))
        )
        assertEquals(listOf("привет", "мир"), SongText.tokens("Привет Мир"))
        assertEquals(listOf("夜に駆ける"), SongText.tokens("夜に駆ける"))
        assertEquals(listOf("beyonce", "halo"), SongText.tokens("The Beyoncé - Halo"))
        assertEquals(listOf("taylors", "version"), SongText.tokens("Taylor's Version"))

        // Empty / punctuation-only tokens must reject candidate
        assertNull(bestMatch("", "---", 180.0, "---", cand("Flex", "Polo G", 180.0)))
        assertNull(bestMatch("Polo G", "Flex", 180.0, "Polo G - Flex", cand("...", "Polo G", 180.0)))
    }

    // ---- SongMatchTests + SongTextTests ----

    @Test
    fun songMatch_exactPortedCases() {
        assertEquals(
            "Flex (feat. Juice WRLD) / Polo G",
            bestMatch(
                "Polo G", "Flex", 160.0,
                "yt1z.net - Polo G - Flex (Official Audio) ft. Juice WRLD (320 KBps)",
                cand("Flex (feat. Juice WRLD)", "Polo G", 164.0),
                cand("Flex", "Other Guy", 160.0, 1),
                cand("Flex (Karaoke Version)", "Karaoke Hits", 160.0, 2)
            )
        )
        assertEquals(
            "Love Story / Taylor Swift",
            bestMatch(
                "Taylor Swift", "Love Story", 235.0, "Taylor Swift - Love Story",
                cand("Love", "Taylor Swift", 200.0),
                cand("Love Story", "Taylor Swift", 235.0, 1)
            )
        )
        assertEquals(
            "Love Story (Taylor's Version) / Taylor Swift",
            bestMatch(
                "Taylor Swift", "Love Story (Taylor's Version)", 235.0,
                "Taylor Swift - Love Story (Taylor's Version)",
                cand("Love Story (Taylor's Version)", "Taylor Swift", 235.0)
            )
        )
        assertNull(bestMatch("Drake", "Flex", 160.0, "Drake - Flex", cand("Flex", "Polo G", 160.0)))
        assertNull(bestMatch("Drake", "Intro", 120.0, "Drake - Intro", cand("Intro", "The xx", 120.0)))
        assertEquals(
            "Last Last / Burna Boy",
            bestMatch(
                "", "Last Last", 172.0, "Last Last",
                cand("Last Last", "Burna Boy", 173.0),
                cand("Last Last", "Cover Band", 300.0, 1)
            )
        )
        assertNull(bestMatch("", "Flex", 160.0, "Flex", cand("Flex", "Polo G", 250.0)))
        assertEquals("Flex / Polo G", bestMatch("Flex", "Polo G", 160.0, "Flex - Polo G", cand("Flex", "Polo G", 160.0)))
        assertEquals("Halo / Beyoncé", bestMatch("Beyonce", "Halo", 261.0, "Beyonce - Halo", cand("Halo", "Beyoncé", 261.0)))
        assertEquals("Lucid Dreams / Juice WRLD", bestMatch("Juice WRLD", "Lucid Dreamz", 239.0, "Juice WRLD - Lucid Dreamz", cand("Lucid Dreams", "Juice WRLD", 239.0)))
        assertEquals("Jumpman / Drake & Future", bestMatch("Drake", "Jumpman", 205.0, "Drake - Jumpman", cand("Jumpman", "Drake & Future", 205.0)))
        assertEquals("Essence (feat. Tems) / Wizkid", bestMatch("Wizkid", "Essence", 248.0, "Wizkid - Essence ft. Tems", cand("Essence (feat. Tems)", "Wizkid", 248.0)))
        assertNull(bestMatch("Polo G", "Flex", 160.0, "Polo G - Flex", cand("Flex (Karaoke Version)", "Polo G", 160.0)))
        assertEquals("Flex (Remix) / Polo G", bestMatch("Polo G", "Flex (Remix)", 160.0, "Polo G - Flex (Remix)", cand("Flex (Remix)", "Polo G", 160.0)))
    }

    @Test
    fun songText_localAndVariants() {
        val (a1, t1) = SongText.local(
            "C:\\music\\yt1z.net - Polo G - Flex (Official Audio) ft. Juice WRLD (320 KBps).mp3",
            LocalTagInfo()
        )
        assertEquals("Polo G", a1)
        assertEquals("Flex", t1)

        val (a2, t2) = SongText.local("C:\\music\\x.mp3", LocalTagInfo("Polo G - Flex Official Music Video", "Polo G"))
        assertEquals("Polo G", a2)
        assertEquals("Flex", t2)

        val (a3, t3) = SongText.local("C:\\music\\03 - Flex.mp3", LocalTagInfo("", "Polo G - Topic"))
        assertEquals("Polo G", a3)
        assertEquals("Flex", t3)

        assertEquals("", SongText.cleanArtist("Unknown Artist"))
        assertEquals("", SongText.cleanArtist("<unknown>"))
        assertEquals("", SongText.cleanArtist("Various Artists"))

        val gfTags = LocalTagInfo(durationSeconds = 204.0)
        val (gfArtist, gfTitle) = SongText.local("C:\\Music\\Juice WRLD - Girlfriend.mp3", gfTags)
        val gfVariants = SongResolver.variants("C:\\Music\\Juice WRLD - Girlfriend.mp3", gfTags, gfArtist, gfTitle)
        assertEquals("Juice WRLD", gfArtist)
        assertTrue(gfVariants.isNotEmpty())
        assertTrue(gfVariants.all { it.first == "Juice WRLD" })

        val uploaderTags = LocalTagInfo("Flex", "Some Uploader", "", 160.0)
        val uploaderVariants = SongResolver.variants("C:\\Music\\Flex.mp3", uploaderTags, "Some Uploader", "Flex")
        assertTrue(uploaderVariants.any { it.first.isEmpty() })
    }

    // ---- SongResolver offline fixture tests ----

    @Test
    fun songResolver_deezerErrorSkipped_coverPlaceholderIgnored_andItunesCooldown() = runTest {
        var nowMs = 1_000L
        val fake = FakeHttpClient(
            textHandler = { url ->
                when {
                    url.contains("api.deezer.com") -> SongHttpResponse(
                        200,
                        """{"error":{"type":"Exception","message":"Quota limit exceeded"}}"""
                    )
                    url.contains("itunes.apple.com") -> SongHttpResponse(429, null)
                    else -> SongHttpResponse(404, null)
                }
            }
        )
        val resolver = SongResolver(fake, clockMs = { nowMs })
        val id = resolver.resolve("/music/Polo G - Flex.mp3", LocalTagInfo("Flex", "Polo G", "", 160.0))
        assertFalse(id.verified)
        assertFalse("Error quota + 429 must NOT count as answered", id.answered)
        assertFalse("429 should trigger 60s iTunes cooldown", resolver.isItunesAvailable)

        nowMs += 60_001L
        assertTrue("iTunes should be available after 60s cooldown", resolver.isItunesAvailable)

        val (dzItems, dzOk) = SongResolver.parseDeezerResponse(
            """{"data":[{"title":"Flex","duration":160,"artist":{"name":"Polo G"},"album":{"title":"THE GOAT","cover_big":"https://cdn/cover//1000x1000.jpg"}}]}"""
        )
        assertTrue(dzOk)
        assertEquals(1, dzItems.size)
        assertNull("Deezer /cover// placeholder must be ignored", dzItems[0].cover)

        val (itItems, itOk) = SongResolver.parseItunesResponse(
            """{"results":[{"trackName":"Flex","artistName":"Polo G","collectionName":"THE GOAT","trackTimeMillis":160000,"artworkUrl100":"https://is1.mzstatic.com/100x100bb.jpg"}]}"""
        )
        assertTrue(itOk)
        assertEquals("https://is1.mzstatic.com/600x600bb.jpg", itItems[0].cover)
    }

    // ---- OnlineLyrics exact PC rules & 429 backoff ----

    @Test
    fun lyricsPick_enforcesLimitsLastStampAndApproximateFlag() {
        val syncedClose = LyricsRepository.Hit("Flex", "Polo G", 160.0, "[00:10.00] Line\n[02:35.00] End", "", false)
        val plainCloser = LyricsRepository.Hit("Flex", "Polo G", 159.0, "", "Plain", false)
        val pickedSynced = LyricsRepository.pickBestHit(listOf(plainCloser, syncedClose), listOf("Flex"), listOf("Polo G"), 160.0)
        assertNotNull(pickedSynced)
        assertTrue("Synced (+0) beats plain (+2.5) within 1s", pickedSynced!!.hit.synced.isNotEmpty())
        assertFalse(pickedSynced.approximate)

        // > 6s gap flags approximate (for titles > 4 chars; <= 4 chars have an 8s max limit!)
        val syncedGap9 = LyricsRepository.Hit("Horizon", "Polo G", 169.0, "[00:10.00] Line", "", false)
        val approx = LyricsRepository.pickBestHit(listOf(syncedGap9), listOf("Horizon"), listOf("Polo G"), 160.0)
        assertNotNull(approx)
        assertTrue("9s gap must be flagged approximate", approx!!.approximate)

        // Short title (<= 4 chars like "Flex") rejects > 8s diff
        val flexGap9 = LyricsRepository.Hit("Flex", "Polo G", 169.0, "[00:10.00] Line", "", false)
        assertNull(LyricsRepository.pickBestHit(listOf(flexGap9), listOf("Flex"), listOf("Polo G"), 160.0))

        // Short title (<=4 chars) rejects > 8s diff
        val shortTooFar = LyricsRepository.Hit("Ye", "Artist", 170.0, "[00:10.00] Line", "", false)
        assertNull(LyricsRepository.pickBestHit(listOf(shortTooFar), listOf("Ye"), listOf("Artist"), 160.0))

        // Unknown artist rejects > 5s diff
        val noArtistTooFar = LyricsRepository.Hit("Horizon", "Someone", 168.0, "[00:10.00] Line", "", false)
        assertNull(LyricsRepository.pickBestHit(listOf(noArtistTooFar), listOf("Horizon"), listOf(""), 160.0))

        // Last timestamp > end + 10s rejected
        val pastEnd = LyricsRepository.Hit("Horizon", "Artist", 160.0, "[02:55.00] Way past end", "", false)
        assertNull(LyricsRepository.pickBestHit(listOf(pastEnd), listOf("Horizon"), listOf("Artist"), 160.0))

        // Wrong artist rejected even with exact duration
        val wrongArtist = LyricsRepository.Hit("Horizon", "Other Guy", 160.0, "[00:10.00] Line", "", false)
        assertNull(LyricsRepository.pickBestHit(listOf(wrongArtist), listOf("Horizon"), listOf("Real Artist"), 160.0))

        // Instrumental skipped
        val instrumental = LyricsRepository.Hit("Horizon", "Artist", 160.0, "[00:10.00] Line", "", true)
        assertNull(LyricsRepository.pickBestHit(listOf(instrumental), listOf("Horizon"), listOf("Artist"), 160.0))
    }

    @Test
    fun lyricsRepository_retries429WithBackoffAndReturnsRateLimited() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val cache = TempoAssetCache(app)
        val delays = mutableListOf<Long>()
        val fake = FakeHttpClient(
            textHandler = { url ->
                if (url.contains("lrclib.net")) SongHttpResponse(429, null, retryAfterSeconds = 5.0)
                else SongHttpResponse(404, null)
            }
        )
        val repo = LyricsRepository(
            context = app,
            assetCache = cache,
            httpClient = fake,
            songResolver = SongResolver(fake),
            isOnlineCheck = { true },
            clockMs = { 10_000L },
            delayFn = { delays.add(it) }
        )
        val track = Track(
            id = "track_1",
            uri = "/music/Polo G - Flex.mp3",
            title = "Flex",
            artist = "Polo G",
            album = "THE GOAT",
            durationMs = 160_000L,
            albumArtUri = null,
            folderName = "Music",
            dateAdded = 0L,
            sizeBytes = 1000L
        )
        val result = repo.getLyricsResult(track, contentHash = "p5_429_test", allowNetwork = true)
        assertTrue("Expected RateLimited after 3 retries, got $result", result is LyricsFetchResult.RateLimited)
        assertEquals(3, delays.count { it == 5_000L })
    }

    // ---- YouTubeCovers offline HTML fixture & black-bar crop ----

    @Test
    fun youTubeCovers_idFromFile_htmlParser_andBlackBarSquareCrop() {
        assertEquals("dQw4w9WgXcQ", YouTubeCovers.idFromFile("/music/Never Gonna Give You Up [dQw4w9WgXcQ].mp3"))
        assertEquals("abcDEF123_-", YouTubeCovers.idFromFile("/music/song.mp3", "https://youtu.be/abcDEF123_-"))
        assertNull(YouTubeCovers.idFromFile("/music/Regular Song.mp3"))

        val fixtureHtml = """
            {"videoRenderer":{"videoId":"badJunk0001","title":{"runs":[{"text":"Polo G - Flex (Karaoke Version)"}]},"lengthText":{"simpleText":"2:40"}}}
            {"videoRenderer":{"videoId":"badLen00002","title":{"runs":[{"text":"Polo G - Flex (Official Audio)"}]},"lengthText":{"simpleText":"3:20"}}}
            {"videoRenderer":{"videoId":"goodId00003","title":{"runs":[{"text":"Polo G - Flex (Official Audio)"}]},"lengthText":{"simpleText":"2:42"}}}
            {"videoRenderer":{"videoId":"badWords004","title":{"runs":[{"text":"Polo G - Something Else"}]},"lengthText":{"simpleText":"2:40"}}}
        """.trimIndent()
        assertEquals("goodId00003", YouTubeCovers.parseSearchHtml(fixtureHtml, "Polo G", "Flex", 160.0))

        // Black-bar Topic cover: 320x180 with centered 160x160 bright artwork
        val w = 320
        val h = 180
        val pixels = IntArray(w * h) { Color.BLACK }
        for (y in 10 until 170) {
            for (x in 80 until 240) {
                pixels[y * w + x] = Color.rgb(220, 120, 80)
            }
        }
        val bounds = YouTubeCovers.detectArtworkBounds(w, h, pixels)
        assertNotNull("Should detect Topic square inside black bars", bounds)
        assertTrue(bounds!!.x in 80..85 && bounds.width in 150..162)

        // Ordinary 4:3 letterboxed frame (no inner square bars) -> 16:9 picture height
        val rect43 = YouTubeCovers.computeSquareCropRect(480, 360, null)
        assertEquals(270, rect43.width)
        assertEquals(270, rect43.height)
    }

    // ---- CoverArtFetcher + YouTube fallback gating + cache rules ----

    @Test
    fun coverArtFetcher_youtubeOffMakesZeroRequests_andOnIsLastResortAndHandlesFailures() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        var nowMs = 100_000L
        val cache = TempoAssetCache(app, clockMs = { nowMs })
        val fakeBytes = ByteArray(4000) { 0x42 }
        val tinyPlaceholder = ByteArray(1000) { 0x11 }
        var youtubeShouldFail = false

        val fake = FakeHttpClient(
            textHandler = { url ->
                when {
                    url.contains("youtube.com") -> {
                        if (youtubeShouldFail) throw RuntimeException("YouTube changed format")
                        SongHttpResponse(
                            200,
                            """{"videoRenderer":{"videoId":"ytValid1234","title":{"runs":[{"text":"Polo G - My Song"}]},"lengthText":{"simpleText":"3:00"}}}"""
                        )
                    }
                    url.contains("api.deezer.com") -> SongHttpResponse(200, """{"data":[]}""")
                    url.contains("itunes.apple.com") -> SongHttpResponse(200, """{"results":[]}""")
                    url.contains("musicbrainz.org") -> SongHttpResponse(200, """{"recordings":[]}""")
                    else -> SongHttpResponse(404, null)
                }
            },
            bytesHandler = { url ->
                when {
                    url.endsWith("maxresdefault.jpg") -> SongHttpBytesResponse(200, tinyPlaceholder) // skip <3000B
                    url.endsWith("hq720.jpg") -> SongHttpBytesResponse(200, fakeBytes)
                    else -> SongHttpBytesResponse(404, null)
                }
            }
        )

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
            id = "track_2",
            uri = "/music/My Song (Remix) [abcDEF12345].mp3",
            title = "My Song (Remix) [abcDEF12345]",
            artist = "Polo G",
            album = "Album",
            durationMs = 180_000L,
            albumArtUri = null,
            folderName = "Music",
            dateAdded = 0L,
            sizeBytes = 1000L
        )

        // 1. Switch OFF: ZERO requests to youtube.com or ytimg.com even with video ID in filename!
        val offRes = fetcher.fetchAndCacheCover(track, "p5_off_hash", youtubeFallbackEnabled = false)
        assertTrue(offRes is CoverArtFetchResult.NotFound)
        assertTrue(
            "No YouTube requests allowed when switch is OFF",
            fake.requestedUrls.none { it.contains("youtube.com") || it.contains("ytimg.com") }
        )
        assertTrue("Catalog answered so .none should be remembered", cache.isRecentlyNoCover("p5_off_hash"))

        // 2. Turning switch ON clears all .none markers
        assertTrue(fetcher.clearAllNoCoverMarkers() >= 1)
        assertFalse(cache.isRecentlyNoCover("p5_off_hash"))

        // 3. Offline NEVER writes .none
        val offlineFetcher = CoverArtFetcher(
            context = app,
            assetCache = cache,
            httpClient = fake,
            songResolver = SongResolver(fake),
            youTubeCovers = yt,
            isOnlineCheck = { false },
            imageProcessor = { it }
        )
        assertTrue(offlineFetcher.fetchAndCacheCover(track, "p5_offline_hash", youtubeFallbackEnabled = true) is CoverArtFetchResult.Offline)
        assertFalse(cache.isRecentlyNoCover("p5_offline_hash"))

        // 4. Switch ON + YouTube failure must NOT write .none
        fake.requestedUrls.clear()
        youtubeShouldFail = true
        val noIdTrack = track.copy(title = "My Song", uri = "/music/My Song.mp3")
        val failRes = fetcher.fetchAndCacheCover(noIdTrack, "p5_yt_fail_hash", youtubeFallbackEnabled = true)
        assertTrue(failRes is CoverArtFetchResult.NotFound)
        assertFalse("Failed YouTube request must NOT be saved as no cover", cache.isRecentlyNoCover("p5_yt_fail_hash"))

        // 5. Switch ON + YouTube success (after Deezer/iTunes/MB), skips grey placeholder, picks hq720
        fake.requestedUrls.clear()
        youtubeShouldFail = false
        val onRes = fetcher.fetchAndCacheCover(noIdTrack, "p5_yt_ok_hash", youtubeFallbackEnabled = true)
        assertTrue("Expected YouTube success, got $onRes", onRes is CoverArtFetchResult.Success)
        val ok = onRes as CoverArtFetchResult.Success
        assertEquals("YouTube", ok.sourceLabel)
        assertEquals("https://i.ytimg.com/vi/ytValid1234/hq720.jpg", ok.sourceUrl)
        val mbIdx = fake.requestedUrls.indexOfFirst { it.contains("musicbrainz.org") }
        val ytIdx = fake.requestedUrls.indexOfFirst { it.contains("youtube.com") }
        assertTrue("YouTube must be tried strictly AFTER MusicBrainz", mbIdx in 0 until ytIdx)

        // 6. "This cover is wrong" works for YouTube covers too (.bad + .skip)
        fetcher.rejectCover("p5_yt_ok_hash")
        assertTrue(cache.isBadCoverUrl("p5_yt_ok_hash", "https://i.ytimg.com/vi/ytValid1234/hq720.jpg"))
        assertTrue(cache.shouldSkipEmbedded("p5_yt_ok_hash"))
        assertNull(cache.readCoverBytes("p5_yt_ok_hash"))

        // 7. 2-day negative cache expiry + "Look again" clears .none
        cache.markNoCover("p5_ttl_hash")
        assertTrue(cache.isRecentlyNoCover("p5_ttl_hash"))
        nowMs += TempoAssetCache.NONE_TTL_MS + 1_000L
        assertFalse("Negative cache must expire after 2 days", cache.isRecentlyNoCover("p5_ttl_hash"))

        cache.markNoCover("p5_retry_hash")
        assertTrue(fetcher.retryCover("p5_retry_hash"))
        assertFalse(cache.isRecentlyNoCover("p5_retry_hash"))
    }

    @Test
    fun youtubeFallbackDialogString_matchesPromptVerbatim() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val expected = "YouTube fallback is on. If no other source has a cover, Tempo will search YouTube when you ask it to look, sending the song's title and artist. Thumbnails can sometimes be wrong. You can turn this off in Settings."
        assertEquals(expected, app.getString(R.string.youtube_fallback_dialog_message))
    }
}
