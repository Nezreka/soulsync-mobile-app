package net.ssync.player

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** the calls behind what plays next, against this server's answers and an older one's */
class MusicNextClientTest {
    private lateinit var server: MockWebServer
    private lateinit var next: MusicNextClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        next = MusicNextClient(server.url("/").toString(), OkHttpClient())
    }

    @After
    fun tearDown() = server.shutdown()

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    private fun asked(): String = server.takeRequest().path.orEmpty()

    @Test
    fun aRadioThatGoesOnSaysWhatWasHeardAndWhatItHad() = runTest {
        answer("""{"success": true, "kind": "sonic", "seed": null, "tracks": [{"track_id": 9, "title": "Kyoto"}]}""")
        val got = next.radio(7, recent = listOf(7, 6, 5, 4, 3, 2), exclude = (1..300).toList()).orNull()
        assertEquals(listOf(9), got?.tracks?.map { it.id })
        val path = asked()
        assertEquals("/api/player/music/radio/7?count=50&recent=7,6,5,4,3&exclude=" + (51..300).joinToString(","), path)
    }

    @Test
    fun aRadioFromAnAlbumArtistOrPlaylist() = runTest {
        for (set in RadioSet.entries) {
            answer("""{"success": true, "kind": "sonic", "seed": {"track_id": 3, "title": "Opener"}, "tracks": []}""")
            assertEquals("Opener", next.radio(set, 12).orNull()?.seed?.title)
        }
        assertEquals("/api/player/music/radio/album/12?count=50", asked())
        assertEquals("/api/player/music/radio/artist/12?count=50", asked())
        assertEquals("/api/player/music/radio/playlist/12?count=50", asked())
    }

    @Test
    fun theWaysTheDjPicksAreTheServers() = runTest {
        answer("""{"success": true, "queue_max": 8, "modes": [{"id": "bridge", "name": "Bridge", "holds": false, "about": "Leads from one to the next."},
            {"id": "era", "name": "Same years", "holds": true, "about": ""}, {"id": "", "name": "x"}, 5]}""")
        assertEquals(
            listOf(DjMode("bridge", "Bridge", "Leads from one to the next.", holds = false), DjMode("era", "Same years", "", holds = true)),
            next.djModes().orNull(),
        )
        assertEquals("/api/player/music/dj", asked())
    }

    @Test
    fun theDjIsToldTheQueueAndSaysWhereEachSongGoes() = runTest {
        answer("""{"success": true, "mode": "bridge", "holds": false, "planned": 2, "reason": null, "message": null, "picks": [
            {"at": 0, "mode": "bridge", "track": {"track_id": 9, "title": "Kyoto", "artist": "Phoebe", "album_id": 4}}, {"at": 1, "mode": "twin", "track": null}]}""")
        answer("""{"success": true, "mode": "artist", "holds": true, "picks": [], "planned": 0, "reason": "no_more", "message": "Nothing else fits."}""")
        val got = next.dj(DjAsk("bridge", queue = listOf(1, 2, 3), recent = listOf(8, 7), exclude = listOf(5))).orNull()!!
        assertEquals(listOf(9), got.picks.map { it.song.id })
        assertEquals(DjAnswer(got.picks, 2, null, null), got)
        assertEquals("/api/player/music/dj/bridge?queue=1,2,3&recent=8,7&exclude=5", asked())
        assertEquals(DjAnswer(emptyList(), 0, "no_more", "Nothing else fits."), next.dj(DjAsk("artist", queue = listOf(1), last = true, start = 6, count = 5)).orNull())
        assertEquals("/api/player/music/dj/artist?queue=1&last=1&start=6&count=5", asked())
    }

    @Test
    fun aServerWithoutTheRouteOrThatWontLetADeviceInSaysSo() = runTest {
        answer("<html>not found</html>", 404)
        answer("""{"error": "device_not_allowed"}""", 403)
        assertEquals(Reply.Refused(404), next.radio(RadioSet.ALBUM, 12))
        assertEquals(Reply.Refused(403, "device_not_allowed"), next.radio(RadioSet.ALBUM, 12))
        server.shutdown()
        assertEquals(Reply.Unreachable, next.radio(7))
    }

    @Test
    fun theOrderBySoundIsAskedForTheQueuesSongs() = runTest {
        answer("""{"success": true, "track_ids": [7, 4, 9, 4], "metrics": {"tracks": 3}}""")
        assertEquals(Reply.Ok(listOf(7, 4, 9, 4)), next.flow(listOf(7, 9, 4, 4), seed = 7))
        val asked = server.takeRequest()
        assertEquals("POST /api/analysis/automix/flow", "${asked.method} ${asked.path}")
        assertEquals("""{"track_ids":[7,9,4,4],"seed_track_id":7}""", asked.body.readUtf8())
        // the song playing isn't in the library: no song to start from
        answer("""{"success": true, "track_ids": []}""")
        assertEquals(Reply.Ok(emptyList<Int>()), next.flow(listOf(9, 4), seed = null))
        assertEquals("""{"track_ids":[9,4]}""", server.takeRequest().body.readUtf8())
        answer("""{"success": false, "error": "No track IDs provided"}""", 400)
        assertEquals(Reply.Refused(400, "No track IDs provided"), next.flow(emptyList(), null))
    }

    @Test
    fun anotherWayThereLeavesOutTheLastOne() = runTest {
        answer("""{"success": true, "kind": "adventure", "reason": null, "tracks": [{"track_id": 7, "title": "a"}, {"track_id": 9, "title": "b"}]}""")
        answer("""{"success": true, "kind": "none", "reason": "not_analysed", "tracks": []}""")
        assertEquals(2, next.adventure(7, 9, steps = 20).orNull()?.tracks?.size)
        assertEquals("not_analysed", next.adventure(7, 9, steps = 8, avoid = listOf(1, 2)).orNull()?.reason)
        assertEquals("/api/player/music/adventure?from=7&to=9&steps=20", asked())
        assertEquals("/api/player/music/adventure?from=7&to=9&steps=8&avoid=1,2", asked())
    }

    @Test
    fun aShuffleStartsAndGoesOnWhereItLeftOff() = runTest {
        answer("""{"success": true, "songs": [{"id": 4, "title": "x"}], "seed": "abc", "next": "5.31"}""")
        answer("""{"success": true, "songs": [{"id": 5, "title": "y"}], "seed": "abc", "next": null}""")
        val first = next.startShuffle(mapOf("search" to "guns & roses", "letter" to "")).orNull()!!
        assertEquals(listOf(4), first.songs.map { it.id })
        assertEquals("5.31", first.spot.after)
        val more = next.moreShuffled(first.spot).orNull()!!
        assertNull(more.spot.after)
        assertEquals("/api/library/v2/songs/shuffle?count=100&after=0&search=guns%20%26%20roses", asked())
        assertEquals("/api/library/v2/songs/shuffle?count=50&after=5.31&seed=abc&search=guns%20%26%20roses", asked())
        // every song had its turn: another round, with a seed of its own
        answer("""{"success": true, "songs": [{"id": 6, "title": "z"}], "seed": "def", "next": "1.1"}""")
        assertEquals("def", next.moreShuffled(more.spot).orNull()?.spot?.seed)
        assertEquals("/api/library/v2/songs/shuffle?count=50&after=0&search=guns%20%26%20roses", asked())
    }

    @Test
    fun aRoundThatEndedOnItsLastSongStartsAnother() = runTest {
        answer("""{"success": true, "songs": [], "seed": "abc", "next": null}""")
        answer("""{"success": true, "songs": [{"id": 6, "title": "z"}], "seed": "def", "next": "1.1"}""")
        val got = next.moreShuffled(ShuffleSpot(emptyMap(), "abc", "9.9")).orNull()
        assertEquals(listOf(6), got?.songs?.map { it.id })
    }

    @Test
    fun anOlderServersShuffleIsNotTakenForAnEndlessOne() = runTest {
        // it ignores the filters and after, and says neither seed nor next
        answer("""{"success": true, "songs": [{"id": 4, "title": "x"}]}""")
        assertEquals(Reply.Ok(null), next.startShuffle(mapOf("artist" to "7")))
    }
}
