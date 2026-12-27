package net.ssync.app.player

import net.ssync.player.ItemInfo
import net.ssync.player.ItemInfoRow
import net.ssync.player.ItemInfoSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingFactsTest {
    private fun info(vararg rows: Pair<String, String>) =
        ItemInfo(sections = listOf(ItemInfoSection("Song", rows.map { ItemInfoRow(it.first, it.second) })))

    @Test
    fun `reads the album, year, genre and plays from the info rows`() {
        val f = NowPlayingFacts.from(
            info("Album" to "When the Light Settles", "Released" to "Mar 3, 2026", "Genres" to "Ambient, Drone, New Age", "Plays" to "3"),
        )
        assertEquals("When the Light Settles", f.album)
        assertEquals("2026 · Ambient, Drone · Played 3 times", f.metaLine)
    }

    @Test
    fun `lossless says depth and rate, lossy says bitrate`() {
        assertEquals("FLAC · 24-bit · 96 kHz", NowPlayingFacts.quality("flac", "2304 kbps", "96 kHz", "24-bit"))
        assertEquals("MP3 · 320 kbps", NowPlayingFacts.quality("mp3", "320 kbps", "44.1 kHz", null))
        assertEquals("FLAC · 653 kbps", NowPlayingFacts.quality("FLAC", "653 kbps", null, null))
        assertNull(NowPlayingFacts.quality(null, "320 kbps", null, null))
        assertTrue(NowPlayingFacts.from(info("Format" to "FLAC")).lossless)
        assertFalse(NowPlayingFacts.from(info("Format" to "AAC")).lossless)
    }

    @Test
    fun `a song sent in a smaller size doesn't claim to be lossless`() {
        val flac = NowPlayingFacts.from(info("Format" to "FLAC", "Bitrate" to "1,411 kbps", "Bit depth" to "16-bit", "Sample rate" to "44.1 kHz"))
        assertEquals("FLAC · 16-bit · 44.1 kHz", flac.sentIn(0).quality)
        assertEquals("AAC · 256 kbps", flac.sentIn(256).quality)
        assertFalse(flac.sentIn(256).lossless)
        // small enough already: the server sends the file itself
        val mp3 = NowPlayingFacts.from(info("Format" to "MP3", "Bitrate" to "160 kbps"))
        assertEquals("MP3 · 160 kbps", mp3.sentIn(128).quality)
        assertEquals("AAC · 96 kbps", mp3.sentIn(96).quality)
        assertNull(NowPlayingFacts().sentIn(256).quality)
    }

    @Test
    fun `a year comes out of any date shape, or not at all`() {
        assertEquals("2026", NowPlayingFacts.yearOf("2026"))
        assertEquals("1999", NowPlayingFacts.yearOf("Jun 1, 1999"))
        assertNull(NowPlayingFacts.yearOf("unknown"))
    }

    @Test
    fun `nothing known says nothing`() {
        assertNull(NowPlayingFacts.from(null).metaLine)
        assertNull(NowPlayingFacts.from(info("Plays" to "0")).metaLine)
        assertEquals("Played once", NowPlayingFacts.playsText(1))
    }

    @Test
    fun `about keeps only rows that have a value, in a set order`() {
        val f = NowPlayingFacts.from(info("Label" to "Sol", "Album" to "A", "Path" to "/x"))
        assertEquals(listOf("Album" to "A", "Label" to "Sol"), f.about)
    }

    @Test
    fun `about drops what the header already says`() {
        val f = NowPlayingFacts.from(
            info("Album" to "A", "Album artist" to "Sol Rising", "Track" to "1 of 1", "Disc" to "1", "Label" to "Sol"),
        ).aboutBeyond("Sol Rising")
        assertEquals(listOf("Track" to "1 of 1", "Label" to "Sol"), f.about)
        val other = NowPlayingFacts.from(info("Album artist" to "Various Artists", "Disc" to "2")).aboutBeyond("Sol Rising")
        assertEquals(listOf("Album artist" to "Various Artists", "Disc" to "2"), other.about)
    }
}
