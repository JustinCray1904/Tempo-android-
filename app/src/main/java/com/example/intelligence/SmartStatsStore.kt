package com.example.intelligence

import androidx.compose.runtime.Immutable
import com.example.data.model.Track
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.security.MessageDigest
import kotlin.math.roundToInt

/**
 * Pillar 3 & 5: Content-Hash Stats, Completion vs. Skip Score,
 * and Surface-Area Decay ("Forgotten Gems").
 */
@Immutable
@JsonClass(generateAdapter = true)
data class TrackListenStats(
    val contentHash: String,
    val playCount: Int = 0,
    val earlySkips: Int = 0,
    val completions: Int = 0,
    val outroSkips: Int = 0,
    val totalScore: Float = 0f,
    val lastPlayedMs: Long = 0L,
    val lastHeardMs: Long = 0L,
    val firstSeenMs: Long = System.currentTimeMillis()
) {
    val completionPercent: Int
        get() {
            val attempts = (completions + earlySkips + outroSkips).coerceAtLeast(1)
            return (((completions + outroSkips * 0.8f) / attempts) * 100f).roundToInt().coerceIn(0, 100)
        }
}

@Immutable
@JsonClass(generateAdapter = true)
data class AudioAnalysisEntry(
    val contentHash: String,
    val rmsLevel: Float = 0.18f,
    val gainDbOffset: Float = 0f,
    val tailIsQuiet: Boolean = false,
    val bpm: Int? = null,
    val camelotKey: String? = null,
    val integratedLufs: Float? = null,
    val samplePeakLinear: Float = 0f,
    val replayGainDb: Float? = null,
    val leadingSilenceMs: Long = 0L,
    val trailingSilenceMs: Long = 0L,
    val hasSoundInFirst250Ms: Boolean = true,
    val hasSoundInLast250Ms: Boolean = true,
    val explicitGaplessTag: Boolean = false,
    val hasSpectrum: Boolean = false,
    val spectrumKey: String? = null,
    val hasWaveform: Boolean = false,
    val waveformKey: String? = null,
    val analysisVersion: Int = ANALYSIS_VERSION,
    val analyzedAtMs: Long = System.currentTimeMillis()
) {
    companion object {
        const val ANALYSIS_VERSION = 3
    }
}

@Immutable
@JsonClass(generateAdapter = true)
data class UriHashMapping(
    val uri: String,
    val contentHash: String,
    val sizeBytes: Long = -1L,
    val lastModifiedMs: Long = -1L
)

@Immutable
@JsonClass(generateAdapter = true)
data class SmartStatsSnapshot(
    val statsByHash: Map<String, TrackListenStats> = emptyMap(),
    val vibeEdges: Map<String, Map<String, Int>> = emptyMap(),
    val analysisByHash: Map<String, AudioAnalysisEntry> = emptyMap(),
    val uriMappings: Map<String, UriHashMapping> = emptyMap()
)

object SmartStatsCodec {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val adapter = moshi.adapter(SmartStatsSnapshot::class.java)

    fun encode(snapshot: SmartStatsSnapshot): String = runCatching {
        adapter.toJson(snapshot)
    }.getOrDefault("")

    fun decode(raw: String?): SmartStatsSnapshot {
        if (raw.isNullOrBlank()) return SmartStatsSnapshot()
        val decoded = runCatching { adapter.fromJson(raw) }.getOrNull() ?: return SmartStatsSnapshot()
        // Discard stale v1 entries produced before real PCM decoding / ReplayGain analysis
        val validAnalysis = decoded.analysisByHash.filterValues {
            it.analysisVersion >= AudioAnalysisEntry.ANALYSIS_VERSION
        }
        return if (validAnalysis.size == decoded.analysisByHash.size) decoded
        else decoded.copy(analysisByHash = validAnalysis)
    }
}

object SmartStatsEngine {

    /**
     * Deterministic SHA-256 fallback key when raw file bytes aren't available yet.
     * Once a track is scanned in background, its real byte-sampled SHA-256 is stored.
     */
    fun fallbackContentHash(track: Track): String {
        val signature = "${track.title.lowercase().trim()}|${track.artist.lowercase().trim()}|${track.durationMs / 1000L}"
        return sha256Hex(signature.toByteArray(Charsets.UTF_8)).take(24)
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(((b.toInt() ushr 4) and 0xF).toString(16))
            sb.append((b.toInt() and 0xF).toString(16))
        }
        return sb.toString()
    }

    /**
     * Checks whether a persisted URI->contentHash mapping and its audio analysis are still valid
     * for the file's current size/mtime fingerprint so unchanged files aren't re-analyzed and
     * replaced files are detected automatically.
     */
    fun isCachedMappingValid(
        mapping: UriHashMapping?,
        analysis: AudioAnalysisEntry?,
        currentSizeBytes: Long,
        currentLastModifiedMs: Long
    ): Boolean {
        if (mapping == null || mapping.contentHash.isBlank()) return false
        if (analysis == null || analysis.analysisVersion < AudioAnalysisEntry.ANALYSIS_VERSION) return false
        if (mapping.sizeBytes >= 0L && currentSizeBytes >= 0L && mapping.sizeBytes != currentSizeBytes) return false
        if (mapping.lastModifiedMs > 0L && currentLastModifiedMs > 0L && mapping.lastModifiedMs != currentLastModifiedMs) return false
        val hasComparableSize = mapping.sizeBytes >= 0L && currentSizeBytes >= 0L
        val hasComparableTime = mapping.lastModifiedMs > 0L && currentLastModifiedMs > 0L
        return hasComparableSize || hasComparableTime
    }

    /**
     * Migrates any listen stats and vibe graph edges saved under [fallbackHash] into [realHash],
     * merging counts cleanly and removing the stale fallback keys.
     */
    fun migrateFallbackHash(
        snapshot: SmartStatsSnapshot,
        fallbackHash: String,
        realHash: String
    ): SmartStatsSnapshot {
        if (fallbackHash.isBlank() || realHash.isBlank() || fallbackHash == realHash) return snapshot

        val hasStats = snapshot.statsByHash.containsKey(fallbackHash)
        val hasOutgoing = snapshot.vibeEdges.containsKey(fallbackHash)
        val hasIncoming = snapshot.vibeEdges.values.any { it.containsKey(fallbackHash) }
        if (!hasStats && !hasOutgoing && !hasIncoming) return snapshot

        val nextStats = snapshot.statsByHash.toMutableMap()
        val fbStats = nextStats.remove(fallbackHash)
        if (fbStats != null) {
            val existing = nextStats[realHash]
            nextStats[realHash] = if (existing == null) {
                fbStats.copy(contentHash = realHash)
            } else {
                existing.copy(
                    playCount = existing.playCount + fbStats.playCount,
                    earlySkips = existing.earlySkips + fbStats.earlySkips,
                    completions = existing.completions + fbStats.completions,
                    outroSkips = existing.outroSkips + fbStats.outroSkips,
                    totalScore = existing.totalScore + fbStats.totalScore,
                    lastPlayedMs = maxOf(existing.lastPlayedMs, fbStats.lastPlayedMs),
                    lastHeardMs = maxOf(existing.lastHeardMs, fbStats.lastHeardMs),
                    firstSeenMs = minOf(existing.firstSeenMs, fbStats.firstSeenMs)
                )
            }
        }

        val nextEdges = mutableMapOf<String, MutableMap<String, Int>>()
        val outgoingFromFallback = snapshot.vibeEdges[fallbackHash].orEmpty()
        for ((src, targets) in snapshot.vibeEdges) {
            if (src == fallbackHash) continue
            val updatedTargets = mutableMapOf<String, Int>()
            for ((dst, count) in targets) {
                val resolvedDst = if (dst == fallbackHash) realHash else dst
                if (resolvedDst != src && count > 0) {
                    updatedTargets[resolvedDst] = (updatedTargets[resolvedDst] ?: 0) + count
                }
            }
            if (updatedTargets.isNotEmpty()) {
                nextEdges[src] = updatedTargets
            }
        }
        if (outgoingFromFallback.isNotEmpty()) {
            val realTargets = nextEdges.getOrPut(realHash) { mutableMapOf() }
            for ((dst, count) in outgoingFromFallback) {
                val resolvedDst = if (dst == fallbackHash) realHash else dst
                if (resolvedDst != realHash && count > 0) {
                    realTargets[resolvedDst] = (realTargets[resolvedDst] ?: 0) + count
                }
            }
            if (realTargets.isEmpty()) nextEdges.remove(realHash)
        }

        return snapshot.copy(
            statsByHash = nextStats,
            vibeEdges = nextEdges
        )
    }

    /**
     * Records that a track started playing so shuffle memory preserves recency
     * across app restarts even if playback pauses before completion.
     * Existing completion, skip, and play-count stats are preserved untouched.
     */
    fun recordTrackStarted(
        snapshot: SmartStatsSnapshot,
        contentHash: String,
        nowMs: Long = System.currentTimeMillis()
    ): SmartStatsSnapshot {
        val prev = snapshot.statsByHash[contentHash] ?: TrackListenStats(
            contentHash = contentHash,
            firstSeenMs = nowMs
        )
        val nextLastPlayed = maxOf(prev.lastPlayedMs, nowMs)
        if (prev.lastPlayedMs == nextLastPlayed && snapshot.statsByHash.containsKey(contentHash)) {
            return snapshot
        }
        val updated = prev.copy(lastPlayedMs = nextLastPlayed)
        return snapshot.copy(
            statsByHash = snapshot.statsByHash.toMutableMap().apply { put(contentHash, updated) }
        )
    }

    /**
     * Completion vs. Skip Score:
     * - < 15% early skip -> negative skip penalty (-1.5)
     * - >= 75% natural finish -> positive complete (+2.0, increments playCount)
     * - 85–95% outro skip -> neutral/mild positive (+0.5, NOT punished as a skip!)
     * - 15–74% partial listen -> mild positive (+0.3, increments playCount if >= 45%)
     */
    fun recordListenOutcome(
        snapshot: SmartStatsSnapshot,
        contentHash: String,
        listenRatio: Float,
        nowMs: Long = System.currentTimeMillis(),
        manualOutroSkip: Boolean = false
    ): SmartStatsSnapshot {
        val clamped = listenRatio.coerceIn(0f, 1f)
        val prev = snapshot.statsByHash[contentHash] ?: TrackListenStats(
            contentHash = contentHash,
            firstSeenMs = nowMs
        )

        val updated = when {
            manualOutroSkip && clamped in 0.85f..0.96f -> prev.copy(
                playCount = prev.playCount + 1,
                outroSkips = prev.outroSkips + 1,
                totalScore = prev.totalScore + 0.5f,
                lastPlayedMs = nowMs,
                lastHeardMs = maxOf(prev.lastHeardMs, nowMs)
            )
            clamped >= 0.75f -> prev.copy(
                playCount = prev.playCount + 1,
                completions = prev.completions + 1,
                totalScore = prev.totalScore + 2.0f,
                lastPlayedMs = nowMs,
                lastHeardMs = maxOf(prev.lastHeardMs, nowMs)
            )
            clamped < 0.15f -> prev.copy(
                earlySkips = prev.earlySkips + 1,
                totalScore = prev.totalScore - 1.5f,
                lastPlayedMs = nowMs
            )
            clamped >= 0.45f -> prev.copy(
                playCount = prev.playCount + 1,
                totalScore = prev.totalScore + 0.6f,
                lastPlayedMs = nowMs,
                lastHeardMs = maxOf(prev.lastHeardMs, nowMs)
            )
            else -> prev.copy(
                totalScore = prev.totalScore + 0.15f,
                lastPlayedMs = nowMs,
                lastHeardMs = maxOf(prev.lastHeardMs, nowMs)
            )
        }

        return snapshot.copy(
            statsByHash = snapshot.statsByHash.toMutableMap().apply { put(contentHash, updated) }
        )
    }

    /**
     * Records a local Vibe Graph transition edge A -> B.
     */
    fun recordVibeTransition(
        snapshot: SmartStatsSnapshot,
        fromHash: String,
        toHash: String
    ): SmartStatsSnapshot {
        if (fromHash.isBlank() || toHash.isBlank() || fromHash == toHash) return snapshot
        val inner = snapshot.vibeEdges[fromHash]?.toMutableMap() ?: mutableMapOf()
        inner[toHash] = (inner[toHash] ?: 0) + 1
        val nextEdges = snapshot.vibeEdges.toMutableMap()
        nextEdges[fromHash] = inner
        return snapshot.copy(vibeEdges = nextEdges)
    }

    /**
     * Returns the #1 Most Played track with strictly more than 15 plays (> 15),
     * or null if no track has exceeded 15 plays yet.
     */
    fun mostPlayedTrack(
        tracks: List<Track>,
        snapshot: SmartStatsSnapshot,
        hashFor: (Track) -> String,
        minPlayCountExclusive: Int = 15
    ): Pair<Track, TrackListenStats>? {
        return tracks
            .asSequence()
            .mapNotNull { track ->
                val stats = snapshot.statsByHash[hashFor(track)] ?: return@mapNotNull null
                if (stats.playCount <= minPlayCountExclusive) return@mapNotNull null
                track to stats
            }
            .sortedWith(
                compareByDescending<Pair<Track, TrackListenStats>> { it.second.playCount }
                    .thenByDescending { it.second.totalScore }
                    .thenByDescending { it.second.lastPlayedMs }
            )
            .firstOrNull()
    }

    /**
     * Most Played list: tracks with at least [minPlayCount] plays (inclusive, default 5;
     * a play requires listening to >= 45%), sorted highest count first, deduplicated by hash.
     */
    fun mostPlayedList(
        tracks: List<Track>,
        snapshot: SmartStatsSnapshot,
        hashFor: (Track) -> String,
        minPlayCount: Int = 5,
        limit: Int = 50
    ): List<Pair<Track, TrackListenStats>> {
        val seenHashes = HashSet<String>()
        return tracks
            .asSequence()
            .mapNotNull { track ->
                val hash = hashFor(track)
                val stats = snapshot.statsByHash[hash] ?: return@mapNotNull null
                if (stats.playCount < minPlayCount) return@mapNotNull null
                Triple(hash, track, stats)
            }
            .sortedWith(
                compareByDescending<Triple<String, Track, TrackListenStats>> { it.third.playCount }
                    .thenByDescending { it.third.totalScore }
                    .thenByDescending { it.third.lastHeardMs }
                    .thenByDescending { it.third.lastPlayedMs }
            )
            .filter { seenHashes.add(it.first) }
            .take(limit)
            .map { it.second to it.third }
            .toList()
    }

    /**
     * Recently Played list: tracks heard to >= 15%, newest first, no duplicates, capped at [limit].
     * Preserves legacy pre-Round-4 played tracks if [TrackListenStats.lastHeardMs] is 0.
     */
    fun recentlyPlayedList(
        tracks: List<Track>,
        snapshot: SmartStatsSnapshot,
        hashFor: (Track) -> String,
        limit: Int = 100
    ): List<Track> {
        val seenHashes = HashSet<String>()
        return tracks
            .asSequence()
            .mapNotNull { track ->
                val hash = hashFor(track)
                val stats = snapshot.statsByHash[hash] ?: return@mapNotNull null
                val heardAt = when {
                    stats.lastHeardMs > 0L -> stats.lastHeardMs
                    stats.playCount > 0 || stats.completions > 0 || stats.outroSkips > 0 -> stats.lastPlayedMs
                    else -> 0L
                }
                if (heardAt <= 0L) return@mapNotNull null
                Triple(hash, track, heardAt)
            }
            .sortedByDescending { it.third }
            .filter { seenHashes.add(it.first) }
            .take(limit)
            .map { it.second }
            .toList()
    }

    /**
     * Surface-Area Decay ("Forgotten Gems" / Dug Up shelf):
     * Surfaces tracks that haven't been played recently and have a healthy
     * positive completion/skip score.
     */
    fun forgottenGems(
        tracks: List<Track>,
        snapshot: SmartStatsSnapshot,
        hashFor: (Track) -> String,
        nowMs: Long = System.currentTimeMillis(),
        minDaysUnplayed: Long = 7L,
        limit: Int = 8
    ): List<Track> {
        val minAgeMs = minDaysUnplayed * 24L * 60L * 60L * 1000L
        return tracks
            .asSequence()
            .mapNotNull { track ->
                val stats = snapshot.statsByHash[hashFor(track)] ?: return@mapNotNull null
                if (stats.lastPlayedMs <= 0L) return@mapNotNull null
                val ageMs = nowMs - stats.lastPlayedMs
                if (ageMs < minAgeMs) return@mapNotNull null
                if (stats.totalScore <= 0f || stats.earlySkips > stats.completions + 1) return@mapNotNull null
                val ageDays = ageMs / (24f * 60f * 60f * 1000f)
                val decayScore = (1f + stats.totalScore) * (1f + (ageDays / 30f).coerceAtMost(3f))
                track to decayScore
            }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
            .toList()
    }
}
