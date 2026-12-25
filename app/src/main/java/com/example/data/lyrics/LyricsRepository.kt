package com.example.data.lyrics

import android.content.Context
import android.net.Uri
import com.example.data.cache.TempoAssetCache
import com.example.data.matching.DefaultSongHttpClient
import com.example.data.matching.LocalTagInfo
import com.example.data.matching.SongHttpClient
import com.example.data.matching.SongIdentity
import com.example.data.matching.SongResolver
import com.example.data.matching.SongText
import com.example.data.matching.TextMatch
import com.example.data.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import kotlin.math.abs

sealed class LyricsFetchResult {
    data class Success(val lyrics: TrackLyrics) : LyricsFetchResult()
    data class Offline(val message: String = TempoAssetCache.OFFLINE_ERROR_MESSAGE) : LyricsFetchResult()
    data class NotFound(val message: String = "No lyrics found online for this track") : LyricsFetchResult()
    data class RateLimited(
        val message: String = "The lyrics service asks to slow down. Please try again shortly."
    ) : LyricsFetchResult()
}

/** Thrown when LRCLIB keeps responding with HTTP 429 even after Retry-After backoff. */
class RateLimitedException : Exception("The lyrics service asks to slow down (too many requests)")

/**
 * Encrypted, strictly-manual-network lyrics repository aligned with PC `OnlineLyrics.cs`:
 * - On track load (`allowNetwork = false`), checks ONLY sibling `.lrc`/`.txt` files and
 *   encrypted `filesDir/lyrics/{contentHash}.tempo`.
 * - Manual network lookup uses the shared [SongResolver], then LRCLIB `/api/get` and
 *   `/api/search` in PC order with strict title/artist/duration/last-stamp validation.
 * - Rate-limited to ~1 request per second with 429 `Retry-After` backoff (up to 3 retries).
 * - Preserves "remix" in titles and has NO "first synced result" fallback.
 */
class LyricsRepository(
    private val context: Context,
    private val assetCache: TempoAssetCache = TempoAssetCache(context),
    private val httpClient: SongHttpClient = DefaultSongHttpClient(
        connectTimeoutMs = 8000,
        readTimeoutMs = 15000,
        defaultUserAgent = "Tempo/1.0 (Android media player)"
    ),
    private val songResolver: SongResolver = SongResolver(httpClient),
    private val isOnlineCheck: () -> Boolean = { TempoAssetCache.isOnline(context) },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val delayFn: suspend (Long) -> Unit = { delay(it) }
) {
    data class Hit(
        val title: String,
        val artist: String,
        val duration: Double,
        val synced: String,
        val plain: String,
        val instrumental: Boolean
    )

    data class PickedHit(
        val hit: Hit,
        val gapSeconds: Double,
        val approximate: Boolean
    )

    private val gate = Mutex()
    private var lastRequestMs = 0L

    suspend fun getLyrics(
        track: Track,
        contentHash: String = fallbackKey(track),
        forceRefresh: Boolean = false,
        allowNetwork: Boolean = false,
        overrideArtist: String? = null,
        overrideTitle: String? = null
    ): TrackLyrics? = withContext(Dispatchers.IO) {
        when (
            val result = getLyricsResult(
                track = track,
                contentHash = contentHash,
                forceRefresh = forceRefresh,
                allowNetwork = allowNetwork,
                overrideArtist = overrideArtist,
                overrideTitle = overrideTitle
            )
        ) {
            is LyricsFetchResult.Success -> result.lyrics
            else -> null
        }
    }

    suspend fun getLyricsResult(
        track: Track,
        contentHash: String = fallbackKey(track),
        forceRefresh: Boolean = false,
        allowNetwork: Boolean = false,
        overrideArtist: String? = null,
        overrideTitle: String? = null
    ): LyricsFetchResult = withContext(Dispatchers.IO) {
        val effectiveTitle = overrideTitle?.trim()?.ifBlank { null } ?: cleanTrackTitle(track.title)
        val effectiveArtist = overrideArtist?.trim()?.ifBlank { null } ?: cleanTrackArtist(track.artist)

        // 1. Check sibling .lrc / .txt lyrics file beside local audio file
        if (!forceRefresh && overrideTitle == null && overrideArtist == null) {
            val siblingLyrics = findSiblingLyricsFile(track.uri)
            if (siblingLyrics != null) {
                val content = runCatching { siblingLyrics.readText() }.getOrNull()
                if (!content.isNullOrBlank()) {
                    val lines = LrcParser.parse(content)
                    if (lines.isNotEmpty()) {
                        return@withContext LyricsFetchResult.Success(
                            TrackLyrics(
                                trackUri = track.uri,
                                title = effectiveTitle,
                                artist = effectiveArtist,
                                isSynced = lines.any { it.timeMs >= 0L },
                                lines = lines,
                                source = LyricsSource.LOCAL_FILE
                            )
                        )
                    }
                }
            }
        }

        // 2. Check encrypted offline `.tempo` cache (keyed by contentHash)
        if (!forceRefresh) {
            val cachedText = assetCache.readLyrics(contentHash)?.takeIf { isValidLyricsText(it) }
            if (cachedText != null) {
                val lines = LrcParser.parse(cachedText)
                if (lines.isNotEmpty()) {
                    return@withContext LyricsFetchResult.Success(
                        TrackLyrics(
                            trackUri = track.uri,
                            title = effectiveTitle,
                            artist = effectiveArtist,
                            isSynced = lines.any { it.timeMs >= 0L },
                            lines = lines,
                            source = LyricsSource.CACHED_OFFLINE
                        )
                    )
                }
            }
        }

        // 3. Strictly manual gate: never auto-fetch online on startup or track load
        if (!allowNetwork) {
            return@withContext LyricsFetchResult.NotFound()
        }

        if (!isOnlineCheck()) {
            return@withContext LyricsFetchResult.Offline()
        }

        // 4. Manual online lookup via shared SongResolver + LRCLIB (exact PC order)
        val tags = LocalTagInfo(
            title = overrideTitle?.trim()?.ifBlank { null } ?: track.title,
            artist = overrideArtist?.trim()?.ifBlank { null } ?: track.artist,
            album = track.album,
            durationSeconds = (track.durationMs / 1000.0).coerceAtLeast(0.0)
        )

        val picked = try {
            findOnlineLyrics(
                path = track.uri,
                tags = tags,
                useResolver = overrideTitle == null && overrideArtist == null
            )
        } catch (_: RateLimitedException) {
            return@withContext LyricsFetchResult.RateLimited()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return@withContext LyricsFetchResult.NotFound()
        }

        if (picked != null) {
            val rawText = if (picked.hit.synced.isNotEmpty()) {
                picked.hit.synced.replace("\r\n", "\n").trim() + "\n"
            } else {
                picked.hit.plain.replace("\r\n", "\n").trim() + "\n"
            }
            if (isValidLyricsText(rawText)) {
                val lines = LrcParser.parse(rawText)
                if (lines.isNotEmpty()) {
                    assetCache.writeLyrics(contentHash, rawText)
                    return@withContext LyricsFetchResult.Success(
                        TrackLyrics(
                            trackUri = track.uri,
                            title = picked.hit.title.ifBlank { effectiveTitle },
                            artist = picked.hit.artist.ifBlank { effectiveArtist },
                            isSynced = picked.hit.synced.isNotEmpty() && lines.any { it.timeMs >= 0L },
                            lines = lines,
                            source = LyricsSource.LRCLIB_ONLINE,
                            isApproximate = picked.approximate
                        )
                    )
                }
            }
        }

        LyricsFetchResult.NotFound()
    }

    internal suspend fun findOnlineLyrics(
        path: String,
        tags: LocalTagInfo,
        useResolver: Boolean = true
    ): PickedHit? {
        val local = SongText.local(path, tags)
        val seconds = tags.durationSeconds
        if (local.second.isEmpty()) return null

        val id = if (useResolver) {
            try {
                songResolver.resolve(path, tags)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                SongIdentity(local.first, local.second, tags.album, seconds, emptyList(), false, false)
            }
        } else {
            SongIdentity(local.first, local.second, tags.album, seconds, emptyList(), false, false)
        }

        val artist = if (id.verified) id.artist else local.first
        val title = if (id.verified) id.title else local.second
        val album = tags.album.trim().ifEmpty { id.album }

        val titles = mutableListOf(title)
        if (id.verified && id.titleBare !in titles) titles.add(id.titleBare)
        val artists = mutableListOf(artist)
        if (id.verified && local.first.isNotEmpty() && local.first !in artists) {
            artists.add(local.first)
        }

        val all = mutableListOf<Hit>()

        // 1) Exact lookup (/api/get) when artist is known
        if (artist.isNotEmpty()) {
            val exactUrl = buildString {
                append("https://lrclib.net/api/get?")
                append("track_name=").append(URLEncoder.encode(title, "UTF-8"))
                append("&artist_name=").append(URLEncoder.encode(artist, "UTF-8"))
                if (album.isNotEmpty()) {
                    append("&album_name=").append(URLEncoder.encode(album, "UTF-8"))
                }
                if (seconds > 0.0) {
                    append("&duration=").append(seconds.toLong())
                }
            }
            val body = lrclibGet(exactUrl, allowBadRequest = true)
            if (!body.isNullOrBlank()) {
                runCatching { parseHit(JSONObject(body)) }.getOrNull()?.let { all.add(it) }
            }
            val best = pickBestHit(all, titles, artists, seconds)
            if (best != null && best.hit.synced.isNotEmpty() && best.gapSeconds <= EXACT_ENOUGH_SECONDS) {
                return best
            }
        }

        // 2) Searches in exact PC order, stopping early once a close synced match is found
        val searches = mutableListOf<String>()
        fun addSearch(q: String) {
            if (q !in searches) searches.add(q)
        }
        if (artist.isNotEmpty()) {
            addSearch(
                "track_name=${URLEncoder.encode(title, "UTF-8")}&artist_name=${URLEncoder.encode(artist, "UTF-8")}"
            )
            addSearch("q=${URLEncoder.encode("$artist $title", "UTF-8")}")
        }
        if (id.verified && local.first.isNotEmpty() && local.second.isNotEmpty()) {
            addSearch("q=${URLEncoder.encode("${local.first} ${local.second}", "UTF-8")}")
        }
        addSearch("track_name=${URLEncoder.encode(title, "UTF-8")}")
        addSearch("q=${URLEncoder.encode(title, "UTF-8")}")

        for (search in searches) {
            val body = lrclibGet("https://lrclib.net/api/search?$search") ?: continue
            val arr = runCatching { JSONArray(body) }.getOrNull() ?: continue
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseHit(obj)?.let { all.add(it) }
            }
            val best = pickBestHit(all, titles, artists, seconds)
            if (best != null && best.hit.synced.isNotEmpty() && best.gapSeconds <= EXACT_ENOUGH_SECONDS) {
                return best
            }
        }

        return pickBestHit(all, titles, artists, seconds)
    }

    private suspend fun lrclibGet(url: String, allowBadRequest: Boolean = false): String? {
        for (attempt in 0..MAX_RATE_LIMIT_RETRIES) {
            gate.withLock {
                val elapsed = clockMs() - lastRequestMs
                val wait = MIN_REQUEST_SPACING_MS - elapsed
                if (wait > 0L && lastRequestMs > 0L) {
                    delayFn(wait)
                }
                lastRequestMs = clockMs()
            }

            val response = httpClient.getText(url, LRCLIB_HEADERS)
            if (response.code == 404) return null
            if (allowBadRequest && response.code == 400) return null

            if (response.code == 429) {
                if (attempt >= MAX_RATE_LIMIT_RETRIES) {
                    throw RateLimitedException()
                }
                val retrySec = response.retryAfterSeconds ?: (6.0 * (attempt + 1))
                val clampedSec = retrySec.coerceIn(MIN_BACKOFF_SECONDS, MAX_BACKOFF_SECONDS)
                delayFn((clampedSec * 1000.0).toLong())
                continue
            }

            return if (response.code in 200..299) response.body else null
        }
        return null
    }

    suspend fun importLyricsFromUri(
        track: Track,
        contentHash: String,
        sourceUri: Uri
    ): TrackLyrics? = withContext(Dispatchers.IO) {
        val rawText = runCatching {
            context.contentResolver.openInputStream(sourceUri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: return@withContext null

        assetCache.writeLyrics(contentHash, rawText)
        val lines = LrcParser.parse(rawText)
        if (lines.isEmpty()) return@withContext null
        TrackLyrics(
            trackUri = track.uri,
            title = cleanTrackTitle(track.title),
            artist = cleanTrackArtist(track.artist),
            isSynced = lines.any { it.timeMs >= 0L },
            lines = lines,
            source = LyricsSource.LOCAL_FILE
        )
    }

    suspend fun clearLyrics(track: Track, contentHash: String = fallbackKey(track)) = withContext(Dispatchers.IO) {
        assetCache.clearLyrics(contentHash)
        val legacyKey = sanitizeLegacyFileName(cleanTrackTitle(track.title), cleanTrackArtist(track.artist))
        val legacyFile = File(assetCache.lyricsDir, "$legacyKey.lrc")
        if (legacyFile.exists()) runCatching { legacyFile.delete() }
    }

    suspend fun clearAllLyrics(): Int = withContext(Dispatchers.IO) {
        assetCache.clearAllLyrics()
    }

    private fun fallbackKey(track: Track): String =
        TempoAssetCache.sanitizeHash("${track.artist}_${track.title}")

    private fun sanitizeLegacyFileName(title: String, artist: String): String {
        val raw = "${artist.trim()}_${title.trim()}".lowercase()
        return raw.replace(Regex("[^a-z0-9_-]"), "_").take(80).ifBlank { "unknown_track" }
    }

    /**
     * Checks sibling `.lrc` / `.txt` beside `file://` or `content://` tracks (via MediaStore DATA
     * where Android Scoped Storage permissions allow).
     */
    internal fun findSiblingLyricsFile(uriString: String): File? {
        return runCatching {
            val uri = Uri.parse(uriString)
            val audioPath: String? = when (uri.scheme) {
                "file" -> uri.path
                "content" -> {
                    val projection = arrayOf(android.provider.MediaStore.Audio.Media.DATA)
                    context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(android.provider.MediaStore.Audio.Media.DATA)
                            if (idx != -1) cursor.getString(idx) else null
                        } else null
                    }
                }
                else -> null
            }
            if (audioPath.isNullOrBlank()) return null
            val audioFile = File(audioPath)
            if (!audioFile.exists()) return null
            val parent = audioFile.parentFile ?: return null
            val baseName = audioFile.nameWithoutExtension
            val lrcCandidate = File(parent, "$baseName.lrc")
            if (lrcCandidate.exists() && lrcCandidate.canRead() && lrcCandidate.length() > 0) return lrcCandidate
            val txtCandidate = File(parent, "$baseName.txt")
            if (txtCandidate.exists() && txtCandidate.canRead() && txtCandidate.length() > 0) return txtCandidate
            null
        }.getOrNull()
    }

    internal fun cleanTrackTitle(raw: String): String {
        // Keep "remix" intact; strip video/audio/official noise tags.
        val noNoise = raw.replace(Regex("(?i)\\b(official|music|video|audio|lyric|lyrics|hd|4k|hq)\\b"), "")
        val preserved = noNoise.replace(Regex("(?i)[\\[\\(](?![^\\]\\)]*\\bremix\\b).*?[\\]\\)]"), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
        return preserved.ifBlank { raw.trim() }
    }

    internal fun cleanTrackArtist(raw: String): String = SongText.cleanArtist(raw)

    internal fun pickBestSearchLyrics(
        searchJson: String,
        expectedTitle: String,
        expectedArtist: String,
        durationSeconds: Int
    ): String? {
        return runCatching {
            val array = JSONArray(searchJson)
            val hits = mutableListOf<Hit>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                parseHit(item)?.let { hits.add(it) }
            }
            val picked = pickBestHit(
                hits = hits,
                titles = listOf(expectedTitle),
                artists = listOf(expectedArtist),
                seconds = durationSeconds.toDouble()
            ) ?: return@runCatching null
            picked.hit.synced.ifEmpty { picked.hit.plain }.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    internal fun extractLyricsFromJson(jsonStr: String): String? {
        return runCatching {
            val hit = parseHit(JSONObject(jsonStr)) ?: return@runCatching null
            if (hit.instrumental) return@runCatching null
            hit.synced.ifEmpty { hit.plain }.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    companion object {
        const val MAX_LENGTH_DIFFERENCE_SECONDS = 20.0
        const val SHORT_TITLE_LIMIT_SECONDS = 8.0
        const val UNKNOWN_ARTIST_LIMIT_SECONDS = 5.0
        const val EXACT_ENOUGH_SECONDS = 6.0
        const val LAST_STAMP_OVERFLOW_SECONDS = 10.0
        const val PLAIN_LYRICS_PENALTY = 2.5
        const val MIN_REQUEST_SPACING_MS = 900L
        const val MAX_RATE_LIMIT_RETRIES = 3
        const val MIN_BACKOFF_SECONDS = 3.0
        const val MAX_BACKOFF_SECONDS = 45.0

        private val LRCLIB_HEADERS = mapOf("User-Agent" to "Tempo/1.0 (Android media player)")
        private val STAMP_REGEX = Regex("""\[(\d{1,3}):(\d{2}(?:\.\d+)?)]""")

        fun lastStampSeconds(synced: String): Double {
            var last = 0.0
            for (match in STAMP_REGEX.findAll(synced)) {
                val min = match.groupValues[1].toIntOrNull() ?: continue
                val sec = match.groupValues[2].toDoubleOrNull() ?: continue
                val t = min * 60.0 + sec
                if (t > last) last = t
            }
            return last
        }

        /**
         * Exact port of PC `OnlineLyrics.Pick`:
         * - Skips instrumental or empty hits.
         * - Title must match one of [titles] (`TextMatch.sameTitle`).
         * - Rejects timed lyrics whose last timestamp is > `seconds + 10`.
         * - Max length diff: 8 s when `TextMatch.norm(titles[0]).length <= 4`, else 20 s.
         * - Known artist must match (`TextMatch.sameArtist`); unknown artist requires diff <= 5 s.
         * - Score = `diff + (if synced else 2.5)` (lowest wins).
         * - Flags `approximate = seconds > 0 && gap > 6.0`.
         */
        fun pickBestHit(
            hits: Iterable<Hit>,
            titles: List<String>,
            artists: List<String>,
            seconds: Double
        ): PickedHit? {
            var best: Hit? = null
            var bestScore = Double.MAX_VALUE
            var bestGap = 0.0

            val artistKnown = artists.any { it.isNotBlank() }
            val titleLength = titles.firstOrNull()?.let { TextMatch.norm(it).length } ?: 0
            val limit = if (titleLength <= 4) SHORT_TITLE_LIMIT_SECONDS else MAX_LENGTH_DIFFERENCE_SECONDS

            for (h in hits) {
                if (h.instrumental || (h.synced.isEmpty() && h.plain.isEmpty())) continue
                if (titles.none { TextMatch.sameTitle(it, h.title) }) continue

                if (seconds > 0.0 && h.synced.isNotEmpty() && lastStampSeconds(h.synced) > seconds + LAST_STAMP_OVERFLOW_SECONDS) {
                    continue
                }

                val haveLength = seconds > 0.0 && h.duration > 0.0
                val diff = if (haveLength) abs(h.duration - seconds) else 0.0
                if (diff > limit) continue

                val artistOk = !artistKnown || artists.any { it.isNotBlank() && TextMatch.sameArtist(it, h.artist) }
                if (!artistOk) continue
                if (!artistKnown && haveLength && diff > UNKNOWN_ARTIST_LIMIT_SECONDS) continue

                val score = diff + if (h.synced.isNotEmpty()) 0.0 else PLAIN_LYRICS_PENALTY
                if (score < bestScore) {
                    best = h
                    bestScore = score
                    bestGap = diff
                }
            }

            return best?.let {
                PickedHit(
                    hit = it,
                    gapSeconds = bestGap,
                    approximate = seconds > 0.0 && bestGap > EXACT_ENOUGH_SECONDS
                )
            }
        }

        fun parseHit(obj: JSONObject): Hit? {
            val duration = obj.optDouble("duration", 0.0).let { if (it.isNaN()) 0.0 else it }
            val instrumental = obj.optBoolean("instrumental", false)
            return Hit(
                title = optNonNullString(obj, "trackName").orEmpty(),
                artist = optNonNullString(obj, "artistName").orEmpty(),
                duration = duration,
                synced = optNonNullString(obj, "syncedLyrics").orEmpty(),
                plain = optNonNullString(obj, "plainLyrics").orEmpty(),
                instrumental = instrumental
            )
        }

        fun isValidLyricsText(raw: String?): Boolean {
            val trimmed = raw?.trim().orEmpty()
            return trimmed.isNotEmpty() && !trimmed.equals("null", ignoreCase = true)
        }

        fun optNonNullString(obj: JSONObject, key: String): String? {
            if (!obj.has(key) || obj.isNull(key)) return null
            val raw = obj.optString(key, "").trim()
            return raw.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        }
    }
}
