package net.ssync.app.player

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.serialization.json.Json
import net.ssync.player.GuideScheduleAnswer
import net.ssync.player.PlayerApiClient
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** home's Favorite channels row: the server's answer as cards, only for favorites airing now */
class FavoriteChannelsRowTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val base = 1_800_000_000L

    private fun answer(body: String) = json.decodeFromString<GuideScheduleAnswer>(body)

    private val three = answer(
        """{"success":true,"base_s":"$base","total":3,"channels":[
          {"id":"genre-comedy","number":7,"name":"Comedy","kind":"genre","art":["/c.jpg"],"now":0,
           "programs":[[-600,1200,"movie","12",12,"Airplane!","","/a.jpg",0],[1200,3000,"movie","13",13,"Next","",null,0]]},
          {"id":"gone-quiet","number":9,"name":"Quiet","kind":"genre","art":[],"now":-1,"programs":[]},
          {"id":"kids","number":2,"name":"Kids","kind":"kids","art":["/k.jpg"],"now":0,
           "programs":[[0,600,"episode","5",null,"Bluey","S1E1",null,0]]}]}""",
    )

    private fun cards(a: GuideScheduleAnswer, atSec: Long): List<HomeLiveHighlight> =
        HomeFavoriteChannels.highlights(HomeFavoriteChannels.channels(a) { "https://s$it" }, atSec) { { _ -> } }

    @Test
    fun aCardForEachFavoriteAiringNowInTheirOrder() {
        val got = cards(three, base + 300)
        assertEquals(listOf("genre-comedy", "kids"), got.map { it.channelId })
        val first = got.first()
        assertEquals("Airplane!", first.programTitle)
        assertEquals("CH 7 · Comedy", first.programSubtitle)
        assertEquals("https://s/a.jpg", first.artworkUrl)
        assertEquals(0.5f, first.progressFraction, 0.001f)
        // no program art: the channel's own
        assertEquals("https://s/k.jpg", got[1].artworkUrl)
    }

    @Test
    fun noFavoritesBuildingOrNothingAiringIsNoRow() {
        assertTrue(cards(answer("""{"success":true,"base_s":"$base","channels":[]}"""), base).isEmpty())
        assertTrue(cards(answer("""{"success":true,"building":true,"channels":[]}"""), base).isEmpty())
        // after everything in the window: nothing on now, no card
        assertTrue(cards(three, base + 10_000).isEmpty())
    }

    @Test
    fun channelUpAndDownStayInTheRowItWasTunedFrom() {
        val now = System.currentTimeMillis() / 1000L
        fun channel(id: String) =
            """{"id":"$id","number":3,"name":"$id","kind":"type","art":[],"programs":[
               [-60,3000,"movie","1",1,"On $id","",null,0],[3000,6000,"movie","2",2,"Next on $id","",null,0]]}"""
        val live = HomeFavoriteChannels.channels(
            answer(
                """{"success":true,"base_s":"$now","channels":[
                   ${channel("type-movies")},${channel("pick-top")},${channel("season-christmas")}]}""",
            ),
        ) { it }
        val api = PlayerApiClient(baseUrl = "http://test.invalid", pinnedAuthenticatedClient = OkHttpClient())
        // nobody to report to: only what's tuned matters here
        val coordinator = PlaybackCoordinator(api, CoroutineScope(Job().apply { cancel() }), { null })
        tuneRowChannel(live.first(), api, coordinator) { live }
        assertEquals("type-movies", coordinator.activeItem?.channelId)
        assertEquals("On type-movies", coordinator.activeItem?.title)
        assertTrue(coordinator.positionMs >= 60_000L)
        assertEquals("Next on type-movies", coordinator.videoQueue[1].title)
        coordinator.surfLiveChannel(1)
        assertEquals("pick-top", coordinator.activeItem?.channelId)
        coordinator.surfLiveChannel(-2)
        assertEquals("season-christmas", coordinator.activeItem?.channelId)
        // the queue refills from the same row while the guide has nothing
        assertEquals(
            listOf("On pick-top", "Next on pick-top"),
            coordinator.liveChannelRefiller?.invoke("pick-top")?.map { it.title },
        )
    }

    @Test
    fun bothHomesDrawTheRowOnlyWithCards() {
        fun src(name: String) = File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")
        assertTrue(src("HomeScreen.kt").contains("row.id == HomeFavoriteChannels.ROW && favoriteChannels.isNotEmpty() -> {"))
        assertTrue(src("TvSpotlightHome.kt").contains("row.id == HomeFavoriteChannels.ROW && favoriteChannels.isNotEmpty() -> {"))
    }
}
