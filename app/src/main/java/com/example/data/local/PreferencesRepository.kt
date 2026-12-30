package com.example.data.local

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AnimationIntensity
import com.example.data.model.EqualizerParams
import com.example.data.model.RepeatMode
import com.example.data.model.SeekBarStyle
import com.example.data.model.TempoAccentColor
import com.example.data.model.TempoThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.tempoDataStore: DataStore<Preferences> by preferencesDataStore(name = "tempo_prefs")

@Immutable
data class AppPreferences(
    // Appearance & Theme
    val themeMode: TempoThemeMode = TempoThemeMode.DARK,
    val accentColor: TempoAccentColor = TempoAccentColor.AMBER,
    val hasCompletedOnboarding: Boolean = false,
    val customBackgroundUri: String? = null,
    val customBackgroundBlur: Float = 0f,
    // Performance & Motion
    val performanceModeEnabled: Boolean = false,
    val animationIntensity: AnimationIntensity = AnimationIntensity.FLUID,
    val ambientGlowEnabled: Boolean = true,
    val liveVisualizerEnabled: Boolean = true,
    val visualizerStrength: Float = 1.0f, // 0.2f..2.0f
    val hapticsEnabled: Boolean = true,
    // Playback & Transitions
    val gaplessEnabled: Boolean = true,
    val crossfadeSeconds: Int = 0, // 0 = off (gapless), 2..12s = equal-power crossfade
    val peakLimiterEnabled: Boolean = true,
    val resumeLastPosition: Boolean = true,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val seekBarStyle: SeekBarStyle = SeekBarStyle.NORMAL,
    val waveformPrefetchEnabled: Boolean = true,
    // Audio Mod & Equalizer Defaults
    val audioModStayOn: Boolean = true,
    val defaultTapeMode: Boolean = true,
    val activeSavedModId: String? = null,
    val equalizer: EqualizerParams = EqualizerParams(),
    // Smart Audio & Offline Intelligence
    val loudnessNormalizationEnabled: Boolean = true,
    val contextAwareAudioModEnabled: Boolean = true,
    val smartCrossfadeEnabled: Boolean = true,
    val trueShuffleEnabled: Boolean = true,
    val djFlowEnabled: Boolean = false,
    // Persisted SAF Folder Trees (Audio & Video Watchlists)
    val savedAudioTreeUris: Set<String> = emptySet(),
    val savedVideoTreeUris: Set<String> = emptySet(),
    // First-Time-Only Discovery Prompts & Splash
    val hasSeenSplash: Boolean = false,
    val hasSeenMissingCoverPrompt: Boolean = false,
    val hasSeenMissingLyricsPrompt: Boolean = false,
    val youtubeCoverFallbackEnabled: Boolean = false,
    val hasSeenYoutubeFallbackPrompt: Boolean = false,
    val favoriteVideoIds: Set<String> = emptySet(),
    // Persisted Scroll Positions
    val songsScrollIndex: Int = 0,
    val songsScrollOffset: Int = 0,
    val albumsScrollIndex: Int = 0,
    val albumsScrollOffset: Int = 0,
    val artistsScrollIndex: Int = 0,
    val artistsScrollOffset: Int = 0,
    val videosScrollIndex: Int = 0,
    val videosScrollOffset: Int = 0,
    // Resume Snapshot
    val lastTrackUri: String? = null,
    val lastPositionMs: Long = 0L
) {
    companion object {
        const val MIN_CUSTOM_BG_BLUR = 0f
        const val MAX_CUSTOM_BG_BLUR = 60f
        const val MIN_VIZ_STRENGTH = 0.2f
        const val MAX_VIZ_STRENGTH = 2.0f
    }
}

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_COLOR = stringPreferencesKey("accent_color")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val CUSTOM_BG_URI = stringPreferencesKey("custom_bg_uri")
        val CUSTOM_BG_BLUR = floatPreferencesKey("custom_bg_blur")

        val PERFORMANCE_MODE = booleanPreferencesKey("performance_mode")
        val ANIMATION_INTENSITY = stringPreferencesKey("animation_intensity")
        val AMBIENT_GLOW = booleanPreferencesKey("ambient_glow")
        val LIVE_VISUALIZER = booleanPreferencesKey("live_visualizer")
        val VISUALIZER_STRENGTH = floatPreferencesKey("visualizer_strength")
        val HAPTICS = booleanPreferencesKey("haptics")

        val GAPLESS = booleanPreferencesKey("gapless")
        val CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
        val PEAK_LIMITER = booleanPreferencesKey("peak_limiter")
        val RESUME_LAST = booleanPreferencesKey("resume_last")
        val SHUFFLE = booleanPreferencesKey("shuffle")
        val REPEAT_MODE = stringPreferencesKey("repeat_mode")
        val SEEK_BAR_STYLE = stringPreferencesKey("seek_bar_style")
        val WAVEFORM_PREFETCH = booleanPreferencesKey("waveform_prefetch_enabled")

        val AUDIO_MOD_STAY_ON = booleanPreferencesKey("audio_mod_stay_on")
        val DEFAULT_TAPE_MODE = booleanPreferencesKey("default_tape_mode")
        val ACTIVE_SAVED_MOD_ID = stringPreferencesKey("active_saved_mod_id")

        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val EQ_PRESET = stringPreferencesKey("eq_preset")
        val EQ_BANDS = stringPreferencesKey("eq_bands_csv")

        val LOUDNESS_NORM = booleanPreferencesKey("loudness_norm")
        val CONTEXT_AUDIO_MOD = booleanPreferencesKey("context_audio_mod")
        val SMART_CROSSFADE = booleanPreferencesKey("smart_crossfade")
        val TRUE_SHUFFLE = booleanPreferencesKey("true_shuffle")
        val DJ_FLOW = booleanPreferencesKey("dj_flow")
        val SMART_STATS_JSON = stringPreferencesKey("smart_stats_json")

        val SAVED_AUDIO_TREES = stringSetPreferencesKey("saved_audio_tree_uris")
        val SAVED_VIDEO_TREES = stringSetPreferencesKey("saved_video_tree_uris")

        val HAS_SEEN_SPLASH = booleanPreferencesKey("has_seen_splash")
        val SEEN_MISSING_COVER_PROMPT = booleanPreferencesKey("seen_missing_cover_prompt")
        val SEEN_MISSING_LYRICS_PROMPT = booleanPreferencesKey("seen_missing_lyrics_prompt")
        val YOUTUBE_COVER_FALLBACK = booleanPreferencesKey("youtube_cover_fallback")
        val SEEN_YOUTUBE_FALLBACK_PROMPT = booleanPreferencesKey("seen_youtube_fallback_prompt")
        val FAVORITE_VIDEO_IDS = stringSetPreferencesKey("favorite_video_ids")

        val SONGS_SCROLL_INDEX = intPreferencesKey("songs_scroll_index")
        val SONGS_SCROLL_OFFSET = intPreferencesKey("songs_scroll_offset")
        val ALBUMS_SCROLL_INDEX = intPreferencesKey("albums_scroll_index")
        val ALBUMS_SCROLL_OFFSET = intPreferencesKey("albums_scroll_offset")
        val ARTISTS_SCROLL_INDEX = intPreferencesKey("artists_scroll_index")
        val ARTISTS_SCROLL_OFFSET = intPreferencesKey("artists_scroll_offset")
        val VIDEOS_SCROLL_INDEX = intPreferencesKey("videos_scroll_index")
        val VIDEOS_SCROLL_OFFSET = intPreferencesKey("videos_scroll_offset")

        val LAST_TRACK_URI = stringPreferencesKey("last_track_uri")
        val LAST_POSITION_MS = longPreferencesKey("last_position_ms")
    }

    val preferences: Flow<AppPreferences> = context.tempoDataStore.data.map { prefs ->
        val rawBands = prefs[Keys.EQ_BANDS]
            ?.split(',')
            ?.mapNotNull { it.trim().toFloatOrNull()?.coerceIn(-12f, 12f) }
            ?.takeIf { it.size == 5 }
            ?: EqualizerParams.DEFAULT_BANDS

        AppPreferences(
            themeMode = parseThemeMode(prefs[Keys.THEME_MODE]),
            accentColor = prefs[Keys.ACCENT_COLOR]
                ?.let { runCatching { TempoAccentColor.valueOf(it) }.getOrNull() }
                ?: TempoAccentColor.AMBER,
            hasCompletedOnboarding = prefs[Keys.ONBOARDING_DONE] ?: false,
            customBackgroundUri = prefs[Keys.CUSTOM_BG_URI]?.takeIf { it.isNotBlank() },
            customBackgroundBlur = (prefs[Keys.CUSTOM_BG_BLUR] ?: 0f)
                .coerceIn(AppPreferences.MIN_CUSTOM_BG_BLUR, AppPreferences.MAX_CUSTOM_BG_BLUR),
            performanceModeEnabled = prefs[Keys.PERFORMANCE_MODE] ?: false,
            animationIntensity = prefs[Keys.ANIMATION_INTENSITY]
                ?.let { runCatching { AnimationIntensity.valueOf(it) }.getOrNull() }
                ?: AnimationIntensity.FLUID,
            ambientGlowEnabled = prefs[Keys.AMBIENT_GLOW] ?: true,
            liveVisualizerEnabled = prefs[Keys.LIVE_VISUALIZER] ?: true,
            visualizerStrength = (prefs[Keys.VISUALIZER_STRENGTH] ?: 1.0f)
                .coerceIn(AppPreferences.MIN_VIZ_STRENGTH, AppPreferences.MAX_VIZ_STRENGTH),
            hapticsEnabled = prefs[Keys.HAPTICS] ?: true,
            gaplessEnabled = prefs[Keys.GAPLESS] ?: true,
            crossfadeSeconds = (prefs[Keys.CROSSFADE_SECONDS] ?: 0).coerceIn(0, 12),
            peakLimiterEnabled = prefs[Keys.PEAK_LIMITER] ?: true,
            resumeLastPosition = prefs[Keys.RESUME_LAST] ?: true,
            shuffleEnabled = prefs[Keys.SHUFFLE] ?: false,
            repeatMode = prefs[Keys.REPEAT_MODE]
                ?.let { runCatching { RepeatMode.valueOf(it) }.getOrNull() }
                ?: RepeatMode.OFF,
            seekBarStyle = prefs[Keys.SEEK_BAR_STYLE]
                ?.let { runCatching { SeekBarStyle.valueOf(it) }.getOrNull() }
                ?: SeekBarStyle.NORMAL,
            waveformPrefetchEnabled = prefs[Keys.WAVEFORM_PREFETCH] ?: true,
            audioModStayOn = prefs[Keys.AUDIO_MOD_STAY_ON] ?: true,
            defaultTapeMode = prefs[Keys.DEFAULT_TAPE_MODE] ?: true,
            activeSavedModId = prefs[Keys.ACTIVE_SAVED_MOD_ID]?.takeIf { it.isNotBlank() },
            equalizer = EqualizerParams(
                enabled = prefs[Keys.EQ_ENABLED] ?: false,
                presetName = prefs[Keys.EQ_PRESET] ?: "Flat",
                bandsDb = rawBands
            ),
            loudnessNormalizationEnabled = prefs[Keys.LOUDNESS_NORM] ?: true,
            contextAwareAudioModEnabled = prefs[Keys.CONTEXT_AUDIO_MOD] ?: true,
            smartCrossfadeEnabled = prefs[Keys.SMART_CROSSFADE] ?: true,
            trueShuffleEnabled = prefs[Keys.TRUE_SHUFFLE] ?: true,
            djFlowEnabled = prefs[Keys.DJ_FLOW] ?: false,
            savedAudioTreeUris = prefs[Keys.SAVED_AUDIO_TREES] ?: emptySet(),
            savedVideoTreeUris = prefs[Keys.SAVED_VIDEO_TREES] ?: emptySet(),
            hasSeenSplash = prefs[Keys.HAS_SEEN_SPLASH] ?: false,
            hasSeenMissingCoverPrompt = prefs[Keys.SEEN_MISSING_COVER_PROMPT] ?: false,
            hasSeenMissingLyricsPrompt = prefs[Keys.SEEN_MISSING_LYRICS_PROMPT] ?: false,
            youtubeCoverFallbackEnabled = prefs[Keys.YOUTUBE_COVER_FALLBACK] ?: false,
            hasSeenYoutubeFallbackPrompt = prefs[Keys.SEEN_YOUTUBE_FALLBACK_PROMPT] ?: false,
            favoriteVideoIds = prefs[Keys.FAVORITE_VIDEO_IDS] ?: emptySet(),
            songsScrollIndex = (prefs[Keys.SONGS_SCROLL_INDEX] ?: 0).coerceAtLeast(0),
            songsScrollOffset = (prefs[Keys.SONGS_SCROLL_OFFSET] ?: 0).coerceAtLeast(0),
            albumsScrollIndex = (prefs[Keys.ALBUMS_SCROLL_INDEX] ?: 0).coerceAtLeast(0),
            albumsScrollOffset = (prefs[Keys.ALBUMS_SCROLL_OFFSET] ?: 0).coerceAtLeast(0),
            artistsScrollIndex = (prefs[Keys.ARTISTS_SCROLL_INDEX] ?: 0).coerceAtLeast(0),
            artistsScrollOffset = (prefs[Keys.ARTISTS_SCROLL_OFFSET] ?: 0).coerceAtLeast(0),
            videosScrollIndex = (prefs[Keys.VIDEOS_SCROLL_INDEX] ?: 0).coerceAtLeast(0),
            videosScrollOffset = (prefs[Keys.VIDEOS_SCROLL_OFFSET] ?: 0).coerceAtLeast(0),
            lastTrackUri = prefs[Keys.LAST_TRACK_URI]?.takeIf { it.isNotBlank() },
            lastPositionMs = prefs[Keys.LAST_POSITION_MS] ?: 0L
        )
    }

    val smartStatsJson: Flow<String?> = context.tempoDataStore.data.map { it[Keys.SMART_STATS_JSON] }

    suspend fun current(): AppPreferences = preferences.first()

    suspend fun setThemeMode(mode: TempoThemeMode) {
        context.tempoDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAccentColor(color: TempoAccentColor) {
        context.tempoDataStore.edit { it[Keys.ACCENT_COLOR] = color.name }
    }

    suspend fun setHasCompletedOnboarding(completed: Boolean) {
        context.tempoDataStore.edit { it[Keys.ONBOARDING_DONE] = completed }
    }

    suspend fun setCustomBackgroundUri(uri: String?) {
        context.tempoDataStore.edit {
            if (uri.isNullOrBlank()) {
                it.remove(Keys.CUSTOM_BG_URI)
            } else {
                it[Keys.CUSTOM_BG_URI] = uri
            }
        }
    }

    suspend fun setCustomBackgroundBlur(blurRadius: Float) {
        val clamped = blurRadius.coerceIn(AppPreferences.MIN_CUSTOM_BG_BLUR, AppPreferences.MAX_CUSTOM_BG_BLUR)
        context.tempoDataStore.edit { it[Keys.CUSTOM_BG_BLUR] = clamped }
    }

    suspend fun setPerformanceMode(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.PERFORMANCE_MODE] = enabled }
    }

    suspend fun setAnimationIntensity(intensity: AnimationIntensity) {
        context.tempoDataStore.edit { it[Keys.ANIMATION_INTENSITY] = intensity.name }
    }

    suspend fun setAmbientGlow(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.AMBIENT_GLOW] = enabled }
    }

    suspend fun setLiveVisualizer(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.LIVE_VISUALIZER] = enabled }
    }

    suspend fun setVisualizerStrength(strength: Float) {
        val clamped = strength.coerceIn(AppPreferences.MIN_VIZ_STRENGTH, AppPreferences.MAX_VIZ_STRENGTH)
        context.tempoDataStore.edit { it[Keys.VISUALIZER_STRENGTH] = clamped }
    }

    suspend fun setHaptics(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.HAPTICS] = enabled }
    }

    suspend fun setGapless(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.GAPLESS] = enabled }
    }

    suspend fun setCrossfadeSeconds(seconds: Int) {
        context.tempoDataStore.edit { it[Keys.CROSSFADE_SECONDS] = seconds.coerceIn(0, 12) }
    }

    suspend fun setPeakLimiter(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.PEAK_LIMITER] = enabled }
    }

    suspend fun setResumeLastPosition(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.RESUME_LAST] = enabled }
    }

    suspend fun setShuffle(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.SHUFFLE] = enabled }
    }

    suspend fun setRepeatMode(mode: RepeatMode) {
        context.tempoDataStore.edit { it[Keys.REPEAT_MODE] = mode.name }
    }

    suspend fun setSeekBarStyle(style: SeekBarStyle) {
        context.tempoDataStore.edit { it[Keys.SEEK_BAR_STYLE] = style.name }
    }

    suspend fun setWaveformPrefetchEnabled(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.WAVEFORM_PREFETCH] = enabled }
    }

    suspend fun setAudioModStayOn(enabled: Boolean) {
        context.tempoDataStore.edit {
            it[Keys.AUDIO_MOD_STAY_ON] = enabled
            if (!enabled) {
                it.remove(Keys.ACTIVE_SAVED_MOD_ID)
            }
        }
    }

    suspend fun setDefaultTapeMode(tapeMode: Boolean) {
        context.tempoDataStore.edit { it[Keys.DEFAULT_TAPE_MODE] = tapeMode }
    }

    suspend fun setActiveSavedModId(id: String?) {
        context.tempoDataStore.edit {
            if (id.isNullOrBlank()) {
                it.remove(Keys.ACTIVE_SAVED_MOD_ID)
            } else {
                it[Keys.ACTIVE_SAVED_MOD_ID] = id
            }
        }
    }

    suspend fun setEqualizer(eq: EqualizerParams) {
        context.tempoDataStore.edit {
            it[Keys.EQ_ENABLED] = eq.enabled
            it[Keys.EQ_PRESET] = eq.presetName
            it[Keys.EQ_BANDS] = eq.bandsDb.take(5).joinToString(",") { b -> "%.2f".format(b.coerceIn(-12f, 12f)) }
        }
    }

    suspend fun addAudioTreeUri(treeUri: String) {
        context.tempoDataStore.edit { prefs ->
            val current = prefs[Keys.SAVED_AUDIO_TREES] ?: emptySet()
            prefs[Keys.SAVED_AUDIO_TREES] = current + treeUri
        }
    }

    suspend fun removeAudioTreeUri(treeUri: String) {
        context.tempoDataStore.edit { prefs ->
            val current = prefs[Keys.SAVED_AUDIO_TREES] ?: emptySet()
            prefs[Keys.SAVED_AUDIO_TREES] = current - treeUri
        }
    }

    suspend fun addVideoTreeUri(treeUri: String) {
        context.tempoDataStore.edit { prefs ->
            val current = prefs[Keys.SAVED_VIDEO_TREES] ?: emptySet()
            prefs[Keys.SAVED_VIDEO_TREES] = current + treeUri
        }
    }

    suspend fun removeVideoTreeUri(treeUri: String) {
        context.tempoDataStore.edit { prefs ->
            val current = prefs[Keys.SAVED_VIDEO_TREES] ?: emptySet()
            prefs[Keys.SAVED_VIDEO_TREES] = current - treeUri
        }
    }

    suspend fun setHasSeenSplash(seen: Boolean) {
        context.tempoDataStore.edit { it[Keys.HAS_SEEN_SPLASH] = seen }
    }

    suspend fun setHasSeenMissingCoverPrompt(seen: Boolean) {
        context.tempoDataStore.edit { it[Keys.SEEN_MISSING_COVER_PROMPT] = seen }
    }

    suspend fun setHasSeenMissingLyricsPrompt(seen: Boolean) {
        context.tempoDataStore.edit { it[Keys.SEEN_MISSING_LYRICS_PROMPT] = seen }
    }

    suspend fun setYoutubeCoverFallbackEnabled(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.YOUTUBE_COVER_FALLBACK] = enabled }
    }

    suspend fun setHasSeenYoutubeFallbackPrompt(seen: Boolean) {
        context.tempoDataStore.edit { it[Keys.SEEN_YOUTUBE_FALLBACK_PROMPT] = seen }
    }

    suspend fun toggleFavoriteVideo(videoId: String): Boolean {
        var isNowFav = false
        context.tempoDataStore.edit { prefs ->
            val current = prefs[Keys.FAVORITE_VIDEO_IDS] ?: emptySet()
            if (videoId in current) {
                prefs[Keys.FAVORITE_VIDEO_IDS] = current - videoId
                isNowFav = false
            } else {
                prefs[Keys.FAVORITE_VIDEO_IDS] = current + videoId
                isNowFav = true
            }
        }
        return isNowFav
    }

    suspend fun saveSongsScroll(index: Int, offset: Int) {
        context.tempoDataStore.edit {
            it[Keys.SONGS_SCROLL_INDEX] = index.coerceAtLeast(0)
            it[Keys.SONGS_SCROLL_OFFSET] = offset.coerceAtLeast(0)
        }
    }

    suspend fun saveAlbumsScroll(index: Int, offset: Int) {
        context.tempoDataStore.edit {
            it[Keys.ALBUMS_SCROLL_INDEX] = index.coerceAtLeast(0)
            it[Keys.ALBUMS_SCROLL_OFFSET] = offset.coerceAtLeast(0)
        }
    }

    suspend fun saveArtistsScroll(index: Int, offset: Int) {
        context.tempoDataStore.edit {
            it[Keys.ARTISTS_SCROLL_INDEX] = index.coerceAtLeast(0)
            it[Keys.ARTISTS_SCROLL_OFFSET] = offset.coerceAtLeast(0)
        }
    }

    suspend fun saveVideosScroll(index: Int, offset: Int) {
        context.tempoDataStore.edit {
            it[Keys.VIDEOS_SCROLL_INDEX] = index.coerceAtLeast(0)
            it[Keys.VIDEOS_SCROLL_OFFSET] = offset.coerceAtLeast(0)
        }
    }

    suspend fun saveLastPlayback(trackUri: String?, positionMs: Long) {
        context.tempoDataStore.edit {
            if (trackUri.isNullOrBlank()) {
                it.remove(Keys.LAST_TRACK_URI)
            } else {
                it[Keys.LAST_TRACK_URI] = trackUri
            }
            it[Keys.LAST_POSITION_MS] = positionMs.coerceAtLeast(0L)
        }
    }

    suspend fun setLoudnessNormalization(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.LOUDNESS_NORM] = enabled }
    }

    suspend fun setContextAwareAudioMod(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.CONTEXT_AUDIO_MOD] = enabled }
    }

    suspend fun setSmartCrossfade(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.SMART_CROSSFADE] = enabled }
    }

    suspend fun setTrueShuffle(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.TRUE_SHUFFLE] = enabled }
    }

    suspend fun setDjFlow(enabled: Boolean) {
        context.tempoDataStore.edit { it[Keys.DJ_FLOW] = enabled }
    }

    suspend fun saveSmartStatsJson(json: String) {
        context.tempoDataStore.edit { it[Keys.SMART_STATS_JSON] = json }
    }
}

/**
 * Safely parses persisted theme mode strings.
 * Legacy `"CLEAN_LIGHT"` values migrate seamlessly to [TempoThemeMode.LIGHT] without
 * affecting any other stored preferences.
 */
internal fun parseThemeMode(raw: String?): TempoThemeMode = when (raw?.trim()) {
    "CLEAN_LIGHT" -> TempoThemeMode.LIGHT
    null, "" -> TempoThemeMode.DARK
    else -> runCatching { TempoThemeMode.valueOf(raw.trim()) }.getOrDefault(TempoThemeMode.DARK)
}

