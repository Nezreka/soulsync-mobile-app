package net.ssync.app.games

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.ssync.app.games.GameInput.Companion.RETRO_A
import net.ssync.app.games.GameInput.Companion.RETRO_B
import net.ssync.app.games.GameInput.Companion.RETRO_L2
import net.ssync.player.GameSession
import net.ssync.player.GamesApiClient
import net.ssync.player.RemoteHost
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** more controllers on one screen: whose is whose, and nothing stays held */
class MorePlayersTest {
    private val gone = mutableSetOf<Int>()
    private val asked = mutableListOf<Int>()
    private fun input(first: Int? = null) = GameInput(first, here = { it !in gone }).apply { onAnother = { asked += it } }
    private fun bit(b: Int) = 1 shl b

    @Test fun `the first controller pressed is player 1, the next asks for a player`() {
        val g = input()
        g.press(7, RETRO_B, true)
        assertEquals(bit(RETRO_B), g.mask())
        assertTrue(asked.isEmpty())
        g.press(9, RETRO_A, true)
        assertEquals(listOf(9), asked)
        // until the answer, what it does goes nowhere
        assertEquals(bit(RETRO_B), g.mask())
        assertTrue(g.others().isEmpty())
        g.seat(9, 2)
        val two = g.others().single()
        assertEquals(2, two.slot)
        assertEquals(bit(RETRO_A), two.mask)
        assertEquals(bit(RETRO_B), g.mask())
        assertEquals(7, g.padOf(null))
        assertEquals(9, g.padOf(2))
        // held on, it asks once
        g.press(9, RETRO_A, false)
        g.press(9, RETRO_A, true)
        assertEquals(1, asked.size)
    }

    @Test fun `the controller that opened the game is player 1, even when the other presses first`() {
        val g = input(first = 7)
        g.press(9, RETRO_A, true)
        assertEquals(listOf(9), asked)
        assertEquals(0, g.mask())
    }

    @Test fun `with no seat for it a controller plays along as player 1`() {
        val g = input()
        g.press(7, RETRO_B, true)
        g.press(9, RETRO_A, true)
        g.seat(9, null)
        assertEquals(bit(RETRO_B) or bit(RETRO_A), g.mask())
        g.press(9, RETRO_A, false)
        g.press(9, RETRO_A, true)
        assertEquals(1, asked.size)
    }

    @Test fun `a player whose controller left frees the seat, and lets go`() {
        val g = input()
        g.press(7, RETRO_B, true)
        g.press(9, RETRO_A, true)
        g.seat(9, 3)
        gone += 9
        assertEquals(listOf(3), g.dropGone())
        assertTrue(g.others().isEmpty())
        assertNull(g.padOf(3))
        assertTrue(g.dropGone().isEmpty())
    }

    @Test fun `player 1's controller that comes back as a new device is player 1 again`() {
        val g = input()
        g.press(7, RETRO_B, true)
        gone += 7
        g.dropGone()
        assertEquals(0, g.mask())
        g.press(11, RETRO_B, true)
        assertTrue(asked.isEmpty())
        assertEquals(bit(RETRO_B), g.mask())
    }

    @Test fun `an answer after the controller left seats nobody`() {
        val g = input()
        g.press(7, RETRO_B, true)
        g.press(9, RETRO_A, true)
        gone += 9
        g.dropGone()
        g.seat(9, 2)
        assertNull(g.padOf(2))
        assertTrue(g.others().isEmpty())
    }

    @Test fun `a game started anew has seats to ask for again`() {
        val g = input()
        g.press(7, RETRO_B, true)
        g.press(9, RETRO_A, true)
        g.seat(9, 2)
        g.press(9, RETRO_A, false)
        g.reseat(setOf(2)) // it went on with everyone in it
        assertEquals(9, g.padOf(2))
        g.reseat(emptySet()) // it's a new one, with player 1 only
        assertNull(g.padOf(2))
        g.press(9, RETRO_A, true)
        assertEquals(listOf(9, 9), asked)
        g.seat(9, 2)
        assertEquals(bit(RETRO_A), g.others().single().mask)
    }

    @Test fun `sharing puts every controller back on player 1`() {
        val g = input()
        g.press(7, RETRO_B, true)
        g.press(9, RETRO_A, true)
        g.seat(9, 2)
        g.onAnother = null
        assertEquals(listOf(2), g.shareAll())
        assertEquals(bit(RETRO_B) or bit(RETRO_A), g.mask())
    }

    @Test fun `a trigger with no pull of its own is all the way in`() {
        val g = input()
        g.press(7, RETRO_L2, true)
        assertArrayEquals(intArrayOf(255, 0), g.triggers())
        g.press(7, RETRO_L2, false)
        assertArrayEquals(intArrayOf(0, 0), g.triggers())
    }

    /** two controllers on a PC stream, once its bridge reads packets of [version] */
    private fun onAPc(version: Int): GameInput {
        val g = GameInput(null, here = { true })
        val pc = GameRequest.Remote(RemoteHost(id = "pc", kind = "moonlight"))
        val others = OtherPlayers(GamesApiClient("http://localhost", OkHttpClient()), pc, g, "android_tv", CoroutineScope(Dispatchers.Unconfined)) {}
        others.set(true)
        g.press(7, RETRO_B, true)
        g.press(9, RETRO_A, true)
        // nobody knows yet which bridge it is
        assertTrue(g.others().isEmpty())
        assertEquals(bit(RETRO_B), g.mask())
        others.answered(version)
        return g
    }

    @Test fun `a second controller on a PC is its own, when the bridge can tell them apart`() {
        val g = onAPc(2)
        assertEquals(2, g.others().single().slot)
        assertEquals(bit(RETRO_B), g.mask())
    }

    @Test fun `with a bridge from before both controllers play as one`() {
        val g = onAPc(1)
        assertTrue(g.others().isEmpty())
        assertEquals(bit(RETRO_B) or bit(RETRO_A), g.mask())
    }

    private fun session(driver: Int, vararg slots: Pair<String, Boolean>) = GameSession(
        id = "s", hostProfileId = 1, driverProfileId = driver,
        slots = slots.toMap().mapValues { (_, local) -> buildJsonObject { put("local", local) } },
    )

    @Test fun `a game with only this screen's players in it is ours to pause`() {
        assertFalse(hasGuests(session(1, "1" to true)))
        assertFalse(hasGuests(session(1, "1" to true, "2" to true)))
        assertTrue(hasGuests(session(1, "1" to true, "2" to false)))
        assertTrue(hasGuests(session(5, "1" to true)))
        assertEquals(setOf(2), localSeats(session(1, "1" to true, "2" to true, "3" to false)))
    }
}

/** a finger on a stick or the d-pad keeps it */
class PadFingersTest {
    private val stick = Region.Stick(right = false, center = Offset(100f, 100f), radius = 50f, clicks = true)
    private val dpad = Region.Dpad(Offset(300f, 100f), 50f)
    private val button = Region.Button(RETRO_A, "A", Offset(420f, 100f), 30f, 0xFFFFFFFF)
    private val all = listOf(stick, dpad, button)
    private val finger = PointerId(1)

    @Test fun `a thumb that slides off the d-pad onto a button is still on the d-pad`() {
        val f = PadFingers()
        f.down(finger, hitRegion(all, dpad.center), dpad.center, 0, floating = false)
        assertEquals(dpad, f.under(finger, all, button.center))
        // and on the d-pad where it is now
        val moved = dpad.moved(Offset(0f, 40f))
        assertEquals(moved, f.under(finger, listOf(stick, moved, button), button.center))
        f.up(finger)
        assertEquals(button, f.under(finger, all, button.center))
    }

    @Test fun `a still thumb away from the stick's middle is a click, not a push`() {
        val f = PadFingers()
        val at = Offset(130f, 100f)
        f.down(finger, stick, at, 0, floating = false)
        // it does push the stick, from its middle
        assertEquals(0.6f, f.stick(finger)!!.at(at).x, 0.001f)
        val t = f.up(finger)!!
        assertTrue(isStickTap(120, t.travel, stick.radius))
        f.down(finger, stick, at, 0, floating = false)
        f.stick(finger)!!.at(Offset(100f, 100f))
        assertFalse(isStickTap(120, f.up(finger)!!.travel, stick.radius))
    }

    @Test fun `a floating stick starts where the thumb lands`() {
        val f = PadFingers()
        f.down(finger, stick, Offset(130f, 100f), 0, floating = true)
        assertEquals(Offset(0f, 0f), f.stick(finger)!!.at(Offset(130f, 100f)))
        assertEquals(1f, f.stick(finger)!!.at(Offset(300f, 100f)).x, 0.001f)
    }

    @Test fun `an older host never takes a new connection's presses for late ones`() {
        // it goes by the highest count it has seen, whoever sent it
        val played = GameStream.firstSeq(0, openedAt = 1_000_000, readsPackets = false) + 5_000
        val back = GameStream.firstSeq(0, openedAt = 1_060_000, readsPackets = false)
        assertTrue(back > played)
        // the count itself goes on from there
        assertEquals(back + 7, GameStream.firstSeq(back + 7, openedAt = 1_060_000, readsPackets = false))
        // one that reads packets starts over with each connection, and has 32 bits for it.
        // the loop runs before the host said which it is: nothing is counted from the clock yet
        val now = System.currentTimeMillis()
        val early = GameStream.firstSeq(0, openedAt = now, readsPackets = null) + 300
        assertEquals(300, GameStream.firstSeq(early, openedAt = now, readsPackets = true))
    }
}
