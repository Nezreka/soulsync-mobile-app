package net.ssync.app.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonPrimitive
import net.ssync.player.DiscoverPlaylistSummary
import net.ssync.player.MusicPlaylist
import net.ssync.player.PlaylistDetail
import net.ssync.player.SourceProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** the playlists page: what stands where, what a card says, and what its menu does */
class PlaylistsHubTest {
    private fun list(id: Int, kind: String = "yours", pinned: Boolean? = false, at: String? = null, smart: Boolean = false, liked: Boolean = false, position: Int? = null) =
        MusicPlaylist(id = JsonPrimitive(id), name = "p$id", kind = kind, liked = liked, pinned = pinned, position = position, updatedAt = at, smart = smart, trackCount = 24)
    private fun mix(key: String, section: String, label: String) = DiscoverPlaylistSummary(key = key, title = key, section = section, sectionLabel = label)
    private fun ids(l: List<MusicPlaylist>) = l.map { it.idString }

    @Test
    fun smartOnesStandWithYoursAndPinsLead() {
        val s = PlaylistShelves(
            listOf(list(1, liked = true, at = "2026-01"), list(2, at = "2026-05"), list(3, "mirrored", at = "2026-09"), list(4, "mirrored", smart = true, at = "2026-07"), list(5, "mirrored", pinned = true)),
            emptyList(),
        )
        assertEquals(listOf("1", "4", "2"), ids(s.yours))
        assertEquals(listOf("5", "3"), ids(s.mirrored))
        assertEquals(listOf("1", "5", "3", "4"), ids(s.shortcuts))
        assertEquals(listOf("Yours (3)", "Mirrored (2)"), s.kinds.drop(1).map { it.second })
    }

    @Test
    fun backFromAPlaylistThePageIsWhereItWas() {
        PlaylistsLeft.place = PlaylistsPlace("mirrored", "mirrored-pl-rail|7", page = 3 to 40, grid = 0 to 0, row = 2 to 15)
        val spots = PlaylistSpots(PlaylistsLeft.take())
        assertEquals("mirrored", spots.back?.kind)
        assertEquals(3, spots.page.firstVisibleItemIndex)
        assertEquals(2, spots.row("mirrored-pl-rail").firstVisibleItemIndex)
        assertEquals(0, spots.row("your-pl-rail").firstVisibleItemIndex)
        // once: the page opened later starts at its top
        assertNull(PlaylistsLeft.take())

        spots.leave("all", "your-pl-rail|2")
        val next = PlaylistsLeft.take()!!
        assertEquals(listOf("all", "your-pl-rail", 3 to 40, 0 to 0), listOf(next.kind, next.rowId, next.page, next.row))
    }

    @Test
    fun theServersShelvesKeepTheirNamesAndOrder() {
        val s = PlaylistShelves(
            listOf(list(3, "mirrored")),
            listOf(mix("lb", "listenbrainz", "ListenBrainz"), mix("flow", "made", "Made for you"), mix("fresh-tape", "fresh", "Fresh music"), mix("daily-1", "made", "Made for you")),
        )
        assertEquals(listOf("Made for you", "Fresh music"), s.first.map { it.label })
        assertEquals(listOf("ListenBrainz"), s.last.map { it.label })
        assertEquals(listOf("All", "Made for you (2)", "Fresh music (1)", "Mirrored (1)", "ListenBrainz (1)"), s.kinds.map { it.second })
        assertEquals(listOf("flow", "daily-1"), s.shelf("disc:Made for you")!!.playlists.map { it.key })
        assertEquals("flow", PlaylistHeroPick.of(s)?.mix?.key)
        // an older server names no shelves
        assertEquals("Made for you", PlaylistShelves(emptyList(), listOf(mix("a", "", ""))).first.single().label)
    }

    @Test
    fun aCardSaysWhatItIsAndWhatsWrong() {
        assertEquals("Smart · 24 tracks", PlaylistCardText.under(list(4, "mirrored", smart = true)))
        assertEquals("Pinned · 24 tracks", PlaylistCardText.under(list(4, pinned = true)))
        assertEquals("24 tracks", PlaylistCardText.under(list(4, pinned = null)))
        assertEquals("Deleted on YouTube", PlaylistCardText.under(list(4, "mirrored").copy(sourceProblem = SourceProblem("gone", "Deleted on YouTube", "x"))))
    }

    @Test
    fun thePageSaysWhoseItIs() {
        val p = PlaylistDetail(id = 1, name = "x", kind = "mirrored")
        assertEquals("Mirrored from YouTube Music", PlaylistText.kind(p.copy(source = "youtube_music")))
        assertEquals("Mirrored from Spotify", PlaylistText.kind(p.copy(source = "spotify_public")))
        assertEquals("Smart playlist", PlaylistText.kind(p.copy(source = "soulsync_smart", smart = true)))
        assertEquals("Shared by Ann", PlaylistText.kind(p.copy(kind = "yours", sharedBy = "Ann")))
        assertNull(PlaylistText.kind(p))
    }

    private class Shelf(s: FakeServer, start: List<MusicPlaylist>) {
        var lists = start
        val said = mutableListOf<String>()
        val actions = PlaylistShelfActions(s.api, CoroutineScope(Dispatchers.Unconfined), { said += it }, { lists }, { lists = it })
        fun rows(id: String) = lists.let { l -> net.ssync.player.PlaylistOrder.shown(l).let { shown -> actions.rows(l.first { it.idString == id }, shown) } }
        fun press(id: String, label: String) = rows(id).first { it.label == label }.onClick()
        /** the calls run on okhttp's side of a dispatcher */
        fun until(what: () -> Boolean) {
            val end = System.currentTimeMillis() + 5_000
            while (!what() && System.currentTimeMillis() < end) Thread.sleep(10)
            assertTrue(what())
        }
    }

    @Test
    fun theMenuOffersOnlyWhatCanBeDone() {
        val shelf = Shelf(FakeServer { null }, listOf(list(1, liked = true), list(2), list(3), list(4, pinned = true, position = 0)))
        assertEquals(emptyList<String>(), shelf.rows("1").map { it.label })
        assertEquals(listOf("Pin to the top", "Move later"), shelf.rows("2").map { it.label })
        assertEquals(listOf("Pin to the top", "Move earlier"), shelf.rows("3").map { it.label })
        assertEquals(listOf("Unpin"), shelf.rows("4").map { it.label })
        // an older server knows no pins
        assertEquals(emptyList<String>(), Shelf(FakeServer { null }, listOf(list(2, pinned = null), list(3, pinned = null))).rows("2").map { it.label })
    }

    @Test
    fun pinningKeepsWhatTheServerSays() {
        val s = FakeServer { if (it.endsWith("/pin")) 200 to """{"success": true, "pinned": true, "position": 6}""" else null }
        val shelf = Shelf(s, listOf(list(2), list(3)))
        shelf.press("3", "Pin to the top")
        shelf.until { shelf.said.isNotEmpty() }
        assertEquals("p3 is pinned to the top", shelf.said.single())
        assertEquals(6, shelf.lists[1].position)
        assertEquals(true, shelf.lists[1].pinned)
    }

    @Test
    fun aMoveThatIsntSavedIsTakenBack() {
        val shelf = Shelf(FakeServer { 500 to "{}" }, listOf(list(2), list(3)))
        val before = shelf.lists
        shelf.press("2", "Move later")
        shelf.until { shelf.said.isNotEmpty() }
        assertEquals("Couldn't save that order. Try again.", shelf.said.single())
        assertEquals(before, shelf.lists)
        val ok = Shelf(FakeServer { 200 to """{"success": true}""" }, listOf(list(2), list(3)))
        ok.press("2", "Move later")
        assertEquals(listOf("3", "2"), ids(net.ssync.player.PlaylistOrder.shown(ok.lists)))
        ok.press("2", "Back to the usual order")
        ok.until { ok.lists.all { it.position == null } }
    }
}
