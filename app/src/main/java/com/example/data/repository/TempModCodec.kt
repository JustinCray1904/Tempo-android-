package com.example.data.repository

import com.example.data.model.AudioModParams
import com.example.data.model.BuiltInPresets
import com.example.data.model.TempModFile
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

sealed interface TempModParseResult {
    data class Success(val mod: TempModFile) : TempModParseResult
    data class Error(val message: String) : TempModParseResult
}

/**
 * Strict validator & serializer for Tempo's .tempmod preset format.
 * Refuses built-in name collisions, oversized files (>64 KB), and invalid bounds.
 */
object TempModCodec {
    const val MAX_FILE_BYTES = 64 * 1024

    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    private val adapter by lazy {
        moshi.adapter(TempModFile::class.java).indent("  ")
    }

    fun encode(name: String, params: AudioModParams): String {
        val cleanName = name.trim()
        val file = TempModFile(
            format = "tempmod",
            version = 1,
            name = cleanName,
            tapeMode = params.tapeMode,
            speedPercent = params.speedPercent.coerceIn(50, 200),
            pitchSemitones = params.pitchSemitones.coerceIn(-12f, 12f),
            reverbAmount = params.reverbAmount.coerceIn(0, 100),
            echoAmount = params.echoAmount.coerceIn(0, 100),
            bassBoostAmount = params.bassBoostAmount.coerceIn(0, 100),
            lowPassHz = sanitizeLowPass(params.lowPassHz),
            highPassHz = sanitizeHighPass(params.highPassHz),
            saturationAmount = params.saturationAmount.coerceIn(0, 100)
        )
        return adapter.toJson(file)
    }

    fun decode(rawJson: String): TempModParseResult {
        val byteSize = rawJson.toByteArray(Charsets.UTF_8).size
        if (byteSize > MAX_FILE_BYTES) {
            return TempModParseResult.Error("File exceeds 64 KB limit.")
        }
        val parsed = try {
            adapter.fromJson(rawJson)
        } catch (_: Exception) {
            return TempModParseResult.Error("Invalid .tempmod JSON format.")
        } ?: return TempModParseResult.Error("Empty or unreadable .tempmod file.")

        if (!parsed.format.equals("tempmod", ignoreCase = true)) {
            return TempModParseResult.Error("Not a recognized .tempmod preset.")
        }
        val cleanName = parsed.name.trim()
        if (cleanName.isEmpty() || cleanName.length > 40) {
            return TempModParseResult.Error("Mod name must be 1–40 characters.")
        }
        if (cleanName.lowercase() in BuiltInPresets.builtInNamesLower) {
            return TempModParseResult.Error("Cannot overwrite built-in preset \"$cleanName\".")
        }

        val normalized = parsed.copy(
            name = cleanName,
            speedPercent = parsed.speedPercent.coerceIn(50, 200),
            pitchSemitones = parsed.pitchSemitones.coerceIn(-12f, 12f),
            reverbAmount = parsed.reverbAmount.coerceIn(0, 100),
            echoAmount = parsed.echoAmount.coerceIn(0, 100),
            bassBoostAmount = parsed.bassBoostAmount.coerceIn(0, 100),
            lowPassHz = sanitizeLowPass(parsed.lowPassHz),
            highPassHz = sanitizeHighPass(parsed.highPassHz),
            saturationAmount = parsed.saturationAmount.coerceIn(0, 100)
        )
        return TempModParseResult.Success(normalized)
    }

    private fun sanitizeLowPass(hz: Int): Int {
        return if (hz <= 0) 0 else hz.coerceIn(400, 12000)
    }

    private fun sanitizeHighPass(hz: Int): Int {
        return if (hz <= 0) 0 else hz.coerceIn(20, 1200)
    }

    fun toParams(file: TempModFile, peakLimiterEnabled: Boolean = true): AudioModParams {
        return AudioModParams(
            enabled = true,
            tapeMode = file.tapeMode,
            speedPercent = file.speedPercent,
            pitchSemitones = file.pitchSemitones,
            reverbAmount = file.reverbAmount,
            echoAmount = file.echoAmount,
            bassBoostAmount = file.bassBoostAmount,
            lowPassHz = file.lowPassHz,
            highPassHz = file.highPassHz,
            saturationAmount = file.saturationAmount,
            peakLimiterEnabled = peakLimiterEnabled
        )
    }
}
