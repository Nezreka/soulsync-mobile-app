package net.ssync.player.direct

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class DirectRulesTest {
    private val dac = listOf(DacFormat(44_100, 2, 16), DacFormat(44_100, 2, 32), DacFormat(44_100, 2, 24), DacFormat(96_000, 2, 24), DacFormat(48_000, 6, 16), DacFormat(192_000, 2, 0))

    @Test
    fun aSongKeepsItsRateInTheWidestNumbers() {
        assertEquals(DacFormat(44_100, 2, 32), DirectRules.pick(44_100, 2, dac))
        assertEquals(DacFormat(96_000, 2, 24), DirectRules.pick(96_000, 2, dac))
        assertNull("no such rate", DirectRules.pick(88_200, 2, dac))
        assertNull("only for six channels", DirectRules.pick(48_000, 2, dac))
        assertNull("numbers we don't make", DirectRules.pick(192_000, 2, dac))
        assertNull(DirectRules.pick(44_100, 2, emptyList()))
    }

    @Test
    fun onlySongsAtTheirOwnSpeed() {
        assertTrue(DirectRules.wanted(on = true, spoken = false, speed = 1f))
        assertFalse(DirectRules.wanted(on = false, spoken = false, speed = 1f))
        assertFalse(DirectRules.wanted(on = true, spoken = true, speed = 1f))
        assertFalse(DirectRules.wanted(on = true, spoken = false, speed = 1.25f))
    }

    @Test
    fun ratesAsPeopleSayThem() {
        assertEquals(listOf("44.1 kHz", "48 kHz", "88.2 kHz", "96 kHz", "176.4 kHz"), listOf(44_100, 48_000, 88_200, 96_000, 176_400).map(DirectRules::khz))
    }

    @Test
    fun thePageSaysWhatHappensToThisSong() {
        assertTrue(DirectWords.line(false, null, 100).startsWith("Songs go out as they are"))
        assertEquals("Turn the phone all the way up and use the DAC's own volume.", DirectWords.line(true, null, 100))
        assertTrue(DirectWords.line(true, Straight(96_000, DacFormat(96_000, 2, 32)), 100).startsWith("This song goes out at 96 kHz, as it is in the file."))
        assertTrue(DirectWords.line(true, Straight(88_200, null), 100).startsWith("It doesn't take 88.2 kHz"))
        assertEquals("The volume below is at 80%. Songs go out as they are at 100%.", DirectWords.line(true, Straight(96_000, DacFormat(96_000, 2, 32)), 80))
    }

    private fun out(bits: Int, floats: Boolean, vararg values: Number): ByteBuffer {
        val from = ByteBuffer.allocate(8 + values.size * 4).order(ByteOrder.nativeOrder())
        from.putInt(12345) // it starts where the buffer is at, not at its beginning
        values.forEach { if (floats) from.putFloat(it.toFloat()) else from.putShort(it.toShort()) }
        from.position(4)
        val to = ByteBuffer.allocate(values.size * 4)
        WholeNumbers.of(from, values.size, floats, bits, to)
        assertEquals("it stays where it is", 4, from.position())
        assertEquals(values.size * bits / 8, to.remaining())
        return to
    }

    private fun ByteBuffer.int24(at: Int) = (get(at).toInt() and 255) or ((get(at + 1).toInt() and 255) shl 8) or (get(at + 2).toInt() shl 16)

    @Test
    fun every24BitNumberComesBackExactly() {
        var n = -8_388_608
        while (n <= 8_388_607) {
            val f = n / 8_388_608f
            assertEquals(n, out(24, true, f).int24(0))
            assertEquals(n shl 8, out(32, true, f).getInt(0))
            n += 997
        }
        assertEquals(8_388_607, out(24, true, 8_388_607 / 8_388_608f).int24(0))
    }

    @Test
    fun every16BitNumberComesBackExactly() {
        for (n in -32_768..32_767 step 7) {
            assertEquals(n.toShort(), out(16, true, n / 32_768f).getShort(0))
            assertEquals(n.toShort(), out(16, false, n).getShort(0))
            assertEquals(n shl 16, out(32, false, n).getInt(0))
            assertEquals(n shl 8, out(24, false, n).int24(0))
        }
    }

    @Test
    fun tooLoudStopsAtTheTop() {
        assertEquals(Int.MAX_VALUE, out(32, true, 1.5f).getInt(0))
        assertEquals(Int.MIN_VALUE, out(32, true, -1.5f).getInt(0))
        assertEquals(8_388_607, out(24, true, 1f).int24(0))
        assertEquals(Short.MAX_VALUE, out(16, true, 1f).getShort(0))
    }

    @Test
    fun severalInOrder() {
        val o = out(24, true, 0.5f, -0.5f, 0.25f)
        assertEquals(listOf(4_194_304, -4_194_304, 2_097_152), listOf(0, 3, 6).map { o.int24(it) })
    }
}
