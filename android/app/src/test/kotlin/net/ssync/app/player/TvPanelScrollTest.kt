package net.ssync.app.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** a side panel opens at its top, title and all */
class TvPanelScrollTest {
    private val panel = 1000f

    /** where the list ends up: it can't go above its top */
    private fun land(offset: Float, size: Float, scrolled: Float): Float =
        (scrolled + TvPanelScroll.calculateScrollDistance(offset, size, panel)).coerceAtLeast(0f)

    @Test
    fun `the first button never scrolls the title away, going down or coming back up`() {
        assertEquals(0f, land(offset = 300f, size = 100f, scrolled = 0f), 0f)
        assertEquals(0f, land(offset = 50f, size = 100f, scrolled = 250f), 0f)
    }

    @Test
    fun `around the middle nothing moves, past it the list follows`() {
        assertEquals(120f, land(offset = 500f, size = 100f, scrolled = 120f), 0f)
        assertEquals(320f, land(offset = 800f, size = 100f, scrolled = 120f), 0f)
        assertEquals(20f, land(offset = 300f, size = 100f, scrolled = 120f), 0f)
    }

    @Test
    fun `something taller than the middle shows its start`() {
        assertEquals(500f, land(offset = 900f, size = 800f, scrolled = 0f), 0f)
    }

    @Test
    fun `every side panel uses it`() {
        val src = listOf("src/main/kotlin", "app/src/main/kotlin").map { File("$it/net/ssync/app/player/PlayerComponents.kt") }
            .first { it.exists() }.readText()
        val sheet = src.substringAfter("fun AdaptiveTvSheet(").substringBefore("ModalBottomSheet(")
        assertTrue("TvPanelScrolls { content() }" in sheet)
    }
}
