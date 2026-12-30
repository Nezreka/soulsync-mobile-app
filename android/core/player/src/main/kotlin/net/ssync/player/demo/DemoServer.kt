package net.ssync.player.demo

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * the server inside "Try the demo", on this device only (127.0.0.1): the app is
 * paired with it like with any other. pictures, films and songs come from where
 * the demo library keeps them and are handed on, since the app's own connection
 * trusts nothing but its server.
 */
internal class DemoServer(
    /** the list from the net, or the packed one: read once, when it's first asked for */
    private val library: () -> DemoLibrary?,
    private val pictures: File,
    private val net: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build(),
) : Closeable {
    private val answers by lazy { library()?.let(::DemoAnswers) }
    private val workers = Executors.newCachedThreadPool { Thread(it, "demo").apply { isDaemon = true } }
    /** where a film's address led: asked again for every skip, archive.org takes a second or two each time */
    private val ledTo = ConcurrentHashMap<String, HttpUrl>()
    private var socket: ServerSocket? = null

    val base: String get() = "http://127.0.0.1:${socket?.localPort ?: 0}"

    /** the first free one of these doors, so the address stays the same between two starts */
    fun open(doors: Iterable<Int> = DOORS) {
        if (socket != null) return
        val home = InetAddress.getByName("127.0.0.1")
        val opened = doors.firstNotNullOfOrNull { door -> runCatching { ServerSocket(door, 64, home) }.getOrNull() }
            ?: ServerSocket(0, 64, home)
        socket = opened
        workers.execute {
            while (!opened.isClosed) {
                val visitor = runCatching { opened.accept() }.getOrNull() ?: continue
                workers.execute { visitor.use { runCatching { serve(it) } } }
            }
        }
    }

    override fun close() {
        socket?.close()
        socket = null
        workers.shutdownNow()
    }

    private class Ask(val method: String, val path: String, val query: Map<String, String>, val range: String?, val body: String)

    private fun serve(visitor: Socket) {
        visitor.soTimeout = 15_000
        val ask = read(visitor.getInputStream().buffered()) ?: return
        val out = BufferedOutputStream(visitor.getOutputStream(), 64 * 1024)
        when (val said = answers?.answer(ask.method, ask.path, ask.query, ask.body) ?: DemoAnswer.No) {
            is DemoAnswer.Said -> out.whole(200, "application/json", said.data.toString().encodeToByteArray(), ask)
            is DemoAnswer.Picture -> picture(said.url)?.let { out.whole(200, "image/jpeg", it, ask) } ?: out.nothing(ask)
            is DemoAnswer.Media -> media(said.url, ask, out)
            DemoAnswer.No -> out.nothing(ask)
        }
        out.flush()
    }

    private fun read(from: InputStream): Ask? {
        fun line(): String? {
            val buf = StringBuilder()
            while (true) {
                val c = from.read()
                if (c < 0 || buf.length > 16_384) return null
                if (c == '\n'.code) return buf.toString().trimEnd('\r')
                buf.append(c.toChar())
            }
        }
        val first = line()?.split(' ') ?: return null
        if (first.size < 2) return null
        var length = 0
        var range: String? = null
        while (true) {
            val head = line() ?: return null
            if (head.isEmpty()) break
            val value = head.substringAfter(':').trim()
            when (head.substringBefore(':').lowercase()) {
                "content-length" -> length = value.toIntOrNull()?.coerceIn(0, 1_000_000) ?: 0
                "range" -> range = value
            }
        }
        val body = ByteArray(length)
        var got = 0
        while (got < length) {
            val n = from.read(body, got, length - got)
            if (n < 0) return null
            got += n
        }
        val query = first[1].substringAfter('?', "").split('&').filter { '=' in it }.associate {
            it.substringBefore('=') to runCatching { URLDecoder.decode(it.substringAfter('='), "UTF-8") }.getOrDefault("")
        }
        return Ask(first[0].uppercase(), first[1].substringBefore('?'), query, range, body.decodeToString())
    }

    private fun OutputStream.head(code: Int, vararg lines: Pair<String, String?>) {
        val word = when (code) { 200 -> "OK"; 206 -> "Partial Content"; 416 -> "Range Not Satisfiable"; 502 -> "Bad Gateway"; else -> "Not Found" }
        val head = StringBuilder("HTTP/1.1 $code $word\r\nConnection: close\r\n")
        for ((k, v) in lines) if (v != null) head.append("$k: $v\r\n")
        write(head.append("\r\n").toString().encodeToByteArray())
    }

    private fun OutputStream.whole(code: Int, type: String, bytes: ByteArray, ask: Ask) {
        head(code, "Content-Type" to type, "Content-Length" to bytes.size.toString())
        if (ask.method != "HEAD") write(bytes)
    }

    private fun OutputStream.nothing(ask: Ask) =
        whole(404, "application/json", """{"success":false,"error":"The demo doesn't have this. It takes a SoulSync server of your own."}""".encodeToByteArray(), ask)

    /** kept once it's here */
    private fun picture(url: String): ByteArray? {
        val name = MessageDigest.getInstance("SHA-256").digest(url.encodeToByteArray()).joinToString("") { "%02x".format(it) }.take(24)
        val file = File(pictures, "$name.jpg")
        if (file.length() > 0) return file.readBytes()
        val bytes = runCatching {
            net.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        runCatching {
            pictures.mkdirs()
            val part = File.createTempFile(name, ".part", pictures)
            part.writeBytes(bytes)
            if (!part.renameTo(file)) part.delete()
        }
        return bytes
    }

    private fun media(url: String, ask: Ask, out: OutputStream) {
        val first = url.toHttpUrlOrNull() ?: return out.nothing(ask)
        // the place it led to last time may be gone: then from the start again
        var got = ledTo[url]?.let { fetch(it, ask) }
        if (got == null || got.code !in setOf(200, 206, 416)) {
            got?.close()
            ledTo.remove(url)
            got = fetch(first, ask)
        }
        val from = got ?: return out.head(502, "Content-Length" to "0")
        from.use { r ->
            if (r.isSuccessful) ledTo[url] = r.request.url
            out.head(
                if (r.code == 200 || r.code == 206 || r.code == 416) r.code else 502,
                "Content-Type" to r.header("Content-Type"),
                "Content-Length" to r.header("Content-Length"),
                "Content-Range" to r.header("Content-Range"),
                "Accept-Ranges" to "bytes",
            )
            // the player hangs up when it has enough: the write fails, and that ends it
            if (ask.method != "HEAD") r.body?.byteStream()?.copyTo(out, 64 * 1024)
        }
    }

    private fun fetch(url: HttpUrl, ask: Ask): Response? = runCatching {
        val req = Request.Builder().url(url).header("Accept-Encoding", "identity")
        ask.range?.let { req.header("Range", it) }
        if (ask.method == "HEAD") req.head()
        net.newCall(req.build()).execute()
    }.getOrNull()

    companion object {
        val DOORS = 54880..54889
    }
}
