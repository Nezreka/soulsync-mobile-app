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

class GamesApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var api: GamesApiClient

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
        api = GamesApiClient(server.url("/").toString(), OkHttpClient())
    }

    @After fun tearDown() = server.shutdown()

    @Test fun `the catalog reads games, continue playing and live sessions`() = runTest {
        server.enqueue(MockResponse().setBody("""{"ready":true,"games":[{"id":7,"name":"Super Metroid (USA)","system":"snes",
            "system_name":"Super Nintendo","boxart_url":"/api/games/art/a","play_seconds":3600,"favorite":true,"extra":1}],
            "favorites":[7],"systems":[{"code":"snes","name":"Super Nintendo","owned_games":1}],
            "continue_playing":[{"game_id":7,"game_name":"Super Metroid","system":"snes","has_instant_resume":true}],
            "live_sessions":[{"id":"abc","game_id":7,"game_name":"Super Metroid","system_code":"snes","viewer_count":2,
            "coop_available":false,"max_players":1,"slots":{"1":{"profile_id":1}},"hls_url":"/api/games/sessions/abc/hls/index.m3u8"}]}"""))
        val cat = (api.catalog() as GamesResult.Ok).data
        assertEquals("Super Metroid (USA)", cat.games.single().name)
        assertEquals(3600L, cat.games.single().playSeconds)
        assertEquals(7, cat.continuePlaying.single().gameId)
        assertEquals(2, cat.liveSessions.single().viewerCount)
        assertEquals("/api/games/player/catalog", server.takeRequest().path)
    }

    @Test fun `no game host reads as simulated, not a failure`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"ok":false,"simulated":true,"reason":"no_host","error":"No game host"}"""))
        val answer = (api.offer("abc", "v=0") as GamesResult.Ok).data
        assertTrue(answer.simulated)
        assertEquals("No game host", answer.error)
    }

    @Test fun `the tv asks for its sound in a stream of its own, the default doesn't`() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true,"sdp":"v=0","type":"answer"}"""))
        api.offer("abc", "v=0", audioSync = false)
        assertTrue(server.takeRequest().body.readUtf8().contains("\"audio_sync\":false"))
        server.enqueue(MockResponse().setBody("""{"ok":true,"sdp":"v=0","type":"answer"}"""))
        api.offer("abc", "v=0")
        assertTrue(!server.takeRequest().body.readUtf8().contains("audio_sync"))
    }

    @Test fun nativeSyncAndHostTimings() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true,"sdp":"v=0","type":"answer"}"""))
        api.offer("abc", "v=0", nativeSync = true)
        assertTrue(server.takeRequest().body.readUtf8().contains("\"native_sync\":true"))
        server.enqueue(MockResponse().setBody("""{"telemetry":{"host":{"target_fps":59.94,"encoder":"nvenc"}}}"""))
        val reply = api.telemetry("abc", kotlinx.serialization.json.buildJsonObject {}) as GamesResult.Ok
        assertEquals(59.94, reply.data.telemetry?.host?.targetFps)
    }

    @Test fun `a refusal reads as the server's own words`() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"This game exceeds this profile's maximum age rating."}"""))
        val r = api.watchJoin("abc", "android_tv") as GamesResult.Failed
        assertEquals(403, r.code)
        assertEquals("This game exceeds this profile's maximum age rating.", r.message)
    }

    @Test fun `start sends the device kind and instant resume`() = runTest {
        server.enqueue(MockResponse().setBody("""{"session":{"id":"s1","game_id":7,"handoff_epoch":3},"resumed_from":"instant","toast":"Resumed"}"""))
        val start = (api.start(7, "android_tv", instantResume = false) as GamesResult.Ok).data
        assertEquals(3, start.session.handoffEpoch)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("\"client_kind\":\"android_tv\"") && body.contains("\"instant_resume\":false"))
    }

    @Test fun `art paths become whole urls`() {
        assertEquals(server.url("/").toString().trimEnd('/') + "/api/games/art/a", api.absolute("/api/games/art/a"))
        assertEquals(null, api.absolute(""))
    }
}
