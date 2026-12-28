package net.ssync.player.speakers

import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import net.ssync.player.speakers.SpeakerLink.Look
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** a speaker as they are: takes an address, asks for a look first, then reads */
internal class PretendSpeaker(private val takes: (Map<String, String>) -> Boolean = { true }, private val wantsLook: Boolean = true) {
    private val door = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    val told = CopyOnWriteArrayList<String>()
    @Volatile var heard = ByteArray(0)
        private set
    @Volatile var headers: Map<String, String> = emptyMap()
        private set
    @Volatile var url = ""
    @Volatile var volume = 20
    @Volatile var muted = false
    @Volatile private var line: Socket? = null
    @Volatile private var state = "NO_MEDIA_PRESENT"

    val speaker = Speaker("one", "Pretend", host = "127.0.0.1", transport = at("av"), volume = at("rc"), formats = at("cm"))
    private fun at(what: String) = "http://127.0.0.1:${door.localPort}/$what"

    init {
        thread(isDaemon = true) {
            while (!door.isClosed) runCatching { door.accept() }.getOrNull()?.use(::answer)
        }
    }

    private fun answer(who: Socket) {
        val from = who.getInputStream().buffered()
        val (_, head) = HttpHead.read(from) ?: return
        val body = ByteArray(head["content-length"]!!.toInt()).also { var n = 0; while (n < it.size) n += from.read(it, n, it.size - n) }.toString(Charsets.UTF_8)
        val what = head["soapaction"]!!.trim('"').substringAfter('#')
        told += what
        val call = with(SpeakerXml) { read(body)!!.all(what).single().inside().associate { it.called() to it.textContent } }
        var code = 200
        var said = ""
        when (what) {
            "GetProtocolInfo" -> said = "<Source></Source><Sink>http-get:*:audio/mpeg:*,http-get:*:audio/x-wav:*</Sink>"
            "SetAVTransportURI" -> { hangUp(); url = call["CurrentURI"]!! }
            "Play" -> play()
            "Stop" -> { hangUp(); state = "STOPPED" }
            "GetTransportInfo" -> said = "<CurrentTransportState>$state</CurrentTransportState>"
            "GetMediaInfo" -> said = "<CurrentURI>${SpeakerXml.safe(url)}</CurrentURI>"
            "GetPositionInfo" -> said = "<RelTime>0:00:01</RelTime>"
            "GetVolume" -> said = "<CurrentVolume>$volume</CurrentVolume>"
            "SetVolume" -> volume = call["DesiredVolume"]!!.toInt()
            "GetMute" -> said = "<CurrentMute>${if (muted) 1 else 0}</CurrentMute>"
            "SetMute" -> muted = call["DesiredMute"] == "1"
            else -> code = 500
        }
        val xml = "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body><u:${what}Response xmlns:u=\"x\">$said</u:${what}Response></s:Body></s:Envelope>"
        who.getOutputStream().write("HTTP/1.1 $code X\r\nContent-Length: ${xml.toByteArray().size}\r\n\r\n$xml".toByteArray())
    }

    private fun open(): Pair<Socket, java.io.InputStream> {
        val to = URI(url)
        val s = Socket(to.host, to.port)
        s.getOutputStream().write("GET ${to.path} HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
        return s to s.getInputStream().buffered()
    }

    private fun play() {
        state = "TRANSITIONING"
        thread(isDaemon = true) {
            runCatching {
                if (wantsLook) open().let { (s, from) -> HttpHead.read(from); s.close() }
                val (s, from) = open()
                line = s
                val (_, h) = HttpHead.read(from)!!
                headers = h
                if (!takes(h)) { s.close(); state = "STOPPED"; return@runCatching }
                state = "PLAYING"
                val out = ByteArrayOutputStream()
                val piece = ByteArray(4096)
                while (true) {
                    val n = from.read(piece)
                    if (n < 0) break
                    out.write(piece, 0, n)
                    heard = out.toByteArray()
                }
            }
        }
    }

    /** somebody else plays something on it */
    fun taken() { hangUp(); url = "http://192.168.1.9/other.mp3" }
    /** its own buttons */
    fun pauseHere() { state = "PAUSED_PLAYBACK" }
    fun playHere() { state = "PLAYING" }
    fun stopHere() { hangUp(); state = "STOPPED" }
    fun hangUp() { runCatching { line?.close() }; line = null }
    fun close() { hangUp(); door.close() }
}

class SpeakerLinkTest {
    private var pretend: PretendSpeaker? = null
    private var link: SpeakerLink? = null

    @After
    fun end() {
        link?.close(stop = false)
        pretend?.close()
    }

    private fun link(p: PretendSpeaker): SpeakerLink {
        pretend = p
        return SpeakerLink(p.speaker, SoundMix(8000), SoundServer(8000, InetAddress.getByName("127.0.0.1"))).also { link = it }
    }

    private fun until(ms: Long = 4000, what: () -> Boolean) {
        val end = System.nanoTime() + ms * 1_000_000
        while (!what()) {
            assertTrue("waited too long", System.nanoTime() < end)
            Thread.sleep(20)
        }
    }

    @Test
    fun `a speaker gets a wav that goes on, with what the phone plays in it`() {
        val p = PretendSpeaker()
        val l = link(p)
        assertEquals(Opened.Yes(Wire.WAV), l.open(null))
        assertEquals("audio/wav", p.headers["content-type"])
        assertEquals("RIFF", String(p.heard, 0, 4))
        assertEquals(Look.HERE, l.look())
        // a sound of the phone's
        val start = System.nanoTime()
        val lane = l.mix.lane(8000, 2) { (System.nanoTime() - start) * 8000 / 1_000_000_000 }
        val b = ByteBuffer.allocateDirect(8000 * 4).order(ByteOrder.nativeOrder())
        repeat(8000) { i -> repeat(2) { b.putShort((i + 1).toShort()) } }
        b.flip()
        lane.write(b, b.remaining())
        fun mine(): List<Int> {
            val all = p.heard
            val s = ByteBuffer.wrap(all, 44, (all.size - 44) / 4 * 4).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            return (0 until s.limit() / 2).map { s.get(it * 2).toInt() }.dropWhile { it == 0 }
        }
        until { mine().size > 4000 }
        // every one of them, in order, from the first
        assertEquals((1..4000).toList(), mine().take(4000))
        l.close(stop = true)
        assertEquals("Stop", p.told.last())
    }

    @Test
    fun `a look that's answered late doesn't take the sound from the one that listens`() {
        val server = SoundServer(8000, InetAddress.getByName("127.0.0.1"))
        try {
            val to = URI(server.address(1))
            fun call() = Socket(to.host, to.port).apply { soTimeout = 4000 }
            // the look comes first, and its last line is slow
            val look = call().apply { getOutputStream().write("GET ${to.path} HTTP/1.1\r\n".toByteArray()) }
            Thread.sleep(100)
            val real = call().apply { getOutputStream().write("GET ${to.path} HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray()) }
            val sound = real.getInputStream().buffered()
            HttpHead.read(sound)
            until { server.heard }
            look.getOutputStream().write("Host: x\r\n\r\n".toByteArray())
            val late = look.getInputStream().buffered()
            HttpHead.read(late)
            // it gets the start of a wav and is let go
            while (late.read() >= 0) Unit
            assertTrue(server.heard)
            server.send(ShortArray(8000) { 7 })
            repeat(44 + 8000) { assertTrue(sound.read() >= 0) }
            look.close()
            real.close()
        } finally {
            server.close()
        }
    }

    @Test
    fun `one that wants no length gets it that way, and is asked for nothing else after`() {
        val p = PretendSpeaker(takes = { it["transfer-encoding"] == "chunked" })
        val l = link(p)
        // the first way is only given up when it had its time
        assertEquals(Opened.Yes(Wire.WAV_OPEN), l.open(Wire.WAV_OPEN))
        assertFalse("content-length" in p.headers)
    }

    @Test
    fun `a button on the speaker itself is the phone's too, and is never overruled`() {
        val p = PretendSpeaker(wantsLook = false)
        val l = link(p)
        assertTrue(l.open(null) is Opened.Yes)
        p.pauseHere()
        assertEquals(Look.RESTS, l.look())
        val asked = p.told.count { it == "Play" }
        repeat(4) { assertEquals(Look.HERE, l.look()) }
        p.playHere()
        assertEquals(Look.WAKES, l.look())
        assertTrue(l.again())
        assertEquals(Look.HERE, l.look())
        p.stopHere()
        until { l.look() == Look.RESTS }
        repeat(4) { assertEquals(Look.HERE, l.look()) }
        assertEquals("only the phone's own play starts it again", asked + 1, p.told.count { it == "Play" })
        assertTrue(l.resting)
        assertTrue(l.again())
        assertFalse(l.resting)
    }

    @Test
    fun `it's called back when it lets go by itself, not when somebody else has it`() {
        val p = PretendSpeaker(wantsLook = false)
        val l = link(p)
        assertTrue(l.open(null) is Opened.Yes)
        val first = p.url
        p.hangUp()
        until { l.look() == Look.GONE || p.url != first }
        assertTrue(p.url != first)
        assertEquals(Look.HERE, l.look())
        p.taken()
        until { l.look() == Look.GONE }
        assertEquals("http://192.168.1.9/other.mp3", p.url)
        val stops = p.told.count { it == "Stop" }
        l.close(stop = false)
        assertEquals("what somebody else plays isn't stopped", stops, p.told.count { it == "Stop" })
    }

    @Test
    fun `one that's gone is said so at once`() {
        val p = PretendSpeaker()
        val l = link(p)
        p.close()
        assertEquals(Opened.No("Pretend doesn't answer"), l.open(null))
    }

    @Test
    fun `its volume and its silence are its own`() {
        val p = PretendSpeaker().also { pretend = it }
        val remote = SpeakerRemote(p.speaker)
        assertEquals(20, remote.volume())
        assertTrue(remote.volume(140))
        assertEquals(100, p.volume)
        assertEquals(false, remote.mute())
        assertTrue(remote.mute(true))
        assertEquals(true, remote.mute())
        // no such button on this one
        assertEquals(null, SpeakerRemote(p.speaker.copy(volume = null)).volume())
        assertFalse(SpeakerRemote(p.speaker.copy(volume = null)).mute(true))
    }

    @Test
    fun `nobody without the address hears anything`() {
        val server = SoundServer(8000, InetAddress.getByName("127.0.0.1"))
        val right = server.address(1)
        assertEquals(404, PlainHttp.ask(right.substringBeforeLast('/').dropLast(1) + "x/1.wav").code)
        assertEquals(404, PlainHttp.ask("http://127.0.0.1:${URI(right).port}/").code)
        assertEquals(404, PlainHttp.ask(server.sampleAddress).code)
        server.sample = Wav.chime(8000)
        assertEquals(200, PlainHttp.ask(server.sampleAddress).code)
        server.close()
    }
}
