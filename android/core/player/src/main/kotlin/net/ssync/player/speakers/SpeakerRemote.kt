package net.ssync.player.speakers

import java.io.IOException

/** it said no. [code]: upnp's own number for why */
internal class SpeakerSaysNo(val code: Int, val why: String) : IOException("$code $why")

/** how the sound is sent. what a speaker takes and what it says it takes aren't always the same, so there's more than one try */
internal enum class Wire(val mime: String, val ending: String, val sized: Boolean) {
    /** a wav that says it's 4 GB long. most take this */
    WAV("audio/wav", "wav", true),
    /** a wav that doesn't say how long it is (denon and marantz want it so) */
    WAV_OPEN("audio/wav", "wav", false),
    /** only the numbers, for the ones that know nothing but the standard's own format */
    L16("audio/L16", "l16", true),
    ;

    fun type(rate: Int): String = if (this == L16) "audio/L16;rate=$rate;channels=2" else "audio/wav"

    companion object {
        /** the ones to try in order, by the list a speaker gives of what it plays */
        fun order(sink: String?): List<Wire> {
            val said = sink.orEmpty().lowercase()
            val wav = listOf("audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave").any { it in said }
            val l16 = "audio/l16" in said
            return if (l16 && !wav) listOf(L16, WAV, WAV_OPEN) else listOf(WAV, WAV_OPEN, L16)
        }
    }
}

/** the buttons of a speaker (upnp's AVTransport and RenderingControl). every call waits for its answer */
internal class SpeakerRemote(private val speaker: Speaker) {
    private val av = "urn:schemas-upnp-org:service:AVTransport:1"
    private val sound = "urn:schemas-upnp-org:service:RenderingControl:1"
    private val group = "urn:schemas-upnp-org:service:GroupRenderingControl:1"

    /** what it says it plays. null: it doesn't say */
    fun sink(): String? = quietly {
        tell(speaker.formats ?: return null, "urn:schemas-upnp-org:service:ConnectionManager:1", "GetProtocolInfo")["Sink"]
    }

    fun rooms(): List<SpeakerPaper.Room> = quietly {
        tell(speaker.rooms ?: return emptyList(), "urn:schemas-upnp-org:service:ZoneGroupTopology:1", "GetZoneGroupState")["ZoneGroupState"]?.let(SpeakerPaper::rooms)
    }.orEmpty()

    fun play(url: String, wire: Wire, rate: Int, title: String) {
        // some won't take a new address while they play
        quietly { stop() }
        tell(speaker.transport, av, "SetAVTransportURI", "InstanceID" to "0", "CurrentURI" to url, "CurrentURIMetaData" to paper(url, wire, rate, title))
        // and some aren't ready the moment they say they are
        for (wait in listOf(100L, 400L, 900L)) {
            Thread.sleep(wait)
            try {
                tell(speaker.transport, av, "Play", "InstanceID" to "0", "Speed" to "1")
                return
            } catch (no: SpeakerSaysNo) {
                if (wait == 900L) throw no
            }
        }
    }

    fun stop() {
        tell(speaker.transport, av, "Stop", "InstanceID" to "0")
    }

    /** PLAYING, TRANSITIONING, STOPPED, PAUSED_PLAYBACK, NO_MEDIA_PRESENT */
    fun state(): String? = quietly { tell(speaker.transport, av, "GetTransportInfo", "InstanceID" to "0")["CurrentTransportState"] }

    /** the address it was told to play last, by anybody */
    fun plays(): String? = quietly { tell(speaker.transport, av, "GetMediaInfo", "InstanceID" to "0")["CurrentURI"] }

    /** how far it is into what it plays, in whole seconds. null: it doesn't say */
    fun position(): Int? = quietly { seconds(tell(speaker.transport, av, "GetPositionInfo", "InstanceID" to "0")["RelTime"]) }

    fun volume(): Int? = quietly {
        if (speaker.groupVolume != null) tell(speaker.groupVolume, group, "GetGroupVolume", "InstanceID" to "0")["CurrentVolume"]?.toIntOrNull()
        else tell(speaker.volume ?: return null, sound, "GetVolume", "InstanceID" to "0", "Channel" to "Master")["CurrentVolume"]?.toIntOrNull()
    }

    fun volume(percent: Int): Boolean = quietly {
        val to = percent.coerceIn(0, 100).toString()
        if (speaker.groupVolume != null) tell(speaker.groupVolume, group, "SetGroupVolume", "InstanceID" to "0", "DesiredVolume" to to)
        else tell(speaker.volume ?: return false, sound, "SetVolume", "InstanceID" to "0", "Channel" to "Master", "DesiredVolume" to to)
    } != null

    fun mute(): Boolean? = quietly {
        val said = if (speaker.groupVolume != null) tell(speaker.groupVolume, group, "GetGroupMute", "InstanceID" to "0")
        else tell(speaker.volume ?: return null, sound, "GetMute", "InstanceID" to "0", "Channel" to "Master")
        said["CurrentMute"]?.let { it == "1" || it.equals("true", ignoreCase = true) }
    }

    fun mute(on: Boolean): Boolean = quietly {
        val to = if (on) "1" else "0"
        if (speaker.groupVolume != null) tell(speaker.groupVolume, group, "SetGroupMute", "InstanceID" to "0", "DesiredMute" to to)
        else tell(speaker.volume ?: return false, sound, "SetMute", "InstanceID" to "0", "Channel" to "Master", "DesiredMute" to to)
    } != null

    private inline fun <T> quietly(does: () -> T): T? = try {
        does()
    } catch (_: IOException) {
        null
    }

    private fun tell(at: String, service: String, what: String, vararg with: Pair<String, String>): Map<String, String> {
        val words = with.joinToString("") { (name, value) -> "<$name>${SpeakerXml.safe(value)}</$name>" }
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body><u:$what xmlns:u=\"$service\">$words</u:$what></s:Body></s:Envelope>"
        val answer = PlainHttp.ask(at, body, mapOf("Content-Type" to "text/xml; charset=\"utf-8\"", "SOAPAction" to "\"$service#$what\""))
        val said = SpeakerXml.read(answer.body)
        with(SpeakerXml) {
            if (answer.code != 200) {
                val error = said?.all("UPnPError")?.firstOrNull()
                throw SpeakerSaysNo(error?.text("errorCode")?.toIntOrNull() ?: answer.code, error?.text("errorDescription").orEmpty())
            }
            return said?.all("${what}Response")?.firstOrNull()?.inside()?.associate { it.called() to it.textContent.trim() }.orEmpty()
        }
    }

    companion object {
        /** "0:03:21" */
        fun seconds(time: String?): Int? {
            val parts = time?.substringBefore('.')?.split(':')?.map { it.trim().toIntOrNull() ?: return null } ?: return null
            return parts.takeIf { it.size == 3 }?.let { (h, m, s) -> h * 3600 + m * 60 + s }
        }

        private fun paper(url: String, wire: Wire, rate: Int, title: String): String {
            val kind = when (wire) {
                Wire.L16 -> "http-get:*:audio/L16;rate=$rate;channels=2:DLNA.ORG_PN=LPCM"
                else -> "http-get:*:audio/wav:DLNA.ORG_OP=00;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"
            }
            return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
                "<item id=\"1\" parentID=\"0\" restricted=\"1\"><dc:title>${SpeakerXml.safe(title)}</dc:title><upnp:class>object.item.audioItem.musicTrack</upnp:class>" +
                "<res protocolInfo=\"$kind\" bitsPerSample=\"16\" nrAudioChannels=\"2\" sampleFrequency=\"$rate\">${SpeakerXml.safe(url)}</res></item></DIDL-Lite>"
        }
    }
}
