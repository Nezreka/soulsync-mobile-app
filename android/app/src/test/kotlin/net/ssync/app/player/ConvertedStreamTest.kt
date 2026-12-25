package net.ssync.app.player

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConvertedStreamTest {
    private val gone = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED

    @Test fun `a film the server converts is never loaded from its start again`() {
        assertTrue(ConvertedStream.startsOver("/api/player/transcode/movie/9199", 65_536))
        assertFalse("nothing came yet: its start is where it begins", ConvertedStream.startsOver("/api/player/transcode/movie/9199", 0))
        assertFalse("a file goes on by itself", ConvertedStream.startsOver("/api/player/stream/movie/9199", 65_536))
        assertFalse(ConvertedStream.startsOver(null, 65_536))
    }

    @Test fun `it goes on where it broke off`() {
        val film = ConvertedStream()
        assertTrue("a long pause", film.goesOnAt(63_000, gone))
        assertTrue("and another one later", film.goesOnAt(900_000, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
        assertTrue("also after going back", film.goesOnAt(63_000, gone))
    }

    @Test fun `a server that can't says so instead of trying for ever`() {
        val film = ConvertedStream()
        assertTrue(film.goesOnAt(0, gone))
        assertFalse(film.goesOnAt(0, gone))
        assertFalse(film.goesOnAt(1_500, gone))
    }

    @Test fun `skipping twice in a row moves two steps, not the whole film again`() {
        val now = ConvertedStream.at(from = 0, player = 1_200_000, asked = false)
        assertEquals(1_200_000, now)
        // the first skip asked for its spot, the player still stands at the old one
        val first = ConvertedStream.at(from = now + 10_000, player = 1_200_000, asked = true)
        assertEquals(1_210_000, first)
        assertEquals(1_220_000, ConvertedStream.at(from = first + 10_000, player = 1_200_000, asked = true))
        assertEquals("and plays on from there", 1_223_000, ConvertedStream.at(from = 1_220_000, player = 3_000, asked = false))
    }

    @Test fun `a skip counts from where the last one was meant to go, not from the keyframe it began at`() {
        val film = ConvertedStream()
        assertEquals("nothing was asked for yet", 24_000, film.skipsFrom(24_000))
        film.asked = 34_000
        assertEquals("it began at 29.6, the next ten seconds go to 44", 34_000, film.skipsFrom(29_600))
        assertEquals("it has played past it", 36_000, film.skipsFrom(36_000))
        film.asked = 900_000
        assertEquals("somewhere else altogether", 36_000, film.skipsFrom(36_000))
    }

    @Test fun `what isn't the network is none of its business`() {
        assertFalse(ConvertedStream().goesOnAt(63_000, PlaybackException.ERROR_CODE_DECODING_FAILED))
    }
}
