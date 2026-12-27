package net.ssync.player.speakers

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URI

/** asks the home network which speakers there are (ssdp). blocking, a few seconds */
internal object SpeakerFinder {
    private const val PORT = 1900
    private const val LISTEN_MS = 2600L
    private val KINDS = listOf("urn:schemas-upnp-org:device:MediaRenderer:1", "urn:schemas-upnp-org:device:ZonePlayer:1")

    /** [found] is told as they answer, a quick one doesn't wait for a slow one */
    fun search(found: (Speaker) -> Unit) {
        val seen = HashSet<String>()
        var asked = false
        listen { answer, host ->
            val at = paperAt(answer, host)?.takeIf(seen::add) ?: return@listen
            val speaker = speakerAt(at) ?: return@listen
            // a sonos home is told by one of them, for all
            if (speaker.rooms == null) found(speaker)
            else if (!asked) {
                val rooms = SpeakerRemote(speaker).rooms()
                asked = rooms.isNotEmpty()
                if (rooms.isEmpty()) found(speaker)
                rooms.forEach { room -> speakerAt(room.at)?.let { found(it.copy(name = room.name.ifEmpty { it.name }, with = room.with)) } }
            }
        }
    }

    private fun speakerAt(paper: String): Speaker? = runCatching {
        // one sonos tells where the others are. at home, or it isn't asked
        if (!atHome(URI(paper).host)) return null
        PlainHttp.ask(paper, timeoutMs = 2500).takeIf { it.code == 200 }?.let { SpeakerPaper.read(it.body, paper) }
    }.getOrNull()

    /** where an answer says its paper is: at the one who answered, nowhere else */
    fun paperAt(answer: String, host: String): String? {
        val at = answer.lineSequence().firstOrNull { it.startsWith("location:", ignoreCase = true) }?.substringAfter(':')?.trim() ?: return null
        val to = runCatching { URI(at) }.getOrNull() ?: return null
        return at.takeIf { to.scheme == "http" && to.host == host }
    }

    /** a plain number of the home network. a name could lead anywhere */
    fun atHome(host: String?): Boolean =
        host != null && Regex("\\d{1,3}(\\.\\d{1,3}){3}").matches(host) && runCatching { InetAddress.getByName(host).isSiteLocalAddress }.getOrDefault(false)

    private fun listen(heard: (answer: String, host: String) -> Unit) {
        val sockets = places().mapNotNull { from ->
            runCatching {
                DatagramSocket(null).apply {
                    bind(InetSocketAddress(from, 0))
                    soTimeout = 120
                }
            }.getOrNull()
        }
        val everyone = InetAddress.getByName("239.255.255.250")
        fun ask() = sockets.forEach { socket ->
            KINDS.forEach { kind ->
                val words = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:$PORT\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $kind\r\n\r\n".toByteArray()
                runCatching { socket.send(DatagramPacket(words, words.size, everyone, PORT)) }
            }
        }
        try {
            ask()
            val start = System.nanoTime()
            var again = false
            val bytes = ByteArray(4096)
            while (sockets.isNotEmpty() && System.nanoTime() - start < LISTEN_MS * 1_000_000) {
                // one that's asleep on wi-fi often misses the first question
                if (!again && System.nanoTime() - start > 700_000_000) {
                    again = true
                    ask()
                }
                for (socket in sockets) {
                    val packet = DatagramPacket(bytes, bytes.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    } catch (_: java.io.IOException) {
                        continue
                    }
                    heard(String(packet.data, 0, packet.length, Charsets.ISO_8859_1), packet.address.hostAddress.orEmpty())
                }
            }
        } finally {
            sockets.forEach { it.close() }
        }
    }

    /** this device's own addresses at home. mobile data has none: those are asked for nothing */
    private fun places(): List<InetAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { it.isUp && !it.isLoopback && !it.isPointToPoint && it.supportsMulticast() }
            .flatMap { it.inetAddresses.asSequence() }
            .filter { it is Inet4Address && it.isSiteLocalAddress }
            .toList()
    }.getOrDefault(emptyList())

    /** the address [host] reaches this device at */
    fun ownAddress(host: String): InetAddress? = runCatching {
        DatagramSocket().use { socket ->
            socket.connect(InetSocketAddress(host, 9))
            socket.localAddress.takeIf { it is Inet4Address && !it.isAnyLocalAddress }
        }
    }.getOrNull()
}
