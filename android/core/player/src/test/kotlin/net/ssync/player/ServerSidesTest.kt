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

/** soulsync #2783: a side the server turned off leaves the app; unknown always shows */
class ServerSidesTest {
    private val answer = """{"success": true, "sides": {
        "music": {"label": "Music", "on": true},
        "video": {"label": "Movies & TV", "on": false},
        "audiobooks": {"label": "Audiobooks", "on": true},
        "podcasts": {"label": "Podcasts", "on": false},
        "games": {"label": "Games", "on": true, "workers": []}}}"""

    @Test
    fun readsTheOffSides() {
        assertEquals(setOf("video", "podcasts"), ServerSides.parseOff(answer))
    }

    @Test
    fun allOnIsNothingOff() {
        val on = answer.replace("\"on\": false", "\"on\": true")
        assertEquals(emptySet<String>(), ServerSides.parseOff(on))
    }

    @Test
    fun anUnknownSideNeverHides() {
        val body = """{"success":true,"sides":{"music":{"on":true},"comics":{"on":false},"games":{"on":false}}}"""
        assertEquals(setOf("games"), ServerSides.parseOff(body))
    }

    /** soulsync #3051: music can be off as well */
    @Test
    fun musicOffTakesMusicAndPlaylists() {
        val body = """{"success":true,"sides":{"music":{"on":false},"video":{"on":true}}}"""
        assertEquals(setOf("music"), ServerSides.parseOff(body))
        assertEquals(setOf("/player/music", "/player/music/playlists"), ServerSides.hiddenPlaces(setOf("music")))
    }

    @Test
    fun theGuideStaysWhileThereIsVideoOrMusic() {
        assertFalse("/player/guide" in ServerSides.hiddenPlaces(setOf("music", "podcasts")))
        assertFalse("/player/guide" in ServerSides.hiddenPlaces(setOf("video")))
        assertTrue("/player/guide" in ServerSides.hiddenPlaces(setOf("video", "music")))
    }

    @Test
    fun aSideWithoutAClearOffStaysOn() {
        val body = """{"success":true,"sides":{"video":{"label":"Movies & TV"},"games":{"on":"no"},"podcasts":null}}"""
        assertEquals(emptySet<String>(), ServerSides.parseOff(body))
    }

    @Test
    fun notAnAnswerIsNull() {
        assertNull(ServerSides.parseOff("<!doctype html><html></html>"))
        assertNull(ServerSides.parseOff(""))
        assertNull(ServerSides.parseOff("""{"success":true}"""))
        assertNull(ServerSides.parseOff("""{"success":false,"sides":{"video":{"on":false}}}"""))
        assertNull(ServerSides.parseOff("[]"))
    }

    @Test
    fun aServerThatCantSayShowsEverything() {
        assertEquals(emptySet<String>(), ServerSides.next(setOf("video"), SidesRead.Unknown))
    }

    @Test
    fun anUnreachableServerKeepsItsLastAnswer() {
        assertEquals(setOf("video"), ServerSides.next(setOf("video"), SidesRead.Unreachable))
        // nothing read yet: nothing hidden
        assertEquals(emptySet<String>(), ServerSides.next(emptySet(), SidesRead.Unreachable))
    }

    @Test
    fun aSideBackOnShowsAgain() {
        assertEquals(emptySet<String>(), ServerSides.next(setOf("games"), SidesRead.Known(emptySet())))
        assertEquals(setOf("games"), ServerSides.next(emptySet(), SidesRead.Known(setOf("games"))))
    }

    @Test
    fun videoOffTakesTheWatchPlaces() {
        val gone = ServerSides.hiddenPlaces(setOf("video"))
        listOf(
            "/player/movies", "/player/tv", "/player/youtube", "/player/video-playlists",
            "/player/calendar", "/player/watchlist",
        ).forEach { assertTrue(it, it in gone) }
        listOf("/player/music", "/player/guide", "/player/podcasts", "/player/audiobooks", "/player/games", "/player/watching")
            .forEach { assertFalse(it, it in gone) }
    }

    @Test
    fun eachOtherSideTakesItsOwnPlace() {
        assertEquals(setOf("/player/podcasts"), ServerSides.hiddenPlaces(setOf("podcasts")))
        assertEquals(setOf("/player/audiobooks"), ServerSides.hiddenPlaces(setOf("audiobooks")))
        assertEquals(setOf("/player/games"), ServerSides.hiddenPlaces(setOf("games")))
        assertEquals(emptySet<String>(), ServerSides.hiddenPlaces(emptySet()))
    }

    @Test
    fun videoOffTakesTheLibraryPagesAndHomeVideos() {
        listOf("movie", "show", "home").forEach {
            assertTrue(ServerSides.showsLibraryKind(it, emptySet()))
            assertTrue(ServerSides.showsLibraryKind(it, setOf("games", "podcasts")))
            assertFalse(it, ServerSides.showsLibraryKind(it, setOf("video")))
        }
    }

    @Test
    fun gamesPollsOnlyWhileGamesIsOn() {
        assertTrue(ServerSides.pollsGames(emptySet()))
        assertTrue(ServerSides.pollsGames(setOf("video")))
        assertFalse(ServerSides.pollsGames(setOf("games")))
    }

    @Test
    fun anEmptyCatalogIsFreshWhileVideoIsOff() {
        assertTrue(ServerSides.catalogFresh(sameServer = true, hasTitles = false, videoOff = true, ageMs = 1_000, maxAgeMs = 120_000))
        // video on: an empty catalog is a load to retry, as before
        assertFalse(ServerSides.catalogFresh(sameServer = true, hasTitles = false, videoOff = false, ageMs = 1_000, maxAgeMs = 120_000))
        assertTrue(ServerSides.catalogFresh(sameServer = true, hasTitles = true, videoOff = false, ageMs = 1_000, maxAgeMs = 120_000))
        // still too old, or another server
        assertFalse(ServerSides.catalogFresh(sameServer = true, hasTitles = false, videoOff = true, ageMs = 130_000, maxAgeMs = 120_000))
        assertFalse(ServerSides.catalogFresh(sameServer = false, hasTitles = true, videoOff = true, ageMs = 1_000, maxAgeMs = 120_000))
    }

    // ── the read itself ─────────────────────────────────────────────────
    private fun withServer(block: suspend (MockWebServer, PlayerApiClient) -> Unit) = runTest {
        val server = MockWebServer().apply { start() }
        try {
            block(server, PlayerApiClient(server.url("/").toString().trimEnd('/'), OkHttpClient()))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun fetchReadsApiSides() = withServer { server, api ->
        server.enqueue(MockResponse().setResponseCode(200).setBody(answer))
        assertEquals(SidesRead.Known(setOf("video", "podcasts")), api.fetchSidesOff())
        assertEquals("/api/sides", server.takeRequest().path)
    }

    @Test
    fun anOlderServerCantSay() = withServer { server, api ->
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
        assertEquals(SidesRead.Unknown, api.fetchSidesOff())
        // an older web shell answering every path with its page
        server.enqueue(MockResponse().setResponseCode(200).setBody("<!doctype html><title>SoulSync</title>"))
        assertEquals(SidesRead.Unknown, api.fetchSidesOff())
        // a server whose device gate doesn't let the app read it
        server.enqueue(
            MockResponse().setResponseCode(403)
                .setBody("""{"success":false,"error":"device_not_allowed","message":"Paired devices can't use this."}"""),
        )
        assertEquals(SidesRead.Unknown, api.fetchSidesOff())
        server.enqueue(MockResponse().setResponseCode(500))
        assertEquals(SidesRead.Unknown, api.fetchSidesOff())
    }

    @Test
    fun aDeadServerIsUnreachable() = runTest {
        val server = MockWebServer().apply { start() }
        val url = server.url("/").toString().trimEnd('/')
        server.shutdown()
        assertEquals(SidesRead.Unreachable, PlayerApiClient(url, OkHttpClient()).fetchSidesOff())
    }
}
