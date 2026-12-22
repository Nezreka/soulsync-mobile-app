package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Test

class GameNamesTest {
    @Test
    fun `a file's name becomes the box's`() {
        assertEquals("The Sims 2", GameNames.shown("Sims 2, The (USA)"))
        assertEquals("The Elder Scrolls V: Skyrim", GameNames.shown("Elder Scrolls V, The - Skyrim (World) (En,Fr,De,Es,It)"))
        assertEquals("Crash Bandicoot: Warped", GameNames.shown("Crash Bandicoot - Warped (USA) (Rev 1)"))
        assertEquals("Kingdom Hearts II", GameNames.shown("Kingdom Hearts II (USA) [!]"))
    }

    @Test
    fun `a name that's already right is left alone`() {
        assertEquals("Portal 2", GameNames.shown("Portal 2"))
        assertEquals("Freekstyle", GameNames.shown("Freekstyle"))
        assertEquals("Me, Myself and I", GameNames.shown("Me, Myself and I"))
        assertEquals("Ratchet & Clank: Up Your Arsenal", GameNames.shown("Ratchet & Clank: Up Your Arsenal"))
    }

    @Test
    fun `a name that's all tags keeps them`() {
        assertEquals("(USA)", GameNames.shown("(USA)"))
    }
}
