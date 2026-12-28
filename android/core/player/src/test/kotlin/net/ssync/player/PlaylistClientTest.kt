package net.ssync.player

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** making and changing a playlist, against this server's answers and an older one's */
class PlaylistClientTest {
    private lateinit var server: MockWebServer
    private lateinit var lists: PlaylistClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        lists = PlaylistClient(server.url("/").toString(), OkHttpClient())
    }

    @After
    fun tearDown() = server.shutdown()

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    private fun asked(): String = server.takeRequest().run { "$method $path ${body.readUtf8()}".trim() }

    @Test
    fun theOrderBySoundAndSongsThatFit() = runTest {
        answer("""{"success": true, "order": [2, 1, 3], "analysed": 3, "total": 3, "changed": true}""")
        assertEquals(SoundOrder(listOf(2, 1, 3), 3, 3), lists.soundOrder(7).orNull())
        assertEquals("GET /api/mirrored-playlists/7/flow-order", asked())
        answer(
            """{"tracks": [{"track_name": "Kyoto", "artist_name": "Phoebe Bridgers", "album_name": "Punisher", "image_url": null,
               "duration_ms": 185000, "in_library": true, "lib2_track_id": 9, "reason": "Sounds like Nobody"},
               {"track_name": "New", "artist_name": "Somebody", "in_library": false, "source": "deezer", "source_id": "4"}],
               "based_on": ["Mitski"], "from_listening": false, "more": true}""",
        )
        val fits = lists.fits(7, 1).orNull()
        assertEquals("GET /api/user-playlists/7/suggestions?page=1", asked())
        assertEquals(listOf(9, null), fits?.tracks?.map { it.trackId })
        assertEquals("Sounds like Nobody", fits?.tracks?.first()?.reason)
        assertEquals(true, fits?.more)
    }

    @Test
    fun aNewOneWithASongInIt() = runTest {
        answer("""{"success": true, "id": 12, "added": 1}""")
        assertEquals(12, lists.create("Late nights", listOf(SongRefPayload("Kyoto", "Phoebe Bridgers", lib2TrackId = 9))).orNull())
        assertEquals("""POST /api/user-playlists {"name":"Late nights","tracks":[{"title":"Kyoto","artist":"Phoebe Bridgers","lib2_track_id":9}]}""", asked())
        answer("""{"success": true, "id": 13}""")
        assertEquals(13, lists.create("Empty").orNull())
        assertEquals("""POST /api/user-playlists {"name":"Empty"}""", asked())
    }

    @Test
    fun everyChangeAsksItsOwnRoute() = runTest {
        repeat(6) { answer("""{"success": true, "undo": "tok", "added": 1}""") }
        lists.add(7, listOf(SongRefPayload("a", "b")))
        lists.rename(7, "New", about = null)
        lists.order(7, listOf(2, 1))
        assertEquals("tok", lists.takeOut(7, listOf(PlaylistPick(2, "k2"))).orNull())
        lists.undo("tok")
        lists.delete(7)
        assertEquals("""POST /api/user-playlists/7/tracks {"tracks":[{"title":"a","artist":"b"}]}""", asked())
        assertEquals("""PATCH /api/user-playlists/7 {"name":"New"}""", asked())
        assertEquals("""PUT /api/user-playlists/7/order {"order":[2,1]}""", asked())
        assertEquals("""POST /api/user-playlists/7/tracks/batch {"action":"remove","songs":[{"position":2,"key":"k2"}]}""", asked())
        assertEquals("""POST /api/user-playlists/undo {"undo":"tok"}""", asked())
        assertEquals("DELETE /api/user-playlists/7", asked())
    }

    @Test
    fun aNoSaysWhy() = runTest {
        answer("""{"error": "The playlist changed, reload it and try again"}""", 400)
        assertEquals(Reply.Refused(400, "The playlist changed, reload it and try again"), lists.order(7, listOf(1)))
        answer("""{"success": true, "undo": null}""")
        assertNull(lists.takeOut(7, listOf(PlaylistPick(1, "gone"))).orNull())
    }
}
