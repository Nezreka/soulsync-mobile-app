package net.ssync.app.player

import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import net.ssync.player.CatalogMovie
import net.ssync.player.PlayerApiClient
import net.ssync.player.VideoCatalog
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home's On Live TV right now comes from the server's guide; the device builds one only for an old server, one at a time */
class HomeLiveRowTest {

    private val now = 1_800_000_000L

    private fun channel(id: String, number: Int, title: String = "On $id", music: Boolean = false, empty: Boolean = false) =
        """{"id":"$id","number":$number,"name":"$id","kind":"type","music":$music,"art":["/art/$id.jpg"],
           "programs":[${if (empty) "" else """[-600,20000000,"movie","1",1,"$title","",null,0]"""}]}"""

    private fun answer(vararg channels: String) =
        """{"success":true,"base_s":"${System.currentTimeMillis() / 1000L}","total":${channels.size},"channels":[${channels.joinToString(",")}]}"""

    private fun served(reply: (RecordedRequest) -> MockResponse, test: suspend (PlayerApiClient, MockWebServer) -> Unit) {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = reply(request)
        }
        server.start()
        try {
            runTest { test(PlayerApiClient(server.url("/").toString().trimEnd('/'), OkHttpClient()), server) }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun theRowIsTheServersChannelsInTheRowsOwnOrder() = served({ r ->
        val ids = r.requestUrl!!.queryParameter("ids")
        MockResponse().setBody(
            if (ids != null) {
                // the guide's order, not the row's
                answer(channel("pick-top", 130), channel("type-movies", 150), channel("type-tv", 151, empty = true))
            } else {
                answer(channel("season-christmas", 101), channel("pick-top", 130), channel("music-jazz", 102, music = true))
            },
        )
    }) { api, server ->
        val row = HomeLiveRow.load(api) as HomeLiveRow.Answer.Row
        assertEquals(listOf("type-movies", "pick-top", "season-christmas"), row.cards.map { it.channelId })
        assertEquals("On type-movies", row.cards.first().programTitle)
        assertEquals("CH 150 · type-movies", row.cards.first().programSubtitle)
        // two small pages of the guide, never the whole library
        assertEquals(2, server.requestCount)
        repeat(2) {
            val asked = server.takeRequest().requestUrl!!
            assertEquals("/api/player/guide/schedule", asked.encodedPath)
            assertTrue(asked.queryParameter("limit")!!.toInt() in 1..40)
        }
    }

    @Test
    fun onlyAServerWithNoGuideHasItBuiltHere() {
        for ((code, want) in listOf(
            404 to HomeLiveRow.Answer.BuildHere,
            500 to HomeLiveRow.Answer.BuildHere,
            // busy or restarting: what's shown stays, and it's asked again
            503 to HomeLiveRow.Answer.NotNow,
            502 to HomeLiveRow.Answer.NotNow,
        )) {
            served({ MockResponse().setResponseCode(code) }) { api, _ -> assertSame("HTTP $code", want, HomeLiveRow.load(api)) }
        }
    }

    @Test
    fun anAnswerThatCantBeReadLeavesTheRowAsItIs() = served({
        MockResponse().setBody("{\"success\":true,\"base_s\":\"1\",\"channels\":[{\"id\":\"a\",\"programs\":[[[1],2,3,4,5,6,7]]}]}")
    }) { api, _ -> assertSame(HomeLiveRow.Answer.NotNow, HomeLiveRow.load(api)) }

    @Test
    fun theDaysFirstGuideIsWaitedForAndNeverBuiltHereMeanwhile() {
        val building = """{"success":true,"building":true,"retry_after":2}"""
        val asked = AtomicInteger()
        served({
            if (asked.incrementAndGet() <= 3) MockResponse().setResponseCode(202).setBody(building)
            else MockResponse().setBody(answer(channel("type-movies", 150)))
        }) { api, _ -> assertEquals(1, (HomeLiveRow.load(api) as HomeLiveRow.Answer.Row).cards.size) }
        served({ MockResponse().setResponseCode(202).setBody(building) }) { api, _ ->
            assertSame(HomeLiveRow.Answer.NotNow, HomeLiveRow.load(api))
        }
    }

    @Test
    fun aPremieresChannelsAreNamedByTheServerInSmallPieces() {
        served({ r -> MockResponse().setBody(answer(*r.requestUrl!!.queryParameter("ids")!!.split(",").map { channel(it, 7) }.toTypedArray())) }) { api, server ->
            val ids = (1..95).map { "genre-$it" }
            assertEquals(ids.toSet(), HomeLiveRow.named(api, ids + ids, now)!!.keys)
            assertEquals(3, server.requestCount)
            assertTrue(HomeLiveRow.named(api, emptyList(), now)!!.isEmpty())
        }
        served({ MockResponse().setResponseCode(404) }) { api, _ -> assertNull(HomeLiveRow.named(api, listOf("a"), now)) }
    }

    @Test
    fun buildsNeverRunBesideEachOtherAndOneNobodyWaitsForStops() = runBlocking {
        val running = AtomicInteger()
        val most = AtomicInteger()
        val turns = AtomicInteger()
        val first = launch(Dispatchers.Default) {
            GuideBuilds.one { stillWanted ->
                most.accumulateAndGet(running.incrementAndGet(), ::maxOf)
                try {
                    while (true) {
                        stillWanted()
                        turns.incrementAndGet()
                        Thread.sleep(1)
                    }
                } finally {
                    running.decrementAndGet()
                }
            }
        }
        while (turns.get() == 0) delay(5)
        val second = launch(Dispatchers.Default) {
            GuideBuilds.one {
                most.accumulateAndGet(running.incrementAndGet(), ::maxOf)
                running.decrementAndGet()
            }
        }
        delay(60)
        assertFalse("the second one waits", second.isCompleted)
        first.cancel()
        withTimeout(5_000) { second.join() }
        assertEquals(1, most.get())
        assertEquals(0, running.get())
    }

    @Test
    fun aGuideBuildLooksWhetherItsStillWanted() {
        val api = PlayerApiClient(baseUrl = "http://test.invalid", pinnedAuthenticatedClient = OkHttpClient())
        val looked = AtomicInteger()
        fun build(check: () -> Unit) = buildDesktopParityChannels(
            catalog = VideoCatalog(movies = (1..8).map { CatalogMovie(id = it, title = "m$it", year = 2001, runtimeSeconds = 6000, genres = listOf("Drama")) }),
            musicPoolSongs = emptyList(), playlists = emptyList(), musicChannels = emptyList(), savedChannels = emptyList(),
            lineup = emptyList(), api = api, windowStartSec = now, windowEndSec = now + 3600, premieres = emptyList(), stillWanted = check,
        )
        val channels = build { looked.incrementAndGet() }
        assertTrue(channels.isNotEmpty())
        assertTrue(looked.get() > channels.size)
        val stopped = runCatching { build { throw java.util.concurrent.CancellationException("nobody waits") } }
        assertTrue(stopped.exceptionOrNull() is java.util.concurrent.CancellationException)
    }

    @Test
    fun homeNeverBuildsAGuideUnlessTheServerHasNone() {
        fun src(name: String) = File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")
        val home = src("HomeScreen.kt")
        assertTrue(home.contains("while (!buildsLiveHere) {"))
        // whatever comes back, there's a pause before the next ask
        assertTrue(home.contains("delay(HomeLiveRow.EVERY_MS)"))
        assertTrue(home.contains("HomeLiveRow.Answer.NotNow -> delay(HomeLiveRow.AGAIN_MS)"))
        assertTrue(home.contains("HomeLiveRow.Answer.BuildHere -> buildsLiveHere = true"))
        assertTrue(home.contains("val liveKept = !buildsLiveHere ||"))
        assertEquals(1, Regex("buildHomeLiveGuideHighlights\\(").findAll(home).count())
        // every build of the whole guide goes through the one at a time gate, but
        // a tuned channel's refill, which playNextVideo runs one of
        val guide = src("GuideScreen.kt")
        val builds = Regex("\n( *)(?:return |val \\w+ = )?buildDesktopParityChannels\\(").findAll(guide).map { m ->
            guide.substring(0, m.range.first).takeLast(80).trim()
        }.toList()
        assertTrue(builds.count { it.endsWith("GuideBuilds.one { stillWanted ->") } >= 3)
        assertFalse(guide.contains("withContext(Dispatchers.Default) {\n            buildDesktopParityChannels("))
    }
}
