package net.ssync.player.direct

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** one way a dac takes music with android keeping its hands off. [bits]: 16, 24 or 32 whole numbers */
data class DacFormat(val rate: Int, val channels: Int, val bits: Int)

object DirectRules {
    /**
     * what a song goes out as: its own rate and channels, in the widest numbers
     * the dac takes. a narrower song gets zeros behind it, which changes nothing.
     * null: the dac has no such rate, so android has to change the song
     */
    fun pick(rate: Int, channels: Int, offered: List<DacFormat>): DacFormat? =
        offered.filter { it.rate == rate && it.channels == channels && it.bits in WIDTHS }.maxByOrNull { it.bits }

    /** only a song, at its own speed: anything else has to be worked on */
    fun wanted(on: Boolean, spoken: Boolean, speed: Float): Boolean = on && !spoken && speed == 1f

    /** "44.1 kHz", "96 kHz" */
    fun khz(rate: Int): String = if (rate % 1000 == 0) "${rate / 1000} kHz" else "${(rate / 100) / 10.0} kHz"

    private val WIDTHS = setOf(16, 24, 32)
}

/** what the pages say about it */
object DirectWords {
    const val TITLE = "Straight to the DAC"
    const val RESTS = "straight, so nothing here is heard"

    fun line(on: Boolean, now: Straight?, volume: Int): String = when {
        !on -> "Songs go out as they are in the file. The equalizer, effects, volume levelling and crossfades rest."
        now != null && now.format == null -> "It doesn't take ${DirectRules.khz(now.rate)}, so Android changes this song. The ones it takes go out as they are."
        volume != 100 -> "The volume below is at $volume%. Songs go out as they are at 100%."
        else -> listOfNotNull(now?.let { "This song goes out at ${DirectRules.khz(it.rate)}, as it is in the file." }, "Turn the phone all the way up and use the DAC's own volume.").joinToString(" ")
    }
}

/** the decoder's floats as the whole numbers they were. up to 24 bits every one comes back exactly */
object WholeNumbers {
    /** [samples] of [from] from its position on, at the start of [to]. [from] stays where it is */
    fun of(from: ByteBuffer, samples: Int, floats: Boolean, bits: Int, to: ByteBuffer) {
        val src = from.duplicate().order(ByteOrder.nativeOrder())
        val at = src.position()
        to.clear()
        to.order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until samples) {
            // 32 bits wide, so every width is the top of the same number
            val whole = if (floats) {
                (src.getFloat(at + i * 4).toDouble() * FULL).let { Math.rint(it) }.coerceIn(-FULL, FULL - 1).toInt()
            } else {
                src.getShort(at + i * 2).toInt() shl 16
            }
            when (bits) {
                32 -> to.putInt(whole)
                24 -> {
                    val n = narrowed(whole, 8)
                    to.put(n.toByte()).put((n shr 8).toByte()).put((n shr 16).toByte())
                }
                else -> to.putShort(narrowed(whole, 16).toShort())
            }
        }
        to.flip()
    }

    /** rounded, not cut off */
    private fun narrowed(whole: Int, by: Int): Int = ((whole.toLong() + (1L shl (by - 1))) shr by).coerceAtMost((1L shl (31 - by)) - 1).toInt()

    private const val FULL = 2147483648.0
}
