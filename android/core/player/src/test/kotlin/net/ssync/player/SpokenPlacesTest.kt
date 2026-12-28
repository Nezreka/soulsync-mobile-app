package net.ssync.player

import java.io.File
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** the place in a book, saved without the app */
class SpokenPlacesTest {
    @Test
    fun savedNowAndThenAndOnceAsItStops() {
        val clock = PlaceClock()
        assertFalse(clock.due(playing = false, now = 1_000))
        val saves = (2..40).filter { clock.due(playing = true, now = it * 1_000L) }
        assertEquals(listOf(17, 32), saves)
        assertTrue(clock.due(playing = false, now = 41_000))
        assertFalse(clock.due(playing = false, now = 60_000))
        // paused for an hour: it doesn't save the moment it goes on
        assertFalse(clock.due(playing = true, now = 3_600_000))
    }

    @Test
    fun theAppSavesItWhileItIsThere() {
        SpokenPlaces.appLooks(now = 100_000)
        assertTrue(SpokenPlaces.appIsThere(101_000))
        assertFalse(SpokenPlaces.appIsThere(106_000))
        assertTrue(SpokenPlaces.finished(96, 100))
        assertFalse(SpokenPlaces.finished(94, 100))
        assertFalse(SpokenPlaces.finished(94, 0))
    }

    @Test
    fun everyProfileHasItsOwn() {
        val dir = File.createTempFile("places", "").apply { delete() }
        val books = PlaceBooks(dir)
        books.of("1").put(place("A", 1_000).event("2026-12-27T10:00:00Z"))
        assertNull(books.of("2").of("audiobook", "A"))
        assertEquals("A", PlaceBooks(dir).of("1").all().single().itemId)
        books.clear()
        assertEquals(emptyList<OfflineSyncEvent>(), books.of("1").all())
        assertFalse(dir.exists())
    }

    @Test
    fun theAppHearsWhatItMissed() {
        val dir = File.createTempFile("places", "").apply { delete() }
        val missed = PlaceBooks(dir).missed
        SpokenPlaces.heard(place("A", 1_000).event("2026-12-27T10:00:00Z"), missed)
        SpokenPlaces.heard(place("A", 9_000).event("2026-12-27T10:00:09Z"), missed)
        val heard = mutableListOf<Double>()
        SpokenPlaces.listen(PlaceBooks(dir).missed) { heard += it.positionS }
        SpokenPlaces.heard(place("A", 12_000).event("2026-12-27T10:00:12Z"), missed)
        assertEquals(listOf(9.0, 12.0), heard)
        assertEquals(emptyList<OfflineSyncEvent>(), PlaceBooks(dir).missed.all())
        dir.deleteRecursively()
    }

    private fun place(id: String, ms: Long, done: Boolean = false) = SpokenPlace("audiobook", id, ms, 3_600_000, done, ProgressMeta(title = "Dune"))

    @Test
    fun whatTheServerDoesNotKnowYetSurvivesARestart() {
        val file = File.createTempFile("places", ".json").apply { delete() }
        val book = PlaceBook(file)
        assertEquals(emptyList<OfflineSyncEvent>(), book.all())
        book.put(place("A", 1_000).event("2026-12-27T10:00:00Z"))
        book.put(place("B", 5_000).event("2026-12-27T10:00:01Z"))
        book.put(place("A", 61_500).event("2026-12-27T10:01:00Z"))
        val again = PlaceBook(file)
        assertEquals(listOf("B" to 5.0, "A" to 61.5), again.all().map { it.itemId to it.positionS })
        assertEquals("progress", again.of("audiobook", "A")!!.kind)
        assertNull(again.of("podcast_episode", "A"))
        val sending = again.all()
        // it went on while the answer was on its way: that one still has to go
        again.put(place("A", 90_000, done = true).event("2026-12-27T10:02:00Z"))
        again.sent(sending)
        assertEquals(listOf("watched" to 90.0), PlaceBook(file).all().map { it.kind to it.positionS })
        again.sent(again.all())
        assertFalse(file.exists())
        file.writeText("{broken")
        assertEquals(emptyList<OfflineSyncEvent>(), PlaceBook(file).all())
        file.delete()
    }

    @Test
    fun theServerIsTold() {
        val server = MockWebServer().apply { start(java.net.InetAddress.getByName("127.0.0.1"), 0) }
        val base = "http://127.0.0.1:${server.port}"
        val client = PlaceClient(OkHttpClient())
        server.enqueue(MockResponse().setBody("{}"))
        assertTrue(client.save(base, place("B0", 61_500)))
        val put = server.takeRequest()
        assertEquals("PUT /api/player/progress", "${put.method} ${put.path}")
        val said = put.body.readUtf8()
        for (part in listOf("\"item_type\":\"audiobook\"", "\"item_id\":\"B0\"", "\"position_seconds\":61.5", "\"duration_seconds\":3600.0", "\"title\":\"Dune\"")) assertTrue(part, part in said)
        server.enqueue(MockResponse().setBody("{}"))
        assertTrue(client.sync(base, listOf(OfflineSyncEvent("progress", "audiobook", "B0", 61.5, 3600.0, "2026-12-27T10:00:00Z"))))
        val post = server.takeRequest()
        assertEquals("POST /api/player/offline/sync", "${post.method} ${post.path}")
        val events = kotlinx.serialization.json.Json.parseToJsonElement(post.body.readUtf8()).toString()
        assertTrue(events, events.startsWith("{\"device_id\":\"android-player\",\"events\":[{\"kind\":\"progress\"") && "\"at\":\"2026-12-27T10:00:00Z\"" in events)
        for (later in listOf(503, 401, 429)) {
            server.enqueue(MockResponse().setResponseCode(later))
            assertFalse(client.save(base, place("B0", 1)))
        }
        // a guest's isn't kept: asking again and again won't change that
        server.enqueue(MockResponse().setResponseCode(403))
        assertTrue(client.save(base, place("B0", 1)))
        server.shutdown()
        assertFalse(client.save(base, place("B0", 1)))
    }

    @Test
    fun thePictureIsOneEveryDeviceCanShow() {
        val home = "https://192-168-1-9.abc.example:8009"
        assertEquals("/api/audiobooks/library/B0/cover", PlaceKeeper.shown("$home/api/audiobooks/library/B0/cover", home))
        assertEquals("/api/image-proxy?u=x", PlaceKeeper.shown("https://old.example/api/image-proxy?u=x", home))
        assertEquals("https://shop.example/c.jpg", PlaceKeeper.shown("https://shop.example/c.jpg", home))
        assertNull(PlaceKeeper.shown("file:///data/x/api/1.jpg", home))
        assertNull(PlaceKeeper.shown(null, home))
    }

    @Test
    fun aBookIsKeptApartFromTheMusic() {
        fun song(type: String, url: String = "https://x/api/y") = SavedSong("1", url, marks = mapOf(QueueMarks.TYPE to type))
        assertTrue(SavedQueue.spoken(listOf(song("audiobook"))))
        assertTrue(SavedQueue.spoken(listOf(song("podcast_episode"), song("podcast_episode"))))
        assertFalse(SavedQueue.spoken(listOf(song("podcast_episode"), song("track"))))
        assertFalse(SavedQueue.spoken(listOf(song("audiobook", "https://x/api/friends/3/api/y"))))
        assertFalse(SavedQueue.spoken(emptyList()))
        val dir = File.createTempFile("queue", "").apply { delete() }
        val shelf = QueueShelf(dir)
        shelf.putSongs("1", "music")
        shelf.putSpoken("1", "book")
        assertEquals("music" to "book", shelf.songs("1") to shelf.spoken("1"))
        shelf.putSpoken("1", null)
        assertNull(shelf.spoken("1"))
        dir.deleteRecursively()
    }

    @Test
    fun theAppSaysThatItLooks() {
        val app = File("../../app/src/main/kotlin/net/ssync/app/player/PlaybackCoordinator.kt").readText()
        assertTrue(app.contains("SpokenPlaces.appLooks()"))
        val service = File("src/main/kotlin/net/ssync/player/SoulSyncPlaybackService.kt").readText()
        assertTrue(service.contains("places = PlaceKeeper(") && service.contains("it.follow()"))
        // and hears of it when a download went on without it
        assertTrue(File("../../app/src/main/kotlin/net/ssync/app/player/OfflineDownloads.kt").readText().contains("SpokenPlaces.listen("))
    }
}
