package net.ssync.player

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** a song that won't play is skipped; a dead network or a long run of them is not */
class SkipOnErrorTest {
    @Test
    fun aRefusedOrMissingSongIsSkipped() {
        assertTrue(SkipOnError.decide(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, hasNext = true, skippedInARow = 0))
        assertTrue(SkipOnError.decide(PlaybackException.ERROR_CODE_DECODING_FAILED, hasNext = true, skippedInARow = 2))
    }

    @Test
    fun theLastSongANetworkOutageAndALongRunAreNot() {
        assertFalse(SkipOnError.decide(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, hasNext = false, skippedInARow = 0))
        assertFalse(SkipOnError.decide(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, hasNext = true, skippedInARow = 0))
        assertFalse(SkipOnError.decide(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, hasNext = true, skippedInARow = SkipOnError.MAX_IN_A_ROW))
    }
}
