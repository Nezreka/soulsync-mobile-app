package net.ssync.app.player

import java.io.File
import kotlinx.coroutines.runBlocking
import net.ssync.player.SongRefPayload
import net.ssync.player.TasteThing
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "don't learn my taste from this": offered where the server has it, and it flips */
class TasteHubTest {
    private val song = TasteThing("track", "Kyoto", artist = "Phoebe Bridgers")

    @After fun clean() = TasteHub.forget()

    @Test
    fun itFlipsAndSaysSo() = runBlocking {
        val s = FakeServer { if (it.endsWith("/left-out")) 200 to """{"success": true, "items": [], "id": 3, "plays": 12}""" else 200 to """{"success": true}""" }
        TasteHub.ensure(s.api)
        assertFalse(TasteHub.isOut(song))
        assertEquals("Kyoto won't shape your recommendations. Its 12 plays stay in your history", TasteHub.toggle(s.api, song))
        assertTrue(TasteHub.isOut(song))
        assertEquals("Kyoto shapes your recommendations again", TasteHub.toggle(s.api, song))
        assertFalse(TasteHub.isOut(song))
        assertEquals("DELETE /api/discover/left-out/3", s.asked.last())
        // asked once however many menus open
        TasteHub.ensure(s.api)
        assertEquals(1, s.askedFor("GET").size)
    }

    @Test
    fun aServerThatSaysNoOffersNothing() = runBlocking {
        TasteHub.ensure(FakeServer { 403 to """{"error": "device_not_allowed"}""" }.api)
        assertNull(TasteHub.out)
        TasteHub.forget()
        TasteHub.ensure(FakeServer { null }.api)
        assertNull(TasteHub.out)
    }

    @Test
    fun whatAMenusThingIs() {
        val item = MediaContextItem(itemType = "track", itemId = "7", title = "Kyoto", subtitle = "Phoebe Bridgers · Punisher")
        assertEquals(song, item.tasteThing())
        assertEquals("Ph. B", item.copy(songRef = SongRefPayload("Kyoto", "Ph. B")).tasteThing()?.artist)
        assertNull(item.copy(subtitle = "").tasteThing())
        assertNull(item.copy(itemType = "album").tasteThing())
        assertNull(item.copy(itemType = "movie").tasteThing())
        assertEquals(TasteThing("mix", "Flow", key = "flow"), MediaContextItem("mix", "flow", "Flow").tasteThing())
    }

    @Test
    fun aProfileSwitchForgetsThePersonsList() {
        val shell = File("src/main/kotlin/net/ssync/app/player/PlayerShell.kt").readText()
        assertTrue(shell.substringAfter("RatingsHub.forget()").take(120).contains("TasteHub.forget()"))
    }
}
