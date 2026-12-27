package net.ssync.player.direct

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import androidx.annotation.RequiresApi

/** the usb dac that's plugged in, on android 14 and later. before that, or without one, it has nothing to offer */
class UsbDac(context: Context) {
    private val manager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val music = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private var held: AudioDeviceInfo? = null

    fun offers(): List<DacFormat> = if (Build.VERSION.SDK_INT < 34) emptyList() else ways().map { it.second.known() }

    /** ask android to leave the way to it alone, for [want]. the format to play it in, null when it won't */
    @Synchronized
    fun take(want: DacFormat): AudioFormat? {
        if (Build.VERSION.SDK_INT < 34) return null
        val (dac, way) = ways().firstOrNull { it.second.known() == want } ?: return null
        val taken = runCatching { manager?.setPreferredMixerAttributes(music, dac, way) }.getOrNull() == true
        if (taken) held = dac
        return way.format.takeIf { taken }
    }

    /** other apps get their mixer back */
    @Synchronized
    fun letGo() {
        val dac = held ?: return
        held = null
        if (Build.VERSION.SDK_INT >= 34) runCatching { manager?.clearPreferredMixerAttributes(music, dac) }
    }

    @RequiresApi(34)
    private fun ways(): List<Pair<AudioDeviceInfo, AudioMixerAttributes>> = runCatching {
        manager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
            .filter { it.type in USB }
            .flatMap { d -> manager!!.getSupportedMixerAttributes(d).filter { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }.map { d to it } }
    }.getOrDefault(emptyList())

    @RequiresApi(34)
    private fun AudioMixerAttributes.known() = DacFormat(
        format.sampleRate, format.channelCount,
        when (format.encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> 16
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
            AudioFormat.ENCODING_PCM_32BIT -> 32
            else -> 0
        },
    )

    private companion object {
        val USB = setOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY)
    }
}
