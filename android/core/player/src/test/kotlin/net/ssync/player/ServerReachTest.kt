package net.ssync.player

import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** a queue made at home, once the wifi is gone */
class ServerReachTest {
    private lateinit var street: MockWebServer
    private lateinit var home: String
    private val searched = AtomicInteger()
    private var found: String? = null
    private lateinit var reach: ServerReach
    private lateinit var client: OkHttpClient

    /** answers with the path it was asked */
    private fun server() = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody("${request.method} ${request.path}")
        }
        start(InetAddress.getByName("127.0.0.1"), 0)
    }

    private fun MockWebServer.base() = "http://127.0.0.1:$port"

    @Before
    fun setUp() {
        street = server()
        // a port nobody listens on
        home = "http://127.0.0.1:${ServerSocket(0).use { it.localPort }}"
        found = street.base()
        reach = ServerReach({ listOf(home, street.base()) }) { searched.incrementAndGet(); found }
        client = OkHttpClient.Builder().addInterceptor(reach).build()
    }

    @After
    fun tearDown() = street.shutdown()

    private fun get(url: String): String = client.newCall(Request.Builder().url(url).build()).execute().use { it.body!!.string() }

    @Test
    fun theNextSongComesFromWhereTheServerIsNow() {
        assertEquals("GET /api/player/stream/track/8?kbps=256", get("$home/api/player/stream/track/8?kbps=256"))
        // and the ones after it don't look again
        repeat(3) { get("$home/api/player/stream/track/$it") }
        assertEquals(1, searched.get())
        assertEquals(4, street.requestCount)
    }

    @Test
    fun songsThatFailTogetherLookOnce() {
        val pool = Executors.newFixedThreadPool(6)
        val answers = (1..6).map { n -> pool.submit<String> { get("$home/s/$n") } }.map { it.get() }
        pool.shutdown()
        assertEquals((1..6).map { "GET /s/$it" }, answers)
        assertEquals(1, searched.get())
    }

    @Test
    fun backHomeItAsksThereAgain() {
        get("$home/a")
        val again = MockWebServer().apply {
            enqueue(MockResponse().setBody("home"))
            start(InetAddress.getByName("127.0.0.1"), home.substringAfterLast(':').toInt())
        }
        assertEquals("GET /b", get("$home/b"))
        reach.moved()
        assertEquals("home", get("$home/c"))
        again.shutdown()
    }

    @Test
    fun whereItWasFoundCanGoAwayToo() {
        get("$home/a")
        val other = server()
        val old = street.base()
        street.shutdown()
        found = other.base()
        reach = ServerReach({ listOf(home, old, other.base()) }) { found }
        client = OkHttpClient.Builder().addInterceptor(reach).build()
        assertEquals("GET /b", get("$old/b"))
        assertEquals("GET /c", get("$home/c"))
        other.shutdown()
    }

    @Test
    fun nobodyAnswersIsAnErrorAndLookedForOnce() {
        for (nobody in listOf(null, home)) {
            found = nobody
            val pool = Executors.newFixedThreadPool(6)
            val go = CountDownLatch(1)
            reach = ServerReach({ listOf(home, street.base()) }) {
                searched.incrementAndGet()
                Thread.sleep(300)
                found
            }
            client = OkHttpClient.Builder().addInterceptor(reach).build()
            searched.set(0)
            val asked = (1..6).map { n -> pool.submit<Boolean> { go.await(); runCatching { get("$home/s/$n") }.exceptionOrNull() is IOException } }
            go.countDown()
            assertTrue(asked.all { it.get() })
            pool.shutdown()
            assertEquals(1, searched.get())
        }
    }

    @Test
    fun anAddressThatIsTrustedOnlyNowIsAskedAgain() {
        // the way a tunnel is after a restart: refused until it proved itself
        var proved = false
        client = OkHttpClient.Builder()
            .addInterceptor(ServerReach({ listOf(home, street.base()) }) { proved = true; street.base() })
            .addInterceptor { if (proved) it.proceed(it.request()) else throw SSLPeerUnverifiedException("not proved") }
            .build()
        assertEquals("GET /a", get("${street.base()}/a"))
    }

    @Test
    fun anotherSitesAddressIsLeftAlone() {
        val shop = "http://127.0.0.1:${ServerSocket(0).use { it.localPort }}"
        try {
            get("$shop/cover.jpg")
            fail("a shop's cover isn't on the server")
        } catch (_: IOException) {
        }
        assertEquals(0, searched.get())
        assertEquals(0, street.requestCount)
    }

    @Test
    fun aChangeIsSentTwiceOnlyWhenTheFirstNeverArrived() {
        val post = Request.Builder().url("$home/like").post("{}".toRequestBody()).build()
        assertEquals("POST /like", client.newCall(post).execute().use { it.body!!.string() })
        assertTrue(ServerReach.mayAskAgain(post, ConnectException()))
        assertTrue(ServerReach.mayAskAgain(post, SocketTimeoutException("failed to connect to /192.168.1.9 (port 8009) after 3000ms")))
        assertTrue(ServerReach.mayAskAgain(post, SSLHandshakeException("another server lives there")))
        assertFalse(ServerReach.mayAskAgain(post, SocketTimeoutException("timeout")))
        assertFalse(ServerReach.mayAskAgain(post, SSLException("connection reset")))
        assertTrue(ServerReach.mayAskAgain(Request.Builder().url(home).build(), SocketTimeoutException("timeout")))
    }

    @Test
    fun thePlayerAndTheCarUseIt() {
        val service = File("src/main/kotlin/net/ssync/player/SoulSyncPlaybackService.kt").readText()
        assertTrue(service.contains("addInterceptor(ServerReach.of(record, pinned).also { reach = it })"))
        assertTrue(service.contains("registerDefaultNetworkCallback(networks)") && service.contains("unregisterNetworkCallback(networks)"))
        val car = File("src/main/kotlin/net/ssync/player/CarLibrary.kt").readText()
        assertTrue(car.contains("provePublic(record)"))
    }
}
