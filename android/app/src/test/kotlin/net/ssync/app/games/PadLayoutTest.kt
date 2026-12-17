package net.ssync.app.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PadLayoutTest {
    private val systems = listOf(
        "nes", "snes", "n64", "gb", "gbc", "gba", "nds", "sms", "genesis", "gg", "pce", "atari2600",
        "psx", "ps2", "ps3", "gc", "dc", "saturn", "segacd", "psp", "xbox", "xbox360",
    )

    @Test fun `every console has its own layout and no two buttons share a bit`() {
        for (s in systems) {
            val l = padLayoutFor(s)
            val bits = l.faces.map { it.bit } + l.shoulderLeft.map { it.second } + l.shoulderRight.map { it.second }
            assertEquals("$s has a duplicate button", bits.size, bits.toSet().size)
            assertTrue("$s has no buttons", l.faces.isNotEmpty())
            assertTrue("$s can't move", l.dpad || l.leftStick)
        }
    }

    @Test fun `each console's buttons send what its core reads`() {
        fun bit(s: String, label: String) = padLayoutFor(s).faces.first { it.label == label }.bit
        // mupen64plus-next: N64 A is RetroPad B, N64 B is RetroPad Y
        assertEquals(GameInput.RETRO_B, bit("n64", "A"))
        assertEquals(GameInput.RETRO_Y, bit("n64", "B"))
        // genesis plus gx: A = Y, B = B, C = A
        assertEquals(GameInput.RETRO_Y, bit("genesis", "A"))
        assertEquals(GameInput.RETRO_A, bit("genesis", "C"))
        // playstation by position: cross bottom, circle right
        assertEquals(GameInput.RETRO_B, bit("psx", "✕"))
        assertEquals(GameInput.RETRO_A, bit("psx", "○"))
        // snes: A right, B bottom
        assertEquals(GameInput.RETRO_A, bit("snes", "A"))
        assertEquals(GameInput.RETRO_B, bit("snes", "B"))
        assertTrue(padLayoutFor("n64").cButtons)
        // ps3 and both xboxes by position too, each with a stick
        assertEquals(GameInput.RETRO_B, bit("ps3", "✕"))
        assertEquals(GameInput.RETRO_B, bit("xbox", "A"))
        assertEquals(GameInput.RETRO_A, bit("xbox360", "B"))
        assertEquals(GameInput.RETRO_X, bit("xbox360", "Y"))
        for (s in listOf("ps3", "xbox", "xbox360")) assertTrue("$s has no stick", padLayoutFor(s).leftStick)
        // the original playstation pad had no sticks
        assertTrue(!padLayoutFor("psx").leftStick)
        assertEquals("Back", padLayoutFor("xbox").select)
    }

    @Test fun `a controller's buttons go by position, as the web maps a gamepad`() {
        val m = GameInput.KEY_TO_RETRO_BIT
        assertEquals(GameInput.RETRO_B, m[android.view.KeyEvent.KEYCODE_BUTTON_A])
        assertEquals(GameInput.RETRO_A, m[android.view.KeyEvent.KEYCODE_BUTTON_B])
        assertEquals(GameInput.RETRO_START, m[android.view.KeyEvent.KEYCODE_BUTTON_START])
        assertEquals(32767, GameInput.quantize(2f))
        assertEquals(-32767, GameInput.quantize(-1f))
    }
}
