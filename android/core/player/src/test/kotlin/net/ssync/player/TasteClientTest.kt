package net.ssync.player

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** what the recommendations aren't learned from */
class TasteClientTest {
    @Test
    fun theListTheAddAndTheWayBack() = runBlocking {
        MockWebServer().use { server ->
            val taste = TasteClient(server.url("/").toString(), OkHttpClient())
            server.enqueue(MockResponse().setBody("""{"success": true, "items": [{"id": 4, "kind": "mix", "key": "daily_mix_1", "name": "Daily Mix 1", "artist": null, "created_at": "x"}]}"""))
            assertEquals(listOf(LeftOut(4, TasteThing("mix", "Daily Mix 1", key = "daily_mix_1"))), taste.list().orNull())
            assertEquals("/api/discover/left-out", server.takeRequest().path)
            server.enqueue(MockResponse().setBody("""{"success": true, "id": 5, "plays": 12}"""))
            assertEquals(Reply.Ok(TasteClient.Kept(5, 12)), taste.keepOut(TasteThing("track", "Kyoto", artist = "Phoebe Bridgers")))
            assertEquals("""{"kind":"track","name":"Kyoto","artist":"Phoebe Bridgers"}""", server.takeRequest().body.readUtf8())
            server.enqueue(MockResponse().setBody("""{"success": true}"""))
            taste.letIn(5)
            assertEquals("DELETE /api/discover/left-out/5", server.takeRequest().let { "${it.method} ${it.path}" })
            server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error": "device_not_allowed"}"""))
            assertEquals(Reply.Refused(403, "device_not_allowed"), taste.list())
        }
    }

    @Test
    fun theSameThingWhateverItsNumber() {
        val song = TasteThing("track", "Kyoto", artist = "Phoebe Bridgers")
        assertTrue(song.isSame(TasteThing("track", " kyoto", artist = "PHOEBE BRIDGERS")))
        assertFalse(song.isSame(TasteThing("track", "Kyoto", artist = "Skrillex")))
        assertFalse(song.isSame(TasteThing("artist", "Kyoto")))
        // discover writes a mix's key with underscores, the player with dashes
        assertTrue(TasteThing("mix", "a", key = "daily-mix-1").isSame(TasteThing("mix", "b", key = "daily_mix_1")))
        assertFalse(TasteThing("playlist", "a", key = "1").isSame(TasteThing("playlist", "a", key = "2")))
    }
}
