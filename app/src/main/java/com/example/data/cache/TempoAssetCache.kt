package com.example.data.cache

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.File
import java.security.MessageDigest

/**
 * Encrypted internal asset cache storing lyrics and cover art strictly as `.tempo` files:
 * - `filesDir/lyrics/{contentHash}.tempo`
 * - `filesDir/artwork/{contentHash}.tempo`
 * - Per-track cover metadata markers: `.url` (source URL), `.bad` (rejected URLs),
 *   `.skip` (skip embedded art after user rejection), `.none` (`v2`, 2-day negative cache).
 *
 * Includes strict hash validation and canonical base-directory path traversal protection.
 */
class TempoAssetCache(
    private val context: Context,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {

    val lyricsDir: File by lazy {
        File(context.filesDir, "lyrics").apply { if (!exists()) mkdirs() }
    }

    val artworkDir: File by lazy {
        File(context.filesDir, "artwork").apply { if (!exists()) mkdirs() }
    }

    fun writeLyrics(contentHash: String, text: String): Boolean {
        if (text.isBlank()) return false
        val target = resolveTempoFile(lyricsDir, contentHash) ?: return false
        val encrypted = TempoCryptoStore.encrypt(text.toByteArray(Charsets.UTF_8)) ?: return false
        return writeAtomic(target, encrypted)
    }

    fun readLyrics(contentHash: String): String? {
        val target = resolveTempoFile(lyricsDir, contentHash) ?: return null
        if (!target.exists() || target.length() == 0L) return null
        val bytes = runCatching { target.readBytes() }.getOrNull() ?: return null
        val decrypted = TempoCryptoStore.decrypt(bytes) ?: return null
        return decrypted.toString(Charsets.UTF_8).takeIf { it.isNotBlank() }
    }

    fun clearLyrics(contentHash: String): Boolean {
        val target = resolveTempoFile(lyricsDir, contentHash) ?: return false
        return if (target.exists()) runCatching { target.delete() }.getOrDefault(false) else false
    }

    fun clearAllLyrics(): Int {
        var count = 0
        lyricsDir.listFiles { f -> f.isFile && (f.name.endsWith(".tempo") || f.name.endsWith(".lrc")) }
            ?.forEach { file ->
                if (runCatching { file.delete() }.getOrDefault(false)) count++
            }
        return count
    }

    fun writeCoverBytes(contentHash: String, jpegBytes: ByteArray): Boolean {
        if (jpegBytes.isEmpty()) return false
        val target = resolveTempoFile(artworkDir, contentHash) ?: return false
        val encrypted = TempoCryptoStore.encrypt(jpegBytes) ?: return false
        return writeAtomic(target, encrypted)
    }

    fun readCoverBytes(contentHash: String): ByteArray? {
        val target = resolveTempoFile(artworkDir, contentHash) ?: return null
        if (!target.exists() || target.length() == 0L) return null
        val bytes = runCatching { target.readBytes() }.getOrNull() ?: return null
        return TempoCryptoStore.decrypt(bytes)?.takeIf { it.isNotEmpty() }
    }

    fun hasCover(contentHash: String): Boolean {
        val target = resolveTempoFile(artworkDir, contentHash) ?: return false
        return target.exists() && target.length() > 28L
    }

    fun hasLyrics(contentHash: String): Boolean {
        val target = resolveTempoFile(lyricsDir, contentHash) ?: return false
        return target.exists() && target.length() > 28L
    }

    fun clearCover(contentHash: String): Boolean {
        val target = resolveTempoFile(artworkDir, contentHash) ?: return false
        resolveMarkerFile(artworkDir, contentHash, ".url")?.let { if (it.exists()) runCatching { it.delete() } }
        return if (target.exists()) runCatching { target.delete() }.getOrDefault(false) else false
    }

    /**
     * Deletes ONLY fetched encrypted `.tempo` cover files (preserves local extracted `art_*.jpg`).
     */
    fun clearAllFetchedCovers(): Int {
        var count = 0
        artworkDir.listFiles { f ->
            f.isFile && (f.name.endsWith(".tempo") || f.name.endsWith(".url"))
        }?.forEach { file ->
            if (runCatching { file.delete() }.getOrDefault(false)) {
                if (file.name.endsWith(".tempo")) count++
            }
        }
        return count
    }

    // ---- Cover metadata helpers (v2 negative cache, rejected URLs, skip embedded) ----

    fun writeCoverUrl(contentHash: String, url: String) {
        if (url.isBlank()) return
        val file = resolveMarkerFile(artworkDir, contentHash, ".url") ?: return
        writeAtomic(file, url.trim().toByteArray(Charsets.UTF_8))
    }

    fun readCoverUrl(contentHash: String): String? {
        val file = resolveMarkerFile(artworkDir, contentHash, ".url") ?: return null
        if (!file.exists()) return null
        return runCatching { file.readText(Charsets.UTF_8).trim() }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    fun markNoCover(contentHash: String) {
        val file = resolveMarkerFile(artworkDir, contentHash, ".none") ?: return
        if (writeAtomic(file, NONE_MARKER.toByteArray(Charsets.UTF_8))) {
            runCatching { file.setLastModified(clockMs()) }
        }
    }

    fun isRecentlyNoCover(contentHash: String): Boolean {
        val file = resolveMarkerFile(artworkDir, contentHash, ".none") ?: return false
        if (!file.exists()) return false
        val ageMs = clockMs() - file.lastModified()
        if (ageMs >= NONE_TTL_MS || ageMs < -NONE_TTL_MS) return false
        return runCatching { file.readText(Charsets.UTF_8).trim() == NONE_MARKER }.getOrDefault(false)
    }

    fun clearNoCover(contentHash: String): Boolean {
        val file = resolveMarkerFile(artworkDir, contentHash, ".none") ?: return false
        return if (file.exists()) runCatching { file.delete() }.getOrDefault(false) else false
    }

    /** Clears every remembered `.none` ("no cover found") marker without deleting saved covers. */
    fun clearAllNoCoverMarkers(): Int {
        var count = 0
        artworkDir.listFiles { f -> f.isFile && f.name.endsWith(".none") }
            ?.forEach { file ->
                if (runCatching { file.delete() }.getOrDefault(false)) count++
            }
        return count
    }

    fun addBadCoverUrl(contentHash: String, url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        val file = resolveMarkerFile(artworkDir, contentHash, ".bad") ?: return
        val existing = readBadCoverUrls(contentHash)
        if (existing.any { it.equals(trimmed, ignoreCase = true) }) return
        val updated = (existing + trimmed).joinToString("\n") + "\n"
        writeAtomic(file, updated.toByteArray(Charsets.UTF_8))
    }

    fun readBadCoverUrls(contentHash: String): Set<String> {
        val file = resolveMarkerFile(artworkDir, contentHash, ".bad") ?: return emptySet()
        if (!file.exists()) return emptySet()
        return runCatching {
            file.readLines(Charsets.UTF_8)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
        }.getOrDefault(emptySet())
    }

    fun isBadCoverUrl(contentHash: String, url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        return readBadCoverUrls(contentHash).any { it.equals(trimmed, ignoreCase = true) }
    }

    fun markSkipEmbedded(contentHash: String) {
        val file = resolveMarkerFile(artworkDir, contentHash, ".skip") ?: return
        writeAtomic(file, "1".toByteArray(Charsets.UTF_8))
    }

    fun clearSkipEmbedded(contentHash: String) {
        val file = resolveMarkerFile(artworkDir, contentHash, ".skip") ?: return
        if (file.exists()) runCatching { file.delete() }
    }

    fun shouldSkipEmbedded(contentHash: String): Boolean {
        val file = resolveMarkerFile(artworkDir, contentHash, ".skip") ?: return false
        return file.exists()
    }

    fun getAllSkippedEmbeddedHashes(): Set<String> {
        return artworkDir.listFiles { f -> f.isFile && f.name.endsWith(".skip") }
            ?.map { it.name.removeSuffix(".skip") }
            ?.toSet()
            ?: emptySet()
    }

    /**
     * "This cover is wrong": records the current online cover URL (if any) in `.bad`,
     * deletes the cached fetched `.tempo`, `.url`, and `.none` files, and sets `.skip`
     * so embedded artwork is skipped on display and subsequent lookups.
     */
    fun rejectCover(contentHash: String, explicitUrl: String? = null): String? {
        val url = explicitUrl?.trim()?.ifEmpty { null } ?: readCoverUrl(contentHash)
        if (!url.isNullOrEmpty()) {
            addBadCoverUrl(contentHash, url)
        }
        resolveTempoFile(artworkDir, contentHash)?.let { if (it.exists()) runCatching { it.delete() } }
        resolveMarkerFile(artworkDir, contentHash, ".url")?.let { if (it.exists()) runCatching { it.delete() } }
        clearNoCover(contentHash)
        markSkipEmbedded(contentHash)
        return url
    }

    private fun writeAtomic(dest: File, data: ByteArray): Boolean {
        val parent = dest.parentFile ?: return false
        if (!parent.exists()) parent.mkdirs()
        val tmp = File(parent, "${dest.name}.tmp")
        return runCatching {
            tmp.writeBytes(data)
            if (tmp.renameTo(dest)) {
                true
            } else {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
                true
            }
        }.getOrElse {
            runCatching { tmp.delete() }
            false
        }
    }

    companion object {
        const val OFFLINE_ERROR_MESSAGE = "Not connected to the internet"
        const val NONE_MARKER = "v2"
        const val NONE_TTL_MS = 2L * 24L * 60L * 60L * 1000L // 2 days
        private val SAFE_HASH_REGEX = Regex("^[a-zA-Z0-9_-]{4,80}$")

        fun sanitizeHash(raw: String): String {
            val trimmed = raw.trim()
            if (SAFE_HASH_REGEX.matches(trimmed)) return trimmed
            val digest = MessageDigest.getInstance("SHA-256").digest(trimmed.toByteArray(Charsets.UTF_8))
            return digest.take(16).joinToString("") { "%02x".format(it) }
        }

        fun resolveTempoFile(baseDir: File, contentHash: String): File? =
            resolveMarkerFile(baseDir, contentHash, ".tempo")

        fun resolveMarkerFile(baseDir: File, contentHash: String, extension: String): File? {
            if (contentHash.isBlank()) return null
            val safe = sanitizeHash(contentHash)
            val candidate = File(baseDir, "$safe$extension")
            return runCatching {
                val baseCanonical = baseDir.canonicalFile.path
                val targetCanonical = candidate.canonicalFile.path
                if (targetCanonical.startsWith(baseCanonical + File.separator)) candidate else null
            }.getOrNull()
        }

        fun isOnline(context: Context): Boolean {
            return runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    ?: return false
                val network = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(network) ?: return false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }.getOrDefault(false)
        }
    }
}
