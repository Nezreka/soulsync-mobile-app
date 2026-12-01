package net.ssync.player

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** the social layer's answers, as the server sends them, read into the app's models */
class SocialModelsTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
        isLenient = true
    }

    @Test
    fun aShareReads() {
        val e = json.decodeFromString<ShareEnvelope>(SHARE)
        assertEquals("Heat", e.share.title)
        assertEquals(3725.0, e.share.at!!, 0.01)
        assertEquals("Ada", e.share.from.name)
    }

    @Test
    fun theSocialHomeReads() {
        val h = json.decodeFromString<SocialHome>(SOCIAL)
        assertTrue(h.enabled)
        assertEquals(18, h.reactions.size)
    }

    @Test
    fun momentsRead() {
        val m = json.decodeFromString<MomentsEnvelope>(MOMENTS)
        assertEquals(120, m.heat.size)
        assertEquals("scream", m.peaks.first().emoji)
    }

    private fun client(vararg bodies: Pair<Int, String>): Pair<MockWebServer, PlayerApiClient> {
        val server = MockWebServer()
        bodies.forEach { (code, body) -> server.enqueue(MockResponse().setResponseCode(code).setBody(body)) }
        server.start()
        return server to PlayerApiClient(server.url("/").toString(), OkHttpClient())
    }

    @Test
    fun theClientReadsAShareOverHttp() = runTest {
        val (server, api) = client(200 to SHARE)
        val r = api.fetchShare(1)
        assertTrue(r.toString(), r is MusicApiResult.Success)
        assertEquals("/api/player/social/share/1", server.takeRequest().path)
        server.shutdown()
    }

    @Test
    fun momentsAskWithTheLength() = runTest {
        val (server, api) = client(200 to MOMENTS)
        val r = api.fetchMoments("movie", "7", 6000.0)
        assertTrue(r.toString(), r is MusicApiResult.Success)
        val path = server.takeRequest().path!!
        assertTrue(path, path.startsWith("/api/player/social/moments/movie/7?duration=6000.0"))
        server.shutdown()
    }

    @Test
    fun aRefusalReadsAsTheServersWords() = runTest {
        val (server, api) = client(400 to """{"success": false, "error": "nobody_can_see", "message": "Kid can't watch this one."}""")
        val r = api.sendShare(listOf(4), ShareItem("movie", "666", "Heat"))
        assertEquals(MusicApiResult.Error("Kid can't watch this one."), r)
        val sent = server.takeRequest().body.readUtf8()
        assertTrue(sent, sent.contains("\"to\":[4]") && sent.contains("\"item_id\":\"666\""))
        server.shutdown()
    }

    @Test
    fun sendingSaysWhoGotIt() = runTest {
        val (server, api) = client(200 to """{"success": true, "sent": 1, "to": ["Bo"], "skipped": ["Kid"]}""")
        val r = api.sendShare(listOf(3, 4), ShareItem("movie", "7", "Heat"), atSeconds = 61.0, message = " hi ", emoji = "fire")
        assertEquals(MusicApiResult.Success(SendResult(1, listOf("Bo"), listOf("Kid"))), r)
        val sent = server.takeRequest().body.readUtf8()
        assertTrue(sent, sent.contains("\"at\":61.0") && sent.contains("\"message\":\"hi\"") && sent.contains("\"emoji\":\"fire\""))
        server.shutdown()
    }

    private companion object {
        const val SHARE = "{\"success\": true, \"share\": {\"id\": 1, \"from_profile\": 2, \"to_profile\": 1, \"item_type\": \"movie\", \"item_id\": \"7\", \"parent_id\": null, \"title\": \"Heat\", \"subtitle\": \"1995 \\u00b7 Michael Mann\", \"artwork\": \"/art/heat.jpg\", \"at\": 3725.0, \"message\": \"the bank scene. turn it UP. the sound design here is unreal\", \"emoji\": \"fire\", \"created_at\": 1796108769.3715713, \"seen\": false, \"opened\": false, \"finished\": false, \"reply_emoji\": null, \"from\": {\"name\": \"Ada\", \"avatar_color\": \"#8B5CF6\"}, \"to\": {\"name\": \"Boulder\"}, \"link\": \"/player/shares/1\"}, \"mine\": false}"
        const val SOCIAL = "{\"success\": true, \"enabled\": true, \"capped\": false, \"unseen\": 2, \"reactions\": [{\"id\": \"joy\", \"codepoint\": \"1f602\", \"emoji\": \"\", \"label\": \"joy\"}, {\"id\": \"heart\", \"codepoint\": \"2764_fe0f\", \"emoji\": \"\", \"label\": \"heart\"}, {\"id\": \"fire\", \"codepoint\": \"1f525\", \"emoji\": \"\", \"label\": \"fire\"}, {\"id\": \"scream\", \"codepoint\": \"1f631\", \"emoji\": \"\", \"label\": \"scream\"}, {\"id\": \"sob\", \"codepoint\": \"1f62d\", \"emoji\": \"\", \"label\": \"sob\"}, {\"id\": \"mindblown\", \"codepoint\": \"1f92f\", \"emoji\": \"\", \"label\": \"mindblown\"}, {\"id\": \"clap\", \"codepoint\": \"1f44f\", \"emoji\": \"\", \"label\": \"clap\"}, {\"id\": \"hearteyes\", \"codepoint\": \"1f60d\", \"emoji\": \"\", \"label\": \"hearteyes\"}, {\"id\": \"skull\", \"codepoint\": \"1f480\", \"emoji\": \"\", \"label\": \"skull\"}, {\"id\": \"wow\", \"codepoint\": \"1f62e\", \"emoji\": \"\", \"label\": \"wow\"}, {\"id\": \"hundred\", \"codepoint\": \"1f4af\", \"emoji\": \"\", \"label\": \"hundred\"}, {\"id\": \"popcorn\", \"codepoint\": \"1f37f\", \"emoji\": \"\", \"label\": \"popcorn\"}, {\"id\": \"thinking\", \"codepoint\": \"1f914\", \"emoji\": \"\", \"label\": \"thinking\"}, {\"id\": \"starstruck\", \"codepoint\": \"1f929\", \"emoji\": \"\", \"label\": \"starstruck\"}, {\"id\": \"party\", \"codepoint\": \"1f973\", \"emoji\": \"\", \"label\": \"party\"}, {\"id\": \"yawn\", \"codepoint\": \"1f971\", \"emoji\": \"\", \"label\": \"yawn\"}, {\"id\": \"heartbreak\", \"codepoint\": \"1f494\", \"emoji\": \"\", \"label\": \"heartbreak\"}, {\"id\": \"sparkles\", \"codepoint\": \"2728\", \"emoji\": \"\", \"label\": \"sparkles\"}], \"quick\": [\"joy\", \"heart\", \"fire\", \"scream\", \"sob\", \"mindblown\"], \"attribution\": \"Animated emoji: Noto Animated Emoji by Google, CC BY 4.0\", \"prefs\": {\"see\": \"everyone\", \"tell_sender\": true}}"
        const val MOMENTS = "{\"success\": true, \"see\": \"everyone\", \"reactions\": [{\"id\": 1, \"at\": 598, \"emoji\": \"scream\", \"profile_id\": 2, \"name\": \"Ada\", \"avatar_color\": \"#8B5CF6\", \"mine\": false}, {\"id\": 2, \"at\": 600, \"emoji\": \"scream\", \"profile_id\": 3, \"name\": \"Bo\", \"avatar_color\": \"#EC4899\", \"mine\": false}, {\"id\": 3, \"at\": 601, \"emoji\": \"mindblown\", \"profile_id\": 4, \"name\": \"Mia\", \"avatar_color\": \"#38BDF8\", \"mine\": false}, {\"id\": 4, \"at\": 603, \"emoji\": \"scream\", \"profile_id\": 5, \"name\": \"Sam\", \"avatar_color\": \"#F59E0B\", \"mine\": false}, {\"id\": 5, \"at\": 606, \"emoji\": \"fire\", \"profile_id\": 2, \"name\": \"Ada\", \"avatar_color\": \"#8B5CF6\", \"mine\": false}, {\"id\": 6, \"at\": 612, \"emoji\": \"joy\", \"profile_id\": 3, \"name\": \"Bo\", \"avatar_color\": \"#EC4899\", \"mine\": false}, {\"id\": 7, \"at\": 3000, \"emoji\": \"joy\", \"profile_id\": 2, \"name\": \"Ada\", \"avatar_color\": \"#8B5CF6\", \"mine\": false}, {\"id\": 8, \"at\": 3002, \"emoji\": \"joy\", \"profile_id\": 4, \"name\": \"Mia\", \"avatar_color\": \"#38BDF8\", \"mine\": false}, {\"id\": 9, \"at\": 3004, \"emoji\": \"skull\", \"profile_id\": 5, \"name\": \"Sam\", \"avatar_color\": \"#F59E0B\", \"mine\": false}, {\"id\": 10, \"at\": 5100, \"emoji\": \"sob\", \"profile_id\": 3, \"name\": \"Bo\", \"avatar_color\": \"#EC4899\", \"mine\": false}, {\"id\": 11, \"at\": 5102, \"emoji\": \"sob\", \"profile_id\": 4, \"name\": \"Mia\", \"avatar_color\": \"#38BDF8\", \"mine\": false}], \"heat\": [0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.2, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.6, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.4, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0], \"peaks\": [{\"at\": 602, \"count\": 6, \"emoji\": \"scream\"}, {\"at\": 3002, \"count\": 3, \"emoji\": \"joy\"}, {\"at\": 5101, \"count\": 2, \"emoji\": \"sob\"}], \"activity\": {\"people\": 4, \"reactions\": 11, \"top\": [\"scream\", \"joy\", \"sob\"]}, \"line\": \"4 people reacted\"}"
    }
}
