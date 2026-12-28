package net.ssync.player

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LibraryPagingTest {
    private lateinit var server: MockWebServer
    private lateinit var client: PlayerApiClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        client = PlayerApiClient(baseUrl = server.url("/").toString().trimEnd('/'), pinnedAuthenticatedClient = OkHttpClient())
    }

    @After
    fun tearDown() = server.shutdown()

    private fun reply(body: String) = server.enqueue(MockResponse().setResponseCode(200).setBody(body))

    @Test
    fun `a short page the server says has a next one still has a next one`() = runTest {
        // the server pages first and hides explicit and hidden rows after: 2 of 40 can come back
        reply("""{"albums":[{"id":1,"title":"A"},{"id":2,"title":"B"}],"pagination":{"has_next":true}}""")
        val page = (client.fetchAlbumsPage(limit = 40, sort = "year_desc") as MusicApiResult.Success).data
        assertEquals(2, page.items.size)
        assertTrue(page.hasNext)
        val path = server.takeRequest().path!!
        assertTrue(path, path.contains("sort=year_desc") && path.contains("limit=40"))
    }

    @Test
    fun `an old server with no paging falls back to a full page`() = runTest {
        reply("""{"artists":[{"id":1,"name":"A"}]}""")
        assertFalse((client.fetchArtistsPage(limit = 40) as MusicApiResult.Success).data.hasNext)
        reply("""{"songs":[{"id":1,"title":"a"},{"id":2,"title":"b"}]}""")
        assertTrue((client.fetchSongsPage(limit = 2, sort = "artist") as MusicApiResult.Success).data.hasNext)
        server.takeRequest()
        assertTrue(server.takeRequest().path!!.contains("sort=artist"))
    }

    @Test
    fun `songs read has_next from their own pagination`() = runTest {
        reply("""{"songs":[{"id":1,"title":"a"}],"pagination":{"total_pages":1,"has_next":false}}""")
        assertFalse((client.fetchSongsPage(limit = 1) as MusicApiResult.Success).data.hasNext)
    }

    @Test
    fun `artists and songs say how many there are, unless the server stopped counting`() = runTest {
        reply("""{"artists":[{"id":1,"name":"A"}],"pagination":{"has_next":true,"total_count":31208}}""")
        assertEquals(31208, (client.fetchArtistsPage(limit = 1) as MusicApiResult.Success).data.total)
        reply("""{"songs":[{"id":1,"title":"a"}],"pagination":{"has_next":true,"total_count":312639,"total_capped":false}}""")
        assertEquals(312639, (client.fetchSongsPage(limit = 1) as MusicApiResult.Success).data.total)
        reply("""{"songs":[{"id":1,"title":"a"}],"pagination":{"has_next":true,"total_count":1000,"total_capped":true}}""")
        assertEquals(null, (client.fetchSongsPage(limit = 1) as MusicApiResult.Success).data.total)
    }

    @Test
    fun `an album with no title gets one, list and detail`() = runTest {
        reply("""{"albums":[{"id":1,"title":""},{"id":2,"title":"Kept"}],"pagination":{"has_next":false}}""")
        val titles = (client.fetchAlbums() as MusicApiResult.Success).data.map { it.title }
        assertEquals(listOf(UNTITLED_ALBUM, "Kept"), titles)
        reply("""{"album":{"id":1,"title":"  "}}""")
        assertEquals(UNTITLED_ALBUM, (client.fetchAlbumDetail(1) as MusicApiResult.Success).data.title)
    }
}
