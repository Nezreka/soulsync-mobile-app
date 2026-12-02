package net.ssync.player

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.os.SystemClock
import android.view.Display
import android.hardware.display.DisplayManager

/**
 * auto quality (the server's core/player/auto_quality.py): what this device
 * tells the server so it can pick the copy and the quality.
 *
 * the decoders are asked directly (MediaCodecList), so a 1080p tv that can't
 * decode 4k says so (dec_h) and a phone that decodes hevc in hardware says
 * that too. the screen's height is the display mode's real pixels.
 */
data class DeviceCaps(
    val maxHeight: Int,
    val decodeHeight: Int?,
    val codecs: List<String>,
    val hdr: Boolean,
) {
    fun query(): String = buildString {
        append("max_h=").append(maxHeight)
        append("&codecs=").append(codecs.joinToString(","))
        append("&hdr=").append(if (hdr) 1 else 0)
        decodeHeight?.let { append("&dec_h=").append(it) }
    }

    companion object {
        @Volatile private var cached: DeviceCaps? = null

        private val MIMES = listOf(
            "h264" to "video/avc",
            "hevc" to "video/hevc",
            "av1" to "video/av01",
            "vp9" to "video/x-vnd.on2.vp9",
        )

        fun of(context: Context): DeviceCaps = cached ?: probe(context).also { cached = it }

        private fun probe(context: Context): DeviceCaps {
            val infos = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.toList() }
                .getOrDefault(emptyList())
                .filter { !it.isEncoder }
            val codecs = mutableListOf<String>()
            var tallest: Int? = null
            for ((name, mime) in MIMES) {
                val decoders = infos.filter { info -> info.supportedTypes.any { it.equals(mime, true) } }
                if (decoders.isEmpty()) continue
                // a software-only hevc/av1 decoder can't keep up with 4k: count the hardware ones
                val usable = decoders.filter { name == "h264" || isHardware(it) }.ifEmpty {
                    if (name == "h264") decoders else emptyList()
                }
                if (usable.isEmpty()) continue
                codecs += name
                val h = usable.mapNotNull { d ->
                    runCatching { d.getCapabilitiesForType(mime).videoCapabilities.supportedHeights.upper }.getOrNull()
                }.maxOrNull()
                if (h != null && (name == "h264" || name == "hevc")) tallest = maxOf(tallest ?: 0, h)
            }
            val display = runCatching {
                (context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
                    .getDisplay(Display.DEFAULT_DISPLAY)
            }.getOrNull()
            val mode = display?.mode
            val maxH = if (mode != null) minOf(mode.physicalWidth, mode.physicalHeight) else 1080
            val hdr = runCatching {
                when {
                    Build.VERSION.SDK_INT >= 34 -> mode?.supportedHdrTypes?.isNotEmpty() == true
                    Build.VERSION.SDK_INT >= 26 ->
                        @Suppress("DEPRECATION")
                        (display?.hdrCapabilities?.supportedHdrTypes?.isNotEmpty() == true)
                    else -> false
                }
            }.getOrDefault(false)
            return DeviceCaps(
                maxHeight = maxH,
                // 4k decoders report 2160 or more; a 1080p-only box reports 1080
                decodeHeight = tallest?.takeIf { it < 2160 },
                codecs = if ("h264" in codecs) codecs else listOf("h264") + codecs,
                hdr = hdr,
            )
        }

        private fun isHardware(info: MediaCodecInfo): Boolean =
            if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated
            else !info.name.startsWith("OMX.google.", true) && !info.name.startsWith("c2.android.", true)
    }
}

/** the 4k question the server asks before converting a 4k file */
data class FourKQuestion(
    val message: String,
    val quality: String,
    val itemId: Int?,
    val options: List<String>,
    val copyLibraryId: Int?,
    val copyLibrary: String?,
    val never: Boolean,
)

/** what auto quality picked: the copy (part, row) and whether it converts */
data class AutoPick(
    val quality: String,
    val converts: Boolean,
    val fileId: String?,
    val itemId: String?,
)

/** a real stall since the last heartbeat (not a seek): the server's heavy
 *  background work steps aside for a while */
object StallSignal {
    @Volatile private var stalledAt = 0L

    fun stalled() {
        stalledAt = Clock.now().coerceAtLeast(1L)
    }

    /** true once for each stall, at the next heartbeat */
    fun consume(): Boolean {
        val was = stalledAt != 0L
        stalledAt = 0L
        return was
    }
}

/** the speed to the server in kbps, measured on 2 mb at most every ten minutes */
object SpeedProbe {
    @Volatile private var known: Pair<Long, Int>? = null
    private const val TTL_MS = 10 * 60_000L

    fun remembered(): Int? = known?.takeIf { Clock.now() - it.first < TTL_MS }?.second

    fun remember(kbps: Int) {
        known = Clock.now() to kbps
    }

    fun forget() {
        known = null
    }
}

/** the clock the timing here reads: the device's uptime, swapped in tests */
object Clock {
    @Volatile var now: () -> Long = { SystemClock.elapsedRealtime() }
}
