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

    @Test fun aServerThatCantGoOnSaidNo() {
        // back in the app on an older server: "goes on" was taken for a yes, and no picture ever came
        for (code in listOf(403, 404, 405, 409)) assertTrue(saidNo(GamesResult.Failed("no", code)))
        for (code in listOf(0, 500, 503)) assertFalse(saidNo(GamesResult.Failed("busy", code)))
    }

    @Test fun aBlipOrAnErrorIsNotEnded() {
        assertFalse(endedOnServer(GamesResult.Failed("busy", 503)))
        assertFalse(endedOnServer(GamesResult.Revoked))
    }
}
