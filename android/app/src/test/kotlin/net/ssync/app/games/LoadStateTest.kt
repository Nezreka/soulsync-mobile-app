package net.ssync.app.games

import net.ssync.player.GamesResult
import net.ssync.player.LoadedState
import org.junit.Assert.assertEquals
import org.junit.Test

/** Load on the TV said "Nothing saved yet" whatever was saved: the words are the server's now */
class LoadStateTest {
    @Test fun aStateTheGameTookIsLoaded() = assertEquals("Loaded", loadedWords(GamesResult.Ok(LoadedState(loaded = true))))

    @Test fun aStateItDidntTakeSaysWhy() {
        assertEquals("Another version", loadedWords(GamesResult.Ok(LoadedState(toast = "Another version"))))
        assertEquals("It went on", loadedWords(GamesResult.Ok(LoadedState(error = "It went on"))))
        assertEquals("Another version", loadedWords(GamesResult.Failed("Another version", 409)))
    }

    @Test fun onlyAnEmptySlotIsEmpty() {
        assertEquals("Nothing saved yet", loadedWords(GamesResult.Failed("Nothing is saved in this slot yet.", 404)))
        assertEquals("Can't reach the SoulSync server", loadedWords(GamesResult.Failed("Can't reach the SoulSync server")))
        assertEquals("Nothing saved since the game started", loadedWords(GamesResult.Failed("numeric state_id required", 400)))
    }
}
