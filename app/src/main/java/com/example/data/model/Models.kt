package com.example.data.model

import androidx.compose.runtime.Immutable
import com.squareup.moshi.JsonClass
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

enum class AnimationIntensity(val label: String, val description: String) {
    FLUID("Fluid", "Full spring physics & morphs"),
    SUBTLE("Subtle", "Crisp restrained motion"),
    REDUCED("Reduced", "Fast simple fades");
}

enum class SeekBarStyle(val label: String, val description: String) {
    NORMAL("Normal", "Smooth slim progress bar"),
    WAVEFORM("Waveform", "Track peak bars");
}

enum class TempoThemeMode(val label: String, val description: String) {
    DARK("Moon", "Obsidian studio dark"),
    LIGHT("Sun", "Clean crisp daylight"),
    SYSTEM("System", "Follows device theme"),
    LIQUID_GLASS("Glass", "Frosted Apple glass"),
    CLEAN_LIGHT("Clean", "Flat white with Inter font");
}

enum class TempoAccentColor(
    val label: String,
    val darkPrimaryHex: Long,
    val darkHighlightHex: Long,
    val lightPrimaryHex: Long,
    val darkOnPrimaryHex: Long
) {
    AMBER("Amber", 0xFFF5A623L, 0xFFFFC15EL, 0xFFD98200L, 0xFF140D02L),
    OCEAN("Ocean", 0xFF4F8FF7L, 0xFF82B1FFL, 0xFF2563EBL, 0xFF06132BL),
    CORAL("Coral", 0xFFFB5A77L, 0xFFFF8AA0L, 0xFFE11D48L, 0xFF24050BL),
    EMERALD("Emerald", 0xFF22C994L, 0xFF5CE5B8L, 0xFF059669L, 0xFF031F16L),
    VIOLET("Violet", 0xFF9B72FFL, 0xFFBEA2FFL, 0xFF7C3AEDL, 0xFF14092EL),
    CYAN("Cyan", 0xFF22D3EEL, 0xFF67E8F9L, 0xFF0891B2L, 0xFF042026L);
}

enum class RepeatMode {
    OFF, ALL, ONE
}

enum class MainTab(val label: String) {
    MUSIC("Music"),
    VIDEOS("Videos"),
    PLAYLISTS("Playlists"),
    SETTINGS("Settings")
}

enum class MusicSubTab(val label: String) {
    SONGS("Songs"),
    ALBUMS("Albums"),
    ARTISTS("Artists")
}

enum class VideoSubTab(val label: String) {
    VIDEOS("Videos"),
    SHORTS("Shorts"),
    PLAYLIST("Playlist")
}

@Immutable
data class Track(
    val id: String,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long = 0L,
    val albumArtUri: String? = null,
    val durationMs: Long = 0L,
    val dateAdded: Long = 0L,
    val mimeType: String = "audio/*",
    val isFavorite: Boolean = false,
    val isImportedSaf: Boolean = false,
    val folderName: String = "",
    val sizeBytes: Long = 0L,
    val lastModifiedMs: Long = 0L,
    val trackNumber: Int = 0
)

@Immutable
data class Album(
    val key: String,
    val title: String,
    val artist: String,
    val albumArtUri: String?,
    val tracks: List<Track>
) {
    val trackCount: Int get() = tracks.size
    val totalDurationMs: Long get() = tracks.sumOf { it.durationMs }
}

@Immutable
data class Artist(
    val name: String,
    val albumArtUri: String?,
    val tracks: List<Track>
) {
    val trackCount: Int get() = tracks.size
    val albumCount: Int get() = tracks.map { it.album }.distinct().size
}

@Immutable
data class VideoItem(
    val id: String,
    val uri: String,
    val title: String,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val sizeBytes: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
    val lastPositionMs: Long = 0L,
    val folderName: String = "",
    val mimeType: String = "video/*",
    val lastModifiedMs: Long = 0L,
    val thumbnailUri: String? = null,
    val sourceTreeUri: String? = null
) {
    /** Videos with duration 5 minutes (300,000 ms) or less belong in Shorts. */
    val isShort: Boolean
        get() = durationMs in 1L..300_000L

    val qualityBadge: String
        get() {
            val h = minOf(width, height).takeIf { it > 0 } ?: height
            val w = maxOf(width, height)
            return when {
                w >= 3840 || h >= 2160 -> "4K"
                h >= 1080 || w >= 1920 -> "1080p"
                h >= 720 || w >= 1280 -> "720p"
                else -> "SD"
            }
        }

    val isWatched: Boolean
        get() = durationMs > 0L && lastPositionMs >= (durationMs * 0.95f).toLong()

    val resumeProgress: Float
        get() = if (durationMs > 0L && lastPositionMs > 1_000L) {
            (lastPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else 0f
}

@Immutable
data class VideoPlaylistSummary(
    val id: Long,
    val name: String,
    val videoIds: List<String>,
    val coverArtUri: String?,
    val createdAt: Long
) {
    val videoCount: Int get() = videoIds.size
}

@Immutable
data class PlaylistSummary(
    val id: Long,
    val name: String,
    val trackUris: List<String>,
    val coverArtUri: String?,
    val createdAt: Long
) {
    val trackCount: Int get() = trackUris.size
}

@Immutable
data class EqualizerParams(
    val enabled: Boolean = false,
    val presetName: String = "Flat",
    val bandsDb: List<Float> = DEFAULT_BANDS
) {
    val isEffectivelyFlat: Boolean
        get() = !enabled || bandsDb.all { abs(it) < 0.1f }

    companion object {
        val DEFAULT_BANDS = listOf(0f, 0f, 0f, 0f, 0f)
        val BAND_FREQUENCIES_HZ = floatArrayOf(60f, 230f, 910f, 3600f, 14000f)
        val BAND_LABELS = listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")
    }
}

@Immutable
data class EqualizerPreset(
    val name: String,
    val bandsDb: List<Float>
)

object EqualizerPresets {
    val all: List<EqualizerPreset> = listOf(
        EqualizerPreset("Flat", listOf(0f, 0f, 0f, 0f, 0f)),
        EqualizerPreset("Bass Boost", listOf(6.5f, 4.0f, 0.5f, 0f, 1.0f)),
        EqualizerPreset("Vocal", listOf(-2.0f, 0.5f, 4.5f, 3.5f, 1.0f)),
        EqualizerPreset("Pop", listOf(1.5f, 3.0f, 2.5f, 2.0f, 3.5f)),
        EqualizerPreset("Rock", listOf(4.5f, 2.5f, -1.0f, 3.0f, 4.5f)),
        EqualizerPreset("Jazz", listOf(3.0f, 1.5f, 2.5f, 2.0f, 3.5f)),
        EqualizerPreset("Electronic", listOf(5.5f, 3.0f, -0.5f, 2.5f, 5.0f)),
        EqualizerPreset("Soft", listOf(1.5f, 0.5f, 0f, -1.5f, -2.5f))
    )
}

/**
 * Real-time DSP parameters for Tempo's Audio Mod studio.
 *
 * When [tapeMode] is true, [speedPercent] and [pitchSemitones] stay linked
 * so ExoPlayer's Sonic processor performs clean resampling with zero
 * time-stretch muddiness (solving the desktop LibVLC double-stretch issue).
 */
@Immutable
data class AudioModParams(
    val enabled: Boolean = false,
    val tapeMode: Boolean = true,
    val speedPercent: Int = 100,          // 50..200
    val pitchSemitones: Float = 0f,       // -12f..12f
    val reverbAmount: Int = 0,            // 0..100 (square-root perceptual wet curve)
    val echoAmount: Int = 0,              // 0..100
    val bassBoostAmount: Int = 0,         // 0..100
    val lowPassHz: Int = 0,               // 0 = off, else 400..12000
    val highPassHz: Int = 0,              // 0 = off, else 20..1200
    val saturationAmount: Int = 0,        // 0..100
    val peakLimiterEnabled: Boolean = true
) {
    val speedRatio: Float
        get() = (speedPercent.coerceIn(50, 200)) / 100f

    val effectivePitchRatio: Float
        get() = if (tapeMode) {
            speedRatio
        } else {
            2.0.pow((pitchSemitones.coerceIn(-12f, 12f)) / 12.0).toFloat()
        }

    val effectivePitchSemitones: Float
        get() = if (tapeMode) {
            speedToSemitones(speedRatio)
        } else {
            pitchSemitones.coerceIn(-12f, 12f)
        }

    val isEffectivelyNeutral: Boolean
        get() = speedPercent == 100 &&
            abs(effectivePitchSemitones) < 0.05f &&
            reverbAmount == 0 &&
            echoAmount == 0 &&
            bassBoostAmount == 0 &&
            lowPassHz == 0 &&
            highPassHz == 0 &&
            saturationAmount == 0

    fun withTapeSpeed(newSpeedPercent: Int): AudioModParams {
        val clamped = newSpeedPercent.coerceIn(50, 200)
        return copy(
            enabled = true,
            tapeMode = true,
            speedPercent = clamped,
            pitchSemitones = speedToSemitones(clamped / 100f)
        )
    }

    fun withTapePitch(newSemitones: Float): AudioModParams {
        val clamped = newSemitones.coerceIn(-12f, 12f)
        val ratio = 2.0.pow(clamped / 12.0).toFloat()
        val speedPct = (ratio * 100f).roundToInt().coerceIn(50, 200)
        return copy(
            enabled = true,
            tapeMode = true,
            speedPercent = speedPct,
            pitchSemitones = speedToSemitones(speedPct / 100f)
        )
    }

    fun matchesTuning(other: AudioModParams): Boolean {
        return tapeMode == other.tapeMode &&
            speedPercent == other.speedPercent &&
            abs(pitchSemitones - other.pitchSemitones) < 0.15f &&
            reverbAmount == other.reverbAmount &&
            echoAmount == other.echoAmount &&
            bassBoostAmount == other.bassBoostAmount &&
            lowPassHz == other.lowPassHz &&
            highPassHz == other.highPassHz &&
            saturationAmount == other.saturationAmount
    }

    companion object {
        val Neutral = AudioModParams(enabled = false)

        fun speedToSemitones(speedRatio: Float): Float {
            return (12.0 * log2(speedRatio.coerceIn(0.5f, 2.0f).toDouble())).toFloat()
        }

        /**
         * Square-root perceptual wet mix curve so low reverb settings (e.g., 24%)
         * stay clearly audible (~6 dB below dry) instead of buried in the mix.
         */
        fun perceptualReverbWet(reverbAmount: Int): Float {
            val normalized = reverbAmount.coerceIn(0, 100) / 100f
            return kotlin.math.sqrt(normalized) * 0.58f
        }
    }
}

@Immutable
data class AudioModPreset(
    val id: String,
    val name: String,
    val subtitle: String,
    val params: AudioModParams,
    val isBuiltIn: Boolean = true
)

object BuiltInPresets {
    const val ID_NORMAL = "builtin_normal"

    val all: List<AudioModPreset> = listOf(
        AudioModPreset(
            id = ID_NORMAL,
            name = "Normal",
            subtitle = "Flat studio",
            params = AudioModParams(enabled = false, tapeMode = true, speedPercent = 100, pitchSemitones = 0f)
        ),
        AudioModPreset(
            id = "builtin_slowed_reverb",
            name = "Slowed + Reverb",
            subtitle = "85% • Wet 28",
            params = AudioModParams(
                enabled = true,
                tapeMode = true,
                speedPercent = 85,
                pitchSemitones = AudioModParams.speedToSemitones(0.85f),
                reverbAmount = 28
            )
        ),
        AudioModPreset(
            id = "builtin_daycore",
            name = "Daycore",
            subtitle = "84% • -3 st",
            params = AudioModParams(
                enabled = true,
                tapeMode = true,
                speedPercent = 84,
                pitchSemitones = AudioModParams.speedToSemitones(0.84f)
            )
        ),
        AudioModPreset(
            id = "builtin_sped_up",
            name = "Sped Up",
            subtitle = "125% • Crisp",
            params = AudioModParams(
                enabled = true,
                tapeMode = true,
                speedPercent = 125,
                pitchSemitones = AudioModParams.speedToSemitones(1.25f)
            )
        ),
        AudioModPreset(
            id = "builtin_nightcore",
            name = "Nightcore",
            subtitle = "120% • +3 st",
            params = AudioModParams(
                enabled = true,
                tapeMode = true,
                speedPercent = 120,
                pitchSemitones = AudioModParams.speedToSemitones(1.20f)
            )
        ),
        AudioModPreset(
            id = "builtin_vaporwave",
            name = "Vaporwave",
            subtitle = "80% • Haze",
            params = AudioModParams(
                enabled = true,
                tapeMode = true,
                speedPercent = 80,
                pitchSemitones = AudioModParams.speedToSemitones(0.80f),
                reverbAmount = 34,
                lowPassHz = 6200,
                saturationAmount = 14
            )
        ),
        AudioModPreset(
            id = "builtin_lofi",
            name = "Lo-fi",
            subtitle = "96% • Warm",
            params = AudioModParams(
                enabled = true,
                tapeMode = true,
                speedPercent = 96,
                pitchSemitones = AudioModParams.speedToSemitones(0.96f),
                reverbAmount = 18,
                lowPassHz = 3800,
                highPassHz = 120,
                saturationAmount = 24
            )
        ),
        AudioModPreset(
            id = "builtin_muffled",
            name = "Muffled",
            subtitle = "Next room",
            params = AudioModParams(
                enabled = true,
                tapeMode = true,
                speedPercent = 100,
                pitchSemitones = 0f,
                reverbAmount = 24,
                lowPassHz = 780
            )
        ),
        AudioModPreset(
            id = "builtin_echo",
            name = "Echo",
            subtitle = "Stereo delay",
            params = AudioModParams(
                enabled = true,
                tapeMode = true,
                speedPercent = 100,
                pitchSemitones = 0f,
                echoAmount = 42,
                reverbAmount = 14
            )
        ),
        AudioModPreset(
            id = "builtin_telephone",
            name = "Telephone",
            subtitle = "450–3.2k Hz",
            params = AudioModParams(
                enabled = true,
                tapeMode = true,
                speedPercent = 100,
                pitchSemitones = 0f,
                lowPassHz = 3200,
                highPassHz = 450,
                saturationAmount = 18
            )
        ),
        AudioModPreset(
            id = "builtin_bass_boost",
            name = "Bass Boost",
            subtitle = "Sub +8 dB",
            params = AudioModParams(
                enabled = true,
                tapeMode = true,
                speedPercent = 100,
                pitchSemitones = 0f,
                bassBoostAmount = 72
            )
        )
    )

    val builtInNamesLower: Set<String> = all.map { it.name.lowercase() }.toSet()

    fun findById(id: String?): AudioModPreset? = all.firstOrNull { it.id == id }
}

/**
 * Serializable .tempmod format compatible with Tempo custom preset export/import.
 */
@JsonClass(generateAdapter = true)
data class TempModFile(
    val format: String = "tempmod",
    val version: Int = 1,
    val name: String,
    val tapeMode: Boolean = true,
    val speedPercent: Int = 100,
    val pitchSemitones: Float = 0f,
    val reverbAmount: Int = 0,
    val echoAmount: Int = 0,
    val bassBoostAmount: Int = 0,
    val lowPassHz: Int = 0,
    val highPassHz: Int = 0,
    val saturationAmount: Int = 0
)

fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSeconds = ms / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return if (mb >= 1.0) "%.1f MB".format(mb) else "%.0f KB".format(kb)
}
