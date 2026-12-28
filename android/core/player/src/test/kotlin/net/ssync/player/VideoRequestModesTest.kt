package net.ssync.player

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

/** the Request button of an anime show goes by the profile's anime setting, not tv's (soulsync #3018) */
class VideoRequestModesTest {
    private suspend fun ask(answer: String, showTmdbId: Int?): Pair<VideoRequestModes, String?> {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(answer))
        server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
        try {
            val api = PlayerApiClient("http://127.0.0.1:${server.port}", OkHttpClient())
            val r = api.fetchVideoRequestOptions(showTmdbId) as MusicApiResult.Success
            return r.data to server.takeRequest().path
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun aShowIsAskedAboutByItsId() = runTest {
        val (modes, path) = ask(
            """{"success":true,"modes":{"movie":"ask","show":"none","anime":"download","youtube":"none"},"kind":"show","anime":true,"mode":"download"}""",
            1396,
        )
        assertEquals("/api/video/requests/options?kind=show&tmdb_id=1396", path)
        assertEquals(VideoRequestModes(movie = "ask", show = "download", youtube = "none"), modes)
    }

    @Test
    fun withoutAShowTheKindsAnswerAsBefore() = runTest {
        for (id in listOf(null, 0)) {
            val (modes, path) = ask("""{"success":true,"modes":{"movie":"download","show":"ask","youtube":"ask"}}""", id)
            assertEquals("/api/video/requests/options", path)
            assertEquals(VideoRequestModes(movie = "download", show = "ask", youtube = "ask"), modes)
        }
    }

    @Test
    fun aServerThatCanLeaveNewEpisodesOutSaysSo() = runTest {
        val (modes, _) = ask("""{"success":true,"modes":{"movie":"ask","show":"ask"},"follow":true}""", null)
        assertEquals(true, modes.follow)
    }

    private suspend fun sent(ask: suspend (PlayerApiClient) -> Unit): JsonObject {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
        try {
            ask(PlayerApiClient("http://127.0.0.1:${server.port}", OkHttpClient()))
            return Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        } finally {
            server.shutdown()
        }
    }

    /** just the first season, and nothing after it (soulsync #3082) */
    @Test
    fun theSeasonsAndTheNewEpisodesGoWithTheAsk() = runTest {
        val body = sent { it.requestVideoTitle("show", 1396, "A Show", seasons = ShowSeasons.FIRST, follow = false) }
        assertEquals("first_season", body["monitor"]?.jsonPrimitive?.content)
        assertEquals("false", body["follow"]?.jsonPrimitive?.content)
        assertEquals(false, ShowSeasons.FIRST.withNewEpisodes)
        assertEquals(true, ShowSeasons.ALL.withNewEpisodes)
    }

    @Test
    fun anythingElseLeavesBothToTheServer() = runTest {
        val body = sent { it.requestVideoTitle("movie", 603, "A Movie") }
        assertEquals(null, body["monitor"]?.jsonPrimitive?.contentOrNull)
        assertEquals(null, body["follow"]?.jsonPrimitive?.contentOrNull)
    }
}
