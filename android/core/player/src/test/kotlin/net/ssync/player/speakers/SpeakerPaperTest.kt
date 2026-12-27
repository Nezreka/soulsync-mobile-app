package net.ssync.player.speakers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerPaperTest {
    private fun service(name: String, at: String) =
        "<service><serviceType>urn:schemas-upnp-org:service:$name:1</serviceType><controlURL>$at</controlURL></service>"

    private fun paper(device: String, top: String = "") =
        "<?xml version=\"1.0\"?><root xmlns=\"urn:schemas-upnp-org:device-1-0\">$top<device>$device</device></root>"

    @Test
    fun `a receiver is read with its name, maker and buttons`() {
        val xml = paper(
            "<friendlyName>Living Room &amp; Kitchen</friendlyName><manufacturer>Denon</manufacturer><modelName>AVR-X1700H</modelName><UDN>uuid:abc-1</UDN><serviceList>" +
                service("AVTransport", "/upnp/AV") + service("RenderingControl", "rc/ctl") + service("ConnectionManager", "/cm") + "</serviceList>",
        )
        val speaker = SpeakerPaper.read(xml, "http://192.168.1.20:8080/desc/aios.xml")!!
        assertEquals("Living Room & Kitchen", speaker.name)
        assertEquals("Denon AVR-X1700H", speaker.about)
        assertEquals("abc-1", speaker.id)
        assertEquals("192.168.1.20", speaker.host)
        assertEquals("http://192.168.1.20:8080/upnp/AV", speaker.transport)
        assertEquals("http://192.168.1.20:8080/desc/rc/ctl", speaker.volume)
        assertNull(speaker.groupVolume)
    }

    @Test
    fun `a sonos has its buttons in a device inside, and is called what its room is`() {
        val xml = paper(
            "<friendlyName>192.168.1.30 - Sonos One</friendlyName><manufacturer>Sonos, Inc.</manufacturer><modelName>Sonos One</modelName><roomName>Kitchen</roomName><UDN>uuid:RINCON_1</UDN>" +
                "<serviceList>" + service("ZoneGroupTopology", "/ZoneGroupTopology/Control") + "</serviceList>" +
                "<deviceList><device><friendlyName>renderer</friendlyName><UDN>uuid:RINCON_1_MR</UDN><serviceList>" +
                service("AVTransport", "/MediaRenderer/AVTransport/Control") + service("RenderingControl", "/MediaRenderer/RenderingControl/Control") +
                service("GroupRenderingControl", "/MediaRenderer/GroupRenderingControl/Control") + "</serviceList></device></deviceList>",
        )
        val speaker = SpeakerPaper.read(xml, "http://192.168.1.30:1400/xml/device_description.xml")!!
        assertEquals("Kitchen", speaker.name)
        assertEquals("Sonos One", speaker.about)
        assertEquals("RINCON_1", speaker.id)
        assertEquals("http://192.168.1.30:1400/MediaRenderer/GroupRenderingControl/Control", speaker.groupVolume)
        assertEquals("http://192.168.1.30:1400/ZoneGroupTopology/Control", speaker.rooms)
    }

    @Test
    fun `a router or a server isn't a speaker`() {
        assertNull(SpeakerPaper.read(paper("<friendlyName>Router</friendlyName><serviceList>" + service("WANIPConnection", "/x") + "</serviceList>"), "http://192.168.1.1/d.xml"))
        assertNull(SpeakerPaper.read("not xml", "http://192.168.1.1/d.xml"))
        assertNull(SpeakerPaper.read("<!DOCTYPE r [<!ENTITY a SYSTEM \"file:///etc/hosts\">]><root><device>&a;</device></root>", "http://192.168.1.1/d.xml"))
    }

    @Test
    fun `buttons somewhere else than at the speaker aren't pressed`() {
        val far = paper("<friendlyName>A</friendlyName><serviceList>" + service("AVTransport", "http://example.com/av") + "</serviceList>")
        assertNull(SpeakerPaper.read(far, "http://192.168.1.20/d.xml"))
        val based = paper("<friendlyName>A</friendlyName><serviceList>" + service("AVTransport", "/av") + "</serviceList>", top = "<URLBase>http://example.com/</URLBase>")
        assertNull(SpeakerPaper.read(based, "http://192.168.1.20/d.xml"))
    }

    @Test
    fun `an answer only counts for the one who gave it`() {
        val said = "HTTP/1.1 200 OK\r\nLocation: http://192.168.1.20:80/d.xml\r\nST: x\r\n\r\n"
        assertEquals("http://192.168.1.20:80/d.xml", SpeakerFinder.paperAt(said, "192.168.1.20"))
        assertNull(SpeakerFinder.paperAt(said, "192.168.1.66"))
        assertNull(SpeakerFinder.paperAt("HTTP/1.1 200 OK\r\n\r\n", "192.168.1.20"))
        assertTrue(SpeakerFinder.atHome("192.168.1.20"))
        assertTrue(!SpeakerFinder.atHome("8.8.8.8") && !SpeakerFinder.atHome("speaker.example.com") && !SpeakerFinder.atHome(null))
    }

    @Test
    fun `sonos rooms that play together are one, the quiet half of a pair isn't named`() {
        val state = "<ZoneGroupState><ZoneGroups>" +
            "<ZoneGroup Coordinator=\"R1\"><ZoneGroupMember UUID=\"R2\" Location=\"http://192.168.1.31:1400/d.xml\" ZoneName=\"Bath\"/>" +
            "<ZoneGroupMember UUID=\"R1\" Location=\"http://192.168.1.30:1400/d.xml\" ZoneName=\"Kitchen\"/>" +
            "<ZoneGroupMember UUID=\"R9\" Location=\"http://192.168.1.39:1400/d.xml\" ZoneName=\"Kitchen\" Invisible=\"1\"/></ZoneGroup>" +
            "<ZoneGroup Coordinator=\"R3\"><ZoneGroupMember UUID=\"R3\" Location=\"http://192.168.1.32:1400/d.xml\" ZoneName=\"Den\"/></ZoneGroup>" +
            "</ZoneGroups></ZoneGroupState>"
        val rooms = SpeakerPaper.rooms(state)
        assertEquals(listOf("Kitchen", "Den"), rooms.map { it.name })
        assertEquals(listOf("Bath"), rooms[0].with)
        assertEquals("http://192.168.1.30:1400/d.xml", rooms[0].at)
        assertEquals("Kitchen + 1", Speaker("R1", "Kitchen", with = rooms[0].with).title)
        assertNotNull(SpeakerPaper.rooms("<ZoneGroups><ZoneGroup Coordinator=\"R3\"><ZoneGroupMember UUID=\"R3\" ZoneName=\"Den\"/></ZoneGroup></ZoneGroups>").single())
    }

    @Test
    fun `the way of sending starts with what the speaker says it plays`() {
        assertEquals(Wire.WAV, Wire.order("http-get:*:audio/mpeg:*,http-get:*:audio/x-wav:*").first())
        assertEquals(Wire.L16, Wire.order("http-get:*:audio/L16;rate=44100;channels=2:DLNA.ORG_PN=LPCM").first())
        assertEquals(3, Wire.order(null).size)
        assertEquals(201, SpeakerRemote.seconds("0:03:21"))
        assertEquals(3661, SpeakerRemote.seconds("1:01:01.500"))
        assertNull(SpeakerRemote.seconds("NOT_IMPLEMENTED"))
        assertNull(SpeakerRemote.seconds(null))
    }
}
