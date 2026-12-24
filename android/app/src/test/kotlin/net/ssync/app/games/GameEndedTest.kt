package net.ssync.app.games

import kotlinx.coroutines.test.runTest
import net.ssync.player.GameSession
import net.ssync.player.GamesResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** a game stopped from Server Activity reads as ended, not as a broken stream */
class GameEndedTest {
    @Test fun anEndedSessionIsEnded() {
        assertEquals(ENDED, endedOnServer(GamesResult.Ok(GameSession(id = "s1", state = "ended"))))
        assertNull(endedOnServer(GamesResult.Ok(GameSession(id = "s1", state = "active"))))
    }

    @Test fun aGoneSessionIsEnded() {
        assertEquals(ENDED, endedOnServer(GamesResult.Failed("gone", 404)))
    }

    @Test fun aGameThatStoppedByItselfSaysWhy() {
        // "This stream was closed. The game may be open on another screen." after a restart of the server
        val restarted = "SoulSync was restarted while you were playing."
        assertEquals(restarted, endedOnServer(GamesResult.Ok(GameSession(id = "s1", state = "ended", stopped = restarted))))
    }

    @Test fun aCloseWithNobodyThereIsALostConnection() = runTest {
        // it's made again until the server is back, and says why
        assertNull(whyClosed { GamesResult.Failed("Connection refused", away = true) })
        assertEquals(ENDED, whyClosed { GamesResult.Ok(GameSession(id = "s1", state = "ended")) })
        var asked = 0
        val open = whyClosed { asked++; GamesResult.Ok(GameSession(id = "s1", state = "playing")) }
        assertEquals("This stream was closed. The game may be open on another screen.", open)
        assertEquals(3, asked)
    }

    @Test fun aGameThatClosedItselfSaysSoAtOnce() = runTest {
        // it hangs up first and is gone a moment later: the next question came 3.5 s on
        val quit = "The game closed itself."
        val said = whyClosed {
            val over = testScheduler.currentTime >= 300
            GamesResult.Ok(GameSession(id = "s1", state = if (over) "ended" else "playing", stopped = quit.takeIf { over }))
        }
        assertEquals(quit, said)
        assertTrue(testScheduler.currentTime <= 500)
    }

    @Test fun aServerThatCantGoOnSaidNo() {
        // back in the app on an older server: "goes on" was taken for a yes, and no picture ever came
        for (code in listOf(403, 404, 405, 409)) assertTrue(saidNo(GamesResult.Failed("no", code)))
        for (code in listOf(0, 500, 503)) assertFalse(saidNo(GamesResult.Failed("busy", code)))
    }

    @Test fun aBlipOrAnErrorIsNotEnded() {
        assertNull(endedOnServer(GamesResult.Failed("busy", 503)))
        assertNull(endedOnServer(GamesResult.Revoked))
    }
}
