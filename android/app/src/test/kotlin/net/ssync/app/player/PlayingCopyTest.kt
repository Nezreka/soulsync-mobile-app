package net.ssync.app.player

import net.ssync.player.AutoPick
import net.ssync.player.PlayQuality
import net.ssync.player.PlayableDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayingCopyTest {
    private fun answer(file: String?, auto: AutoPick? = null) = PlayableDecision(url = "/s", needsTranscode = false, fileId = file, auto = auto)

    @Test fun `it's the file the server picked, of the title it belongs to`() {
        val auto = AutoPick(quality = "original", converts = false, fileId = "77", itemId = "9")
        assertEquals(PlayingCopy("9", "77"), PlayingCopy.of("1", null, answer("77", auto)))
        assertEquals("a version picked by hand", PlayingCopy("1", "12"), PlayingCopy.of("1", "12", answer("12")))
        assertEquals("the page's own file, by its number", PlayingCopy("1", "10"), PlayingCopy.of("1", null, answer("10")))
    }

    @Test fun `without an answer it's what was asked for`() {
        assertEquals(PlayingCopy("1", "12"), PlayingCopy.of("1", "12", null))
        assertEquals(PlayingCopy("1", null), PlayingCopy.of("1", null, answer(null)))
    }

    @Test fun `only sound a receiver decodes can be converted for the volume`() {
        for (codec in listOf("EAC3", "AC3", "Dolby Digital Plus", "TrueHD", "DTS-HD MA", "DTS")) assertTrue(codec, VideoVolume.surround(PlayQuality(audioCodec = codec)))
        for (codec in listOf("AAC", "FLAC", "Opus", "MP3")) assertFalse(codec, VideoVolume.surround(PlayQuality(audioCodec = codec)))
        assertTrue("nobody said", VideoVolume.surround(null))
        assertTrue(VideoVolume.surround(PlayQuality(audioCodec = "AAC", atmos = true)))
    }
}
