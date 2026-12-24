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
 *
 * Includes strict hash validation and canonical base-directory path traversal protection.
 */
class TempoAssetCache(private val context: Context) {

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
        return if (target.exists()) runCatching { target.delete() }.getOrDefault(false) else false
    }

    /**
     * Deletes ONLY fetched encrypted `.tempo` cover files (preserves local extracted `art_*.jpg`).
     */
    fun clearAllFetchedCovers(): Int {
        var count = 0
        artworkDir.listFiles { f -> f.isFile && f.name.endsWith(".tempo") }
            ?.forEach { file ->
                if (runCatching { file.delete() }.getOrDefault(false)) count++
            }
        return count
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
        private val SAFE_HASH_REGEX = Regex("^[a-zA-Z0-9_-]{4,80}$")

        /**
         * Validates and sanitizes a cache hash so path separators or traversal sequences can never slip in.
         */
        fun sanitizeHash(raw: String): String {
            val trimmed = raw.trim()
            if (SAFE_HASH_REGEX.matches(trimmed)) return trimmed
            val digest = MessageDigest.getInstance("SHA-256").digest(trimmed.toByteArray(Charsets.UTF_8))
            return digest.take(16).joinToString("") { "%02x".format(it) }
        }

        /**
         * Resolves `{baseDir}/{safeHash}.tempo` and verifies the canonical path stays strictly inside [baseDir].
         */
        fun resolveTempoFile(baseDir: File, contentHash: String): File? {
            if (contentHash.isBlank()) return null
            val safe = sanitizeHash(contentHash)
            val candidate = File(baseDir, "$safe.tempo")
            return runCatching {
                val baseCanonical = baseDir.canonicalFile.path
                val targetCanonical = candidate.canonicalFile.path
                if (targetCanonical.startsWith(baseCanonical + File.separator)) candidate else null
            }.getOrNull()
        }

        /**
         * Returns true ONLY when the active network declares both INTERNET and VALIDATED capabilities.
         */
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
