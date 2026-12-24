package net.ssync.app.games

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * What a PC should take a controller for. By itself an Xbox one, which every PC
 * game knows. A PlayStation one shows its own buttons, in the games that have them
 */
internal object PadKind {
    const val XBOX = 0
    const val PLAYSTATION = 1
    /** it says how it's turned and held as well */
    const val MOTION = 2
}

/**
 * What a remote play bridge (services/remote_bridge) hears and says beyond a
 * game host: the whole pull of a trigger, and a rumble that holds.
 */
internal object RemoteInput {
    /**
     * the 26-byte v2 input snapshot, little-endian, as the web player packs it
     * (use-games-webrtc.ts encodeBinaryInputPacketV2): 'S', 2, slot, its [PadKind],
     * buttons, four sticks, seq, epoch, L2, R2
     */
    fun packet(slot: Int, buttons: Int, axes: IntArray, seq: Long, epoch: Int, triggers: IntArray, kind: Int = PadKind.XBOX): ByteBuffer =
        ByteBuffer.allocate(26).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(0x53)
            put(0x02)
            put(slot.coerceIn(1, 4).toByte())
            put(kind.toByte())
            putInt(buttons)
            for (i in 0 until 4) putShort((axes.getOrNull(i) ?: 0).coerceIn(-32767, 32767).toShort())
            putInt(seq.toInt())
            putInt(epoch)
            put(triggers[0].coerceIn(0, 255).toByte())
            put(triggers[1].coerceIn(0, 255).toByte())
            flip()
        }

    /**
     * the answer with the sound in a stream of its own. a bridge sends picture
     * and sound as one stream, so WebRTC held the picture ~110 ms to line them
     * up; apart, each plays as it comes (what audio_sync false does on a game host)
     */
    fun soundApart(sdp: String): String {
        var audio = false
        return sdp.split("\n").joinToString("\n") { line ->
            if (line.startsWith("m=")) audio = line.startsWith("m=audio")
            if (audio) line.replace(MSID, "$1$2-audio") else line
        }
    }

    /** a=msid:STREAM track, and a=ssrc:N msid:STREAM track */
    private val MSID = Regex("^(a=(?:ssrc:\\d+ )?msid:)([^\\s-][^\\s]*)")

    /** a console's rumble strength (0..1) as a vibrator's amplitude; 0 is off */
    fun amplitude(v: Double): Int = if (v <= 0.0) 0 else (v.coerceAtMost(1.0) * 255).roundToInt().coerceIn(1, 255)

    /** a rumble plays this long, again this often while it's held, and never longer than [HOLD_MAX_MS] */
    const val PLAY_MS = 250L
    const val AGAIN_MS = 150L
    const val HOLD_MAX_MS = 3_000L
}
