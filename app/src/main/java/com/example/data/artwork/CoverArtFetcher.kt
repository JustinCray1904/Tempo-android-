package com.example.data.artwork

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.data.cache.TempoAssetCache
import com.example.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.min

sealed class CoverArtFetchResult {
    data class Success(val jpegBytes: ByteArray, val sourceLabel: String) : CoverArtFetchResult()
    data class Offline(val message: String = TempoAssetCache.OFFLINE_ERROR_MESSAGE) : CoverArtFetchResult()
    data class NotFound(val message: String = "No cover art found online") : CoverArtFetchResult()
}

/**
 * Encrypted, strictly-manual online cover art fetcher:
 * 1. Local artwork URI / encrypted `.tempo` cache checked automatically with zero network calls.
 * 2. Online fetch runs ONLY when the user explicitly triggers Find / Refetch:
 *    - Checks [TempoAssetCache.isOnline] first.
 *    - Queries iTunes Search API (`artworkUrl100` upgraded to `600x600`).
 *    - Falls back to YouTube 11-char ID extracted from track title/filename or first YouTube search `videoId`
 *      (`maxresdefault.jpg` fallback `hqdefault.jpg`).
 *    - Center-crops any fetched thumbnail to a crisp 1:1 square JPEG and saves encrypted into
 *      `filesDir/artwork/{contentHash}.tempo`.
 */
class CoverArtFetcher(
    private val context: Context,
    private val assetCache: TempoAssetCache = TempoAssetCache(context)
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

    suspend fun fetchAndCacheCover(
        track: Track,
        contentHash: String,
        overrideQuery: String? = null
    ): CoverArtFetchResult = withContext(Dispatchers.IO) {
        if (!TempoAssetCache.isOnline(context)) {
            return@withContext CoverArtFetchResult.Offline()
        }

        val cleanTitle = cleanQuery(track.title)
        val cleanArtist = track.artist
            .takeUnless { it.equals("<unknown>", ignoreCase = true) || it.equals("Unknown Artist", ignoreCase = true) || it.equals("Local File", ignoreCase = true) }
            ?.split(Regex("[,&/]|\\bfeat\\.?|\\bft\\.?"), limit = 2)
            ?.firstOrNull()
            ?.trim()
            .orEmpty()
        val searchQuery = overrideQuery?.trim()?.ifBlank { null }
            ?: listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" ").ifBlank { track.title }

        // 1. iTunes Search API (600x600 square)
        val itunesBytes = fetchFromItunes(searchQuery)
        if (itunesBytes != null) {
            val squared = centerCropSquareJpeg(itunesBytes)
            if (squared != null) {
                assetCache.writeCoverBytes(contentHash, squared)
                return@withContext CoverArtFetchResult.Success(squared, "iTunes")
            }
        }

        // 2. YouTube 11-char ID in raw title/filename OR search scrape fallback
        val directYtId = extractYouTubeVideoId(track.title) ?: extractYouTubeVideoId(track.uri)
        val ytId = directYtId ?: scrapeFirstYouTubeVideoId(searchQuery)
        if (ytId != null) {
            val ytBytes = fetchYouTubeThumbnail(ytId)
            if (ytBytes != null) {
                val squared = centerCropSquareJpeg(ytBytes)
                if (squared != null) {
                    assetCache.writeCoverBytes(contentHash, squared)
                    return@withContext CoverArtFetchResult.Success(squared, "YouTube")
                }
            }
        }

        CoverArtFetchResult.NotFound()
    }

    private fun fetchFromItunes(query: String): ByteArray? {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val jsonStr = httpGetText("https://itunes.apple.com/search?term=$encoded&entity=song&limit=5") ?: return null
        val artworkUrl = runCatching {
            val results = JSONObject(jsonStr).optJSONArray("results") ?: return@runCatching null
            if (results.length() == 0) return@runCatching null
            val first = results.getJSONObject(0)
            val raw100 = first.optString("artworkUrl100").takeIf { it.isNotBlank() } ?: return@runCatching null
            raw100.replace("100x100bb", "600x600bb")
                .replace("100x100", "600x600")
        }.getOrNull() ?: return null
        if (!artworkUrl.startsWith("https://")) return null
        return httpGetBytes(artworkUrl)
    }

    private fun scrapeFirstYouTubeVideoId(query: String): String? {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val html = httpGetText("https://www.youtube.com/results?search_query=$encoded") ?: return null
        return VIDEO_ID_JSON_REGEX.find(html)?.groupValues?.getOrNull(1)
    }

    private fun fetchYouTubeThumbnail(videoId: String): ByteArray? {
        val maxRes = httpGetBytes("https://i.ytimg.com/vi/$videoId/maxresdefault.jpg")
        if (maxRes != null && maxRes.size > 4096) return maxRes
        return httpGetBytes("https://i.ytimg.com/vi/$videoId/hqdefault.jpg")
    }

    private fun centerCropSquareJpeg(rawBytes: ByteArray): ByteArray? {
        return runCatching {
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

    private fun httpGetText(urlStr: String): String? {
        val bytes = httpGetBytes(urlStr) ?: return null
        return bytes.toString(Charsets.UTF_8)
    }

    private fun httpGetBytes(urlStr: String): ByteArray? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 8000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "TempoAndroid/1.0")
            }
            try {
                if (conn.responseCode in 200..299) {
                    conn.inputStream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > MAX_DOWNLOAD_BYTES) return null
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    }
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun cleanQuery(raw: String): String {
        return raw.replace(Regex("(?i)\\b(official|music|video|audio|lyric|lyrics|hd|4k|hq|mv)\\b"), "")
            .replace(Regex("[\\[\\(][a-zA-Z0-9_-]{11}[\\]\\)]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { raw.trim() }
    }

    companion object {
        private const val MAX_DOWNLOAD_BYTES = 4 * 1024 * 1024
        private val YT_BRACKET_ID_REGEX = Regex("[\\[\\(]([a-zA-Z0-9_-]{11})[\\]\\)]")
        private val VIDEO_ID_JSON_REGEX = Regex("\"videoId\"\\s*:\\s*\"([a-zA-Z0-9_-]{11})\"")

        fun extractYouTubeVideoId(raw: String): String? {
            if (raw.isBlank()) return null
            val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            return YT_BRACKET_ID_REGEX.find(decoded)?.groupValues?.getOrNull(1)
        }
    }
}
