package net.ssync.app.player

import net.ssync.player.CopyOutcome
import net.ssync.player.CopyingHere
import net.ssync.player.FriendPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CopyHomeTest {
    private val place = FriendPlace(3, "Alex's place")

    @Test
    fun `a whole show asks first, anything smaller goes straight through`() {
        val sent = mutableListOf<CopyAsk>()
        val copy = CopyHome(place, CopyingHere("ask", listOf("movie", "episode"))) { sent += it }
        copy.ask(CopyAsk("show", "7", "Severance"))
        assertEquals(emptyList<CopyAsk>(), sent)
        copy.confirm()
        copy.ask(CopyAsk("show", "7", "Severance · Season 1", season = 1))
        copy.ask(CopyAsk("movie", "2", "Arrival"))
        assertEquals(listOf("show:7", "show:7:1", "movie:2"), sent.map { it.key })
        copy.words["movie:2"] = "Asked"
        copy.ask(CopyAsk("movie", "2", "Arrival"))
        assertEquals(3, sent.size)
    }

    @Test
    fun `only the kinds the friend shares are offered`() {
        val here = CopyingHere("auto", listOf("episode"))
        assertTrue(here.on && here.offers("show") && here.offers("episode"))
        assertFalse(here.offers("movie") || here.offers("album") || here.offers("artist"))
        assertFalse(CopyingHere("off", listOf("movie")).on)
    }

    @Test
    fun `it says what came of it`() {
        fun word(r: CopyOutcome) = CopyHome.said(r, "Arrival", "Alex's place").first
        assertEquals("Copying", word(CopyOutcome(started = 1)))
        assertEquals("Asked", word(CopyOutcome(asked = 1)))
        assertEquals("On your server", word(CopyOutcome(have = 1)))
        assertEquals(null, word(CopyOutcome(refused = 1)))
    }
}
