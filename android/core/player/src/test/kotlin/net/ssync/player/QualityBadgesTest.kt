package net.ssync.player

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QualityBadgesTest {

    private fun parse(body: String) = parsePlayQuality(Json.parseToJsonElement(body).jsonObject)

    private fun texts(q: PlayQuality?, converting: Boolean = false, rung: String? = null) =
        qualityBadges(q, converting, rung).map { it.text }

    @Test
    fun reads_the_whole_block() {
        val q = parse(
            """{"url": "/x", "quality": {"resolution": "4K", "hdr": "Dolby Vision",
               "audio": {"codec": "TrueHD", "channels": "7.1", "atmos": true}, "delivery": "direct"}}""",
        )
        assertEquals(PlayQuality("4K", "Dolby Vision", "TrueHD", "7.1", true, "direct", null), q)
        assertEquals(listOf("4K", "Dolby Vision", "Atmos", "TrueHD 7.1", "Direct"), texts(q))
        assertEquals(BadgeTone.HDR, qualityBadges(q, false, null)[1].tone)
    }

    @Test
    fun what_the_server_left_out_has_no_badge() {
        assertEquals(listOf("Direct"), texts(parse("""{"quality": {"delivery": "direct"}}""")))
        // nulls and blanks (never sent, but never shown either)
        val q = parse("""{"quality": {"resolution": null, "hdr": "", "audio": {"codec": "AAC"}, "delivery": "direct"}}""")
        assertEquals(listOf("AAC", "Direct"), texts(q))
        // an older server: no block, nothing to say unless it converts
        assertNull(parse("""{"url": "/x"}"""))
        assertEquals(emptyList<String>(), texts(null))
        assertEquals(listOf("Converted"), texts(null, converting = true))
    }

    @Test
    fun converted_says_to_what() {
        val q = parse("""{"quality": {"resolution": "4K", "delivery": "converted", "converted_to": "H.264 · SDR"}}""")
        assertEquals("Converted · H.264 · SDR", texts(q, converting = true).last())
        // a rung the player converts at wins: it's what is playing now
        assertEquals("Converted · 720p", texts(q, converting = true, rung = "720p").last())
        // the answer said direct, the player converts anyway (a delay, a fallback)
        val direct = parse("""{"quality": {"resolution": "1080p", "delivery": "direct"}}""")
        assertEquals("Converted", texts(direct, converting = true, rung = "direct").last())
        assertEquals(BadgeTone.CONVERTED, qualityBadges(direct, true, null).last().tone)
    }
}
