package net.ssync.player.pocket

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import net.ssync.player.PlayerApiClient
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class PocketMenuTest {
    private lateinit var server: MockWebServer
    private lateinit var menu: PocketMenu
    private val base get() = "http://127.0.0.1:${server.port}"
    @Volatile private var down = false

    private val answers = mapOf(
        "/api/player/playlists" to """{"success": true, "yours": [{"id": 3, "name": "Road trip", "track_count": 2}], "mirrored": []}""",
        "/api/player/music-channels" to """{"channels": [{"id": "g:house", "name": "House", "kind": "genre", "tracks": [[8, "Glue", "Bicep", 200, 12]]},
            {"id": "v:calm", "name": "Calm", "kind": "vibe", "tracks": [[7, "Weightless", "Marconi Union", 200, 14]]}]}""",
        "/api/player/music/listening" to """{"success": true, "recent": [{"album_id": 12, "title": "Isles", "artist": "Bicep"}], "heavy_rotation": [{"artist_id": 5, "name": "Bicep", "plays": 9}], "all_time_artists": []}""",
    )

    @Before
    fun setUp() {
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (down) return MockResponse().setResponseCode(503)
                    val body = answers.keys.firstOrNull { request.path.orEmpty().startsWith(it) }?.let(answers::get)
                    return if (body == null) MockResponse().setResponseCode(404) else MockResponse().setBody(body)
                }
            }
            start(java.net.InetAddress.getByName("127.0.0.1"), 0)
        }
        menu = PocketMenu(PlayerApiClient(base, OkHttpClient()), CoroutineScope(SupervisorJob() + Dispatchers.IO), File("nothing-here"))
    }

    @After
    fun tearDown() = server.shutdown()

    private fun rows(id: String) = runBlocking { menu.rows(id) }

    @Test
    fun `the long page of mixes is a few short lists here`() {
        val mixes = rows(PocketMenu.MIXES)
        assertEquals("Shuffle my library", mixes.first().title)
        assertTrue(mixes.first().plays)
        assertEquals(listOf("Jump back in", "Artist radio", "Moods", "Genres"), mixes.filter { !it.plays }.map { it.title })
        val moods = rows(mixes.first { it.title == "Moods" }.id)
        assertEquals(listOf("Calm"), moods.map { it.title })
        assertEquals("$base/api/library/v2/artwork/album/14?size=thumb", moods.first().art?.substringBefore("&"))
        val pick = runBlocking { menu.play(moods.first().id) }!!
        assertEquals(listOf(7), pick.songs.map { it.id })
        assertEquals("Marconi Union", pick.songs.first().artist)
    }

    @Test
    fun `music's own lists need no server, and each of them opens`() {
        down = true
        assertEquals(PocketMenu.MUSIC_ROWS, rows(PocketMenu.MUSIC))
        down = false
        assertEquals("Road trip", rows("playlists").first().title)
    }

    @Test
    fun `a server that's away says so, and the line asks again`() {
        down = true
        val row = rows("playlists").single()
        assertTrue(row.note)
        assertEquals("playlists", PocketMenu.again(row.id))
        try {
            runBlocking { menu.play("playlist:3") }
            fail("it played")
        } catch (_: IOException) {
        }
        down = false
        assertEquals("Road trip", rows("playlists").first().title)
    }

    @Test
    fun `nothing downloaded is a line, not an empty glass`() {
        assertTrue(rows(PocketMenu.DOWNLOADS).single().note)
    }
}
