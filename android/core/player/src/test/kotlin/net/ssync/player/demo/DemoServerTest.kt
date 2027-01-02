package net.ssync.player.demo

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import net.ssync.player.DjAsk
import net.ssync.player.FolderClient
import net.ssync.player.GenreShelf
import net.ssync.player.MusicApiResult
import net.ssync.player.MusicNextClient
import net.ssync.player.NotificationsApiClient
import net.ssync.player.OfflineApiClient
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.SongRefPayload
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** the demo as the app sees it: the app's own client asks the small server */
class DemoServerTest {
    private lateinit var web: MockWebServer
    private lateinit var demo: DemoServer
    private lateinit var kept: File
    private lateinit var api: PlayerApiClient
    private val film = ByteArray(5000) { (it % 251).toByte() }

    private fun <T> MusicApiResult<T>.got(): T = (this as? MusicApiResult.Success)?.data ?: error("answered $this")

    @Before
    fun setUp() {
        web = MockWebServer()
        web.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/film.mp4" -> MockResponse().setResponseCode(302).setHeader("Location", "/real.mp4")
                "/real.mp4" -> {
                    val from = request.getHeader("Range")?.removePrefix("bytes=")?.substringBefore('-')?.toInt()
                    val part = okio.Buffer().write(film, from ?: 0, film.size - (from ?: 0))
                    MockResponse().setHeader("Content-Type", "video/mp4").setBody(part)
                        .also { if (from != null) it.setResponseCode(206).setHeader("Content-Range", "bytes $from-4999/5000") }
                }
                "/face.jpg" -> MockResponse().setBody("a picture")
                else -> MockResponse().setResponseCode(404)
            }
        }
        web.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
        val at = "http://127.0.0.1:${web.port}"
        kept = Files.createTempDirectory("demo").toFile()
        demo = DemoServer({ DemoLibrary.read(catalog(at)) }, kept)
        demo.open(emptyList())
        api = PlayerApiClient(demo.base, OkHttpClient())
    }

    @After
    fun tearDown() {
        demo.close()
        web.shutdown()
        kept.deleteRecursively()
    }

    private fun catalog(at: String) = """{"movies":[
        {"id":"sintel","title":"Sintel","year":2010,"runtime_min":15,"synopsis":"A girl and her dragon.","poster":"$at/face.jpg","stream":"$at/film.mp4","license":"CC BY 3.0"},
        {"id":"mine","title":"Café Noir","year":1950,"runtime_min":2,"poster":"$at/gone.jpg","backdrop":"wide/c.jpg","stream":"$at/film.mp4","license":"CC BY 3.0"},
        {"id":"broken","title":"No stream"}],
      "music":[{"artist":"Chopin","album":"Nocturnes","year":2015,"cover":"$at/face.jpg","tracks":[
        {"n":1,"title":"Nocturne No. 1","duration_sec":100,"stream":"$at/film.mp4"},{"n":2,"title":"Nocturne No. 2","duration_sec":200,"stream":"$at/film.mp4"}]}]}"""

    @Test
    fun `the packed list is one`() {
        val lib = DemoLibrary.packed()!!
        assertEquals(10, lib.films.size)
        assertTrue(lib.films.all { it.seconds > 60 && it.genres.isNotEmpty() && it.stream.startsWith("https://") })
        assertEquals(4, lib.albums.size)
        assertEquals(2, lib.shelves.size)
        assertNull(DemoLibrary.read("<html>"))
        assertNull(DemoLibrary.read("""{"movies":[]}"""))
    }

    @Test
    fun `the app reads its films`() = runTest {
        val all = api.fetchVideoCatalog().got()
        assertEquals(listOf("Sintel", "Café Noir"), all.movies.map { it.title })
        assertEquals(889, all.movies[0].runtimeSeconds)
        assertEquals(listOf("Animation", "Fantasy"), all.movies[0].genres)
        val page = api.fetchMovieDetail(1).got()
        assertEquals("A girl and her dragon.", page.overview)
        assertEquals("Colin Levy", page.crew.single().name)
        assertTrue(api.fetchMovieDetail(9) !is MusicApiResult.Success)
        assertEquals(listOf(1, 2), api.fetchCollections().got().single().members)
        assertEquals("Demo", api.fetchActiveDeviceProfile().got()?.name)
        assertEquals(1, api.fetchSwitchProfiles().got().size)
        assertEquals("Demo", api.switchDeviceProfile(1).got().name)
        assertNotNull(api.fetchSettings().got())
        assertNotNull(api.fetchHomeLayout().got())
    }

    @Test
    fun `a film plays through it, and skips`() = runTest {
        val how = api.fetchPlayable("movie", "1").got()
        assertEquals(889_000L, how.durationMs)
        assertEquals("${demo.base}/api/player/stream/movie/1", how.url)
        val client = OkHttpClient()
        client.newCall(Request.Builder().url(how.url).build()).execute().use {
            assertEquals("video/mp4", it.header("Content-Type"))
            assertArrayEquals(film, it.body!!.bytes())
        }
        client.newCall(Request.Builder().url(how.url).header("Range", "bytes=4000-").build()).execute().use {
            assertEquals(206, it.code)
            assertEquals("bytes 4000-4999/5000", it.header("Content-Range"))
            assertArrayEquals(film.copyOfRange(4000, 5000), it.body!!.bytes())
        }
        // the first ask was sent on, the second knew the way
        assertEquals(listOf("/film.mp4", "/real.mp4", "/real.mp4"), List(web.requestCount) { web.takeRequest().path })
    }

    @Test
    fun `a picture is fetched once`() = runTest {
        val client = OkHttpClient()
        fun ask(path: String) = client.newCall(Request.Builder().url(demo.base + path).build()).execute().use { it.code to it.body!!.string() }
        repeat(2) { assertEquals(200 to "a picture", ask("/api/video/poster/movie/1?w=342")) }
        assertEquals(1, web.requestCount)
        assertEquals("a picture that isn't there", 404, ask("/api/video/poster/movie/2").first)
        assertEquals("no wide one, so its poster", 200 to "a picture", ask("/api/video/backdrop/movie/1"))
    }

    @Test
    fun `it remembers while somebody looks round`() = runTest {
        api.saveProgress("movie", "1", 300.0, 889.0, false, null).got()
        api.saveProgress("movie", "2", 60.0, 120.0, false, null).got()
        assertEquals(listOf("2", "1"), api.fetchContinue().got().map { it.itemId })
        assertEquals(300.0, api.fetchProgress("movie", "1").got()!!.first, 0.01)
        api.markWatched("movie", "2", true).got()
        assertEquals(listOf("1"), api.fetchContinue().got().map { it.itemId })
        assertEquals(true, api.fetchMovieDetail(2).got().watched)
        api.addToWatchlist("movie", "1", null).got()
        assertEquals(listOf("1"), api.fetchWatchlist().got().map { it.itemId })
        api.removeFromWatchlist("movie", "1").got()
        assertEquals(0, api.fetchWatchlist().got().size)
    }

    @Test
    fun `the music is there and can be searched`() = runTest {
        assertEquals("Nocturnes", api.fetchRecentAlbums().got().single().title)
        assertEquals(2, api.fetchSongs().got().size)
        assertEquals(1, api.fetchArtists().got().size)
        assertEquals("Nocturnes", api.fetchArtistDetail(201).got().albums.single().title)
        val album = api.fetchAlbumDetail(101).got()
        assertEquals(listOf(10101, 10102), album.tracks.map { it.id })
        assertTrue(album.tracks.all { it.isOwned })
        assertEquals(200_000L, api.fetchPlayable("track", "10102").got().durationMs)
        val found = api.quickSearchMusic("no. 2").got()
        assertEquals(listOf("Nocturne No. 2"), found.songs.map { it.title })
        assertEquals(0, found.albums.size)
    }

    @Test
    fun `the DJ picks songs of the demo`() = runTest {
        demo.close()
        demo = DemoServer({ DemoLibrary.packed() }, kept)
        demo.open(emptyList())
        val next = MusicNextClient(demo.base, OkHttpClient())
        val modes = (next.djModes() as Reply.Ok).data
        assertEquals(listOf("bridge", "twin", "double", "mood", "artist", "era", "surprise"), modes.map { it.id })
        val album = DemoLibrary.packed()!!.albums.first { it.songs.size > 4 }.songs.map { it.id }
        for (mode in modes) {
            val ask = DjAsk(mode.id, album.take(3), start = album[0].takeIf { mode.holds }, count = 3, exclude = album)
            val got = (next.dj(ask) as Reply.Ok).data
            val ids = got.picks.map { it.song.id }
            assertTrue("none of ${mode.id}'s is in the queue already", ids.none { it in album } && ids.size == ids.toSet().size)
            assertEquals(mode.id, if (mode.holds) 1 else 2, got.planned)
        }
        assertTrue((next.dj(DjAsk("bridge", album.take(3))) as Reply.Ok).data.picks.map { it.at } == listOf(0, 1))
        assertTrue(next.dj(DjAsk("moon", album.take(3))) is Reply.Refused)
    }

    @Test
    fun `genres, folders and playlists have something in them`() = runTest {
        val station = api.fetchMusicChannels().got().first()
        assertEquals("Classical", station.name)
        assertEquals(listOf(10101, 10102), station.trackItems.map { it.id })
        assertEquals("Classical", GenreShelf.genres(api.fetchMusicChannels().got()).single().name)
        assertEquals(1, api.fetchAlbums(genre = "classical").got().size)
        assertEquals(0, api.fetchAlbums(genre = "Jazz").got().size)

        val folders = FolderClient(demo.base, OkHttpClient())
        suspend fun at(path: String) = (folders.level(path) as Reply.Ok).data
        assertEquals(listOf("Chopin"), at("").folders.map { it.name })
        assertEquals(2, at("").folders.single().songs)
        val album = at(at("Chopin").folders.single().path)
        assertEquals("Nocturnes", album.name)
        assertEquals(listOf("Music", "Chopin"), album.up.map { it.name })
        assertEquals(2, album.songs.size)
        assertEquals(2, (folders.songs("Chopin") as Reply.Ok).data.songs.size)

        val mine = api.fetchPlaylists().got().single()
        assertEquals(2, mine.trackCount)
        val open = api.fetchPlaylistDetail(1).got()
        assertEquals(mine.name, open.name)
        assertEquals(listOf(10101, 10102), open.tracks.map { it.trackId })
        assertEquals(false, open.may?.songs)
    }

    @Test
    fun `a film and an album can be kept on the phone`() = runTest {
        val offline = OfflineApiClient(demo.base, OkHttpClient())
        val plan = offline.plan("movie", "1", null).got()
        assertEquals("Sintel", plan.title)
        assertEquals(92_438_766L, plan.items.single().sizeBytes)
        assertEquals("original", plan.qualities.single().id)
        assertEquals(2, offline.plan("album", "101", null).got().items.size)
        assertEquals("track", offline.plan("playlist", "user:1", null).got().items.first().itemType)
        for ((kind, id) in listOf("movie" to "1", "track" to "10101")) {
            val ready = offline.prepare(kind, id, "original").got()
            assertEquals("ready", ready.status)
            OkHttpClient().newCall(Request.Builder().url(offline.absolute(ready.url!!)).build()).execute().use { assertArrayEquals(film, it.body!!.bytes()) }
        }
        assertEquals("failed", offline.prepare("movie", "77", "original").got().status)
        assertEquals(0, offline.devices().got().size)
        assertEquals(0, offline.wanted("me").got().add.size)
        assertEquals(true, offline.settings().got().allowDownloads)
    }

    @Test
    fun `what it can't do it says`() = runTest {
        OkHttpClient().newCall(Request.Builder().url("${demo.base}/api/player/guide/channels").post("{}".toRequestBody()).build()).execute().use {
            assertEquals(404, it.code)
            assertTrue("server of your own" in it.body!!.string())
        }
        assertTrue(api.saveGuideFavorites(listOf("all")) is MusicApiResult.Success)
        api.likeTrack(SongRefPayload("Nocturne No. 1", "Chopin")).got()
    }

    @Test
    fun `the bell and the settings pages have an answer`() = runTest {
        val bell = NotificationsApiClient(demo.base, OkHttpClient())
        assertEquals(0, bell.fetch().got().unread)
        val was = bell.fetchPrefs().got()
        assertTrue(was.kinds.isNotEmpty())
        val one = was.kinds.first { !it.locked }
        val other = was.kinds.last { !it.locked }
        for (kind in listOf(one, other)) {
            val now = bell.fetchPrefs().got().prefs
            bell.savePrefs(now.copy(kinds = now.kinds + (kind.id to !kind.default), quietHours = true).changesFrom(now)).got()
        }
        val after = bell.fetchPrefs().got().prefs
        assertEquals(!one.default, after.enabled(one))
        assertEquals(!other.default, after.enabled(other))
        assertTrue(after.quietHours)
        assertEquals(false, api.fetchCommercialsConfig().got().enabled)
        assertEquals(0, api.fetchIssues().got().issues.size)
    }

    @Test
    fun `rows somebody arranged stay that way`() = runTest {
        val was = api.fetchHomeLayout().got().layout!!
        api.saveHomeLayout(was.copy(rows = was.rows.reversed())).got()
        assertEquals(was.rows.reversed().map { it.id }, api.fetchHomeLayout().got().layout!!.rows.map { it.id })
        api.resetHomeLayout(null).got()
        assertEquals(was.rows.map { it.id }, api.fetchHomeLayout().got().layout!!.rows.map { it.id })
        assertTrue(api.fetchPageLayout("music", "tv") !is MusicApiResult.Success)
    }

    @Test
    fun `a favourite channel stays one`() = runTest {
        api.saveGuideFavorites(listOf("music")).got()
        assertEquals(setOf("music"), api.fetchGuideFavorites().got())
    }

    @Test
    fun `the guide runs without gaps and is the same for everybody`() = runTest {
        val from = 1_797_197_400_000L
        val all = api.fetchGuideSchedule(from, from + 4 * 3_600_000, 0, 50).got()
        assertEquals("1797197400", all.baseS)
        assertEquals(all.total, all.channels.size)
        val rows = all.channels.first().programs.map { p -> p[0].toString().toLong() to p[1].toString().toLong() }
        assertTrue(rows.first().first <= 0 && rows.first().second > 0)
        assertTrue(rows.last().first < 14_400 && rows.last().second >= 14_400)
        rows.zipWithNext { a, b -> assertEquals(a.second, b.first) }
        val later = api.fetchGuideSchedule(from + 1_800_000, from + 4 * 3_600_000, 0, 50).got().channels.first().programs.first()
        assertEquals(rows.first { it.second > 1800 }.first, later[0].toString().toLong() + 1800)
        assertTrue(all.channels.last().music)
        assertEquals(listOf("music"), api.fetchGuideSchedule(from, from + 3_600_000, 0, 50, listOf("music")).got().channels.map { it.id })
    }
}
