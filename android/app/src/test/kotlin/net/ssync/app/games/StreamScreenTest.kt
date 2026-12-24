package net.ssync.app.games

import net.ssync.app.games.StreamScreen.Hevc
import net.ssync.app.games.StreamScreen.Output
import net.ssync.player.StreamAsk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamScreenTest {
    private val chip = Hevc(2160, tenBit = true, maxKbps = 120_000)

    // what two real Shields say: one on a TV with a receiver, one on a plain TV. both claim 8 channels
    private val claims = listOf(1, 2, 4, 6, 7, 8)
    private val receiver = listOf(Output(2, emptyList(), emptyList()), Output(9, claims, listOf(2, 5, 6, 7, 8, 13, 14)))
    private val plainTv = listOf(Output(2, emptyList(), emptyList()), Output(9, claims, listOf(2, 5, 13)))
    private val hdr10 = listOf(2)

    private fun tv(screen: Int = 2160, hdr: List<Int> = hdr10, hevc: Hevc? = chip, out: List<Output> = receiver, wifi: Int? = null, size: Int = 0, hdrOn: Boolean = true, speakers: Int = 0) =
        StreamScreen.ask(screen, hdr, hevc, out, wifi, size, hdrOn, speakers)

    @Test fun `a 4K HDR TV with a receiver asks for all of it`() {
        assertEquals(StreamAsk(lines = 2160, hevc = true, hdr = true, channels = 8, maxKbps = 120_000), tv())
    }

    @Test fun `a plain TV asks for what it shows, whatever the box says of its sound`() {
        assertEquals(StreamAsk(lines = 1080, hevc = true, hdr = false, channels = 2, maxKbps = 120_000), tv(screen = 1080, hdr = emptyList(), out = plainTv))
    }

    @Test fun `HDR needs a screen, a chip and the switch, all three`() {
        assertFalse(tv(hdr = listOf(1, 3)).hdr) // Dolby Vision and broadcast HDR aren't what a game sends
        assertTrue(tv(hdr = listOf(4)).hdr)
        assertFalse(tv(hevc = chip.copy(tenBit = false)).hdr)
        assertFalse(tv(hdrOn = false).hdr)
    }

    @Test fun `no HEVC in the chip is the old stream`() {
        val a = tv(hevc = null)
        assertEquals(listOf<Any?>(false, false, 2160, null), listOf(a.hevc, a.hdr, a.lines, a.maxKbps))
    }

    @Test fun `a chip that stops at 1080 on a 4K TV gets 1080`() {
        assertEquals(1080, tv(hevc = chip.copy(lines = 1080)).lines)
        assertEquals(1440, StreamScreen.linesAt(60) { _, h, _ -> h <= 1440 })
        assertEquals(0, StreamScreen.linesAt(120) { _, _, fps -> fps <= 60 })
    }

    @Test fun `headphones are two ears`() {
        for (type in listOf(3, 4, 8, 22, 26)) assertEquals(2, tv(out = receiver + Output(type, listOf(2), emptyList())).channels)
        // and picking 5 1 doesn't give them more
        assertEquals(2, tv(out = receiver + Output(8, listOf(2), emptyList()), speakers = 6).channels)
    }

    @Test fun `speakers picked by hand win over the guess, not over the cable`() {
        assertEquals(6, tv(out = plainTv, speakers = 6).channels)
        assertEquals(2, tv(speakers = 2).channels)
        val five = listOf(Output(10, listOf(2, 6), listOf(2, 14)))
        assertEquals(6, tv(out = five).channels)
        assertEquals(6, tv(out = five, speakers = 8).channels)
        assertEquals(2, tv(out = emptyList(), speakers = 6).channels)
    }

    @Test fun `slow wi-fi gets a stream it carries`() {
        assertEquals(32_400, tv(wifi = 72).maxKbps)
        assertEquals(120_000, tv(wifi = 866).maxKbps)
        assertEquals(120_000, tv(wifi = 0).maxKbps) // it hasn't said
        // some chips claim next to nothing and play far more
        assertEquals(30_000, tv(hevc = chip.copy(maxKbps = 10_000)).maxKbps)
    }

    @Test fun `a size picked by hand is never more than the screen has`() {
        assertEquals(1440, tv(size = 1440).size)
        assertEquals(1080, tv(screen = 1080, size = 2160).size)
        assertEquals(null, tv().size)
    }

    @Test fun `HEVC is offered as the chip takes it, plain first`() {
        assertEquals(listOf("1", "2"), StreamCodecs.hevc(true, true).map { it["profile-id"] })
        assertEquals(listOf("1"), StreamCodecs.hevc(true, false).map { it["profile-id"] })
        assertEquals(emptyList<Any>(), StreamCodecs.hevc(false, true))
        assertTrue(StreamCodecs.tenBit("H265", mapOf("profile-id" to "2")))
        assertFalse(StreamCodecs.tenBit("H265", mapOf("profile-id" to "1")))
        assertFalse(StreamCodecs.tenBit("VP9", mapOf("profile-id" to "2")))
        assertFalse(StreamCodecs.tenBit("H265", null))
    }

    @Test fun `the speakers are in Android's own order`() {
        assertEquals(0xFC, SurroundOut.mask(6))
        assertEquals(0x18FC, SurroundOut.mask(8))
        assertEquals(null, SurroundOut.mask(4))
    }
}
