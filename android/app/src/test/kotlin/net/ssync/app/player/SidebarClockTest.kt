package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** the sidebar's decorations all move on one clock */
class SidebarClockTest {
    private fun at(ms: Long, reverse: Boolean = false, offset: Int = 0) = sidebarCycle(ms, 1000, reverse, offset)

    @Test
    fun `round and round`() {
        assertEquals(0f, at(0), 0.001f)
        assertEquals(0.25f, at(250), 0.001f)
        assertEquals(0.25f, at(7_250), 0.001f)
    }

    @Test
    fun `there and back, with no jump at the turn`() {
        assertEquals(0.99f, at(990, reverse = true), 0.001f)
        assertEquals(0.99f, at(1_010, reverse = true), 0.001f)
        assertEquals(0.01f, at(1_990, reverse = true), 0.001f)
        assertEquals(0.01f, at(2_010, reverse = true), 0.001f)
    }

    @Test
    fun `one that starts later holds still until then`() {
        assertEquals(0f, at(1_699, offset = 1700), 0.001f)
        assertEquals(0.5f, at(2_200, offset = 1700), 0.001f)
    }
}
