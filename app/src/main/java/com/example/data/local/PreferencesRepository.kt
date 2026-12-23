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
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AnimationIntensity
import com.example.data.model.RepeatMode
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
    val customBackgroundBlur: Float = MIN_CUSTOM_BG_BLUR + 12f,
    // Performance & Motion
    val performanceModeEnabled: Boolean = false,
    val animationIntensity: AnimationIntensity = AnimationIntensity.FLUID,
    val ambientGlowEnabled: Boolean = true,
    val liveVisualizerEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    // Playback & Transitions
    val gaplessEnabled: Boolean = true,
    val crossfadeSeconds: Int = 0, // 0 = off (gapless), 2..12s = equal-power crossfade
    val peakLimiterEnabled: Boolean = true,
    val resumeLastPosition: Boolean = true,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    // Audio Mod Defaults
    val audioModStayOn: Boolean = true,
    val defaultTapeMode: Boolean = true,
    val activeSavedModId: String? = null,
    // Smart Audio & Offline Intelligence
    val loudnessNormalizationEnabled: Boolean = true,
    val contextAwareAudioModEnabled: Boolean = true,
    val smartCrossfadeEnabled: Boolean = true,
    val trueShuffleEnabled: Boolean = true,
    val djFlowEnabled: Boolean = false,
    // Resume Snapshot
    val lastTrackUri: String? = null,
    val lastPositionMs: Long = 0L
) {
    companion object {
        const val MIN_CUSTOM_BG_BLUR = 12f
        const val MAX_CUSTOM_BG_BLUR = 60f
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
        val HAPTICS = booleanPreferencesKey("haptics")

        val GAPLESS = booleanPreferencesKey("gapless")
        val CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
        val PEAK_LIMITER = booleanPreferencesKey("peak_limiter")
        val RESUME_LAST = booleanPreferencesKey("resume_last")
        val SHUFFLE = booleanPreferencesKey("shuffle")
        val REPEAT_MODE = stringPreferencesKey("repeat_mode")

        val AUDIO_MOD_STAY_ON = booleanPreferencesKey("audio_mod_stay_on")
        val DEFAULT_TAPE_MODE = booleanPreferencesKey("default_tape_mode")
        val ACTIVE_SAVED_MOD_ID = stringPreferencesKey("active_saved_mod_id")

        val LOUDNESS_NORM = booleanPreferencesKey("loudness_norm")
        val CONTEXT_AUDIO_MOD = booleanPreferencesKey("context_audio_mod")
        val SMART_CROSSFADE = booleanPreferencesKey("smart_crossfade")
        val TRUE_SHUFFLE = booleanPreferencesKey("true_shuffle")
        val DJ_FLOW = booleanPreferencesKey("dj_flow")
        val SMART_STATS_JSON = stringPreferencesKey("smart_stats_json")

        val LAST_TRACK_URI = stringPreferencesKey("last_track_uri")
        val LAST_POSITION_MS = longPreferencesKey("last_position_ms")
    }

    val preferences: Flow<AppPreferences> = context.tempoDataStore.data.map { prefs ->
        AppPreferences(
            themeMode = prefs[Keys.THEME_MODE]
                ?.let { runCatching { TempoThemeMode.valueOf(it) }.getOrNull() }
                ?: TempoThemeMode.DARK,
            accentColor = prefs[Keys.ACCENT_COLOR]
                ?.let { runCatching { TempoAccentColor.valueOf(it) }.getOrNull() }
                ?: TempoAccentColor.AMBER,
            hasCompletedOnboarding = prefs[Keys.ONBOARDING_DONE] ?: false,
            customBackgroundUri = prefs[Keys.CUSTOM_BG_URI]?.takeIf { it.isNotBlank() },
            customBackgroundBlur = (prefs[Keys.CUSTOM_BG_BLUR] ?: (AppPreferences.MIN_CUSTOM_BG_BLUR + 12f))
                .coerceIn(AppPreferences.MIN_CUSTOM_BG_BLUR, AppPreferences.MAX_CUSTOM_BG_BLUR),
            performanceModeEnabled = prefs[Keys.PERFORMANCE_MODE] ?: false,
            animationIntensity = prefs[Keys.ANIMATION_INTENSITY]
                ?.let { runCatching { AnimationIntensity.valueOf(it) }.getOrNull() }
                ?: AnimationIntensity.FLUID,
            ambientGlowEnabled = prefs[Keys.AMBIENT_GLOW] ?: true,
            liveVisualizerEnabled = prefs[Keys.LIVE_VISUALIZER] ?: true,
            hapticsEnabled = prefs[Keys.HAPTICS] ?: true,
            gaplessEnabled = prefs[Keys.GAPLESS] ?: true,
            crossfadeSeconds = (prefs[Keys.CROSSFADE_SECONDS] ?: 0).coerceIn(0, 12),
            peakLimiterEnabled = prefs[Keys.PEAK_LIMITER] ?: true,
            resumeLastPosition = prefs[Keys.RESUME_LAST] ?: true,
            shuffleEnabled = prefs[Keys.SHUFFLE] ?: false,
            repeatMode = prefs[Keys.REPEAT_MODE]
                ?.let { runCatching { RepeatMode.valueOf(it) }.getOrNull() }
                ?: RepeatMode.OFF,
            audioModStayOn = prefs[Keys.AUDIO_MOD_STAY_ON] ?: true,
            defaultTapeMode = prefs[Keys.DEFAULT_TAPE_MODE] ?: true,
            activeSavedModId = prefs[Keys.ACTIVE_SAVED_MOD_ID]?.takeIf { it.isNotBlank() },
            loudnessNormalizationEnabled = prefs[Keys.LOUDNESS_NORM] ?: true,
            contextAwareAudioModEnabled = prefs[Keys.CONTEXT_AUDIO_MOD] ?: true,
            smartCrossfadeEnabled = prefs[Keys.SMART_CROSSFADE] ?: true,
            trueShuffleEnabled = prefs[Keys.TRUE_SHUFFLE] ?: true,
            djFlowEnabled = prefs[Keys.DJ_FLOW] ?: false,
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
