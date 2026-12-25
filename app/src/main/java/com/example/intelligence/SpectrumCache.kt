package com.example.intelligence

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Atomic, versioned, size-capped binary disk cache for per-song [SpectrumData].
 *
 * - Keyed by SHA-256 of `uri|sizeBytes|lastModifiedMs|ANALYSIS_VERSION`.
 * - Atomic writes via temp file + rename so crashes never leave corrupt entries.
 * - Automatically evicts oldest entries when total cache size exceeds [maxBytes].
 */
class SpectrumCache(
    private val cacheDir: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES
) {

    init {
        if (!cacheDir.exists()) {
            cacheDir.mkdirs()
        }
    }

    private fun fileForKey(key: String): File = File(cacheDir, "$key.spec")

    fun load(key: String?): SpectrumData? {
        if (key.isNullOrBlank()) return null
        val file = fileForKey(key)
        if (!file.exists() || file.length() < HEADER_BYTES) return null
        return runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(file), 8192)).use { input ->
                val magic = input.readInt()
                val version = input.readInt()
                val bands = input.readInt()
                val fps = input.readInt()
                val frames = input.readInt()
                if (magic != MAGIC || version != CACHE_VERSION || bands <= 0 || fps <= 0 || frames <= 0) {
                    return null
                }
                val expectedLen = frames * bands
                if (expectedLen <= 0 || expectedLen > MAX_SINGLE_SPECTRUM_BYTES) return null
                val bytes = ByteArray(expectedLen)
                input.readFully(bytes)
                // Touch mtime cheaply for LRU eviction ordering
                runCatching { file.setLastModified(System.currentTimeMillis()) }
                SpectrumData(values = bytes, frames = frames, bands = bands, framesPerSecond = fps)
            }
        }.getOrNull()
    }

    fun save(key: String, spectrum: SpectrumData): Boolean {
        if (key.isBlank() || spectrum.frames <= 0 || spectrum.values.size != spectrum.frames * spectrum.bands) {
            return false
        }
        if (spectrum.values.size > MAX_SINGLE_SPECTRUM_BYTES) return false

        val ok = runCatching {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val target = fileForKey(key)
            val temp = File(cacheDir, "$key.spec.tmp.${System.nanoTime()}")
            try {
                FileOutputStream(temp).use { fos ->
                    DataOutputStream(BufferedOutputStream(fos, 8192)).use { out ->
                        out.writeInt(MAGIC)
                        out.writeInt(CACHE_VERSION)
                        out.writeInt(spectrum.bands)
                        out.writeInt(spectrum.framesPerSecond)
                        out.writeInt(spectrum.frames)
                        out.write(spectrum.values)
                        out.flush()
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

        if (ok) evictIfNeeded()
        return ok
    }

    fun delete(key: String?) {
        if (key.isNullOrBlank()) return
        runCatching { fileForKey(key).delete() }
    }

    fun totalSizeBytes(): Long {
        val files = cacheDir.listFiles() ?: return 0L
        var sum = 0L
        for (f in files) {
            if (f.isFile) sum += f.length()
        }
        return sum
    }

    private fun evictIfNeeded() {
        val files = cacheDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".spec") }
            ?.toMutableList()
            ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        files.sortBy { it.lastModified() }
        for (f in files) {
            if (total <= maxBytes) break
            val len = f.length()
            if (f.delete()) {
                total -= len
            }
        }
    }

    companion object {
        const val MAGIC = 0x544D5350 // "TMSP"
        const val CACHE_VERSION = 3
        const val HEADER_BYTES = 20L
        const val DEFAULT_MAX_BYTES = 48L * 1024L * 1024L
        const val MAX_SINGLE_SPECTRUM_BYTES = 4 * 1024 * 1024 // ~27 min @ 30fps * 48 bands

        fun buildCacheKey(
            uri: String,
            sizeBytes: Long,
            lastModifiedMs: Long,
            analysisVersion: Int = AudioAnalysisEntry.ANALYSIS_VERSION
        ): String {
            return SmartStatsEngine.sha256Hex(
                "$uri|$sizeBytes|$lastModifiedMs|$analysisVersion".toByteArray(Charsets.UTF_8)
            ).take(32)
        }
    }
}
