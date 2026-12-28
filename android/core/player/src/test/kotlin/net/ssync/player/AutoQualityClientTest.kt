package net.ssync.player

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** auto quality from the app: it says what its decoders can do and the
 *  speed it measured, and reads the server's pick or its 4k question */
class AutoQualityClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: PlayerApiClient
    private var t = 5_000_000L
    private val caps = DeviceCaps(maxHeight = 1080, decodeHeight = 1080, codecs = listOf("h264", "hevc"), hdr = false)

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        client = PlayerApiClient(baseUrl = server.url("/").toString().trimEnd('/'), pinnedAuthenticatedClient = OkHttpClient())
        Clock.now = { t }
        SpeedProbe.forget()
    }

    @After fun tearDown() {
        server.shutdown()
        SpeedProbe.forget()
    }

    @Test fun measuresOnceThenAsksWithItsAbilities() = runTest {
        server.enqueue(MockResponse().setBody("x".repeat(1024)))
        server.enqueue(MockResponse().setBody("""{"success":true,"url":"/api/player/stream/movie/6?part=12","auto":{"file_id":12,"item_id":6,"quality":"original","converts":false,"why":"plays as it is"}}"""))
        val res = client.fetchPlayableAuto("movie", "5", caps, cap = "720p") as MusicApiResult.Success
        val probe = server.takeRequest()
        assertTrue(probe.path!!.startsWith("/api/player/speedtest"))
        val ask = server.takeRequest().path!!
        assertTrue(ask, ask.startsWith("/api/player/playable/movie/5?q=auto&pick=1&max_h=1080&codecs=h264,hevc&hdr=0&dec_h=1080"))
        assertTrue(ask, ask.contains("&cap=720p"))
        assertTrue(res.data.url.endsWith("/api/player/stream/movie/6?part=12"))
        assertEquals(AutoPick("original", false, "12", "6"), res.data.auto)
        // the speed is remembered: the next ask doesn't measure again
        server.enqueue(MockResponse().setBody("""{"success":true,"url":"/x"}"""))
        client.fetchPlayableAuto("movie", "5", caps)
        assertTrue(server.takeRequest().path!!.startsWith("/api/player/playable/"))
    }

    @Test fun readsTheFourKQuestion() = runTest {
        SpeedProbe.remember(30_000)
        server.enqueue(MockResponse().setBody("""{"success":true,"needs_choice":{"message":"This is a 4K file","quality":"1080p","item_id":5,"options":["convert","get_copy"],"copy":{"library_id":2,"library":"Movies"},"never":false}}"""))
        val res = client.fetchPlayableAuto("movie", "5", caps, confirm4k = null) as MusicApiResult.Success
        val q = res.data.needsChoice!!
        assertEquals(listOf("convert", "get_copy"), q.options)
        assertEquals("Movies", q.copyLibrary)
        assertEquals(2, q.copyLibraryId)
        assertEquals(5, q.itemId)
        assertFalse(q.never)
        assertNull(res.data.auto)
        assertTrue(server.takeRequest().path!!.contains("&kbps=30000"))
    }

    @Test fun theAnswerGoesBack() = runTest {
        SpeedProbe.remember(30_000)
        server.enqueue(MockResponse().setBody("""{"success":true,"url":"/t","transcode":{"video":"h264"}}"""))
        val res = client.fetchPlayableAuto("movie", "5", caps, confirm4k = "convert") as MusicApiResult.Success
        assertTrue(res.data.needsTranscode)
        assertTrue(server.takeRequest().path!!.endsWith("&confirm4k=convert"))
    }

    @Test fun aStallGoesOutOnceWithTheNextBeat() {
        assertFalse(StallSignal.consume())
        StallSignal.stalled()
        assertTrue(StallSignal.consume())
        assertFalse(StallSignal.consume())
    }
}
