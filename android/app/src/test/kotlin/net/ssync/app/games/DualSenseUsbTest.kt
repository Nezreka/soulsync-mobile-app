package net.ssync.app.games

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class DualSenseUsbTest {
    private fun u(b: ByteArray) = b.map { it.toInt() and 0xFF }

    /** byte for byte the desktop player's buildDualSenseOutputReport (USB), report id in front */
    @Test fun theReportIsTheDesktopPlayers() {
        val trig = IntArray(22).also { it[0] = 0x21; it[1] = 9; it[11] = 0x26; it[12] = 3; it[21] = 7 }
        val r = u(DualSenseUsb.report(200, 50, trig))
        assertEquals(48, r.size)
        assertEquals(listOf(0x02, 0x02 or 0x04 or 0x08, 0x40, 50, 200), r.subList(0, 5))
        assertEquals(listOf(0x21, 9), r.subList(11, 13)) // right trigger at 10 of the payload
        assertEquals(listOf(0x26, 3), r.subList(22, 24)) // left at 21
        assertEquals(7, r[32])
        assertEquals(0x04, r[39])
        // rumble alone leaves the trigger bits off
        assertEquals(0x02, u(DualSenseUsb.report(1, 1, null))[1])
    }

    @Test fun motionIsReadFromItsPlace() {
        val b = ByteArray(64); b[0] = 0x01
        fun put(at: Int, v: Int) { b[at] = v.toByte(); b[at + 1] = (v shr 8).toByte() }
        put(16, 32767 / 2) // gyro x after the id
        put(22, 8192) // accel x: 1 g
        put(26, -8192)
        val (g, a) = DualSenseUsb.parseMotion(b, 1)!!
        assertEquals(1000.0 * Math.PI / 180.0, g[0].toDouble(), 0.02)
        assertArrayEquals(floatArrayOf(1f, 0f, -1f), a, 1e-4f)
    }

    @Test fun lyingStillTheOrientationHoldsAndStaysAUnitQuaternion() {
        val o = DualSenseUsb.Orientation()
        var q = floatArrayOf(0f, 0f, 0f, 1f)
        repeat(200) { q = o.update(floatArrayOf(0f, 0f, 0f), floatArrayOf(0f, 1f, 0f), 0.016f) }
        assertArrayEquals(floatArrayOf(0f, 0f, 0f, 1f), q, 1e-3f)
        repeat(60) { q = o.update(floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, 1f, 0f), 0.016f) }
        assertEquals(1f, kotlin.math.sqrt(q.sumOf { (it * it).toDouble() }.toFloat()), 1e-3f)
    }
}
