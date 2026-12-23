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

    private val OPUS = Regex("^a=rtpmap:(\\d+) opus/48000/2", RegexOption.IGNORE_CASE)
    private val STEREO = Regex("(?:^|;)\\s*stereo=")
}
