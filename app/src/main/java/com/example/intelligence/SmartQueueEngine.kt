package com.example.intelligence

import androidx.compose.runtime.Immutable
import com.example.data.model.Track
import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random

/**
 * Real harmonic metadata parsed from explicit filename/tag hints.
 * Values are null when unknown — NEVER invented from hashes.
 */
@Immutable
data class HarmonicProfile(
    val bpm: Int? = null,
    val camelotKey: String? = null
) {
    val hasKnownData: Boolean get() = bpm != null || camelotKey != null
}

/**
 * Pillar 2: Queue, Flow & Recommendations Intelligence
 * - Local "Vibe Graph" (Offline Radio based on learned A -> B transitions & audio affinity)
 * - Camelot / Harmonic Transition Queue ("DJ Flow") using REAL tag/filename BPM & key only
 * - True Shuffle (Anti-Clump artist/folder cooldown)
 */
object SmartQueueEngine {

    private val BPM_EXPLICIT_REGEX = Regex(
        "\\b([6-9]\\d|1\\d\\d|200)\\s*bpm\\b",
        RegexOption.IGNORE_CASE
    )
    private val KEY_TOKEN_PATTERN = "(?:1[0-2]|[1-9])[ab]|[a-g][#b]?\\s*(?:min|maj|m)"
    private val BPM_THEN_KEY_REGEX = Regex(
        "\\b([6-9]\\d|1\\d\\d|200)\\s*(?:bpm)?(?:\\s*[-–—/,|]\\s*|\\s+)($KEY_TOKEN_PATTERN)\\b",
        RegexOption.IGNORE_CASE
    )
    private val KEY_THEN_BPM_REGEX = Regex(
        "\\b($KEY_TOKEN_PATTERN)(?:\\s*[-–—/,|]\\s*|\\s+)([6-9]\\d|1\\d\\d|200)\\s*bpm\\b",
        RegexOption.IGNORE_CASE
    )
    private val BRACKET_CONTENT_REGEX = Regex("\\[([^\\]]+)]|\\(([^)]+)\\)")
    private val SEGMENT_SPLIT_REGEX = Regex("\\s*(?:[,/|;]|[-–—])\\s*")
    private val EXACT_MUSICAL_KEY_REGEX = Regex("^([a-g][#b]?)\\s*(min|maj|m)$", RegexOption.IGNORE_CASE)
    private val CAMELOT_TAG_REGEX = Regex("^(1[0-2]|[1-9])([AB])$", RegexOption.IGNORE_CASE)

    private val KEY_TO_CAMELOT = mapOf(
        "abmin" to "1A", "g#min" to "1A", "abm" to "1A", "g#m" to "1A", "bmaj" to "1B",
        "ebmin" to "2A", "d#min" to "2A", "ebm" to "2A", "d#m" to "2A", "f#maj" to "2B", "gbmaj" to "2B",
        "bbmin" to "3A", "a#min" to "3A", "bbm" to "3A", "a#m" to "3A", "dbmaj" to "3B", "c#maj" to "3B",
        "fmin" to "4A", "fm" to "4A", "abmaj" to "4B", "g#maj" to "4B",
        "cmin" to "5A", "cm" to "5A", "ebmaj" to "5B", "d#maj" to "5B",
        "gmin" to "6A", "gm" to "6A", "bbmaj" to "6B", "a#maj" to "6B",
        "dmin" to "7A", "dm" to "7A", "fmaj" to "7B",
        "amin" to "8A", "am" to "8A", "cmaj" to "8B",
        "emin" to "9A", "em" to "9A", "gmaj" to "9B",
        "bmin" to "10A", "bm" to "10A", "dmaj" to "10B",
        "f#min" to "11A", "gbmin" to "11A", "f#m" to "11A", "gbm" to "11A", "amaj" to "11B",
        "c#min" to "12A", "dbmin" to "12A", "c#m" to "12A", "dbm" to "12A", "emaj" to "12B"
    )

    private fun parseExplicitKeyToken(rawToken: String): String? {
        val token = rawToken.trim()
        if (CAMELOT_TAG_REGEX.matchEntire(token) != null) {
            return token.uppercase()
        }
        val m = EXACT_MUSICAL_KEY_REGEX.matchEntire(token) ?: return null
        val root = m.groupValues[1].lowercase()
        val mode = m.groupValues[2].lowercase()
        return KEY_TO_CAMELOT["$root$mode"]
    }

    private fun extractBracketedKey(title: String): String? {
        for (match in BRACKET_CONTENT_REGEX.findAll(title)) {
            val content = match.groupValues[1].ifEmpty { match.groupValues[2] }.trim()
            if (content.isEmpty()) continue
            val direct = parseExplicitKeyToken(content)
            if (direct != null) return direct
            val segments = content.split(SEGMENT_SPLIT_REGEX)
            for (seg in segments) {
                val parsed = parseExplicitKeyToken(seg)
                if (parsed != null) return parsed
            }
        }
        return null
    }

    /**
     * Parses explicit BPM and Camelot / musical key tags from title or metadata.
     * Musical keys are accepted ONLY when bracketed (e.g. `[Am]`, `(A min)`, `[8A]`)
     * or adjacent to a BPM value (e.g. `120 bpm Am`, `Am 120 bpm`, `120 Am`).
     * Returns null fields when not present — never synthesizes fake values.
     */
    fun estimateHarmonicProfile(
        @Suppress("UNUSED_PARAMETER") contentHash: String,
        title: String,
        @Suppress("UNUSED_PARAMETER") durationMs: Long,
        @Suppress("UNUSED_PARAMETER") mood: SmartMoodCategory
    ): HarmonicProfile {
        val bpmThenKey = BPM_THEN_KEY_REGEX.find(title)
        val keyThenBpm = if (bpmThenKey == null) KEY_THEN_BPM_REGEX.find(title) else null

        val bpmFromPair = bpmThenKey?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: keyThenBpm?.groupValues?.getOrNull(2)?.toIntOrNull()
        val keyFromPair = bpmThenKey?.groupValues?.getOrNull(2)?.let(::parseExplicitKeyToken)
            ?: keyThenBpm?.groupValues?.getOrNull(1)?.let(::parseExplicitKeyToken)

        val taggedBpm = bpmFromPair
            ?: BPM_EXPLICIT_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val taggedKey = keyFromPair ?: extractBracketedKey(title)

        return HarmonicProfile(
            bpm = taggedBpm?.takeIf { it in 60..200 },
            camelotKey = taggedKey
        )
    }

    /**
     * Standard Camelot wheel harmonic distance:
     * 0 = exact match, 1 = compatible (+/-1 step or A<->B relative shift), 2+ = clashing.
     */
    fun camelotDistance(a: String, b: String): Int {
        val parsedA = parseCamelot(a) ?: return 6
        val parsedB = parseCamelot(b) ?: return 6
        val numDiff = abs(parsedA.first - parsedB.first)
        val wheelDiff = min(numDiff, 12 - numDiff)
        val letterDiff = if (parsedA.second == parsedB.second) 0 else 1
        return wheelDiff + letterDiff
    }

    /**
     * Scores DJ transition compatibility (0.0..1.0) using ONLY known BPM / Camelot values.
     * Tracks with missing metadata score neutrally (0.35f) so real harmonic matches always win.
     */
    fun djCompatibilityScore(a: HarmonicProfile, b: HarmonicProfile): Float {
        if (!a.hasKnownData || !b.hasKnownData) return 0.35f

        var weightSum = 0f
        var scoreSum = 0f

        if (a.camelotKey != null && b.camelotKey != null) {
            val keyDist = camelotDistance(a.camelotKey, b.camelotKey)
            val keyScore = when (keyDist) {
                0 -> 1.0f
                1 -> 0.88f
                2 -> 0.56f
                3 -> 0.30f
                else -> 0.12f
            }
            scoreSum += keyScore * 0.60f
            weightSum += 0.60f
        }

        if (a.bpm != null && b.bpm != null) {
            val maxBpm = maxOf(a.bpm, b.bpm).coerceAtLeast(1)
            val bpmPctDiff = abs(a.bpm - b.bpm).toFloat() / maxBpm.toFloat()
            val bpmScore = when {
                bpmPctDiff <= 0.04f -> 1.0f
                bpmPctDiff <= 0.08f -> 0.85f
                bpmPctDiff <= 0.14f -> 0.55f
                else -> 0.20f
            }
            scoreSum += bpmScore * 0.40f
            weightSum += 0.40f
        }

        return if (weightSum > 0f) (scoreSum / weightSum).coerceIn(0f, 1f) else 0.35f
    }

    data class DjFlowResult(
        val queue: List<Track>,
        val tracksWithHarmonicData: Int,
        val totalTracks: Int
    ) {
        val hasEnoughData: Boolean get() = tracksWithHarmonicData >= 2
    }

    /**
     * Orders tracks into a smooth harmonic DJ Flow starting from [seed] and reports how many
     * tracks actually carried real BPM or musical key tags.
     */
    fun buildDjFlowResult(
        seed: Track,
        pool: List<Track>,
        profiles: Map<String, HarmonicProfile>,
        hashFor: (Track) -> String
    ): DjFlowResult {
        if (pool.size <= 1) return DjFlowResult(listOf(seed), 0, pool.size)

        val seedHash = hashFor(seed)
        val seedProfile = profiles[seedHash]?.takeIf { it.hasKnownData }
            ?: estimateHarmonicProfile(seedHash, seed.title, seed.durationMs, SmartMoodCategory.MUSIC)

        var knownCount = if (seedProfile.hasKnownData) 1 else 0
        val others = pool.filterNot { it.uri == seed.uri }
        val scoredTail = others.map { t ->
            val h = hashFor(t)
            val p = profiles[h]?.takeIf { it.hasKnownData }
                ?: estimateHarmonicProfile(h, t.title, t.durationMs, SmartMoodCategory.MUSIC)
            if (p.hasKnownData) knownCount++
            Triple(t, p, djCompatibilityScore(seedProfile, p))
        }

        if (knownCount < 2) {
            return DjFlowResult(
                queue = listOf(seed) + others,
                tracksWithHarmonicData = knownCount,
                totalTracks = pool.size
            )
        }

        // Prioritize tracks with known harmonic data for the greedy walk, then append unknown tracks
        val knownOthers = scoredTail.filter { it.second.hasKnownData }.sortedByDescending { it.third }
        val unknownOthers = scoredTail.filterNot { it.second.hasKnownData }.map { it.first }

        val workingSize = min(knownOthers.size, 90)
        val remaining = knownOthers.take(workingSize).toMutableList()
        val overflow = knownOthers.drop(workingSize).map { it.first }

        val result = ArrayList<Track>(pool.size)
        result.add(seed)
        var curProfile = seedProfile

        while (remaining.isNotEmpty()) {
            var bestIdx = 0
            var bestScore = -1f
            for (i in remaining.indices) {
                val s = djCompatibilityScore(curProfile, remaining[i].second)
                if (s > bestScore) {
                    bestScore = s
                    bestIdx = i
                }
            }
            val chosen = remaining.removeAt(bestIdx)
            result.add(chosen.first)
            curProfile = chosen.second
        }
        result.addAll(overflow)
        result.addAll(unknownOthers)
        return DjFlowResult(result, knownCount, pool.size)
    }

    fun buildDjFlowQueue(
        seed: Track,
        pool: List<Track>,
        profiles: Map<String, HarmonicProfile>,
        hashFor: (Track) -> String
    ): List<Track> = buildDjFlowResult(seed, pool, profiles, hashFor).queue

    /**
     * Local "Vibe Graph" offline radio builder using learned A -> B transitions,
     * shared mood/artist affinity, and real harmonic compatibility (when available).
     */
    fun buildVibeRadioQueue(
        seed: Track,
        pool: List<Track>,
        vibeEdges: Map<String, Map<String, Int>>,
        moodByHash: Map<String, SmartMoodCategory>,
        profiles: Map<String, HarmonicProfile>,
        hashFor: (Track) -> String,
        statsByHash: Map<String, TrackListenStats> = emptyMap()
    ): List<Track> {
        val seedHash = hashFor(seed)
        val seedMood = moodByHash[seedHash] ?: TrackMetadataIntelligence.classifyMood(seed)
        val seedProfile = profiles[seedHash]?.takeIf { it.hasKnownData }
            ?: estimateHarmonicProfile(seedHash, seed.title, seed.durationMs, seedMood)

        val candidates = pool.filter { it.uri != seed.uri }
        if (candidates.isEmpty()) return listOf(seed)

        val outgoing = vibeEdges[seedHash].orEmpty()
        val ranked = candidates.sortedByDescending { cand ->
            val candHash = hashFor(cand)
            val directEdge = outgoing[candHash] ?: 0
            val reverseEdge = vibeEdges[candHash]?.get(seedHash) ?: 0
            val candMood = moodByHash[candHash] ?: TrackMetadataIntelligence.classifyMood(cand)
            val candProfile = profiles[candHash]?.takeIf { it.hasKnownData }
                ?: estimateHarmonicProfile(candHash, cand.title, cand.durationMs, candMood)

            var score = 0f
            score += directEdge * 6.0f + reverseEdge * 2.5f
            if (candMood == seedMood) score += 2.0f
            if (cand.artist.equals(seed.artist, ignoreCase = true) && cand.artist != "Unknown Artist") {
                score += 1.2f
            }
            if (cand.album.equals(seed.album, ignoreCase = true) && cand.album != "Unknown Album") {
                score += 0.6f
            }
            if (seedProfile.hasKnownData && candProfile.hasKnownData) {
                score += djCompatibilityScore(seedProfile, candProfile) * 2.2f
            }
            val stats = statsByHash[candHash]
            if (stats != null) {
                score += stats.totalScore.coerceIn(-6f, 8f) * 0.9f
                val completionRate = stats.completions.toFloat() / stats.playCount.coerceAtLeast(1).toFloat()
                if (stats.playCount > 0) {
                    score += completionRate * 2.8f
                }
                if (stats.earlySkips >= 2 || stats.earlySkips > stats.completions || stats.totalScore <= -1.5f) {
                    score -= 6.5f
                }
            }
            score
        }

        return listOf(seed) + applyArtistCooldown(ranked, artistCooldown = 2)
    }

    /**
     * True Shuffle (Anti-Clump): cooldown-based shuffle pushing recently played artists
     * away so back-to-back repeats are avoided whenever alternatives exist.
     */
    fun trueShuffle(
        tracks: List<Track>,
        startWith: Track? = null,
        recentArtists: List<String> = emptyList(),
        artistCooldown: Int = 2,
        random: Random = Random.Default
    ): List<Track> {
        if (tracks.size <= 1) return tracks
        val remaining = tracks.toMutableList()
        val result = mutableListOf<Track>()
        val cooldownWindow = recentArtists.map { it.lowercase() }.toMutableList()

        if (startWith != null) {
            val idx = remaining.indexOfFirst { it.uri == startWith.uri }
            if (idx >= 0) {
                val chosen = remaining.removeAt(idx)
                result.add(chosen)
                cooldownWindow.add(chosen.artist.lowercase())
            }
        }

        while (remaining.isNotEmpty()) {
            val recent = cooldownWindow.takeLast(artistCooldown.coerceAtLeast(1)).toSet()
            val freshCandidates = remaining.filter { it.artist.lowercase() !in recent }
            val pickPool = if (freshCandidates.isNotEmpty()) freshCandidates else remaining
            val picked = pickPool[random.nextInt(pickPool.size)]
            remaining.remove(picked)
            result.add(picked)
            cooldownWindow.add(picked.artist.lowercase())
        }
        return result
    }

    private fun applyArtistCooldown(ordered: List<Track>, artistCooldown: Int): List<Track> {
        if (ordered.size <= 2) return ordered
        val remaining = ordered.toMutableList()
        val result = mutableListOf<Track>()
        while (remaining.isNotEmpty()) {
            val recent = result.takeLast(artistCooldown).map { it.artist.lowercase() }.toSet()
            val nextIdx = remaining.indexOfFirst { it.artist.lowercase() !in recent }.takeIf { it >= 0 } ?: 0
            result.add(remaining.removeAt(nextIdx))
        }
        return result
    }

    private fun parseCamelot(code: String): Pair<Int, Char>? {
        val m = CAMELOT_TAG_REGEX.matchEntire(code.trim()) ?: return null
        val n = m.groupValues[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        val l = m.groupValues[2].uppercase().firstOrNull() ?: return null
        return n to l
    }
}
