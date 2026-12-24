package net.ssync.app.games

import kotlinx.coroutines.test.runTest
import net.ssync.player.GamesApiClient
import net.ssync.player.GamesResult
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** the game stopped because the server did: "Try again" counts before the server is back */
class StartAgainTest {
    private val server = MockWebServer()
    private val games by lazy { GamesApiClient(server.url("/").toString(), OkHttpClient()) }

    @Before fun setUp() = server.start()
    @After fun tearDown() = server.shutdown()

    private fun starting() = MockResponse().setResponseCode(503).setHeader("Retry-After", "2")
        .setBody("""{"success":false,"error":"SoulSync is starting"}""")

    @Test fun onePressIsEnough() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        server.enqueue(starting())
        server.enqueue(MockResponse().setBody("""{"session":{"id":"b","game_id":7}}"""))
        val r = startGame(games, 7, "android_tv", resume = true, again = true)
        assertEquals("b", (r as GamesResult.Ok).data.session.id)
    }

    @Test fun aStartCutShortByAProxyIsJoined() = runTest {
        server.enqueue(MockResponse().setResponseCode(504).setBody("<html>504 Gateway Time-out</html>"))
        server.enqueue(MockResponse().setBody("""{"session":{"id":"b","game_id":7}}"""))
        val r = startGame(games, 7, "android_tv", resume = true, again = false)
        assertEquals("b", (r as GamesResult.Ok).data.session.id)
    }

    @Test fun aFirstStartAndARefusalAreToldAtOnce() = runTest {
        server.enqueue(starting())
        assertEquals("SoulSync is starting", (startGame(games, 7, "android_tv", resume = true, again = false) as GamesResult.Failed).message)
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":"The game closed.","code":"host_failed"}"""))
        assertEquals("The game closed.", (startGame(games, 7, "android_tv", resume = true, again = true) as GamesResult.Failed).message)
        assertEquals(2, server.requestCount)
    }
}
