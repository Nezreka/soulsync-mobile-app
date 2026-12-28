package net.ssync.app.player

import java.io.File
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** a held left runs to the start of a row and stops; a fresh left at the edge opens the sidebar */
class TvLeftEdgeTest {

    @After
    fun reset() = TvLeftEdge.onLeftKey(down = false, repeatCount = 0)

    @Test
    fun aHeldLeftAtTheEdgeStaysPut() {
        TvLeftEdge.onLeftKey(down = true, repeatCount = 1)
        assertTrue(TvLeftEdge.blocksEntry())
        TvLeftEdge.onLeftKey(down = true, repeatCount = 12)
        assertTrue(TvLeftEdge.blocksEntry())
        assertFalse(TvLeftEdge.opensSidebar(1))
    }

    @Test
    fun aFreshLeftAtTheEdgeOpensTheSidebar() {
        TvLeftEdge.onLeftKey(down = true, repeatCount = 0)
        assertFalse(TvLeftEdge.blocksEntry())
        assertTrue(TvLeftEdge.opensSidebar(0))
        // let go after a hold, then press again: fresh
        TvLeftEdge.onLeftKey(down = true, repeatCount = 5)
        TvLeftEdge.onLeftKey(down = false, repeatCount = 0)
        assertFalse(TvLeftEdge.blocksEntry())
        TvLeftEdge.onLeftKey(down = true, repeatCount = 0)
        assertFalse(TvLeftEdge.blocksEntry())
    }

    @Test
    fun theClosedSidebarIsNoPlaceForUpAndDown() {
        assertFalse(TvLeftEdge.upOrDown)
        assertTrue(TvLeftEdge.upOrDown { TvLeftEdge.upOrDown })
        assertFalse(TvLeftEdge.upOrDown)
        // a search that throws doesn't leave the sidebar shut for good
        runCatching { TvLeftEdge.upOrDown { error("no") } }
        assertFalse(TvLeftEdge.upOrDown)
        val shell = File("src/main/kotlin/net/ssync/app/player/PlayerShell.kt").readText()
        assertTrue(shell.contains("Modifier.upAndDownStayOnPage(focusManager)"))
        assertTrue(shell.contains(".focusProperties { canFocus = !TvLeftEdge.upOrDown }"))
    }

    @Test
    fun theSidebarEntryAndTheHeroDoorBothAsk() {
        val shell = File("src/main/kotlin/net/ssync/app/player/PlayerShell.kt").readText()
        assertTrue(shell.contains("enter = { if (TvLeftEdge.blocksEntry()) FocusRequester.Cancel else activeItemFocusRequester }"))
        assertTrue(shell.contains("TvLeftEdge.onLeftKey(ev.type == KeyEventType.KeyDown, ev.nativeKeyEvent.repeatCount)"))
        val music = File("src/main/kotlin/net/ssync/app/player/CinemaMusicDetailScreens.kt").readText()
        assertTrue(music.contains("TvLeftEdge.opensSidebar(it.nativeKeyEvent.repeatCount)) open()"))
    }
}
