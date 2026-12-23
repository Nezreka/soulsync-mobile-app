package net.ssync.app.player

import kotlinx.coroutines.runBlocking
import net.ssync.player.LibSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** a sonic adventure: the way is shown first, in another length or through other songs, then played */
class AdventurePlannerTest {
    private val end = LibSong(id = 9, title = "ICU")
    private fun way(vararg ids: Int) =
        """{"success": true, "kind": "adventure", "tracks": [${ids.joinToString(",") { """{"track_id": $it, "title": "t$it", "artist": "a"}""" }}]}"""

    @Test
    fun nothingPlaysUntilTheWayWasSeen() = runBlocking {
        val s = FakeServer { if ("/adventure?" in it) 200 to way(1, 5, 6, 9) else null }
        val p = AdventurePlanner(s.api, 1, "Kyoto")
        p.go(end)
        assertEquals(listOf(1, 5, 6, 9), p.way.map { it.id })
        assertEquals("ICU", p.to?.title)
        assertTrue(s.queued.isEmpty())
        assertEquals("Sonic adventure to ICU: 4 songs", p.play(s.coordinator))
        assertEquals(listOf("1", "5", "6", "9"), s.queued)
    }

    @Test
    fun fromTheSongPlayingItPlaysOn() = runBlocking {
        val s = FakeServer { 200 to way(1, 5, 9) }
        s.coordinator.playAudio(ActivePlayable(itemType = "track", itemId = "1", title = "Kyoto", streamUrl = "https://box/api/player/stream/track/1"))
        val playing = s.coordinator.activeItem
        val p = AdventurePlanner(s.api, 1, "Kyoto")
        p.go(end)
        p.play(s.coordinator)
        assertTrue(playing === s.coordinator.activeItem)
        assertEquals(listOf("1", "5", "9"), s.queued)
    }

    @Test
    fun anotherWayGoesRoundTheSongsItShowed() = runBlocking {
        val s = FakeServer { if ("avoid=5,6" in it) 200 to way(1, 7, 8, 9) else 200 to way(1, 5, 6, 9) }
        val p = AdventurePlanner(s.api, 1, "Kyoto")
        p.go(end)
        p.anotherWay()
        assertEquals(listOf(1, 7, 8, 9), p.way.map { it.id })
        // and round those too the next time
        p.anotherWay()
        assertTrue(s.asked.last().endsWith("avoid=5,6,7,8"))
        // another length starts over
        p.go(end, 20)
        assertTrue(s.asked.last(), s.asked.last().endsWith("steps=20"))
        assertEquals(20, p.songs)
    }

    @Test
    fun aServerThatOnlyKnowsOneWaySaysSo() = runBlocking {
        val s = FakeServer { 200 to way(1, 5, 9) }
        val p = AdventurePlanner(s.api, 1, "Kyoto")
        p.go(end)
        p.anotherWay()
        assertEquals("No other way between these two", p.note)
        assertEquals(listOf(1, 5, 9), p.way.map { it.id })
    }

    @Test
    fun aRefusalKeepsTheSearchAndSaysWhy() = runBlocking {
        val s = FakeServer { 200 to """{"success": true, "kind": "none", "reason": "not_analysed", "tracks": []}""" }
        val p = AdventurePlanner(s.api, 1, "Kyoto")
        p.go(end)
        assertNull(p.to)
        assertTrue(p.note!!.startsWith("The sound analysis hasn't reached"))
        // a longer way that can't be had leaves the one on screen
        val gone = FakeServer { if ("steps=30" in it) null else 200 to way(1, 5, 9) }
        val q = AdventurePlanner(gone.api, 1, "Kyoto")
        q.go(end)
        q.go(end, 30)
        assertEquals(3, q.way.size)
        assertEquals(12, q.songs)
        assertEquals("Couldn't plan that journey", q.note)
    }

    @Test
    fun aTvKeepsItsFocusWhenThePageChanges() {
        // each half takes the focus of the half it replaces
        val ui = java.io.File("src/main/kotlin/net/ssync/app/player/SonicAdventureUi.kt").readText()
        for ((page, holder) in listOf("AdventurePicker(" to "fieldFocus", "AdventureWay(" to "playFocus")) {
            val body = ui.substringAfter("private fun $page").substringBefore("\n@")
            assertTrue(page, "if (LocalIsTv.current) LaunchedEffect(Unit) { runCatching { $holder.requestFocus() } }" in body)
            assertTrue(page, ".focusRequester($holder)" in body)
        }
    }
}
