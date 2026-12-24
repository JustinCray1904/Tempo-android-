package com.example.playback

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class AudioRouteKind {
    BLUETOOTH,
    WIRED,
    USB
}

sealed class AudioRouteEvent {
    abstract val deviceName: String
    abstract val kind: AudioRouteKind
    abstract val id: Long

    data class Connected(
        override val deviceName: String,
        override val kind: AudioRouteKind,
        override val id: Long
    ) : AudioRouteEvent()

    data class Disconnected(
        override val deviceName: String,
        override val kind: AudioRouteKind,
        override val id: Long,
        val playbackPaused: Boolean
    ) : AudioRouteEvent()
}

/**
 * Monitors live Bluetooth, wired headphone, and USB headset connect/disconnect events
 * via [AudioManager.registerAudioDeviceCallback] with a ~400ms debounce so multi-profile
 * Bluetooth bursts (A2DP + SCO + BLE) coalesce into a single calm overlay event.
 */
class AudioRouteMonitor(
    context: Context,
    private val isPlaybackActiveProvider: () -> Boolean,
    private val onAutoPause: () -> Unit = {}
) {
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _currentEvent = MutableStateFlow<AudioRouteEvent?>(null)
    val currentEvent: StateFlow<AudioRouteEvent?> = _currentEvent.asStateFlow()

    private var registered = false
    private var eventSeq = 0L
    private var dismissJob: Job? = null
    private var debounceJob: Job? = null

    private var pendingAdded: AudioDeviceInfo? = null
    private var pendingRemoved: AudioDeviceInfo? = null
    private val knownOutputIds = mutableSetOf<Int>()

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            if (!registered) return
            val candidate = addedDevices
                .filter { it.isSink && classifyRoute(it.type) != null }
                .firstOrNull { knownOutputIds.add(it.id) }
                ?: return
            pendingAdded = candidate
            pendingRemoved = null
            scheduleDebouncedEmit()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            if (!registered) return
            val candidate = removedDevices
                .filter { it.isSink && classifyRoute(it.type) != null }
                .firstOrNull { knownOutputIds.remove(it.id) }
                ?: return
            if (pendingAdded != null && classifyRoute(pendingAdded!!.type) == classifyRoute(candidate.type)) {
                // Transient reconnect bounce inside 400ms
                return
            }
            pendingRemoved = candidate
            scheduleDebouncedEmit()
        }
    }

    fun start() {
        if (registered) return
        // Seed currently attached outputs so startup never triggers a false "connected" popup
        val current = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull().orEmpty()
        knownOutputIds.clear()
        for (dev in current) {
            if (classifyRoute(dev.type) != null) {
                knownOutputIds.add(dev.id)
            }
        }
        registered = true
        runCatching { audioManager.registerAudioDeviceCallback(callback, mainHandler) }
    }

    fun stop() {
        if (!registered) return
        registered = false
        debounceJob?.cancel()
        dismissJob?.cancel()
        runCatching { audioManager.unregisterAudioDeviceCallback(callback) }
        _currentEvent.value = null
        scope.cancel()
    }

    fun dismiss() {
        dismissJob?.cancel()
        _currentEvent.value = null
    }

    private fun scheduleDebouncedEmit() {
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(DEBOUNCE_MS)
            val added = pendingAdded
            val removed = pendingRemoved
            pendingAdded = null
            pendingRemoved = null

            when {
                added != null -> {
                    val kind = classifyRoute(added.type) ?: return@launch
                    val name = formatDeviceName(added, kind)
                    emit(
                        AudioRouteEvent.Connected(
                            deviceName = name,
                            kind = kind,
                            id = ++eventSeq
                        )
                    )
                }
                removed != null -> {
                    val kind = classifyRoute(removed.type) ?: return@launch
                    val name = formatDeviceName(removed, kind)
                    val wasPlaying = isPlaybackActiveProvider()
                    if (wasPlaying) {
                        onAutoPause()
                    }
                    emit(
                        AudioRouteEvent.Disconnected(
                            deviceName = name,
                            kind = kind,
                            id = ++eventSeq,
                            playbackPaused = wasPlaying
                        )
                    )
                }
            }
        }
    }

    private fun emit(event: AudioRouteEvent) {
        dismissJob?.cancel()
        _currentEvent.value = event
        dismissJob = scope.launch {
            delay(AUTO_DISMISS_MS)
            if (_currentEvent.value?.id == event.id) {
                _currentEvent.value = null
            }
        }
    }

    private fun formatDeviceName(device: AudioDeviceInfo, kind: AudioRouteKind): String {
        val raw = runCatching { device.productName?.toString()?.trim() }.getOrNull().orEmpty()
        if (raw.isNotBlank() && !raw.equals("android", ignoreCase = true) && raw.length >= 2) {
            return raw.take(32)
        }
        return when (kind) {
            AudioRouteKind.BLUETOOTH -> "Bluetooth Audio"
            AudioRouteKind.WIRED -> "Wired Headphones"
            AudioRouteKind.USB -> "USB Headset"
        }
    }

    companion object {
        const val DEBOUNCE_MS = 400L
        const val AUTO_DISMISS_MS = 2600L

        fun classifyRoute(type: Int): AudioRouteKind? {
            return when (type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> AudioRouteKind.BLUETOOTH
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_WIRED_HEADSET -> AudioRouteKind.WIRED
                AudioDeviceInfo.TYPE_USB_HEADSET -> AudioRouteKind.USB
                else -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
                    ) {
                        AudioRouteKind.BLUETOOTH
                    } else {
                        null
                    }
                }
            }
        }
    }
}
