package net.ssync.player.social

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import net.ssync.player.Reply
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

/** the answers of soulsync's social and catalog routes, as they come */
class SocialClientTest {
    private lateinit var server: MockWebServer
    private lateinit var social: SocialClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        social = SocialClient(server.url("/").toString(), OkHttpClient())
    }

    @After
    fun tearDown() = server.shutdown()

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    private fun asked(): String = server.takeRequest().run { "$method $path ${body.readUtf8()}".trim() }

    @Test
    fun `everybody at once, and what a handle is to you`() = runTest {
        answer(
            """{"profile": {"profile_id": 1, "handle": "me", "display_name": "Me", "enabled": true, "friend_code": "SS-AB12-CD34", "visibility": "public",
                 "template_id": "paper", "accent": null, "avatar_color": "#223344"},
               "household": [{"profile_id": 2, "handle": "kit", "display_name": "Kit", "source": "household", "presence": null, "stats_snapshot": null, "taste_match": null}],
               "friends": [{"profile_id": "f1", "handle": "ada", "display_name": "", "bio": "hi", "taste_match": 71.6,
                 "presence": {"track_title": "Low Tide", "artist_name": "The Quiet Harbour", "paused": false, "updated_at": 1000.5, "duration_ms": 200000, "position_ms": 60000},
                 "stats_snapshot": {"period_30d": {"minutes": 95.5, "play_count": 40, "top_artists": [{"name": "X", "play_count": 9, "mbid": null}], "top_genres": [{"name": "Rock", "share": 0.4}]}}}],
               "incoming": [{"friendship_id": "9", "profile": {"handle": "bo"}, "created_at": 1}], "outgoing": [], "blocked": [],
               "baselines_telemetry": null, "listening": "own", "configured": true, "trouble": null}""",
        )
        val o = (social.overview() as Reply.Ok).data
        assertEquals("GET /api/social/overview", asked())
        assertTrue(o.on)
        assertEquals("SS-AB12-CD34", o.profile?.code)
        assertEquals("a page without a name goes by its handle", "@ada", o.friends[0].name)
        assertEquals(listOf(PlayedSpan.MONTH), o.friends[0].stats?.spans)
        assertEquals(listOf(Tie.YOU, Tie.HOUSE, Tie.FRIEND, Tie.ASKS, Tie.NONE), listOf("me", "kit", "ada", "bo", "zed").map(o::knows))
        assertEquals(listOf("ada"), o.listening(1_000_500 + 60_000).map { it.handle })
        assertEquals("five minutes later that's old", emptyList<Person>(), o.listening(1_000_500 + 6 * 60_000))
    }

    @Test
    fun `where they are in a song, whatever clock said so`() {
        val p = Presence("a", "b", durationMs = 200_000, positionMs = 60_000)
        val said = 1_790_000_000_000
        for (time in listOf(JsonPrimitive(said), JsonPrimitive(said / 1000), JsonPrimitive("2026-09-21T14:13:20Z"), JsonPrimitive("2026-09-21T16:13:20+02:00"))) {
            assertTrue("$time", p.copy(updatedAt = time).isOn(said + 5_000))
            assertEquals("$time", 65_000, p.copy(updatedAt = time).placeAt(said + 5_000))
        }
        val now = p.copy(updatedAt = JsonPrimitive(said))
        assertEquals("paused stays", 60_000, now.copy(paused = true).placeAt(said + 50_000))
        assertEquals("never past the end", 200_000, now.placeAt(said + 290_000))
        assertFalse("a clock ten minutes ahead doesn't pin it there", now.isOn(said - 600_000))
        assertFalse(p.copy(updatedAt = JsonPrimitive("yesterday")).isOn(said))
        assertFalse(p.isOn(said))
    }

    @Test
    fun `every button asks its own route`() = runTest {
        repeat(7) { answer("""{"ok": true, "playlist_id": 5, "name": "Me + Ada", "track_count": 40, "owned_count": 31}""") }
        social.ask("ada"); social.askByCode("SS-1"); social.answer("9", "accept"); social.takeBack("9"); social.unfriend("ada")
        val blend = (social.blend("ada") as Reply.Ok).data
        social.sync(3)
        assertEquals(
            listOf(
                """POST /api/social/friends/request {"target_handle":"ada"}""",
                """POST /api/social/friends/request {"target_code":"SS-1"}""",
                """POST /api/social/friends/respond {"friendship_id":"9","action":"accept"}""",
                """POST /api/social/friends/remove {"friendship_id":"9"}""",
                """POST /api/social/friends/remove {"target_handle":"ada"}""",
                """POST /api/social/blend {"target_handle":"ada"}""",
                "POST /api/playlist-follows/3/sync {}",
            ),
            List(7) { asked() },
        )
        assertEquals(Blend(5, "Me + Ada", 40, 31), blend)
        answer("""{"ok": false, "error": "that code isn't anybody's", "message": "that code isn't anybody's"}""", 502)
        assertEquals(Reply.Refused(502, "that code isn't anybody's"), social.askByCode("SS-2"))
    }

    @Test
    fun `your own page, read and saved`() = runTest {
        answer("""{"profile": {"handle": "me", "display_name": "Me", "enabled": true, "visibility": "public", "show_now_playing": true, "show_top_plays": false, "accent": null}, "listening": "shared", "configured": true}""")
        val o = (social.overview() as Reply.Ok).data
        val page = o.profile!!
        assertEquals("shared", o.listening)
        assertEquals("public true false true", "${page.visibility} ${page.showsPlaying} ${page.showsMost} ${page.showsPlaylists}")
        asked()
        answer("""{"ok": true, "sent": false, "code": "metasync_not_configured", "message": "no MetaSync here", "look_waits": false, "profile": {"handle": "me.too", "display_name": "Me", "enabled": true}}""")
        val saved = (social.save(page.copy(handle = " @Me.Too ", displayName = " Me ", bio = "hi\n", template = "paper")) as Reply.Ok).data
        assertEquals(
            """POST /api/social/profile/save {"enabled":true,"handle":"me.too","display_name":"Me","bio":"hi","avatar_data_url":"","avatar_color":"","template_id":"paper","accent":null,"visibility":"public","show_now_playing":true,"show_top_plays":false,"show_playlists":true}""",
            asked(),
        )
        assertEquals("me.too", saved.profile?.handle)
        assertFalse(saved.sent)
        answer("""{"ok": false, "error": "that handle is taken", "message": "that handle is taken"}""", 409)
        assertEquals(Reply.Refused(409, "that handle is taken"), social.save(page))
        asked()
        answer("""{"ok": true, "profile": {"handle": "me"}}""")
        assertEquals(Reply.Ok(Unit), social.newCode())
        assertEquals("POST /api/social/profile/rotate-code {}", asked())
        answer("""{"ok": true}""")
        assertEquals(Reply.Ok(Unit), social.deletePage())
        assertEquals("POST /api/social/profile/delete {}", asked())
        answer("""{"error": "device_not_allowed", "message": "Paired devices can't use this."}""", 403)
        assertEquals(Reply.Refused(403, "Paired devices can't use this."), social.deletePage())
    }

    @Test
    fun `a page the server would refuse isn't sent`() {
        val page = OwnPage("robin", "Robin")
        for (good in listOf("abc", "@Robin", "a.b-c_d", "0x9", "a".repeat(24))) assertNull(good, page.copy(handle = good).problem)
        for (bad in listOf("", "ab", "a".repeat(25), ".robin", "robin.", "ro bin", "ro/bin", "rö-bin", "ro..bin")) assertTrue(bad, page.copy(handle = bad).problem != null)
        assertEquals("Your page needs a name.", page.copy(displayName = "  ").problem)
    }

    @Test
    fun `a page with what they play`() = runTest {
        answer(
            """{"profile": {"handle": "ada b", "display_name": "Ada", "presence": {"track_title": "T", "artist_name": "A", "updated_at": 5, "song": {"position": 1, "title": "T", "artist": "A", "album": "", "track_id": 7, "album_id": 3, "duration_ms": 1000, "unplayable": null, "play_count": 0}},
                 "stats_snapshot": {"period_30d": {}, "period_6m": {"top_artists": [{"name": "X", "play_count": 3, "artist_id": 4, "image_url": "/i", "key": null}],
                   "top_tracks": [{"title": "New", "artist": "Y", "album": "Z", "track_id": null, "unplayable": "missing", "duration_ms": 0, "play_count": 2}]}, "top_albums": [{"title": "Z", "artist": "Y", "play_count": 2, "album_id": null}]}},
               "taste_match": 40, "taste_breakdown": {"score": 0.4}, "shared": [{"name": "X", "mine": 3, "theirs": 9}], "shared_genres": ["Rock"],
               "in_their_rotation": [{"name": "Q", "image_url": null, "key": "k"}], "since": "2026-12", "playlists": [{"key": "k1", "name": "Mix", "mode": "mirror"}]}""",
        )
        val page = (social.page("ada b") as Reply.Ok).data
        assertEquals("GET /api/social/view/ada%20b", asked())
        assertEquals("the empty month isn't offered", listOf(PlayedSpan.HALF), page.profile.stats?.spans)
        assertEquals(7, page.profile.presence?.song?.row?.trackId)
        val song = page.profile.stats!!.of(PlayedSpan.HALF).songs.single()
        assertEquals("a song you don't have is looked for like one of a playlist", "New", song.row.missing?.title)
        assertNull(song.row.durationMs)
        assertEquals("Mix", page.playlists.single().name)
    }

    @Test
    fun `the catalog, and keeping one`() = runTest {
        answer(
            """{"success": true, "configured": true, "more": true, "results": [{"key": "k1", "entry_key": "e", "name": "Night Drive", "mode": "mirror", "genres": ["Rock", "Pop"],
               "user_tags": ["night"], "track_count": 40, "tracks": [{"title": "a", "artist": "b", "album": "", "duration_ms": 1}], "cover": "/api/playlist-covers/x",
               "artists": 10, "artists_here": 4, "share_url": "https://a.example/s/1", "published_at": 1, "updated_at": 2, "already_followed": false, "follow": null, "from_here": false}]}""",
        )
        val found = (social.catalog("night & day", CatalogFilter("R&B")) as Reply.Ok).data
        assertEquals("GET /api/playlist-catalog/search?q=night%20%26%20day&limit=48&offset=0&genre=R%26B", asked())
        val one = found.results.single()
        assertEquals(0.4, one.fit, 0.001)
        assertNull(one.yours)
        answer("""{"success": true, "follow": {"id": 4, "name": "Night Drive", "mode": "mirror", "playlist_id": 88, "origin": "https://a.example/", "claimed": false, "state": "ok"}}""", 201)
        assertEquals(88, (social.follow(one.link) as Reply.Ok).data.playlistId)
        assertEquals("""POST /api/playlist-follows {"url":"https://a.example/s/1","from_catalog":true}""", asked())
        answer("""{"success": true, "playlist": {"id": 90, "name": "Night Drive", "track_count": 40}}""", 201)
        assertEquals(CopiedPlaylist(90, "Night Drive", 40), (social.copy(one.link) as Reply.Ok).data)
        assertEquals("""POST /api/playlist-follows/copy {"url":"https://a.example/s/1","from_catalog":true}""", asked())
        answer("""{"success": true, "problem": "Can't reach it."}""")
        assertEquals("Can't reach it.", (social.sync(4) as Reply.Ok).data)
        assertTrue(asked().startsWith("POST /api/playlist-follows/4/sync"))
        assertTrue(social.sound(4, "12").endsWith("/api/playlist-follows/4/songs/12/sound"))
        answer("""{"success": true, "preview": {"name": "Ours", "mode": "stream", "count": 12, "origin": "https://b.example", "following": null, "allowed": true, "cover": null}}""")
        assertEquals("b.example", (social.look("https://b.example/s/2") as Reply.Ok).data.host)
        assertEquals("""POST /api/playlist-follows/preview {"url":"https://b.example/s/2"}""", asked())
        answer("""{"success": false, "error": "claimed", "message": "Another server follows this link."}""", 409)
        assertEquals("the words, not their name", Reply.Refused(409, "Another server follows this link."), social.follow("https://b.example/s/2", stranger = false))
        assertEquals("""POST /api/playlist-follows {"url":"https://b.example/s/2"}""", asked())
    }

    @Test
    fun `what one is to you already`() {
        val e = CatalogEntry(key = "k", mode = "mirror")
        assertEquals("Yours", e.copy(playlistId = 3, fromHere = true).yours)
        assertEquals("Mirrored", e.copy(follow = CatalogFollow(1, "mirror", 9)).yours)
        assertEquals(9, e.copy(follow = CatalogFollow(1, "mirror", 9)).here)
        val streamed = e.copy(mode = "stream", follow = CatalogFollow(1, "stream"))
        assertEquals("Following", streamed.yours)
        assertEquals(1, streamed.streamed)
        assertNull(streamed.here)
        assertEquals("From this server", e.copy(fromHere = true).yours)
    }

    @Test
    fun `the filters, most common first, one server's Rock is another's rock`() {
        val row = CatalogFilter.row(
            listOf(CatalogEntry(genres = listOf("Pop", "Rock"), tags = listOf("rock")), CatalogEntry(genres = listOf("rock"))), CatalogFilter("Jazz"),
        )
        assertEquals(listOf("Jazz", "Rock", "Pop", "rock"), row.map { it.value })
        assertTrue(row.last().tag)
    }

    @Test
    fun `an answer nobody expected is no answer`() = runTest {
        answer("<html>hello</html>")
        assertEquals(Reply.Unreachable, social.overview())
        answer("""{"follows": [{"id": 1, "name": "A", "mode": "stream", "origin": "https://b.example/", "state": "gone", "claimed": true}]}""")
        val f = (social.followed() as Reply.Ok).data.single()
        assertEquals("b.example", f.host)
        assertEquals("This link has ended", f.problem)
    }
}
