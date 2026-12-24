package net.ssync.app.games

/** what the app changes in the offer it makes (the web player's stream-offer.ts) */
internal object StreamOffer {
    /**
     * WebRTC plays Opus in one channel unless its own offer says `stereo=1`:
     * every game sounded mono, whatever the host sent
     */
    fun stereo(sdp: String): String {
        val end = if ("\r\n" in sdp) "\r\n" else "\n"
        val lines = sdp.split(end).toMutableList()
        for (pt in lines.mapNotNull { OPUS.find(it)?.groupValues?.get(1) }) {
            val at = lines.indexOfFirst { it.startsWith("a=fmtp:$pt ") }
            if (at < 0) lines.add(lines.indexOfFirst { it.startsWith("a=rtpmap:$pt ") } + 1, "a=fmtp:$pt stereo=1")
            else if (!STEREO.containsMatchIn(lines[at].substringAfter(' '))) lines[at] += ";stereo=1"
        }
        return lines.joinToString(end)
    }

    /**
     * A PC's surround sound first among what the sound may come as, in the very
     * words the bridge gave for it: WebRTC unpacks it the way its own offer says,
     * not the answer. two channels stay in it, for a bridge that has nothing else
     */
    fun surround(sdp: String, sound: net.ssync.player.SurroundSound): String {
        val end = if ("\r\n" in sdp) "\r\n" else "\n"
        val lines = sdp.split(end).toMutableList()
        val m = lines.indexOfFirst { it.startsWith("m=audio ") }
        if (m < 0) return sdp
        val first = lines.withIndex().firstOrNull { (i, l) -> i > m && l.startsWith("a=rtpmap:") }?.index ?: return sdp
        // a number nothing else has, the picture's formats either: they share the connection
        val taken = lines.mapNotNull { NUMBER.find(it)?.groupValues?.get(1)?.toInt() }.toSet()
        val pt = ((96..127) + (35..63)).firstOrNull { it !in taken } ?: return sdp
        lines.addAll(
            first,
            listOf(
                "a=rtpmap:$pt multiopus/48000/${sound.channels}",
                "a=fmtp:$pt channel_mapping=${sound.mapping.joinToString(",")};coupled_streams=${sound.coupled};" +
                    "minptime=5;num_streams=${sound.streams};useinbandfec=1",
            ),
        )
        val words = lines[m].split(" ")
        lines[m] = (words.take(3) + "$pt" + words.drop(3)).joinToString(" ")
        return lines.joinToString(end)
    }

    private val NUMBER = Regex("^a=rtpmap:(\\d+) ")
    private val OPUS = Regex("^a=rtpmap:(\\d+) opus/48000/2", RegexOption.IGNORE_CASE)
    private val STEREO = Regex("(?:^|;)\\s*stereo=")
}
