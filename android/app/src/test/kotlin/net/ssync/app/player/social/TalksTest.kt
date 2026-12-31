package net.ssync.app.player.social

import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import net.ssync.player.PlayerApiClient
import net.ssync.player.social.ChatFriend
import net.ssync.player.social.ChatMessage
import net.ssync.player.social.Person
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** what's kept of a conversation while the server is asked for it again and again */
class TalksTest {
    private val asked = ArrayList<String>()
    private var says: (String) -> Pair<Int, String> = { 200 to "{}" }
    private val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val url = chain.request().url
        val path = url.encodedPath.removePrefix("/api/social/messages") + url.query?.let { "?$it" }.orEmpty()
        val (code, body) = synchronized(asked) { asked += path; says(path) }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("x").code(code).body(body.toResponseBody("application/json".toMediaType())).build()
    }).build()
    private val api = PlayerApiClient("http://server.invalid", http)
    private val talks = Talks(api, CoroutineScope(Dispatchers.Unconfined))

    @After
    fun tearDown() = Talks.forget()

    private fun message(n: Int, mine: Boolean = false, unread: Boolean = false) =
        """{"id": "m$n", "n": $n, "mine": $mine, "kind": "text", "text": "t$n", "at": $n.0, "state": ${if (mine) "\"sent\"" else "null"}, "unread": $unread}"""

    private fun page(vararg messages: String, more: Boolean = false) =
        200 to """{"state": "on", "person": {"handle": "ada", "display_name": "Ada"}, "messages": [${messages.joinToString()}], "more": $more}"""

    private fun ids(talk: Talk) = talk.messages.map { it.id }

    @Test
    fun `what was on the screen stays when the newest page moves on`() = runBlocking {
        val talk = talks.with("ada")
        says = { page(message(1), message(2), more = true) }
        talk.load()
        assertTrue(talk.more)
        says = { page(message(2), message(3)) }
        talk.load()
        assertEquals(listOf("m1", "m2", "m3"), ids(talk))
        assertTrue("only the first answer knows whether there are earlier ones", talk.more)
    }

    @Test
    fun `new is what was unread when it was opened`() = runBlocking {
        val talk = talks.with("ada")
        talk.opened()
        says = { page(message(1), message(2, unread = true), message(3, unread = true)) }
        talk.load()
        assertEquals(2L, talk.newFrom)
        says = { page(message(3), message(4, unread = true)) }
        talk.load()
        assertEquals("what comes while you look isn't new", 2L, talk.newFrom)
        talk.opened()
        assertNull(talk.newFrom)
        talk.load()
        assertEquals(4L, talk.newFrom)
    }

    @Test
    fun `read once, and only what wasn't`() = runBlocking {
        val talk = talks.with("ada")
        says = { page(message(1, unread = true), message(2, unread = true)) }
        talk.load()
        Talks.unread.intValue = 5
        asked.clear()
        says = { 503 to "" }
        talk.read()
        assertEquals("the server didn't take it, so it's still unread", 5, Talks.unread.intValue)
        says = { if (it.isEmpty()) 503 to "" else 200 to """{"ok": true}""" }
        talk.read()
        assertEquals(3, Talks.unread.intValue)
        assertTrue(talk.messages.none { it.unread })
        talk.read()
        assertEquals(2, asked.count { it == "/read" })
    }

    @Test
    fun `an old server, and one that doesn't answer`() = runBlocking {
        says = { 404 to "" }
        talks.load()
        assertEquals(Talks.OLDER_SERVER, talks.problem)
        says = { 200 to """{"state": "on", "unread": 2, "conversations": [], "friends": []}""" }
        talks.load()
        assertNull(talks.problem)
        assertEquals(2, Talks.unread.intValue)
        assertTrue(Talks.on.value)
        says = { 500 to "" }
        talks.load()
        assertNull("what was there stays there", talks.problem)
        val talk = talks.with("nobody")
        says = { 404 to """{"error": "that profile wasn't found"}""" }
        talk.load()
        assertEquals("@nobody isn't one of your friends.", talk.problem)
    }

    @Test
    fun `only friends with messages on, while yours are on`() {
        val friend = Person("ada", messageKey = "k")
        assertFalse(canWriteTo(friend))
        Talks.on.value = true
        assertTrue(canWriteTo(friend))
        assertFalse(canWriteTo(Person("bo")))
        assertFalse(canWriteTo(null))
    }

    @Test
    fun `the line under a name`() {
        val ada = ChatFriend("ada", "Ada")
        assertEquals("@ada", underOf(ada))
        assertEquals("They have not turned on messaging yet.", underOf(ada.copy(whyNot = "They have not turned on messaging yet.")))
        assertEquals("You: one two", underOf(ada.copy(last = ChatMessage(mine = true, text = "one\n two "))))
        assertEquals("Something new", underOf(ada.copy(last = ChatMessage(kind = "other", text = ""))))
    }

    @Test
    fun `letters are counted the way the server does`() {
        assertEquals(3998, lettersLeft(" 👍a ", 4000))
        assertEquals(-1, lettersLeft("a".repeat(4001), 4000))
    }

    @Test
    fun `days have names for a week`() {
        val utc = ZoneId.of("UTC")
        val now = 1_790_078_400_000                    // 2026-09-22, a Tuesday
        fun day(ago: Int) = dayWords(now / 1000.0 - ago * 86_400, now, utc, Locale.ENGLISH) { d, year -> "$d $year" }
        assertEquals(listOf("Today", "Yesterday", "Sunday", "Wednesday", "2026-09-15 false", "2025-12-26 true"), listOf(0, 1, 2, 6, 7, 270).map(::day))
        assertEquals("Ada's safety code changed yesterday. They made a new one, or moved to a new server.", changedWords("Ada", "Yesterday", true))
        assertEquals("Ada's safety code changed Sunday. They made a new one, or moved to a new server.", changedWords("Ada", "Sunday", false))
    }

    @Test
    fun `the code in rows two people can read out`() {
        assertEquals("1  2  3  4\n5  6", codeRows("1 2 3 4 5 6"))
        assertEquals("", codeRows(""))
    }
}
