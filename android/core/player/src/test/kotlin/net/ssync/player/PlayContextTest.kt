package net.ssync.player

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** a song says where it was started, so a playlist that doesn't count plays stays out of the
 *  history and off last.fm, and a mix left out of a taste out of that */
class PlayContextTest {
    @Test
    fun aPlaylistAMixOrNothing() {
        assertEquals("""{"type":"playlist","id":12}""", SongPlaysClient.contextOf(12, null).toString())
        assertEquals("""{"type":"mix","id":"daily-1"}""", SongPlaysClient.contextOf(null, "daily-1").toString())
        assertNull(SongPlaysClient.contextOf(null, null))
    }

    @Test
    fun theHeartbeatCarriesIt() = runTest {
        MockWebServer().use { server ->
            repeat(2) { server.enqueue(MockResponse().setBody("""{"success": true}""")) }
            val client = PlayerApiClient(baseUrl = server.url("/").toString().trimEnd('/'), pinnedAuthenticatedClient = OkHttpClient())
            client.sendPresence("track", "7", "Kyoto", playlistId = 12)
            assertTrue(server.takeRequest().body.readUtf8().contains(""""context":{"type":"playlist","id":12}"""))
            client.sendPresence("movie", "7", "Kyoto")
            assertFalse(server.takeRequest().body.readUtf8().contains(""""type":"""))
        }
    }
}
