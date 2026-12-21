package net.ssync.app.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameStoppedTest {
    @Test
    fun whyItStopped() {
        assertNull(stoppedWords(null, StreamState.Connecting))
        assertNull(stoppedWords(null, StreamState.Live))
        assertEquals("gone", stoppedWords(null, StreamState.Failed("gone")))
        assertEquals("no", stoppedWords(null, StreamState.Unavailable("no")))
        // it never started: that's the reason, whatever the stream says
        assertEquals("refused", stoppedWords("refused", StreamState.Failed("gone")))
    }
}
