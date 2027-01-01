package net.ssync.app.player.social

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** a page that's deleted is gone, one that couldn't be is still there */
class DeletePageTest {
    private val asked = CopyOnWriteArrayList<String>()
    /** a server that answers when it's told to */
    @Volatile private var answers = CountDownLatch(0)
    @Volatile private var says: Pair<Int, String> = 200 to """{"ok": true}"""
    @Volatile private var overview = """{"profile": {"handle": "robin", "display_name": "Robin", "enabled": true}, "friends": [{"handle": "ada"}], "incoming": [{"friendship_id": "a", "profile": {"handle": "bo"}}]}"""
    private val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val path = chain.request().url.encodedPath
        asked += path
        if (path.endsWith("/profile/delete")) answers.await(5, TimeUnit.SECONDS)
        val (code, body) = if (path.endsWith("/profile/delete")) says.also { if (it.first == 200) overview = """{"profile": null}""" } else 200 to overview
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x").body(body.toResponseBody("application/json".toMediaType())).build()
    }).build()
    private val api = PlayerApiClient("http://server.invalid", http)
    private val people = SocialPeople(api, CoroutineScope(Dispatchers.Unconfined))

    @After
    fun tearDown() {
        SocialPeople.asks.intValue = 0
        Talks.forget()
    }

    /** the answer, and what the page looked like when it came */
    private fun delete(): Pair<Reply<Unit>, Boolean> = runBlocking {
        val heard = kotlinx.coroutines.CompletableDeferred<Pair<Reply<Unit>, Boolean>>()
        people.deletePage { heard.complete(it to (people.data?.profile != null)) }
        withTimeout(5_000) {
            heard.await().also { while (people.busy != null) kotlinx.coroutines.delay(5) }
        }
    }

    @Test
    fun `gone, with everything that hung on it`() = runBlocking {
        people.load()
        assertEquals(1, SocialPeople.asks.intValue)
        people.draft = people.data!!.profile!!.copy(bio = "not saved")
        Talks.unread.intValue = 3
        val before = Talks.of(api)
        val (said, stood) = delete()
        assertEquals(Reply.Ok(Unit), said)
        assertTrue("the remote is moved while the button is still there", stood)
        assertNotNull(people.data)
        assertNull(people.data?.profile)
        assertNull(people.draft)
        assertEquals(emptyList<Person>(), people.data?.friends)
        assertEquals(0, SocialPeople.asks.intValue)
        assertEquals(0, Talks.unread.intValue)
        assertTrue("what was written isn't kept in memory", before !== Talks.of(api))
    }

    @Test
    fun `metasync didn't answer, so it's still there and says why`() = runBlocking {
        people.load()
        says = 502 to """{"ok": false, "error": "MetaSync didn't answer", "message": "MetaSync didn't answer"}"""
        val (said, _) = delete()
        assertEquals("MetaSync didn't answer.", said.why())
        assertFalse(said.wantsABrowser)
        assertEquals("robin", people.data?.profile?.handle)
        assertEquals(1, people.data?.friends?.size)
    }

    @Test
    fun `a server up to 3_8_0 only lets a browser do it`() = runBlocking {
        people.load()
        says = 403 to """{"error": "device_not_allowed", "message": "Paired devices can't use this."}"""
        val (said, _) = delete()
        assertTrue(said.wantsABrowser)
        assertEquals("robin", people.data?.profile?.handle)
        assertNull("the button works again", people.busy)
    }

    @Test
    fun `pressed twice, asked once`() = runBlocking {
        people.load()
        asked.clear()
        answers = CountDownLatch(1)
        val heard = AtomicInteger()
        people.deletePage { heard.incrementAndGet() }
        people.deletePage { heard.incrementAndGet() }
        answers.countDown()
        withTimeout(5_000) { while (people.busy != null || heard.get() == 0) kotlinx.coroutines.delay(5) }
        assertEquals(1, asked.count { it.endsWith("/profile/delete") })
        assertEquals(1, heard.get())
    }
}
