package net.ssync.player

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PlayerApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: PlayerApiClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        client = PlayerApiClient(
            baseUrl = server.url("/").toString().trimEnd('/'),
            pinnedAuthenticatedClient = OkHttpClient(),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun personPageLibraryAndFollowCallTheirRoutes() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"name":"Brad","titles":[],"up_next":[],"collaborators":[],"following":false,"can_follow":true}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true,"following":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true,"following":false}"""))
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"Downloads are disabled for this profile."}"""))
        val lib = client.fetchPersonLibrary(287) as MusicApiResult.Success
        assertTrue(lib.data.canFollow)
        assertEquals("/api/video/person/287/library", server.takeRequest().path)
        assertEquals(true, (client.followPerson(287, true, "Brad", null) as MusicApiResult.Success).data)
        val post = server.takeRequest()
        assertEquals("POST", post.method)
        assertEquals("/api/video/person/287/follow", post.path)
        assertTrue(post.body.readUtf8().contains("\"name\":\"Brad\""))
        assertEquals(false, (client.followPerson(287, false, "Brad", null) as MusicApiResult.Success).data)
        assertEquals("DELETE", server.takeRequest().method)
        // a profile that may not follow gets the server's words, not a crash
        assertTrue(client.followPerson(287, true, "Brad", null) is MusicApiResult.Error)
    }

    @Test
    fun aCardTakenOffContinueWatchingStaysOff() = runTest {
        server.enqueue(MockResponse().setBody("""{"success": true, "removed": true, "dismissed": true}"""))
        assertTrue(client.hideFromContinue("movie", "230") is MusicApiResult.Success)
        val asked = server.takeRequest()
        assertEquals("DELETE", asked.method)
        assertEquals("/api/player/progress?item_type=movie&item_id=230&dismiss=1", asked.path)
    }

    @Test
    fun decodesVideoCatalogAndArtworkUrls() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"movies":[{"id":7,"title":"Blade Runner 2049","year":2017,"rating":8.0,"has_poster":true}],"shows":[{"id":12,"title":"Severance","year":2022,"episode_count":19,"has_poster":true}],"recent_episodes":[],"youtube":[{"id":"abc123","title":"Live Session","channel_title":"KEXP"}],"kinds":{"movies":true,"shows":true,"youtube":true}}""",
            ),
        )
        val res = client.fetchVideoCatalog() as MusicApiResult.Success
        assertEquals(1, res.data.movies.size)
        assertEquals("Blade Runner 2049", res.data.movies.first().title)
        assertEquals("Severance", res.data.shows.first().title)
        assertEquals("Live Session", res.data.youtube.first().title)
        assertTrue(client.artwork.moviePoster(7).endsWith("/api/video/poster/movie/7?w=342"))
        assertTrue(client.streamUrl("movie", "7").endsWith("/api/player/stream/movie/7"))
    }

    @Test
    fun aRevalidateWithTheSameAnswerKeepsTheSameCatalog() = runTest {
        val body = """{"movies":[{"id":7,"title":"Blade Runner 2049"}],"shows":[],"recent_episodes":[],"youtube":[]}"""
        repeat(2) { server.enqueue(MockResponse().setResponseCode(200).setBody(body)) }
        server.enqueue(MockResponse().setResponseCode(200).setBody(body.replace("2049", "2099")))
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))
        val first = (client.fetchVideoCatalog() as MusicApiResult.Success).data
        // the minute's check: past the device cache, without asking the server to re-read
        val again = (client.fetchVideoCatalog(revalidate = true) as MusicApiResult.Success).data
        assertTrue(first === again)
        assertEquals("/api/player/video-catalog", server.takeRequest().path)
        assertEquals("/api/player/video-catalog", server.takeRequest().path)
        val changed = (client.fetchVideoCatalog(revalidate = true) as MusicApiResult.Success).data
        assertTrue(changed !== again)
        assertEquals("Blade Runner 2099", changed.movies.first().title)
        server.takeRequest()
        // pull to refresh still asks the server to read its library again
        client.fetchVideoCatalog(forceRefresh = true)
        assertEquals("/api/player/video-catalog?refresh=1", server.takeRequest().path)
    }

    @Test
    fun fetchesWatchlistPresenceAndAudiobooks() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"items":[{"item_type":"movie","item_id":"7","meta":{"title":"Blade Runner 2049"}}]}"""),
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"sessions":[{"profile_id":2,"profile_name":"Sam","title":"Severance","you":false}],"sharing":true}"""),
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"books":[{"asin":"B001","title":"Project Hail Mary","author":"Andy Weir","runtime_minutes":970}]}"""),
        )

        val wl = client.fetchWatchlist() as MusicApiResult.Success
        assertEquals("Blade Runner 2049", wl.data.first().meta?.title)

        val presence = client.fetchPresence() as MusicApiResult.Success
        assertEquals(1, presence.data.sessions.size)
        assertEquals("Sam", presence.data.sessions.first().profileName)

        val books = client.fetchAudiobooks() as MusicApiResult.Success
        assertEquals("Project Hail Mary", books.data.first().title)
    }

    @Test
    fun revokedDeviceReturnsDeviceRevoked() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"success":false,"error":"device_token_invalid","message":"This device isn't paired with this server any more."}"""))
        assertTrue(client.fetchContinue() is MusicApiResult.DeviceRevoked)
    }

    @Test
    fun asksTheServerWhereACopiedStreamReallyStarts() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true,"start":118.0,"seek":118.3}"""))
        val point = client.transcodeStart("movie", "7", 121.25)
        assertEquals(TranscodeStart(118.0, 118.3), point)
        val asked = server.takeRequest().path.orEmpty()
        assertTrue(asked, asked.startsWith("/api/player/transcode/movie/7/start?q=original&t=121.250"))
        // the seek point goes back exactly, not rounded to a tenth
        assertTrue(client.transcodeUrl("movie", "7", startSec = 118.3).endsWith("&t=118.300"))
        // a server that can't say: null, and the player asks for the time it wanted
        server.enqueue(MockResponse().setResponseCode(500).setBody("{}"))
        assertEquals(null, client.transcodeStart("movie", "7", 50.0))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true,"start":60.0,"seek":59.0}"""))
        assertEquals(null, client.transcodeStart("movie", "7", 61.0))
    }

    @Test
    fun playableSaysWhichFilePlaysAndCarriesTheDelay() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true,"mode":"stream","url":"/api/player/stream/movie/7","file_id":42,"duration":60}"""))
        val plain = client.fetchPlayable("movie", "7") as MusicApiResult.Success
        assertEquals("42", plain.data.fileId)
        assertEquals(false, plain.data.needsTranscode)
        assertEquals("/api/player/playable/movie/7?q=original", server.takeRequest().path)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true,"mode":"stream","url":"/api/player/transcode/movie/7?q=original&delay=150","transcode":{"quality":"original"}}"""))
        val delayed = client.fetchPlayable("movie", "7", delayMs = 150) as MusicApiResult.Success
        assertEquals(null, delayed.data.fileId)
        assertEquals(true, delayed.data.needsTranscode)
        assertEquals("/api/player/playable/movie/7?q=original&delay=150", server.takeRequest().path)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true,"start":10.0,"seek":10.0}"""))
        client.transcodeStart("movie", "7", 10.0, delayMs = -200, audioIndex = 1)
        assertTrue(server.takeRequest().path.orEmpty().endsWith("&audio=1&delay=-200"))
    }

    @Test
    fun aFilmIsCastWithTheSoundItHasHere() = runTest {
        repeat(2) { server.enqueue(MockResponse().setBody("""{"success":true,"token":"t","stream_path":"/p"}""")) }
        client.createCastToken("movie", "7", sound = CastSound("night", voices = true, level = false))
        assertEquals("""{"item_type":"movie","item_id":"7","even":"night","voices":true,"level":false}""", server.takeRequest().body.readUtf8())
        client.createCastToken("track", "7")
        assertEquals("""{"item_type":"track","item_id":"7"}""", server.takeRequest().body.readUtf8())
    }

    @Test
    fun playableSaysHowLoudTheFilmIs() = runTest {
        server.enqueue(MockResponse().setBody("""{"success":true,"url":"/x","loudness":{"integrated_lufs":-27.5,"true_peak_db":-1.0,"lra":19,"audio_stream":1},"film_sound":{"channels":6}}"""))
        val said = (client.fetchPlayable("movie", "7") as MusicApiResult.Success).data
        assertEquals(FilmLoudness(-27.5f, -1f, 1), said.loudness)
        assertEquals(true, said.makesFilmSound)
        // not measured yet, and a server from before
        // (whatever is asked first: nobody may have measured the line yet)
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest) = MockResponse().setBody("""{"success":true,"url":"/x","loudness":null}""")
        }
        val older = (client.fetchPlayableAuto("movie", "7", DeviceCaps(1080, null, listOf("h264"), false)) as MusicApiResult.Success).data
        assertEquals(null, older.loudness)
        assertEquals(false, older.makesFilmSound)
        assertTrue("&voices=1" in client.transcodeUrl("movie", "7", voices = true))
        assertTrue("voices" !in client.transcodeUrl("movie", "7"))
    }

    @Test
    fun aReportFromATitlePageSaysWhichCopy() = runTest {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"success":true,"issue":{"id":3,"item_type":"movie","item_id":"5","title":"Heat"}}"""))
        val res = client.reportIssue(itemType = "movie", itemId = "5", title = "Heat", subtitle = "1995", category = "quality", part = "9")
        assertTrue(res is MusicApiResult.Success)
        val sent = server.takeRequest()
        assertEquals("/api/player/issues", sent.path)
        val body = sent.body.readUtf8()
        assertTrue(body, body.contains("\"item_id\":\"5\""))
        assertTrue(body, body.contains("\"title\":\"Heat\""))
        assertTrue(body, body.contains("\"part\":\"9\""))
    }

    @Test
    fun `a podcast episode plays through this server, its address encoded whole`() {
        val url = client.podcastAudioUrl("https://sphinx.acast.com/p/open/s/abc/e/def/media.mp3?x=1&y=2")
        assertTrue(url.startsWith(server.url("/").toString().trimEnd('/') + "/api/podcasts/audio-proxy?url="))
        // the episode's own query can't leak into the relay's
        assertTrue(url.endsWith("media.mp3%3Fx%3D1%26y%3D2"))
    }

    @Test
    fun aTuneWaitsForAColdChannelLongerThanOtherCalls() = runTest {
        // the tune answers when the channel's first playlist exists: a cold
        // converted channel takes longer than an ordinary read may (#2698)
        val short = PlayerApiClient(
            baseUrl = server.url("/").toString().trimEnd('/'),
            pinnedAuthenticatedClient = OkHttpClient.Builder()
                .readTimeout(1, java.util.concurrent.TimeUnit.SECONDS)
                .build(),
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeadersDelay(2, java.util.concurrent.TimeUnit.SECONDS)
                .setBody("""{"success":true,"session":{"channel_id":"c1","playlist_url":"/api/live/stream/c1/index.m3u8"}}"""),
        )
        val tuned = short.tuneLiveTvChannel("c1")
        assertTrue("tune gave up: $tuned", tuned is MusicApiResult.Success)
        assertEquals("c1", (tuned as MusicApiResult.Success).data.channelId)
        assertEquals("/api/live/tune/c1", server.takeRequest().path)
        // an ordinary call keeps the short deadline
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeadersDelay(2, java.util.concurrent.TimeUnit.SECONDS)
                .setBody("""{"success":true,"session":{"channel_id":"c1"}}"""),
        )
        assertTrue(short.fetchLiveTvChannels() is MusicApiResult.Error)
    }
}
