package com.example.intelligence

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Pure waveform constants and math helpers following the Tempo reference
 * (`WaveformLoader.cs`, `WaveformBar.cs`, `WaveformCache.cs`).
 */
object WaveformPeaks {
    const val BUCKETS = 300
    const val SILENCE_PEAK_THRESHOLD = 0.0001f
    const val POWER_EXPONENT = 0.8
    const val MIN_BAR_PEAK = 0.06f
    const val PLACEHOLDER_PEAK = 0.10f

    /**
     * Normalizes raw peak values into 0f..1f using the 0.8 power curve so quiet
     * passages remain visually legible. Returns null if the track is silent/invalid.
     */
    fun normalize(raw: FloatArray): FloatArray? {
        if (raw.isEmpty()) return null
        var overall = 0f
        for (p in raw) {
            if (p.isFinite() && p > overall) overall = p
        }
        if (overall < SILENCE_PEAK_THRESHOLD) return null
        val out = FloatArray(raw.size)
        for (i in raw.indices) {
            val ratio = (raw[i].coerceAtLeast(0f) / overall).coerceIn(0f, 1f).toDouble()
            out[i] = ratio.pow(POWER_EXPONENT).toFloat().coerceIn(0f, 1f)
        }
        return out
    }

    /**
     * Downsamples [peaks] into exactly [barCount] visual bar amplitudes by taking the
     * maximum peak in each bucket slice, matching `WaveformBar.cs`.
     */
    fun downsampleForBars(peaks: FloatArray?, barCount: Int): FloatArray {
        val count = max(1, barCount)
        val result = FloatArray(count)
        if (peaks == null || peaks.isEmpty()) {
            result.fill(PLACEHOLDER_PEAK)
            return result
        }
        val len = peaks.size
        for (i in 0 until count) {
            val from = floor(i.toDouble() * len / count).toInt().coerceIn(0, len - 1)
            val to = max(from + 1, floor((i + 1).toDouble() * len / count).toInt()).coerceAtMost(len)
            var peak = 0f
            for (k in from until to) {
                val v = peaks[k]
                if (v.isFinite() && v > peak) peak = v
            }
            result[i] = max(MIN_BAR_PEAK, peak.coerceIn(0f, 1f))
        }
        return result
    }
}

/**
 * Single-pass waveform peak accumulator fed directly from the existing
 * `MediaExtractor` + `MediaCodec` PCM decode loop (no second decode pass).
 *
 * Uses adaptive chunk compaction so tracks of ANY duration — short clips,
 * 3-minute songs, or multi-hour mixes — yield evenly spaced [WaveformPeaks.BUCKETS]
 * peaks in bounded memory (~5 KB) even when container duration metadata is wrong.
 */
class WaveformBuilder(
    private val targetBuckets: Int = WaveformPeaks.BUCKETS,
    initialChunkFrames: Int = 512
) {
    private val maxChunks = targetBuckets * 4 // 1200 chunks -> ~4.8 KB
    private var chunkFrames: Int = initialChunkFrames.coerceAtLeast(1)
    private val chunks = FloatArray(maxChunks)
    private var chunkCount = 0
    private var currentMax = 0f
    private var framesInCurrent = 0

    fun pushMono(sample: Float) {
        val v = abs(sample)
        if (v.isFinite() && v > currentMax) {
            currentMax = v
        }
        framesInCurrent++
        if (framesInCurrent >= chunkFrames) {
            commitChunk(currentMax)
            currentMax = 0f
            framesInCurrent = 0
        }
    }

    private fun commitChunk(value: Float) {
        if (chunkCount >= maxChunks) {
            compactChunks()
        }
        chunks[chunkCount++] = value
    }

    private fun compactChunks() {
        val pairs = chunkCount / 2
        for (i in 0 until pairs) {
            chunks[i] = max(chunks[i * 2], chunks[i * 2 + 1])
        }
        if (chunkCount % 2 == 1) {
            chunks[pairs] = chunks[chunkCount - 1]
            chunkCount = pairs + 1
        } else {
            chunkCount = pairs
        }
        chunkFrames *= 2
    }

    fun build(): FloatArray? {
        if (framesInCurrent > 0) {
            commitChunk(currentMax)
            currentMax = 0f
            framesInCurrent = 0
        }
        if (chunkCount == 0) return null

        val rawBuckets = FloatArray(targetBuckets)
        for (i in 0 until targetBuckets) {
            val from = floor(i.toDouble() * chunkCount / targetBuckets).toInt().coerceIn(0, chunkCount - 1)
            val to = max(from + 1, floor((i + 1).toDouble() * chunkCount / targetBuckets).toInt())
                .coerceAtMost(chunkCount)
            var peak = 0f
            for (k in from until to) {
                val v = chunks[k]
                if (v > peak) peak = v
            }
            rawBuckets[i] = peak
        }
        return WaveformPeaks.normalize(rawBuckets)
    }
}

/**
 * Atomic, deflate-compressed binary disk cache for per-song waveform peaks.
 *
 * Faithful Kotlin port of `WaveformCache.cs`:
 * - Format: magic `"TWF1"` (little-endian `0x31465754`) | peak count (int32 LE) | float32 LE peaks,
 *   all deflate-compressed.
 * - Keyed by SHA-256 of `uri|sizeBytes|lastModifiedMs|ANALYSIS_VERSION` so replaced/edited files
 *   are re-analyzed automatically.
 * - Atomic temp-file write + rename; unreadable or mismatched files are discarded safely.
 * - Oldest entries are pruned once per process when file count exceeds [maxFiles].
 */
class WaveformCache(
    private val cacheDir: File,
    private val maxFiles: Int = DEFAULT_MAX_FILES
) {
    @Volatile
    private var pruned = false

    init {
        if (!cacheDir.exists()) {
            cacheDir.mkdirs()
        }
    }

    private fun fileForKey(key: String): File = File(cacheDir, "$key.wf")

    fun load(key: String?): FloatArray? {
        if (key.isNullOrBlank()) return null
        val file = fileForKey(key)
        if (!file.exists() || file.length() == 0L) return null
        return try {
            FileInputStream(file).use { fis ->
                InflaterInputStream(BufferedInputStream(fis, 4096)).use { inflater ->
                    DataInputStream(inflater).use { input ->
                        val headerBytes = ByteArray(HEADER_BYTES)
                        input.readFully(headerBytes)
                        val header = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
                        val magic = header.int
                        val peakCount = header.int
                        if (magic != MAGIC || peakCount != WaveformPeaks.BUCKETS) {
                            return discard(file)
                        }
                        val peakBytes = ByteArray(peakCount * FLOAT_BYTES)
                        input.readFully(peakBytes)
                        val floatBuf = ByteBuffer.wrap(peakBytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                        val peaks = FloatArray(peakCount)
                        for (i in 0 until peakCount) {
                            val v = floatBuf.get(i)
                            if (!v.isFinite() || v < 0f || v > 1.01f) {
                                return discard(file)
                            }
                            peaks[i] = v.coerceIn(0f, 1f)
                        }
                        runCatching { file.setLastModified(System.currentTimeMillis()) }
                        peaks
                    }
                }
            }
        } catch (_: Exception) {
            discard(file)
        }
    }

    fun save(key: String, peaks: FloatArray): Boolean {
        if (key.isBlank() || peaks.size != WaveformPeaks.BUCKETS) return false
        val ok = runCatching {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val target = fileForKey(key)
            val temp = File(cacheDir, "$key.wf.tmp.${System.nanoTime()}")
            try {
                val payload = ByteBuffer.allocate(HEADER_BYTES + peaks.size * FLOAT_BYTES)
                    .order(ByteOrder.LITTLE_ENDIAN)
                payload.putInt(MAGIC)
                payload.putInt(peaks.size)
                for (p in peaks) {
                    payload.putFloat(if (p.isFinite()) p.coerceIn(0f, 1f) else 0f)
                }
                val bytes = payload.array()

                FileOutputStream(temp).use { fos ->
                    val deflater = Deflater(Deflater.BEST_SPEED)
                    try {
                        DeflaterOutputStream(BufferedOutputStream(fos, 4096), deflater).use { out ->
                            out.write(bytes)
                            out.flush()
                        }
                    } finally {
                        deflater.end()
                    }
                    runCatching { fos.fd.sync() }
                }
                if (!temp.renameTo(target)) {
                    if (target.exists()) target.delete()
                    if (!temp.renameTo(target)) {
                        temp.delete()
                        return false
                    }
                }
                true
            } finally {
                if (temp.exists()) temp.delete()
            }
        }.getOrDefault(false)

        if (ok) pruneIfNeeded()
        return ok
    }

    fun exists(key: String?): Boolean {
        if (key.isNullOrBlank()) return false
        return fileForKey(key).let { it.exists() && it.length() > 0L }
    }

    fun delete(key: String?) {
        if (key.isNullOrBlank()) return
        runCatching { fileForKey(key).delete() }
    }

    private fun discard(file: File): FloatArray? {
        runCatching { file.delete() }
        return null
    }

    private fun pruneIfNeeded() {
        if (pruned) return
        pruned = true
        runCatching {
            val files = cacheDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".wf") }
                ?: return
            if (files.size <= maxFiles) return
            val dropCount = min(files.size, files.size - (maxFiles * 4 / 5))
            files.sortedBy { it.lastModified() }
                .take(dropCount)
                .forEach { old -> runCatching { old.delete() } }
        }
    }

    companion object {
        const val MAGIC = 0x31465754 // "TWF1" little-endian
        const val HEADER_BYTES = 8
        const val FLOAT_BYTES = 4
        const val DEFAULT_MAX_FILES = 3000

        fun buildCacheKey(
            uri: String,
            sizeBytes: Long,
            lastModifiedMs: Long,
            analysisVersion: Int = AudioAnalysisEntry.ANALYSIS_VERSION
        ): String = SpectrumCache.buildCacheKey(uri, sizeBytes, lastModifiedMs, analysisVersion)
    }
}

/**
 * Pure partial-waveform normalization helper (~15 updates per track, flat un-decoded tail)
 * matching `WaveformLoader.cs`. Kept pure JVM for direct unit testing.
 */
object WaveformPartialHelper {
    const val TARGET_UPDATES = 15
    const val FIRST_PARTIAL_BUCKET = 2

    fun reportInterval(buckets: Int = WaveformPeaks.BUCKETS): Int =
        max(1, buckets / TARGET_UPDATES)

    /**
     * Returns true when decoding should publish a partial waveform snapshot.
     * Fires early at [FIRST_PARTIAL_BUCKET] so the user sees bars immediately (~0.6% of track),
     * then roughly every [reportInterval] buckets for ~15 total updates.
     */
    fun shouldReportPartial(
        completedBucket: Int,
        reportedBucket: Int,
        buckets: Int = WaveformPeaks.BUCKETS
    ): Boolean {
        if (completedBucket <= reportedBucket) return false
        if (reportedBucket == 0 && completedBucket >= FIRST_PARTIAL_BUCKET) return true
        return completedBucket - reportedBucket >= reportInterval(buckets)
    }

    /**
     * Produces a snapshot of [rawPeaks] up to [completedBucket] (exclusive), normalized
     * against the running maximum using the 0.8 power curve, with un-decoded tail left at 0f.
     * Returns null if nothing above [WaveformPeaks.SILENCE_PEAK_THRESHOLD] has been decoded yet.
     */
    fun buildPartialSnapshot(rawPeaks: FloatArray, completedBucket: Int): FloatArray? {
        val upto = completedBucket.coerceIn(0, rawPeaks.size)
        if (upto <= 0) return null
        var runningMax = 0f
        for (i in 0 until upto) {
            val v = rawPeaks[i]
            if (v.isFinite() && v > runningMax) runningMax = v
        }
        if (runningMax < WaveformPeaks.SILENCE_PEAK_THRESHOLD) return null
        val shown = FloatArray(rawPeaks.size)
        for (i in 0 until upto) {
            val ratio = (rawPeaks[i].coerceAtLeast(0f) / runningMax).coerceIn(0f, 1f).toDouble()
            shown[i] = ratio.pow(WaveformPeaks.POWER_EXPONENT).toFloat().coerceIn(0f, 1f)
        }
        return shown
    }
}

/**
 * Pure planner ordering background waveform prefetch work:
 * current track first, next track second, remaining tracks after, skipping cached items.
 */
object WaveformPrefetchPlanner {
    fun orderedUncached(
        libraryUris: List<String>,
        currentUri: String?,
        nextUri: String?,
        isCached: (String) -> Boolean
    ): List<String> {
        val seen = HashSet<String>(libraryUris.size + 2)
        val result = ArrayList<String>(libraryUris.size)
        fun consider(uri: String?) {
            if (uri.isNullOrBlank()) return
            if (!seen.add(uri)) return
            if (!isCached(uri)) result.add(uri)
        }
        consider(currentUri)
        consider(nextUri)
        for (uri in libraryUris) {
            consider(uri)
        }
        return result
    }
}

