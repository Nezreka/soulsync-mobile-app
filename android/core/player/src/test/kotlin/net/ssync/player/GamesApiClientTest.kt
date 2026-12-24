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

    @Test fun `a game that takes its time to start or save is waited for`() = runTest {
        val hasty = OkHttpClient.Builder().readTimeout(200, java.util.concurrent.TimeUnit.MILLISECONDS).build()
        val games = GamesApiClient(server.url("/").toString(), hasty)
        fun slow(body: String) = server.enqueue(MockResponse().setBody(body).setHeadersDelay(600, java.util.concurrent.TimeUnit.MILLISECONDS))
        slow("""{"session":{"id":"abc","game_id":7},"resumed_from":"cold_boot"}""")
        assertEquals("abc", (games.start(7, "android_tv") as GamesResult.Ok).data.session.id)
        slow("""{"state":{"id":12,"slot":0}}""")
        assertEquals(12, (games.saveState("abc") as GamesResult.Ok).data)
        slow("""{"loaded":true}""")
        assertTrue((games.loadState("abc") as GamesResult.Ok).data.loaded)
        slow("{}")
        assertTrue(games.swapDisc("abc", 1) is GamesResult.Ok)
        // what should be quick still isn't waited on forever
        slow("{}")
        assertTrue(games.telemetry("abc", kotlinx.serialization.json.buildJsonObject {}) is GamesResult.Failed)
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

    @Test fun `the answer says which input the host reads, an old one's doesn't`() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true,"sdp":"v=0","type":"answer","input_version":2,"network_hint":"Open UDP 50000"}"""))
        val now = (api.offer("abc", "v=0") as GamesResult.Ok).data
        assertEquals(2, now.inputVersion)
        assertEquals("Open UDP 50000", now.networkHint)
        server.enqueue(MockResponse().setBody("""{"ok":true,"sdp":"v=0","type":"answer"}"""))
        assertEquals(1, (api.offer("abc", "v=0") as GamesResult.Ok).data.inputVersion)
    }

    @Test fun `another controller here asks for a seat of its own, and a paused game goes on`() = runTest {
        server.enqueue(MockResponse().setBody("""{"slot":2,"session":{"id":"abc"}}"""))
        assertEquals(2, (api.coopAdd("abc", "android_tv") as GamesResult.Ok).data.slot)
        val add = server.takeRequest()
        assertEquals("/api/games/sessions/abc/coop/join", add.path)
        assertEquals("""{"client_kind":"android_tv","local":true}""", add.body.readUtf8())
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"The game isn't running any more."}"""))
        assertEquals(409, (api.resume("abc") as GamesResult.Failed).code)
        assertEquals("/api/games/sessions/abc/resume", server.takeRequest().path)
    }

    @Test fun `load asks for the slot, and names what was saved here last`() = runTest {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"state":{"id":41,"slot":0,"core_id":"bsnes","size":9}}"""))
        assertEquals(41, (api.saveState("abc") as GamesResult.Ok).data)
        assertEquals("""{"slot":0}""", server.takeRequest().body.readUtf8())
        server.enqueue(MockResponse().setBody("""{"loaded":true,"skipped_version_mismatch":false}"""))
        assertTrue((api.loadState("abc", stateId = 41) as GamesResult.Ok).data.loaded)
        assertEquals("""{"slot":0,"state_id":41}""", server.takeRequest().body.readUtf8())
        // a state the game didn't take is no error to an older server
        server.enqueue(MockResponse().setBody("""{"loaded":false,"error":"The game couldn't load this state, and went on as it was."}"""))
        assertEquals(false, (api.loadState("abc") as GamesResult.Ok).data.loaded)
        assertEquals("""{"slot":0}""", server.takeRequest().body.readUtf8())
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

    @Test fun remotePlayListsStartsAndEnds() = runTest {
        server.enqueue(MockResponse().setBody("""{"hosts":[{"id":"h1","kind":"chiaki","name":"PS5-672","model":"PS5","can_play":true}]}"""))
        val host = (api.remoteHosts() as GamesResult.Ok).data.hosts.single()
        assertTrue(host.isPlayStation && host.canPlay)
        assertEquals("/api/games/remote/player", server.takeRequest().path)
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"session":{"session_id":"remote-1","native_bridge":true}}"""))
        val s = (api.remoteStart("h1", RemoteApp("7", "Steam"), "1234") as GamesResult.Ok).data
        assertEquals(null, s.refusal)
        val start = server.takeRequest()
        assertEquals("/api/games/remote/hosts/h1/sessions", start.path)
        assertEquals("""{"wake":true,"app_id":"7","app_title":"Steam","login_pin":"1234"}""", start.body.readUtf8())
        // its signaling has routes of its own; a library game's keep theirs
        server.enqueue(MockResponse().setBody("""{"native_host":true}"""))
        api.iceConfig(s.id)
        assertEquals("/api/games/remote/sessions/remote-1/webrtc/ice-config", server.takeRequest().path)
        server.enqueue(MockResponse().setBody("""{"native_host":true}"""))
        api.iceConfig("abc")
        assertEquals("/api/games/sessions/abc/webrtc/ice-config", server.takeRequest().path)
        server.enqueue(MockResponse().setBody("{}"))
        api.remoteEnd(s.id, quitApp = true)
        val end = server.takeRequest()
        assertEquals("/api/games/remote/sessions/remote-1/end", end.path)
        assertEquals("""{"quit_app":true}""", end.body.readUtf8())
    }

    @Test fun aStreamIsAskedForAsTheScreenShowsIt() = runTest {
        server.enqueue(MockResponse().setResponseCode(201).setBody(
            """{"session":{"session_id":"remote-1","native_bridge":true,"can_rest":true,"hdr":true,"height":1080,"eased":true,
               "sound":{"channels":6,"streams":4,"coupled":2,"mapping":[0,1,4,5,2,3]}}}""",
        ))
        val all = StreamAsk(lines = 2160, size = 1440, hevc = true, hdr = true, channels = 6, maxKbps = 90_000)
        val s = (api.remoteStart("h1", fps = 120, ask = all) as GamesResult.Ok).data
        assertEquals(
            """{"wake":true,"fps":120,"screen_height":2160,"height":1440,"prefer_hevc":true,"hdr":true,"audio_channels":6,"max_kbps":90000}""",
            server.takeRequest().body.readUtf8(),
        )
        assertEquals(SurroundSound(6, 4, 2, listOf(0, 1, 4, 5, 2, 3)), s.sound)
        assertEquals(true, s.canRest)
        assertEquals(true to 1080, s.eased to s.height)
        // an older screen says less, and HDR is nothing without HEVC
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"session":{"session_id":"remote-2","native_bridge":true,"sound":null}}"""))
        val plain = (api.remoteStart("h1", ask = StreamAsk(lines = 1080, hdr = true)) as GamesResult.Ok).data
        assertEquals("""{"wake":true,"screen_height":1080}""", server.takeRequest().body.readUtf8())
        assertEquals(null, plain.sound)
        assertEquals(false, plain.canRest)
        assertEquals(false, plain.eased)
        // the full picture again, after a slow network made it smaller
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"session":{"session_id":"remote-3","native_bridge":true}}"""))
        api.remoteStart("h1", ask = StreamAsk(lines = 2160, fresh = true))
        assertEquals("""{"wake":true,"screen_height":2160,"fresh":true}""", server.takeRequest().body.readUtf8())
        assertEquals(false, plain.padKinds) // an older bridge
        // a PC hears at the start that it's a PlayStation controller
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"session":{"session_id":"remote-4","native_bridge":true,"pad_kinds":true}}"""))
        val pc = (api.remoteStart("h1", ask = StreamAsk(padKind = 3)) as GamesResult.Ok).data
        assertEquals("""{"wake":true,"pad_kind":3}""", server.takeRequest().body.readUtf8())
        assertEquals(true, pc.padKinds)
    }

    @Test fun aStartSaysWhatItWaitsForAndAConsoleGoesToRest() = runTest {
        server.enqueue(MockResponse().setBody("""{"stage":"letting_go","for_s":2.5}"""))
        assertEquals(RemoteStarting("letting_go", 2.5), (api.remoteStarting("h1") as GamesResult.Ok).data)
        assertEquals("/api/games/remote/hosts/h1/starting", server.takeRequest().path)
        server.enqueue(MockResponse().setBody("{}"))
        api.remoteEnd("remote-1", rest = true)
        assertEquals("""{"quit_app":false,"rest":true}""", server.takeRequest().body.readUtf8())
    }

    @Test fun aConsolesOwnReasonsAreRead() {
        assertEquals(false, RemoteSession("remote-1", quitCode = "login_pin_required").passcodeWrong)
        assertEquals(true, RemoteSession("remote-1", quitCode = "login_pin_incorrect").passcodeWrong)
        assertEquals("In use", RemoteSession("remote-1", quitReason = "In use").refusal)
        assertEquals("In use", RemoteSession("remote-1", nativeBridge = true, quitReason = "In use", upstreamConnected = false).stopped)
        assertEquals(null, RemoteSession("remote-1", nativeBridge = true, quitReason = "old", upstreamConnected = true).stopped)
    }
}
