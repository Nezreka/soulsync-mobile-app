package net.ssync.player.eq

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import net.ssync.player.speakers.Speakers

/** where the music comes out. [key] is the same one every time it's back */
data class AudioOutput(val kind: Kind, val name: String, val key: String) {
    enum class Kind { HEADPHONES, BLUETOOTH, USB, HDMI, SPEAKER, NETWORK }

    companion object {
        val SPEAKER = AudioOutput(Kind.SPEAKER, "Built-in speaker", "speaker")

        private val BLUETOOTH = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 23 /* hearing aid */, 26 /* le headset */, 27 /* le speaker */, 30 /* le broadcast */)
        private val USB = setOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_USB_HEADSET)
        private val WIRED = setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_AUX_LINE)
        private val HDMI = setOf(AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, 29 /* earc */)

        fun of(type: Int, name: String): AudioOutput? {
            val called = name.trim()
            return when (type) {
                in BLUETOOTH -> AudioOutput(Kind.BLUETOOTH, called.ifEmpty { "Bluetooth" }, "bluetooth:$called")
                in USB -> AudioOutput(Kind.USB, called.ifEmpty { "USB audio" }, "usb:$called")
                in WIRED -> AudioOutput(Kind.HEADPHONES, "Wired headphones", "wired")
                in HDMI -> AudioOutput(Kind.HDMI, "HDMI", "hdmi")
                else -> null
            }
        }

        /** android 12 and older only list what's connected: the one it would play music on */
        fun pick(connected: List<Pair<Int, String>>): AudioOutput {
            val found = connected.mapNotNull { (type, name) -> of(type, name) }
            return listOf(Kind.BLUETOOTH, Kind.USB, Kind.HEADPHONES, Kind.HDMI).firstNotNullOfOrNull { kind -> found.firstOrNull { it.kind == kind } } ?: SPEAKER
        }
    }
}

/** follows what's plugged in and connected */
class AudioOutputs(context: Context, private val found: (AudioOutput) -> Unit) {
    private val manager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    init {
        look()
        manager?.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = look()
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = look()
        }, Handler(Looper.getMainLooper()))
    }

    /** nothing tells when somebody moves the music from one connected thing to another, so this is asked now and then */
    fun look() {
        found(runCatching { now() }.getOrNull() ?: AudioOutput.SPEAKER)
    }

    private fun now(): AudioOutput? {
        Speakers.now.value?.takeIf { it.ready }?.speaker?.let { return AudioOutput(AudioOutput.Kind.NETWORK, it.name, "network:${it.id}") }
        val am = manager ?: return null
        val devices = if (Build.VERSION.SDK_INT >= 33) {
            am.getAudioDevicesForAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        } else {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }
        return AudioOutput.pick(devices.map { it.type to (it.productName?.toString().orEmpty()) })
    }
}
