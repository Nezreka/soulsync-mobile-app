package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHistoryTest {
    @Test
    fun `what was typed on the way is one search`() {
        assertEquals(listOf("bluey", "tango", "b"), SearchHistory.with(listOf("Blue", "blu", "bl", "tango", "b"), "bluey"))
    }

    @Test
    fun `an old search stays, and the same one isn't there twice`() {
        assertEquals(listOf("bluey", "tango", "blue"), SearchHistory.with(listOf("tango", "blue"), "bluey"))
        assertEquals(listOf("dune", "alien"), SearchHistory.with(listOf("alien", "Dune"), "dune"))
        assertEquals(8, SearchHistory.with((1..9).map { "q$it" }, "new").size)
    }
}
