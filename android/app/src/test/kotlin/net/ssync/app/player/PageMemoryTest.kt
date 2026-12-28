package net.ssync.app.player

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusRequester
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Back comes to the page as you left it (Dec 26: an album opened from Albums came back to For you, at the top) */
class PageMemoryTest {
    private val music = PlayerDestination.Music
    private val album = PlayerDestination.AlbumDetail(7)

    @Test
    fun aPageKeepsItsThingsWhileYoureOnOneItOpened() {
        val memory = PageMemory(null)
        val tab = memory.page(music).get("tab", emptyList()) { mutableStateOf("For you") }
        tab.value = "Albums"
        memory.keepOnly(listOf(PlayerDestination.Home, music, album))
        assertEquals("Albums", memory.page(music).get("tab", emptyList()) { mutableStateOf("For you") }.value)
    }

    @Test
    fun aClosedPageStartsOverTheNextTime() {
        val memory = PageMemory(null)
        val first = memory.page(album).get("songs", listOf(7)) { mutableStateOf(1) }
        memory.keepOnly(listOf(PlayerDestination.Home, music))
        assertNotSame(first, memory.page(album).get("songs", listOf(7)) { mutableStateOf(1) })
    }

    @Test
    fun openedAnewItStartsAtItsTopEvenWithTheSamePageUnderIt() {
        val memory = PageMemory(null)
        val first = memory.page(music).get("tab", emptyList()) { mutableStateOf("For you") }
        memory.forget(music)
        memory.keepOnly(listOf(music, album, music))
        assertNotSame(first, memory.page(music).get("tab", emptyList()) { mutableStateOf("For you") })
    }

    @Test
    fun anotherServersThingsArentShown() {
        val page = KeptPage()
        val here = page.get("albums", listOf("https://a")) { mutableStateOf(listOf(1)) }
        assertNotSame(here, page.get("albums", listOf("https://b")) { mutableStateOf(emptyList<Int>()) })
        assertSame(
            page.get("albums", listOf("https://b")) { mutableStateOf(emptyList<Int>()) },
            page.get("albums", listOf("https://b")) { mutableStateOf(emptyList<Int>()) },
        )
    }

    @Test
    fun anotherProfileFindsNothing() {
        val memory = PageMemory(null)
        val mine = memory.page(music)
        memory.forgetAll()
        assertNotSame(mine, memory.page(music))
    }

    @Test
    fun twoPagesNeverShareAPlace() {
        val memory = PageMemory(null)
        assertEquals(memory.id(album), memory.id(PlayerDestination.AlbumDetail(7)))
        assertNotEquals(memory.id(album), memory.id(PlayerDestination.AlbumDetail(8)))
    }

    @Test
    fun aTvGoesBackToTheCardAndLetsGoAtTheFirstKey() {
        val left = arrayOfNulls<String>(1)
        val before = CardReturn(null) { left[0] = it }
        before.focusChanged("album-1", true)
        before.focusChanged("album-1", false)
        before.focusChanged("album-2", true)
        val after = CardReturn(left[0]) { left[0] = it }
        assertEquals("album-2", after.back)
        assertFalse(after.isBack)
        after.focusChanged("album-2", true)
        assertTrue(after.isBack)
        assertFalse(after.acted)
        CardReturn.keys++
        assertTrue(after.acted)
    }

    /** left opens the sidebar, right comes back: to the card, it landed on a tab or a card two rows up */
    @Test
    fun rightOutOfTheSidebarGoesToTheCardYouLeft() {
        val one = FocusRequester()
        val two = FocusRequester()
        TvReturnFocus.lastKey = "a card on Home"
        TvReturnFocus.cardFocus(one, true)
        CardReturn.keys++
        TvReturnFocus.cardFocus(one, false)
        TvReturnFocus.cardFocus(two, true)
        assertNull("still on it", TvReturnFocus.cardLeft())
        CardReturn.keys++
        TvReturnFocus.cardFocus(two, false)
        assertSame(two, TvReturnFocus.cardLeft())
        CardReturn.keys++
        assertNull("up to a tab first: the sidebar wasn't opened from the card", TvReturnFocus.cardLeft())
    }

    /** the ask stayed open, so every Back to Home went to the top (since 1.0.24) */
    @Test
    fun homeGoesToItsTopOnceAnAsk() {
        HomeTop.request()
        val ask = HomeTop.asks.intValue
        assertTrue(HomeTop.take(ask))
        assertFalse("coming Back to Home isn't an ask", HomeTop.take(ask))
        HomeTop.request()
        assertTrue(HomeTop.take(HomeTop.asks.intValue))
    }

    /** a name used twice on a page would hand one row the other's list */
    @Test
    fun everyKeptListOnMusicHasItsOwnName() {
        val text = File("src/main/kotlin/net/ssync/app/player/MusicScreens.kt").readText()
        val names = Regex("(keptList|keptGrid|rememberKept)\\(\"([^\"]+)\"").findAll(text).map { it.groupValues[1] + it.groupValues[2] }.toList()
        assertTrue(names.size > 20)
        assertEquals(names.distinct(), names)
    }
}
