package net.ssync.player

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** a song that isn't in the library: its address in the queue, and asking the server for it */
class MissingSongsTest {
    private val server = MockWebServer()
    private val base = server.url("/").toString().trimEnd('/')
    private val http = OkHttpClient()
    private val song = MissingSong("Kyoto & \"more\"?", "Björk", "Post", 185_000)
    private fun found(clip: Boolean = false) =
        MockResponse().setBody("""{"success": true, "key": "s7", "url": "/api/player/music/missing/s7", "clip": $clip, "seconds": 30}""")

    @After fun stop() {
        MissingSongs.closed = false
        server.shutdown()
    }

    @Test
    fun itsAddressCarriesTheSongAndTheServer() {
        val uri = song.uri("https://box:8008/")
        assertEquals("https://box:8008" to song, MissingSong.read(uri))
        assertNull(MissingSong.read("https://box/api/player/stream/track/9"))
        assertNull(MissingSong.read(null))
        assertTrue(MissingSong.isId(song.id))
        assertFalse(MissingSong.isId("4711"))
        // the web's id, so both name a song the same
        assertEquals("missing:björk|kyoto & \"more\"?", song.id)
        assertEquals(180, MissingSong("x".repeat(300), "y").id.length)
    }

    @Test
    fun askedOnceHoweverManyWantIt() {
        server.enqueue(found().setBodyDelay(300, TimeUnit.MILLISECONDS))
        val finder = MissingSongFinder(http)
        val pool = Executors.newFixedThreadPool(3)
        val all = (1..3).map { pool.submit<Reply<FoundSong>> { finder.find(base, song) } }.map { it.get(5, TimeUnit.SECONDS) }
        pool.shutdown()
        assertEquals(setOf(Reply.Ok(FoundSong("s7", "$base/api/player/music/missing/s7", clip = false))), all.toSet())
        assertEquals(1, server.requestCount)
        assertEquals("""{"title":"Kyoto & \"more\"?","artist":"Björk","album":"Post","duration_ms":185000}""", server.takeRequest().body.readUtf8())
        assertEquals(false, MissingSongs.clips.value[song.id])
    }

    @Test
    fun itPlaysFromTheSignedAddressWhenThereIsOne() {
        val signed = "/api/player/token-stream/missing/s7?ct=a.b"
        val body = """{"success": true, "key": "s7", "url": "/api/player/music/missing/s7", "clip": false, "mime": "audio/mp4", "stream_url": %s}"""
        assertEquals("$base$signed", MissingSongFinder.parse(base, body.format("\"$signed\"")).url)
        assertEquals("$base/api/player/music/missing/s7", MissingSongFinder.parse(base, body.format("null")).url)
    }

    @Test
    fun anAnswerIsKeptForTenMinutesAndForHoursWhileItPlays() {
        var now = 0L
        val finder = MissingSongFinder(http) { now }
        server.enqueue(found())
        finder.find(base, song)
        now = MissingSongFinder.KEPT_MS + 1
        // a seek: the same address
        assertTrue(finder.find(base, song, again = true) is Reply.Ok)
        assertEquals(1, server.requestCount)
        // paused overnight: a signed address has ended by then
        now = MissingSongFinder.SIGNED_MS + 1
        server.enqueue(found())
        assertTrue(finder.find(base, song, again = true) is Reply.Ok)
        assertEquals(2, server.requestCount)
        now += MissingSongFinder.KEPT_MS + 1
        server.enqueue(found(clip = true))
        assertEquals(true, finder.find(base, song).orNull()?.clip)
        assertEquals(3, server.requestCount)
        assertEquals(true, MissingSongs.clips.value[song.id])
    }

    @Test
    fun nobodyHavingItIsRememberedAServerThatIsBusyIsnt() {
        val finder = MissingSongFinder(http)
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error": "not_found"}"""))
        assertEquals(Reply.Refused(404, "not_found"), finder.find(base, song))
        finder.find(base, song)
        assertEquals(1, server.requestCount)
        val other = MissingSong("Geyser", "Mitski")
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(found())
        // in trouble, so the song isn't taken out of the queue for it
        assertFalse(finder.find(base, other).isNo)
        assertTrue(finder.find(base, other) is Reply.Ok)
        assertTrue(Reply.Refused(404).isNo)
        assertFalse(Reply.Unreachable.isNo)
    }

    @Test
    fun aProfileThatGetsNoneIsToldOnce() {
        for (code in listOf(403, 409)) {
            val before = server.requestCount
            server.enqueue(MockResponse().setResponseCode(code).setBody("""{"error": "not_allowed"}"""))
            val finder = MissingSongFinder(http)
            assertTrue(finder.find(base, song).isNo)
            assertTrue(MissingSongs.closed)
            assertTrue(finder.find(base, MissingSong("Geyser", "Mitski")).isNo)
            assertEquals(before + 1, server.requestCount)
            MissingSongs.closed = false
        }
    }

    @Test
    fun aDeviceThatMayNotIsToldApartFromASongNobodyHas() {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error": "not_found"}"""))
        assertTrue(MissingSongFinder.allowed(base, http))
        assertEquals("GET /api/player/music/missing/none", server.takeRequest().let { "${it.method} ${it.path}" })
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error": "device_not_allowed"}"""))
        assertFalse(MissingSongFinder.allowed(base, http))
        server.enqueue(MockResponse().setResponseCode(500))
        assertFalse(MissingSongFinder.allowed(base, http))
    }

    @Test
    fun aRunOfSongsNobodyHasEndsWithTheQueue() {
        assertTrue(SkipOnError.passesOver(hasNext = true, passedInARow = 11, songs = 12))
        // every song was passed over once: a queue on repeat would go round for ever
        assertFalse(SkipOnError.passesOver(hasNext = true, passedInARow = 12, songs = 12))
        assertFalse(SkipOnError.passesOver(hasNext = false, passedInARow = 0, songs = 12))
        // a server that doesn't answer is given up on sooner
        assertTrue(SkipOnError.decide(errorCode = 0, hasNext = true, skippedInARow = 0, late = true))
        assertFalse(SkipOnError.decide(errorCode = 0, hasNext = true, skippedInARow = 9, late = true))
        assertFalse(SkipOnError.decide(errorCode = 0, hasNext = true, skippedInARow = 0))
    }

    @Test
    fun aRowOfAPlaylistIsLookedForUnlessItsHidden() {
        val row = PlaylistTrackItem(title = "Geyser", artist = "Mitski", unplayable = "missing", durationMs = 1000)
        assertEquals(MissingSong("Geyser", "Mitski", null, 1000), row.missing)
        assertNull(row.copy(unplayable = "explicit").missing)
        assertNull(row.copy(trackId = 4).missing)
        assertNull(row.copy(artist = "").missing)
    }
}
