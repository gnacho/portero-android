package app.portero.media

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Picks where call audio goes. Pure, so the order is tested without a phone. */
object CallRouting {
    /** Headsets in the order they win: Bluetooth, then wired, then USB. */
    @SuppressLint("InlinedApi") // A constant: older phones simply never offer that type.
    private val HEADSETS = listOf(
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_HEADSET,
    )

    /**
     * The device type to use among [available]: a headset when there is one, else the
     * speaker or the earpiece as [speaker] says. Null when none of them is offered.
     */
    fun pick(available: Collection<Int>, speaker: Boolean): Int? {
        HEADSETS.firstOrNull { it in available }?.let { return it }
        val wanted = if (speaker) AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
        val other = if (speaker) AudioDeviceInfo.TYPE_BUILTIN_EARPIECE else AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        return when {
            wanted in available -> wanted
            other in available -> other
            else -> null
        }
    }

    fun isHeadset(type: Int?): Boolean = type in HEADSETS
}

/**
 * Puts the phone in communication mode while the user talks to the door (#59), so the
 * platform echo canceller and voice routing apply, and sends the audio to a headset when
 * one is connected, else to the speaker or the earpiece. [stop] always restores the mode.
 */
class CallAudio(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var active = false
    private var speaker = true
    private var previousMode = AudioManager.MODE_NORMAL

    private val _headset = MutableStateFlow(false)

    /** A headset carries the call, so the speaker toggle means nothing. */
    val headset: StateFlow<Boolean> = _headset.asStateFlow()

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = route()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = route()
    }

    fun start() {
        if (active) return
        active = true
        previousMode = audio.mode
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        audio.registerAudioDeviceCallback(devices, handler)
        route()
        Log.i(TAG, "start: mode=IN_COMMUNICATION speaker=$speaker")
    }

    fun setSpeaker(on: Boolean) {
        speaker = on
        if (active) route()
    }

    fun stop() {
        if (!active) return
        active = false
        audio.unregisterAudioDeviceCallback(devices)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audio.clearCommunicationDevice()
        } else {
            @Suppress("DEPRECATION")
            if (audio.isBluetoothScoOn) audio.stopBluetoothSco()
            @Suppress("DEPRECATION")
            audio.isSpeakerphoneOn = false
        }
        audio.mode = if (previousMode == AudioManager.MODE_IN_COMMUNICATION) AudioManager.MODE_NORMAL else previousMode
        _headset.value = false
        Log.i(TAG, "stop: mode restored")
    }

    private fun route() {
        if (!active) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val offered = audio.availableCommunicationDevices
            val type = CallRouting.pick(offered.map { it.type }, speaker)
            val device = offered.firstOrNull { it.type == type }
            if (device != null && audio.communicationDevice?.id != device.id) {
                audio.setCommunicationDevice(device)
            }
            _headset.value = CallRouting.isHeadset(type)
            Log.i(TAG, "route: type=$type")
        } else {
            val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
            val type = CallRouting.pick(outputs, speaker)
            @Suppress("DEPRECATION")
            if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                audio.isSpeakerphoneOn = false
                audio.startBluetoothSco()
                audio.isBluetoothScoOn = true
            } else {
                if (audio.isBluetoothScoOn) audio.stopBluetoothSco()
                audio.isSpeakerphoneOn = type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            }
            _headset.value = CallRouting.isHeadset(type)
        }
    }

    private companion object {
        const val TAG = "CallAudio"
    }
}
