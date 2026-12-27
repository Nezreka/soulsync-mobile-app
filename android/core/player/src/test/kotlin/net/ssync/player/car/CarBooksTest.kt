package net.ssync.player.car

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import net.ssync.player.PlayerApiClient
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** audiobooks and podcasts in the car, over a server that answers like the real one */
class CarBooksTest {
    private lateinit var server: MockWebServer
    private lateinit var menu: CarMenu
    private val asked = CopyOnWriteArrayList<String>()
    private val answers = HashMap<String, String>()
    private val unsent = HashMap<String, CarPlace>()

    @Before
    fun setUp() {
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    asked += path
                    val body = answers.keys.filter { path.startsWith(it) }.maxByOrNull { it.length }?.let(answers::get)
                    return if (body == null) MockResponse().setResponseCode(404) else MockResponse().setBody(body)
                }
            }
            start(java.net.InetAddress.getByName("127.0.0.1"), 0)
        }
        val api = PlayerApiClient("http://127.0.0.1:${server.port}", OkHttpClient())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        // 2026-12-27 12:00 UTC
        menu = CarMenu(api, scope, books = CarBooks(api, scope, { type, id -> unsent["$type $id"] }) { 1_798_372_800L })
    }

    @After
    fun tearDown() = server.shutdown()

    private fun rows(id: String) = runBlocking { menu.rows(id) }
    private fun play(id: String) = runBlocking { menu.play(id) }
    private fun said(query: String) = runBlocking { menu.asked(CarAsk(query)) }?.spoken?.firstOrNull()?.title

    private fun library() {
        answers["/api/audiobooks/library"] = """{"success": true, "books": [
            {"asin": "B0HAIL", "title": "Project Hail Mary: A Novel", "author": "Andy Weir", "runtime_minutes": 970, "cover_url": "/api/audiobooks/library/B0HAIL/cover", "imported_at": "2026-10-01"},
            {"asin": "B0DUNE", "title": "Dune", "author": "Frank Herbert", "imported_at": "2026-12-01"}]}"""
        answers["/api/podcasts/watchlist"] = """{"success": true, "podcasts": [
            {"id": 3, "feed_url": "https://feeds.example/hard-fork", "title": "Hard Fork", "author": "NYT", "artwork_url": "https://img.example/hf.jpg"},
            {"id": 4, "feed_url": "https://feeds.example/other", "title": "The Rest Is History"}]}"""
        answers["/api/podcasts/show?url=https%3A%2F%2Ffeeds.example%2Fhard-fork"] = """{"success": true, "show": {"title": "Hard Fork", "episodes": [
            {"guid": "ep:4", "title": "Four", "enclosure_url": "https://a.example/4.mp3", "pub_date": "2026-12-26T08:00:00+00:00", "duration_seconds": 3600},
            {"guid": "ep:3", "title": "Three", "enclosure_url": "https://a.example/3.mp3", "pub_date": "2026-12-19T08:00:00+00:00", "duration_seconds": 3600},
            {"guid": "ep:2", "title": "Two", "enclosure_url": "https://a.example/2.mp3", "pub_date": "2026-12-12T08:00:00+00:00", "duration_seconds": 3600},
            {"guid": "ep:1", "title": "One", "enclosure_url": "https://a.example/1.mp3", "pub_date": "2026-12-05T08:00:00+00:00", "duration_seconds": 3600},
            {"guid": "ep:0", "title": "Coming soon", "pub_date": "2026-12-01T08:00:00+00:00"}]}}"""
        answers["/api/podcasts/show?url=https%3A%2F%2Ffeeds.example%2Fother"] = """{"success": true, "show": {"title": "The Rest Is History", "episodes": [
            {"guid": "rome", "title": "Rome", "enclosure_url": "https://a.example/r.mp3", "pub_date": "2026-12-20T08:00:00+00:00"}]}}"""
        answers["/api/player/watched?item_type=podcast_episode"] = """{"success": true, "ids": ["ep:3"]}"""
        answers["/api/player/continue?item_type=audiobook,podcast_episode"] = """{"success": true, "items": [
            {"item_type": "podcast_episode", "item_id": "ep:2", "position_seconds": 1800, "duration_seconds": 3600, "meta": {"title": "Two", "subtitle": "Hard Fork", "artwork": "https://img.example/hf.jpg"}},
            {"item_type": "audiobook", "item_id": "B0HAIL", "position_seconds": 43200, "duration_seconds": 58200, "meta": {"title": "Project Hail Mary", "subtitle": "Andy Weir"}},
            {"item_type": "audiobook", "item_id": "B0DUNE", "position_seconds": 3, "duration_seconds": 58200}]}"""
        answers["/api/player/progress?item_type=audiobook&item_id=B0HAIL"] = """{"success": true, "progress": {"position_seconds": 43200, "finished": false}}"""
        answers["/api/player/progress?item_type=podcast_episode&item_id=ep%3A2"] = """{"success": true, "progress": {"position_seconds": 1800, "finished": false}}"""
        answers["/api/player/progress"] = """{"success": true, "progress": null}"""
    }

    @Test
    fun whatIsBegunIsOneTapAway() {
        library()
        answers["/api/player/playlists"] = """{"success": true, "yours": []}"""
        val begun = rows("listen").filter { it.group == "Go on listening" }
        assertEquals(listOf("episode::ep:2", "book:B0HAIL"), begun.map { it.id })
        assertEquals(listOf("Hard Fork · 30m left", "Andy Weir · 4h 10m left"), begun.map { it.about })
        assertEquals(listOf("cover/https://img.example/hf.jpg", "cover//api/audiobooks/library/B0HAIL/cover"), begun.map { it.art })
        assertEquals(0.5f, begun[0].done!!, 0.01f)
        assertTrue(begun.all { it.plays })
    }

    @Test
    fun theLibraryShowsThemOnlyWhenThereAreAny() {
        assertEquals(listOf("recent", "artists", "albums"), rows("library").map { it.id })
        library()
        assertEquals(listOf("recent", "artists", "albums", "books", "podcasts"), rows("library").map { it.id })
        assertEquals(listOf("Go on listening" to "book:B0HAIL", "All books" to "book:B0DUNE", "All books" to "book:B0HAIL"), rows("books").map { it.group to it.id })
        assertEquals(listOf("podcast:3" to "NYT", "podcast:4" to null), rows("podcasts").map { it.id to it.about })
    }

    @Test
    fun aShowSaysWhatWasHeard() {
        library()
        val rows = rows("podcast:3")
        assertEquals(listOf("play:podcast:3", "episode:3:ep:4", "episode:3:ep:3", "episode:3:ep:2", "episode:3:ep:1"), rows.map { it.id })
        assertEquals("Go on" to "Two", rows[0].title to rows[0].about)
        assertTrue(rows[1].about!!, rows[1].about!!.endsWith(" · 1h 0m"))
        assertTrue(rows[2].about!!.endsWith(" · Played") && rows[2].done == 1f)
        assertTrue(rows[3].about!!.endsWith(" · 30m left") && rows[3].done == 0.5f)
        assertNull(rows[1].done)
    }

    @Test
    fun aBookGoesOnWhereItWas() {
        library()
        val book = play("book:B0HAIL")!!.spoken.single()
        assertEquals("audiobook B0HAIL 43200000 58200000", "${book.type} ${book.id} ${book.startMs} ${book.lengthMs}")
        assertTrue(book.url, book.url.endsWith("/api/player/stream/audiobook/B0HAIL"))
        assertEquals(0L, play("book:B0DUNE")!!.spoken.single().startMs)
        // what this phone couldn't tell yet is newer
        unsent["audiobook B0HAIL"] = CarPlace(50_000_000, false)
        assertEquals(50_000_000L, play("book:B0HAIL")!!.spoken.single().startMs)
        unsent["audiobook B0HAIL"] = CarPlace(58_000_000, true)
        assertEquals(0L, play("book:B0HAIL")!!.spoken.single().startMs)
        assertNull(play("book:GONE"))
    }

    @Test
    fun anEpisodeGoesOnWithTheNewerOnesNotHeard() {
        library()
        val from = play("episode:3:ep:1")!!.spoken
        // three was heard, two is begun and has a place to lose
        assertEquals(listOf("One", "Four"), from.map { it.title })
        assertEquals("ep:1", from[0].id)
        assertTrue(from[0].url, from[0].url.contains("/api/podcasts/audio-proxy?url=https%3A%2F%2Fa.example%2F1.mp3"))
        assertEquals(listOf("Two", "Four"), play("play:podcast:3")!!.spoken.map { it.title })
        assertEquals(1_800_000L, play("podcast:3")!!.spoken[0].startMs)
    }

    @Test
    fun anEpisodeWithoutItsShowIsFound() {
        library()
        assertEquals(1_800_000L, play("episode::ep:2")!!.spoken[0].startMs)
        // its show's name was enough, nobody read the other feed
        assertTrue(asked.none { it.contains("feeds.example%2Fother") })
        assertEquals("Rome", play("episode::rome")!!.spoken[0].title)
        assertNull(play("episode::nowhere"))
    }

    @Test
    fun saidByName() {
        library()
        answers["/api/library/v2/quick-search"] = """{"success": true, "artists": [], "albums": [], "songs": []}"""
        answers["/api/library/v2/songs"] = """{"success": true, "items": []}"""
        assertEquals("Project Hail Mary: A Novel", said("audiobook project hail mary"))
        assertEquals("Project Hail Mary: A Novel", said("project hail mary by andy weir"))
        assertEquals("Project Hail Mary: A Novel", said("the hail mary audiobook"))
        assertEquals("Two", said("the hard fork podcast"))
        assertEquals("Rome", said("the rest is history"))
        assertEquals("Dune", said("dune"))
        assertNull(said("hail"))
        assertNull(said("podcast"))
        assertEquals(listOf("book:B0HAIL"), runBlocking { menu.books.named("weir") }.map { it.id })
        assertEquals(listOf("podcast:4"), runBlocking { menu.books.named("history") }.map { it.id })
    }
}
