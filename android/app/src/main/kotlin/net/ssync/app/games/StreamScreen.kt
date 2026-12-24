package net.ssync.app.games

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.view.Display
import net.ssync.player.StreamAsk

/**
 * What this device makes of a PC's or a console's stream: how many lines its
 * screen has, whether it shows HDR, what its video chip decodes, how many
 * speakers it plays on, and how much its wi-fi carries. The server asks the PC
 * for that: a 4K HDR TV gets 4K in HDR, a phone what a phone shows.
 */
internal object StreamScreen {
    /** what the video chip takes of HEVC: the most lines at the frame rate asked for, ten bits a colour, and how much of it */
    data class Hevc(val lines: Int, val tenBit: Boolean, val maxKbps: Int? = null)

    /** where the sound goes: its kind, the channels it says it takes, and the formats */
    data class Output(val type: Int, val channels: List<Int>, val formats: List<Int>)

    val SIZES = listOf(720, 1080, 1440, 2160)

    /**
     * [size]: picked by hand (0: the screen's own). [speakers]: 0 as the output
     * says, else that many. pure, so every kind of device can be tested
     */
    fun ask(
        screen: Int, hdrTypes: Collection<Int>, hevc: Hevc?, output: List<Output>, wifiMbps: Int?,
        size: Int = 0, hdrOn: Boolean = true, speakers: Int = 0,
    ): StreamAsk {
        val lines = if (hevc == null) screen else minOf(screen, hevc.lines)
        return StreamAsk(
            lines = lines,
            size = size.takeIf { it > 0 }?.coerceAtMost(maxOf(720, lines)),
            hevc = hevc != null,
            hdr = hdrOn && hevc?.tenBit == true && showsHdr(hdrTypes),
            channels = if (speakers > 0) minOf(speakers, claimed(output)) else speakersOf(output),
            // a link carries about half of what it says, and the rest of the house is on it too
            maxKbps = listOfNotNull(hevc?.maxKbps?.coerceAtLeast(30_000), wifiMbps?.takeIf { it > 0 }?.let { it * 450 }).minOrNull(),
        )
    }

    fun showsHdr(types: Collection<Int>): Boolean = types.any { it == HDR10 || it == HDR10_PLUS }

    /** the most channels the TV or receiver says it takes; 2 when the sound goes to somebody's ears */
    fun claimed(output: List<Output>): Int =
        if (output.any { it.type in EARS }) 2
        else output.filter { it.type in CABLE }.flatMap { it.channels }.maxOrNull()?.let { if (it >= 8) 8 else if (it >= 6) 6 else 2 } ?: 2

    /**
     * a Shield says 8 channels whatever hangs on it, and then plays them all
     * through a TV's two. one that takes a film's lossless sound is a receiver,
     * or a soundbar as good as one, and those have the speakers
     */
    fun speakersOf(output: List<Output>): Int =
        if (output.any { o -> o.type in CABLE && o.formats.any { it in RECEIVERS } }) claimed(output) else 2

    /** the lines a decoder takes at [fps], going by what it says of itself */
    fun linesAt(fps: Int, takes: (width: Int, height: Int, fps: Int) -> Boolean): Int =
        SIZES.lastOrNull { takes(it * 16 / 9, it, fps) } ?: 0

    private const val HDR10 = 2 // Display.HdrCapabilities.HDR_TYPE_HDR10
    private const val HDR10_PLUS = 4
    private val CABLE = setOf(AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, 29 /* TYPE_HDMI_EARC */)
    private val EARS = setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, 26 /* TYPE_BLE_HEADSET */,
    )
    private val RECEIVERS = setOf(AudioFormat.ENCODING_DTS_HD, AudioFormat.ENCODING_DOLBY_TRUEHD, 19 /* ENCODING_DOLBY_MAT */)

    // ── this device ──────────────────────────────────────────────────────

    fun ask(context: Context, fps: Int, size: Int = 0, hdrOn: Boolean = true, speakers: Int = 0): StreamAsk =
        ask(lines(context), hdrTypes(context), hevc(fps), output(context), wifiMbps(context), size, hdrOn, speakers)

    private fun display(context: Context): Display? = runCatching {
        (context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).getDisplay(Display.DEFAULT_DISPLAY)
    }.getOrNull()

    /** the screen's own, not the size the app is drawn in: a TV box draws its menus in 1080 on a 4K TV */
    fun lines(context: Context): Int = display(context)?.mode?.let { minOf(it.physicalWidth, it.physicalHeight) } ?: 1080

    @Suppress("DEPRECATION")
    fun hdrTypes(context: Context): List<Int> = runCatching {
        val d = display(context)
        (if (Build.VERSION.SDK_INT >= 34) d?.mode?.supportedHdrTypes else d?.hdrCapabilities?.supportedHdrTypes)?.toList().orEmpty()
    }.getOrDefault(emptyList())

    private val known = HashMap<Int, Hevc?>()

    fun hevc(fps: Int): Hevc? = synchronized(known) { known.getOrPut(fps) { hevcNow(fps) } }

    private fun hevcNow(fps: Int): Hevc? = runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder && inTheChip(it) }.mapNotNull { info ->
            val type = info.supportedTypes.firstOrNull { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, true) } ?: return@mapNotNull null
            val caps = info.getCapabilitiesForType(type)
            val video = caps.videoCapabilities ?: return@mapNotNull null
            Hevc(
                lines = linesAt(fps) { w, h, at -> video.areSizeAndRateSupported(w, h, at.toDouble()) },
                tenBit = caps.profileLevels.any { it.profile in TEN_BIT },
                maxKbps = video.bitrateRange?.upper?.div(1000),
            )
        }.filter { it.lines > 0 }.maxWithOrNull(compareBy({ it.lines }, { it.tenBit }))
    }.getOrNull()

    private val TEN_BIT = setOf(
        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10,
        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus,
    )

    private fun inTheChip(info: MediaCodecInfo): Boolean =
        if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated
        else !info.name.startsWith("OMX.google.", true) && !info.name.startsWith("c2.android.", true)

    fun output(context: Context): List<Output> = runCatching {
        (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .map { Output(it.type, it.channelCounts.toList(), it.encodings.toList()) }
    }.getOrDefault(emptyList())

    /** how fast this device's wi-fi is linked right now; null on a cable */
    @Suppress("DEPRECATION")
    private fun wifiMbps(context: Context): Int? = runCatching {
        val net = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (net.getNetworkCapabilities(net.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) return null
        val now = (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).connectionInfo
        val down = if (Build.VERSION.SDK_INT >= 29) now.rxLinkSpeedMbps else 0
        // nothing came in yet: what it sends at is as good a guess
        if (down > 0) down else now.linkSpeed.takeIf { it > 0 }
    }.getOrNull()
}
