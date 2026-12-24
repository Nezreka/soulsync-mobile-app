package net.ssync.app.games

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import net.ssync.player.GameStart
import net.ssync.player.GamesApiClient
import net.ssync.player.GamesResult
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** the game stopped because the server did: "Try again" counts before the server is back */
@OptIn(ExperimentalCoroutinesApi::class)
class StartAgainTest {
    private val server = MockWebServer()
    // no retry of its own: the tests count. and one address, "localhost" can be two
    private val games by lazy { GamesApiClient("http://127.0.0.1:${server.port}/", OkHttpClient.Builder().retryOnConnectionFailure(false).build()) }
    private val asked = CopyOnWriteArrayList<String>()

    @Before fun setUp() = server.start()
    @After fun tearDown() = server.shutdown()

    private val gone = MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
    private val up = MockResponse().setBody("""{"status":"ready"}""")
    private val starting = MockResponse().setBody("""{"status":"starting"}""")
    private val started = MockResponse().setBody("""{"session":{"id":"b","game_id":7}}""")
    private fun proxy(code: Int) = MockResponse().setResponseCode(code).setBody("<html>$code</html>")

    /** what the server says when it's asked how it is, and to the start: one after the other, the last from then on */
    private fun answers(state: List<MockResponse>, start: List<MockResponse>) {
        val next = { all: List<MockResponse>, what: String -> all[minOf(count(what), all.size) - 1] }
        asked.clear()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val what = request.path.orEmpty().substringAfterLast('/')
                asked += what
                return when (what) {
                    "startup-status" -> next(state, what)
                    "start" -> next(start, what)
                    else -> MockResponse().setBody("{}")
                }
            }
        }
    }
    private fun count(what: String) = asked.count { it == what }

    /** [eachAsk], [eachStart]: what one takes, in ms of the test's own time */
    private suspend fun TestScope.start(again: Boolean, eachAsk: Int = 0, eachStart: Int = 0, onAway: (Boolean) -> Unit = {}): GamesResult<GameStart> =
        startGame(
            games, 7, "android_tv", resume = true, again = again,
            now = { currentTime + count("startup-status") * eachAsk + count("start") * eachStart }, onAway = onAway,
        )

    private fun GamesResult<GameStart>.id() = (this as GamesResult.Ok).data.session.id
    private fun GamesResult<GameStart>.words() = (this as GamesResult.Failed).message

    @Test fun onePressIsEnough() = runTest {
        answers(listOf(gone, proxy(502), starting, up), listOf(started))
        val away = mutableListOf<Boolean>()
        assertEquals("b", start(again = true) { away += it }.id())
        assertEquals(listOf(true, true, true, false), away)
        assertEquals(1, count("start"))
    }

    /** a tv's sign in doesn't reach every page: an answer is an answer */
    @Test fun aServerThatWontSayHowItIsIsUp() = runTest {
        for (code in listOf(403, 404)) {
            answers(listOf(MockResponse().setResponseCode(code).setBody("""{"error":"device_not_allowed"}""")), listOf(started))
            assertEquals("b", start(again = true).id())
        }
    }

    /** one that's off answers nothing: thirty tries were six minutes of "Still on it" */
    @Test fun aMinuteAfterThePressItSaysSo() = runTest {
        answers(listOf(gone), listOf(started))
        assertEquals("Can't reach SoulSync.", start(again = true, eachAsk = 5_000).words())
        assertTrue("${count("startup-status")} asks", count("startup-status") in 8..10)
        answers(listOf(starting), listOf(started))
        assertEquals("SoulSync is still starting.", start(again = true).words())
        assertEquals(0, count("start"))
    }

    /** a PS3 game takes three minutes, and nginx waits one */
    @Test fun aStartCutShortByAProxyIsJoined() = runTest {
        for (again in listOf(true, false)) {
            answers(listOf(up), listOf(proxy(504), proxy(504), started))
            assertEquals("b", start(again, eachStart = 60_000).id())
            assertEquals(3, count("start"))
        }
        answers(listOf(up), listOf(proxy(504)))
        assertEquals("The game takes too long to start.", start(again = false, eachStart = 60_000).words())
        assertTrue("${count("start")} tries", count("start") in 9..11)
    }

    @Test fun aFirstStartAndARefusalAreToldAtOnce() = runTest {
        val no = MockResponse().setResponseCode(503).setBody("""{"error":"The game closed.","code":"host_failed"}""")
        answers(listOf(up), listOf(no))
        assertEquals("The game closed.", start(again = true).words())
        for ((answer, words) in listOf(
            gone to "Can't reach SoulSync.",
            proxy(502) to "Can't reach SoulSync.",
            MockResponse().setResponseCode(503).setBody("""{"error":"SoulSync is starting"}""") to "SoulSync is starting",
        )) {
            answers(listOf(gone), listOf(answer))
            assertEquals(words, start(again = false).words())
            assertEquals(1, asked.size)
        }
    }

    /** backing out while it starts puts it away, unless it was running before: that's somebody's on another screen */
    @Test fun backingOutLeavesAGameThatWasRunning() = runBlocking {
        for (from in listOf("cold_boot", "running")) {
            val answer = CompletableDeferred<Unit>()
            val parked = CompletableDeferred<String>()
            val asking = CompletableDeferred<Unit>()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (request.path.orEmpty().endsWith("/park")) parked.complete(request.body.readUtf8())
                    if (!request.path.orEmpty().endsWith("/start")) return MockResponse().setBody("{}")
                    asking.complete(Unit)
                    runBlocking { answer.await() }
                    return MockResponse().setBody("""{"session":{"id":"b","game_id":7},"resumed_from":"$from"}""")
                }
            }
            val start = launch { startGame(games, 7, "android_tv", resume = true, again = false) }
            asking.await()
            val out = launch { start.cancelAndJoin() }
            answer.complete(Unit)
            out.join()
            val put = withTimeoutOrNull(if (from == "running") 700 else 5_000) { parked.await() }
            // the server keeps it if you, or somebody else, pressed Play again meanwhile
            if (from == "running") assertNull(put) else assertEquals("""{"left_early":true}""", put)
        }
    }
}
