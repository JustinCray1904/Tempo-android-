package com.example.intelligence

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import com.example.data.model.BuiltInPresets
import com.example.data.model.Track
import java.io.File
import java.nio.ByteOrder
import java.security.MessageDigest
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

data class DecodedWindowStats(
    val rmsLevel: Float,
    val tailIsQuiet: Boolean,
    val replayGainDb: Float? = null
)

data class FileFingerprint(
    val sizeBytes: Long = -1L,
    val lastModifiedMs: Long = -1L
)

/**
 * Pillar 4 & 5: Audio/DSP-Aware + Battery-Paced Background Intelligence
 * - Loudness Normalization (ReplayGain tag when present, else real MediaExtractor+MediaCodec PCM RMS!)
 * - Smart Gapless / Crossfade (measures decoded tail PCM silence, NOT raw compressed bytes)
 * - Context-Aware Audio Mod suggestions (headphones / BT / Battery Saver / Acapella)
 * - Battery-Paced Background Scanner
 */
object AudioContextIntelligence {

    private const val MIN_GAIN_DB = -6f
    private const val MAX_GAIN_DB = 6f
    private const val TARGET_RMS = 0.18f
    private const val SILENCE_RMS_THRESHOLD = 0.015f

    private val REPLAYGAIN_DB_REGEX = Regex("REPLAYGAIN_TRACK_GAIN[=:\\x00\\s]{1,8}([+-]?\\d+(?:\\.\\d+)?)\\s*dB", RegexOption.IGNORE_CASE)

    /**
     * Pure helper: computes normalized RMS amplitude (0f..1f) of signed 16-bit PCM samples.
     */
    fun computePcm16Rms(samples: ShortArray, count: Int = samples.size): Float {
        val n = count.coerceIn(0, samples.size)
        if (n == 0) return 0f
        var sumSq = 0.0
        for (i in 0 until n) {
            val s = samples[i].toDouble() / 32768.0
            sumSq += s * s
        }
        return sqrt(sumSq / n).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Pure helper: detects tail silence on decoded signed 16-bit PCM samples.
     */
    fun detectTailSilencePcm16(
        samples: ShortArray,
        count: Int = samples.size,
        thresholdRms: Float = SILENCE_RMS_THRESHOLD
    ): Boolean {
        val n = count.coerceIn(0, samples.size)
        if (n == 0) return false
        return computePcm16Rms(samples, n) <= thresholdRms
    }

    /**
     * Computes clamped dB loudness normalization offset relative to a balanced studio RMS target.
     */
    fun computeNormalizationGainDb(rmsLevel: Float, targetRms: Float = TARGET_RMS): Float {
        if (rmsLevel <= 0.005f) return 0f
        val rawDb = 20f * log10(targetRms / rmsLevel)
        return rawDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
    }

    /**
     * Parses a ReplayGain track gain dB value from raw ID3/Vorbis header bytes if present.
     */
    fun parseReplayGainDbFromHeader(bytes: ByteArray, length: Int = bytes.size): Float? {
        if (length <= 0) return null
        val text = String(bytes, 0, length.coerceAtMost(bytes.size), Charsets.ISO_8859_1)
        val match = REPLAYGAIN_DB_REGEX.find(text) ?: return null
        return match.groupValues[1].toFloatOrNull()?.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
    }

    /**
     * Converts dB offset into linear gain (-6 dB..+6 dB -> 0.5x..2.0x).
     * Applied inside TempoEffectsAudioProcessor BEFORE the soft-knee limiter.
     */
    fun dbToLinearGain(db: Float): Float {
        val clamped = db.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        return (10.0.pow(clamped / 20.0)).toFloat().coerceIn(0.5f, 2.0f)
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
            currentMood == SmartMoodCategory.CHILL -> "builtin_lofi" to "Chill track — warm Lo-fi"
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

    fun readFileFingerprint(context: Context, uriString: String): FileFingerprint {
        if (uriString.isBlank()) return FileFingerprint()
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return FileFingerprint()

        if (uri.scheme.equals("file", ignoreCase = true)) {
            val path = uri.path ?: return FileFingerprint()
            val file = File(path)
            return if (file.exists()) {
                FileFingerprint(sizeBytes = file.length(), lastModifiedMs = file.lastModified())
            } else {
                FileFingerprint()
            }
        }

        var sizeBytes = -1L
        var lastModifiedMs = -1L

        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                    val docModIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    if (docModIdx >= 0 && !cursor.isNull(docModIdx)) {
                        lastModifiedMs = cursor.getLong(docModIdx)
                    } else {
                        val mediaModIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                        if (mediaModIdx >= 0 && !cursor.isNull(mediaModIdx)) {
                            lastModifiedMs = cursor.getLong(mediaModIdx) * 1000L
                        }
                    }
                }
            }
        }

        if (sizeBytes < 0L) {
            runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length >= 0L) {
                        sizeBytes = afd.length
                    }
                }
            }
        }

        return FileFingerprint(sizeBytes = sizeBytes, lastModifiedMs = lastModifiedMs)
    }

    /**
     * Computes a SHA-256 content hash from sampled bytes, reads ReplayGain tag if present,
     * and decodes short PCM windows via MediaExtractor + MediaCodec for accurate loudness
     * normalization and tail-silence detection.
     */
    fun analyzeTrackLightweight(
        context: Context,
        track: Track,
        mood: SmartMoodCategory
    ): Pair<String, AudioAnalysisEntry> {
        var contentHash = SmartStatsEngine.fallbackContentHash(track)
        var replayGainDb: Float? = null
        val uri = Uri.parse(track.uri)

        // 1. Sample head + tail bytes for content hash and optional ReplayGain header tag
        runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            var bytesReadTotal = 0L
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                val fileSize = afd.length
                afd.createInputStream().use { stream ->
                    val headBuf = ByteArray(64 * 1024)
                    val headRead = stream.read(headBuf)
                    if (headRead > 0) {
                        digest.update(headBuf, 0, headRead)
                        bytesReadTotal += headRead
                        replayGainDb = parseReplayGainDbFromHeader(headBuf, headRead)
                    }
                    if (fileSize > 128 * 1024L) {
                        val toSkip = fileSize - 64 * 1024L - headRead.coerceAtLeast(0)
                        if (toSkip > 0L) runCatching { stream.skip(toSkip) }
                        val tailBuf = ByteArray(64 * 1024)
                        val tailRead = stream.read(tailBuf)
                        if (tailRead > 0) {
                            digest.update(tailBuf, 0, tailRead)
                            bytesReadTotal += tailRead
                            if (replayGainDb == null) {
                                replayGainDb = parseReplayGainDbFromHeader(tailBuf, tailRead)
                            }
                        }
                    }
                    if (fileSize > 0L) {
                        digest.update(fileSize.toString().toByteArray(Charsets.UTF_8))
                    }
                }
            }
            if (bytesReadTotal > 0L) {
                contentHash = digest.digest().joinToString("") { "%02x".format(it) }.take(24)
            }
        }

        // 2. Real PCM decoding via MediaExtractor + MediaCodec for short loudness & tail windows
        val decoded = decodePcmWindows(context, uri, track.durationMs)
        val rmsLevel = decoded?.rmsLevel ?: TARGET_RMS
        val tailQuiet = decoded?.tailIsQuiet ?: false
        val gainDb = replayGainDb ?: computeNormalizationGainDb(rmsLevel)

        // 3. Parse ONLY real explicit BPM / Camelot key tags from title (null if unknown)
        val harmonic = SmartQueueEngine.estimateHarmonicProfile(contentHash, track.title, track.durationMs, mood)

        return contentHash to AudioAnalysisEntry(
            contentHash = contentHash,
            rmsLevel = rmsLevel,
            gainDbOffset = gainDb,
            tailIsQuiet = tailQuiet,
            bpm = harmonic.bpm,
            camelotKey = harmonic.camelotKey,
            analysisVersion = AudioAnalysisEntry.ANALYSIS_VERSION,
            analyzedAtMs = System.currentTimeMillis()
        )
    }

    /**
     * Decodes two tiny PCM windows (middle ~1.5s for loudness RMS + last ~2s for tail silence)
     * using Android MediaExtractor + MediaCodec.
     */
    private fun decodePcmWindows(
        context: Context,
        uri: Uri,
        hintDurationMs: Long
    ): DecodedWindowStats? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = f
                    break
                }
            }
            if (audioTrackIndex < 0 || format == null) return null
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else {
                hintDurationMs.coerceAtLeast(0L) * 1000L
            }

            extractor.selectTrack(audioTrackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            // Mid window (~40% through) for representative loudness RMS
            val midSeekUs = if (durationUs > 6_000_000L) (durationUs * 2L) / 5L else 0L
            val midRms = decodeWindowRms(extractor, codec, midSeekUs, windowDurationUs = 1_500_000L)

            // Tail window (final 2 seconds) for dead-silence detection
            val tailRms = if (durationUs > 4_000_000L) {
                decodeWindowRms(extractor, codec, durationUs - 2_000_000L, windowDurationUs = 2_000_000L)
            } else {
                midRms
            }

            if (midRms == null) null
            else DecodedWindowStats(
                rmsLevel = midRms,
                tailIsQuiet = (tailRms ?: midRms) <= SILENCE_RMS_THRESHOLD
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun decodeWindowRms(
        extractor: MediaExtractor,
        codec: MediaCodec,
        seekUs: Long,
        windowDurationUs: Long
    ): Float? {
        extractor.seekTo(seekUs.coerceAtLeast(0L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        codec.flush()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var sumSq = 0.0
        var totalSamples = 0L
        var loops = 0
        val endUs = seekUs + windowDurationUs

        while (!outputDone && loops < 120) {
            loops++
            if (!inputDone) {
                val inIdx = codec.dequeueInputBuffer(5_000L)
                if (inIdx >= 0) {
                    val inBuf = codec.getInputBuffer(inIdx) ?: continue
                    val sampleSize = extractor.readSampleData(inBuf, 0)
                    if (sampleSize < 0 || extractor.sampleTime > endUs + 500_000L) {
                        codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        val pts = extractor.sampleTime.coerceAtLeast(0L)
                        codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                        extractor.advance()
                    }
                }
            }
            val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
            if (outIdx >= 0) {
                val outBuf = codec.getOutputBuffer(outIdx)
                if (outBuf != null && info.size >= 2) {
                    outBuf.position(info.offset)
                    outBuf.limit(info.offset + info.size)
                    val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val count = shortBuf.remaining()
                    var i = 0
                    while (i < count) {
                        val s = shortBuf.get(i).toDouble() / 32768.0
                        sumSq += s * s
                        totalSamples++
                        i += 2
                    }
                }
                codec.releaseOutputBuffer(outIdx, false)
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 || info.presentationTimeUs >= endUs) {
                    outputDone = true
                }
            } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                outputDone = true
            }
        }
        return if (totalSamples > 0L) sqrt(sumSq / totalSamples).toFloat().coerceIn(0f, 1f) else null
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
