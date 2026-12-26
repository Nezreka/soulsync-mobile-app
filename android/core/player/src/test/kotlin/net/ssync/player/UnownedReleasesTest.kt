package net.ssync.player

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** songs and releases that aren't in the library, on an album's and an artist's page (#2994) */
class UnownedReleasesTest {
    private lateinit var server: MockWebServer
    private lateinit var client: PlayerApiClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        client = PlayerApiClient(
            baseUrl = server.url("/").toString().trimEnd('/').replace("localhost", "127.0.0.1"),
            pinnedAuthenticatedClient = OkHttpClient(),
        )
    }

    @After
    fun tearDown() = server.shutdown()

    private fun answer(body: String) = server.enqueue(MockResponse().setResponseCode(200).setBody(body))

    private val album = LibAlbumDetail(id = 5, title = "Blue", primaryArtist = LibArtistRef(1, "Joni"))

    @Test
    fun aMissingSongIsLookedForByItsOwnArtists() {
        assertEquals(
            MissingSong("Carey", "Joni", "Blue", 180_000),
            album.lookedFor(LibTrack(id = 3, title = "Carey ", isMissing = true, duration = 180_000)),
        )
        // a compilation's album artist sings none of it
        val guests = listOf(LibArtistRef(2, "A"), LibArtistRef(3, "B"))
        assertEquals("A, B", album.lookedFor(LibTrack(title = "Duet", artists = guests))?.artist)
    }

    @Test
    fun aSongThatIsHereOrHasNoNameIsNotLookedFor() {
        assertNull(album.lookedFor(LibTrack(id = 2, title = "All I Want", fileCount = 1)))
        assertNull(album.lookedFor(LibTrack(title = "")))
        assertNull(album.copy(primaryArtist = null).lookedFor(LibTrack(title = "Carey")))
    }

    @Test
    fun anArtistsPageAsksForEverythingAndShowsWhatIsHereFirst() = runTest {
        answer(
            """{"artist":{"id":7,"name":"Joni","listing":{"status":"ready"},"albums":[
                {"id":9,"title":"Blue","origin":"discography","tracks_present":0},
                {"id":4,"title":"Hejira","origin":"library","tracks_present":3},
                {"id":6,"title":"Mingus","origin":"discography","tracks_present":2}]}}""",
        )
        val artist = (client.fetchArtistDetail(7, resolve = true) as MusicApiResult.Success).data
        assertEquals("/api/library/v2/artists/7?resolve=1", server.takeRequest().path)
        assertEquals(listOf("Hejira", "Mingus", "Blue"), artist.albums.map { it.title })
        assertEquals(listOf(true, true, false), artist.albums.map { it.isHere })
    }

    @Test
    fun anOlderServerSaysNothingAboutAListing() = runTest {
        answer("""{"artist":{"id":7,"name":"Joni","albums":[{"id":4,"title":"Hejira"}]}}""")
        val artist = (client.fetchArtistDetail(7) as MusicApiResult.Success).data
        assertEquals("/api/library/v2/artists/7", server.takeRequest().path)
        assertTrue(!artist.isListingPending && artist.albums.single().isHere)
    }

    @Test
    fun itAsksUntilTheListIsThereAndOnlyShowsThatOne() = runTest {
        repeat(2) { answer("""{"artist":{"id":7,"listing":{"status":"pending"}}}""") }
        answer("""{"artist":{"id":7,"listing":{"status":"ready"},"singles":[{"id":9,"origin":"discography"}]}}""")
        val shown = mutableListOf<LibArtistDetail>()
        client.pollArtistListing(7) { shown += it }
        assertEquals(3, server.requestCount)
        assertEquals(9, shown.single().singles.single().id)
    }

    @Test
    fun aServerThatNeverAnswersIsLeftAlone() = runTest {
        repeat(5) { answer("""{"artist":{"id":7,"listing":{"status":"pending"}}}""") }
        client.pollArtistListing(7, intervalMs = 10, maxWaitMs = 30) { error("nothing to show") }
        assertEquals(3, server.requestCount)
    }
}
