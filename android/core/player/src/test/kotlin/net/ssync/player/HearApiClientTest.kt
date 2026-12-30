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

class HearApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var hear: HearApiClient

    @Before fun setUp() {
        server = MockWebServer().also { it.start(java.net.InetAddress.getByName("127.0.0.1"), 0) }
        hear = HearApiClient("http://127.0.0.1:${server.port}", OkHttpClient())
    }

    @After fun tearDown() = server.shutdown()

    @Test fun `a session opens with a post and hands back its id`() = runTest {
        server.enqueue(MockResponse().setBody("""{"session_id":"hs-123"}"""))
        val id = (hear.createSession() as MusicApiResult.Success).data
        assertEquals("hs-123", id)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/hear/session", req.path)
    }

    @Test fun `a chunk posts the wav bytes with its seq and final flag`() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        val wav = HearWav.encode(ByteArray(3200) { (it % 128).toByte() })
        assertTrue(hear.uploadChunk("hs-123", 2, true, wav) is MusicApiResult.Success)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/hear/session/hs-123/chunk?seq=2&is_final=true", req.path)
        assertTrue(req.getHeader("Content-Type")!!.startsWith("audio/wav"))
        assertTrue(req.body.readByteArray().contentEquals(wav))
    }

    @Test fun `a piece the server had no room for is sent again as the same piece`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":"busy","message":"Try again in a moment."}"""))
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        assertTrue(hear.sendChunk("hs-123", 3, false, HearWav.encode(ByteArray(2))) is MusicApiResult.Success)
        assertEquals(server.takeRequest().path, server.takeRequest().path)
    }

    @Test fun `a server that never takes it says why`() = runTest {
        repeat(3) { server.enqueue(MockResponse().setResponseCode(503).setBody("""{"message":"MetaSync is off."}""")) }
        val said = hear.sendChunk("hs-123", 0, false, HearWav.encode(ByteArray(2)))
        assertEquals("MetaSync is off.", (said as MusicApiResult.Error).message)
        assertEquals(3, server.requestCount)
    }

    @Test fun `a non final chunk says so`() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        hear.uploadChunk("hs-123", 0, false, HearWav.encode(ByteArray(0)))
        assertEquals("/api/hear/session/hs-123/chunk?seq=0&is_final=false", server.takeRequest().path)
    }

    @Test fun `a matched poll parses the result, its tier and where it lives`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"state":"matched","result":{"tier":"match","source":"local",
                "recording":{"recording_mbid":"mb-1","title":"Blue in Green","artist":"Miles Davis",
                "album":"Kind of Blue","image_url":"/art/1","album_id":11,"artist_id":7},
                "in_library":true,"track_id":42,"witnesses":1,"score":31,"margin":12}}""",
            ),
        )
        val status = (hear.pollSession("hs-123") as MusicApiResult.Success).data
        assertEquals("matched", status.state)
        assertTrue(status.isTerminal)
        val result = status.result!!
        assertTrue(result.isMatch)
        assertFalse(result.isLikely)
        assertEquals("Blue in Green", result.recording!!.title)
        assertEquals("Miles Davis", result.recording!!.artist)
        assertEquals(42, result.trackId)
        assertEquals(11, result.openAlbumId)
        assertEquals(7, result.openArtistId)
        assertEquals("In your library", result.provenance())
        assertEquals("/api/hear/session/hs-123", server.takeRequest().path)
    }

    @Test fun `a like and a wish only say which song`() = runTest {
        val mine = HearResult(recording = HearRecording("mb-1", "T", "A", "Al"), inLibrary = true, trackId = 42)
        server.enqueue(MockResponse().setBody("""{"success":true,"liked":true,"song":{}}"""))
        assertEquals(true, (hear.like(mine, true) as MusicApiResult.Success).data)
        val like = server.takeRequest()
        assertEquals("/api/hear/like", like.path)
        assertEquals("""{"title":"T","artist":"A","album":"Al","recording_mbid":"mb-1","track_id":42,"on":true}""", like.body.readUtf8())
        server.enqueue(MockResponse().setBody("""{"success":true,"state":"added","mode":"ask","song":{"title":"T","artist":"A","album":"Al","track_number":2}}"""))
        val wish = (hear.wish(mine.copy(inLibrary = false, recording = HearRecording(title = "T", artist = "A"))) as MusicApiResult.Success).data
        assertEquals("Asked for. It comes once an admin says yes.", wish.says())
        val asked = server.takeRequest()
        assertEquals("/api/hear/wishlist", asked.path)
        assertEquals("""{"title":"T","artist":"A"}""", asked.body.readUtf8())
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"success":false,"error":"not_sure","message":"SoulSync isn't sure"}"""))
        assertEquals("SoulSync isn't sure", (hear.wish(mine) as MusicApiResult.Error).message)
    }

    @Test fun `a song that left the library isn't in it any more`() {
        val gone = HearResult(tier = "match", source = "local", recording = HearRecording(title = "T", artist = "A"), wanted = false)
        assertEquals("Not in your library", gone.provenance())
        assertEquals("In your library", gone.copy(inLibrary = true, trackId = 1).provenance())
    }

    @Test fun `a server that doesn't say liked or wanted has no buttons for it`() = runTest {
        server.enqueue(MockResponse().setBody("""{"state":"matched","result":{"tier":"match","recording":{"title":"T","artist":"A"},"in_library":true,"track_id":1}}"""))
        val old = (hear.pollSession("hs-123") as MusicApiResult.Success).data.result!!
        assertEquals(null, old.liked)
        assertEquals(null, old.wanted)
        server.enqueue(MockResponse().setBody("""{"state":"matched","result":{"tier":"match","recording":{"title":"T","artist":"A"},"in_library":false,"liked":true,"wanted":false}}"""))
        val new = (hear.pollSession("hs-123") as MusicApiResult.Success).data.result!!
        assertEquals(true, new.liked)
        assertEquals(false, new.wanted)
    }

    @Test fun `a likely network answer stays likely and names its libraries`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"state":"matched","result":{"tier":"likely","source":"network",
                "recording":{"title":"Some Song","artist":"Some Band","album":null},
                "in_library":false,"track_id":null,"witnesses":1}}""",
            ),
        )
        val result = (hear.pollSession("hs-123") as MusicApiResult.Success).data.result!!
        assertTrue(result.isLikely)
        assertFalse(result.isMatch)
        assertEquals("Matched by 1 library", result.provenance())
    }

    @Test fun `several libraries agreeing reads as several`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"state":"matched","result":{"tier":"match","source":"network",
                "recording":{"title":"T","artist":"A"},"in_library":false,"witnesses":4}}""",
            ),
        )
        val result = (hear.pollSession("hs-123") as MusicApiResult.Success).data.result!!
        assertEquals("Matched by 4 libraries", result.provenance())
    }

    @Test fun `listening and searching wider are not the end`() = runTest {
        server.enqueue(MockResponse().setBody("""{"state":"listening"}"""))
        assertFalse((hear.pollSession("hs-123") as MusicApiResult.Success).data.isTerminal)
        server.enqueue(MockResponse().setBody("""{"state":"searching_wider"}"""))
        assertFalse((hear.pollSession("hs-123") as MusicApiResult.Success).data.isTerminal)
    }

    @Test fun `no match and couldnt hear end the session with no result forced`() = runTest {
        server.enqueue(MockResponse().setBody("""{"state":"no_match","result":{"tier":"none"}}"""))
        val noMatch = (hear.pollSession("hs-123") as MusicApiResult.Success).data
        assertTrue(noMatch.isTerminal)
        assertEquals("none", noMatch.result!!.tier)
        // an older server doesn't say, and then nobody else was asked as far as we know
        assertFalse(noMatch.networkAsked)
        server.enqueue(MockResponse().setBody("""{"state":"no_match","network_asked":true}"""))
        assertTrue((hear.pollSession("hs-123") as MusicApiResult.Success).data.networkAsked)
        server.enqueue(MockResponse().setBody("""{"state":"couldnt_hear"}"""))
        val deaf = (hear.pollSession("hs-123") as MusicApiResult.Success).data
        assertTrue(deaf.isTerminal)
        // a server that couldn't ask anybody has nothing more to say either
        assertTrue(HearSessionStatus(state = "node_unavailable").isTerminal)
        assertEquals(null, deaf.result)
    }

    @Test fun `a server without hear says so plainly`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("<html>not found</html>"))
        val res = hear.createSession()
        assertTrue(res is MusicApiResult.Error)
        assertEquals(HearApiClient.NOT_ON_SERVER, (res as MusicApiResult.Error).message)
    }

    @Test fun `a refused chunk maps to the same plain answer, not silence`() = runTest {
        // the screen fails a listen on this answer the moment it lands; a
        // chunk must never just vanish into the sequence
        server.enqueue(MockResponse().setResponseCode(404).setBody("<html>not found</html>"))
        val res = hear.uploadChunk("hs-123", 1, false, HearWav.encode(ByteArray(16)))
        assertTrue(res is MusicApiResult.Error)
        assertEquals(HearApiClient.NOT_ON_SERVER, (res as MusicApiResult.Error).message)
    }

    @Test fun `a chunk refused by the server carries its message`() = runTest {
        server.enqueue(MockResponse().setResponseCode(410).setBody("""{"message":"that session is over"}"""))
        val res = hear.uploadChunk("hs-123", 3, true, HearWav.encode(ByteArray(16)))
        assertTrue(res is MusicApiResult.Error)
        assertEquals("that session is over", (res as MusicApiResult.Error).message)
    }

    @Test fun `a revoked device on a chunk is a revocation, not an error`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"device_token_invalid"}"""))
        assertTrue(hear.uploadChunk("hs-123", 0, false, HearWav.encode(ByteArray(16))) is MusicApiResult.DeviceRevoked)
    }

    @Test fun `a plain 401 on a poll says sign in again`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"nope"}"""))
        val res = hear.pollSession("hs-123")
        assertTrue(res is MusicApiResult.Error)
        assertEquals(HearApiClient.NOT_SIGNED_IN, (res as MusicApiResult.Error).message)
    }

    @Test fun `a revoked device on a poll is a revocation, not an error`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"device_token_invalid"}"""))
        assertTrue(hear.pollSession("hs-123") is MusicApiResult.DeviceRevoked)
    }

    @Test fun `a server error on a poll carries its message`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"the node is asleep"}"""))
        val res = hear.pollSession("hs-123")
        assertTrue(res is MusicApiResult.Error)
        assertEquals("the node is asleep", (res as MusicApiResult.Error).message)
    }

    @Test fun `an unknown state parses but is not terminal`() = runTest {
        // the screen names it and fails, rather than calling it listening
        // until the deadline runs out
        server.enqueue(MockResponse().setBody("""{"state":"melted"}"""))
        val status = (hear.pollSession("hs-123") as MusicApiResult.Success).data
        assertEquals("melted", status.state)
        assertFalse(status.isTerminal)
    }

    @Test fun `a match with no real name is not an identity`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"state":"matched","result":{"tier":"match","source":"network",
                "recording":{"title":"","artist":""},"in_library":false,"witnesses":2}}""",
            ),
        )
        val blank = (hear.pollSession("hs-123") as MusicApiResult.Success).data.result!!
        assertFalse(blank.hasRealIdentity)
        server.enqueue(
            MockResponse().setBody(
                """{"state":"matched","result":{"tier":"match","source":"network",
                "recording":null,"in_library":false,"witnesses":2}}""",
            ),
        )
        val missing = (hear.pollSession("hs-123") as MusicApiResult.Success).data.result!!
        assertFalse(missing.hasRealIdentity)
        server.enqueue(
            MockResponse().setBody(
                """{"state":"matched","result":{"tier":"match","source":"network",
                "recording":{"title":"Some Song","artist":" "},"in_library":false}}""",
            ),
        )
        val halfNamed = (hear.pollSession("hs-123") as MusicApiResult.Success).data.result!!
        assertFalse(halfNamed.hasRealIdentity)
    }

    @Test fun `the wav wrap is a real wav header around the pcm`() {
        val pcm = ByteArray(1600) { (it * 7 % 251).toByte() }
        val wav = HearWav.encode(pcm)
        assertEquals(44 + pcm.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
        fun u32(at: Int) = (wav[at].toInt() and 0xFF) or ((wav[at + 1].toInt() and 0xFF) shl 8) or
            ((wav[at + 2].toInt() and 0xFF) shl 16) or ((wav[at + 3].toInt() and 0xFF) shl 24)
        assertEquals(36 + pcm.size, u32(4))
        assertEquals(16000, u32(24))
        assertEquals(pcm.size, u32(40))
        assertTrue(pcm.contentEquals(wav.copyOfRange(44, wav.size)))
    }

    @Test fun `the level reads the loudest sample and silence reads zero`() {
        assertEquals(0f, HearWav.peakLevel(ByteArray(3200)), 0.0001f)
        // one sample at half scale (16384 = 0x4000, little endian)
        val pcm = ByteArray(3200)
        pcm[100] = 0x00
        pcm[101] = 0x40
        assertEquals(0.5f, HearWav.peakLevel(pcm), 0.0001f)
        // a negative sample near full scale (-32767 = 0x8001)
        pcm[101] = 0x80.toByte()
        pcm[100] = 0x01
        assertTrue(HearWav.peakLevel(pcm) > 0.99f)
    }
}
