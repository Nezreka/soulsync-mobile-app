package net.ssync.player.skins

import kotlinx.coroutines.runBlocking
import net.ssync.player.Reply
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** the looks people share, as core/player/skins.py answers them */
class SharedSkinsTest {
    private lateinit var server: MockWebServer
    private lateinit var skins: SkinClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        skins = SkinClient("http://127.0.0.1:${server.port}/", OkHttpClient())
    }

    @After
    fun tearDown() = server.shutdown()

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))

    private fun row(id: String, name: String, yours: Boolean = false, stage: String = "cassette") = """{"yours": $yours, "profile": {"name": "Ana", "id": 1},
        "skin": {"id": "$id", "name": "$name", "v": 1, "stage": "$stage", "back": {"kind": "flat", "colors": ["#101010"], "dim": 0.62, "grain": false},
        "ink": "#FFFFFF", "accent": "${'$'}main+0.25", "seek": "dots", "font": "hand", "corner": 22, "parts": {"shell": "#FF2E93@0.55"}}}"""

    @Test
    fun aSharedLookSaysWhoItsFromAndANewerOneIsLeftOut() = runBlocking {
        answer("""{"success": true, "skins": [${row("night", "Night")}, ${row("holo", "Holo", stage = "hologram")}, {"skin": 7}, ${row("mine", "Mine", yours = true)}]}""")
        val got = (skins.shared() as Reply.Ok).data
        assertEquals(listOf("Night" to "Ana", "Mine" to "You"), got.map { it.skin.name to it.skin.by })
        assertEquals(listOf(false, true), got.map { it.yours })
        assertEquals("#FF2E93@0.55", got.first().skin.parts["shell"])
        answer("{}", 404)
        assertEquals(404, (skins.shared() as Reply.Refused).code)
    }

    @Test
    fun oneOfYoursIsSentWholeAndTakenBack() = runBlocking {
        answer("""{"success": true}""")
        answer("""{"success": true, "deleted": true}""")
        val mine = Skin("my-tape", "My Tape", stage = "cassette", parts = mapOf("shell" to "#111111"))
        assertTrue(skins.share(mine) is Reply.Ok)
        val sent = server.takeRequest()
        assertEquals("PUT /api/player/skins/my-tape", "${sent.method} ${sent.path}")
        // with what it leaves as it is, too: another version may have other defaults
        assertEquals(mine, Skin.read(sent.body.readUtf8()).getOrThrow())
        assertTrue(skins.unshare("my-tape") is Reply.Ok)
        assertEquals("DELETE /api/player/skins/my-tape", server.takeRequest().let { "${it.method} ${it.path}" })
    }

    private fun shared(id: String, name: String, yours: Boolean = false, by: String = "Ana") = SharedSkin(id, Skin(id, name, by = by, seek = "dots"), yours)

    @Test
    fun whatYouHaveAlreadyIsntOfferedAgain() {
        val own = listOf(Skin("night-2", "Night", by = "Ana", seek = "dots"), Skin("my-tape", "My Tape", seek = "line"))
        // yours under the same id is the one you have, changed since
        assertEquals(emptyList<SharedSkin>(), SkinStore.offered(own, listOf(shared("night", "Night"), shared("my-tape", "My Tape", yours = true))))
        // somebody else's under an id of yours is another look
        assertEquals(listOf("my-tape-2"), SkinStore.offered(own, listOf(shared("my-tape", "My Tape"))).map { it.skin.id })
    }

    @Test
    fun everyOneOfferedHasAnIdOfItsOwnHere() {
        val got = SkinStore.offered(emptyList(), listOf(shared("glow", "Glow"), shared("blue", "Blue"), shared("blue", "Blue", by = "Ben")))
        assertEquals(listOf("glow-2", "blue", "blue-2"), got.map { it.skin.id })
        assertEquals(listOf("glow", "blue", "blue"), got.map { it.id })
    }

    @Test
    fun aLookGetsANameBeforeItsShared() {
        val on = Skin("my-glow", "My Glow")
        val own = listOf(on, Skin("other", "Other"))
        val (all, named) = SkinStore.name(own, on, "  Sunday   rain ")
        assertEquals("sunday-rain" to "Sunday rain", named.id to named.name)
        assertEquals(listOf("sunday-rain", "other"), all.map { it.id })
        assertEquals("my-glow", SkinStore.name(own, on, "My Glow").second.id)
        // you share another one by that name from another phone
        assertEquals("my-glow-2", SkinStore.name(own, on, "My Glow", listOf("my-glow")).second.id)
        assertEquals("other-2", SkinStore.name(own, on, "Other").second.id)
        assertEquals("My Glow", SkinStore.name(own, on, "   ").second.name)
        assertFalse(SkinStore.same(on, named))
        assertTrue(SkinStore.same(on, on.copy(id = "x", by = "Ana")))
    }

    @Test
    fun aChangeToAChangedLookDoesntSayMyTwice() {
        val (_, mine) = SkinStore.change(emptyList(), Skin("night", "My Night", by = "Ana")) { it.copy(seek = "line") }
        assertEquals("My Night" to "You", mine.name to mine.by)
    }
}
