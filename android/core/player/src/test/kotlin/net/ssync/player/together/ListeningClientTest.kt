package net.ssync.player.together

import kotlinx.coroutines.runBlocking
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

/** the party routes as core/player/listening.py answers them */
class ListeningClientTest {
    private lateinit var server: MockWebServer
    private lateinit var rooms: ListeningClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        rooms = ListeningClient("http://127.0.0.1:${server.port}/", OkHttpClient(), "android-phone-1a2b")
    }

    @After
    fun tearDown() = server.shutdown()

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    private fun asked() = server.takeRequest().let { "${it.method} ${it.path} ${it.body.readUtf8()}".trim() }

    private val room = """{"id": "a b", "title": "Friday", "item_type": "track", "status": "playing", "position": 12.5,
        "position_at": 1000.0, "server_now": 1003.0, "is_host": false, "is_member": true, "control_mode": "host",
        "host_profile": {"name": "Ana", "avatar": null, "color": "#aa3355"},
        "members": [
            {"profile_id": 1, "is_host": true, "you": false, "seen_at": 1002.0, "profile": {"name": "Ana"}},
            {"profile_id": 2, "is_host": false, "you": true, "seen_at": 900.0, "profile": {"name": "Ben"}}],
        "messages": [{"id": 4, "kind": "chat", "body": "hi", "you": false, "profile": {"name": "Ana"}}],
        "music": {"song_id": 31, "adds": "suggest", "can_add": "suggest", "finished": false, "rev": 6%s}}"""

    private val songs = """, "songs": [
        {"id": 31, "track_id": 7, "title": "Kyoto", "artist": "Phoebe", "album": "P", "album_id": 3, "artwork": "/a.jpg",
         "duration_ms": 185000, "added_by": 1, "profile": {"name": "Ana"}, "may_play": true},
        {"id": 32, "duration_ms": 60000, "added_by": 1, "profile": {"name": "Ana"}, "may_play": false}], "suggestions": []"""

    @Test
    fun aRoomComesWithItsSongsOnceAndWithoutThemAfter() = runBlocking {
        answer("""{"success": true, "party": ${room.format(songs)}}""")
        answer("""{"success": true, "party": ${room.format("")}}""")
        val got = (rooms.get("a b", null) as RoomReply.Ok).data
        assertEquals("GET /api/player/parties/a+b", asked())
        assertEquals(listOf("Kyoto", null), got.music?.songs?.map { it.title })
        assertEquals(185.0, got.music!!.songs!!.first().seconds, 0.0)
        assertEquals(listOf(true, false), got.music!!.songs!!.map { it.mayPlay })
        assertEquals("Ana", got.host.name)
        assertEquals(listOf("Ana"), got.here.map { it.profile.name })
        assertEquals("hi", got.messages.single().body)
        assertTrue(!got.steers)
        assertNull((rooms.get("a b", 6) as RoomReply.Ok).data.music?.songs)
        assertEquals("GET /api/player/parties/a+b?rev=6", asked())
    }

    @Test
    fun theListIsOnlyRoomsWithMusic() = runBlocking {
        answer("""{"success": true, "parties": [{"id": "film", "item_type": "movie", "status": "playing"},
            ${room.format(""", "song": {"id": 31, "title": "Kyoto", "may_play": true}""")}]}""")
        val got = (rooms.list() as RoomReply.Ok).data.single()
        assertEquals("Kyoto", got.music?.song?.title)
        assertEquals("GET /api/player/parties?music=1", asked())
    }

    @Test
    fun aGuestByLinkIsAMemberWithNoAccount() = runBlocking {
        val party = """{"party": {"id": "r", "item_type": "track", "is_host": true, "guest_link": "%s", "server_now": 100.0, "members": [
            {"profile_id": -1000000012, "seen_at": 99.0, "profile": {"name": "Mia (guest)", "guest": true, "guest_id": 12}}]}}"""
        answer(party.format("on"))
        val got = (rooms.get("r", null) as RoomReply.Ok).data
        assertEquals(12, got.here.single().profile.guestId)
        assertTrue(got.mayLink)
        answer(party.format("no"))
        assertFalse((rooms.get("r", null) as RoomReply.Ok).data.mayLink)
        // a server from before this doesn't say
        answer("""{"party": {"id": "r", "item_type": "track", "is_host": true}}""")
        assertFalse((rooms.get("r", null) as RoomReply.Ok).data.mayLink)
    }

    @Test
    fun startsJoinsSteersAndAdds() = runBlocking {
        val one = """{"success": true, "party": ${room.format(songs)}}"""
        repeat(9) { answer(one) }
        rooms.start(RoomStart(listOf(7, 8), 1, 12.5, "Friday", PartyAdds.EVERYONE, true, listOf(2)))
        assertEquals(
            """POST /api/player/parties {"item_type":"track","tracks":[7,8],"index":1,"position":12.5,"title":"Friday",""" +
                """"adds":"everyone","control_mode":"everyone","player":"android-phone-1a2b","invite":[2]}""",
            asked(),
        )
        rooms.join("r")
        assertEquals("""POST /api/player/parties/r/join {"ready":true}""", asked())
        rooms.steer("r", "seek", seconds = 50.0)
        assertEquals("""POST /api/player/parties/r/state {"action":"seek","position":50.0}""", asked())
        rooms.steer("r", "next", song = 31)
        assertEquals("""POST /api/player/parties/r/state {"action":"next","song_id":31}""", asked())
        rooms.rules("r", adds = PartyAdds.HOST)
        assertEquals("""POST /api/player/parties/r/state {"adds":"host"}""", asked())
        rooms.change("r", 31, SongAct.MOVE, before = 32)
        assertEquals("""POST /api/player/parties/r/songs/31 {"action":"move","before":32}""", asked())
        rooms.leave("r")
        assertEquals("POST /api/player/parties/r/leave {}", asked())
        rooms.say("r", "hi")
        assertEquals("""POST /api/player/parties/r/chat {"kind":"chat","body":"hi"}""", asked())
        rooms.invite("r", listOf(3))
        assertEquals("""POST /api/player/parties/r/invite {"invite":[3]}""", asked())
        rooms.putOut("r", 12)
        assertEquals("DELETE /api/player/parties/r/guests/12", asked())
    }

    @Test
    fun aJukeboxPlaysOnOneDeviceAndEveryRequestSaysWhichThisIs() = runBlocking {
        val party = """{"party": {"id": "r", "item_type": "track", "is_host": true, "music": {"song_id": 31, "sound": "host", "plays": %s,
            "songs": [{"id": 31, "track_id": 7, "duration_ms": 1000, "may_play": true}, {"id": 32, "asked": 1, "may_play": true}]}}}"""
        answer(party.format("true"))
        answer(party.format("false"))
        answer(party.format("true"))
        answer("""{"party": ${room.format("")}}""")
        val here = (rooms.start(RoomStart(listOf(7), 0, 0.0, "", PartyAdds.EVERYONE, false, emptyList(), jukebox = true)) as RoomReply.Ok).data
        assertTrue(here.jukebox && !here.elsewhere)
        assertEquals(listOf(0, 1), here.music!!.songs!!.map { it.asked })
        val start = server.takeRequest()
        assertEquals("android-phone-1a2b", start.getHeader("X-Room-Player"))
        assertEquals(
            """{"item_type":"track","tracks":[7],"index":0,"position":0.0,"adds":"everyone","control_mode":"host","sound":"host","player":"android-phone-1a2b"}""",
            start.body.readUtf8(),
        )
        val there = (rooms.get("r", 1) as RoomReply.Ok).data
        assertTrue(there.jukebox && there.elsewhere)
        assertEquals("android-phone-1a2b", server.takeRequest().getHeader("X-Room-Player"))
        assertFalse((rooms.playHere("r") as RoomReply.Ok).data.elsewhere)
        assertEquals("""POST /api/player/parties/r/state {"player":"android-phone-1a2b"}""", asked())
        // a server from before this plays it for everyone
        val old = (rooms.rules("r", jukebox = false) as RoomReply.Ok).data
        assertFalse(old.jukebox || old.elsewhere)
        assertNull(old.music?.sound)
        assertEquals("""POST /api/player/parties/r/state {"sound":"all"}""", asked())
    }

    @Test
    fun aSuggestionIsToldFromASongInTheQueue() = runBlocking {
        answer("""{"success": true, "added": "suggested", "party": ${room.format("")}}""")
        answer("""{"success": true, "added": "queue", "party": ${room.format("")}}""")
        assertTrue((rooms.add("r", listOf(7), RoomWhere.END) as RoomReply.Ok).data.suggested)
        assertEquals("""POST /api/player/parties/r/songs {"tracks":[7],"where":"end"}""", asked())
        assertTrue(!(rooms.add("r", listOf(7), RoomWhere.NEXT) as RoomReply.Ok).data.suggested)
    }

    @Test
    fun aNoIsToldInTheServersWords() = runBlocking {
        answer("""{"success": false, "error": "Only the host can control the music here"}""", 400)
        answer("<html>gone</html>", 404)
        assertEquals(RoomReply.No(400, "Only the host can control the music here"), rooms.steer("r", "next"))
        assertEquals(RoomReply.No(404, ""), rooms.get("r", null))
        server.shutdown()
        assertEquals(RoomReply.Unreachable, rooms.get("r", null))
    }
}
