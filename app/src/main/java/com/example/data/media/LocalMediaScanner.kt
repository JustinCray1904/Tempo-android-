package com.example.data.media

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.data.local.CachedAudioEntity
import com.example.data.local.ImportedAudioEntity
import com.example.data.local.VideoEntity
import com.example.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

data class TrackDetailsInfo(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val mimeType: String,
    val bitrateKbps: Int = 0,
    val sampleRateHz: Int = 0,
    val sizeBytes: Long = 0L,
    val sourceLabel: String = "Local Library",
    val folderName: String = ""
)

data class FolderScanResult(
    val uris: List<Uri>,
    val hitFileLimit: Boolean = false,
    val hitDepthLimit: Boolean = false
)

data class SafAudioEntry(
    val uri: Uri,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val mimeType: String
)

data class AudioFolderScanResult(
    val entries: List<SafAudioEntry>,
    val folderLabel: String,
    val hitFileLimit: Boolean = false,
    val hitDepthLimit: Boolean = false
)

data class SafVideoEntry(
    val uri: Uri,
    val folderName: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val mimeType: String
)

data class VideoFolderScanResult(
    val entries: List<SafVideoEntry>,
    val folderLabel: String,
    val hitFileLimit: Boolean = false,
    val hitDepthLimit: Boolean = false
)

data class AudioImportReport(
    val importedCount: Int,
    val failedCount: Int = 0,
    val failureSampleReason: String? = null,
    val hitFileLimit: Boolean = false,
    val hitDepthLimit: Boolean = false
)

data class VideoImportReport(
    val importedCount: Int,
    val failedCount: Int = 0,
    val folderName: String = "",
    val hitFileLimit: Boolean = false,
    val hitDepthLimit: Boolean = false
)

class LocalMediaScanner(private val context: Context) {

    // Stored in filesDir (outside cacheDir) so Android never evicts imported cover artwork.
    private val artworkDir: File
        get() = File(context.filesDir, "artwork").apply { if (!exists()) mkdirs() }

    private val noArtworkIndexFile: File
        get() = File(context.filesDir, "no_artwork_index.txt")

    @Volatile
    private var noArtworkKeysCache: MutableSet<String>? = null

    private fun noArtworkKey(track: Track): String = "${track.uri}|${track.lastModifiedMs}"

    private fun loadNoArtworkKeys(): MutableSet<String> {
        noArtworkKeysCache?.let { return it }
        val loaded = runCatching {
            if (noArtworkIndexFile.exists()) {
                noArtworkIndexFile.readLines().map { it.trim() }.filter { it.isNotEmpty() }.toMutableSet()
            } else {
                mutableSetOf()
            }
        }.getOrDefault(mutableSetOf())
        noArtworkKeysCache = loaded
        return loaded
    }

    private fun persistNoArtworkKeys(keys: Set<String>) {
        runCatching {
            noArtworkIndexFile.writeText(keys.joinToString("\n"))
        }
    }

    /**
     * Checks whether embedded artwork was previously stored for [trackUri].
     */
    fun cachedArtworkUri(trackUri: String): String? {
        val file = artworkFileFor(trackUri)
        return if (file.exists() && file.length() > 0L) file.toURI().toString() else null
    }

    /**
     * Returns stored artwork URI or regenerates it from embedded tags if missing.
     */
    fun ensureArtworkUri(trackUri: String): String? {
        cachedArtworkUri(trackUri)?.let { return it }
        return extractEmbeddedArtworkUri(Uri.parse(trackUri))
    }

    private fun artworkFileFor(trackUri: String): File {
        return File(artworkDir, "art_${sha1Short(trackUri)}.jpg")
    }

    private fun cacheEmbeddedPicture(trackUri: String, retriever: MediaMetadataRetriever): String? {
        val dest = artworkFileFor(trackUri)
        if (dest.exists() && dest.length() > 0L) return dest.toURI().toString()
        val bytes = runCatching { retriever.embeddedPicture }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null
        return runCatching {
            dest.writeBytes(bytes)
            dest.toURI().toString()
        }.getOrNull()
    }

    private fun extractEmbeddedArtworkUri(uri: Uri): String? {
        val cached = cachedArtworkUri(uri.toString())
        if (cached != null) return cached
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            cacheEmbeddedPicture(uri.toString(), retriever)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun isAlbumArtOpenable(artUri: Uri): Boolean {
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(artUri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    private fun extractFolderFromRelativePath(relPath: String?): String {
        if (relPath.isNullOrBlank()) return ""
        val clean = relPath.trim().trimEnd('/')
        return clean.substringAfterLast('/', clean).ifBlank { "" }
    }

    private fun extractFolderFromDataPath(dataPath: String?): String {
        if (dataPath.isNullOrBlank()) return ""
        return runCatching { File(dataPath).parentFile?.name.orEmpty() }.getOrDefault("")
    }

    suspend fun scanDeviceAudio(): List<Track> = withContext(Dispatchers.IO) {
        val tracks = mutableListOf<Track>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projectionList = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.IS_MUSIC,
            MediaStore.Audio.Media.TRACK
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projectionList.add(MediaStore.Audio.Media.RELATIVE_PATH)
        } else {
            @Suppress("DEPRECATION")
            projectionList.add(MediaStore.Audio.Media.DATA)
        }

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 5000"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"

        val albumArtBase = Uri.parse("content://media/external/audio/albumart")

        try {
            context.contentResolver.query(
                collection,
                projectionList.toTypedArray(),
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val modCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
                val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val trackCol = cursor.getColumnIndex(MediaStore.Audio.Media.TRACK)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else -1
                @Suppress("DEPRECATION")
                val dataCol = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                } else -1

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(collection, id)
                    val albumId = cursor.getLong(albumIdCol)

                    // Fast path: reuse only already-cached artwork URI so scan returns immediately.
                    // Missing artwork is resolved asynchronously in fillMissingArtwork().
                    val artUri = cachedArtworkUri(contentUri.toString())

                    val rawArtist = cursor.getString(artistCol)?.trim().orEmpty()
                    val artist = if (rawArtist.isEmpty() || rawArtist == "<unknown>") "Unknown Artist" else rawArtist
                    val rawAlbum = cursor.getString(albumCol)?.trim().orEmpty()
                    val album = if (rawAlbum.isEmpty() || rawAlbum == "<unknown>") "Singles" else rawAlbum

                    val folderName = when {
                        relPathCol >= 0 -> extractFolderFromRelativePath(cursor.getString(relPathCol))
                        dataCol >= 0 -> extractFolderFromDataPath(cursor.getString(dataCol))
                        else -> ""
                    }.ifBlank { "Music" }

                    val modSec = if (modCol >= 0) cursor.getLong(modCol).coerceAtLeast(0L) else 0L
                    val sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol).coerceAtLeast(0L) else 0L
                    val rawTrackNum = if (trackCol >= 0 && !cursor.isNull(trackCol)) cursor.getInt(trackCol) else 0
                    val trackNumber = if (rawTrackNum > 0) rawTrackNum % 1000 else 0

                    tracks.add(
                        Track(
                            id = "ms_$id",
                            uri = contentUri.toString(),
                            title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Untitled Track",
                            artist = artist,
                            album = album,
                            albumId = albumId,
                            albumArtUri = artUri,
                            durationMs = cursor.getLong(durationCol),
                            dateAdded = cursor.getLong(dateCol),
                            mimeType = cursor.getString(mimeCol) ?: "audio/*",
                            folderName = folderName,
                            sizeBytes = sizeBytes,
                            lastModifiedMs = modSec * 1000L,
                            trackNumber = trackNumber
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            return@withContext emptyList()
        } catch (_: Exception) {
            return@withContext emptyList()
        }
        tracks
    }

    /**
     * Background artwork resolution for tracks without a cached artwork URI.
     * Persists confirmed no-artwork entries keyed by (uri|lastModifiedMs) so they
     * are never reopened on subsequent scans.
     */
    suspend fun fillMissingArtwork(
        tracks: List<Track>,
        onArtFound: suspend (id: String, artUri: String) -> Unit
    ) = withContext(Dispatchers.IO) {
        if (tracks.isEmpty()) return@withContext
        val albumArtBase = Uri.parse("content://media/external/audio/albumart")
        val noArtKeys = loadNoArtworkKeys()
        var noArtDirty = false

        for (track in tracks) {
            if (!track.albumArtUri.isNullOrBlank()) continue
            val key = noArtworkKey(track)
            if (key in noArtKeys) continue

            val cached = cachedArtworkUri(track.uri)
            if (cached != null) {
                onArtFound(track.id, cached)
                continue
            }

            val contentUri = runCatching { Uri.parse(track.uri) }.getOrNull() ?: continue
            val found = run {
                val candidate = if (track.albumId > 0L) ContentUris.withAppendedId(albumArtBase, track.albumId) else null
                if (candidate != null && isAlbumArtOpenable(candidate)) candidate.toString() else null
            } ?: extractEmbeddedArtworkUri(contentUri)

            if (found != null) {
                onArtFound(track.id, found)
            } else {
                noArtKeys.add(key)
                noArtDirty = true
            }
        }

        if (noArtDirty) {
            persistNoArtworkKeys(noArtKeys)
        }
    }

    fun trackToCachedEntity(track: Track): CachedAudioEntity = CachedAudioEntity(
        id = track.id,
        uri = track.uri,
        title = track.title,
        artist = track.artist,
        album = track.album,
        albumId = track.albumId,
        albumArtUri = track.albumArtUri,
        durationMs = track.durationMs,
        dateAdded = track.dateAdded,
        mimeType = track.mimeType,
        folderName = track.folderName,
        sizeBytes = track.sizeBytes,
        lastModifiedMs = track.lastModifiedMs
    )

    suspend fun extractAudioMetadata(
        uri: Uri,
        sourceTreeUri: String? = null,
        sizeOverride: Long? = null,
        lastModifiedOverride: Long? = null,
        mimeOverride: String? = null
    ): ImportedAudioEntity? = withContext(Dispatchers.IO) {
        val (displayName, queriedSize) = queryNameAndSize(uri)
        val safeName = displayName ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Imported Audio"
        val cleanName = safeName.substringBeforeLast('.')
        var title = cleanName
        var artist = "Local File"
        var album = "Imported"
        var durationMs = 0L
        val mime = mimeOverride?.takeIf { it.isNotBlank() }
            ?: context.contentResolver.getType(uri)
            ?: "audio/*"
        val sizeBytes = sizeOverride?.takeIf { it > 0L } ?: queriedSize

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }?.let { title = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() }?.let { artist = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() }?.let { album = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.let { durationMs = it }
            // Cache embedded APIC cover art so imported SAF tracks always show real artwork
            cacheEmbeddedPicture(uri.toString(), retriever)
        } catch (_: Exception) {
            // Keep display-name fallback when retriever cannot read tags
        } finally {
            runCatching { retriever.release() }
        }

        ImportedAudioEntity(
            uri = uri.toString(),
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            mimeType = mime,
            sizeBytes = sizeBytes,
            lastModifiedMs = lastModifiedOverride ?: 0L,
            sourceTreeUri = sourceTreeUri
        )
    }

    suspend fun extractTrackDetails(track: Track): TrackDetailsInfo = withContext(Dispatchers.IO) {
        val uri = Uri.parse(track.uri)
        var bitrateKbps = 0
        var sampleRateHz = 0
        var sizeBytes = track.sizeBytes

        if (sizeBytes <= 0L) {
            if (track.uri.startsWith("content://")) {
                sizeBytes = queryNameAndSize(uri).second
            } else if (track.uri.startsWith("android.resource://")) {
                runCatching {
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                        if (afd.length > 0L) sizeBytes = afd.length
                    }
                }
            }
        }

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            bitrateKbps = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0) / 1000
            sampleRateHz = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull() ?: 0
        } catch (_: Exception) {
            // Ignore unreadable metadata cleanly
        } finally {
            runCatching { retriever.release() }
        }

        val resolvedFolder = track.folderName.ifBlank {
            if (track.isImportedSaf) "Imported Folder" else "Device Storage"
        }
        val sourceLabel = when {
            track.isImportedSaf -> "Imported • $resolvedFolder"
            else -> "Device • $resolvedFolder"
        }

        TrackDetailsInfo(
            title = track.title,
            artist = track.artist,
            album = track.album,
            durationMs = track.durationMs,
            mimeType = track.mimeType,
            bitrateKbps = bitrateKbps,
            sampleRateHz = sampleRateHz,
            sizeBytes = sizeBytes,
            sourceLabel = sourceLabel,
            folderName = resolvedFolder
        )
    }

    suspend fun scanDocumentTreeForAudioEntries(treeUri: Uri): AudioFolderScanResult = withContext(Dispatchers.IO) {
        val results = mutableListOf<SafAudioEntry>()
        val folderLabel = resolveTreeDisplayName(treeUri)
        var hitFileLimit = false
        var hitDepthLimit = false
        try {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val flags = collectAudioEntriesFromFolder(treeUri, rootDocId, results, depth = 0)
            hitFileLimit = flags.first
            hitDepthLimit = flags.second
        } catch (_: Exception) {
            // Ignore inaccessible folders gracefully
        }
        AudioFolderScanResult(
            entries = results,
            folderLabel = folderLabel,
            hitFileLimit = hitFileLimit,
            hitDepthLimit = hitDepthLimit
        )
    }

    private fun collectAudioEntriesFromFolder(
        treeUri: Uri,
        documentId: String,
        out: MutableList<SafAudioEntry>,
        depth: Int
    ): Pair<Boolean, Boolean> {
        if (out.size >= MAX_FOLDER_FILES) return true to false
        if (depth > MAX_FOLDER_DEPTH) return false to true
        var hitFile = false
        var hitDepth = false
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                if (out.size >= MAX_FOLDER_FILES) {
                    hitFile = true
                    break
                }
                val childId = cursor.getString(0) ?: continue
                val mime = cursor.getString(1).orEmpty()
                val name = cursor.getString(2).orEmpty().lowercase()
                val sizeBytes = if (!cursor.isNull(3)) cursor.getLong(3).coerceAtLeast(0L) else 0L
                val lastMod = if (!cursor.isNull(4)) cursor.getLong(4).coerceAtLeast(0L) else 0L
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    val sub = collectAudioEntriesFromFolder(treeUri, childId, out, depth + 1)
                    hitFile = hitFile || sub.first
                    hitDepth = hitDepth || sub.second
                } else if (mime.startsWith("audio/") || AUDIO_EXTENSIONS.any { name.endsWith(it) }) {
                    out.add(
                        SafAudioEntry(
                            uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId),
                            sizeBytes = sizeBytes,
                            lastModifiedMs = lastMod,
                            mimeType = mime.ifBlank { "audio/*" }
                        )
                    )
                }
            }
        }
        return hitFile to hitDepth
    }

    suspend fun scanDocumentTreeForAudio(treeUri: Uri): FolderScanResult = withContext(Dispatchers.IO) {
        val result = scanDocumentTreeForAudioEntries(treeUri)
        FolderScanResult(
            uris = result.entries.map { it.uri },
            hitFileLimit = result.hitFileLimit,
            hitDepthLimit = result.hitDepthLimit
        )
    }

    fun resolveTreeDisplayName(treeUri: Uri): String {
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            queryDisplayName(docUri)?.takeIf { it.isNotBlank() }
                ?: docId.substringAfterLast(':').substringAfterLast('/').ifBlank { "Selected Folder" }
        }.getOrDefault("Selected Folder")
    }

    suspend fun scanDocumentTreeForVideos(treeUri: Uri): VideoFolderScanResult = withContext(Dispatchers.IO) {
        val results = mutableListOf<SafVideoEntry>()
        val rootFolderLabel = resolveTreeDisplayName(treeUri)
        var hitFileLimit = false
        var hitDepthLimit = false
        try {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val flags = collectVideosFromFolder(
                treeUri = treeUri,
                documentId = rootDocId,
                folderLabel = rootFolderLabel,
                out = results,
                depth = 0
            )
            hitFileLimit = flags.first
            hitDepthLimit = flags.second
        } catch (_: Exception) {
            // Ignore inaccessible folders gracefully
        }
        VideoFolderScanResult(
            entries = results,
            folderLabel = rootFolderLabel,
            hitFileLimit = hitFileLimit,
            hitDepthLimit = hitDepthLimit
        )
    }

    private fun collectVideosFromFolder(
        treeUri: Uri,
        documentId: String,
        folderLabel: String,
        out: MutableList<SafVideoEntry>,
        depth: Int
    ): Pair<Boolean, Boolean> {
        if (out.size >= MAX_FOLDER_FILES) return true to false
        if (depth > MAX_FOLDER_DEPTH) return false to true
        var hitFile = false
        var hitDepth = false
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                if (out.size >= MAX_FOLDER_FILES) {
                    hitFile = true
                    break
                }
                val childId = cursor.getString(0) ?: continue
                val mime = cursor.getString(1).orEmpty()
                val rawName = cursor.getString(2).orEmpty()
                val nameLower = rawName.lowercase()
                val sizeBytes = if (!cursor.isNull(3)) cursor.getLong(3).coerceAtLeast(0L) else 0L
                val lastMod = if (!cursor.isNull(4)) cursor.getLong(4).coerceAtLeast(0L) else 0L

                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    val subFolder = rawName.ifBlank { folderLabel }
                    val sub = collectVideosFromFolder(treeUri, childId, subFolder, out, depth + 1)
                    hitFile = hitFile || sub.first
                    hitDepth = hitDepth || sub.second
                } else if (mime.startsWith("video/") || VIDEO_EXTENSIONS.any { nameLower.endsWith(it) }) {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    out.add(
                        SafVideoEntry(
                            uri = docUri,
                            folderName = folderLabel,
                            sizeBytes = sizeBytes,
                            lastModifiedMs = lastMod,
                            mimeType = mime.ifBlank { "video/*" }
                        )
                    )
                }
            }
        }
        return hitFile to hitDepth
    }

    private val videoThumbDir: File
        get() = File(context.cacheDir, "video_thumbs").apply { if (!exists()) mkdirs() }

    private fun videoThumbFileFor(videoUri: String): File {
        return File(videoThumbDir, "vthumb_${sha1Short(videoUri)}.jpg")
    }

    fun cachedVideoThumbnailUri(videoUri: String): String? {
        val file = videoThumbFileFor(videoUri)
        return if (file.exists() && file.length() > 0L) file.toURI().toString() else null
    }

    /**
     * Generates (off main thread) and caches a crisp JPEG thumbnail for any local video URI.
     * Supports Android 9 (API 28) via MediaMetadataRetriever and API 29+ via ContentResolver.loadThumbnail.
     */
    suspend fun getOrCreateVideoThumbnail(videoUri: String): String? = withContext(Dispatchers.IO) {
        val dest = videoThumbFileFor(videoUri)
        if (dest.exists() && dest.length() > 0L) return@withContext dest.toURI().toString()
        val uri = Uri.parse(videoUri)
        val bitmap = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.loadThumbnail(uri, android.util.Size(480, 270), null)
            } else {
                null
            }
        }.getOrNull() ?: runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.frameAtTime
            } finally {
                runCatching { retriever.release() }
            }
        }.getOrNull() ?: return@withContext null

        val saved = runCatching {
            dest.outputStream().use { out ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out)
            }
            dest.toURI().toString()
        }.getOrNull()
        if (!bitmap.isRecycled) bitmap.recycle()
        saved
    }

    suspend fun scanDeviceVideos(): List<VideoEntity> = withContext(Dispatchers.IO) {
        val videos = mutableListOf<VideoEntity>()
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val projectionList = mutableListOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.TITLE,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DATE_MODIFIED,
            MediaStore.Video.Media.MIME_TYPE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projectionList.add(MediaStore.Video.Media.RELATIVE_PATH)
        } else {
            @Suppress("DEPRECATION")
            projectionList.add(MediaStore.Video.Media.DATA)
        }
        val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"
        try {
            context.contentResolver.query(
                collection,
                projectionList.toTypedArray(),
                null,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val modCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_MODIFIED)
                val mimeCol = cursor.getColumnIndex(MediaStore.Video.Media.MIME_TYPE)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                } else -1
                @Suppress("DEPRECATION")
                val dataCol = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.DATA)
                } else -1

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(collection, id)
                    val rawTitle = cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                        ?: cursor.getString(nameCol)?.substringBeforeLast('.')
                        ?: "Local Video"
                    val dateSec = cursor.getLong(dateCol)
                    val modSec = if (modCol >= 0) cursor.getLong(modCol).coerceAtLeast(0L) else 0L
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty().ifBlank { "video/*" } else "video/*"
                    val folderName = when {
                        relPathCol >= 0 -> extractFolderFromRelativePath(cursor.getString(relPathCol))
                        dataCol >= 0 -> extractFolderFromDataPath(cursor.getString(dataCol))
                        else -> ""
                    }.ifBlank { "Video" }

                    videos.add(
                        VideoEntity(
                            id = "msvid_$id",
                            uri = contentUri.toString(),
                            title = rawTitle,
                            durationMs = cursor.getLong(durCol).coerceAtLeast(0L),
                            width = cursor.getInt(wCol).coerceAtLeast(0),
                            height = cursor.getInt(hCol).coerceAtLeast(0),
                            sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L),
                            addedAt = if (dateSec > 0L) dateSec * 1000L else System.currentTimeMillis(),
                            folderName = folderName,
                            mimeType = mime,
                            lastModifiedMs = modSec * 1000L,
                            thumbnailUri = cachedVideoThumbnailUri(contentUri.toString()),
                            sourceTreeUri = null
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            return@withContext emptyList()
        } catch (_: Exception) {
            return@withContext emptyList()
        }
        videos
    }

    suspend fun extractVideoMetadata(
        uri: Uri,
        folderNameOverride: String? = null,
        sourceTreeUri: String? = null,
        sizeOverride: Long? = null,
        lastModifiedOverride: Long? = null,
        mimeOverride: String? = null
    ): VideoEntity = withContext(Dispatchers.IO) {
        val (displayName, queriedSize) = queryNameAndSize(uri)
        val cleanTitle = (displayName ?: uri.lastPathSegment ?: "Local Video").substringBeforeLast('.')
        val sizeBytes = sizeOverride?.takeIf { it > 0L } ?: queriedSize
        val mime = mimeOverride?.takeIf { it.isNotBlank() }
            ?: context.contentResolver.getType(uri)
            ?: "video/*"
        var durationMs = 0L
        var width = 0
        var height = 0

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
        } catch (_: Exception) {
            // Keep basic fallback metadata
        } finally {
            runCatching { retriever.release() }
        }

        val id = "vid_" + sha1Short(uri.toString())
        VideoEntity(
            id = id,
            uri = uri.toString(),
            title = cleanTitle,
            durationMs = durationMs,
            width = width,
            height = height,
            sizeBytes = sizeBytes,
            folderName = folderNameOverride?.takeIf { it.isNotBlank() } ?: "Imported Videos",
            mimeType = mime,
            lastModifiedMs = lastModifiedOverride ?: 0L,
            thumbnailUri = cachedVideoThumbnailUri(uri.toString()),
            sourceTreeUri = sourceTreeUri
        )
    }

    private fun queryDisplayName(uri: Uri): String? = queryNameAndSize(uri).first

    private fun queryNameAndSize(uri: Uri): Pair<String?, Long> {
        var cursor: Cursor? = null
        return try {
            cursor = context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )
            if (cursor != null && cursor.moveToFirst()) {
                val name = cursor.getString(0)
                val size = if (!cursor.isNull(1)) cursor.getLong(1) else 0L
                name to size
            } else {
                null to 0L
            }
        } catch (_: Exception) {
            null to 0L
        } finally {
            cursor?.close()
        }
    }

    private fun sha1Short(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-1").digest(input.toByteArray())
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val MAX_FOLDER_FILES = 500
        const val MAX_FOLDER_DEPTH = 4
        private val AUDIO_EXTENSIONS = listOf(".mp3", ".m4a", ".aac", ".flac", ".wav", ".ogg", ".opus", ".wma")
        private val VIDEO_EXTENSIONS = listOf(".mp4", ".mkv", ".webm", ".avi", ".mov", ".m4v", ".3gp", ".ts")
    }
}
