package net.ssync.app.player

import androidx.media3.common.PlaybackException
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

    @Test fun `what isn't the network is none of its business`() {
        assertFalse(ConvertedStream().goesOnAt(63_000, PlaybackException.ERROR_CODE_DECODING_FAILED))
    }
}
