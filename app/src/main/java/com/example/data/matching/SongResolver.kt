package com.example.data.matching

import com.example.diagnostics.TempoCoverDiag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Resolved song identity shared by both lyrics and cover lookups.
 * [verified] is true when Deezer or iTunes matched the track.
 * [answered] is true when at least one catalogue responded (so empty results are real).
 */
data class SongIdentity(
    val artist: String,
    val title: String,
    val album: String,
    val seconds: Double,
    val coverUrls: List<String>,
    val verified: Boolean,
    val answered: Boolean
) {
    val titleBare: String
        get() {
            val bare = SongText.stripBrackets(title)
            return bare.ifEmpty { title }
        }
}

data class SongHttpResponse(
    val code: Int,
    val body: String?,
    val retryAfterSeconds: Double? = null
)

data class SongHttpBytesResponse(
    val code: Int,
    val bytes: ByteArray?
)

/** Injectable HTTP abstraction so unit tests run 100% offline with saved JSON/HTML fixtures. */
interface SongHttpClient {
    suspend fun getText(url: String, headers: Map<String, String> = emptyMap()): SongHttpResponse
    suspend fun getBytes(
        url: String,
        maxBytes: Int,
        headers: Map<String, String> = emptyMap()
    ): SongHttpBytesResponse
}

class DefaultSongHttpClient(
    private val connectTimeoutMs: Int = 6000,
    private val readTimeoutMs: Int = 8000,
    private val defaultUserAgent: String = "Tempo/1.0 (Android media player)"
) : SongHttpClient {

    override suspend fun getText(
        url: String,
        headers: Map<String, String>
    ): SongHttpResponse = withContext(Dispatchers.IO) {
        val conn = openConnection(url, headers)
        try {
            val code = conn.responseCode
            val retryAfter = parseRetryAfter(conn.getHeaderField("Retry-After"))
            if (code in 200..299) {
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                SongHttpResponse(code = code, body = body, retryAfterSeconds = retryAfter)
            } else {
                SongHttpResponse(code = code, body = null, retryAfterSeconds = retryAfter)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            SongHttpResponse(code = -1, body = null)
        } finally {
            conn.disconnect()
        }
    }

    override suspend fun getBytes(
        url: String,
        maxBytes: Int,
        headers: Map<String, String>
    ): SongHttpBytesResponse = withContext(Dispatchers.IO) {
        val conn = openConnection(url, headers)
        try {
            val code = conn.responseCode
            if (code in 200..299) {
                val bytes = conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > maxBytes) return@withContext SongHttpBytesResponse(code, null)
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
                SongHttpBytesResponse(code = code, bytes = bytes)
            } else {
                SongHttpBytesResponse(code = code, bytes = null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            SongHttpBytesResponse(code = -1, bytes = null)
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnection(url: String, headers: Map<String, String>): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", defaultUserAgent)
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
    }

    private fun parseRetryAfter(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        return raw.trim().toDoubleOrNull()
    }
}

/**
 * Shared Kotlin port of EchoDeck's `SongResolver`:
 * Queries Deezer and iTunes in parallel across up to 4 query variants,
 * with a 60-second iTunes cooldown after 403/429/503 responses and a 400-entry cache.
 */
class SongResolver(
    private val httpClient: SongHttpClient = DefaultSongHttpClient(),
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val cache = ConcurrentHashMap<String, SongIdentity>()
    private val itunesBlockedUntilMs = AtomicLong(0L)

    val isItunesAvailable: Boolean
        get() = clockMs() >= itunesBlockedUntilMs.get()

    fun clearCache() {
        cache.clear()
        itunesBlockedUntilMs.set(0L)
    }

    suspend fun resolve(path: String, tags: LocalTagInfo): SongIdentity {
        val (artist, title) = SongText.local(path, tags)
        val seconds = tags.durationSeconds
        val album = tags.album
        val cacheKey = "$path|$seconds"

        cache[cacheKey]?.let { cached ->
            TempoCoverDiag.d("Resolver cache hit key=$cacheKey verified=${cached.verified} covers=${cached.coverUrls.size}")
            return cached
        }

        val local = SongIdentity(
            artist = artist,
            title = title,
            album = album,
            seconds = seconds,
            coverUrls = emptyList(),
            verified = false,
            answered = false
        )
        if (title.isEmpty()) {
            TempoCoverDiag.w("Resolver skipped empty title path=$path rawTitle='${tags.title}' rawArtist='${tags.artist}'")
            return local
        }

        val raw = listOf(
            DisplayNames.decodeHtmlEntities(tags.title),
            tags.artist,
            DisplayNames.decodeHtmlEntities(SongText.fileNameWithoutExtension(path))
        ).joinToString(" ")

        val queryVariants = variants(path, tags, artist, title)
        TempoCoverDiag.d(
            "Resolver start artist='$artist' title='$title' album='$album' dur=${seconds.toInt()}s variants=${queryVariants.size}"
        )

        var answered = false
        for ((qa, qt) in queryVariants) {
            val query = SongQuery(qa, qt, seconds, raw)
            val term = if (qa.isNotEmpty()) "$qa $qt" else qt
            val (items, ok) = searchCatalogs(term)
            answered = answered || ok
            TempoCoverDiag.d("Resolver variant term='$term' candidates=${items.size} answered=$ok")

            val accepted = items.mapNotNull { entry ->
                val (score, reason) = SongMatcher.evaluateCandidate(query, entry)
                TempoCoverDiag.d(
                    "Resolver candidate '${entry.artist} - ${entry.title}' (${entry.seconds.toInt()}s cover=${!entry.cover.isNullOrBlank()}) -> $reason"
                )
                score?.let { entry to it }
            }
            if (accepted.isEmpty()) continue

            val sorted = accepted.sortedByDescending { it.second }
            val best = sorted.first().first

            val covers = mutableListOf<String>()
            for ((entry, _) in sorted) {
                val cover = entry.cover
                if (!cover.isNullOrBlank() && cover !in covers && covers.size < 4) {
                    covers.add(cover)
                }
            }

            val trueTitle = TextMatch.stripFeature(best.title).trim()
            val identity = SongIdentity(
                artist = best.artist.ifEmpty { qa },
                title = trueTitle.ifEmpty { best.title },
                album = best.album.ifEmpty { album },
                seconds = if (best.seconds > 0.0) best.seconds else seconds,
                coverUrls = covers,
                verified = true,
                answered = true
            )

            if (cache.size > MAX_CACHE_ENTRIES) cache.clear()
            cache[cacheKey] = identity
            TempoCoverDiag.d(
                "Resolver verified '${identity.artist} - ${identity.title}' album='${identity.album}' covers=${identity.coverUrls.size}"
            )
            return identity
        }

        TempoCoverDiag.d("Resolver unverified '$artist - $title' answered=$answered")
        return local.copy(answered = answered)
    }

    private suspend fun searchCatalogs(term: String): Pair<List<SongCandidate>, Boolean> = coroutineScope {
        val deezer = async { safeCall { queryDeezer(term) } }
        val itunes = async { safeCall { queryItunes(term) } }
        val r1 = deezer.await()
        val r2 = itunes.await()
        (r1.first + r2.first) to (r1.second || r2.second)
    }

    private suspend fun safeCall(
        block: suspend () -> Pair<List<SongCandidate>, Boolean>
    ): Pair<List<SongCandidate>, Boolean> {
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TempoCoverDiag.w("Resolver catalog call exception: ${e.message}")
            emptyList<SongCandidate>() to false
        }
    }

    private suspend fun queryDeezer(term: String): Pair<List<SongCandidate>, Boolean> {
        val encoded = URLEncoder.encode(term, "UTF-8")
        val response = httpClient.getText("https://api.deezer.com/search?limit=10&q=$encoded")
        if (response.code !in 200..299 || response.body.isNullOrBlank()) {
            TempoCoverDiag.w("Deezer query failed code=${response.code} term='$term'")
            return emptyList<SongCandidate>() to false
        }
        val parsed = parseDeezerResponse(response.body)
        TempoCoverDiag.d("Deezer query code=${response.code} items=${parsed.first.size} ok=${parsed.second}")
        return parsed
    }

    private suspend fun queryItunes(term: String): Pair<List<SongCandidate>, Boolean> {
        if (!isItunesAvailable) {
            TempoCoverDiag.d("iTunes skipped (cooldown active) term='$term'")
            return emptyList<SongCandidate>() to false
        }
        val encoded = URLEncoder.encode(term, "UTF-8")
        val response = httpClient.getText(
            "https://itunes.apple.com/search?media=music&entity=song&limit=10&term=$encoded"
        )
        if (response.code !in 200..299) {
            if (response.code == 403 || response.code == 429 || response.code == 503) {
                itunesBlockedUntilMs.set(clockMs() + ITUNES_COOLDOWN_MS)
                TempoCoverDiag.w("iTunes cooldown 60s triggered code=${response.code} term='$term'")
            } else {
                TempoCoverDiag.w("iTunes query failed code=${response.code} term='$term'")
            }
            return emptyList<SongCandidate>() to false
        }
        if (response.body.isNullOrBlank()) return emptyList<SongCandidate>() to true
        val parsed = parseItunesResponse(response.body)
        TempoCoverDiag.d("iTunes query code=${response.code} items=${parsed.first.size} ok=${parsed.second}")
        return parsed
    }

    companion object {
        private const val MAX_CACHE_ENTRIES = 400
        const val ITUNES_COOLDOWN_MS = 60_000L

        /**
         * Builds at most 4 deduplicated `(artist, title)` query variants:
         * 1. Tidied `(artist, title)`
         * 2. Parsed from filename
         * 3. Tag title split at dash
         * 4. `("", title)` ONLY when `artist` is known and filename had no artist.
         */
        fun variants(
            path: String,
            tags: LocalTagInfo,
            artist: String,
            title: String
        ): List<Pair<String, String>> {
            val list = mutableListOf<Pair<String, String>>()
            fun add(a: String, t: String) {
                if (t.isEmpty() || list.size >= 4) return
                val key = "${TextMatch.norm(a)}|${TextMatch.norm(t)}"
                if (list.any { "${TextMatch.norm(it.first)}|${TextMatch.norm(it.second)}" == key }) return
                list.add(a to t)
            }

            add(artist, title)

            val (nameA, nameT) = SongText.fromFileName(path)
            add(TextMatch.stripFeature(nameA), TextMatch.stripFeature(nameT))

            val (tagA, tagT) = SongText.splitArtistTitle(SongText.polish(DisplayNames.tidy(tags.title)))
            if (tagA.isNotEmpty()) {
                add(
                    SongText.cleanArtist(TextMatch.stripFeature(tagA)),
                    TextMatch.stripFeature(tagT)
                )
            }

            if (artist.isNotEmpty() && nameA.isEmpty()) {
                add("", title)
            }
            return list
        }

        fun parseDeezerResponse(jsonStr: String): Pair<List<SongCandidate>, Boolean> {
            return runCatching {
                val root = JSONObject(jsonStr)
                if (root.has("error")) return emptyList<SongCandidate>() to false
                val data = root.optJSONArray("data") ?: return emptyList<SongCandidate>() to true
                val items = mutableListOf<SongCandidate>()
                for (i in 0 until data.length()) {
                    val e = data.optJSONObject(i) ?: continue
                    val title = e.optString("title", "")
                    val artist = e.optJSONObject("artist")?.optString("name", "").orEmpty()
                    val albumObj = e.optJSONObject("album")
                    val album = albumObj?.optString("title", "").orEmpty()
                    var cover = albumObj?.optString("cover_big", "").orEmpty()
                    if (cover.isEmpty()) cover = albumObj?.optString("cover_xl", "").orEmpty()
                    if (cover.contains("/cover//")) cover = ""
                    val seconds = e.optDouble("duration", 0.0).let { if (it.isNaN()) 0.0 else it }
                    items.add(
                        SongCandidate(
                            title = title,
                            artist = artist,
                            album = album,
                            seconds = seconds,
                            cover = cover.ifEmpty { null },
                            rank = i
                        )
                    )
                }
                items to true
            }.getOrElse { emptyList<SongCandidate>() to false }
        }

        fun parseItunesResponse(jsonStr: String): Pair<List<SongCandidate>, Boolean> {
            return runCatching {
                val root = JSONObject(jsonStr)
                val results = root.optJSONArray("results") ?: return emptyList<SongCandidate>() to true
                val items = mutableListOf<SongCandidate>()
                for (i in 0 until results.length()) {
                    val r = results.optJSONObject(i) ?: continue
                    val art = r.optString("artworkUrl100", "")
                    val cover = if (art.isEmpty()) "" else art
                        .replace("100x100bb", "600x600bb")
                        .replace("100x100-", "600x600-")
                    val millis = r.optDouble("trackTimeMillis", 0.0).let { if (it.isNaN()) 0.0 else it }
                    items.add(
                        SongCandidate(
                            title = r.optString("trackName", ""),
                            artist = r.optString("artistName", ""),
                            album = r.optString("collectionName", ""),
                            seconds = millis / 1000.0,
                            cover = cover.ifEmpty { null },
                            rank = i
                        )
                    )
                }
                items to true
            }.getOrElse { emptyList<SongCandidate>() to false }
        }
    }
}
