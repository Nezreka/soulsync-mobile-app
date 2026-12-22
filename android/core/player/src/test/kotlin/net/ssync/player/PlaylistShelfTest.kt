package net.ssync.player

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** pinned playlists and the person's own order of the rest */
class PlaylistShelfTest {
    private fun list(id: Int, pinned: Boolean? = false, position: Int? = null, liked: Boolean = false) =
        MusicPlaylist(id = JsonPrimitive(id), name = "p$id", liked = liked, pinned = pinned, position = position)
    private fun shown(vararg all: MusicPlaylist) = PlaylistOrder.shown(all.toList()).map { it.idString }

    @Test
    fun likedSongsLeadsThenThePinnedOnesInTheirOrder() {
        assertEquals(
            listOf("1", "4", "3", "2", "5"),
            shown(list(2), list(3, pinned = true, position = 1), list(5), list(1, liked = true), list(4, pinned = true, position = 0)),
        )
    }

    @Test
    fun oneNeverPlacedComesBeforeTheOnesYouOrdered() {
        assertEquals(listOf("9", "3", "2"), shown(list(2, position = 1), list(9), list(3, position = 0)))
        // pinned places are no order of the rest: those stay as they come
        assertFalse(PlaylistOrder.isArranged(listOf(list(1), list(2, pinned = true, position = 0))))
        assertEquals(listOf("2", "1", "3"), shown(list(1), list(2, pinned = true, position = 0), list(3)))
    }

    @Test
    fun anOlderServersListStaysAsItCame() {
        assertEquals(listOf("5", "2", "7"), shown(list(5, pinned = null), list(2, pinned = null), list(7, pinned = null)))
    }

    @Test
    fun aMoveStaysWithinItsOwnGroup() {
        val all = PlaylistOrder.shown(listOf(list(1, liked = true), list(2, pinned = true, position = 0), list(3, pinned = true, position = 1), list(4), list(5)))
        assertEquals(listOf(3, 2), PlaylistOrder.moved(all, "2", 1))
        assertEquals(listOf(5, 4), PlaylistOrder.moved(all, "5", -1))
        // at the edge of the group, though the list goes on
        assertNull(PlaylistOrder.moved(all, "3", 1))
        assertNull(PlaylistOrder.moved(all, "4", -1))
        assertNull(PlaylistOrder.moved(all, "1", 1))
        val after = PlaylistOrder.placed(all, listOf(5, 4))
        assertEquals(listOf("1", "2", "3", "5", "4"), PlaylistOrder.shown(after).map { it.idString })
        val back = PlaylistOrder.unplaced(after, listOf(2, 3, 4, 5))
        assertFalse(PlaylistOrder.isArranged(back))
        assertEquals(1, back.first { it.idString == "3" }.position)
    }

    @Test
    fun theServerIsToldAndItsAnswerKept() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"success": true, "pinned": true, "position": 3}"""))
            server.enqueue(MockResponse().setBody("""{"success": true, "placed": 2}"""))
            server.enqueue(MockResponse().setBody("""{"success": true}"""))
            server.enqueue(MockResponse().setResponseCode(404).setBody("<html>"))
            val shelf = PlaylistShelfClient(server.url("/").toString(), OkHttpClient())
            assertEquals(Reply.Ok(PlaylistShelfClient.Place(true, 3)), shelf.pin(12, true))
            server.takeRequest().let {
                assertEquals("POST /api/player/playlists/12/pin", "${it.method} ${it.path}")
                assertEquals("""{"pinned":true}""", it.body.readUtf8())
            }
            shelf.order(listOf(4, 2))
            server.takeRequest().let {
                assertEquals("PUT /api/player/playlists/order", "${it.method} ${it.path}")
                assertEquals("""{"ids":[4,2]}""", it.body.readUtf8())
            }
            shelf.reset(listOf(4))
            assertEquals("DELETE", server.takeRequest().method)
            assertEquals(Reply.Refused(404), shelf.pin(12, true))
        }
    }

    @Test
    fun theRowsOfBothServersAreRead() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"success": true, "yours": [{"id": 1, "name": "Liked", "liked": true, "pinned": false, "position": null}],
                "mirrored": [{"id": 2, "name": "Rules", "kind": "mirrored", "smart": true, "pinned": true, "position": 0, "shared_by": null,
                "source_problem": {"kind": "gone", "text": "Deleted on YouTube", "detail": "Its songs stay here.", "since": "x"}}]}"""))
            server.enqueue(MockResponse().setBody("""{"yours": [{"id": 1, "name": "Mine"}], "mirrored": []}"""))
            val api = PlayerApiClient(server.url("/").toString(), OkHttpClient())
            val rows = (api.fetchPlaylists() as MusicApiResult.Success).data
            assertEquals("Deleted on YouTube", rows[1].sourceProblem?.text)
            assertTrue(rows[1].smart && rows[1].pinned == true && rows[1].position == 0)
            val older = (api.fetchPlaylists() as MusicApiResult.Success).data.single()
            assertNull(older.pinned)
            assertNull(older.sourceProblem)
        }
    }
}
