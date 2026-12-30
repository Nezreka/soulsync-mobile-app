package net.ssync.player.social

import java.time.ZoneId
import kotlinx.coroutines.test.runTest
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

/** soulsync's message routes, as they answer, and how a conversation is laid out */
class SocialMessagesTest {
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
    fun `who you write with, and who you could`() = runTest {
        answer(
            """{"state": "on", "words": null, "read_receipts": false, "text_max": 4000, "unread": 2,
               "conversations": [{"profile_id": "sp_1", "handle": "ada", "display_name": "Ada", "avatar_data_url": "", "avatar_color": "#224466", "can": "yes", "why_not": null, "unread": 2,
                 "last": {"id": "a", "n": 7, "mine": false, "kind": "text", "text": "hey", "at": 1790000000.25, "state": null, "why_not": null, "unread": true}}],
               "friends": [{"profile_id": "sp_2", "handle": "bo", "display_name": "Bo", "avatar_data_url": "", "avatar_color": "", "can": "off", "why_not": "They have not turned on messaging yet."}]}""",
        )
        val c = (social.conversations() as Reply.Ok).data
        assertEquals("GET /api/social/messages", asked())
        assertTrue(c.standing.writes)
        assertFalse(c.receipts)
        assertEquals(listOf("ada" to 2), c.conversations.map { it.handle to it.unread })
        assertEquals("hey", c.conversations[0].last?.text)
        assertEquals("Ada", c.conversations[0].person.name)
        assertEquals("They have not turned on messaging yet.", c.friends[0].whyNot)
        val off = c.with(Standing("off", "Messages are off for you."))
        assertFalse(off.standing.writes)
        assertEquals("what was there stays", 1, off.conversations.size)
    }

    @Test
    fun `one conversation, and the page before it`() = runTest {
        val body = """{"state": "waits", "words": "Not yet.", "read_receipts": true, "text_max": 4000,
            "person": {"handle": "ada vale", "display_name": "Ada", "can": "yes", "why_not": null},
            "messages": [{"id": "a", "n": 7, "mine": true, "kind": "text", "text": "hey", "at": 1790000000.25, "state": "delivered", "why_not": null, "unread": false}],
            "more": true, "safety_code": "12345 67890", "key_changed_at": 1790000001.5}"""
        answer(body)
        answer(body)
        val c = (social.conversation("ada vale") as Reply.Ok).data
        assertEquals("GET /api/social/messages/with/ada%20vale", asked())
        assertEquals(OutState.DELIVERED, c.messages[0].got)
        assertTrue(c.more)
        assertEquals("12345 67890", c.safetyCode)
        assertNull("waiting for metasync still takes what you write", c.whyNot)
        assertEquals("Messages are off for you.", c.copy(state = "off", words = null).whyNot)
        assertEquals("no friends", c.copy(person = c.person.copy(whyNot = "no friends")).whyNot)
        social.conversation("ada vale", before = 7)
        assertEquals("GET /api/social/messages/with/ada%20vale?before=7", asked())
    }

    @Test
    fun `writing, again, read, cleared and the switches`() = runTest {
        repeat(2) { answer("""{"ok": true, "message": {"id": "x", "n": 8, "mine": true, "kind": "text", "text": "hi", "at": 1.0, "state": "sent"}}""") }
        repeat(2) { answer("""{"ok": true}""") }
        repeat(3) { answer("""{"ok": true, "state": "on", "words": null, "read_receipts": true, "text_max": 4000}""") }
        assertEquals(8L, (social.write("ada", "hi \"you\"", "x") as Reply.Ok).data.n)
        assertEquals("""POST /api/social/messages/send {"handle":"ada","text":"hi \"you\"","id":"x"}""", asked())
        social.writeAgain("x")
        assertEquals("""POST /api/social/messages/again {"id":"x"}""", asked())
        social.readUpTo("ada", 9)
        assertEquals("""POST /api/social/messages/read {"handle":"ada","n":9}""", asked())
        social.clearMessages("ada")
        assertEquals("""POST /api/social/messages/clear {"handle":"ada"}""", asked())
        assertTrue((social.messageSettings(on = true) as Reply.Ok).data.writes)
        assertEquals("""POST /api/social/messages/settings {"on":true}""", asked())
        social.messageSettings(receipts = false)
        assertEquals("""POST /api/social/messages/settings {"read_receipts":false}""", asked())
        social.messageSettings(newKey = true)
        assertEquals("""POST /api/social/messages/settings {"new_key":true}""", asked())
    }

    @Test
    fun `no says why, and a server from before messages has none`() = runTest {
        answer("""{"error": "Messages are off for you."}""", 409)
        assertEquals("Messages are off for you.", (social.write("ada", "hi", "x") as Reply.Refused).error)
        answer("<html>not here</html>", 404)
        assertEquals(404, (social.unread() as Reply.Refused).code)
        answer("""{"on": true, "unread": 4}""")
        assertEquals(Unread(true, 4), (social.unread() as Reply.Ok).data)
    }

    // ── how it's drawn ──

    private val utc = ZoneId.of("UTC")
    private val noon = 1_790_078_400.0                 // 2026-09-22 12:00 UTC
    private fun said(n: Long, mine: Boolean, at: Double, id: String = "m$n") = ChatMessage(id = id, n = n, mine = mine, text = id, at = at)
    private fun List<TalkLine>.short() = map {
        when (it) {
            is TalkLine.Said -> it.message.id + (if (it.first) "[" else "") + (if (it.last) "]" else "")
            is TalkLine.Day -> "day"
            is TalkLine.New -> "new"
            is TalkLine.KeyChanged -> "key"
        }
    }

    @Test
    fun `days, runs, what's new and a changed key`() {
        val all = listOf(said(1, true, noon), said(2, true, noon + 60), said(3, false, noon + 90), said(4, false, noon + 700), said(5, false, noon + 86_400))
        assertEquals(listOf("day", "m1[", "m2]", "m3[]", "m4[]", "day", "m5[]"), linesOf(all, zone = utc).short())
        assertEquals("what's new starts its own run", listOf("day", "m1[]", "new", "m2[]", "m3[]"), linesOf(all.take(3), newFrom = 2, zone = utc).short())
        assertEquals(listOf("day", "m1[]", "key", "m2[]"), linesOf(listOf(all[0], all[1].copy(mine = false)), keyChangedAt = noon + 30, zone = utc).short())
        assertEquals("after the last one", listOf("day", "m1[]", "key"), linesOf(all.take(1), keyChangedAt = noon + 30, zone = utc).short())
        assertEquals("before the first one nobody needs to know", listOf("day", "m1[]"), linesOf(all.take(1), keyChangedAt = noon - 30, zone = utc).short())
        assertEquals(emptyList<TalkLine>(), linesOf(emptyList(), keyChangedAt = noon))
        val keys = linesOf(all, newFrom = 3, keyChangedAt = noon + 650, zone = utc).map { it.key }
        assertEquals("every row has a key of its own", keys.size, keys.toSet().size)
    }

    @Test
    fun `a day is one where you are`() {
        val late = 1_790_119_800.0                     // 23:30 UTC
        val next = ((late + 3600) * 1000).toLong()
        assertEquals(1, daysAgo(late, next, utc))
        assertEquals(0, daysAgo(late, next, ZoneId.of("America/Los_Angeles")))
        assertEquals(0, daysAgo(late + 7200, next, utc))
    }

    @Test
    fun `the newest answer wins and what's on its way goes last`() {
        val had = listOf(said(1, true, 1.0), said(2, true, 2.0))
        val now = listOf(said(2, true, 2.0).copy(state = "read"), said(3, false, 3.0))
        val going = listOf(said(Long.MAX_VALUE, true, 9.0, "going"))
        val all = together(going, had, now)
        assertEquals(listOf("m1", "m2", "m3", "going"), all.map { it.id })
        assertEquals(OutState.READ, all[1].got)
    }

    @Test
    fun `only a web address is a link`() {
        fun links(text: String) = pieces(text).mapNotNull { it.link }
        assertEquals(listOf("https://a.invalid/x?y=1"), links("see https://a.invalid/x?y=1. ok"))
        assertEquals(listOf(Piece("see "), Piece("http://a.invalid", "http://a.invalid"), Piece(")")), pieces("see http://a.invalid)"))
        assertEquals(emptyList<String>(), links("javascript:alert(1) file:///etc/passwd intent://x#Intent;end ssn://x https://"))
        for (text in listOf("plain", "", "a\nb", "https://a.invalid und https://b.invalid!")) assertEquals(text, pieces(text).joinToString("") { it.text })
    }

    @Test
    fun `a few emoji alone are big`() {
        for (yes in listOf("👍", "❤️", "👨‍👩‍👧‍👦", "✋🏽", "🇸🇪", "🇸🇪🇳🇴", "🎉 🎉 🎉")) assertTrue(yes, onlyEmoji(yes))
        for (no in listOf("", " ", "ok 👍", "1", "👍👍👍👍", "!", "🇸🇪🇳🇴🇩🇰🇫🇮", "\u200D")) assertFalse(no, onlyEmoji(no))
    }

    @Test
    fun `a state from next year says nothing`() {
        assertNull(ChatMessage(mine = true, state = "teleported").got)
        assertNull("theirs never has one", ChatMessage(mine = false, state = "read").got)
        assertEquals(OutState.GONE, ChatMessage(mine = true, state = "gone").got)
    }
}
