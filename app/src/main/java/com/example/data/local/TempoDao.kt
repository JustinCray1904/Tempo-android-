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

    // Videos
    @Query("SELECT * FROM videos ORDER BY addedAt DESC")
    fun observeVideos(): Flow<List<VideoEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVideos(videos: List<VideoEntity>)

    @Query("UPDATE videos SET lastPositionMs = :positionMs WHERE id = :videoId")
    suspend fun updateVideoPosition(videoId: String, positionMs: Long)

    @Query("DELETE FROM videos WHERE id = :videoId")
    suspend fun deleteVideo(videoId: String)

    @Query("DELETE FROM videos WHERE id IN (:videoIds)")
    suspend fun deleteVideosByIds(videoIds: List<String>)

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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertImportedAudio(items: List<ImportedAudioEntity>)

    @Query("DELETE FROM imported_audio WHERE uri = :uri")
    suspend fun deleteImportedAudio(uri: String)
}
