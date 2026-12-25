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

    /** the same bytes the desktop player's light test looks at */
    @Test fun aGamesColorGoesToTheLightAndNothingElse() {
        val red = u(DualSenseUsb.lightReport(0xC81E05))
        assertEquals(listOf(0x02, 0x00, 0x04), red.subList(0, 3)) // no rumble and no trigger with it
        assertEquals(0, red[39])
        assertEquals(listOf(200, 30, 5), red.subList(45, 48))
        val free = u(DualSenseUsb.lightReport(null))
        assertEquals(listOf(2, 0, 0, 2), listOf(free[0], free[2], free[45], free[39]))
        assertEquals(2, free[42])
    }

    @Test fun theFingersAreReadFromTheirPlace() {
        val b = ByteArray(64); b[0] = 0x01
        fun put(at: Int, id: Int, x: Int, y: Int) {
            b[at] = id.toByte(); b[at + 1] = x.toByte(); b[at + 2] = ((x shr 8) or ((y and 15) shl 4)).toByte(); b[at + 3] = (y shr 4).toByte()
        }
        put(33, 5, 1919, 1079)
        put(37, 0x86, 300, 17) // it was there, and isn't now
        assertEquals(listOf(DualSenseUsb.Finger(5, 1919, 1079)), DualSenseUsb.parseFingers(b, 1))
        put(37, 6, 300, 17)
        assertEquals(DualSenseUsb.Finger(6, 300, 17), DualSenseUsb.parseFingers(b, 1)[1])
        // a short answer says nothing of fingers: zeros would be one in the corner
        assertEquals(emptyList<DualSenseUsb.Finger>(), DualSenseUsb.parseFingers(b, 1, 40))
        assertEquals(2, DualSenseUsb.parseFingers(b, 1, 41).size)
        // its press is a button, between the PS button's bit and the mute button's
        b[10] = 0x05
        assertEquals(false, DualSenseUsb.touchpadPressed(b, 1))
        b[10] = 0x02
        assertEquals(true, DualSenseUsb.touchpadPressed(b, 1))
    }

    /** on the cable of a TV: worth the system's question, and only for the controllers a report fits */
    @Test fun itIsAskedForWhereAGameRumbles() {
        for (s in listOf("n64", "psx", "ps2", "gc", "dc", "gba")) assertEquals(s, true, s in DualSenseUsb.RUMBLES)
        for (s in listOf("nes", "snes", "genesis", "psp", "saturn")) assertEquals(s, false, s in DualSenseUsb.RUMBLES)
        assertEquals(true, DualSenseUsb.isOne(0x054c, 0x0ce6))
        assertEquals(true, DualSenseUsb.isOne(0x054c, 0x0df2)) // Edge
        assertEquals(false, DualSenseUsb.isOne(0x054c, 0x09cc)) // a DualShock 4
        assertEquals(false, DualSenseUsb.isOne(0x045e, 0x0ce6))
    }

    @Test fun oneThatOnlyChargesDoesntShake() {
        // this screen's own player: a DualSense, or nothing pressed yet
        assertEquals(true, DualSenseUsb.shakesFor(own = true, theirs = true, mine = true))
        assertEquals(true, DualSenseUsb.shakesFor(own = true, theirs = null, mine = null))
        assertEquals(false, DualSenseUsb.shakesFor(own = true, theirs = false, mine = false))
        // player 2 has it, player 1 an Xbox one
        assertEquals(true, DualSenseUsb.shakesFor(own = false, theirs = true, mine = false))
        assertEquals(false, DualSenseUsb.shakesFor(own = false, theirs = false, mine = true))
        assertEquals(false, DualSenseUsb.shakesFor(own = false, theirs = false, mine = false))
        // one each: it's player 1's
        assertEquals(false, DualSenseUsb.shakesFor(own = false, theirs = true, mine = true))
    }

    @Test fun aFingerGoesDownMovesAndIsUpAgain() {
        val said = mutableListOf<String>()
        val touch = TouchpadFingers { action, id, x, y -> said.add("$action $id $x,$y") }
        fun now(vararg on: DualSenseUsb.Finger) = said.apply { clear(); touch.read(on.toList()) }.toList()
        fun f(id: Int, x: Int, y: Int) = DualSenseUsb.Finger(id, x, y)
        assertEquals(listOf("down 1005 0,0"), now(f(5, 0, 0)))
        assertEquals(listOf("move 1005 960,471"), now(f(5, 960, 540)))
        assertEquals(emptyList<String>(), now(f(5, 960, 540)))
        assertEquals(listOf("down 1006 1919,942"), now(f(5, 960, 540), f(6, 1919, 1079)))
        // up and down again between two looks: another finger
        assertEquals(listOf("up 1005 960,471", "down 1007 1,0"), now(f(7, 1, 1), f(6, 1919, 1079)))
        assertEquals(listOf("up 1006 1919,942", "up 1007 1,0"), now())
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
