package net.ssync.player.social

import kotlinx.coroutines.test.runTest
import net.ssync.player.Reply
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** the rules before the first thing that's shared, blocking, and reports */
class SocialSafetyTest {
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

    private val rulesFirst = """{"error": "Sharing has a few rules to agree to first.", "message": "Sharing has a few rules to agree to first.", "code": "rules"}"""

    @Test
    fun `a yes to the rules, and what was asked for goes out once more`() = runTest {
        answer(rulesFirst, 409)
        answer("""{"ok": true, "message": {"id": "m1", "n": 3, "mine": true, "text": "hey", "state": "waiting"}}""")
        var questions = 0
        social.askRules = { questions++; true }
        val r = social.write("ada", "hey", "m1")
        assertEquals("m1", (r as Reply.Ok).data.id)
        assertEquals(1, questions)
        val first = asked()
        assertEquals("POST /api/social/messages/send {\"handle\":\"ada\",\"text\":\"hey\",\"id\":\"m1\"}", first)
        assertEquals("the same message, not a second one", first, asked())
    }

    @Test
    fun `a no sends nothing, and says so`() = runTest {
        answer(rulesFirst, 409)
        social.askRules = { false }
        val r = social.ask("ada") as Reply.Refused
        assertEquals("Nothing was shared. It needs a yes to the rules first.", r.error)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `it's asked once, whatever the server says the second time`() = runTest {
        repeat(2) { answer(rulesFirst, 409) }
        var questions = 0
        social.askRules = { questions++; true }
        assertTrue(social.ask("ada") is Reply.Refused)
        assertEquals(1, questions)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `other noes never bring the rules up, and with nobody to ask the server's sentence stands`() = runTest {
        answer("""{"error": "handle_taken", "message": "Somebody has that name.", "code": "handle_taken"}""", 409)
        answer("<html>busy</html>", 503)
        answer(rulesFirst, 409)
        social.askRules = { throw AssertionError("asked for nothing") }
        assertEquals("Somebody has that name.", (social.ask("ada") as Reply.Refused).error)
        assertEquals(Reply.Refused(503, ""), social.ask("ada"))
        social.askRules = null
        assertEquals("Sharing has a few rules to agree to first.", (social.ask("ada") as Reply.Refused).error)
    }

    @Test
    fun `the rules come in the server's words`() = runTest {
        answer(
            """{"ok": true, "accepted": false, "version": 2, "title": "Before you share", "intro": "Hello.", "rules": ["Be kind."], "outro": "Bye.",
                "terms_url": "https://ssync.net/terms/", "reasons": [{"id": "spam", "words": "Spam or a scam"}], "note_max": 400, "messages_max": 7}""",
        )
        answer("""{"ok": true}""")
        val r = (social.rules() as Reply.Ok).data
        assertEquals("GET /api/social/rules", asked())
        assertEquals(SocialRules(false, 2, "Before you share", "Hello.", listOf("Be kind."), "Bye.", "https://ssync.net/terms/", listOf(ReportReason("spam", "Spam or a scam")), 400, 7), r)
        assertTrue(social.acceptRules(r.version) is Reply.Ok)
        assertEquals("POST /api/social/rules/accept {\"version\":2}", asked())
    }

    @Test
    fun `blocking and reporting ask their own routes`() = runTest {
        repeat(4) { answer("""{"ok": true}""") }
        social.block("ada")
        social.reportPerson("ada", Complaint("spam", "again and again"))
        social.reportPlaylist("pl_9", Complaint("copyright"))
        social.reportMessages("ada", listOf("a", "b"), Complaint("hate"))
        assertEquals("POST /api/social/friends/block {\"target_handle\":\"ada\"}", asked())
        assertEquals("POST /api/social/report {\"target_handle\":\"ada\",\"reason\":\"spam\",\"note\":\"again and again\"}", asked())
        assertEquals("POST /api/playlist-catalog/report {\"catalog_id\":\"pl_9\",\"reason\":\"copyright\",\"note\":\"\"}", asked())
        assertEquals("POST /api/social/messages/report {\"handle\":\"ada\",\"ids\":[\"a\",\"b\"],\"reason\":\"hate\",\"note\":\"\"}", asked())
    }

    @Test
    fun `somebody you blocked is blocked, whatever else they were`() = runTest {
        answer(
            """{"profile": {"handle": "me", "enabled": true}, "configured": true, "blocked": [{"friendship_id": "4", "profile": {"handle": "bo"}}],
                "outgoing": [{"friendship_id": "5", "profile": {"handle": "bo"}}]}""",
        )
        assertEquals(Tie.BLOCKED, (social.overview() as Reply.Ok).data.knows("bo"))
    }
}
