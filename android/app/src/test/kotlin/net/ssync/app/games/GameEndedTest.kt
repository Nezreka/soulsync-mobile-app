package net.ssync.app.games

import net.ssync.player.GameSession
import net.ssync.player.GamesResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** a game stopped from Server Activity reads as ended, not as a broken stream */
class GameEndedTest {
    @Test fun anEndedSessionIsEnded() {
        assertTrue(endedOnServer(GamesResult.Ok(GameSession(id = "s1", state = "ended"))))
        assertFalse(endedOnServer(GamesResult.Ok(GameSession(id = "s1", state = "active"))))
    }

    @Test fun aGoneSessionIsEnded() {
        assertTrue(endedOnServer(GamesResult.Failed("gone", 404)))
    }

    @Test fun aBlipOrAnErrorIsNotEnded() {
        assertFalse(endedOnServer(GamesResult.Failed("busy", 503)))
        assertFalse(endedOnServer(GamesResult.Revoked))
    }
}
