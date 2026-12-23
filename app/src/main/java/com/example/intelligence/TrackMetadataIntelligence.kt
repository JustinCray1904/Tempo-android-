package com.example.intelligence

import androidx.compose.runtime.Immutable
import com.example.data.model.Track
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Smart folder-to-mood buckets automatically inferred from local path, tags, and track length.
 */
enum class SmartMoodCategory(val label: String) {
    ALL("All"),
    MUSIC("Music"),
    LOOPS_DEMOS("Loops/Demos"),
    BEATS("Beats"),
    CHILL("Chill"),
    ENERGY("Energy"),
    LATE_NIGHT("Late Night"),
    ACAPELLA("Acapella");
}

/**
 * Stacked track entry keeping the highest-quality audio file as [primary]
 * while collapsing lower-bitrate duplicates and grouping related remixes/edits.
 */
@Immutable
data class StackedTrack(
    val primary: Track,
    val mood: SmartMoodCategory,
    val qualityLabel: String,
    val duplicateVersions: List<Track> = emptyList(),
    val relatedRemixes: List<Track> = emptyList(),
    val rootFingerprint: String = ""
) {
    val totalRelatedCount: Int get() = duplicateVersions.size + relatedRemixes.size
}

/**
 * Pillar 1: Library & Metadata Intelligence
 * - Fuzzy Filename + Tag Resolver (strips junk tags, infers Artist - Title, stacks duplicate quality formats)
 * - Acoustic Fingerprinting / Remix Grouping (groups originals, instrumentals, slowed, and remixes)
 * - Smart Folder-to-Mood Classifier (zero manual tagging)
 */
object TrackMetadataIntelligence {

    private val AUDIO_EXT_REGEX = Regex("\\.(mp3|wav|flac|m4a|ogg|opus|aac|alac|wma)$", RegexOption.IGNORE_CASE)
    private val JUNK_BRACKET_REGEX = Regex(
        "\\[[^\\]]*(kbps|bit|prod\\.?|official|audio|video|lyric|hq|hd|flac|wav|mp3|leak|rip|master|free|dl|download|explicit|clean|[a-zA-Z0-9_-]{11})[^\\]]*]",
        RegexOption.IGNORE_CASE
    )
    private val JUNK_PAREN_REGEX = Regex(
        "\\([^)]*(prod\\.?|produced by|official|audio|video|lyric|hq|hd|320|256|192|128|kbps|flac|wav|leak|rip|free dl|bonus)[^)]*\\)",
        RegexOption.IGNORE_CASE
    )
    private val INLINE_PROD_REGEX = Regex("\\b(prod\\.?|produced)\\s*(by)?\\s+[\\w.&'-]+", RegexOption.IGNORE_CASE)
    private val TRAILING_BITRATE_REGEX = Regex("\\b(320|256|192|128|160|96)\\s*kbps\\b", RegexOption.IGNORE_CASE)
    private val LEADING_TRACK_NUM_REGEX = Regex("^\\s*\\d{1,3}\\s*[-._)]\\s+")
    private val EDITION_MODIFIER_REGEX = Regex(
        "\\([^)]*(remix|edit|mix|instrumental|acapella|vocal|slowed|reverb|sped\\s*up|nightcore|daycore|acoustic|live|demo|vip|extended|radio|clean|explicit|version|ver\\.?|remaster(ed)?|feat\\.?|ft\\.?)[^)]*\\)|" +
            "\\[[^\\]]*(remix|edit|mix|instrumental|acapella|vocal|slowed|reverb|sped\\s*up|nightcore|daycore|acoustic|live|demo|vip|extended|radio|clean|explicit|version|ver\\.?|remaster(ed)?|feat\\.?|ft\\.?)[^\\]]*]|" +
            "\\b(remix|instrumental|acapella|slowed|reverb|sped\\s*up|nightcore|daycore|radio\\s*edit|extended\\s*mix|acoustic|demo|vip|remaster(ed)?|feat\\..*|ft\\..*)\\b",
        RegexOption.IGNORE_CASE
    )
    private val MULTI_SPACE_REGEX = Regex("\\s{2,}")
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9\\s]")

    private val GENERIC_ARTISTS = setOf(
        "", "<unknown>", "unknown", "unknown artist", "various", "various artists", "tempo test track"
    )

    fun cleanDisplayTitle(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return raw
        s = AUDIO_EXT_REGEX.replace(s, "")
        s = s.replace('_', ' ')
        s = LEADING_TRACK_NUM_REGEX.replace(s, "")
        s = JUNK_BRACKET_REGEX.replace(s, " ")
        s = JUNK_PAREN_REGEX.replace(s, " ")
        s = INLINE_PROD_REGEX.replace(s, " ")
        s = TRAILING_BITRATE_REGEX.replace(s, " ")
        // Clean stray empty brackets or trailing dashes
        s = s.replace(Regex("\\(\\s*\\)|\\[\\s*]"), " ")
        s = MULTI_SPACE_REGEX.replace(s, " ").trim().trim('-', '•', '|', '.')
        return s.ifBlank { raw.trim() }
    }

    fun inferArtistAndTitle(rawTitle: String, rawArtist: String): Pair<String, String> {
        val cleanedTitle = cleanDisplayTitle(rawTitle)
        val cleanedArtist = rawArtist.trim().replace('_', ' ')
        val isGenericArtist = cleanedArtist.lowercase(Locale.ROOT) in GENERIC_ARTISTS

        if (isGenericArtist) {
            val separators = listOf(" - ", " — ", " – ")
            for (sep in separators) {
                val idx = cleanedTitle.indexOf(sep)
                if (idx in 2 until cleanedTitle.length - sep.length - 1) {
                    val left = cleanedTitle.substring(0, idx).trim()
                    val right = cleanedTitle.substring(idx + sep.length).trim()
                    if (left.isNotEmpty() && right.isNotEmpty()) {
                        return left to cleanDisplayTitle(right)
                    }
                }
            }
        }

        val finalArtist = if (cleanedArtist.isBlank() || cleanedArtist.lowercase(Locale.ROOT) == "<unknown>") {
            "Unknown Artist"
        } else {
            cleanedArtist
        }
        val finalTitle = if (finalArtist != "Unknown Artist") {
            val separators = listOf(" - ", " — ", " – ")
            val matchedSep = separators.firstOrNull { sep ->
                cleanedTitle.startsWith("$finalArtist$sep", ignoreCase = true)
            }
            if (matchedSep != null) {
                cleanDisplayTitle(cleanedTitle.substring(finalArtist.length + matchedSep.length))
            } else {
                cleanedTitle
            }
        } else {
            cleanedTitle
        }
        return finalArtist to finalTitle
    }

    /**
     * Normalizes a track title into its core song stem for deduplication & remix grouping.
     */
    fun remixRootKey(title: String): String {
        val clean = cleanDisplayTitle(title)
        val stripped = EDITION_MODIFIER_REGEX.replace(clean, " ")
        val alnum = NON_ALNUM_REGEX.replace(stripped.lowercase(Locale.ROOT), " ")
        return MULTI_SPACE_REGEX.replace(alnum, " ").trim()
    }

    /**
     * Ranks audio quality so lossless WAV/FLAC always beats compressed MP3 duplicates.
     */
    fun qualityScore(track: Track): Int {
        val mime = track.mimeType.lowercase(Locale.ROOT)
        val uri = track.uri.lowercase(Locale.ROOT)
        val title = track.title.lowercase(Locale.ROOT)
        var score = when {
            "flac" in mime || uri.endsWith(".flac") -> 100
            "wav" in mime || "x-wav" in mime || uri.endsWith(".wav") -> 95
            "alac" in mime || uri.endsWith(".alac") -> 92
            "aiff" in mime || uri.endsWith(".aiff") -> 90
            "opus" in mime || uri.endsWith(".opus") -> 65
            "mp4" in mime || "m4a" in mime || uri.endsWith(".m4a") -> 60
            "ogg" in mime || uri.endsWith(".ogg") -> 55
            "mpeg" in mime || "mp3" in mime || uri.endsWith(".mp3") -> 45
            else -> 30
        }
        when {
            "320" in title -> score += 12
            "256" in title -> score += 8
            "192" in title -> score += 4
            "lossless" in title || "24bit" in title -> score += 15
        }
        if (track.albumArtUri != null) score += 3
        if (track.durationMs > 0L) score += 2
        return score
    }

    fun qualityBadge(track: Track): String {
        val mime = track.mimeType.lowercase(Locale.ROOT)
        val uri = track.uri.lowercase(Locale.ROOT)
        return when {
            "flac" in mime || uri.endsWith(".flac") -> "FLAC"
            "wav" in mime || "x-wav" in mime || uri.endsWith(".wav") -> "WAV"
            "alac" in mime || uri.endsWith(".alac") -> "ALAC"
            "opus" in mime || uri.endsWith(".opus") -> "OPUS"
            "mp4" in mime || "m4a" in mime || uri.endsWith(".m4a") -> "M4A"
            "ogg" in mime || uri.endsWith(".ogg") -> "OGG"
            else -> "MP3"
        }
    }

    /**
     * Classifies each track by folder/path hints, keywords, and length without manual tagging.
     */
    fun classifyMood(track: Track): SmartMoodCategory {
        val combined = "${track.title} ${track.album} ${track.artist} ${track.uri}".lowercase(Locale.ROOT)
        return when {
            "acapella" in combined || "a capella" in combined || "vocals only" in combined || "/vocals/" in combined ->
                SmartMoodCategory.ACAPELLA
            track.durationMs in 1L..54_999L || "/loops/" in combined || "/demos/" in combined || "loop" in combined && track.durationMs < 90_000L ->
                SmartMoodCategory.LOOPS_DEMOS
            "type beat" in combined || "/beats/" in combined || "instrumental" in combined || "prod beat" in combined ->
                SmartMoodCategory.BEATS
            "chill" in combined || "lofi" in combined || "lo-fi" in combined || "ambient" in combined || "study" in combined || "sleep" in combined ->
                SmartMoodCategory.CHILL
            "gym" in combined || "workout" in combined || "hype" in combined || "running" in combined || "energy" in combined || "rage" in combined ->
                SmartMoodCategory.ENERGY
            "night" in combined || "drive" in combined || "midnight" in combined || "slowed" in combined || "vaporwave" in combined || "daycore" in combined ->
                SmartMoodCategory.LATE_NIGHT
            else -> SmartMoodCategory.MUSIC
        }
    }

    /**
     * Cleans raw metadata, stacks identical songs across different formats (MP3 + WAV -> best plays),
     * and groups related remixes/instrumentals/slowed edits via lightweight acoustic root fingerprint.
     */
    fun organizeLibrary(rawTracks: List<Track>): List<StackedTrack> {
        if (rawTracks.isEmpty()) return emptyList()

        // 1. Clean metadata for display while preserving original URI & ID
        val cleaned = rawTracks.map { t ->
            val (inferredArtist, inferredTitle) = inferArtistAndTitle(t.title, t.artist)
            t.copy(title = inferredTitle, artist = inferredArtist)
        }

        // 2. Stack exact duplicates (same artist + cleaned title + duration within 4s)
        val duplicateBuckets = mutableListOf<MutableList<Track>>()
        for (track in cleaned) {
            val titleKey = normalizeKey(track.title)
            val artistKey = normalizeKey(track.artist)
            val existing = duplicateBuckets.firstOrNull { bucket ->
                val ref = bucket.first()
                normalizeKey(ref.title) == titleKey &&
                    normalizeKey(ref.artist) == artistKey &&
                    durationsClose(ref.durationMs, track.durationMs, toleranceMs = 4_500L)
            }
            if (existing != null) existing.add(track) else duplicateBuckets.add(mutableListOf(track))
        }

        data class PrimaryEntry(
            val primary: Track,
            val alternates: List<Track>,
            val rootKey: String
        )

        val primaries = duplicateBuckets.map { bucket ->
            val sorted = bucket.sortedByDescending { qualityScore(it) }
            val best = sorted.first()
            PrimaryEntry(
                primary = best,
                alternates = sorted.drop(1),
                rootKey = remixRootKey(best.title)
            )
        }

        // 3. Acoustic/Root Remix Grouping: collapse instrumentals, slowed, and remixes under the best original
        val remixBuckets = mutableListOf<MutableList<PrimaryEntry>>()
        for (entry in primaries) {
            val match = remixBuckets.firstOrNull { group ->
                val ref = group.first()
                isLikelyVariant(ref.primary, ref.rootKey, entry.primary, entry.rootKey)
            }
            if (match != null) match.add(entry) else remixBuckets.add(mutableListOf(entry))
        }

        return remixBuckets.map { group ->
            // Prefer non-instrumental/non-remix original as head, then highest audio quality
            val ordered = group.sortedWith(
                compareByDescending<PrimaryEntry> { !isVariantLabel(it.primary.title) }
                    .thenByDescending { qualityScore(it.primary) }
            )
            val head = ordered.first()
            val remixes = ordered.drop(1).flatMap { listOf(it.primary) + it.alternates }
            StackedTrack(
                primary = head.primary,
                mood = classifyMood(head.primary),
                qualityLabel = qualityBadge(head.primary),
                duplicateVersions = head.alternates,
                relatedRemixes = remixes,
                rootFingerprint = "${normalizeKey(head.primary.artist)}::${head.rootKey}"
            )
        }.sortedBy { it.primary.title.lowercase(Locale.ROOT) }
    }

    private fun isLikelyVariant(a: Track, rootA: String, b: Track, rootB: String): Boolean {
        if (rootA.length < 2 || rootB.length < 2) return false
        val rootMatch = rootA == rootB || tokenJaccard(rootA, rootB) >= 0.80f
        if (!rootMatch) return false

        val artistMatch = normalizeKey(a.artist) == normalizeKey(b.artist) ||
            a.artist.equals("Unknown Artist", true) ||
            b.artist.equals("Unknown Artist", true)
        if (!artistMatch) return false

        // Allow slowed/sped-up duration ratio (~0.65x to 1.55x)
        if (a.durationMs > 0L && b.durationMs > 0L) {
            val ratio = max(a.durationMs, b.durationMs).toFloat() / min(a.durationMs, b.durationMs).toFloat()
            if (ratio > 1.55f) return false
        }
        return true
    }

    private fun isVariantLabel(title: String): Boolean {
        val low = title.lowercase(Locale.ROOT)
        return listOf("remix", "instrumental", "acapella", "slowed", "sped up", "nightcore", "daycore", "demo", "live")
            .any { it in low }
    }

    private fun durationsClose(a: Long, b: Long, toleranceMs: Long): Boolean {
        if (a <= 0L || b <= 0L) return true
        return kotlin.math.abs(a - b) <= toleranceMs
    }

    private fun normalizeKey(raw: String): String {
        val alnum = NON_ALNUM_REGEX.replace(raw.lowercase(Locale.ROOT), " ")
        return MULTI_SPACE_REGEX.replace(alnum, " ").trim()
    }

    private fun tokenJaccard(a: String, b: String): Float {
        val setA = a.split(' ').filter { it.isNotBlank() }.toSet()
        val setB = b.split(' ').filter { it.isNotBlank() }.toSet()
        if (setA.isEmpty() || setB.isEmpty()) return 0f
        val intersection = setA.intersect(setB).size.toFloat()
        val union = setA.union(setB).size.toFloat()
        return intersection / union
    }
}
