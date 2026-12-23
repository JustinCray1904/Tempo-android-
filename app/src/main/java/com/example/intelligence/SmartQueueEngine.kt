package com.example.intelligence

import androidx.compose.runtime.Immutable
import com.example.data.model.Track
import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random

@Immutable
data class HarmonicProfile(
    val bpm: Int,
    val camelotKey: String
)

/**
 * Pillar 2: Queue, Flow & Recommendations Intelligence
 * - Local "Vibe Graph" (Offline Radio based on learned A -> B transitions & audio affinity)
 * - Camelot / Harmonic Transition Queue ("DJ Flow")
 * - True Shuffle (Anti-Clump artist/folder cooldown)
 */
object SmartQueueEngine {

    private val BPM_TAG_REGEX = Regex("\\b([6-9]\\d|1\\d\\d|200)\\s*bpm\\b", RegexOption.IGNORE_CASE)
    private val CAMELOT_TAG_REGEX = Regex("\\b(1[0-2]|[1-9])([AB])\\b", RegexOption.IGNORE_CASE)

    /**
     * Estimates or reads explicit BPM and Camelot harmonic key (1A..12B).
     */
    fun estimateHarmonicProfile(
        contentHash: String,
        title: String,
        durationMs: Long,
        mood: SmartMoodCategory
    ): HarmonicProfile {
        val taggedKey = CAMELOT_TAG_REGEX.find(title)?.value?.uppercase()
        val taggedBpm = BPM_TAG_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()

        val hashSeed = contentHash.take(8).toLongOrNull(16) ?: title.hashCode().toLong()
        val positiveSeed = abs(hashSeed)

        val bpm = taggedBpm ?: when (mood) {
            SmartMoodCategory.CHILL -> 76 + (positiveSeed % 22).toInt()
            SmartMoodCategory.LATE_NIGHT -> 84 + (positiveSeed % 26).toInt()
            SmartMoodCategory.ENERGY -> 124 + (positiveSeed % 28).toInt()
            SmartMoodCategory.BEATS -> 118 + (positiveSeed % 30).toInt()
            SmartMoodCategory.LOOPS_DEMOS -> 95 + (positiveSeed % 35).toInt()
            SmartMoodCategory.ACAPELLA -> 92 + (positiveSeed % 26).toInt()
            SmartMoodCategory.MUSIC, SmartMoodCategory.ALL -> {
                val base = if (durationMs in 1..160_000L) 118 else 96
                base + (positiveSeed % 34).toInt()
            }
        }.coerceIn(68, 174)

        val camelot = taggedKey ?: run {
            val number = (positiveSeed % 12).toInt() + 1
            val letter = if ((positiveSeed / 12) % 2L == 0L) "A" else "B"
            "$number$letter"
        }

        return HarmonicProfile(bpm = bpm, camelotKey = camelot)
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
     * Scores DJ transition compatibility (0.0..1.0) combining Camelot key closeness
     * and BPM tempo proximity (ideal within ±8%).
     */
    fun djCompatibilityScore(a: HarmonicProfile, b: HarmonicProfile): Float {
        val keyDist = camelotDistance(a.camelotKey, b.camelotKey)
        val keyScore = when (keyDist) {
            0 -> 1.0f
            1 -> 0.88f
            2 -> 0.56f
            3 -> 0.30f
            else -> 0.12f
        }
        val maxBpm = maxOf(a.bpm, b.bpm).coerceAtLeast(1)
        val bpmPctDiff = abs(a.bpm - b.bpm).toFloat() / maxBpm.toFloat()
        val bpmScore = when {
            bpmPctDiff <= 0.04f -> 1.0f
            bpmPctDiff <= 0.08f -> 0.85f
            bpmPctDiff <= 0.14f -> 0.55f
            else -> 0.20f
        }
        return (keyScore * 0.60f + bpmScore * 0.40f).coerceIn(0f, 1f)
    }

    /**
     * Orders tracks into a smooth harmonic DJ Flow starting from [seed].
     */
    fun buildDjFlowQueue(
        seed: Track,
        pool: List<Track>,
        profiles: Map<String, HarmonicProfile>,
        hashFor: (Track) -> String
    ): List<Track> {
        if (pool.size <= 1) return listOf(seed)
        val remaining = pool.filterNot { it.uri == seed.uri }.toMutableList()
        val result = mutableListOf(seed)
        var current = seed

        while (remaining.isNotEmpty()) {
            val curProfile = profiles[hashFor(current)]
                ?: estimateHarmonicProfile(hashFor(current), current.title, current.durationMs, SmartMoodCategory.MUSIC)

            val bestIdx = remaining.indices.maxByOrNull { idx ->
                val cand = remaining[idx]
                val candProfile = profiles[hashFor(cand)]
                    ?: estimateHarmonicProfile(hashFor(cand), cand.title, cand.durationMs, SmartMoodCategory.MUSIC)
                djCompatibilityScore(curProfile, candProfile)
            } ?: 0

            val next = remaining.removeAt(bestIdx)
            result.add(next)
            current = next
        }
        return result
    }

    /**
     * Local "Vibe Graph" offline radio builder using learned A -> B transitions,
     * shared mood/artist affinity, and harmonic compatibility.
     */
    fun buildVibeRadioQueue(
        seed: Track,
        pool: List<Track>,
        vibeEdges: Map<String, Map<String, Int>>,
        moodByHash: Map<String, SmartMoodCategory>,
        profiles: Map<String, HarmonicProfile>,
        hashFor: (Track) -> String
    ): List<Track> {
        val seedHash = hashFor(seed)
        val seedMood = moodByHash[seedHash] ?: TrackMetadataIntelligence.classifyMood(seed)
        val seedProfile = profiles[seedHash]
            ?: estimateHarmonicProfile(seedHash, seed.title, seed.durationMs, seedMood)

        val candidates = pool.filter { it.uri != seed.uri }
        if (candidates.isEmpty()) return listOf(seed)

        val outgoing = vibeEdges[seedHash].orEmpty()
        val ranked = candidates.sortedByDescending { cand ->
            val candHash = hashFor(cand)
            val directEdge = outgoing[candHash] ?: 0
            val reverseEdge = vibeEdges[candHash]?.get(seedHash) ?: 0
            val candMood = moodByHash[candHash] ?: TrackMetadataIntelligence.classifyMood(cand)
            val candProfile = profiles[candHash]
                ?: estimateHarmonicProfile(candHash, cand.title, cand.durationMs, candMood)

            var score = 0f
            // Learned local listening habits weigh heavily
            score += directEdge * 3.2f + reverseEdge * 1.4f
            if (candMood == seedMood) score += 2.0f
            if (cand.artist.equals(seed.artist, ignoreCase = true) && cand.artist != "Unknown Artist") {
                score += 1.2f
            }
            if (cand.album.equals(seed.album, ignoreCase = true) && cand.album != "Unknown Album") {
                score += 0.6f
            }
            score += djCompatibilityScore(seedProfile, candProfile) * 2.2f
            score
        }

        // Apply light anti-clump pass over ranked radio tail so one artist never dominates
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
