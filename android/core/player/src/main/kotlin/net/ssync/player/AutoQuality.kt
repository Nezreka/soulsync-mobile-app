package net.ssync.player

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.os.SystemClock
import android.view.Display
import android.hardware.display.DisplayManager
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import net.ssync.network.isFireTv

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
    // what it plays as it is, for direct play (the server's _declared_plays):
    // without these it's judged as a browser, so an mkv with ac3 sound went
    // through the converter on a shield that plays it fine
    val vcodecs: List<String> = emptyList(),
    val acodecs: List<String> = emptyList(),
    val containers: List<String> = emptyList(),
) {
    fun query(): String = buildString {
        append("max_h=").append(maxHeight)
        append("&codecs=").append(codecs.joinToString(","))
        append("&hdr=").append(if (hdr) 1 else 0)
        decodeHeight?.let { append("&dec_h=").append(it) }
        append(declaration())
    }

    /** "&containers=..&vcodecs=..&acodecs=..", or "" when it knows nothing
     *  (the server needs containers and acodecs both, or it uses browser rules) */
    fun declaration(): String =
        if (containers.isEmpty() || acodecs.isEmpty()) "" else buildString {
            append("&containers=").append(containers.joinToString(","))
            if (vcodecs.isNotEmpty()) append("&vcodecs=").append(vcodecs.joinToString(","))
            append("&acodecs=").append(acodecs.joinToString(","))
        }

    /** the same device at another volume than 100: only the sound it decodes itself (VolumeSink) */
    fun decodedOnly(): DeviceCaps = decodedOnly(decodedHere)

    internal fun decodedOnly(here: Set<String>): DeviceCaps = copy(acodecs = acodecs.filter { it !in SURROUND || it in here })

    @OptIn(UnstableApi::class)
    companion object {
        @Volatile private var cached: DeviceCaps? = null

        private val MIMES = listOf(
            "h264" to "video/avc",
            "hevc" to "video/hevc",
            "av1" to "video/av01",
            "vp9" to "video/x-vnd.on2.vp9",
        )

        fun of(context: Context): DeviceCaps {
            val caps = cached ?: probe(context).also { cached = it }
            return if (context.isFireTv()) caps.withFireTvSound(context) else caps
        }

        /**
         * a fire tv's sound output, asked the way exoplayer asks before it
         * plays (its hdmi list on fire os 7, direct playback after, and
         * amazon's own surround setting). the device list [passthrough] reads
         * can say more or less than that, and then the server sent dts nothing
         * would play, or converted dolby a soundbar takes. asked again each
         * time: people move between a soundbar and bluetooth headphones
         */
        private fun DeviceCaps.withFireTvSound(context: Context): DeviceCaps = runCatching {
            val out = AudioCapabilities.getCapabilities(context, MOVIE_SOUND, null)
            val takes = SURROUND.filter { (_, encoding) -> out.supportsEncoding(encoding) }.keys
            copy(acodecs = fireTvSound(acodecs, decodedHere, takes))
        }.getOrDefault(this)

        /** what the output takes as it is, asked the way the player asks before it plays */
        internal fun soundOut(context: Context): SoundOut = runCatching {
            val out = AudioCapabilities.getCapabilities(context, MOVIE_SOUND, null)
            SoundOut(out.supportsEncoding(C.ENCODING_DOLBY_TRUEHD), out.supportsEncoding(C.ENCODING_E_AC3_JOC))
        }.getOrDefault(SoundOut())

        private val MOVIE_SOUND = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        private val SURROUND = linkedMapOf(
            "ac3" to C.ENCODING_AC3,
            "eac3" to C.ENCODING_E_AC3,
            "dts" to C.ENCODING_DTS,
            "truehd" to C.ENCODING_DOLBY_TRUEHD,
        )

        /** [known] with its surround formats settled: one the box decodes itself, or the output [takes] as it is */
        internal fun fireTvSound(known: List<String>, decoded: Set<String>, takes: Set<String>): List<String> =
            known.filter { it !in SURROUND } + SURROUND.keys.filter { it in decoded || it in takes }

        /** the surround formats with a decoder on this device */
        private val decodedHere: Set<String> by lazy {
            val mimes = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.toList() }
                .getOrDefault(emptyList())
                .filter { !it.isEncoder }
                .flatMap { it.supportedTypes.toList() }
                .map { it.lowercase() }
            AUDIO.filter { (name, mime) -> name in SURROUND && mime in mimes }.map { it.first }.toSet()
        }

        /** Dolby or DTS as the player calls it ([mime]): can this device decode it itself? */
        fun decodesSurround(mime: String): Boolean = surroundName(mime) in decodedHere

        /** "audio/eac3-joc" is eac3, "audio/vnd.dts.hd" is dts, for whoever decodes it; null for the rest */
        internal fun surroundName(mime: String): String? =
            AUDIO.firstOrNull { (name, m) -> name in SURROUND && mime.lowercase().startsWith(m) }?.first

        /** media3's extractors: what it opens without help */
        val CONTAINERS = listOf("mp4", "m4v", "mov", "mkv", "webm", "ts")

        private val SOFT_OK_VIDEO = listOf(
            "vp8" to "video/x-vnd.on2.vp8",
            "vp9" to "video/x-vnd.on2.vp9",
            "av1" to "video/av01",
            "mpeg2video" to "video/mpeg2",
        )
        private val AUDIO = listOf(
            "opus" to "audio/opus",
            "vorbis" to "audio/vorbis",
            "flac" to "audio/flac",
            "ac3" to "audio/ac3",
            "eac3" to "audio/eac3",
            "dts" to "audio/vnd.dts",
            "truehd" to "audio/true-hd",
        )

        /**
         * the direct-play lists from what the decoders and the sound output
         * say. hwVideo: auto's hardware list (hevc only counts in hardware);
         * vp8/vp9/av1/mpeg2 count with any decoder, as a browser's would.
         * dolby and dts count with a decoder or when the output takes them
         * as they are (passthrough to a receiver or tv)
         */
        fun declare(decoderMimes: Set<String>, hwVideo: List<String>, passthrough: Set<String>): Triple<List<String>, List<String>, List<String>> {
            val mimes = decoderMimes.map { it.lowercase() }.toSet()
            val video = (listOf("h264") + hwVideo + SOFT_OK_VIDEO.filter { it.second in mimes }.map { it.first }).distinct()
            val audio = listOf("aac", "mp3", "pcm") +
                AUDIO.filter { (name, mime) -> mime in mimes || name in passthrough }.map { it.first }
            return Triple(video, audio.distinct(), CONTAINERS)
        }

        /**
         * dolby vision is said ("dv" in codecs) only when the screen shows it
         * and a decoder plays it: the server copies a profile 5 file (no
         * hdr10 base layer) only to a device that says so, and converts it
         * for everyone else, where it would show purple and green
         */
        fun dolbyVision(displayHdrTypes: Collection<Int>, decoderMimes: Set<String>): Boolean =
            DOLBY_VISION_HDR_TYPE in displayHdrTypes && decoderMimes.any { it.equals("video/dolby-vision", true) }

        /** Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION */
        const val DOLBY_VISION_HDR_TYPE = 1

        private fun passthrough(context: Context): Set<String> = runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val enc = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).flatMap { it.encodings.toList() }.toSet()
            buildSet {
                if (AudioFormat.ENCODING_AC3 in enc) add("ac3")
                if (AudioFormat.ENCODING_E_AC3 in enc) add("eac3")
                if (AudioFormat.ENCODING_DTS in enc) add("dts")
                if (Build.VERSION.SDK_INT >= 25 && AudioFormat.ENCODING_DOLBY_TRUEHD in enc) add("truehd")
            }
        }.getOrDefault(emptySet())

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
            val hdrTypes: List<Int> = runCatching {
                when {
                    Build.VERSION.SDK_INT >= 34 -> mode?.supportedHdrTypes?.toList().orEmpty()
                    Build.VERSION.SDK_INT >= 26 ->
                        @Suppress("DEPRECATION")
                        display?.hdrCapabilities?.supportedHdrTypes?.toList().orEmpty()
                    else -> emptyList()
                }
            }.getOrDefault(emptyList())
            val hdr = hdrTypes.isNotEmpty()
            val allMimes = infos.flatMap { it.supportedTypes.toList() }.toSet()
            val hwVideo = (if ("h264" in codecs) codecs else listOf("h264") + codecs) +
                (if (dolbyVision(hdrTypes, allMimes)) listOf("dv") else emptyList())
            val (vcodecs, acodecs, containers) = declare(
                allMimes, hwVideo.filter { it != "dv" }, passthrough(context),
            )
            return DeviceCaps(
                maxHeight = maxH,
                // 4k decoders report 2160 or more; a 1080p-only box reports 1080
                decodeHeight = tallest?.takeIf { it < 2160 },
                codecs = hwVideo,
                hdr = hdr,
                vcodecs = vcodecs,
                acodecs = acodecs,
                containers = containers,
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
    /** the height the server converts to (smart transcoder): 2160 for a 4k
     *  hevc conversion, so a step down from it goes to 1080p, not 720p */
    val outHeight: Int? = null,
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
