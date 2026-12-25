package com.example.intelligence

import androidx.compose.runtime.Immutable
import com.example.data.model.Track
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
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

    fun isUnknownArtist(artist: String): Boolean {
        val norm = artist.trim().lowercase()
        return norm.isEmpty() ||
            norm == "unknown" ||
            norm == "unknown artist" ||
            norm == "<unknown>" ||
            norm == "various artists" ||
            norm == "va"
    }

    private fun artistCooldownKey(artist: String): String? =
        if (isUnknownArtist(artist)) null else artist.trim().lowercase()

    private data class ScoredCandidate(
        val track: Track,
        val score: Float,
        val penalized: Boolean
    )

    /**
     * Local "Vibe Graph" offline radio builder using learned A -> B transitions,
     * shared mood/artist affinity, listen history, and real harmonic compatibility.
     * Picks randomly (weighted by score) among the top matches so the same seed
     * creates varied queues while spacing artists and demoting skipped songs.
     */
    fun buildVibeRadioQueue(
        seed: Track,
        pool: List<Track>,
        vibeEdges: Map<String, Map<String, Int>>,
        moodByHash: Map<String, SmartMoodCategory>,
        profiles: Map<String, HarmonicProfile>,
        hashFor: (Track) -> String,
        statsByHash: Map<String, TrackListenStats> = emptyMap(),
        random: Random = Random.Default
    ): List<Track> {
        val seedHash = hashFor(seed)
        val seedMood = moodByHash[seedHash] ?: TrackMetadataIntelligence.classifyMood(seed)
        val seedProfile = profiles[seedHash]?.takeIf { it.hasKnownData }
            ?: estimateHarmonicProfile(seedHash, seed.title, seed.durationMs, seedMood)

        val candidates = pool.filter { it.uri != seed.uri }
        if (candidates.isEmpty()) return listOf(seed)

        val outgoing = vibeEdges[seedHash].orEmpty()
        val scored = candidates.map { cand ->
            val candHash = hashFor(cand)
            val directEdge = outgoing[candHash] ?: 0
            val reverseEdge = vibeEdges[candHash]?.get(seedHash) ?: 0
            val candMood = moodByHash[candHash] ?: TrackMetadataIntelligence.classifyMood(cand)
            val candProfile = profiles[candHash]?.takeIf { it.hasKnownData }
                ?: estimateHarmonicProfile(candHash, cand.title, cand.durationMs, candMood)

            var score = 0f
            score += directEdge * 6.0f + reverseEdge * 2.5f
            if (candMood == seedMood) score += 2.0f
            if (!isUnknownArtist(cand.artist) && cand.artist.equals(seed.artist, ignoreCase = true)) {
                score += 1.2f
            }
            val normAlbum = cand.album.trim()
            if (normAlbum.isNotEmpty() && !normAlbum.equals("Unknown Album", ignoreCase = true) &&
                cand.album.equals(seed.album, ignoreCase = true)
            ) {
                score += 0.6f
            }
            if (seedProfile.hasKnownData && candProfile.hasKnownData) {
                score += djCompatibilityScore(seedProfile, candProfile) * 2.2f
            }
            val stats = statsByHash[candHash]
            val isPenalized = stats != null &&
                (stats.earlySkips >= 2 || stats.earlySkips > stats.completions || stats.totalScore <= -1.5f)
            if (stats != null) {
                score += stats.totalScore.coerceIn(-6f, 8f) * 0.9f
                val completionRate = stats.completions.toFloat() / stats.playCount.coerceAtLeast(1).toFloat()
                if (stats.playCount > 0) {
                    score += completionRate * 2.8f
                }
                if (isPenalized) {
                    score -= 6.5f
                }
            }
            ScoredCandidate(cand, score, isPenalized)
        }

        val goodPool = scored.filterNot { it.penalized }
        val penalizedPool = scored.filter { it.penalized }

        val weightedOrder = ArrayList<Track>(candidates.size)
        weightedOrder.addAll(sampleWeightedByScore(goodPool, temperature = 1.8, random = random))
        weightedOrder.addAll(sampleWeightedByScore(penalizedPool, temperature = 2.0, random = random))

        val cooled = reorderWithArtistCooldown(
            candidates = weightedOrder,
            initialRecentArtists = listOf(seed.artist),
            artistCooldown = 2
        )
        return listOf(seed) + cooled
    }

    private fun sampleWeightedByScore(
        items: List<ScoredCandidate>,
        temperature: Double,
        random: Random
    ): List<Track> {
        if (items.size <= 1) return items.map { it.track }
        val maxScore = items.maxOf { it.score }.toDouble()
        val keyed = ArrayList<Pair<Double, Track>>(items.size)
        for (item in items) {
            val delta = ((item.score.toDouble() - maxScore) / temperature).coerceIn(-14.0, 0.0)
            val weight = exp(delta)
            val u = random.nextDouble().coerceIn(1e-12, 1.0 - 1e-12)
            val sortKey = -ln(u) / weight
            keyed.add(sortKey to item.track)
        }
        keyed.sortBy { it.first }
        return keyed.map { it.second }
    }

    /**
     * True Shuffle (Anti-Clump + Freshness Memory):
     * - Every song plays once before any repeats.
     * - Songs with older or zero [lastPlayedMsFor] timestamps tend to appear earlier.
     * - Spreads artists using O(N) cooldown lookahead, ignoring "Unknown Artist" / blank.
     * - Runs in O(N log N) so large libraries stay instant.
     */
    fun trueShuffle(
        tracks: List<Track>,
        startWith: Track? = null,
        recentArtists: List<String> = emptyList(),
        artistCooldown: Int = 2,
        lastPlayedMsFor: (Track) -> Long = { 0L },
        random: Random = Random.Default
    ): List<Track> {
        if (tracks.size <= 1) return tracks

        var anchor: Track? = null
        val pool = ArrayList<Track>(tracks.size)
        if (startWith != null) {
            for (t in tracks) {
                if (anchor == null && t.uri == startWith.uri) {
                    anchor = t
                } else {
                    pool.add(t)
                }
            }
        } else {
            pool.addAll(tracks)
        }

        // Uniform baseline shuffle breaks ties randomly
        pool.shuffle(random)

        val baseOrder: List<Track> = if (pool.size > 1) {
            val times = LongArray(pool.size)
            var hasHistory = false
            var playedCount = 0
            for (i in pool.indices) {
                val ts = lastPlayedMsFor(pool[i]).coerceAtLeast(0L)
                times[i] = ts
                if (ts > 0L) {
                    hasHistory = true
                    playedCount++
                }
            }
            if (!hasHistory) {
                pool
            } else {
                // Rank indices by lastPlayedMs ascending (0L first, oldest -> newest), tie-broken uniformly by pool order
                val sortedPlayedIndices = (0 until pool.size)
                    .filter { times[it] > 0L }
                    .sortedBy { times[it] }
                val rankOfIndex = IntArray(pool.size) { -1 }
                for (r in sortedPlayedIndices.indices) {
                    rankOfIndex[sortedPlayedIndices[r]] = r
                }

                val keyed = ArrayList<Pair<Double, Track>>(pool.size)
                val maxPlayedRank = (playedCount - 1).coerceAtLeast(1).toDouble()
                for (i in pool.indices) {
                    val weight = if (times[i] <= 0L) {
                        8.0
                    } else {
                        val ageFraction = 1.0 - (rankOfIndex[i].toDouble() / maxPlayedRank)
                        1.0 + 3.5 * ageFraction
                    }
                    val u = random.nextDouble().coerceIn(1e-12, 1.0 - 1e-12)
                    val sortKey = -ln(u) / weight
                    keyed.add(sortKey to pool[i])
                }
                keyed.sortBy { it.first }
                keyed.map { it.second }
            }
        } else {
            pool
        }

        val initialRecent = if (anchor != null) recentArtists + anchor.artist else recentArtists
        val spaced = reorderWithArtistCooldown(
            candidates = baseOrder,
            initialRecentArtists = initialRecent,
            artistCooldown = artistCooldown
        )
        return if (anchor != null) {
            ArrayList<Track>(spaced.size + 1).apply {
                add(anchor)
                addAll(spaced)
            }
        } else {
            spaced
        }
    }

    private data class DeferredTrack(
        val seq: Int,
        val track: Track,
        val artistKey: String
    )

    private fun reorderWithArtistCooldown(
        candidates: List<Track>,
        initialRecentArtists: List<String>,
        artistCooldown: Int
    ): List<Track> {
        val cooldown = artistCooldown.coerceAtLeast(1)
        if (candidates.size <= 1) return candidates

        val recentDeque = ArrayDeque<String>(cooldown + 1)
        for (artist in initialRecentArtists) {
            val key = artistCooldownKey(artist) ?: continue
            if (recentDeque.size >= cooldown) recentDeque.removeFirst()
            recentDeque.addLast(key)
        }

        fun pushRecent(key: String?) {
            if (key == null) return
            if (recentDeque.size >= cooldown) recentDeque.removeFirst()
            recentDeque.addLast(key)
        }

        val deferredByArtist = HashMap<String, ArrayDeque<DeferredTrack>>()
        var cursor = 0
        var seqCounter = 0
        val result = ArrayList<Track>(candidates.size)

        while (result.size < candidates.size) {
            // 1. Drain earliest deferred item whose artist is no longer on cooldown
            var eligibleKey: String? = null
            var bestSeq = Int.MAX_VALUE
            if (deferredByArtist.isNotEmpty()) {
                for ((key, q) in deferredByArtist) {
                    if (!recentDeque.contains(key)) {
                        val seq = q.first().seq
                        if (seq < bestSeq) {
                            bestSeq = seq
                            eligibleKey = key
                        }
                    }
                }
            }
            if (eligibleKey != null) {
                val q = deferredByArtist[eligibleKey]!!
                val chosen = q.removeFirst()
                if (q.isEmpty()) deferredByArtist.remove(eligibleKey)
                result.add(chosen.track)
                pushRecent(chosen.artistKey)
                continue
            }

            // 2. Scan forward in candidates for an off-cooldown track (or unknown artist)
            var picked: Track? = null
            var pickedKey: String? = null
            while (cursor < candidates.size) {
                val cand = candidates[cursor]
                val seq = seqCounter++
                cursor++
                val key = artistCooldownKey(cand.artist)
                if (key == null || !recentDeque.contains(key)) {
                    picked = cand
                    pickedKey = key
                    break
                } else {
                    deferredByArtist.getOrPut(key) { ArrayDeque() }
                        .addLast(DeferredTrack(seq, cand, key))
                }
            }

            if (picked != null) {
                result.add(picked)
                pushRecent(pickedKey)
                continue
            }

            // 3. All remaining tracks are currently in deferredByArtist; avoid immediate back-to-back if possible
            val lastArtist = recentDeque.lastOrNull()
            var fallbackKey: String? = null
            var fallbackSeq = Int.MAX_VALUE
            for ((key, q) in deferredByArtist) {
                if (key != lastArtist) {
                    val seq = q.first().seq
                    if (seq < fallbackSeq) {
                        fallbackSeq = seq
                        fallbackKey = key
                    }
                }
            }
            if (fallbackKey == null) {
                for ((key, q) in deferredByArtist) {
                    val seq = q.first().seq
                    if (seq < fallbackSeq) {
                        fallbackSeq = seq
                        fallbackKey = key
                    }
                }
            }
            val keyToPop = fallbackKey ?: break
            val q = deferredByArtist[keyToPop]!!
            val chosen = q.removeFirst()
            if (q.isEmpty()) deferredByArtist.remove(keyToPop)
            result.add(chosen.track)
            pushRecent(chosen.artistKey)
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
