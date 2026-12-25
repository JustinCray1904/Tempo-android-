package com.example.data.lyrics

import android.content.Context
import android.net.Uri
import com.example.data.cache.TempoAssetCache
import com.example.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

sealed class LyricsFetchResult {
    data class Success(val lyrics: TrackLyrics) : LyricsFetchResult()
    data class Offline(val message: String = TempoAssetCache.OFFLINE_ERROR_MESSAGE) : LyricsFetchResult()
    data class NotFound(val message: String = "No lyrics found online for this track") : LyricsFetchResult()
}

/**
 * Encrypted, strictly-manual-network lyrics repository:
 * - On track load (`allowNetwork = false`), checks ONLY sibling `.lrc`/`.txt` files and
 *   encrypted `filesDir/lyrics/{contentHash}.tempo`.
 * - Network lookup against LRCLIB (`User-Agent: TempoAndroid/1.0`) happens ONLY when the user
 *   explicitly triggers Search / Refetch (`allowNetwork = true`).
 * - Importing a `.lrc`/`.txt` file via `OpenDocument` stores it encrypted in `.tempo`.
 */
class LyricsRepository(
    private val context: Context,
    private val assetCache: TempoAssetCache = TempoAssetCache(context)
) {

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

        if (!TempoAssetCache.isOnline(context)) {
            return@withContext LyricsFetchResult.Offline()
        }

        // 4. Explicit manual online query (LRCLIB API)
        val onlineContent = fetchFromLrclib(
            title = effectiveTitle,
            artist = effectiveArtist,
            durationSeconds = (track.durationMs / 1000L).toInt()
        )

        if (onlineContent != null && isValidLyricsText(onlineContent)) {
            val lines = LrcParser.parse(onlineContent)
            if (lines.isNotEmpty()) {
                assetCache.writeLyrics(contentHash, onlineContent)
                return@withContext LyricsFetchResult.Success(
                    TrackLyrics(
                        trackUri = track.uri,
                        title = effectiveTitle,
                        artist = effectiveArtist,
                        isSynced = lines.any { it.timeMs >= 0L },
                        lines = lines,
                        source = LyricsSource.LRCLIB_ONLINE
                    )
                )
            }
        }

        LyricsFetchResult.NotFound()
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
        // Clean up any legacy plaintext .lrc file created by earlier versions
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

    internal fun findSiblingLyricsFile(uriString: String): File? {
        return runCatching {
            val uri = Uri.parse(uriString)
            val audioPath: String? = when (uri.scheme) {
                "file" -> uri.path
                "content" -> {
                    // Query MediaStore DATA column where permissions allow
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
        // Strip noise words like official, audio, video, but keep "remix"
        val noNoise = raw.replace(Regex("(?i)\\b(official|music|video|audio|lyric|lyrics|hd|4k|hq)\\b"), "")
        // When removing bracketed text [ ... ] or ( ... ), preserve (Remix) or [Remix]
        val preserved = noNoise.replace(Regex("(?i)[\\[\\(](?![^\\]\\)]*\\bremix\\b).*?[\\]\\)]"), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
        return preserved.ifBlank { raw.trim() }
    }

    internal fun cleanTrackArtist(raw: String): String {
        if (raw.equals("<unknown>", ignoreCase = true) || raw.equals("Unknown Artist", ignoreCase = true) || raw.isBlank()) return ""
        return raw.split(Regex("[,&/]|\\bfeat\\.?|\\bft\\.?"), limit = 2).firstOrNull()?.trim() ?: raw.trim()
    }

    private fun tokenOverlap(s1: String, s2: String): Float {
        val t1 = s1.lowercase().split(Regex("[^\\p{L}\\p{N}\\p{M}]+")).filter { it.isNotBlank() }.toSet()
        val t2 = s2.lowercase().split(Regex("[^\\p{L}\\p{N}\\p{M}]+")).filter { it.isNotBlank() }.toSet()
        if (t1.isEmpty() || t2.isEmpty()) return 0f
        val common = t1.intersect(t2).size
        return common.toFloat() / t1.size.toFloat()
    }

    internal fun pickBestSearchLyrics(
        searchJson: String,
        expectedTitle: String,
        expectedArtist: String,
        durationSeconds: Int
    ): String? {
        return runCatching {
            val array = JSONArray(searchJson)
            val cleanExpectedTitle = cleanTrackTitle(expectedTitle)
            val cleanExpectedArtist = cleanTrackArtist(expectedArtist)

            var bestSynced: String? = null
            var bestPlain: String? = null
            var bestScore = -1

            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val trackName = optNonNullString(item, "trackName") ?: ""
                val artistName = optNonNullString(item, "artistName") ?: ""
                val duration = item.optInt("duration", 0)

                // 1. Verify Title match
                val cleanCandTitle = cleanTrackTitle(trackName)
                val titleFuzzy = com.example.util.FuzzySearch.score(cleanExpectedTitle, cleanCandTitle)
                val titleOverlap = tokenOverlap(cleanExpectedTitle, cleanCandTitle)
                val titleMatches = titleFuzzy >= 500 || titleOverlap >= 0.6f ||
                    cleanCandTitle.contains(cleanExpectedTitle, ignoreCase = true) ||
                    cleanExpectedTitle.contains(cleanCandTitle, ignoreCase = true)
                if (!titleMatches) {
                    continue // Title mismatch, reject candidate
                }

                // 2. Verify Artist match if expectedArtist provided
                if (cleanExpectedArtist.isNotBlank()) {
                    val cleanCandArtist = cleanTrackArtist(artistName)
                    val artistFuzzy = com.example.util.FuzzySearch.score(cleanExpectedArtist, cleanCandArtist)
                    val artistOverlap = tokenOverlap(cleanExpectedArtist, cleanCandArtist)
                    val artistMatches = artistFuzzy >= 450 || artistOverlap >= 0.5f ||
                        cleanCandArtist.contains(cleanExpectedArtist, ignoreCase = true) ||
                        cleanExpectedArtist.contains(cleanCandArtist, ignoreCase = true)
                    if (!artistMatches) {
                        continue // Artist mismatch, reject candidate
                    }
                }

                // 3. Verify Duration proximity if durationSeconds > 0
                if (durationSeconds > 0 && duration > 0) {
                    val diff = kotlin.math.abs(duration - durationSeconds)
                    if (diff > 25) { // reject if duration differs by more than 25 seconds
                        continue
                    }
                }

                // Score candidate
                var score = (titleOverlap * 100).toInt() + (if (cleanExpectedArtist.isNotBlank()) (tokenOverlap(cleanExpectedArtist, artistName) * 50).toInt() else 0)
                if (durationSeconds > 0 && duration > 0) {
                    val diff = kotlin.math.abs(duration - durationSeconds)
                    score += (25 - diff).coerceAtLeast(0)
                }

                val synced = optNonNullString(item, "syncedLyrics")
                val plain = optNonNullString(item, "plainLyrics")

                if (synced != null && score > bestScore) {
                    bestScore = score
                    bestSynced = synced
                } else if (plain != null && bestSynced == null && score > bestScore) {
                    bestScore = score
                    bestPlain = plain
                }
            }

            bestSynced ?: bestPlain
        }.getOrNull()
    }

    private fun fetchFromLrclib(title: String, artist: String, durationSeconds: Int): String? {
        val getUrl = buildString {
            append("https://lrclib.net/api/get?")
            append("track_name=").append(URLEncoder.encode(title, "UTF-8"))
            if (artist.isNotBlank()) {
                append("&artist_name=").append(URLEncoder.encode(artist, "UTF-8"))
            }
            if (durationSeconds > 0) {
                append("&duration=").append(durationSeconds)
            }
        }

        val directJson = httpGet(getUrl)
        if (directJson != null) {
            val lyrics = extractLyricsFromJson(directJson)
            if (!lyrics.isNullOrBlank()) return lyrics
        }

        val query = if (artist.isNotBlank()) "$title $artist" else title
        val searchUrl = "https://lrclib.net/api/search?q=${URLEncoder.encode(query, "UTF-8")}"
        val searchJson = httpGet(searchUrl) ?: return null
        return pickBestSearchLyrics(searchJson, title, artist, durationSeconds)
    }

    internal fun extractLyricsFromJson(jsonStr: String): String? {
        return runCatching {
            val obj = JSONObject(jsonStr)
            val synced = optNonNullString(obj, "syncedLyrics")
            if (synced != null) return@runCatching synced
            val plain = optNonNullString(obj, "plainLyrics")
            if (plain != null) return@runCatching plain
            null
        }.getOrNull()
    }

    companion object {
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

    private fun httpGet(urlStr: String): String? {
        return runCatching {
            val url = URL(urlStr)
            val conn = url.openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 6000
                conn.readTimeout = 8000
                conn.setRequestProperty("User-Agent", "TempoAndroid/1.0")
                conn.requestMethod = "GET"

                if (conn.responseCode in 200..299) {
                    conn.inputStream.bufferedReader().use { it.readText() }
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}
