package net.ssync.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Timeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** the sound between two songs is there in time, for the right two, and never holds the others up */
@OptIn(ExperimentalCoroutinesApi::class)
class SongMixerTest {
    private val ready = """{"success":true,"ready":true,"kind":"beat","why":"","id":"k1","url":"/api/player/stream/blend/k1","rate":44100,
        "seconds":20.0,"out_s":180.5,"lead_s":2.0,"over_s":7.5,"own_s":12.0,"in_s":24.25,"beats":16,"tempo":1.02}"""

    /** a server that answers what it's told, in turn; the last answer stays */
    private class Server(vararg said: Pair<Int, String>) : Call.Factory {
        val answers = ArrayDeque(said.toList())
        val asked = ArrayList<String>()

        override fun newCall(request: Request): Call = object : Call {
            override fun execute(): Response {
                val url = request.url.toString()
                asked += url
                val (code, body) = when {
                    "/stream/blend/" in url -> 200 to "flac"
                    answers.size > 1 -> answers.removeFirst()
                    else -> answers.first()
                }
                return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("")
                    .body(body.toResponseBody("application/json".toMediaType())).build()
            }

            override fun request() = request
            override fun enqueue(responseCallback: Callback) = error("not here")
            override fun cancel() = Unit
            override fun isExecuted() = true
            override fun isCanceled() = false
            override fun timeout(): Timeout = Timeout.NONE
            override fun clone(): Call = this
        }
    }

    private val one = MixPair("r1", "r2", 11, 22, "http://home:8008")
    private val desk = MixDesk().apply { rate = 44_100 }
    private var again = 0

    private val here = SongMix(MixTimes(1.0, 2.5, 4.0, 2.0, 6.0, 8.5, false), 44_100, ShortArray(17 * 44_100))
    private val faded = ArrayList<String>()

    private fun TestScope.mixer(server: Server, sound: MixDecoder.Sound? = MixDecoder.Sound(44_100, 2, ShortArray(44_100 * 40))) = SongMixer(
        desk, backgroundScope, { MusicNextClient(it, server) }, { "http://paired:8008" }, { again++ }, { sound }, StandardTestDispatcher(testScheduler),
        plain = { pair, seconds, rate -> here.also { faded += "${pair.from}>${pair.to} $seconds s at $rate" } },
    )

    /** the calls go to the io threads: wait for them for real */
    private fun TestScope.until(what: () -> Boolean) {
        repeat(400) {
            testScheduler.runCurrent()
            if (what()) return
            Thread.sleep(5)
            advanceTimeBy(100)
        }
        error("it never came")
    }

    private fun SongMixer.look(pair: MixPair? = one, now: String = "r1", next: String? = "r2", left: Long = 60_000, mode: AutoMix = AutoMix.DJ, fade: Int = 0) =
        watch(now, next, pair, mode, 12, left, fade)

    @Test fun `it asks while there's time, again while it's being made, and has it then`() = runTest {
        val server = Server(200 to """{"success":true,"ready":false}""", 200 to """{"success":true,"ready":false}""", 200 to ready)
        val m = mixer(server)
        assertFalse(m.look(left = 100_000))
        testScheduler.runCurrent()
        assertEquals("far too early", 0, server.asked.size)
        assertFalse(m.look())
        until { desk.ready != null }
        assertTrue("the two go over by themselves now", m.look(left = 40_000))
        assertEquals("http://home:8008/api/player/music/blend/11/22?mode=dj&longest=12", server.asked[0])
        assertEquals(4, server.asked.size)
        val times = desk.ready!!.times
        assertEquals(180.5, times.outS, 0.0)
        assertEquals(24.25, times.inS, 0.0)
        assertTrue(times.onBeat)
        assertEquals(20 * 44_100, desk.ready!!.frames)
    }

    @Test fun `the piece is as loud as the two songs around it`() = runTest {
        val server = Server(200 to ready)
        val m = mixer(server)
        m.look(one.copy(fromDb = -7.5f, toDb = -3f))
        until { desk.ready != null }
        assertTrue(server.asked[0].endsWith("&longest=12&from_db=-7.5&to_db=-3.0"))
        // turned up in the settings: another piece
        assertFalse(m.look(one.copy(fromDb = -5.5f, toDb = -1f)))
        assertNull(desk.ready)
        until { desk.ready != null }
        // more than the server can: no piece, and nobody asks for one
        val before = server.asked.size
        assertFalse(m.look(one.copy(fromDb = 14f)))
        testScheduler.runCurrent()
        Thread.sleep(20)
        assertEquals(before, server.asked.size)
    }

    @Test fun `another song comes next after all`() = runTest {
        val server = Server(200 to ready)
        val m = mixer(server)
        m.look()
        until { desk.ready != null }
        val other = MixPair("r1", "r9", 11, 99, "http://home:8008")
        assertFalse(m.look(other, next = "r9"))
        assertNull(desk.ready)
        until { desk.ready != null }
        assertTrue(server.asked.any { "/11/99?" in it })
        assertEquals("the first song wasn't touched", 0, again)
        // and none may go over any more
        assertFalse(m.look(null, next = "r9"))
        assertNull(desk.ready)
    }

    @Test fun `the queue changes while they go over`() = runTest {
        val m = mixer(Server(200 to ready))
        m.look()
        until { desk.ready != null }
        desk.playing = desk.ready
        assertTrue(m.look(left = 9_000))
        // still in the first song, and the second isn't next any more: the first plays on
        assertFalse(m.look(null, next = "r7", left = 8_500))
        assertEquals(1, again)
        assertNull(desk.ready)
        // it had turned: what comes after the second song doesn't matter
        desk.playing = null
        m.look()
        until { desk.ready != null }
        desk.playing = desk.ready
        assertTrue(m.look(MixPair("r2", "r3", 22, 33, null), now = "r2", next = "r3", left = 200_000))
        assertEquals(1, again)
    }

    @Test fun `missed, refused or nothing to put between them, the old fade is free to go`() = runTest {
        val m = mixer(Server(200 to ready))
        m.look()
        until { desk.ready != null }
        desk.missed = desk.ready
        assertFalse(m.look(left = 4_000))

        for (no in listOf(404 to "{}", 403 to """{"error":"x"}""", 200 to """{"success":true,"ready":true,"kind":"none","why":"short"}""")) {
            val server = Server(no)
            val n = mixer(server)
            n.look()
            until { server.asked.isNotEmpty() }
            advanceTimeBy(20_000)
            assertFalse(n.look(left = 30_000))
            assertEquals("asked once, that's an answer", 1, server.asked.size)
        }
    }

    @Test fun `off, or too close to the end, nobody is asked`() = runTest {
        val server = Server(200 to ready)
        val m = mixer(server)
        assertFalse(m.look(mode = AutoMix.OFF))
        assertFalse(m.look(left = 3_000))
        testScheduler.runCurrent()
        assertEquals(0, server.asked.size)
    }

    @Test fun `the ordinary fade is made here, and no server is asked`() = runTest {
        val server = Server(200 to ready)
        val m = mixer(server)
        assertFalse(m.look(mode = AutoMix.OFF, fade = 4, left = 100_000))
        assertFalse(m.look(mode = AutoMix.OFF, fade = 4))
        testScheduler.runCurrent()
        assertTrue("the old one isn't wanted any more", m.look(mode = AutoMix.OFF, fade = 4, left = 30_000))
        assertEquals(here, desk.ready)
        // another length in the settings: made again
        assertFalse(m.look(mode = AutoMix.OFF, fade = 8, left = 29_000))
        testScheduler.runCurrent()
        assertEquals(listOf("r1>r2 4 s at 44100", "r1>r2 8 s at 44100"), faded)
        assertEquals(0, server.asked.size)
        // and none at all
        assertFalse(m.look(mode = AutoMix.OFF, fade = 0, left = 28_000))
        assertNull(desk.ready)
    }

    @Test fun `it steps in when the server has nothing better`() = runTest {
        val m = mixer(Server(200 to """{"success":true,"ready":true,"kind":"none","why":"short"}"""))
        m.look(fade = 4)
        until { desk.ready != null }
        assertEquals(here, desk.ready)
        // songs the server doesn't know: it isn't asked for them
        val server = Server(200 to ready)
        val n = mixer(server)
        desk.ready = null
        n.look(one.copy(fromId = MixPair.NOBODYS, toId = MixPair.NOBODYS), fade = 4)
        testScheduler.runCurrent()
        assertEquals(here, desk.ready)
        assertEquals(0, server.asked.size)
    }

    @Test fun `it's made to fit what the output plays at`() = runTest {
        desk.rate = 48_000
        val m = mixer(Server(200 to ready), MixDecoder.Sound(44_100, 2, ShortArray(44_100 * 2 * 20) { (it % 97).toShort() }))
        m.look()
        until { desk.ready != null }
        assertEquals(48_000, desk.ready!!.rate)
        assertEquals(20 * 48_000, desk.ready!!.frames)
    }

    @Test fun `only this server's own songs have one between them`() {
        val a = "http://home:8008/api/player/stream/track/5"
        fun pair(url: String?, id: String = "5", next: String? = "http://home:8008/api/player/stream/track/6", nextId: String = "6") =
            CrossfadeRules.pair("a", id, url, "b", nextId, next)
        assertEquals(MixPair("a", "b", 5, 6, "http://home:8008"), pair(a))
        // one of them was downloaded: the other says which server
        assertEquals("http://home:8008", pair("file:///data/5.flac")!!.base)
        assertNull(pair("file:///data/5.flac", next = "file:///data/6.flac")!!.base)
        assertNull("the same song again", pair(a, nextId = "5"))
        assertNull("nobody has it", pair(a, id = "missing:x"))
        assertNotNull(pair(a, next = a))
    }

    @Test fun `a word the app doesn't know is off`() {
        assertEquals(AutoMix.OFF, AutoMix.read(null))
        assertEquals(AutoMix.OFF, AutoMix.read("party"))
        assertEquals(AutoMix.DJ, AutoMix.read("dj"))
        assertEquals(AutoMix.SMART, AutoMix.read("smart_fades"))
    }
}
