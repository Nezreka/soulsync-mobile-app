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

/** home's Favorite channels row: GET /api/player/guide/favorites/now, and its place on home */
class FavoriteChannelsNowTest {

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
    fun theFavoritesComeInTheServersShapeWithWhatsOnNow() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"success":true,"version":1,"base_s":"1800000000","total":1,"now":1800000300000,
                   "fields":["start","end","type","id","detail_id","title","subtitle","art","premiere"],
                   "channels":[{"id":"genre-comedy","number":7,"name":"Comedy","kind":"genre","blurb":"",
                   "music":false,"ordered":false,"art":["/a.jpg"],"now":0,
                   "programs":[[-600,1200,"movie","12",12,"Airplane!","",null,0]]}]}""",
            ),
        )
        val got = (client.fetchGuideFavoritesNow(6) as MusicApiResult.Success).data
        assertEquals("/api/player/guide/favorites/now?hours=6", server.takeRequest().path)
        assertEquals("1800000000", got.baseS)
        assertEquals(listOf("genre-comedy"), got.channels.map { it.id })
        assertEquals(0, got.channels.single().now)
    }

    @Test
    fun whileTheGuideBuildsItSaysSo() = runTest {
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{"success":true,"building":true,"retry_after":2,"channels":[]}"""))
        val got = (client.fetchGuideFavoritesNow() as MusicApiResult.Success).data
        assertTrue(got.building)
        assertTrue(got.channels.isEmpty())
    }

    @Test
    fun aScheduleChannelWithoutNowIsNone() {
        assertEquals(-1, GuideScheduleChannel(id = "x").now)
    }

    @Test
    fun theDefaultHomeHasItRightUnderTheLiveRow() {
        val ids = HomeLayout.defaultRows().map { it.id }
        assertEquals("favorite-channels", ids[ids.indexOf("live-guide") + 1])
        val row = HomeLayout.defaultRows().first { it.id == "favorite-channels" }
        assertEquals("wide", row.style)
        assertTrue(row.on)
    }
}
