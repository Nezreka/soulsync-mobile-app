package net.ssync.app.player

import java.io.File
import net.ssync.player.WatchlistItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** a movie or show card's menu offers add or remove from the watchlist, never both */
class WatchlistMenuTest {

    private val list = listOf(WatchlistItem(itemType = "movie", itemId = "7"), WatchlistItem(itemType = "show", itemId = "9"))

    @Test
    fun onTheListItOffersRemoveOffItOffersAdd() {
        assertEquals(WatchlistMenuAction.REMOVE, WatchlistMenu.action(list, "movie", "7"))
        assertEquals(WatchlistMenuAction.REMOVE, WatchlistMenu.action(list, "show", "9"))
        assertEquals(WatchlistMenuAction.ADD, WatchlistMenu.action(list, "movie", "8"))
        // a show and a movie with one id are different titles
        assertEquals(WatchlistMenuAction.ADD, WatchlistMenu.action(list, "show", "7"))
        assertEquals(WatchlistMenuAction.ADD, WatchlistMenu.action(emptyList(), "movie", "7"))
    }

    @Test
    fun nothingUntilTheListIsKnownOrForOtherKinds() {
        assertNull(WatchlistMenu.action(null, "movie", "7"))
        assertNull(WatchlistMenu.action(list, "episode", "7"))
        assertNull(WatchlistMenu.action(list, "album", "7"))
    }

    @Test
    fun theMenuDrawsOneRowThatFlips() {
        val src = File("src/main/kotlin/net/ssync/app/player/MediaContextMenu.kt").readText().replace("\r\n", "\n")
        assertEquals(1, Regex("label = if \\(adding\\) \"Add to Watchlist\" else \"Remove from Watchlist\"").findAll(src).count())
        assertFalse(src.contains("label = \"Add to Watchlist\""))
        assertFalse(src.contains("label = \"Remove from Watchlist\""))
        assertTrue(src.contains("watchlistAction = WatchlistMenu.action(list, item.itemType, item.itemId)"))
        assertTrue(src.contains("watchlistAction = if (adding) WatchlistMenuAction.REMOVE else WatchlistMenuAction.ADD"))
    }
}
