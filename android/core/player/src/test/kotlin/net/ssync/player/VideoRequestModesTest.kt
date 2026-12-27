package net.ssync.player

import kotlinx.coroutines.test.runTest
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
}
