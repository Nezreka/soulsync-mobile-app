package net.ssync.app.player

import java.io.File
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** a held left and fast clicks run to the start of a row and stop; a left after a rest opens the sidebar */
class TvLeftEdgeTest {

    @Before
    @After
    fun reset() {
        TvLeftEdge.onLeftKey(down = false, repeatCount = 0, at = 0)
        TvLeftEdge.onOtherKey()
    }

    /** one click: down at [at], up a moment later. true: at the edge it would open the sidebar */
    private fun click(at: Long): Boolean {
        TvLeftEdge.onLeftKey(down = true, repeatCount = 0, at = at)
        val opens = !TvLeftEdge.blocksEntry()
        TvLeftEdge.onLeftKey(down = false, repeatCount = 0, at = at + 60)
        return opens
    }

    @Test
    fun aHeldLeftAtTheEdgeStaysPut() {
        TvLeftEdge.onLeftKey(down = true, repeatCount = 1, at = 500)
        assertTrue(TvLeftEdge.blocksEntry())
        TvLeftEdge.onLeftKey(down = true, repeatCount = 12, at = 1_100)
        assertTrue(TvLeftEdge.blocksEntry())
    }

    @Test
    fun oneLeftOnTheFirstCardOpensTheSidebar() {
        assertTrue(click(10_000))
    }

    @Test
    fun fastClicksStopAtTheFirstCard() {
        click(10_000)
        // however many come: none of them opens it
        for (n in 1..12) assertFalse("click $n", click(10_000 + n * 220L))
        // a moment's rest, and one does
        assertTrue(click(10_000 + 12 * 220L + 60 + TvLeftEdge.REST_MS))
    }

    @Test
    fun aClickRightAfterAHoldIsStillTheSameRun() {
        for (n in 0..9) TvLeftEdge.onLeftKey(down = true, repeatCount = n, at = 1_000 + n * 50L)
        TvLeftEdge.onLeftKey(down = false, repeatCount = 0, at = 1_500)
        assertFalse(click(1_700))
        assertTrue(click(2_400))
    }

    @Test
    fun anotherKeyBetweenStartsOver() {
        click(10_000)
        // down to the next row, then left on its first card
        TvLeftEdge.onOtherKey()
        assertTrue(click(10_250))
    }

    @Test
    fun theClosedSidebarIsNoPlaceForUpDownAndFastLefts() {
        assertFalse(TvLeftEdge.onPageOnly)
        assertTrue(TvLeftEdge.onPageOnly { TvLeftEdge.onPageOnly })
        assertFalse(TvLeftEdge.onPageOnly)
        // a search that throws doesn't leave the sidebar shut for good
        runCatching { TvLeftEdge.onPageOnly { error("no") } }
        assertFalse(TvLeftEdge.onPageOnly)
        val shell = File("src/main/kotlin/net/ssync/app/player/PlayerShell.kt").readText()
        assertTrue(shell.contains("Modifier.movesStayOnPage(focusManager)"))
        assertTrue(shell.contains(".focusProperties { canFocus = !TvLeftEdge.onPageOnly }"))
        val edge = File("src/main/kotlin/net/ssync/app/player/TvLeftEdge.kt").readText()
        assertTrue(edge.contains("Key.DirectionLeft -> FocusDirection.Left.takeIf { TvLeftEdge.blocksEntry() }"))
    }

    @Test
    fun theSidebarEntryAndTheHeroDoorBothAsk() {
        val shell = File("src/main/kotlin/net/ssync/app/player/PlayerShell.kt").readText()
        assertTrue(shell.contains("enter = { if (TvLeftEdge.blocksEntry()) FocusRequester.Cancel else activeItemFocusRequester }"))
        assertTrue(shell.contains("TvLeftEdge.onLeftKey(ev.type == KeyEventType.KeyDown, ev.nativeKeyEvent.repeatCount, ev.nativeKeyEvent.eventTime)"))
        assertTrue(shell.contains(".leftStaysInSidebar(LocalFocusManager.current)"))
        val music = File("src/main/kotlin/net/ssync/app/player/CinemaMusicDetailScreens.kt").readText()
        assertTrue(music.contains("!TvLeftEdge.blocksEntry()) open()"))
    }
}
