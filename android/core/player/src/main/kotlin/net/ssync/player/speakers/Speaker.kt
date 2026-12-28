package net.ssync.player.speakers

import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

/** a speaker, receiver or tv on the home network that can be told what to play (upnp / dlna, sonos) */
data class Speaker(
    /** stays the same when it gets another address */
    val id: String,
    val name: String,
    /** "Sonos One", "Denon AVR-X1700H" */
    val about: String = "",
    val host: String = "",
    /** the others it plays together with */
    val with: List<String> = emptyList(),
    internal val transport: String = "",
    internal val volume: String? = null,
    /** a sonos group's volume, all of them together */
    internal val groupVolume: String? = null,
    internal val formats: String? = null,
    internal val rooms: String? = null,
) {
    /** "Kitchen + 2" */
    val title: String get() = if (with.isEmpty()) name else "$name + ${with.size}"
}

/** the little of xml that's needed. names without what's before the colon, speakers don't agree on those */
internal object SpeakerXml {
    fun read(text: String): Element? {
        // nothing a speaker says has one, and what's in there could point anywhere
        if (text.contains("<!DOCTYPE", ignoreCase = true)) return null
        return runCatching {
            DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
                .apply { setErrorHandler(null) }
                .parse(text.trim().trimStart('\uFEFF').byteInputStream()).documentElement
        }.getOrNull()
    }

    fun Element.inside(): List<Element> = (0 until childNodes.length).map(childNodes::item).filterIsInstance<Element>()
    fun Element.called(): String = localName ?: tagName.substringAfter(':')
    fun Element.child(name: String): Element? = inside().firstOrNull { it.called() == name }
    fun Element.text(name: String): String = child(name)?.textContent?.trim().orEmpty()
    fun Element.all(name: String): List<Element> = inside().flatMap { (if (it.called() == name) listOf(it) else emptyList()) + it.all(name) }
    fun Element.says(attribute: String): String = attributes?.getNamedItem(attribute)?.let(Node::getNodeValue).orEmpty()

    fun safe(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}

/** what a device says about itself */
internal object SpeakerPaper {
    private const val AV = ":service:AVTransport:"

    /** the speaker behind [xml], read at [from]. null: it's something else (a server, a router) */
    fun read(xml: String, from: String): Speaker? = with(SpeakerXml) {
        val root = read(xml) ?: return null
        val main = root.child("device") ?: return null
        val devices = listOf(main) + main.all("device")
        fun services(of: Element) = of.child("serviceList")?.inside().orEmpty()
        val plays = devices.firstOrNull { d -> services(d).any { AV in it.text("serviceType") } } ?: return null
        val base = root.text("URLBase").ifEmpty { from }
        fun control(service: String): String? = devices.sortedByDescending { it === plays }.flatMap(::services)
            .firstOrNull { ":service:$service:" in it.text("serviceType") }?.text("controlURL")?.takeIf { it.isNotEmpty() }?.let { onSameHost(base, from, it) }
        val room = main.text("roomName")
        val maker = main.text("manufacturer")
        val model = main.text("modelName")
        return Speaker(
            id = main.text("UDN").ifEmpty { from }.removePrefix("uuid:"),
            name = room.ifEmpty { plays.text("friendlyName") }.ifEmpty { main.text("friendlyName") }.ifEmpty { model }.ifEmpty { "Speaker" },
            about = maker.split(' ', ',').first().let { if (model.contains(it, ignoreCase = true) || maker.length > 24) model else "$it $model".trim() },
            host = URI(from).host.orEmpty(),
            transport = control("AVTransport") ?: return null,
            volume = control("RenderingControl"),
            groupVolume = control("GroupRenderingControl"),
            formats = control("ConnectionManager"),
            rooms = control("ZoneGroupTopology"),
        )
    }

    /** an address in there is one of the speaker's own, or it isn't used */
    private fun onSameHost(base: String, from: String, path: String): String? {
        val home = URI(from)
        val at = runCatching { (runCatching { URI(base).takeIf { it.host != null } }.getOrNull() ?: home).resolve(path) }.getOrNull() ?: return null
        return at.toString().takeIf { at.scheme == "http" && at.host == home.host }
    }

    /** who plays together in a sonos home: where the one to talk to is, its name, and the others' */
    data class Room(val id: String, val at: String, val name: String, val with: List<String>)

    fun rooms(state: String): List<Room> = with(SpeakerXml) {
        val root = read(state) ?: return emptyList()
        val groups = (if (root.called() == "ZoneGroup") listOf(root) else emptyList()) + root.all("ZoneGroup")
        groups.mapNotNull { group ->
            val members = group.all("ZoneGroupMember").filter { it.says("Invisible") != "1" }
            val leads = members.firstOrNull { it.says("UUID") == group.says("Coordinator") } ?: return@mapNotNull null
            Room(leads.says("UUID"), leads.says("Location"), leads.says("ZoneName"), (members - leads).map { it.says("ZoneName") }.filter { it != leads.says("ZoneName") }.distinct())
        }
    }
}
