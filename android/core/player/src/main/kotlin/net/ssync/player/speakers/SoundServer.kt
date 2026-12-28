package net.ssync.player.speakers

import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * the sound of this phone at an address only the speaker is told. it runs
 * while a speaker plays and sends nothing but that sound.
 */
internal class SoundServer(private val rate: Int, at: InetAddress) {
    private val socket = ServerSocket(0, 8, at)
    private val name = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    private val home = "http://${at.hostAddress}:${socket.localPort}/$name"

    /** the one that listens now. a speaker often asks twice, the last time counts */
    @Volatile private var ear: Ear? = null
    @Volatile var wire: Wire = Wire.WAV
    @Volatile private var closed = false

    /** frames sent to the ear that listens now, and made for it: some wait in here when it's slow */
    val sent: Long get() = ear?.sent ?: 0L
    val made: Long get() = ear?.let { it.sent + it.held } ?: 0L
    val heard: Boolean get() = ear?.open == true

    /** short sounds with an end, by name */
    @Volatile var sample: ByteArray? = null

    init {
        thread(name = "speaker-door", isDaemon = true) {
            var turn = 0
            while (!closed) {
                val who = try {
                    socket.accept()
                } catch (_: java.io.IOException) {
                    break
                }
                val mine = ++turn
                thread(name = "speaker-sound", isDaemon = true) { runCatching { who.use { answer(it, mine) } } }
            }
        }
    }

    /** another address every time: some speakers go on with what they had when it's the same */
    fun address(turn: Int): String = "$home/$turn.${wire.ending}"
    val sampleAddress: String get() = "$home/test.wav"

    /** [frames] of stereo for whoever listens */
    fun send(frames: ShortArray) {
        ear?.take(frames)
    }

    fun close() {
        closed = true
        runCatching { socket.close() }
        ear?.shut()
        ear = null
    }

    private fun answer(who: Socket, turn: Int) {
        who.soTimeout = 10_000
        val (first, headers) = HttpHead.read(BufferedInputStream(who.getInputStream())) ?: return
        val (method, path) = first.split(' ').let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "") }
        val out = who.getOutputStream()
        val file = path.substringBefore('?').removePrefix("/").let { if (it.startsWith("$name/")) it.removePrefix("$name/") else "" }
        val short = sample.takeIf { file == "test.wav" }
        when {
            file.isEmpty() || (file == "test.wav" && short == null) -> out.write(head("404 Not Found", listOf("Content-Length: 0")))
            method != "GET" && method != "HEAD" -> out.write(head("405 Method Not Allowed", listOf("Content-Length: 0")))
            short != null -> {
                out.write(head("200 OK", listOf("Content-Type: audio/wav", "Content-Length: ${short.size}", "transferMode.dlna.org: Streaming")))
                if (method == "GET") out.write(short)
            }
            else -> sound(who, out, method == "HEAD", headers["range"], turn)
        }
        out.flush()
    }

    private fun sound(who: Socket, out: OutputStream, onlyHead: Boolean, range: String?, turn: Int) {
        val way = wire
        val start = if (way == Wire.L16) ByteArray(0) else Wav.head(rate, ENDLESS)
        // a speaker that lost the line asks for the rest. there is no rest of a sound that's made now: it goes on here
        val from = range?.let { Regex("bytes=(\\d+)-").find(it) }?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val whole = start.size + ENDLESS
        val lines = mutableListOf("Content-Type: ${way.type(rate)}", "transferMode.dlna.org: Streaming", "contentFeatures.dlna.org: DLNA.ORG_OP=00;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000")
        if (way.sized) lines += "Content-Length: ${whole - from.coerceAtMost(whole - 1)}" else lines += "Transfer-Encoding: chunked"
        if (from > 0) lines += "Content-Range: bytes $from-${whole - 1}/$whole"
        out.write(head(if (from > 0) "206 Partial Content" else "200 OK", lines))
        if (onlyHead) return
        // small steps: what waits in here is only heard later
        who.sendBufferSize = 32 * 1024
        val into = if (way.sized) out else Chunks(out)
        if (from < start.size) into.write(start, from.toInt(), start.size - from.toInt())
        val mine = Ear(big = way == Wire.L16, rate, turn)
        synchronized(socket) {
            // it had a look first and is back already: a look that's answered late must not
            // take the sound away from it
            if ((ear?.turn ?: 0) > turn) return
            ear?.shut()
            ear = mine
        }
        // something to hold on to when the network stutters
        mine.take(ShortArray(rate * CUSHION_MS / 1000 * 2))
        mine.run(into)
    }

    private fun head(first: String, lines: List<String>): ByteArray =
        (listOf("HTTP/1.1 $first", "Server: UPnP/1.0 SoulSync", "Connection: close") + lines).joinToString("\r\n", postfix = "\r\n\r\n").toByteArray()

    private class Ear(private val big: Boolean, rate: Int, val turn: Int) {
        private val waiting = ArrayBlockingQueue<ShortArray>(1000)
        @Volatile var open = true
            private set
        @Volatile var sent = 0L
            private set
        private val most = rate * 6L
        private val count = AtomicLong()
        val held: Long get() = count.get()

        fun take(frames: ShortArray) {
            if (!open) return
            // it doesn't take the sound as fast as it's made: the oldest goes, or it's further behind every minute
            while (held > most) count.addAndGet(-((waiting.poll() ?: break).size / 2L))
            count.addAndGet(frames.size / 2L)
            if (!waiting.offer(frames)) count.addAndGet(-(frames.size / 2L))
        }

        fun run(out: OutputStream) {
            try {
                while (open) {
                    val next = waiting.poll(2, TimeUnit.SECONDS) ?: continue
                    count.addAndGet(-(next.size / 2L))
                    val bytes = ByteArray(next.size * 2)
                    for (i in next.indices) {
                        val v = next[i].toInt()
                        bytes[i * 2] = (if (big) v shr 8 else v).toByte()
                        bytes[i * 2 + 1] = (if (big) v else v shr 8).toByte()
                    }
                    out.write(bytes)
                    out.flush()
                    sent += next.size / 2
                }
            } finally {
                open = false
            }
        }

        fun shut() {
            open = false
        }
    }

    private class Chunks(private val out: OutputStream) : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len == 0) return
            out.write("${len.toString(16)}\r\n".toByteArray())
            out.write(b, off, len)
            out.write("\r\n".toByteArray())
        }

        override fun flush() = out.flush()
    }

    companion object {
        /** as long as a wav can say it is, whole frames */
        const val ENDLESS = 0xFFFFFF00L - 44
        const val CUSHION_MS = 500
    }
}

internal object Wav {
    fun head(rate: Int, bytes: Long): ByteArray {
        val out = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray()).putInt((bytes + 36).toInt()).put("WAVEfmt ".toByteArray()).putInt(16)
        out.putShort(1).putShort(2).putInt(rate).putInt(rate * 4).putShort(4).putShort(16)
        out.put("data".toByteArray()).putInt(bytes.toInt())
        return out.array()
    }

    /** three soft notes going up, to hear which speaker it is */
    fun chime(rate: Int): ByteArray {
        val notes = listOf(523.25, 659.25, 783.99)
        val step = rate * 28 / 100
        val frames = step * notes.size + rate
        val out = java.nio.ByteBuffer.allocate(44 + frames * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).put(head(rate, frames * 4L))
        for (i in 0 until frames) {
            var sum = 0.0
            notes.forEachIndexed { n, hz ->
                val t = (i - n * step).toDouble() / rate
                if (t >= 0) sum += Math.sin(2 * Math.PI * hz * t) * Math.exp(-3.2 * t) * (t / 0.01).coerceAtMost(1.0)
            }
            val v = (sum * 0.22 * 32767).coerceIn(-32767.0, 32767.0).toInt().toShort()
            out.putShort(v).putShort(v)
        }
        return out.array()
    }
}
