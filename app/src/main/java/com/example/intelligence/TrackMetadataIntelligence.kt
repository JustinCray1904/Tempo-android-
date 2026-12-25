package com.example.intelligence

import androidx.compose.runtime.Immutable
import com.example.data.model.Track
import java.text.Normalizer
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
        "\\[[^\\]]*(kbps|bit|prod\\.?|official|audio|video|lyric|hq|hd|flac|wav|mp3|leak|rip|master|free|dl|download|explicit|clean|unreleased|snippet|bmin|amin|cmin|dmin|emin|fmin|gmin|bpm|[a-zA-Z0-9_-]{11})[^\\]]*]",
        RegexOption.IGNORE_CASE
    )
    private val JUNK_PAREN_REGEX = Regex(
        "\\([^)]*(prod\\.?|produced by|official|audio|video|lyric|hq|hd|320|256|192|128|kbps|flac|wav|leak|rip|free dl|bonus|unreleased|snippet|tag|open verse)[^)]*\\)",
        RegexOption.IGNORE_CASE
    )
    private val LEADING_TAG_PAREN_REGEX = Regex("^\\s*\\([^)]{1,38}\\)\\s+")
    private val AT_HANDLE_REGEX = Regex("\\s*@([a-zA-Z0-9._-]+?)(?:\\.{2,})?(?:\\s+\\d{1,3}\\.{2,})?(?=\\s|$|-|\\[|\\(|'|\"|,)")
    private val INLINE_PROD_REGEX = Regex("\\b(prod\\.?|produced)\\s*(by)?\\s*[\\w.&'@-]+", RegexOption.IGNORE_CASE)
    private val BPM_KEY_TAG_REGEX = Regex(
        "\\b([6-9]\\d|1\\d\\d|200)\\s*(bpm|[a-g][#b]?\\s*(min|maj|m))\\b|\\b[a-g][#b]?\\s*(min|maj)\\b",
        RegexOption.IGNORE_CASE
    )
    private val TRAILING_BITRATE_REGEX = Regex("\\b(320|256|192|128|160|96)\\s*kbps\\b", RegexOption.IGNORE_CASE)
    private val LEADING_TRACK_NUM_REGEX = Regex("^\\s*\\d{1,3}\\s*[-._)]\\s+")
    private val WRAPPED_QUOTES_REGEX = Regex("^['\"](.+)['\"]$")
    private val TRAILING_OPEN_PAREN_REGEX = Regex("\\s*\\([^)]{0,24}$|\\s*\\[[^\\]]{0,24}$")
    private val TRAILING_ELLIPSIS_NUM_REGEX = Regex("\\s+\\d{1,3}\\.{2,}$")
    private val EDITION_MODIFIER_REGEX = Regex(
        "\\([^)]*(remix|edit|mix|instrumental|acapella|vocal|slowed|reverb|sped\\s*up|nightcore|daycore|acoustic|live|demo|vip|extended|radio|clean|explicit|version|ver\\.?|remaster(ed)?|feat\\.?|ft\\.?)[^)]*\\)|" +
            "\\[[^\\]]*(remix|edit|mix|instrumental|acapella|vocal|slowed|reverb|sped\\s*up|nightcore|daycore|acoustic|live|demo|vip|extended|radio|clean|explicit|version|ver\\.?|remaster(ed)?|feat\\.?|ft\\.?)[^\\]]*]|" +
            "\\b(remix|instrumental|acapella|slowed|reverb|sped\\s*up|nightcore|daycore|radio\\s*edit|extended\\s*mix|acoustic|demo|vip|remaster(ed)?|feat\\..*|ft\\..*)\\b",
        RegexOption.IGNORE_CASE
    )
    private val MULTI_SPACE_REGEX = Regex("\\s{2,}")
    private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{N}\\p{M}\\s]")
    private val KEY_HINT_REGEX = Regex("\\b[a-g][#b]?\\s*(min|maj)\\b", RegexOption.IGNORE_CASE)
    private val BPM_HINT_REGEX = Regex("\\b([6-9]\\d|1\\d\\d|200)\\s*(bpm|[a-g][#b]?\\s*(min|maj|m))\\b", RegexOption.IGNORE_CASE)

    private val GENERIC_ARTISTS = setOf(
        "", "<unknown>", "unknown", "unknown artist", "various", "various artists",
        "tempo test track", "local file", "imported", "audio", "downloads", "music", "file"
    )

    fun cleanDisplayTitle(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return raw
        s = AUDIO_EXT_REGEX.replace(s, "")
        s = s.replace('_', ' ')
        s = LEADING_TRACK_NUM_REGEX.replace(s, "")
        // Strip leading producer/type-beat tag parens like "(guitar,gunna) " or "(loop) " or "(Tjay, Chris Brown) "
        var prev = ""
        while (s != prev) {
            prev = s
            val candidate = LEADING_TAG_PAREN_REGEX.replace(s, "").trim()
            if (candidate.length >= 2) s = candidate else break
        }
        s = JUNK_BRACKET_REGEX.replace(s, " ")
        s = JUNK_PAREN_REGEX.replace(s, " ")
        // Remove @handles (and trailing truncated digits like "@prodbypesto 18...") BEFORE inline prod regex
        s = AT_HANDLE_REGEX.replace(s, " ")
        s = INLINE_PROD_REGEX.replace(s, " ")
        s = BPM_KEY_TAG_REGEX.replace(s, " ")
        s = TRAILING_BITRATE_REGEX.replace(s, " ")
        s = TRAILING_ELLIPSIS_NUM_REGEX.replace(s, "")
        // Strip stray truncated trailing "(..." or "[..." from long filenames
        val unclipped = TRAILING_OPEN_PAREN_REGEX.replace(s, "")
        if (unclipped.trim().length >= 3) s = unclipped
        // Clean stray empty brackets, orphan '@', or wrapping quotes
        s = s.replace(Regex("\\(\\s*\\)|\\[\\s*]"), " ")
        s = s.replace(Regex("(?<=\\s|^)@(?=\\s|$)"), " ")
        s = MULTI_SPACE_REGEX.replace(s, " ").trim().trim('-', '•', '|', '.', ',')
        s = WRAPPED_QUOTES_REGEX.replace(s, "$1").trim()
        return s.ifBlank { raw.trim() }
    }

    private fun extractAtHandleArtist(rawTitle: String): String? {
        val m = AT_HANDLE_REGEX.find(rawTitle) ?: return null
        val handle = m.groupValues[1].trim().trim('.', '_', '-')
        if (handle.length < 2) return null
        return if (handle.lowercase(Locale.ROOT) in GENERIC_ARTISTS) null else handle
    }

    fun inferArtistAndTitle(rawTitle: String, rawArtist: String): Pair<String, String> {
        val cleanedArtist = rawArtist.trim().replace('_', ' ')
        val isGenericArtist = cleanedArtist.lowercase(Locale.ROOT) in GENERIC_ARTISTS

        if (isGenericArtist) {
            // 1. Check raw title (after stripping leading tag parens) for "@artist - 'Title'" pattern
            var noLeadingParens = AUDIO_EXT_REGEX.replace(rawTitle.trim(), "").replace('_', ' ')
            var prevLead = ""
            while (noLeadingParens != prevLead) {
                prevLead = noLeadingParens
                val candidate = LEADING_TAG_PAREN_REGEX.replace(noLeadingParens, "").trim()
                if (candidate.length >= 2) noLeadingParens = candidate else break
            }
            val separators = listOf(" - ", " — ", " – ")
            for (sep in separators) {
                val idx = noLeadingParens.indexOf(sep)
                if (idx in 2 until noLeadingParens.length - sep.length - 1) {
                    val left = noLeadingParens.substring(0, idx).trim().trimStart('@').trim('\'', '"').trim()
                    val right = noLeadingParens.substring(idx + sep.length).trim()
                    if (left.isNotEmpty() && right.isNotEmpty() && left.lowercase(Locale.ROOT) !in GENERIC_ARTISTS) {
                        val cleanedLeft = cleanDisplayTitle(left).trimStart('@').trim()
                        val cleanedRight = cleanDisplayTitle(right)
                        if (cleanedLeft.isNotEmpty() && cleanedRight.isNotEmpty()) {
                            return cleanedLeft to cleanedRight
                        }
                    }
                }
            }
        }

        val preCleanedTitle = cleanDisplayTitle(rawTitle)

        if (isGenericArtist) {
            // 2. Handle "Artist feat Artist2 Title" when no dash is present
            val featIdx = preCleanedTitle.indexOf(" feat ", ignoreCase = true)
            if (featIdx in 2..28) {
                val left = preCleanedTitle.substring(0, featIdx).trim()
                val right = preCleanedTitle.substring(featIdx).trim()
                if (left.isNotEmpty() && right.length > 6) {
                    return left to right
                }
            }
            // 3. Extract producer / artist handle (e.g. "@prodbypesto" or "@prod.r...")
            extractAtHandleArtist(rawTitle)?.let { handle ->
                return handle to preCleanedTitle
            }
        }

        val finalArtist = if (isGenericArtist) {
            "Unknown Artist"
        } else {
            cleanedArtist
        }
        val finalTitle = if (finalArtist != "Unknown Artist") {
            val separators = listOf(" - ", " — ", " – ")
            val matchedSep = separators.firstOrNull { sep ->
                preCleanedTitle.startsWith("$finalArtist$sep", ignoreCase = true)
            }
            if (matchedSep != null) {
                cleanDisplayTitle(preCleanedTitle.substring(finalArtist.length + matchedSep.length))
            } else {
                preCleanedTitle
            }
        } else {
            preCleanedTitle
        }
        return finalArtist to finalTitle
    }

    /**
     * Normalizes a track title into its core song stem for deduplication & remix grouping.
     */
    fun remixRootKey(title: String): String {
        val clean = cleanDisplayTitle(title)
        val stripped = EDITION_MODIFIER_REGEX.replace(clean, " ")
        return normalizeKey(stripped)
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
     * Classifies each track using raw filename hints (producer tags, loops, BPM/key),
     * folder paths, keywords, and length without manual tagging.
     */
    fun classifyMood(track: Track): SmartMoodCategory {
        val combined = "${track.title} ${track.album} ${track.artist} ${track.uri}".lowercase(Locale.ROOT)
        return classifyMoodFromRaw(combined, track.durationMs)
    }

    fun classifyMoodFromRaw(rawCombinedLower: String, durationMs: Long): SmartMoodCategory {
        val hasLoopTag = "(loop)" in rawCombinedLower || "[loop]" in rawCombinedLower ||
            "/loops/" in rawCombinedLower || "/demos/" in rawCombinedLower ||
            Regex("\\bloop\\b").containsMatchIn(rawCombinedLower)
        val hasBeatTag = "@prod" in rawCombinedLower || "prod." in rawCombinedLower ||
            "type beat" in rawCombinedLower || "/beats/" in rawCombinedLower ||
            "instrumental" in rawCombinedLower || "prod beat" in rawCombinedLower ||
            KEY_HINT_REGEX.containsMatchIn(rawCombinedLower) ||
            BPM_HINT_REGEX.containsMatchIn(rawCombinedLower) ||
            Regex("\\((guitar|piano|synth|melody|hard|sad|dark|chill|trap|drill|flute|keys|strings)[,)]")
                .containsMatchIn(rawCombinedLower)

        return when {
            "acapella" in rawCombinedLower || "a capella" in rawCombinedLower ||
                "vocals only" in rawCombinedLower || "/vocals/" in rawCombinedLower ->
                SmartMoodCategory.ACAPELLA
            hasLoopTag || durationMs in 1L..54_999L ->
                SmartMoodCategory.LOOPS_DEMOS
            hasBeatTag ->
                SmartMoodCategory.BEATS
            "chill" in rawCombinedLower || "lofi" in rawCombinedLower || "lo-fi" in rawCombinedLower ||
                "ambient" in rawCombinedLower || "study" in rawCombinedLower || "sleep" in rawCombinedLower ->
                SmartMoodCategory.CHILL
            "gym" in rawCombinedLower || "workout" in rawCombinedLower || "hype" in rawCombinedLower ||
                "running" in rawCombinedLower || "energy" in rawCombinedLower || "rage" in rawCombinedLower ->
                SmartMoodCategory.ENERGY
            "night" in rawCombinedLower || "midnight" in rawCombinedLower || "slowed" in rawCombinedLower ||
                "vaporwave" in rawCombinedLower || "daycore" in rawCombinedLower ->
                SmartMoodCategory.LATE_NIGHT
            else -> SmartMoodCategory.MUSIC
        }
    }

    /**
     * O(N) HashMap-indexed organizer: cleans raw metadata, stacks identical songs across
     * formats (MP3 + WAV -> best plays), groups related remixes/instrumentals/slowed edits,
     * and preserves mood classification derived from the raw unstripped filename.
     */
    fun organizeLibrary(rawTracks: List<Track>): List<StackedTrack> {
        if (rawTracks.isEmpty()) return emptyList()

        data class Prepared(
            val cleaned: Track,
            val titleKey: String,
            val artistKey: String,
            val mood: SmartMoodCategory,
            val quality: Int
        )

        // 1. Single O(N) pass: infer clean display title/artist & mood from raw metadata
        val dupMap = HashMap<String, MutableList<Prepared>>(rawTracks.size)
        for (raw in rawTracks) {
            val rawCombined = "${raw.title} ${raw.album} ${raw.artist} ${raw.uri}".lowercase(Locale.ROOT)
            val mood = classifyMoodFromRaw(rawCombined, raw.durationMs)
            val (inferredArtist, inferredTitle) = inferArtistAndTitle(raw.title, raw.artist)
            val cleanedTrack = raw.copy(title = inferredTitle, artist = inferredArtist)
            val titleKey = normalizeKey(inferredTitle)
            val artistKey = normalizeKey(inferredArtist)
            val entry = Prepared(
                cleaned = cleanedTrack,
                titleKey = titleKey,
                artistKey = artistKey,
                mood = mood,
                quality = qualityScore(raw)
            )
            // Group by exact artist::title key in O(1); NEVER collapse empty keys together!
            val mapKey = if (titleKey.isBlank()) {
                "__unique__::${raw.uri}"
            } else {
                "$artistKey::$titleKey"
            }
            dupMap.getOrPut(mapKey) { mutableListOf() }.add(entry)
        }

        // 2. Collapse exact duplicates within each bucket (bucket size is typically 1-3)
        data class PrimaryEntry(
            val primary: Track,
            val alternates: List<Track>,
            val mood: SmartMoodCategory,
            val quality: Int,
            val rootKey: String,
            val artistKey: String
        )

        val primaries = mutableListOf<PrimaryEntry>()
        for ((_, list) in dupMap) {
            if (list.size == 1) {
                val p = list[0]
                primaries.add(
                    PrimaryEntry(
                        primary = p.cleaned,
                        alternates = emptyList(),
                        mood = p.mood,
                        quality = p.quality,
                        rootKey = remixRootKey(p.cleaned.title),
                        artistKey = p.artistKey
                    )
                )
            } else {
                val clusters = mutableListOf<MutableList<Prepared>>()
                for (item in list) {
                    val cluster = clusters.firstOrNull { c ->
                        durationsClose(c[0].cleaned.durationMs, item.cleaned.durationMs, 4_500L)
                    }
                    if (cluster != null) cluster.add(item) else clusters.add(mutableListOf(item))
                }
                for (cluster in clusters) {
                    val sorted = cluster.sortedByDescending { it.quality }
                    val best = sorted[0]
                    primaries.add(
                        PrimaryEntry(
                            primary = best.cleaned,
                            alternates = sorted.drop(1).map { it.cleaned },
                            mood = best.mood,
                            quality = best.quality,
                            rootKey = remixRootKey(best.cleaned.title),
                            artistKey = best.artistKey
                        )
                    )
                }
            }
        }

        // 3. O(N) remix grouping indexed by rootKey (only compares tracks sharing the same root song stem)
        val rootBuckets = HashMap<String, MutableList<PrimaryEntry>>(primaries.size)
        val singles = mutableListOf<PrimaryEntry>()
        for (entry in primaries) {
            if (entry.rootKey.length < 3) {
                singles.add(entry)
            } else {
                rootBuckets.getOrPut(entry.rootKey) { mutableListOf() }.add(entry)
            }
        }

        val result = ArrayList<StackedTrack>(primaries.size)
        for (entry in singles) {
            result.add(
                StackedTrack(
                    primary = entry.primary,
                    mood = entry.mood,
                    qualityLabel = qualityBadge(entry.primary),
                    duplicateVersions = entry.alternates,
                    relatedRemixes = emptyList(),
                    rootFingerprint = "${entry.artistKey}::${entry.rootKey}"
                )
            )
        }
        for ((_, group) in rootBuckets) {
            if (group.size == 1) {
                val entry = group[0]
                result.add(
                    StackedTrack(
                        primary = entry.primary,
                        mood = entry.mood,
                        qualityLabel = qualityBadge(entry.primary),
                        duplicateVersions = entry.alternates,
                        relatedRemixes = emptyList(),
                        rootFingerprint = "${entry.artistKey}::${entry.rootKey}"
                    )
                )
            } else {
                val subGroups = mutableListOf<MutableList<PrimaryEntry>>()
                for (entry in group) {
                    val match = subGroups.firstOrNull { sg ->
                        val ref = sg[0]
                        isCompatibleVariantPair(ref.primary, entry.primary)
                    }
                    if (match != null) match.add(entry) else subGroups.add(mutableListOf(entry))
                }
                for (sg in subGroups) {
                    val ordered = sg.sortedWith(
                        compareByDescending<PrimaryEntry> { !isVariantLabel(it.primary.title) }
                            .thenByDescending { it.quality }
                    )
                    val head = ordered[0]
                    val remixes = ordered.drop(1).flatMap { listOf(it.primary) + it.alternates }
                    result.add(
                        StackedTrack(
                            primary = head.primary,
                            mood = head.mood,
                            qualityLabel = qualityBadge(head.primary),
                            duplicateVersions = head.alternates,
                            relatedRemixes = remixes,
                            rootFingerprint = "${head.artistKey}::${head.rootKey}"
                        )
                    )
                }
            }
        }

        return result.sortedBy { it.primary.title.lowercase(Locale.ROOT) }
    }

    private fun isCompatibleVariantPair(a: Track, b: Track): Boolean {
        val artistMatch = normalizeKey(a.artist) == normalizeKey(b.artist) ||
            a.artist.equals("Unknown Artist", true) ||
            b.artist.equals("Unknown Artist", true)
        if (!artistMatch) return false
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

    internal fun normalizeKey(raw: String): String {
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        val alnum = NON_ALNUM_REGEX.replace(normalized, " ")
        return MULTI_SPACE_REGEX.replace(alnum, " ").trim()
    }
}
