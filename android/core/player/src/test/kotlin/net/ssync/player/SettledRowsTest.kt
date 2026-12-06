package net.ssync.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettledRowsTest {

    @Test
    fun `rows come in freely until the first press, then a new one waits`() {
        val rows = SettledRows()
        assertTrue(rows.shows("recent", present = true))       // before any press: as data lands
        rows.settle(setOf("stations"))
        assertFalse(rows.shows("recent", present = true))      // arrived after: next visit
        assertTrue(rows.shows("stations", present = true))
        assertFalse(rows.shows("stations", present = false))   // a held row with nothing still hides
    }

    @Test
    fun `settling twice keeps the first`() {
        val rows = SettledRows()
        rows.settle(setOf("a"))
        rows.settle(setOf("a", "b"))
        assertFalse(rows.shows("b", present = true))
        assertTrue(rows.isSettled)
    }
}
