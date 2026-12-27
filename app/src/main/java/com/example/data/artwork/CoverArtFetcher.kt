package com.example.data.artwork

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.data.cache.TempoAssetCache
import com.example.data.matching.DefaultSongHttpClient
import com.example.data.matching.LocalTagInfo
import com.example.data.matching.SongCandidate
import com.example.data.matching.SongHttpClient
import com.example.data.matching.SongMatcher
import com.example.data.matching.SongQuery
import com.example.data.matching.SongResolver
import com.example.data.matching.SongText
import com.example.data.matching.TextMatch
import com.example.data.model.Track
import com.example.diagnostics.TempoCoverDiag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import kotlin.math.min

sealed class CoverArtFetchResult {
    data class Success(
        val jpegBytes: ByteArray,
        val sourceLabel: String,
        val sourceUrl: String = ""
    ) : CoverArtFetchResult()

    data class Offline(val message: String = TempoAssetCache.OFFLINE_ERROR_MESSAGE) : CoverArtFetchResult()
    data class NotFound(val message: String = "No cover art found online") : CoverArtFetchResult()
}

/**
 * Strictly-manual online cover art fetcher aligned with PC `OnlineCovers.cs`:
 * Priority order:
 * 1. Local embedded artwork (handled by display layer unless `.skip` is set after rejection)
 * 2. Shared [SongResolver] (Deezer + iTunes in parallel)
 * 3. iTunes album search (strict album + artist verification)
 * 4. MusicBrainz + Cover Art Archive (`front-500`, strict title + artist-credit check)
 * 5. Opt-in [YouTubeCovers] fallback ONLY when `youtubeFallbackEnabled == true`
 *    (never earlier even for remixes; zero YouTube requests when disabled)
 *
 * Negative results (`v2`) are cached for 2 days ONLY when a service actually answered
 * (never when offline, timed out, or when a YouTube request failed).
 */
class CoverArtFetcher(
    private val context: Context,
    private val assetCache: TempoAssetCache = TempoAssetCache(context),
    private val httpClient: SongHttpClient = DefaultSongHttpClient(),
    private val songResolver: SongResolver = SongResolver(httpClient),
    private val youTubeCovers: YouTubeCovers = YouTubeCovers(httpClient),
    private val isOnlineCheck: () -> Boolean = { TempoAssetCache.isOnline(context) },
    private val imageProcessor: (ByteArray) -> ByteArray? = ::validateAndSquareJpeg
) {

    suspend fun getCachedCoverBytes(contentHash: String): ByteArray? = withContext(Dispatchers.IO) {
        assetCache.readCoverBytes(contentHash)
    }

    suspend fun clearCover(contentHash: String): Boolean = withContext(Dispatchers.IO) {
        assetCache.clearCover(contentHash)
    }

    suspend fun clearAllFetchedCovers(): Int = withContext(Dispatchers.IO) {
        assetCache.clearAllFetchedCovers()
    }

    /** "This cover is wrong": remembers the bad URL, clears cached art/.url/.none, and skips embedded art. */
    suspend fun rejectCover(contentHash: String, explicitUrl: String? = null): String? = withContext(Dispatchers.IO) {
        assetCache.rejectCover(contentHash, explicitUrl)
    }

    /** "Look again": forgets an earlier remembered "no cover" marker so the next lookup really searches. */
    suspend fun retryCover(contentHash: String): Boolean = withContext(Dispatchers.IO) {
        assetCache.clearNoCover(contentHash)
    }

    /** Called when turning the YouTube fallback switch ON so previously missed songs get a chance. */
    suspend fun clearAllNoCoverMarkers(): Int = withContext(Dispatchers.IO) {
        assetCache.clearAllNoCoverMarkers()
    }

    fun shouldSkipEmbedded(contentHash: String): Boolean = assetCache.shouldSkipEmbedded(contentHash)

    fun getAllSkippedEmbeddedHashes(): Set<String> = assetCache.getAllSkippedEmbeddedHashes()

    suspend fun fetchAndCacheCover(
        track: Track,
        contentHash: String,
        overrideQuery: String? = null,
        youtubeFallbackEnabled: Boolean = false,
        forceRefresh: Boolean = false
    ): CoverArtFetchResult = withContext(Dispatchers.IO) {
        TempoCoverDiag.d(
            "CoverFetch start hash=$contentHash title='${track.title}' artist='${track.artist}' album='${track.album}' yt=$youtubeFallbackEnabled force=$forceRefresh override='$overrideQuery'"
        )
        if (forceRefresh) {
            assetCache.clearNoCover(contentHash)
        } else if (assetCache.isRecentlyNoCover(contentHash)) {
            TempoCoverDiag.d("CoverFetch skipped due to cached .none hash=$contentHash")
            return@withContext CoverArtFetchResult.NotFound()
        }

        if (!isOnlineCheck()) {
            TempoCoverDiag.d("CoverFetch offline hash=$contentHash")
            return@withContext CoverArtFetchResult.Offline()
        }

        val tags = LocalTagInfo(
            title = overrideQuery?.trim()?.ifBlank { null } ?: track.title,
            artist = if (overrideQuery.isNullOrBlank()) track.artist else "",
            album = if (overrideQuery.isNullOrBlank()) track.album else "",
            durationSeconds = (track.durationMs / 1000.0).coerceAtLeast(0.0)
        )
        val local = SongText.local(track.uri, tags)
        val identity = songResolver.resolve(track.uri, tags)
        if (identity.title.isEmpty() && local.second.isEmpty()) {
            TempoCoverDiag.w("CoverFetch aborted empty title hash=$contentHash uri=${track.uri}")
            return@withContext CoverArtFetchResult.NotFound()
        }

        var anyRequestFailed = false

        // 1. Matched Deezer / iTunes cover from shared SongResolver
        val catalogueCandidates = identity.coverUrls.filterNot { assetCache.isBadCoverUrl(contentHash, it) }
        for (url in catalogueCandidates) {
            val (saved, failed) = downloadValidateAndSaveWithStatus(contentHash, url)
            if (failed) anyRequestFailed = true
            if (saved != null) {
                val label = if (url.contains("dzcdn.net", ignoreCase = true) || url.contains("deezer", ignoreCase = true)) {
                    "Deezer"
                } else {
                    "iTunes"
                }
                TempoCoverDiag.d("CoverFetch success source=$label hash=$contentHash bytes=${saved.size}")
                return@withContext CoverArtFetchResult.Success(saved, label, url)
            }
        }

        // 2. iTunes album cover search (strict album + artist match)
        val album = tags.album.trim().ifEmpty { identity.album }
        if (identity.artist.isNotEmpty() && album.isNotEmpty() && songResolver.isItunesAvailable) {
            val (albumUrl, albumReqFailed) = fetchItunesAlbumArtworkUrlChecked(identity.artist, album)
            if (albumReqFailed) anyRequestFailed = true
            if (albumUrl != null && !assetCache.isBadCoverUrl(contentHash, albumUrl)) {
                val (saved, dlFailed) = downloadValidateAndSaveWithStatus(contentHash, albumUrl)
                if (dlFailed) anyRequestFailed = true
                if (saved != null) {
                    TempoCoverDiag.d("CoverFetch success source=iTunesAlbum hash=$contentHash bytes=${saved.size}")
                    return@withContext CoverArtFetchResult.Success(saved, "iTunes Album", albumUrl)
                }
            }
        }

        // 3. MusicBrainz + Cover Art Archive (`front-500`, strict title + artist-credit)
        if (identity.artist.isNotEmpty()) {
            val (mbResult, mbFailed) = fetchFromMusicBrainzChecked(
                contentHash = contentHash,
                artist = identity.artist,
                title = identity.titleBare,
                album = album
            )
            if (mbFailed) anyRequestFailed = true
            if (mbResult != null) {
                val squared = imageProcessor(mbResult.second)
                if (squared != null) {
                    assetCache.writeCoverBytes(contentHash, squared)
                    assetCache.writeCoverUrl(contentHash, mbResult.first)
                    assetCache.clearNoCover(contentHash)
                    TempoCoverDiag.d("CoverFetch success source=MusicBrainz hash=$contentHash bytes=${squared.size}")
                    return@withContext CoverArtFetchResult.Success(squared, "MusicBrainz", mbResult.first)
                }
            }
        }

        // 4. Optional YouTube fallback (STRICTLY LAST, ONLY when opt-in switch is ON)
        var youtubeFailed = false
        if (youtubeFallbackEnabled) {
            var videoId: String? = YouTubeCovers.idFromFile(track.uri, tags.comment)
                ?: YouTubeCovers.idFromFile(track.title, tags.comment)
            if (videoId == null) {
                val searchOutcome = try {
                    youTubeCovers.searchVideoIdWithOutcome(local.first, local.second, tags.durationSeconds)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    TempoCoverDiag.w("YT search threw exception: ${e.message}")
                    YouTubeCovers.SearchOutcome.Failed("exception")
                }
                when (searchOutcome) {
                    is YouTubeCovers.SearchOutcome.Found -> videoId = searchOutcome.videoId
                    is YouTubeCovers.SearchOutcome.Failed -> {
                        youtubeFailed = true
                        anyRequestFailed = true
                    }
                    is YouTubeCovers.SearchOutcome.NoMatch -> Unit
                }
            }
            if (videoId != null) {
                val thumbOutcome = try {
                    youTubeCovers.fetchThumbnailWithOutcome(videoId) { candidateUrl ->
                        assetCache.isBadCoverUrl(contentHash, candidateUrl)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    TempoCoverDiag.w("YT thumb threw exception: ${e.message}")
                    YouTubeCovers.ThumbOutcome.Failed("exception")
                }
                when (thumbOutcome) {
                    is YouTubeCovers.ThumbOutcome.Found -> {
                        val ytResult = thumbOutcome.result
                        assetCache.writeCoverBytes(contentHash, ytResult.bytes)
                        assetCache.writeCoverUrl(contentHash, ytResult.url)
                        assetCache.clearNoCover(contentHash)
                        TempoCoverDiag.d("CoverFetch success source=YouTube hash=$contentHash bytes=${ytResult.bytes.size}")
                        return@withContext CoverArtFetchResult.Success(ytResult.bytes, "YouTube", ytResult.url)
                    }
                    is YouTubeCovers.ThumbOutcome.Failed -> {
                        youtubeFailed = true
                        anyRequestFailed = true
                    }
                    is YouTubeCovers.ThumbOutcome.NotFound -> Unit
                }
            }
        }

        // Save "no cover" for 2 days ONLY when a catalog actually answered AND no request (including YouTube) failed
        if (identity.answered && !youtubeFailed && !anyRequestFailed) {
            TempoCoverDiag.d("CoverFetch marking .none hash=$contentHash (answered=true no failures)")
            assetCache.markNoCover(contentHash)
        } else {
            TempoCoverDiag.w(
                "CoverFetch skipping .none hash=$contentHash answered=${identity.answered} ytFailed=$youtubeFailed reqFailed=$anyRequestFailed"
            )
        }
        CoverArtFetchResult.NotFound()
    }

    private suspend fun downloadValidateAndSaveWithStatus(
        contentHash: String,
        rawUrl: String
    ): Pair<ByteArray?, Boolean> {
        val url = when {
            rawUrl.startsWith("https://", ignoreCase = true) -> rawUrl
            rawUrl.startsWith("http://", ignoreCase = true) -> "https://" + rawUrl.substring(7)
            else -> {
                TempoCoverDiag.w("CoverFetch skipped unsupported url scheme: $rawUrl")
                return null to false
            }
        }
        val resp = httpClient.getBytes(url, maxBytes = MAX_DOWNLOAD_BYTES)
        if (resp.code == -1 || resp.code == 403 || resp.code == 429 || resp.code >= 500) {
            TempoCoverDiag.w("CoverFetch image HTTP failure code=${resp.code} url=$url")
            return null to true
        }
        if (resp.code !in 200..299) {
            TempoCoverDiag.d("CoverFetch image absent code=${resp.code} url=$url")
            return null to false
        }
        val raw = resp.bytes
        if (raw == null) {
            TempoCoverDiag.w("CoverFetch image null bytes url=$url")
            return null to true
        }
        if (raw.size < MIN_IMAGE_BYTES) {
            TempoCoverDiag.w("CoverFetch image too small (${raw.size}B) url=$url")
            return null to false
        }
        val squared = imageProcessor(raw)
        if (squared == null) {
            TempoCoverDiag.w("CoverFetch image decode/square failed (${raw.size}B) url=$url")
            return null to false
        }
        if (!assetCache.writeCoverBytes(contentHash, squared)) return null to false
        assetCache.writeCoverUrl(contentHash, url)
        assetCache.clearNoCover(contentHash)
        return squared to false
    }

    private suspend fun fetchItunesAlbumArtworkUrlChecked(artist: String, album: String): Pair<String?, Boolean> {
        val term = URLEncoder.encode("$artist $album", "UTF-8")
        val resp = httpClient.getText("https://itunes.apple.com/search?media=music&entity=album&limit=8&term=$term")
        if (resp.code == -1 || resp.code == 403 || resp.code == 429 || resp.code >= 500) {
            TempoCoverDiag.w("iTunes album search failed code=${resp.code} album='$album'")
            return null to true
        }
        if (resp.code !in 200..299 || resp.body.isNullOrBlank()) {
            TempoCoverDiag.d("iTunes album search empty code=${resp.code} album='$album'")
            return null to false
        }
        val url = runCatching {
            val results = JSONObject(resp.body).optJSONArray("results") ?: return@runCatching null
            for (i in 0 until results.length()) {
                val r = results.optJSONObject(i) ?: continue
                val art = r.optString("artworkUrl100", "")
                if (art.isEmpty()) continue
                val collection = r.optString("collectionName", "")
                val foundArtist = r.optString("artistName", "")
                if (!TextMatch.sameTitle(album, collection) || !TextMatch.sameArtist(artist, foundArtist)) {
                    TempoCoverDiag.d("iTunes album rejected '$foundArtist - $collection'")
                    continue
                }
                return@runCatching art
                    .replace("100x100bb", "600x600bb")
                    .replace("100x100-", "600x600-")
            }
            null
        }.getOrNull()
        return url to false
    }

    private suspend fun fetchFromMusicBrainzChecked(
        contentHash: String,
        artist: String,
        title: String,
        album: String
    ): Pair<Pair<String, ByteArray>?, Boolean> {
        fun plain(s: String) = s.replace('"', ' ').replace('\\', ' ')
        val query = "recording:\"${plain(title)}\" AND artist:\"${plain(artist)}\""
        val encoded = URLEncoder.encode(query, "UTF-8")
        val resp = httpClient.getText("https://musicbrainz.org/ws/2/recording/?fmt=json&limit=8&query=$encoded")
        if (resp.code == -1 || resp.code == 403 || resp.code == 429 || resp.code >= 500) {
            TempoCoverDiag.w("MusicBrainz search failed code=${resp.code} title='$title'")
            return null to true
        }
        if (resp.code !in 200..299 || resp.body.isNullOrBlank()) {
            TempoCoverDiag.d("MusicBrainz search empty code=${resp.code} title='$title'")
            return null to false
        }

        var caaFailed = false
        val releaseIds = parseMusicBrainzReleaseIds(resp.body, artist, title, album)
        TempoCoverDiag.d("MusicBrainz releases=${releaseIds.size} for '$artist - $title'")
        for (id in releaseIds.take(4)) {
            val url = "https://coverartarchive.org/release/$id/front-500"
            if (assetCache.isBadCoverUrl(contentHash, url)) continue
            val artResp = httpClient.getBytes(url, maxBytes = MAX_DOWNLOAD_BYTES)
            if (artResp.code == -1 || artResp.code == 403 || artResp.code == 429 || artResp.code >= 500) {
                caaFailed = true
                TempoCoverDiag.w("CoverArtArchive HTTP error code=${artResp.code} url=$url")
                continue
            }
            if (artResp.code !in 200..299) {
                TempoCoverDiag.d("CoverArtArchive absent code=${artResp.code} url=$url")
                continue
            }
            val bytes = artResp.bytes ?: continue
            if (bytes.size >= MIN_IMAGE_BYTES) return (url to bytes) to false
        }
        return null to caaFailed
    }

    companion object {
        const val MAX_DOWNLOAD_BYTES = 4 * 1024 * 1024
        const val MIN_IMAGE_BYTES = 1500

        private val FILE_EXT_REGEX = Regex("(?i)\\.(mp3|m4a|flac|wav|ogg|opus|aac|wma)$")
        private val YT_BRACKET_ID_REGEX = Regex("[\\[\\(]([a-zA-Z0-9_-]{11})[\\]\\)]")
        private val SITE_TAG_REGEX = Regex(
            "(?i)(?:\\s*[|\\-–—]\\s*)?\\b(" +
                "y2mate(?:\\.com)?|justnaija(?:\\.com)?|latestnaijamusic(?:\\.com)?|bazenation(?:\\.com)?|" +
                "naijalord(?:\\.com\\.ng|\\.com)?|soundcitiz(?:\\.com)?|tooxclusive(?:\\.com)?|" +
                "notjustok(?:\\.com)?|naijaloaded(?:\\.com\\.ng|\\.com)?|trendybeatz(?:\\.com)?|" +
                "mp3juice(?:s)?(?:\\.com)?|waploaded(?:\\.com)?|xclusivepop(?:\\.com)?|" +
                "360nobs(?:\\.com)?|okhype(?:\\.com)?|val9ja(?:\\.com)?" +
                ")\\b"
        )
        private val DOMAIN_TAG_REGEX = Regex("(?i)\\b[a-z0-9-]+\\.(com\\.ng|co\\.uk|com|net|org|ng|co|io|info|biz|me|xyz|tv)\\b")
        private val BITRATE_BPM_REGEX = Regex("(?i)\\b(\\d{2,3}\\s*kbps|\\d{2,3}\\s*bpm|320k|256k|192k|128k|flac|hires|hi-res|24bit|16bit)\\b")
        private val NOISE_WORDS_REGEX = Regex("(?i)\\b(official\\s*video|official\\s*audio|official\\s*music\\s*video|official|music|video|audio|lyric|lyrics|visualizer|hd|4k|hq|mv|downloads?|free|prod\\.?\\s*by\\s*[\\w.-]+)\\b")
        private val EMPTY_BRACKETS_REGEX = Regex("[\\[\\(]\\s*[\\]\\)]")

        internal fun parseMusicBrainzReleaseIds(
            jsonStr: String,
            artist: String,
            title: String,
            album: String
        ): List<String> {
            return runCatching {
                val recordings = JSONObject(jsonStr).optJSONArray("recordings") ?: return@runCatching emptyList()
                val candidates = mutableListOf<Pair<String, Boolean>>()
                for (i in 0 until recordings.length()) {
                    val rec = recordings.optJSONObject(i) ?: continue
                    if (!TextMatch.sameTitle(title, rec.optString("title", ""))) continue
                    if (!isCreditedTo(rec, artist)) continue
                    val releases = rec.optJSONArray("releases") ?: continue
                    for (j in 0 until releases.length()) {
                        val rel = releases.optJSONObject(j) ?: continue
                        val id = rel.optString("id", "")
                        if (id.isEmpty()) continue
                        val sameAlbum = album.isNotEmpty() && rel.optString("title", "").equals(album, ignoreCase = true)
                        candidates.add(id to sameAlbum)
                    }
                }
                candidates.sortedByDescending { it.second }.map { it.first }.distinct()
            }.getOrDefault(emptyList())
        }

        private fun isCreditedTo(recording: JSONObject, artist: String): Boolean {
            val credits = recording.optJSONArray("artist-credit") ?: return false
            for (i in 0 until credits.length()) {
                val credit = credits.optJSONObject(i) ?: continue
                if (TextMatch.sameArtist(artist, credit.optString("name", ""))) return true
                val inner = credit.optJSONObject("artist")
                if (inner != null && TextMatch.sameArtist(artist, inner.optString("name", ""))) return true
            }
            return false
        }

        fun validateAndSquareJpeg(rawBytes: ByteArray): ByteArray? {
            if (rawBytes.size < MIN_IMAGE_BYTES || rawBytes.size > MAX_DOWNLOAD_BYTES) return null
            return runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
                if (bounds.outWidth < 64 || bounds.outHeight < 64) return@runCatching null

                val src = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return@runCatching null
                val side = min(src.width, src.height).coerceAtLeast(1)
                val x = (src.width - side) / 2
                val y = (src.height - side) / 2
                val cropped = if (src.width == src.height) src else Bitmap.createBitmap(src, x, y, side, side)
                val targetSize = min(side, 600)
                val scaled = if (cropped.width > targetSize) {
                    Bitmap.createScaledBitmap(cropped, targetSize, targetSize, true)
                } else {
                    cropped
                }
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 86, out)
                if (scaled !== cropped && !scaled.isRecycled) scaled.recycle()
                if (cropped !== src && !cropped.isRecycled) cropped.recycle()
                if (!src.isRecycled) src.recycle()
                out.toByteArray().takeIf { it.isNotEmpty() }
            }.getOrNull()
        }

        // ---- Compatibility helpers backed by shared SongText / SongMatcher / YouTubeCovers ----

        fun cleanQuery(raw: String): String {
            return raw.trim()
                .replace(FILE_EXT_REGEX, "")
                .replace(YT_BRACKET_ID_REGEX, "")
                .replace(SITE_TAG_REGEX, " ")
                .replace(DOMAIN_TAG_REGEX, " ")
                .replace(BITRATE_BPM_REGEX, " ")
                .replace(NOISE_WORDS_REGEX, " ")
                .replace(EMPTY_BRACKETS_REGEX, " ")
                .replace(Regex("[_|]+"), " ")
                .replace(Regex("\\s{2,}"), " ")
                .trim(' ', '-', '–', '—', '|', '.', ',', '(', ')', '[', ']')
        }

        fun cleanArtistName(rawArtist: String): String {
            val cleaned = SongText.cleanArtist(rawArtist)
            if (cleaned.isEmpty()) return ""
            val primary = cleaned.split(Regex("[,&/]|\\bfeat\\.?|\\bft\\.?"), limit = 2).firstOrNull().orEmpty()
            val stripped = cleanQuery(primary)
            return if (stripped.length < 2 || SongText.cleanArtist(stripped).isEmpty()) "" else stripped
        }

        fun buildSearchQuery(
            trackTitle: String,
            trackArtist: String,
            forYouTubeFallback: Boolean = false
        ): String {
            val title = cleanQuery(trackTitle).ifBlank { DisplayNamesTidyFallback(trackTitle) }
            val artist = cleanArtistName(trackArtist)
            if (artist.isBlank()) {
                return if (forYouTubeFallback && title.isNotBlank()) "$title official audio" else title
            }
            return listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        }

        private fun DisplayNamesTidyFallback(raw: String): String =
            raw.replace(FILE_EXT_REGEX, "")
                .replace(SITE_TAG_REGEX, " ")
                .replace(DOMAIN_TAG_REGEX, " ")
                .replace(Regex("\\s{2,}"), " ")
                .trim()

        internal fun normalizeMatchTokens(raw: String): List<String> = SongText.tokens(raw)

        internal fun scoreStrictTitleCandidate(
            candidateTitle: String?,
            candidateArtist: String?,
            expectedTitle: String,
            expectedArtist: String,
            requireArtistMatchInCombinedTitle: Boolean = false
        ): Int? {
            if (expectedTitle.isBlank() || candidateTitle.isNullOrBlank()) return null
            val q = SongQuery(
                artist = if (requireArtistMatchInCombinedTitle) expectedArtist else SongText.cleanArtist(expectedArtist),
                title = expectedTitle,
                seconds = 0.0,
                rawText = "$expectedArtist $expectedTitle".trim()
            )
            val candidate = SongCandidate(
                title = candidateTitle,
                artist = candidateArtist.orEmpty(),
                album = "",
                seconds = 0.0,
                cover = null,
                rank = 0
            )
            return SongMatcher.tryScore(q, candidate)?.toInt()
        }

        fun pickBestItunesArtworkUrl(
            jsonStr: String,
            expectedTitle: String,
            expectedArtist: String = ""
        ): String? {
            if (jsonStr.isBlank()) return null
            val (candidates, ok) = SongResolver.parseItunesResponse(jsonStr)
            if (!ok || candidates.isEmpty()) return null
            val cleanArtist = SongText.cleanArtist(expectedArtist)
            val query = SongQuery(
                artist = cleanArtist,
                title = expectedTitle,
                seconds = 0.0,
                rawText = "$cleanArtist $expectedTitle".trim()
            )
            return candidates
                .mapNotNull { c ->
                    val score = SongMatcher.tryScore(query, c) ?: return@mapNotNull null
                    val url = c.cover ?: return@mapNotNull null
                    url to score
                }
                .maxByOrNull { it.second }
                ?.first
        }

        fun extractYouTubeVideoId(raw: String): String? = YouTubeCovers.idFromFile(raw)
    }
}
