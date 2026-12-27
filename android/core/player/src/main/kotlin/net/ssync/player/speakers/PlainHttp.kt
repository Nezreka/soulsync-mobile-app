package net.ssync.player.speakers

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

/** a header's name comes in small letters */
internal class HttpAnswer(val code: Int, val headers: Map<String, String>, val body: String)

/**
 * http as plain as speakers speak it. the app's own client is for its server:
 * signed in, pinned, and it won't talk to anything without tls. a speaker on
 * the home network has none of that.
 */
internal object PlainHttp {
    private const val MOST = 1_000_000

    @Throws(IOException::class)
    fun ask(url: String, body: String? = null, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 4000): HttpAnswer {
        val to = runCatching { URI(url) }.getOrNull()?.takeIf { it.scheme == "http" && it.host != null } ?: throw IOException("not an address: $url")
        val port = if (to.port > 0) to.port else 80
        Socket().use { socket ->
            socket.soTimeout = timeoutMs
            socket.connect(InetSocketAddress(to.host, port), timeoutMs)
            val bytes = body?.toByteArray()
            val path = to.rawPath.ifEmpty { "/" } + (to.rawQuery?.let { "?$it" } ?: "")
            val head = buildString {
                append(if (bytes == null) "GET" else "POST").append(" $path HTTP/1.1\r\n")
                append("Host: ${to.host}:$port\r\nConnection: close\r\nUser-Agent: UPnP/1.0 SoulSync\r\n")
                headers.forEach { (name, value) -> append("$name: $value\r\n") }
                if (bytes != null) append("Content-Length: ${bytes.size}\r\n")
                append("\r\n")
            }
            socket.getOutputStream().run {
                write(head.toByteArray() + (bytes ?: ByteArray(0)))
                flush()
            }
            return read(BufferedInputStream(socket.getInputStream()))
        }
    }

    private fun read(from: InputStream): HttpAnswer {
        val (first, headers) = HttpHead.read(from) ?: throw IOException("no answer")
        val code = first.split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("not http: $first")
        val body = when {
            headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true -> chunks(from)
            else -> upTo(from, headers["content-length"]?.toIntOrNull()?.coerceIn(0, MOST) ?: MOST)
        }
        return HttpAnswer(code, headers, body.toString(Charsets.UTF_8))
    }

    private fun upTo(from: InputStream, most: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val piece = ByteArray(8192)
        while (out.size() < most) {
            val n = from.read(piece, 0, minOf(piece.size, most - out.size()))
            if (n < 0) break
            out.write(piece, 0, n)
        }
        return out.toByteArray()
    }

    private fun chunks(from: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (out.size() < MOST) {
            val size = HttpHead.line(from)?.substringBefore(';')?.trim()?.toIntOrNull(16) ?: break
            if (size <= 0) break
            out.write(upTo(from, size.coerceAtMost(MOST)))
            HttpHead.line(from)
        }
        return out.toByteArray()
    }
}

/** the lines before the content, of a question or an answer */
internal object HttpHead {
    private const val LONGEST = 8192

    /** the first line, and the headers with their names in small letters. null: nothing came */
    fun read(from: InputStream): Pair<String, Map<String, String>>? {
        val first = line(from)?.takeIf { it.isNotBlank() } ?: return null
        val headers = LinkedHashMap<String, String>()
        while (headers.size < 100) {
            val next = line(from)?.takeIf { it.isNotEmpty() } ?: break
            headers[next.substringBefore(':').trim().lowercase()] = next.substringAfter(':', "").trim()
        }
        return first to headers
    }

    fun line(from: InputStream): String? {
        val out = StringBuilder()
        while (out.length < LONGEST) {
            when (val c = from.read()) {
                -1 -> return out.toString().ifEmpty { null }
                '\n'.code -> return out.toString().trimEnd('\r')
                else -> out.append(c.toChar())
            }
        }
        return out.toString()
    }
}
