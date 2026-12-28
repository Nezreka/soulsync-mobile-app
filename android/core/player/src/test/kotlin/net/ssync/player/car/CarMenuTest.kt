package net.ssync.player.car

import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** the car's menus over a server that answers like the real one */
class CarMenuTest {
    private lateinit var server: MockWebServer
    private lateinit var menu: CarMenu
    private val asked = CopyOnWriteArrayList<String>()
    /** the start of a path to its answer. the longest one that fits wins, none is a 404 */
    private val answers = HashMap<String, String>()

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
        menu = CarMenu(PlayerApiClient("http://127.0.0.1:${server.port}", OkHttpClient()), CoroutineScope(SupervisorJob() + Dispatchers.IO), Random(1))
    }

    @After
    fun tearDown() = server.shutdown()

    private fun rows(id: String) = runBlocking { menu.rows(id) }
    private fun play(id: String) = runBlocking { menu.play(id) }
    private fun album(id: Int, title: String, here: Int = 9) = """{"id": $id, "title": "$title", "artist_name": "Bicep", "tracks_present": $here, "year": 2021}"""
    private val playlists = """{"success": true, "yours": [{"id": 3, "name": "Road trip", "track_count": 2},
        {"id": 1, "name": "Liked Songs", "liked": true, "track_count": 41}, {"id": 4, "name": "Empty", "track_count": 0}], "mirrored": []}"""
    private val channels = """{"channels": [{"id": "g:house", "name": "House", "kind": "genre", "tracks": [[8, "Glue", "Bicep", 200, 12], [9, "Opal", "Four Tet", 200, 13]]},
        {"id": "v:calm", "name": "Calm", "kind": "vibe", "tracks": [[7, "Weightless", "Marconi Union", 200, 14]]}]}"""

    @Test
    fun listenIsOneTapEach() {
        answers["/api/player/playlists"] = playlists
        answers["/api/player/music-channels"] = channels
        answers["/api/player/discover-playlists"] = """{"sections": [{"id": "made", "label": "Made for you", "playlists": [
            {"key": "daily_1", "name": "Daily Mix 1", "blurb": "Bicep and more", "track_count": 50, "cover_url": "/api/x/1.jpg"}, {"key": "none", "name": "Nothing", "track_count": 0}]}]}"""
        answers["/api/player/music/listening"] = """{"success": true, "recent": [{"album_id": 12, "title": "Isles", "artist": "Bicep"}],
            "heavy_rotation": [{"artist_id": 5, "name": "Bicep", "plays": 90}], "all_time_artists": []}"""
        val rows = rows("listen")
        assertEquals(
            listOf("shuffle", "shuffle:playlist:1", "play:album:12", "play:mix:daily_1", "radio:artist:5", "shuffle:channel:v:calm", "shuffle:channel:g:house"),
            rows.map { it.id },
        )
        assertTrue(rows.all { it.plays })
        assertEquals(listOf(null, null, "Jump back in", "Made for you", "Artist radio", "Moods", "Genres"), rows.map { it.group })
        assertEquals(listOf(null, null, "album/12", "cover//api/x/1.jpg", "artist/5", "album/14", "album/12"), rows.map { it.art })
        // and the ids it hands out are ones it plays: a channel's has a colon in it
        assertEquals(setOf(8, 9), play("shuffle:channel:g:house")!!.songs.map { it.id }.toSet())
    }

    @Test
    fun aPartTheServerHasntGotIsLeftOut() {
        answers["/api/player/playlists"] = playlists
        assertEquals(listOf("shuffle", "shuffle:playlist:1"), rows("listen").map { it.id })
    }

    @Test
    fun noAnswerAtAllIsSaidAndNotAnEmptyTab() {
        for (tab in listOf("listen", "playlists", "artists", "recent", "album:3")) {
            try {
                rows(tab)
                fail("$tab should have said there's no answer")
            } catch (_: NoAnswer) {
            }
        }
    }

    @Test
    fun aBigLibraryOpensByItsFirstLetter() {
        answers["/api/library/v2/artists?page=1&limit=200&sort=name"] = """{"artists": [{"id": 5, "name": "Bicep"}], "pagination": {"has_next": true}}"""
        answers["/api/library/v2/artists?page=1&limit=200&sort=name&letter=B"] = """{"artists": [{"id": 5, "name": "Bicep"}, {"id": 6, "name": "Bonobo"}], "pagination": {"has_next": true}}"""
        val letters = rows("artists")
        assertEquals(27, letters.size)
        assertEquals("artists:#" to "artists:Z", letters.first().id to letters.last().id)
        assertEquals(listOf("artist:5", "artist:6"), rows("artists:B").map { it.id })
        // "#" is a part of an address unless it's written as one
        answers["/api/library/v2/artists?page=1&limit=200&sort=name&letter=%23"] = """{"artists": [{"id": 9, "name": "2Pac"}], "pagination": {"has_next": false}}"""
        assertEquals(listOf("2Pac"), rows("artists:#").map { it.title })
    }

    @Test
    fun aSmallOneIsJustTheList() {
        answers["/api/library/v2/albums"] = """{"albums": [${album(12, "Isles")}, ${album(13, "Not here", here = 0)}], "pagination": {"has_next": false, "total_count": 2}}"""
        val rows = rows("albums")
        assertEquals(listOf("album:12"), rows.map { it.id })
        assertEquals("Bicep", rows[0].about)
        assertTrue(asked.single().contains("sort=title"))
    }

    @Test
    fun anArtistsPageHasWhatsHereAndWaysToHearIt() {
        answers["/api/library/v2/artists/5"] = """{"artist": {"id": 5, "name": "Bicep", "albums": [${album(12, "Isles")}, ${album(15, "Never got it", here = 0)}],
            "eps": [${album(16, "Stash")}], "singles": [], "appears_on": []}}"""
        val rows = rows("artist:5")
        assertEquals(listOf("shuffle:artist:5", "radio:artist:5", "top:5", "album:12", "album:16"), rows.map { it.id })
        assertEquals(listOf("Albums", "EPs"), rows.drop(3).map { it.group })
        assertFalse(rows[2].plays)
    }

    private fun isles() {
        answers["/api/library/v2/albums/12"] = """{"album": {"id": 12, "title": "Isles", "primary_artist": {"id": 5, "name": "Bicep"}, "tracks": [
            {"id": 1, "title": "Atlas", "file_count": 1, "file_status": "ok"}, {"id": 2, "title": "Cazenove", "is_missing": true},
            {"id": 3, "title": "Apricots", "file_count": 1, "artists": [{"id": 5, "name": "Bicep"}]}]}}"""
    }

    @Test
    fun aSongFromAnAlbumBringsTheRestOfIt() {
        isles()
        assertEquals(listOf("shuffle:album:12", "radio:album:12", "track:1@album:12", "track:3@album:12"), rows("album:12").map { it.id })
        val queue = play("track:3@album:12")!!
        assertEquals(listOf(1, 3), queue.songs.map { it.id })
        assertEquals(1, queue.start)
        assertNull(queue.foundFrom)
        assertEquals(CarSong(1, "Atlas", "Bicep", 12), queue.songs[0])
        assertEquals(listOf(1, 3), play("play:album:12")!!.songs.map { it.id })
        assertEquals(setOf(1, 3), play("shuffle:album:12")!!.songs.map { it.id }.toSet())
    }

    @Test
    fun aPlaylistAndAMixRememberWhereTheyreFrom() {
        answers["/api/player/playlists/3"] = """{"playlist": {"id": 3, "name": "Road trip", "songs": [
            {"title": "Glue", "artist": "Bicep", "track_id": 8, "album_id": 12}, {"title": "Gone", "artist": "Nobody"}, {"title": "Opal", "artist": "Four Tet", "track_id": 9}]}}"""
        answers["/api/player/discover-playlists/daily_1"] = """{"playlist": {"key": "daily_1", "name": "Daily Mix 1", "songs": [{"title": "Glue", "artist": "Bicep", "track_id": 8}]}}"""
        assertEquals(listOf("shuffle:playlist:3", "radio:playlist:3", "track:8@playlist:3", "track:9@playlist:3"), rows("playlist:3").map { it.id })
        assertEquals(CarQueue(listOf(CarSong(8, "Glue", "Bicep", 12), CarSong(9, "Opal", "Four Tet", null)), start = 1, playlist = 3), play("track:9@playlist:3"))
        assertEquals("daily_1", play("play:mix:daily_1")!!.mix)
        assertNull(play("play:mix:daily_1")!!.playlist)
    }

    @Test
    fun aSongOnItsOwnGoesOnWithSongsLikeIt() {
        answers["/api/library/v2/quick-search?q=glue"] = """{"success": true, "artists": [], "albums": [], "songs": [{"id": 8, "title": "Glue", "artist_name": "Bicep", "album_id": 12}]}"""
        answers["/api/player/music/radio/8"] = """{"kind": "sonic", "seed": null, "tracks": [{"track_id": 8, "title": "Glue"}, {"track_id": 9, "title": "Opal", "artist": "Four Tet"}]}"""
        assertEquals(listOf("track:8"), runBlocking { menu.search("glue") }.map { it.id })
        val queue = play("track:8")!!
        assertEquals(listOf(8, 9), queue.songs.map { it.id })
        assertEquals("Glue", queue.songs[0].title)
        assertEquals(1, queue.foundFrom)
        // no radio on this server: the song still plays
        answers.remove("/api/player/music/radio/8")
        assertEquals(listOf(8), play("track:8")!!.songs.map { it.id })
    }

    @Test
    fun anArtistShufflesWithoutAnEnd() {
        answers["/api/library/v2/songs/shuffle"] = """{"songs": [{"id": 8, "title": "Glue"}], "seed": "s1", "next": "77"}"""
        val queue = play("shuffle:artist:5")!!
        assertTrue(asked.last().contains("&artist=5"))
        assertEquals("77", queue.spot!!.after)
        assertEquals(mapOf("artist" to "5"), queue.spot!!.view)
        assertEquals(emptyMap<String, String>(), play("shuffle")!!.spot!!.view)
    }

    @Test
    fun aRadioIsFoundFromItsFirstSongAndAnOldServerShufflesInstead() {
        isles()
        answers["/api/player/music/radio/album/12"] = """{"kind": "sonic", "seed": {"track_id": 1, "title": "Atlas"}, "tracks": [{"track_id": 9, "title": "Opal"}]}"""
        assertEquals(CarQueue(listOf(CarSong(1, "Atlas", "", null), CarSong(9, "Opal", "", null)), foundFrom = 0), play("radio:album:12"))
        answers.remove("/api/player/music/radio/album/12")
        assertEquals(setOf(1, 3), play("radio:album:12")!!.songs.map { it.id }.toSet())
    }

    @Test
    fun somethingSaidOutLoud() {
        answers["/api/library/v2/quick-search?q=isles%20by%20bicep"] = """{"artists": [], "albums": [], "songs": []}"""
        answers["/api/library/v2/quick-search?q=isles&"] = """{"artists": [], "albums": [${album(12, "Isles")}], "songs": [{"id": 4, "title": "Isles of Wonder", "artist_name": "Someone"}]}"""
        isles()
        assertEquals(listOf(1, 3), runBlocking { menu.asked(CarAsk("isles by bicep")) }!!.songs.map { it.id })
    }

    @Test
    fun aRowThatsGoneSaysSo() {
        answers["/api/player/playlists/3"] = """{"playlist": {"id": 3, "name": "Road trip", "songs": []}}"""
        assertEquals(listOf("again:playlist:3"), rows("playlist:3").map { it.id })
        assertNull(play("play:playlist:3"))
        assertNull(play("whatever"))
        assertNull(play("again:playlist:3"))
    }
}
