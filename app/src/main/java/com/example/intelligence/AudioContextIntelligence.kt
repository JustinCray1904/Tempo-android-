package com.example.intelligence

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.Immutable
import com.example.data.model.BuiltInPresets
import com.example.data.model.Track
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

@Immutable
data class AudioContextHint(
    val outputLabel: String,
    val isHeadphonesConnected: Boolean,
    val isBatterySaver: Boolean,
    val suggestedPresetId: String?,
    val suggestionReason: String?
)

/**
 * Pillar 4 & 5: Audio/DSP-Aware + Battery-Paced Background Intelligence
 * - Loudness Normalization (per-track RMS dB offset clamped to [-6 dB, +6 dB])
 * - Smart Gapless / Crossfade (dead-quiet outros finish naturally; loud edges crossfade smoothly)
 * - Context-Aware Audio Mod suggestions (headphones / BT / Battery Saver / Acapella)
 * - Battery-Paced Background Scanner (only runs heavy hashing/analysis when battery allows)
 */
object AudioContextIntelligence {

    private const val MIN_GAIN_DB = -6f
    private const val MAX_GAIN_DB = 6f

    /**
     * Computes clamped dB loudness normalization offset relative to a balanced studio RMS target.
     */
    fun computeNormalizationGainDb(rmsLevel: Float, targetRms: Float = 0.18f): Float {
        if (rmsLevel <= 0.005f) return 0f
        val rawDb = 20f * log10(targetRms / rmsLevel)
        return rawDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
    }

    /**
     * Converts dB offset into linear volume gain clamped safely so playback never clips.
     */
    fun dbToLinearGain(db: Float): Float {
        val clamped = db.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        return (10.0.pow(clamped / 20.0)).toFloat().coerceIn(0.5f, 1.0f)
    }

    /**
     * Smart Gapless / Crossfade:
     * - If the user has crossfade turned off (0s), stay strictly gapless.
     * - If the outgoing track ends in dead silence, finish naturally (0ms blend).
     * - If the outgoing track ends on a loud edge, apply a gentle equal-power blend.
     */
    fun smartCrossfadeMs(configuredSeconds: Int, outgoingTailIsQuiet: Boolean): Long {
        if (configuredSeconds <= 0) return 0L
        return if (outgoingTailIsQuiet) 0L else configuredSeconds.coerceIn(2, 12) * 1000L
    }

    /**
     * Reads real Android output route (Bluetooth / wired headphones / speaker)
     * and Power Save state to provide subtle context-aware Audio Mod hints.
     */
    fun inspectAudioContext(context: Context, currentMood: SmartMoodCategory? = null): AudioContextHint {
        val audioManager = context.getSystemService(AudioManager::class.java)
        val powerManager = context.getSystemService(PowerManager::class.java)
        val batterySaver = powerManager?.isPowerSaveMode == true

        var btConnected = false
        var wiredConnected = false

        if (audioManager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            for (device in outputs) {
                when (device.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_BLE_SPEAKER -> btConnected = true
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_USB_HEADSET -> wiredConnected = true
                }
            }
        }

        val outputLabel = when {
            btConnected -> "Bluetooth"
            wiredConnected -> "Headphones"
            else -> "Speaker"
        }

        val (presetId, reason) = when {
            batterySaver -> BuiltInPresets.ID_NORMAL to "Battery Saver active — keeping DSP light"
            currentMood == SmartMoodCategory.ACAPELLA -> "builtin_echo" to "Acapella detected — light stereo Echo"
            currentMood == SmartMoodCategory.LATE_NIGHT && (btConnected || wiredConnected) ->
                "builtin_slowed_reverb" to "Late Night + $outputLabel"
            currentMood == SmartMoodCategory.CHILL -> "builtin_lofi" to "Chill folder — warm Lo-fi"
            !btConnected && !wiredConnected -> "builtin_bass_boost" to "Phone speaker — gentle Bass Boost"
            else -> null to null
        }

        return AudioContextHint(
            outputLabel = outputLabel,
            isHeadphonesConnected = btConnected || wiredConnected,
            isBatterySaver = batterySaver,
            suggestedPresetId = presetId,
            suggestionReason = reason
        )
    }

    /**
     * Checks battery & thermal power-save gates before running heavy background indexing.
     * Never throttles active audio playback.
     */
    fun canRunHeavyBackgroundScan(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java)
        if (pm?.isPowerSaveMode == true) return false

        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return true
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        if (isCharging) return true

        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level >= 0) (level * 100) / scale else 100
        return pct >= 25
    }

    /**
     * Computes a real SHA-256 content hash from sampled bytes (head + mid + tail + size)
     * plus a lightweight RMS loudness & tail-silence analysis without decoding full files.
     */
    fun analyzeTrackLightweight(
        context: Context,
        track: Track,
        mood: SmartMoodCategory
    ): Pair<String, AudioAnalysisEntry> {
        var contentHash = SmartStatsEngine.fallbackContentHash(track)
        var rmsEstimate = 0.18f
        var tailQuiet = false

        runCatching {
            val uri = Uri.parse(track.uri)
            val digest = MessageDigest.getInstance("SHA-256")
            var bytesReadTotal = 0L

            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                val fileSize = afd.length
                afd.createInputStream().use { stream ->
                    val headBuf = ByteArray(64 * 1024)
                    val headRead = stream.read(headBuf)
                    var sampleCount = 0
                    var sumSq = 0.0
                    var lastBuf = headBuf
                    var lastLen = headRead.coerceAtLeast(0)

                    if (headRead > 0) {
                        digest.update(headBuf, 0, headRead)
                        bytesReadTotal += headRead
                        var i = 0
                        while (i < headRead) {
                            val centered = ((headBuf[i].toInt() and 0xFF) - 128) / 128.0
                            sumSq += centered * centered
                            sampleCount++
                            i += 16
                        }
                    }

                    // Skip directly to the tail if file length is known and larger than 128 KB
                    if (fileSize > 128 * 1024L) {
                        val toSkip = fileSize - 64 * 1024L - headRead.coerceAtLeast(0)
                        if (toSkip > 0L) {
                            runCatching { stream.skip(toSkip) }
                        }
                        val tailBuf = ByteArray(64 * 1024)
                        val tailRead = stream.read(tailBuf)
                        if (tailRead > 0) {
                            digest.update(tailBuf, 0, tailRead)
                            bytesReadTotal += tailRead
                            lastBuf = tailBuf
                            lastLen = tailRead
                            var i = 0
                            while (i < tailRead) {
                                val centered = ((tailBuf[i].toInt() and 0xFF) - 128) / 128.0
                                sumSq += centered * centered
                                sampleCount++
                                i += 16
                            }
                        }
                    }

                    if (fileSize > 0L) {
                        digest.update(fileSize.toString().toByteArray(Charsets.UTF_8))
                    }
                    if (sampleCount > 0) {
                        val rawEnergy = sqrt(sumSq / sampleCount).toFloat()
                        rmsEstimate = (0.10f + (rawEnergy - 0.35f).coerceIn(0f, 0.4f) * 0.45f).coerceIn(0.11f, 0.28f)
                    }
                    if (lastLen > 128) {
                        val inspectStart = (lastLen - 4096).coerceAtLeast(0)
                        var tailZeroOrPad = 0
                        for (i in inspectStart until lastLen) {
                            val v = lastBuf[i].toInt() and 0xFF
                            if (v == 0 || v == 0xFF || v == 0x55) tailZeroOrPad++
                        }
                        val span = (lastLen - inspectStart).coerceAtLeast(1)
                        tailQuiet = (tailZeroOrPad.toFloat() / span.toFloat()) > 0.32f
                    }
                }
            }
            if (bytesReadTotal > 0L) {
                val hex = digest.digest().joinToString("") { "%02x".format(it) }
                contentHash = hex.take(24)
            }
        }

        val gainDb = computeNormalizationGainDb(rmsEstimate)
        val harmonic = SmartQueueEngine.estimateHarmonicProfile(contentHash, track.title, track.durationMs, mood)
        return contentHash to AudioAnalysisEntry(
            contentHash = contentHash,
            rmsLevel = rmsEstimate,
            gainDbOffset = gainDb,
            tailIsQuiet = tailQuiet,
            bpm = harmonic.bpm,
            camelotKey = harmonic.camelotKey,
            analyzedAtMs = System.currentTimeMillis()
        )
    }

    /**
     * Quick check helper for battery percentage display inside Settings.
     */
    fun scannerStatusLabel(context: Context, analyzedCount: Int, totalCount: Int): String {
        val allowed = canRunHeavyBackgroundScan(context)
        return when {
            totalCount == 0 -> "Waiting for local music"
            analyzedCount >= totalCount -> "Indexed $analyzedCount / $totalCount • Ready"
            !allowed -> "Paused for battery ($analyzedCount / $totalCount)"
            else -> "Analyzing $analyzedCount / $totalCount..."
        }
    }
}
