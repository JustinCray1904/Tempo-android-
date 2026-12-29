package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TempoDao {

    // Playlists
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlist_tracks ORDER BY playlistId, position ASC")
    fun observeAllPlaylistTracks(): Flow<List<PlaylistTrackEntity>>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistById(playlistId: Long): PlaylistEntity?

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC")
    suspend fun getPlaylistTracks(playlistId: Long): List<PlaylistTrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, name: String)

    @Query("UPDATE playlists SET coverArtUri = :coverArtUri WHERE id = :playlistId")
    suspend fun updatePlaylistCover(playlistId: Long, coverArtUri: String?)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTracks(entries: List<PlaylistTrackEntity>)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: Long)

    @Transaction
    suspend fun replacePlaylistTracks(playlistId: Long, orderedUris: List<String>) {
        clearPlaylistTracks(playlistId)
        val entries = orderedUris.mapIndexed { index, uri ->
            PlaylistTrackEntity(playlistId = playlistId, trackUri = uri, position = index)
        }
        if (entries.isNotEmpty()) {
            insertPlaylistTracks(entries)
        }
    }

    // Custom Audio Mods (.tempmod)
    @Query("SELECT * FROM custom_audio_mods ORDER BY updatedAt DESC")
    fun observeCustomMods(): Flow<List<CustomAudioModEntity>>

    @Query("SELECT * FROM custom_audio_mods")
    suspend fun getCustomMods(): List<CustomAudioModEntity>

    @Query("SELECT * FROM custom_audio_mods WHERE id = :id LIMIT 1")
    suspend fun getCustomModById(id: String): CustomAudioModEntity?

    @Query("SELECT * FROM custom_audio_mods WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun getCustomModByName(name: String): CustomAudioModEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustomMod(mod: CustomAudioModEntity)

    @Query("DELETE FROM custom_audio_mods WHERE id = :id")
    suspend fun deleteCustomMod(id: String)

    // Videos (persisted cache)
    @Query("SELECT * FROM videos ORDER BY addedAt DESC")
    fun observeVideos(): Flow<List<VideoEntity>>

    @Query("SELECT * FROM videos")
    suspend fun getVideosOnce(): List<VideoEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVideos(videos: List<VideoEntity>)

    @Query("UPDATE videos SET lastPositionMs = :positionMs WHERE id = :videoId")
    suspend fun updateVideoPosition(videoId: String, positionMs: Long)

    @Query("UPDATE videos SET thumbnailUri = :thumbUri WHERE id = :videoId")
    suspend fun updateVideoThumbnail(videoId: String, thumbUri: String?)

    @Query("DELETE FROM videos WHERE id = :videoId")
    suspend fun deleteVideo(videoId: String)

    @Query("DELETE FROM videos WHERE id IN (:videoIds)")
    suspend fun deleteVideosByIds(videoIds: List<String>)

    // Video Playlists
    @Query("SELECT * FROM video_playlists ORDER BY createdAt DESC")
    fun observeVideoPlaylists(): Flow<List<VideoPlaylistEntity>>

    @Query("SELECT * FROM video_playlist_items ORDER BY playlistId, position ASC")
    fun observeAllVideoPlaylistItems(): Flow<List<VideoPlaylistItemEntity>>

    @Query("SELECT * FROM video_playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getVideoPlaylistById(playlistId: Long): VideoPlaylistEntity?

    @Query("SELECT * FROM video_playlist_items WHERE playlistId = :playlistId ORDER BY position ASC")
    suspend fun getVideoPlaylistItems(playlistId: Long): List<VideoPlaylistItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVideoPlaylist(playlist: VideoPlaylistEntity): Long

    @Query("UPDATE video_playlists SET name = :name WHERE id = :playlistId")
    suspend fun renameVideoPlaylist(playlistId: Long, name: String)

    @Query("UPDATE video_playlists SET coverArtUri = :coverArtUri WHERE id = :playlistId")
    suspend fun updateVideoPlaylistCover(playlistId: Long, coverArtUri: String?)

    @Query("DELETE FROM video_playlists WHERE id = :playlistId")
    suspend fun deleteVideoPlaylist(playlistId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVideoPlaylistItems(entries: List<VideoPlaylistItemEntity>)

    @Query("DELETE FROM video_playlist_items WHERE playlistId = :playlistId")
    suspend fun clearVideoPlaylistItems(playlistId: Long)

    @Transaction
    suspend fun replaceVideoPlaylistItems(playlistId: Long, orderedVideoIds: List<String>) {
        clearVideoPlaylistItems(playlistId)
        val entries = orderedVideoIds.mapIndexed { index, videoId ->
            VideoPlaylistItemEntity(playlistId = playlistId, videoId = videoId, position = index)
        }
        if (entries.isNotEmpty()) {
            insertVideoPlaylistItems(entries)
        }
    }

    // Cached Device Audio (0ms startup + quiet background delta sync)
    @Query("SELECT * FROM cached_audio ORDER BY title COLLATE NOCASE ASC")
    fun observeCachedAudio(): Flow<List<CachedAudioEntity>>

    @Query("SELECT * FROM cached_audio")
    suspend fun getCachedAudioOnce(): List<CachedAudioEntity>

    @Query("SELECT * FROM cached_audio ORDER BY title COLLATE NOCASE ASC")
    suspend fun getCachedAudioSnapshot(): List<CachedAudioEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCachedAudio(items: List<CachedAudioEntity>)

    @Query("DELETE FROM cached_audio WHERE id IN (:ids)")
    suspend fun deleteCachedAudioByIds(ids: List<String>)

    @Query("UPDATE cached_audio SET albumArtUri = :albumArtUri WHERE id = :id")
    suspend fun updateCachedAudioArtworkUri(id: String, albumArtUri: String?)

    // Favorites
    @Query("SELECT * FROM favorite_tracks")
    fun observeFavorites(): Flow<List<FavoriteTrackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavorite(favorite: FavoriteTrackEntity)

    @Query("DELETE FROM favorite_tracks WHERE trackUri = :trackUri")
    suspend fun removeFavorite(trackUri: String)

    // Imported SAF Audio
    @Query("SELECT * FROM imported_audio ORDER BY addedAt DESC")
    fun observeImportedAudio(): Flow<List<ImportedAudioEntity>>

    @Query("SELECT * FROM imported_audio")
    suspend fun getImportedAudioOnce(): List<ImportedAudioEntity>

    @Query("SELECT * FROM imported_audio ORDER BY addedAt DESC")
    suspend fun getImportedAudioSnapshot(): List<ImportedAudioEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertImportedAudio(items: List<ImportedAudioEntity>)

    @Query("DELETE FROM imported_audio WHERE uri = :uri")
    suspend fun deleteImportedAudio(uri: String)

    @Query("DELETE FROM imported_audio WHERE uri IN (:uris)")
    suspend fun deleteImportedAudioByUris(uris: List<String>)
}
