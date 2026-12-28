package net.ssync.app.player

import net.ssync.player.VideoCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** back to the tv's Home: the rows are kept, and you land on the card you left */
class TvHomeReturnTest {
    private fun card(key: String) = TvSpotlightCard(key = key, title = key, posterUrl = null, backdropUrl = null, onClick = {})
    private fun row(id: String, vararg cards: String) = TvSpotlightShelf(id, id, cardStyle = TvCardStyle.POSTER, items = cards.map(::card))

    @Test
    fun `the card you left is where it was`() {
        val rows = listOf(row("continue", "a", "b"), row("music", "m1", "m2", "m3"))
        assertEquals(1 to 2, tvReturnSpot(rows, TvFocusAnchor(1, 2, "m3")))
        assertEquals(0 to 0, tvReturnSpot(rows, null))
    }

    @Test
    fun `a row that arrived above it doesn't move you to another card`() {
        val rows = listOf(row("continue", "a"), row("movies", "x", "y"), row("music", "m1", "m2"))
        assertEquals(2 to 1, tvReturnSpot(rows, TvFocusAnchor(1, 1, "m2")))
    }

    @Test
    fun `a card that's gone leaves you in its row, near its place`() {
        val rows = listOf(row("continue", "a"), row("movies", "x", "y"))
        assertEquals(1 to 1, tvReturnSpot(rows, TvFocusAnchor(1, 4, "watched")))
        assertEquals(0 to 0, tvReturnSpot(rows, TvFocusAnchor(7, 0, "gone")))
        assertEquals(0 to 0, tvReturnSpot(emptyList(), TvFocusAnchor(1, 0, "x")))
    }

    @Test
    fun `a card taken off its row hands the remote to the one beside it`() {
        val rows = listOf(row("new", "n"), row("continue", "a", "b", "c"), row("movies", "x", "y"))
        assertEquals(1 to "b", tvBeside(rows, TvFocusAnchor(1, 0, "a")))
        assertEquals("the last one", 1 to "b", tvBeside(rows, TvFocusAnchor(1, 2, "c")))
        assertEquals("the only one: the row under it", 1 to "a", tvBeside(rows, TvFocusAnchor(0, 0, "n")))
        assertEquals("and with none under it", 0 to "n", tvBeside(listOf(row("new", "n"), row("continue", "a")), TvFocusAnchor(1, 0, "a")))
        assertEquals(null, tvBeside(rows, TvFocusAnchor(1, 0, "elsewhere")))
        assertEquals(null, tvBeside(rows, null))
        assertEquals(null, tvBeside(listOf(row("continue", "a")), TvFocusAnchor(0, 0, "a")))
    }

    @Test
    fun `the same rows aren't built twice, a changed one is`() {
        val catalog = VideoCatalog()
        val first = TvShelfInputs(same = listOf(catalog), equal = listOf(listOf("a"), true))
        assertTrue(TvShelfInputs(same = listOf(catalog), equal = listOf(listOf("a"), true)).matches(first))
        assertFalse(TvShelfInputs(same = listOf(catalog), equal = listOf(listOf("b"), true)).matches(first))
        // an equal copy of the catalogue is a new catalogue: never compared title by title
        assertFalse(TvShelfInputs(same = listOf(VideoCatalog()), equal = listOf(listOf("a"), true)).matches(first))
        assertFalse(first.matches(null))
    }

    @Test
    fun `the live row lasts two minutes of the same catalogue`() {
        val catalog = VideoCatalog()
        val from = HomeLiveFrom(catalog, emptyList(), atMs = 1_000L)
        assertTrue(from.keeps(catalog, emptyList(), 100_000L))
        assertFalse(from.keeps(catalog, emptyList(), 121_001L))
        assertFalse(from.keeps(VideoCatalog(), emptyList(), 2_000L))
        // a clock set back
        assertFalse(from.keeps(catalog, emptyList(), 0L))
    }

    @Test
    fun `a row comes back where it was scrolled`() {
        val left = TvRowScroll(first = 0, offset = 0, last = 5)
        // third card, on screen: the row doesn't move to put it first
        assertEquals(0 to 0, tvRowStart(left, 2))
        assertEquals(4 to 30, tvRowStart(TvRowScroll(4, 30, 9), 9))
        // a row you weren't in
        assertEquals(4 to 30, tvRowStart(TvRowScroll(4, 30, 9), null))
        // the card is somewhere else now: it has to be on screen to take the focus
        assertEquals(12 to 0, tvRowStart(left, 12))
        assertEquals(3 to 0, tvRowStart(null, 3))
        assertEquals(0 to 0, tvRowStart(null, null))
    }

    @Test
    fun `the sidebar's Home starts every row again`() {
        TvHomeKept.rows["movies"] = TvRowScroll(4, 0, 9)
        HomeTop.request()
        assertTrue(TvHomeKept.rows.isEmpty())
    }
}
