package com.example.data.artwork

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.data.matching.DefaultSongHttpClient
import com.example.data.matching.DisplayNames
import com.example.data.matching.SongHttpClient
import com.example.data.matching.SongQuery
import com.example.data.matching.SongText
import com.example.diagnostics.TempoCoverDiag
import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure port of EchoDeck's `YouTubeCovers.cs`, used ONLY as an opt-in last-resort fallback.
 * - Finds the video ID from the file name / tags / comment, or searches YouTube HTML.
 * - Search hits must match >= 80% of the song's words, be within 12 s of its length, and
 *   must not be karaoke/live/cover/remix unless the file itself is one.
 * - Tries `maxresdefault`, `hq720`, then `hqdefault`, skipping YouTube's grey placeholder (< 3000 bytes).
 * - Crops to a square and strips black bars (both Topic square-inside-16:9 and 4:3 letterbox bars).
 */
class YouTubeCovers(
    private val httpClient: SongHttpClient = DefaultSongHttpClient(),
    private val cropper: (ByteArray) -> ByteArray? = ::cropSquareJpeg
) {
    data class ThumbnailResult(val url: String, val bytes: ByteArray)

    sealed class SearchOutcome {
        data class Found(val videoId: String) : SearchOutcome()
        data object NoMatch : SearchOutcome()
        data class Failed(val reason: String) : SearchOutcome()
    }

    sealed class ThumbOutcome {
        data class Found(val result: ThumbnailResult) : ThumbOutcome()
        data object NotFound : ThumbOutcome()
        data class Failed(val reason: String) : ThumbOutcome()
    }

    suspend fun searchVideoId(artist: String, title: String, seconds: Double): String? {
        return (searchVideoIdWithOutcome(artist, title, seconds) as? SearchOutcome.Found)?.videoId
    }

    suspend fun searchVideoIdWithOutcome(artist: String, title: String, seconds: Double): SearchOutcome {
        val term = "$artist $title".trim()
        if (term.isEmpty()) return SearchOutcome.NoMatch

        val encoded = URLEncoder.encode(term, "UTF-8")
        val url = "https://www.youtube.com/results?hl=en&sp=EgIQAQ%253D%253D&search_query=$encoded"
        val response = httpClient.getText(url, DESKTOP_HEADERS)
        if (response.code !in 200..299 || response.body.isNullOrBlank()) {
            TempoCoverDiag.w("YT search failed code=${response.code} bodyBlank=${response.body.isNullOrBlank()} term='$term'")
            return SearchOutcome.Failed("http_${response.code}")
        }
        if (isUnreadableOrBlockedHtml(response.body)) {
            TempoCoverDiag.w("YT search returned consent/blocked/unreadable HTML len=${response.body.length} term='$term'")
            return SearchOutcome.Failed("unreadable_or_consent_html")
        }

        val id = parseSearchHtml(
            page = response.body,
            artist = artist,
            title = title,
            seconds = seconds
        )
        return if (id != null) {
            TempoCoverDiag.d("YT search matched videoId=$id term='$term'")
            SearchOutcome.Found(id)
        } else {
            TempoCoverDiag.d("YT search yielded no matching video term='$term'")
            SearchOutcome.NoMatch
        }
    }

    suspend fun fetchThumbnail(
        videoId: String,
        isRejectedUrl: (String) -> Boolean = { false }
    ): ThumbnailResult? {
        return (fetchThumbnailWithOutcome(videoId, isRejectedUrl) as? ThumbOutcome.Found)?.result
    }

    suspend fun fetchThumbnailWithOutcome(
        videoId: String,
        isRejectedUrl: (String) -> Boolean = { false }
    ): ThumbOutcome {
        var sawFailure = false
        var lastFailureReason = ""
        for (name in THUMBNAIL_SIZES) {
            val url = "https://i.ytimg.com/vi/$videoId/$name.jpg"
            if (isRejectedUrl(url)) {
                TempoCoverDiag.d("YT thumb skipped bad url=$url")
                continue
            }
            val response = httpClient.getBytes(url, maxBytes = MAX_THUMBNAIL_BYTES, headers = DESKTOP_HEADERS)
            if (response.code == -1 || response.code == 403 || response.code == 429 || response.code >= 500) {
                sawFailure = true
                lastFailureReason = "http_${response.code}"
                TempoCoverDiag.w("YT thumb HTTP error code=${response.code} url=$url")
                continue
            }
            if (response.code !in 200..299) {
                TempoCoverDiag.d("YT thumb absent code=${response.code} url=$url")
                continue
            }
            val data = response.bytes
            if (data == null) {
                sawFailure = true
                lastFailureReason = "null_bytes"
                TempoCoverDiag.w("YT thumb null bytes code=${response.code} url=$url")
                continue
            }
            if (data.size < MIN_THUMBNAIL_BYTES) {
                TempoCoverDiag.d("YT thumb skipped tiny placeholder (${data.size}B) url=$url")
                continue // Skip YouTube's grey placeholder
            }
            val squared = cropper(data)
            if (squared != null && squared.isNotEmpty()) {
                TempoCoverDiag.d("YT thumb success (${squared.size}B) url=$url")
                return ThumbOutcome.Found(ThumbnailResult(url = url, bytes = squared))
            } else {
                TempoCoverDiag.w("YT thumb crop failed (${data.size}B) url=$url")
            }
        }
        return if (sawFailure) {
            ThumbOutcome.Failed(lastFailureReason)
        } else {
            ThumbOutcome.NotFound
        }
    }

    companion object {
        const val MIN_THUMBNAIL_BYTES = 3000
        const val MAX_THUMBNAIL_BYTES = 4 * 1024 * 1024
        private val THUMBNAIL_SIZES = listOf("maxresdefault", "hq720", "hqdefault")
        private val DESKTOP_HEADERS = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36",
            "Accept-Language" to "en-US,en;q=0.9"
        )

        private val ID_IN_NAME = Regex("""\[([A-Za-z0-9_-]{11})]""")
        private val ID_IN_PARENS = Regex("""\(([A-Za-z0-9_-]{11})\)""")
        private val ID_IN_LINK = Regex(
            """(?:youtu\.be/|youtube\.com/(?:watch\?(?:[^ ]*&)?v=|shorts/|embed/))([A-Za-z0-9_-]{11})""",
            RegexOption.IGNORE_CASE
        )
        private val TITLE_IN = Regex(""""title":\{"runs":\[\{"text":"((?:\\.|[^"\\])*)"""")
        private val LENGTH_IN = Regex(""""simpleText":"(\d+(?::\d{2}){1,2})"""")

        fun idFromFile(pathOrTitle: String, comment: String = ""): String? {
            if (pathOrTitle.isNotBlank()) {
                val decoded = runCatching { URLDecoder.decode(pathOrTitle, "UTF-8") }.getOrDefault(pathOrTitle)
                val stem = SongText.fileNameWithoutExtension(decoded)
                ID_IN_NAME.find(stem)?.groupValues?.getOrNull(1)?.let { return it }
                ID_IN_NAME.find(decoded)?.groupValues?.getOrNull(1)?.let { return it }
                ID_IN_PARENS.find(stem)?.groupValues?.getOrNull(1)?.let { return it }
                ID_IN_LINK.find(decoded)?.groupValues?.getOrNull(1)?.let { return it }
            }
            if (comment.isNotBlank()) {
                ID_IN_LINK.find(comment)?.groupValues?.getOrNull(1)?.let { return it }
            }
            return null
        }

        internal fun secondsOf(text: String): Double {
            var total = 0.0
            for (part in text.split(':')) {
                total = total * 60.0 + (part.toDoubleOrNull() ?: 0.0)
            }
            return total
        }

        private fun unescapeJsonString(raw: String): String {
            val withUnicode = Regex("""\\u([0-9a-fA-F]{4})""").replace(raw) { m ->
                m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
            }
            return DisplayNames.decodeHtmlEntities(
                withUnicode
                    .replace("\\\"", "\"")
                    .replace("\\\\", "\\")
                    .replace("\\/", "/")
                    .replace("\\n", "\n")
                    .replace("\\r", "\r")
                    .replace("\\t", "\t")
            )
        }

        fun isUnreadableOrBlockedHtml(page: String): Boolean {
            if (page.isBlank()) return true
            val blockedMarkers = listOf(
                "consent.youtube.com",
                "Before you continue to YouTube",
                "g-recaptcha",
                "/sorry/index",
                "unusual traffic from your computer"
            )
            if (blockedMarkers.any { page.contains(it, ignoreCase = true) }) {
                return true
            }
            val hasResultsPayload = page.contains("ytInitialData") || page.contains("\"videoRenderer\"")
            return !hasResultsPayload
        }

        /**
         * Pure parser over YouTube search HTML results (testable offline with fixture HTML).
         */
        fun parseSearchHtml(
            page: String,
            artist: String,
            title: String,
            seconds: Double
        ): String? {
            if (page.isBlank()) return null
            val query = SongQuery(artist, title, seconds, "$artist $title".trim())
            if (query.clean.isEmpty()) return null

            var bestId: String? = null
            var bestGap = Double.MAX_VALUE

            val chunks = page.split("\"videoRenderer\":{\"videoId\":\"")
            val maxChunks = min(chunks.size - 1, 12)
            for (i in 1..maxChunks) {
                val chunk = chunks[i]
                if (chunk.length < 12) continue
                val id = chunk.substring(0, 11)
                if (!id.matches(Regex("[A-Za-z0-9_-]{11}"))) continue

                val titleMatch = TITLE_IN.find(chunk) ?: continue
                val videoTitle = unescapeJsonString(titleMatch.groupValues[1])
                val videoWords = SongText.tokens(videoTitle)

                val hit = query.clean.count { SongText.containsToken(videoWords, it) }
                val coverage = hit.toDouble() / query.clean.size.toDouble()
                if (coverage < 0.8) {
                    TempoCoverDiag.d("YT candidate $id '$videoTitle' rejected: coverage=${(coverage * 100).toInt()}%")
                    continue
                }
                if (!query.junkWanted && SongText.JUNK.containsMatchIn(videoTitle)) {
                    TempoCoverDiag.d("YT candidate $id '$videoTitle' rejected: junk_marker")
                    continue
                }

                var gap = 0.0
                val lenMatch = LENGTH_IN.find(chunk)
                if (seconds > 0.0 && lenMatch != null) {
                    gap = abs(secondsOf(lenMatch.groupValues[1]) - seconds)
                    if (gap > 12.0) {
                        TempoCoverDiag.d("YT candidate $id '$videoTitle' rejected: duration_gap=${gap.toInt()}s")
                        continue
                    }
                }
                TempoCoverDiag.d("YT candidate $id '$videoTitle' accepted (cov=${(coverage * 100).toInt()}% gap=${gap.toInt()}s)")
                if (gap < bestGap) {
                    bestGap = gap
                    bestId = id
                }
            }
            return bestId
        }

        data class PixelRect(val x: Int, val y: Int, val width: Int, val height: Int)

        /**
         * Pure pixel analyzer matching PC `YouTubeCovers.ArtworkBounds`:
         * Finds a roughly square picture (`0.85..1.18`) inside dark bars (`r+g+b <= 84`, >=97% dark, >3% margin).
         */
        fun detectArtworkBounds(
            width: Int,
            height: Int,
            pixelsArgb: IntArray
        ): PixelRect? {
            if (width < 64 || height < 64 || pixelsArgb.size < width * height) return null

            fun isDark(x: Int, y: Int): Boolean {
                val c = pixelsArgb[y * width + x]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                return (r + g + b) <= 3 * 28
            }

            fun columnDark(x: Int, y0: Int, y1: Int): Boolean {
                var dark = 0
                var total = 0
                var y = y0
                while (y <= y1) {
                    total++
                    if (isDark(x, y)) dark++
                    y += 3
                }
                return total > 0 && dark >= total * 0.97
            }

            fun rowDark(y: Int, x0: Int, x1: Int): Boolean {
                var dark = 0
                var total = 0
                var x = x0
                while (x <= x1) {
                    total++
                    if (isDark(x, y)) dark++
                    x += 3
                }
                return total > 0 && dark >= total * 0.97
            }

            var left = 0
            var right = width - 1
            var top = 0
            var bottom = height - 1
            while (left < right && columnDark(left, 0, height - 1)) left++
            while (right > left && columnDark(right, 0, height - 1)) right--
            while (top < bottom && rowDark(top, left, right)) top++
            while (bottom > top && rowDark(bottom, left, right)) bottom--

            val cw = right - left + 1
            val ch = bottom - top + 1
            val hasBars = left > width * 0.03 ||
                width - 1 - right > width * 0.03 ||
                top > height * 0.03 ||
                height - 1 - bottom > height * 0.03
            val aspect = cw.toDouble() / max(1, ch).toDouble()
            if (!hasBars || cw < width * 0.3 || ch < height * 0.3 || aspect < 0.85 || aspect > 1.18) {
                return null
            }

            val trim = 2
            return PixelRect(
                x = (left + trim).coerceIn(0, width - 1),
                y = (top + trim).coerceIn(0, height - 1),
                width = max(16, cw - 2 * trim).coerceAtMost(width - left - trim),
                height = max(16, ch - 2 * trim).coerceAtMost(height - top - trim)
            )
        }

        /** Computes the square crop region for a 16:9 or 4:3 letterboxed YouTube thumbnail. */
        fun computeSquareCropRect(width: Int, height: Int, pixelsArgb: IntArray?): PixelRect {
            val art = if (pixelsArgb != null) detectArtworkBounds(width, height, pixelsArgb) else null
            return if (art != null) {
                val side = min(art.width, art.height)
                PixelRect(
                    x = (art.x + (art.width - side) / 2).coerceIn(0, width - side),
                    y = (art.y + (art.height - side) / 2).coerceIn(0, height - side),
                    width = side,
                    height = side
                )
            } else {
                val pictureHeight = if (width.toDouble() / height.toDouble() < 1.5) {
                    (width * 9.0 / 16.0).toInt()
                } else {
                    height
                }
                val side = min(pictureHeight, width).coerceAtLeast(1)
                PixelRect(
                    x = ((width - side) / 2).coerceAtLeast(0),
                    y = ((height - side) / 2).coerceAtLeast(0),
                    width = side,
                    height = side
                )
            }
        }

        fun cropSquareJpeg(data: ByteArray): ByteArray? {
            return runCatching {
                val src = BitmapFactory.decodeByteArray(data, 0, data.size) ?: return@runCatching null
                val w = src.width
                val h = src.height
                if (w < 64 || h < 64) {
                    if (!src.isRecycled) src.recycle()
                    return@runCatching null
                }

                val pixels = IntArray(w * h)
                src.getPixels(pixels, 0, w, 0, 0, w, h)
                val area = computeSquareCropRect(w, h, pixels)

                val cropped = Bitmap.createBitmap(src, area.x, area.y, area.width, area.height)
                val targetSize = min(area.width, 600)
                val scaled = if (cropped.width > targetSize) {
                    Bitmap.createScaledBitmap(cropped, targetSize, targetSize, true)
                } else {
                    cropped
                }
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 92, out)
                if (scaled !== cropped && !scaled.isRecycled) scaled.recycle()
                if (cropped !== src && !cropped.isRecycled) cropped.recycle()
                if (!src.isRecycled) src.recycle()
                out.toByteArray().takeIf { it.isNotEmpty() }
            }.getOrNull()
        }
    }
}
