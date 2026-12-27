package net.ssync.player.eq

import kotlinx.coroutines.runBlocking
import net.ssync.player.fx.Effect
import net.ssync.player.fx.Effects
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicEqualizerTest {
    private var kept: String? = null
    private val pods = AudioOutput.of(8, "Pixel Buds Pro")!!
    private val bands = listOf(EqBand(freq = 105.0, gain = 6.4, q = 0.7))

    private fun equalizer(old: () -> EqSetting = { EqSetting() }) = MusicEqualizer({ kept }, { kept = it }, old)

    // ── the settings ────────────────────────────────────────────────────────

    @Test fun `what was set before this update goes on`() {
        val five = equalizer { EqSetting.fromOld(true, "custom", "6,4,0,-2,3") }.now
        assertTrue(five.on)
        assertEquals(listOf(6f, 6f, 5f, 4f, 1.5f, 0f, -1f, -1.5f, 1f, 3f), five.sliders())
        assertEquals("Rock", EqSetting.fromOld(true, "rock", "0,0,0,0,0").name())
        assertEquals(EqSetting(), EqSetting.fromOld(false, null, null))
        assertEquals("flat", EqSetting.fromOld(true, "from another build", "1,2").preset)
    }

    @Test fun `a slider goes on from the preset, and what's set is there next time`() {
        val eq = equalizer()
        eq.preset("bass")
        val was = eq.now.sliders()
        eq.slide(9, 3.26f)
        assertEquals(EqSetting.CUSTOM, eq.now.preset)
        assertEquals(was.dropLast(1) + 3.5f, eq.now.sliders())
        assertEquals(eq.now, equalizer().now)
    }

    @Test fun `straight to a dac is for that dac, and for nothing without one`() {
        val eq = equalizer()
        eq.straight(true)
        assertEquals("the speaker is no dac", false, eq.book.value.straight(eq.output.value))
        val dac = AudioOutput(AudioOutput.Kind.USB, "FiiO", "usb:FiiO")
        eq.movedTo(dac)
        assertEquals(false, eq.book.value.straight(dac))
        eq.straight(true)
        assertEquals(true, equalizer().book.value.straight(dac))
        assertEquals(false, eq.book.value.straight(dac.copy(key = "usb:other")))
        eq.straight(false)
        assertEquals(false, equalizer().book.value.straight(dac))
    }

    @Test fun `under a finger it's heard at once and written down at the end`() {
        val eq = equalizer()
        eq.slide(0, 4f)
        val before = kept
        val heard = eq.sound
        eq.slide(0, 5f, kept = false)
        assertNotSame(heard, eq.sound)
        assertEquals(before, kept)
        eq.keep()
        assertEquals(5f, equalizer().now.sliders()[0])
    }

    @Test fun `something else in the settings is no new sound`() {
        val eq = equalizer()
        eq.preset("bass")
        val heard = eq.sound
        eq.add("Other", 0.0, bands)
        eq.preset("bass")
        eq.movedTo(pods)
        assertEquals(EqSliders.preset("bass")!!.gains, eq.now.sliders())
        val again = eq.sound
        eq.ownForThis(true)
        assertSame("the same setting under another name", again, eq.sound)
        assertNotNull(heard)
    }

    // ── each output its own ─────────────────────────────────────────────────

    @Test fun `a dial is kept with the output, works with the bands off, and is no new sound for them`() {
        val eq = equalizer()
        eq.preset("rock")
        val bands = eq.sound
        eq.set { it.copy(effects = it.effects.with(Effect.ROOM, 40)) }
        assertSame(bands, eq.sound)
        assertEquals(40, eq.effects.room)
        eq.set { it.copy(on = false) }
        assertEquals(null to 40, eq.sound to eq.effects.room)
        eq.movedTo(pods)
        eq.ownForThis(true)
        eq.set { it.copy(effects = Effects.NONE) }
        assertEquals(0, eq.effects.room)
        eq.movedTo(AudioOutput.SPEAKER)
        assertEquals(40, eq.effects.room)
        assertEquals(40, equalizer().effects.room)
    }

    @Test fun `headphones with a setting of their own get it back when they're back`() {
        val eq = equalizer()
        eq.preset("rock")
        eq.movedTo(pods)
        assertEquals("rock", eq.now.preset)      // nobody said otherwise
        eq.ownForThis(true)
        eq.add("Pixel Buds", -6.1, bands)
        eq.movedTo(AudioOutput.SPEAKER)
        assertEquals("rock", eq.now.preset)
        assertNull(eq.now.curve)
        eq.preset("night")
        eq.movedTo(pods)
        assertEquals("Pixel Buds", eq.now.name())
        eq.ownForThis(false)
        assertEquals("night", eq.now.preset)
    }

    @Test fun `the output that plays is the one picked`() {
        val speaker = 2 to "Pixel 9"
        assertEquals(AudioOutput.SPEAKER, AudioOutput.pick(listOf(speaker, 1 to "Pixel 9")))
        assertEquals("Pixel Buds Pro", AudioOutput.pick(listOf(speaker, 3 to "", 8 to " Pixel Buds Pro ")).name)
        assertEquals("usb:FiiO KA5", AudioOutput.pick(listOf(speaker, 4 to "", 22 to "FiiO KA5")).key)
        assertEquals("wired", AudioOutput.pick(listOf(speaker, 4 to "whatever it says today")).key)
        assertEquals(AudioOutput.Kind.HDMI, AudioOutput.pick(listOf(9 to "SHIELD", 2 to "SHIELD")).kind)
        assertEquals("Bluetooth", AudioOutput.pick(listOf(26 to "")).name)
    }

    // ── curves ──────────────────────────────────────────────────────────────

    @Test fun `a change to a curve is heard on every output it's on`() {
        val eq = equalizer()
        val curve = eq.add("  Two   words ", -99.0, bands)
        assertEquals("Two words" to -40.0, curve.name to curve.preampDb)
        eq.movedTo(pods)
        eq.ownForThis(true)
        eq.edit { it.copy(id = "never", name = "Renamed") }
        eq.movedTo(AudioOutput.SPEAKER)
        assertEquals(curve.id to "Renamed", eq.now.curve?.id to eq.now.curve?.name)
        assertEquals(listOf("Renamed"), eq.book.value.curves.map { it.name })
        eq.drop(curve.id)
        assertEquals(EqSetting(), eq.now)
        eq.movedTo(pods)
        assertFalse(eq.now.on)
        assertTrue(eq.book.value.curves.isEmpty())
    }

    // ── the server ──────────────────────────────────────────────────────────

    /** a server with a list, as api/player.py answers */
    private class Server(vararg names: String) {
        val list = names.associateBy({ it }, { """{"id":"$it","name":"$it","preampDb":-3,"filters":[{"on":true,"kind":"lowshelf","freq":105,"gain":3,"q":0.7}],"new":1}""" }).toMutableMap()
        val asked = ArrayList<String>()
        var code = 200
        var error = ""
        var during: () -> Unit = {}
        val client = EqClient("http://127.0.0.1:9/", OkHttpClient.Builder().addInterceptor { chain ->
            val r = chain.request()
            asked += "${r.method} ${r.url.encodedPath}${r.url.encodedQuery?.let { "?$it" }.orEmpty()}"
            if (code < 0) throw java.io.IOException("no network")
            val id = r.url.pathSegments.last()
            if (code == 200) when (r.method) {
                "PUT" -> list[id] = Buffer().also { r.body!!.writeTo(it) }.readUtf8()
                "DELETE" -> list.remove(id)
            }
            if (r.method == "PUT") during()
            val body = if (code != 200) """{"success":false,"error":"$error"}""" else """{"success":true,"curves":[${list.values.joinToString(",")}],"headphones":[{"id":"a/b c","name":"HD 650","by":"oratory1990"}],"text":"Preamp: -1 dB"}"""
            Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(code).message("x").body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
    }

    @Test fun `the list is the server's, with what was made here`() = runBlocking {
        val server = Server("b", "C")
        val eq = equalizer()
        val mine = eq.add("aa", -6.1, bands)
        assertNull(eq.sync(server.client))
        assertEquals(listOf("aa", "b", "C"), eq.book.value.curves.map { it.name })
        assertTrue(eq.book.value.unsent.isEmpty())
        val sent = server.list.getValue(mine.id)
        assertTrue(sent, sent.contains(""""kind":"peak"""") && sent.contains(""""on":true""") && sent.contains(""""preampDb":-6.1"""))
        eq.drop("b")
        assertNull(eq.sync(server.client))
        assertEquals(setOf("C", mine.id), server.list.keys)
        assertEquals(listOf("aa", "C"), eq.book.value.curves.map { it.name })
    }

    @Test fun `one changed at the desk plays that way here`() = runBlocking {
        val server = Server("b")
        val eq = equalizer()
        eq.sync(server.client)
        eq.play(eq.book.value.curves.single())
        server.list["b"] = """{"id":"b","name":"Better","preampDb":-5,"filters":[]}"""
        eq.sync(server.client)
        assertEquals("Better", eq.now.name())
    }

    @Test fun `with no server in reach nothing is lost, and it goes the next time`() = runBlocking {
        val server = Server("b").apply { code = -1 }
        val eq = equalizer()
        eq.add("mine", 0.0, bands)
        eq.drop("b")
        assertEquals(MusicEqualizer.OUT_OF_REACH, eq.sync(server.client))
        val later = equalizer()
        assertEquals(listOf("mine"), later.book.value.curves.map { it.name })
        server.code = 200
        assertNull(later.sync(server.client))
        assertEquals(listOf("mine"), later.book.value.curves.map { it.name })
        assertEquals(1, server.list.size)
    }

    @Test fun `a no from the server is said, an old one's in words`() = runBlocking {
        val server = Server().apply { code = 400; error = "60 curves are saved already: delete one first" }
        val eq = equalizer()
        eq.add("mine", 0.0, bands)
        assertEquals("60 curves are saved already: delete one first", eq.sync(server.client))
        assertEquals("it stays here", 1, eq.book.value.curves.size)
        server.code = 404
        assertEquals(MusicEqualizer.OLD_SERVER, eq.sync(server.client))
        assertTrue(eq.now.on)
    }

    @Test fun `a change made while it was being sent goes too`() = runBlocking {
        val server = Server()
        val eq = equalizer()
        val curve = eq.add("mine", 0.0, bands)
        var once = true
        server.during = {
            if (once) {
                once = false
                eq.edit { it.copy(preampDb = -9.0) }
            }
        }
        eq.sync(server.client)
        assertEquals(setOf(curve.id), eq.book.value.unsent)
        assertEquals(-9.0, eq.now.curve!!.preampDb, 0.0)
        eq.sync(server.client)
        assertTrue(server.list.getValue(curve.id).contains("-9.0"))
        assertTrue(eq.book.value.unsent.isEmpty())
    }

    @Test fun `headphones are asked for by their name and got by their id`() = runBlocking {
        val server = Server()
        assertEquals(listOf(Headphones("a/b c", "HD 650", "oratory1990")), (server.client.find("hd 650 & more") as net.ssync.player.Reply.Ok).data)
        assertEquals("Preamp: -1 dB", (server.client.file("a/b c") as net.ssync.player.Reply.Ok).data)
        assertEquals(listOf("GET /api/player/headphones?q=hd%20650%20%26%20more", "GET /api/player/headphones?id=a%2Fb%20c"), server.asked)
    }
}
