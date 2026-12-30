package com.example.intelligence

import android.app.ActivityManager
import android.app.usage.UsageStatsManager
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
import android.os.Process
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import com.example.data.model.BuiltInPresets
import com.example.data.model.Track
import com.example.diagnostics.TempoDiag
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

data class SinglePassAnalysisResult(
    val entry: AudioAnalysisEntry,
    val spectrum: SpectrumData?,
    val waveformPeaks: FloatArray? = null
)

data class FileFingerprint(
    val sizeBytes: Long = -1L,
    val lastModifiedMs: Long = -1L
)

data class BatteryRestrictionStatus(
    val isPowerSaveMode: Boolean,
    val isIgnoringBatteryOptimizations: Boolean,
    val isBackgroundRestricted: Boolean,
    val appStandbyBucket: Int
) {
    fun toLogString(): String {
        val bucketName = when {
            appStandbyBucket < 0 -> "unknown"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> when (appStandbyBucket) {
                UsageStatsManager.STANDBY_BUCKET_ACTIVE -> "ACTIVE(10)"
                UsageStatsManager.STANDBY_BUCKET_WORKING_SET -> "WORKING_SET(20)"
                UsageStatsManager.STANDBY_BUCKET_FREQUENT -> "FREQUENT(30)"
                UsageStatsManager.STANDBY_BUCKET_RARE -> "RARE(40)"
                45 -> "RESTRICTED(45)"
                else -> appStandbyBucket.toString()
            }
            else -> appStandbyBucket.toString()
        }
        return "powerSave=$isPowerSaveMode, ignoringDoze=$isIgnoringBatteryOptimizations, bgRestricted=$isBackgroundRestricted, standbyBucket=$bucketName"
    }
}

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
    const val SEQUENTIAL_SPECTRUM_LIMIT_MS = 25L * 60L * 1000L

    private val GENERIC_ALBUM_NAMES = setOf(
        "", "<unknown>", "unknown", "unknown album", "singles", "single",
        "downloads", "download", "music", "imported", "audio", "local file",
        "various", "various artists"
    )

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
     * Exact Revised Gapless Rule:
     * - When [crossfadeSeconds] <= 0, playback stays strictly gapless (no crossfade, no trim).
     * - When [crossfadeSeconds] > 0, treat two tracks as continuous (no trim, no crossfade) ONLY if:
     *   1. Either track carries an explicit gapless tag (`pgap` / `GAPLESS`), OR
     *   2. ALL FOUR hold:
     *      (a) consecutive tracks of the same non-empty, non-generic album
     *          (consecutive trackNumber when both > 0, else adjacent order in queue),
     *      (b) shuffleEnabled == false,
     *      (c) outgoing track has sound above -50 dBFS in its last 250 ms, AND
     *      (d) incoming track has sound above -50 dBFS in its first 250 ms.
     * Being on the same album in order is NOT enough on its own.
     */
    fun isContinuousGaplessPair(
        crossfadeSeconds: Int,
        outgoing: Track,
        incoming: Track,
        shuffleEnabled: Boolean,
        outgoingAnalysis: AudioAnalysisEntry?,
        incomingAnalysis: AudioAnalysisEntry?,
        areAdjacentInQueue: Boolean = true
    ): Boolean {
        if (crossfadeSeconds <= 0) return true
        if (outgoingAnalysis?.explicitGaplessTag == true || incomingAnalysis?.explicitGaplessTag == true) {
            return true
        }
        if (shuffleEnabled) return false

        val outAlbum = outgoing.album.trim().lowercase()
        val inAlbum = incoming.album.trim().lowercase()
        if (outAlbum.isEmpty() || outAlbum in GENERIC_ALBUM_NAMES || outAlbum != inAlbum) {
            return false
        }

        val isConsecutive = if (outgoing.trackNumber > 0 && incoming.trackNumber > 0) {
            incoming.trackNumber == outgoing.trackNumber + 1
        } else {
            areAdjacentInQueue
        }
        if (!isConsecutive) return false

        val outHasSound = outgoingAnalysis?.hasSoundInLast250Ms == true
        val inHasSound = incomingAnalysis?.hasSoundInFirst250Ms == true
        return outHasSound && inHasSound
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

    fun inspectBatteryRestrictions(context: Context): BatteryRestrictionStatus {
        val pm = context.getSystemService(PowerManager::class.java)
        val am = context.getSystemService(ActivityManager::class.java)
        val usm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { context.getSystemService(UsageStatsManager::class.java) }.getOrNull()
        } else null
        val isPowerSave = runCatching { pm?.isPowerSaveMode == true }.getOrDefault(false)
        val ignoringOpt = runCatching {
            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        }.getOrDefault(false)
        val bgRestricted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { am?.isBackgroundRestricted == true }.getOrDefault(false)
        } else false
        val bucket = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { usm?.appStandbyBucket ?: -1 }.getOrDefault(-1)
        } else -1
        return BatteryRestrictionStatus(
            isPowerSaveMode = isPowerSave,
            isIgnoringBatteryOptimizations = ignoringOpt,
            isBackgroundRestricted = bgRestricted,
            appStandbyBucket = bucket
        )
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
     * Single-pass audio analysis at low thread priority:
     * - Computes sampled SHA-256 content hash + reads ReplayGain & explicit gapless tags
     * - Decodes the audio ONCE sequentially to compute:
     *   1. 48-band log-spaced FFT spectrum @ 30 fps (for tracks <= 25 min)
     *   2. Whole-song EBU R128 / ITU-R BS.1770 K-weighted gated loudness + sample peak
     *   3. 50 ms / -50 dBFS leading & trailing silence bounds + first/last 250 ms sound flags
     * - Respects [isCancelled] so track switches abort stale background work promptly.
     */
    fun analyzeTrackSinglePass(
        context: Context,
        track: Track,
        mood: SmartMoodCategory,
        spectrumKey: String? = null,
        waveformKey: String? = spectrumKey,
        isCancelled: () -> Boolean = { false }
    ): Pair<String, SinglePassAnalysisResult>? {
        if (isCancelled()) return null
        val prevPriority = runCatching { Process.getThreadPriority(Process.myTid()) }.getOrNull()
        val javaThread = Thread.currentThread()
        val prevJavaPriority = javaThread.priority
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
        runCatching { javaThread.priority = Thread.MIN_PRIORITY }

        try {
            var contentHash = SmartStatsEngine.fallbackContentHash(track)
            var replayGainDb: Float? = null
            var hasGaplessTag = false
            val uri = Uri.parse(track.uri)

            // 1. Sample head + tail bytes for content hash, ReplayGain, and explicit gapless tags
            runCatching {
                val digest = MessageDigest.getInstance("SHA-256")
                var bytesReadTotal = 0L
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    val fileSize = afd.length
                    afd.createInputStream().use { stream ->
                        val headBuf = ByteArray(128 * 1024)
                        val headRead = stream.read(headBuf)
                        if (headRead > 0) {
                            digest.update(headBuf, 0, headRead)
                            bytesReadTotal += headRead
                            replayGainDb = parseReplayGainDbFromHeader(headBuf, headRead)
                            hasGaplessTag = GaplessTagParser.hasExplicitGaplessTag(headBuf, headRead)
                        }
                        if (fileSize > 256 * 1024L) {
                            val toSkip = fileSize - 128 * 1024L - headRead.coerceAtLeast(0)
                            if (toSkip > 0L) runCatching { stream.skip(toSkip) }
                            val tailBuf = ByteArray(128 * 1024)
                            val tailRead = stream.read(tailBuf)
                            if (tailRead > 0) {
                                digest.update(tailBuf, 0, tailRead)
                                bytesReadTotal += tailRead
                                if (replayGainDb == null) {
                                    replayGainDb = parseReplayGainDbFromHeader(tailBuf, tailRead)
                                }
                                if (!hasGaplessTag) {
                                    hasGaplessTag = GaplessTagParser.hasExplicitGaplessTag(tailBuf, tailRead)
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
            if (isCancelled()) {
                TempoDiag.d("analysis cancelled pre-decode track=${track.title}")
                return null
            }

            // 2. Single-pass sequential decode for spectrum + EBU R128 loudness + silence bounds
            val decodeStartMs = System.currentTimeMillis()
            val decoded = decodeSinglePass(context, uri, track.durationMs, isCancelled)
            val decodeElapsedMs = System.currentTimeMillis() - decodeStartMs
            TempoDiag.d("analysis decode track=${track.title} ok=${decoded != null} elapsedMs=$decodeElapsedMs cancelled=${isCancelled()}")
            if (isCancelled()) return null

            val lufs = decoded?.integratedLufs
            val peak = decoded?.samplePeakLinear ?: 0f
            val gainDb = LoudnessMeter.computeTargetGainDb(
                measuredLufs = lufs,
                samplePeakLinear = peak,
                replayGainDb = replayGainDb
            )
            val silence = decoded?.silenceBounds
            val harmonic = SmartQueueEngine.estimateHarmonicProfile(contentHash, track.title, track.durationMs, mood)
            val spectrum = decoded?.spectrum
            val waveformPeaks = decoded?.waveformPeaks

            val entry = AudioAnalysisEntry(
                contentHash = contentHash,
                rmsLevel = if (lufs != null) (10.0.pow((lufs + 0.691) / 20.0)).toFloat().coerceIn(0f, 1f) else TARGET_RMS,
                gainDbOffset = gainDb,
                tailIsQuiet = silence?.tailIsQuiet ?: false,
                bpm = harmonic.bpm,
                camelotKey = harmonic.camelotKey,
                integratedLufs = lufs,
                samplePeakLinear = peak,
                replayGainDb = replayGainDb,
                leadingSilenceMs = silence?.leadingSilenceMs ?: 0L,
                trailingSilenceMs = silence?.trailingSilenceMs ?: 0L,
                hasSoundInFirst250Ms = silence?.hasSoundInFirst250Ms ?: false,
                hasSoundInLast250Ms = silence?.hasSoundInLast250Ms ?: false,
                explicitGaplessTag = hasGaplessTag,
                hasSpectrum = spectrum != null,
                spectrumKey = if (spectrum != null) spectrumKey else null,
                hasWaveform = waveformPeaks != null,
                waveformKey = if (waveformPeaks != null) waveformKey else null,
                analysisVersion = AudioAnalysisEntry.ANALYSIS_VERSION,
                analyzedAtMs = System.currentTimeMillis()
            )
            return contentHash to SinglePassAnalysisResult(
                entry = entry,
                spectrum = spectrum,
                waveformPeaks = waveformPeaks
            )
        } finally {
            if (prevPriority != null) runCatching { Process.setThreadPriority(prevPriority) }
            runCatching { javaThread.priority = prevJavaPriority }
        }
    }

    private data class SinglePassDecodeData(
        val integratedLufs: Float?,
        val samplePeakLinear: Float,
        val silenceBounds: SilenceBoundsResult,
        val spectrum: SpectrumData?,
        val waveformPeaks: FloatArray?
    )

    private fun decodeSinglePass(
        context: Context,
        uri: Uri,
        hintDurationMs: Long,
        isCancelled: () -> Boolean
    ): SinglePassDecodeData? {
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
            val durationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                (format.getLong(MediaFormat.KEY_DURATION) / 1000L).coerceAtLeast(hintDurationMs)
            } else {
                hintDurationMs.coerceAtLeast(0L)
            }
            if (durationMs in 1L..999L) return null

            val buildSpectrum = durationMs <= 0L || durationMs <= SEQUENTIAL_SPECTRUM_LIMIT_MS
            var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            } else 44100
            var channelCount = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
            } else 2
            var isFloatPcm = false

            var loudness = LoudnessMeter(sampleRate, channelCount.coerceAtMost(2))
            var silence = SilenceBoundsDetector(sampleRate)
            var spectrumBuilder = if (buildSpectrum) SpectrumBuilder(sampleRate) else null
            var waveformBuilder = WaveformBuilder()

            extractor.selectTrack(audioTrackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var anySamples = false
            var tryAgainLoops = 0

            while (!outputDone) {
                if (isCancelled()) return null
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val pts = extractor.sampleTime.coerceAtLeast(0L)
                                codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        val newSr = if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                        } else sampleRate
                        val newCh = if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                        } else channelCount
                        val newFloat = outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                        if (!anySamples && (newSr != sampleRate || newCh != channelCount)) {
                            sampleRate = newSr
                            channelCount = newCh
                            loudness = LoudnessMeter(sampleRate, channelCount.coerceAtMost(2))
                            silence = SilenceBoundsDetector(sampleRate)
                            spectrumBuilder = if (buildSpectrum) SpectrumBuilder(sampleRate) else null
                            waveformBuilder = WaveformBuilder()
                        }
                        isFloatPcm = newFloat
                    }
                    outIdx >= 0 -> {
                        tryAgainLoops = 0
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)
                            val ch = channelCount.coerceAtLeast(1)
                            if (isFloatPcm) {
                                val fb = outBuf.asFloatBuffer()
                                val frames = fb.remaining() / ch
                                if (frames > 0) anySamples = true
                                for (f in 0 until frames) {
                                    val base = f * ch
                                    val l = fb.get(base).coerceIn(-1.5f, 1.5f)
                                    val r = if (ch >= 2) fb.get(base + 1).coerceIn(-1.5f, 1.5f) else l
                                    val mono = if (ch == 1) l else {
                                        var sum = 0f
                                        for (c in 0 until ch) sum += fb.get(base + c)
                                        sum / ch
                                    }
                                    loudness.pushFrame(l, r)
                                    silence.pushMono(mono)
                                    spectrumBuilder?.push(mono)
                                    waveformBuilder.pushMono(mono)
                                }
                            } else {
                                val sb = outBuf.asShortBuffer()
                                val frames = sb.remaining() / ch
                                if (frames > 0) anySamples = true
                                val invScale = 1f / 32768f
                                for (f in 0 until frames) {
                                    val base = f * ch
                                    val l = sb.get(base) * invScale
                                    val r = if (ch >= 2) sb.get(base + 1) * invScale else l
                                    val mono = if (ch == 1) l else if (ch == 2) (l + r) * 0.5f else {
                                        var sum = 0f
                                        for (c in 0 until ch) sum += sb.get(base + c) * invScale
                                        sum / ch
                                    }
                                    loudness.pushFrame(l, r)
                                    silence.pushMono(mono)
                                    spectrumBuilder?.push(mono)
                                    waveformBuilder.pushMono(mono)
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone -> {
                        tryAgainLoops++
                        if (tryAgainLoops > 40) outputDone = true
                    }
                }
            }

            if (!anySamples) return null
            val peakLinear = loudness.samplePeakLinear
            SinglePassDecodeData(
                integratedLufs = loudness.computeIntegratedLufs(),
                samplePeakLinear = peakLinear,
                silenceBounds = silence.build(),
                spectrum = if (peakLinear < 0.0001f) null else spectrumBuilder?.build(),
                waveformPeaks = if (peakLinear < WaveformPeaks.SILENCE_PEAK_THRESHOLD) null else waveformBuilder.build()
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Returns a human-readable pause reason when background waveform prefetch should pause
     * (low battery not charging, or overheating), or null when safe to proceed.
     */
    fun waveformPrefetchPauseReason(context: Context): String? {
        val batteryStatus = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = batteryStatus?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 100
        if (!isCharging && pct < 20) {
            return "Low battery ($pct%)"
        }
        val tempTenthsC = batteryStatus?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        if (tempTenthsC >= 420) {
            return "Device warm (${tempTenthsC / 10}°C)"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val thermal = runCatching { pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE }
                .getOrDefault(PowerManager.THERMAL_STATUS_NONE)
            if (thermal >= PowerManager.THERMAL_STATUS_MODERATE) {
                return "Paused (device overheating)"
            }
        }
        return null
    }

    /**
     * Lightweight peaks-only waveform decode matching `reference/WaveformLoader.cs`:
     * - No FFT spectrum, no EBU R128 K-weighting, no silence detector.
     * - Sequential decode up to 25 minutes; seek-window sampling for longer mixes.
     * - Publishes ~15 partial normalized snapshots via [onPartial] as decoding progresses.
     * - Uses slightly reduced priority (`THREAD_PRIORITY_DEFAULT + 2`) for the current track
     *   and `THREAD_PRIORITY_BACKGROUND` for background library caching so audio never crackles.
     */
    fun decodeWaveformPeaksOnly(
        context: Context,
        trackTitle: String,
        uriString: String,
        hintDurationMs: Long,
        lowPriority: Boolean,
        isCancelled: () -> Boolean,
        onPartial: ((FloatArray) -> Unit)? = null
    ): FloatArray? {
        if (isCancelled()) return null
        val prevPriority = runCatching { Process.getThreadPriority(Process.myTid()) }.getOrNull()
        val javaThread = Thread.currentThread()
        val prevJavaPriority = javaThread.priority
        if (lowPriority) {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
            runCatching { javaThread.priority = Thread.MIN_PRIORITY }
        } else {
            // Normal-slightly-reduced priority: snappy first bar without competing with audio playback threads
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT + 2) }
            runCatching { javaThread.priority = Thread.NORM_PRIORITY - 1 }
        }

        val startMs = System.currentTimeMillis()
        var openMs = -1L
        var firstBarMs = -1L
        var ipcInCalls = 0
        var ipcOutCalls = 0
        var samplesProcessed = 0L
        var codecName = "unknown"
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            val uri = Uri.parse(uriString)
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
            val durationUs = when {
                format.containsKey(MediaFormat.KEY_DURATION) ->
                    maxOf(format.getLong(MediaFormat.KEY_DURATION), hintDurationMs * 1000L)
                hintDurationMs > 0L -> hintDurationMs * 1000L
                else -> 0L
            }
            if (durationUs in 1L..999_999L) return null

            val buckets = WaveformPeaks.BUCKETS
            val reportInterval = WaveformPartialHelper.reportInterval(buckets)
            val peaks = FloatArray(buckets)
            val useSeekSampling = durationUs > SEQUENTIAL_SPECTRUM_LIMIT_MS * 1000L

            var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            } else 44100
            var channelCount = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
            } else 2
            var isFloatPcm = false

            extractor.selectTrack(audioTrackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            codecName = runCatching { codec.name }.getOrDefault("unknown")
            codec.configure(format, null, null, 0)
            codec.start()
            openMs = System.currentTimeMillis() - startMs

            val info = MediaCodec.BufferInfo()
            var anySamples = false
            var reportedBucket = 0
            var shortScratch = ShortArray(8192)
            var floatScratch = FloatArray(8192)
            val allowMultiFramePack = mime.equals("audio/mpeg", ignoreCase = true)

            fun feedInputBuffers(stopAtEnd: () -> Unit, isDone: Boolean): Boolean {
                var inputDone = isDone
                var fedAny = false
                while (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(0L)
                    if (inIdx < 0) break
                    val inBuf = codec.getInputBuffer(inIdx) ?: break
                    inBuf.clear()
                    var totalBytes = 0
                    var firstPtsUs = 0L
                    var packed = 0
                    val maxPack = if (allowMultiFramePack) 16 else 1
                    val maxPackBytes = if (allowMultiFramePack) 65_536 else 16_384
                    var hitEos = false
                    while (packed < maxPack) {
                        val nextSize = extractor.sampleSize
                        if (nextSize < 0) {
                            hitEos = true
                            break
                        }
                        if (packed > 0 && nextSize > inBuf.remaining()) break
                        val sz = extractor.readSampleData(inBuf, totalBytes)
                        if (sz < 0) {
                            hitEos = true
                            break
                        }
                        if (packed == 0) {
                            firstPtsUs = extractor.sampleTime.coerceAtLeast(0L)
                        }
                        totalBytes += sz
                        inBuf.position(totalBytes)
                        extractor.advance()
                        packed++
                        if (totalBytes >= maxPackBytes) break
                    }
                    if (totalBytes > 0) {
                        codec.queueInputBuffer(inIdx, 0, totalBytes, firstPtsUs, 0)
                        ipcInCalls++
                        fedAny = true
                        if (hitEos) {
                            val eosIdx = codec.dequeueInputBuffer(0L)
                            if (eosIdx >= 0) {
                                codec.queueInputBuffer(eosIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                                stopAtEnd()
                            }
                        }
                    } else {
                        codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                        fedAny = true
                        stopAtEnd()
                    }
                }
                return fedAny
            }

            if (useSeekSampling) {
                val windowSamplesPerChannel = maxOf(512, sampleRate / 30)
                for (b in 0 until buckets) {
                    if (isCancelled()) return null
                    val targetUs = (durationUs / buckets) * b
                    extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    codec.flush()
                    var bucketMax = 0f
                    var framesRead = 0
                    var inputDone = false
                    var idleWaits = 0
                    while (framesRead < windowSamplesPerChannel && idleWaits < 24) {
                        if (isCancelled()) return null
                        val fed = feedInputBuffers({ inputDone = true }, inputDone)
                        var drained = false
                        var hitEos = false
                        var outTimeoutUs = 0L
                        while (true) {
                            val outIdx = codec.dequeueOutputBuffer(info, outTimeoutUs)
                            outTimeoutUs = 0L
                            if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                                val outFmt = codec.outputFormat
                                channelCount = if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                    outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                                } else channelCount
                                sampleRate = if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                    outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                                } else sampleRate
                                isFloatPcm = outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                    outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                                drained = true
                            } else if (outIdx >= 0) {
                                drained = true
                                val outBuf = codec.getOutputBuffer(outIdx)
                                if (outBuf != null && info.size > 0) {
                                    outBuf.position(info.offset)
                                    outBuf.limit(info.offset + info.size)
                                    outBuf.order(ByteOrder.LITTLE_ENDIAN)
                                    val ch = channelCount.coerceAtLeast(1)
                                    if (isFloatPcm) {
                                        val fb = outBuf.asFloatBuffer()
                                        val count = fb.remaining()
                                        if (count > 0) anySamples = true
                                        if (floatScratch.size < count) floatScratch = FloatArray(count)
                                        fb.get(floatScratch, 0, count)
                                        var k = 0
                                        while (k < count) {
                                            val v = kotlin.math.abs(floatScratch[k])
                                            if (v > bucketMax) bucketMax = v
                                            k++
                                        }
                                        framesRead += count / ch
                                    } else {
                                        val sb = outBuf.asShortBuffer()
                                        val count = sb.remaining()
                                        if (count > 0) anySamples = true
                                        if (shortScratch.size < count) shortScratch = ShortArray(count)
                                        sb.get(shortScratch, 0, count)
                                        var maxShort = 0
                                        var k = 0
                                        while (k < count) {
                                            val s = shortScratch[k].toInt()
                                            val a = if (s < 0) -s else s
                                            if (a > maxShort) maxShort = a
                                            k++
                                        }
                                        val v = maxShort / 32768f
                                        if (v > bucketMax) bucketMax = v
                                        framesRead += count / ch
                                    }
                                }
                                codec.releaseOutputBuffer(outIdx, false)
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    hitEos = true
                                    break
                                }
                                if (framesRead >= windowSamplesPerChannel) break
                            } else {
                                break
                            }
                        }
                        if (hitEos) break
                        if (!fed && !drained) {
                            idleWaits++
                            val waitIdx = codec.dequeueOutputBuffer(info, 1_000L)
                            if (waitIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                                val outFmt = codec.outputFormat
                                channelCount = if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                    outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                                } else channelCount
                                sampleRate = if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                    outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                                } else sampleRate
                                isFloatPcm = outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                    outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                            } else if (waitIdx >= 0) {
                                idleWaits = 0
                                val outBuf = codec.getOutputBuffer(waitIdx)
                                if (outBuf != null && info.size > 0) {
                                    outBuf.position(info.offset)
                                    outBuf.limit(info.offset + info.size)
                                    outBuf.order(ByteOrder.LITTLE_ENDIAN)
                                    val ch = channelCount.coerceAtLeast(1)
                                    if (isFloatPcm) {
                                        val fb = outBuf.asFloatBuffer()
                                        val count = fb.remaining()
                                        if (count > 0) anySamples = true
                                        if (floatScratch.size < count) floatScratch = FloatArray(count)
                                        fb.get(floatScratch, 0, count)
                                        var k = 0
                                        while (k < count) {
                                            val v = kotlin.math.abs(floatScratch[k])
                                            if (v > bucketMax) bucketMax = v
                                            k++
                                        }
                                        framesRead += count / ch
                                    } else {
                                        val sb = outBuf.asShortBuffer()
                                        val count = sb.remaining()
                                        if (count > 0) anySamples = true
                                        if (shortScratch.size < count) shortScratch = ShortArray(count)
                                        sb.get(shortScratch, 0, count)
                                        var maxShort = 0
                                        var k = 0
                                        while (k < count) {
                                            val s = shortScratch[k].toInt()
                                            val a = if (s < 0) -s else s
                                            if (a > maxShort) maxShort = a
                                            k++
                                        }
                                        val v = maxShort / 32768f
                                        if (v > bucketMax) bucketMax = v
                                        framesRead += count / ch
                                    }
                                }
                                codec.releaseOutputBuffer(waitIdx, false)
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                            }
                        } else {
                            idleWaits = 0
                        }
                    }
                    peaks[b] = bucketMax
                    if (onPartial != null && WaveformPartialHelper.shouldReportPartial(b + 1, reportedBucket, buckets)) {
                        reportedBucket = b + 1
                        WaveformPartialHelper.buildPartialSnapshot(peaks, reportedBucket)?.let { snap ->
                            if (firstBarMs < 0L) firstBarMs = System.currentTimeMillis() - startMs
                            onPartial(snap)
                        }
                    }
                }
            } else {
                // Fast sequential single-pass peak extraction (no FFT/loudness/silence math)
                val totalSamplesEst = if (durationUs > 0L) {
                    maxOf(buckets.toLong(), (durationUs * sampleRate / 1_000_000L) * channelCount)
                } else 0L
                val fallbackBuilder = if (totalSamplesEst <= 0L) WaveformBuilder(buckets) else null
                var perBucket = maxOf(1L, totalSamplesEst / buckets)
                var sampleIndex = 0L
                var nextBoundary = perBucket
                var currentBucket = 0
                var inputDone = false
                var outputDone = false
                var tryAgainLoops = 0
                val inv = 1f / 32768f

                fun processOutputBuffer(outBuf: java.nio.ByteBuffer) {
                    outBuf.position(info.offset)
                    outBuf.limit(info.offset + info.size)
                    outBuf.order(ByteOrder.LITTLE_ENDIAN)
                    if (fallbackBuilder != null) {
                        val ch = channelCount.coerceAtLeast(1)
                        if (isFloatPcm) {
                            val fb = outBuf.asFloatBuffer()
                            val count = fb.remaining()
                            if (count > 0) anySamples = true
                            if (floatScratch.size < count) floatScratch = FloatArray(count)
                            fb.get(floatScratch, 0, count)
                            var k = 0
                            while (k < count) {
                                fallbackBuilder.pushMono(floatScratch[k])
                                k += ch
                            }
                        } else {
                            val sb = outBuf.asShortBuffer()
                            val count = sb.remaining()
                            if (count > 0) anySamples = true
                            if (shortScratch.size < count) shortScratch = ShortArray(count)
                            sb.get(shortScratch, 0, count)
                            var k = 0
                            while (k < count) {
                                fallbackBuilder.pushMono(shortScratch[k] * inv)
                                k += ch
                            }
                        }
                    } else if (isFloatPcm) {
                        val fb = outBuf.asFloatBuffer()
                        val count = fb.remaining()
                        if (count > 0) anySamples = true
                        samplesProcessed += count
                        if (floatScratch.size < count) floatScratch = FloatArray(count)
                        fb.get(floatScratch, 0, count)
                        var k = 0
                        while (k < count) {
                            if (sampleIndex >= nextBoundary && currentBucket < buckets - 1) {
                                currentBucket++
                                nextBoundary += perBucket
                            }
                            val remainingInBucket = if (currentBucket < buckets - 1) {
                                (nextBoundary - sampleIndex).coerceIn(1L, (count - k).toLong()).toInt()
                            } else {
                                count - k
                            }
                            val end = k + remainingInBucket
                            var maxInChunk = peaks[currentBucket]
                            while (k < end) {
                                val v = kotlin.math.abs(floatScratch[k])
                                if (v > maxInChunk) maxInChunk = v
                                k++
                            }
                            peaks[currentBucket] = maxInChunk
                            sampleIndex += remainingInBucket
                        }
                    } else {
                        val sb = outBuf.asShortBuffer()
                        val count = sb.remaining()
                        if (count > 0) anySamples = true
                        samplesProcessed += count
                        if (shortScratch.size < count) shortScratch = ShortArray(count)
                        sb.get(shortScratch, 0, count)
                        var k = 0
                        while (k < count) {
                            if (sampleIndex >= nextBoundary && currentBucket < buckets - 1) {
                                currentBucket++
                                nextBoundary += perBucket
                            }
                            val remainingInBucket = if (currentBucket < buckets - 1) {
                                (nextBoundary - sampleIndex).coerceIn(1L, (count - k).toLong()).toInt()
                            } else {
                                count - k
                            }
                            val end = k + remainingInBucket
                            var maxInChunk = (peaks[currentBucket] * 32768f).toInt()
                            while (k < end) {
                                val s = shortScratch[k].toInt()
                                val a = if (s < 0) -s else s
                                if (a > maxInChunk) maxInChunk = a
                                k++
                            }
                            peaks[currentBucket] = (maxInChunk * inv).coerceAtMost(1.5f)
                            sampleIndex += remainingInBucket
                        }
                    }
                }

                fun handleFormatChanged() {
                    val outFmt = codec.outputFormat
                    val newSr = if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                    } else sampleRate
                    val newCh = if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                    } else channelCount
                    isFloatPcm = outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                    if (!anySamples && (newSr != sampleRate || newCh != channelCount)) {
                        sampleRate = newSr
                        channelCount = newCh
                        if (durationUs > 0L) {
                            val newTotal = maxOf(buckets.toLong(), (durationUs * sampleRate / 1_000_000L) * channelCount)
                            perBucket = maxOf(1L, newTotal / buckets)
                            nextBoundary = perBucket
                        }
                    }
                }

                while (!outputDone) {
                    if (isCancelled()) return null
                    val fed = feedInputBuffers({ inputDone = true }, inputDone)
                    var drained = false
                    while (!outputDone) {
                        val outIdx = codec.dequeueOutputBuffer(info, 0L)
                        when {
                            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                drained = true
                                handleFormatChanged()
                            }
                            outIdx >= 0 -> {
                                drained = true
                                ipcOutCalls++
                                tryAgainLoops = 0
                                val outBuf = codec.getOutputBuffer(outIdx)
                                if (outBuf != null && info.size > 0) {
                                    processOutputBuffer(outBuf)
                                }
                                codec.releaseOutputBuffer(outIdx, false)
                                if (onPartial != null && fallbackBuilder == null &&
                                    WaveformPartialHelper.shouldReportPartial(currentBucket, reportedBucket, buckets)
                                ) {
                                    reportedBucket = currentBucket
                                    WaveformPartialHelper.buildPartialSnapshot(peaks, reportedBucket)?.let { snap ->
                                        if (firstBarMs < 0L) firstBarMs = System.currentTimeMillis() - startMs
                                        onPartial(snap)
                                    }
                                }
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    outputDone = true
                                }
                            }
                            else -> break
                        }
                    }
                    if (!outputDone && !fed && !drained) {
                        val waitIdx = codec.dequeueOutputBuffer(info, 500L)
                        when {
                            waitIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> handleFormatChanged()
                            waitIdx >= 0 -> {
                                ipcOutCalls++
                                tryAgainLoops = 0
                                val outBuf = codec.getOutputBuffer(waitIdx)
                                if (outBuf != null && info.size > 0) {
                                    processOutputBuffer(outBuf)
                                }
                                codec.releaseOutputBuffer(waitIdx, false)
                                if (onPartial != null && fallbackBuilder == null &&
                                    WaveformPartialHelper.shouldReportPartial(currentBucket, reportedBucket, buckets)
                                ) {
                                    reportedBucket = currentBucket
                                    WaveformPartialHelper.buildPartialSnapshot(peaks, reportedBucket)?.let { snap ->
                                        if (firstBarMs < 0L) firstBarMs = System.currentTimeMillis() - startMs
                                        onPartial(snap)
                                    }
                                }
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    outputDone = true
                                }
                            }
                            inputDone -> {
                                tryAgainLoops++
                                if (tryAgainLoops > 80) outputDone = true
                            }
                        }
                    }
                }
                if (fallbackBuilder != null) {
                    val built = fallbackBuilder.build()
                    val fullMs = System.currentTimeMillis() - startMs
                    TempoDiag.d(
                        "waveform firstBarMs=${if (firstBarMs < 0) fullMs else firstBarMs} fullMs=$fullMs " +
                            "mode=fallback mime=$mime lowPrio=$lowPriority track=$trackTitle ok=${built != null}"
                    )
                    return built
                }
            }

            if (!anySamples) return null
            val normalized = WaveformPeaks.normalize(peaks)
            val fullMs = System.currentTimeMillis() - startMs
            val effectiveFirstBar = if (firstBarMs < 0L) fullMs else firstBarMs
            TempoDiag.d(
                "waveform openMs=$openMs firstBarMs=$effectiveFirstBar fullMs=$fullMs " +
                    "mode=${if (useSeekSampling) "seek" else "seq"} mime=$mime codec=$codecName " +
                    "ipcIn=$ipcInCalls ipcOut=$ipcOutCalls samples=$samplesProcessed " +
                    "lowPrio=$lowPriority track=$trackTitle ok=${normalized != null}"
            )
            return normalized
        } catch (_: Exception) {
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            if (prevPriority != null) runCatching { Process.setThreadPriority(prevPriority) }
            runCatching { javaThread.priority = prevJavaPriority }
        }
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

