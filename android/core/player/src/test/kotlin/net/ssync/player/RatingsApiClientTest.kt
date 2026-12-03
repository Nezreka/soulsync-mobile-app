package net.ssync.player

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RatingsApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var api: RatingsApiClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        api = RatingsApiClient(server.url("/").toString(), OkHttpClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun ok(body: String) = server.enqueue(MockResponse().setResponseCode(200).setBody(body))

    private fun sentJson(): JsonObject = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject

    @Test
    fun readsATitlesRatingScoreAndCan() = runTest {
        ok(
            """{"success":true,"item_type":"movie","item_id":"7","rating":4.5,
               "server":{"average":4.25,"count":4,"distribution":{"4":2,"4.5":1,"5":1}},
               "reviews":3,"can":{"rate":true,"review":true,"words":false,"moderate":false}}""",
        )
        val got = (api.fetchRating("movie", "7") as MusicApiResult.Success).data
        assertEquals("/api/player/ratings/movie/7", server.takeRequest().path)
        assertEquals(4.5, got.rating!!, 0.0)
        assertEquals(4, got.server.count)
        assertEquals(2, got.server.distribution["4"])
        assertTrue(got.can.rate)
        assertFalse(got.can.words)
    }

    @Test
    fun aGuestGetsNoRatingAndNoPowers() = runTest {
        ok("""{"success":true,"rating":null,"server":{"average":null,"count":0,"distribution":{}},"reviews":0,"can":{"rate":false,"review":false,"words":false,"moderate":false}}""")
        val got = (api.fetchRating("album", "12") as MusicApiResult.Success).data
        assertNull(got.rating)
        assertNull(got.server.average)
        assertFalse(got.can.rate)
    }

    @Test
    fun setsAHalfStarWithMetaAndClearsWithZero() = runTest {
        ok("""{"success":true,"rating":3.5,"server":{"average":3.5,"count":1,"distribution":{"3.5":1}}}""")
        ok("""{"success":true,"rating":null,"server":{"average":null,"count":0,"distribution":{}}}""")
        val saved = (api.setRating("youtube", "abc", 3.5, RateMeta(title = "Live", href = "/player/youtube/x")) as MusicApiResult.Success).data
        val first = server.takeRequest()
        assertEquals("PUT", first.method)
        assertEquals("/api/player/ratings/youtube/abc", first.path)
        val body = Json.parseToJsonElement(first.body.readUtf8()).jsonObject
        assertEquals("3.5", body["rating"]!!.jsonPrimitive.content)
        assertEquals("Live", body["meta"]!!.jsonObject["title"]!!.jsonPrimitive.content)
        assertEquals(3.5, saved.rating!!, 0.0)

        val cleared = (api.setRating("youtube", "abc", null) as MusicApiResult.Success).data
        assertEquals("0.0", sentJson()["rating"]!!.jsonPrimitive.content)
        assertNull(cleared.rating)
    }

    @Test
    fun readsReviewsWithMineApartRepliesAndReactions() = runTest {
        ok(
            """{"success":true,"mine":{"id":9,"note_id":30,"profile_id":1,"profile":{"name":"Ada"},"body":"loved it","spoiler":false,"shared":false,"mine":true,"created_at":1700000000,"rating":5,"helpful":0,"my_helpful":false,"reactions":{},"my_reactions":[],"replies":[]},
               "reviews":[{"id":4,"note_id":31,"profile_id":2,"profile":{"name":"Bo","avatar_color":"#ff0000"},"body":"the ending","spoiler":true,"shared":true,"mine":false,"created_at":1700000100,"edited_at":1700000200,"rating":4.5,"helpful":3,"my_helpful":true,"friend":true,"reactions":{"fire":2},"my_reactions":["fire"],
                 "replies":[{"id":50,"body":"same","profile":{"name":"Cam"},"created_at":1700000300,"mine":false,"reactions":{"joy":1},"my_reactions":[]}]}],
               "total":1,"rating":5,"server":{"average":4.75,"count":2,"distribution":{"4.5":1,"5":1}},
               "can":{"rate":true,"review":true,"words":true,"moderate":true},"sort":"helpful"}""",
        )
        val page = (api.fetchReviews("movie", "7", "helpful") as MusicApiResult.Success).data
        assertEquals("/api/player/reviews/movie/7?sort=helpful", server.takeRequest().path)
        assertEquals(9, page.mine!!.id)
        assertFalse(page.mine!!.shared)
        val r = page.reviews.single()
        assertTrue(r.spoiler)
        assertTrue(r.friend)
        assertEquals(2, r.reactions["fire"])
        assertEquals(listOf("fire"), r.myReactions)
        assertEquals("Cam", r.replies.single().profile!!.name)
        assertEquals(1700000200.0, r.editedAt!!, 0.0)
        assertTrue(page.can.moderate)
    }

    @Test
    fun savesAReviewSendingOnlyWhatChanged() = runTest {
        ok("""{"success":true,"review":{"id":9,"body":"new words","mine":true,"shared":true},"rating":4,"server":{"average":4,"count":1,"distribution":{"4":1}}}""")
        val saved = (api.saveReview("episode", "3", rating = 4.0, body = "new words", spoiler = true) as MusicApiResult.Success).data
        val req = server.takeRequest()
        assertEquals("PUT", req.method)
        assertEquals("/api/player/reviews/episode/3", req.path)
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals(setOf("rating", "body", "spoiler"), body.keys)
        assertEquals("new words", saved.review!!.body)
    }

    @Test
    fun aKidsWordsAreRefusedInTheServersOwnWords() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(403)
                .setBody("""{"success":false,"error":"stars_only","message":"Reviews on this profile are stars only."}"""),
        )
        val got = api.saveReview("movie", "7", rating = 4.0, body = "hi")
        assertEquals("Reviews on this profile are stars only.", (got as MusicApiResult.Error).message)
    }

    @Test
    fun helpfulReactReplyAndDeleteHitTheirRoutes() = runTest {
        ok("""{"success":true,"helpful":4,"my_helpful":true}""")
        ok("""{"success":true,"reactions":{"heart":1},"my_reactions":["heart"]}""")
        ok("""{"success":true,"reply":{"id":77,"body":"agreed","mine":true}}""")
        ok("""{"success":true}""")

        val h = (api.toggleHelpful(4) as MusicApiResult.Success).data
        assertEquals("/api/player/review/4/helpful", server.takeRequest().path)
        assertEquals(4, h.helpful)
        assertTrue(h.myHelpful)

        val rx = (api.react(4, "heart") as MusicApiResult.Success).data
        val reactReq = server.takeRequest()
        assertEquals("/api/player/review/4/react", reactReq.path)
        assertTrue(reactReq.body.readUtf8().contains("\"emoji\":\"heart\""))
        assertEquals(listOf("heart"), rx.myReactions)

        val reply = (api.reply(4, "agreed") as MusicApiResult.Success).data
        assertEquals("/api/player/review/4/replies", server.takeRequest().path)
        assertEquals(77, reply!!.id)

        assertTrue(api.deleteReview(4) is MusicApiResult.Success)
        val del = server.takeRequest()
        assertEquals("DELETE", del.method)
        assertEquals("/api/player/review/4", del.path)
    }

    @Test
    fun promptAsksOnlyWhenTheServerSaysSo() = runTest {
        ok("""{"success":true,"ask":true,"item_type":"movie","item_id":"7","title":"Heat","artwork":"/api/video/poster/movie/7","href":"/player/movies/7"}""")
        ok("""{"success":true,"ask":false}""")
        server.enqueue(MockResponse().setResponseCode(500))

        val yes = api.prompt("movie", "7", RateMeta(title = "Heat"))
        val req = server.takeRequest()
        assertEquals("/api/player/ratings/prompt", req.path)
        val sent = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals("movie", sent["item_type"]!!.jsonPrimitive.content)
        assertTrue(yes.ask)
        assertEquals("Heat", yes.title)

        assertFalse(api.prompt("movie", "8").ask)
        server.takeRequest()
        // a broken server never asks
        assertFalse(api.prompt("movie", "9").ask)
    }

    @Test
    fun thePlayersEndAsksWithAtEnd() = runTest {
        ok("""{"success":true,"ask":true,"item_type":"episode","item_id":"3","title":"Pilot"}""")
        ok("""{"success":true,"ask":false}""")
        assertTrue(api.prompt("episode", "3", RateMeta(title = "Pilot"), atEnd = true).ask)
        assertEquals(true, sentJson()["at_end"]!!.jsonPrimitive.content.toBoolean())
        // the rate-it card doesn't send it
        api.prompt("episode", "4")
        assertNull(sentJson()["at_end"])
    }

    @Test
    fun readsYourRatingsListAndRecentReviews() = runTest {
        ok("""{"success":true,"total":2,"counts":{"movie":1,"track":1},"ratings":[{"item_type":"movie","item_id":"7","rating":4,"rated_at":1700000000,"title":"Heat","subtitle":"1995","href":"/player/movies/7","review":{"id":9,"body":"great","spoiler":false,"shared":true}},{"item_type":"track","item_id":"5","rating":3,"rated_at":1690000000,"title":"Song","review":null}]}""")
        ok("""{"success":true,"reviews":[{"id":4,"profile":{"name":"Bo"},"item_type":"movie","item_id":"7","body":"","spoiler":true,"rating":4.5,"created_at":1700000000,"title":{"title":"Heat","subtitle":"1995","artwork":"/a.jpg","href":"/player/movies/7"}}]}""")

        val mine = (api.fetchMine(kind = "movie", sort = "rating") as MusicApiResult.Success).data
        val path = server.takeRequest().path!!
        assertTrue(path.startsWith("/api/player/ratings?sort=rating"))
        assertTrue(path.contains("kind=movie"))
        assertEquals(2, mine.total)
        assertEquals(1, mine.counts["track"])
        assertEquals("great", mine.ratings.first().review!!.body)
        assertNull(mine.ratings[1].review)

        val recent = (api.fetchRecent() as MusicApiResult.Success).data
        assertEquals("/api/player/reviews/recent?limit=20", server.takeRequest().path)
        assertEquals("Heat", recent.single().title.title)
        assertTrue(recent.single().spoiler)
    }

    @Test
    fun lookupPostsKindAndIds() = runTest {
        ok("""{"success":true,"item_type":"album","mine":{"3":4.5},"server":{"3":{"average":4.0,"count":2}}}""")
        val got = (api.lookup("album", listOf("3", "4")) as MusicApiResult.Success).data
        val sent = sentJson()
        assertEquals("album", sent["item_type"]!!.jsonPrimitive.content)
        assertEquals(4.5, got.mine["3"]!!, 0.0)
        assertEquals(2, got.server["3"]!!.count)
    }

    @Test
    fun aRevokedDeviceSaysSo() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"device_revoked"}"""))
        val got = api.fetchRating("movie", "1")
        // either revoked or signed out, never a crash or a success
        assertTrue(got is MusicApiResult.DeviceRevoked || got is MusicApiResult.Error)
    }

    @Test
    fun socialPrefsCarryTheRatePromptSwitch() = runTest {
        val client = PlayerApiClient(server.url("/").toString().trimEnd('/'), OkHttpClient())
        ok("""{"success":true,"prefs":{"see":"everyone","tell_sender":true,"rate_prompt":false}}""")
        val prefs = (client.saveSocialPrefs(ratePrompt = false) as MusicApiResult.Success).data
        val req = server.takeRequest()
        assertEquals("/api/player/social/prefs", req.path)
        assertEquals("""{"rate_prompt":false}""", req.body.readUtf8())
        assertFalse(prefs.ratePrompt)
    }

    @Test
    fun aYoutubeRatingSendsItsChannel() = runTest {
        ok("""{"success":true,"rating":4,"server":{"average":4,"count":1,"distribution":{"4":1}}}""")
        api.setRating("youtube", "abc", 4.0, RateLinks.meta("youtube", "abc", "Live", null, null, "UC1"))
        val meta = sentJson()["meta"]!!.jsonObject
        assertEquals("UC1", meta["parent_id"]!!.jsonPrimitive.content)
        assertEquals("/player/youtube/UC1?video=abc", meta["href"]!!.jsonPrimitive.content)
    }

    @Test
    fun yourRatingsReadAYoutubeRowsChannel() = runTest {
        ok("""{"success":true,"total":1,"counts":{"youtube":1},"ratings":[{"item_type":"youtube","item_id":"abc","rating":4,"rated_at":1,"title":"Live","href":"/player/youtube","parent_id":"UC1"}]}""")
        val row = (api.fetchMine() as MusicApiResult.Success).data.ratings.single()
        assertEquals("UC1", row.parentId)
    }

    @Test
    fun aServerWithoutRatingsSaysSoNotAPlain404() = runTest {
        // an older server: the route itself is missing, flask answers its own html 404
        server.enqueue(MockResponse().setResponseCode(404).setBody("<!doctype html><title>404 Not Found</title>"))
        assertEquals(RatingsApiClient.NOT_ON_SERVER, (api.fetchRating("movie", "7") as MusicApiResult.Error).message)
        // a title this profile can't see is the server's own json 404: that's not "no ratings here"
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"success":false,"error":"not_found","message":"Nothing here."}"""))
        assertEquals("Nothing here.", (api.fetchRating("movie", "8") as MusicApiResult.Error).message)
    }
}
