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

    private fun findSiblingLyricsFile(uriString: String): File? {
        return runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme != "file") return null
            val path = uri.path ?: return null
            val audioFile = File(path)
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

    private fun cleanTrackTitle(raw: String): String {
        return raw.replace(Regex("(?i)\\b(official|music|video|audio|lyric|lyrics|remix|hd|4k|hq)\\b"), "")
            .replace(Regex("[\\[\\(].*?[\\]\\)]"), "")
            .trim()
            .ifBlank { raw.trim() }
    }

    private fun cleanTrackArtist(raw: String): String {
        if (raw.equals("<unknown>", ignoreCase = true) || raw.equals("Unknown Artist", ignoreCase = true) || raw.isBlank()) return ""
        return raw.split(Regex("[,&/]|\\bfeat\\.?|\\bft\\.?"), limit = 2).firstOrNull()?.trim() ?: raw.trim()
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

        return runCatching {
            val array = JSONArray(searchJson)
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val synced = optNonNullString(item, "syncedLyrics")
                if (synced != null) return@runCatching synced
            }
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val plain = optNonNullString(item, "plainLyrics")
                if (plain != null) return@runCatching plain
            }
            null
        }.getOrNull()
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
