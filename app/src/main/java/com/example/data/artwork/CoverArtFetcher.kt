package com.example.data.artwork

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.data.cache.TempoAssetCache
import com.example.data.model.Track
import com.example.util.FuzzySearch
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

        val itunesQuery = overrideQuery?.trim()?.ifBlank { null }
            ?: buildSearchQuery(track.title, track.artist, forYouTubeFallback = false)
        val youtubeQuery = overrideQuery?.trim()?.ifBlank { null }
            ?: buildSearchQuery(track.title, track.artist, forYouTubeFallback = true)

        // 1. iTunes Search API (600x600 square) with strict title-match verification
        val expectedTitle = if (overrideQuery.isNullOrBlank()) {
            cleanQuery(track.title).ifBlank { track.title }
        } else {
            cleanQuery(overrideQuery).ifBlank { overrideQuery.trim() }
        }
        val expectedArtist = if (overrideQuery.isNullOrBlank()) cleanArtistName(track.artist) else ""

        val itunesBytes = if (itunesQuery.isNotBlank()) {
            fetchFromItunes(itunesQuery, expectedTitle = expectedTitle, expectedArtist = expectedArtist)
        } else null
        if (itunesBytes != null) {
            val squared = centerCropSquareJpeg(itunesBytes)
            if (squared != null) {
                assetCache.writeCoverBytes(contentHash, squared)
                return@withContext CoverArtFetchResult.Success(squared, "iTunes")
            }
        }

        // 2. YouTube 11-char ID in raw title/filename OR search scrape fallback
        val directYtId = extractYouTubeVideoId(track.title) ?: extractYouTubeVideoId(track.uri)
        val ytId = directYtId ?: if (youtubeQuery.isNotBlank()) {
            scrapeBestYouTubeVideoId(youtubeQuery, expectedTitle, expectedArtist)
        } else null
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

    private fun fetchFromItunes(
        query: String,
        expectedTitle: String,
        expectedArtist: String
    ): ByteArray? {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val jsonStr = httpGetText("https://itunes.apple.com/search?term=$encoded&entity=song&limit=8") ?: return null
        val artworkUrl = pickBestItunesArtworkUrl(
            jsonStr = jsonStr,
            expectedTitle = expectedTitle,
            expectedArtist = expectedArtist
        ) ?: return null
        if (!artworkUrl.startsWith("https://")) return null
        return httpGetBytes(artworkUrl)
    }

    private fun scrapeBestYouTubeVideoId(
        query: String,
        expectedTitle: String,
        expectedArtist: String
    ): String? {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val html = httpGetText(
            urlStr = "https://www.youtube.com/results?search_query=$encoded",
            useDesktopHeaders = true
        ) ?: return null
        return pickBestYouTubeVideoId(html, expectedTitle = expectedTitle, expectedArtist = expectedArtist)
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

    private fun httpGetText(urlStr: String, useDesktopHeaders: Boolean = false): String? {
        val bytes = httpGetBytes(urlStr, useDesktopHeaders = useDesktopHeaders) ?: return null
        return bytes.toString(Charsets.UTF_8)
    }

    private fun httpGetBytes(urlStr: String, useDesktopHeaders: Boolean = false): ByteArray? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 8000
                requestMethod = "GET"
                if (useDesktopHeaders) {
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
                    )
                    setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                } else {
                    setRequestProperty("User-Agent", "TempoAndroid/1.0")
                }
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

    companion object {
        private const val MAX_DOWNLOAD_BYTES = 4 * 1024 * 1024
        private val YT_BRACKET_ID_REGEX = Regex("[\\[\\(]([a-zA-Z0-9_-]{11})[\\]\\)]")
        private val VIDEO_RENDERER_ID_REGEX = Regex("\"videoRenderer\"\\s*:\\s*\\{\\s*\"videoId\"\\s*:\\s*\"([a-zA-Z0-9_-]{11})\"")
        private val VIDEO_ID_JSON_REGEX = Regex("\"videoId\"\\s*:\\s*\"([a-zA-Z0-9_-]{11})\"")
        private val FILE_EXT_REGEX = Regex("(?i)\\.(mp3|m4a|flac|wav|ogg|opus|aac|wma)$")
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
        private val JUNK_ARTIST_EXACT = setOf(
            "<unknown>", "unknown", "unknown artist", "local file", "music", "download", "downloads",
            "audio", "y2mate", "y2mate.com", "justnaija", "justnaija.com",
            "latestnaijamusic", "latestnaijamusic.com", "bazenation", "bazenation.com",
            "naijalord", "naijalord.com.ng", "soundcitiz", "soundcitiz.com", "various artists"
        )
        private val SPAM_YOUTUBE_TITLE_TERMS = listOf("y2mate", "downloader", "download video", "converter")
        private val EMPTY_BRACKETS_REGEX = Regex("[\\[\\(]\\s*[\\]\\)]")
        private val RENDERER_TITLE_REGEX = Regex("\"title\"\\s*:\\s*\\{\\s*(?:\"runs\"\\s*:\\s*\\[\\s*\\{\\s*\"text\"\\s*:\\s*\"([^\"]+)\"|\"simpleText\"\\s*:\\s*\"([^\"]+)\")")
        private val FEAT_SEGMENT_REGEX = Regex("(?i)\\s*[\\(\\[]?\\b(?:feat\\.?|ft\\.?)\\b[^\\)\\]]*[\\)\\]]?")
        private val TITLE_NOISE_TOKENS = setOf("official", "audio", "video", "music", "lyric", "lyrics", "visualizer", "hd", "4k", "hq", "mv")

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
            val trimmed = rawArtist.trim()
            if (trimmed.isBlank()) return ""
            val lower = trimmed.lowercase()
            if (lower in JUNK_ARTIST_EXACT) return ""
            val primaryArtist = trimmed
                .split(Regex("[,&/]|\\bfeat\\.?|\\bft\\.?"), limit = 2)
                .firstOrNull()
                .orEmpty()
            val cleaned = cleanQuery(primaryArtist)
            return if (cleaned.lowercase() in JUNK_ARTIST_EXACT || cleaned.length < 2) "" else cleaned
        }

        fun buildSearchQuery(
            trackTitle: String,
            trackArtist: String,
            forYouTubeFallback: Boolean = false
        ): String {
            val title = cleanQuery(trackTitle).ifBlank {
                trackTitle.replace(FILE_EXT_REGEX, "")
                    .replace(SITE_TAG_REGEX, " ")
                    .replace(DOMAIN_TAG_REGEX, " ")
                    .replace(Regex("\\s{2,}"), " ")
                    .trim()
            }
            val artist = cleanArtistName(trackArtist)
            if (artist.isBlank()) {
                return if (forYouTubeFallback && title.isNotBlank()) "$title official audio" else title
            }
            return listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        }

        private fun extractRendererTitle(snippet: String): String? {
            val m = RENDERER_TITLE_REGEX.find(snippet) ?: return null
            val raw = m.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
                ?: m.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }
                ?: return null
            return raw
                .replace("\\u0026", "&")
                .replace("\\u0027", "'")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
                .trim()
        }

        private fun normalizeMatchTokens(raw: String): List<String> {
            return raw
                .lowercase()
                .replace("'", "")
                .replace("\u2019", "")
                .split(Regex("[^a-z0-9]+"))
                .filter { it.isNotBlank() }
        }

        private const val MIN_TITLE_OVERLAP = 0.70f

        private fun tokenMatches(word: String, candidateTokens: List<String>): Boolean {
            return candidateTokens.any { tok ->
                tok == word ||
                    (word.length >= 4 && tok.length >= 4 && (
                        tok == "${word}s" || word == "${tok}s" ||
                            tok == "${word}es" || word == "${tok}es" ||
                            tok == "${word}in" || word == "${tok}in" ||
                            tok == "${word}ing" || word == "${tok}ing"
                        )) ||
                    (word.length >= 6 && FuzzySearch.score(word, tok) >= 500)
            }
        }

        private fun scoreStrictTitleCandidate(
            candidateTitle: String?,
            candidateArtist: String?,
            expectedTitle: String,
            expectedArtist: String,
            requireArtistMatchInCombinedTitle: Boolean = false
        ): Int? {
            if (expectedTitle.isBlank()) return 100
            if (candidateTitle.isNullOrBlank()) return null

            val lowerTitle = candidateTitle.lowercase()
            if (SPAM_YOUTUBE_TITLE_TERMS.any { lowerTitle.contains(it) }) return null

            val strippedExpected = cleanQuery(expectedTitle.replace(FEAT_SEGMENT_REGEX, " "))
                .ifBlank { cleanQuery(expectedTitle) }
                .ifBlank { expectedTitle.trim() }
            val expectedTokens = normalizeMatchTokens(strippedExpected)
                .filterNot { it in TITLE_NOISE_TOKENS }
                .distinct()
            if (expectedTokens.isEmpty()) return 100

            val significantWords = expectedTokens.filter { it.length >= 2 }.ifEmpty { expectedTokens }
            val coreWords = expectedTokens.filter { it.length >= 3 }.ifEmpty { significantWords }

            val strippedCandidate = cleanQuery(candidateTitle.replace(FEAT_SEGMENT_REGEX, " "))
                .ifBlank { cleanQuery(candidateTitle) }
                .ifBlank { candidateTitle }
            val candidateTokens = normalizeMatchTokens(strippedCandidate).ifEmpty {
                normalizeMatchTokens(candidateTitle)
            }
            if (candidateTokens.isEmpty()) return null

            val sigMatches = significantWords.count { tokenMatches(it, candidateTokens) }
            val coreMatches = coreWords.count { tokenMatches(it, candidateTokens) }

            val sigOverlap = sigMatches.toFloat() / significantWords.size.toFloat()
            val coreOverlap = coreMatches.toFloat() / coreWords.size.toFloat()

            // Strict title match gate: never fall back to artist-only or single partial-word hits
            if (sigOverlap < MIN_TITLE_OVERLAP || coreOverlap < MIN_TITLE_OVERLAP) {
                return null
            }

            val artistTokens = normalizeMatchTokens(expectedArtist).filter { it.length >= 2 }
            val artistHaystackTokens = normalizeMatchTokens(candidateArtist.orEmpty()) + candidateTokens
            val artistMatched = artistTokens.isNotEmpty() && artistTokens.any { tokenMatches(it, artistHaystackTokens) }
            if (requireArtistMatchInCombinedTitle && significantWords.size == 1 && significantWords[0].length <= 4 &&
                artistTokens.isNotEmpty() && !artistMatched
            ) {
                return null
            }

            val fuzzyTitleScore = FuzzySearch.score(strippedExpected, strippedCandidate)
            var totalScore = (coreOverlap * 600f).toInt() + (sigOverlap * 240f).toInt() + (fuzzyTitleScore / 2)

            if (artistMatched) totalScore += 200
            if (lowerTitle.contains("official audio") || lowerTitle.contains("official")) totalScore += 60
            if (lowerTitle.contains("remix") && !expectedTitle.contains("remix", ignoreCase = true)) totalScore -= 50
            if (lowerTitle.contains("slowed") && !expectedTitle.contains("slowed", ignoreCase = true)) totalScore -= 70
            if (lowerTitle.contains("cover") && !expectedTitle.contains("cover", ignoreCase = true)) totalScore -= 80

            return totalScore.coerceAtLeast(1)
        }

        fun pickBestItunesArtworkUrl(
            jsonStr: String,
            expectedTitle: String,
            expectedArtist: String = ""
        ): String? {
            if (jsonStr.isBlank()) return null
            return runCatching {
                val results = JSONObject(jsonStr).optJSONArray("results") ?: return@runCatching null
                var bestUrl: String? = null
                var bestScore = Int.MIN_VALUE
                val limit = min(results.length(), 10)
                for (i in 0 until limit) {
                    val item = results.optJSONObject(i) ?: continue
                    val raw100 = item.optString("artworkUrl100").takeIf { it.isNotBlank() } ?: continue
                    val trackName = item.optString("trackName")
                    val artistName = item.optString("artistName")
                    val score = scoreStrictTitleCandidate(
                        candidateTitle = trackName,
                        candidateArtist = artistName,
                        expectedTitle = expectedTitle,
                        expectedArtist = expectedArtist,
                        requireArtistMatchInCombinedTitle = false
                    ) ?: continue
                    if (score > bestScore) {
                        bestScore = score
                        bestUrl = raw100
                            .replace("100x100bb", "600x600bb")
                            .replace("100x100", "600x600")
                    }
                }
                bestUrl
            }.getOrNull()
        }

        private fun scoreYouTubeCandidate(
            videoTitle: String?,
            expectedTitle: String,
            expectedArtist: String
        ): Int? = scoreStrictTitleCandidate(
            candidateTitle = videoTitle,
            candidateArtist = null,
            expectedTitle = expectedTitle,
            expectedArtist = expectedArtist,
            requireArtistMatchInCombinedTitle = true
        )

        private fun isSpamYouTubeSnippet(snippet: String): Boolean {
            val titleText = extractRendererTitle(snippet)?.lowercase()
            val haystack = titleText ?: snippet.lowercase()
            return SPAM_YOUTUBE_TITLE_TERMS.any { haystack.contains(it) }
        }

        fun pickBestYouTubeVideoId(
            html: String,
            expectedTitle: String = "",
            expectedArtist: String = ""
        ): String? {
            if (html.isBlank()) return null
            val rendererMatches = VIDEO_RENDERER_ID_REGEX.findAll(html).take(16).toList()
            var bestId: String? = null
            var bestScore = Int.MIN_VALUE
            var validInspected = 0

            for (i in rendererMatches.indices) {
                val match = rendererMatches[i]
                val id = match.groupValues.getOrNull(1) ?: continue
                val prefixStart = (match.range.first - 80).coerceAtLeast(0)
                val nextRendererStart = rendererMatches.getOrNull(i + 1)?.range?.first ?: html.length
                val end = min(nextRendererStart, (match.range.last + 2200).coerceAtMost(html.length))
                val contextWindow = html.substring(prefixStart, end)
                val rendererBody = html.substring(match.range.first, end)
                val isShort = contextWindow.contains("\"/shorts/$id", ignoreCase = true) ||
                    contextWindow.contains("\"reelItemRenderer\"", ignoreCase = true)
                if (isShort || isSpamYouTubeSnippet(rendererBody)) continue

                validInspected++
                if (expectedTitle.isBlank()) return id

                val videoTitle = extractRendererTitle(rendererBody)
                val score = scoreYouTubeCandidate(videoTitle, expectedTitle, expectedArtist)
                if (score != null && score > bestScore) {
                    bestScore = score
                    bestId = id
                }
                if (validInspected >= 8) break
            }

            if (bestId != null) return bestId
            if (expectedTitle.isNotBlank()) return null

            // Fallback (only when no expectedTitle was supplied): scan general videoId occurrences
            for (match in VIDEO_ID_JSON_REGEX.findAll(html)) {
                val id = match.groupValues.getOrNull(1) ?: continue
                val start = (match.range.first - 60).coerceAtLeast(0)
                val end = (match.range.last + 300).coerceAtMost(html.length)
                val snippet = html.substring(start, end)
                if (!snippet.contains("/shorts/$id", ignoreCase = true) && !isSpamYouTubeSnippet(snippet)) {
                    return id
                }
            }
            return null
        }

        fun extractYouTubeVideoId(raw: String): String? {
            if (raw.isBlank()) return null
            val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            return YT_BRACKET_ID_REGEX.find(decoded)?.groupValues?.getOrNull(1)
        }
    }
}
