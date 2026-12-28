package net.ssync.app.player

import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** home's rows are built one at a time on a cold start, and the first build shows */
class InTurnTest {
    @Test
    fun `the one running finishes, then only the newest runs`() = runBlocking {
        val turn = InTurn()
        val done = mutableListOf<Int>()
        val begun = CompletableDeferred<Unit>()
        val go = CompletableDeferred<Unit>()
        val last = CompletableDeferred<Unit>()
        turn.put { begun.complete(Unit); go.await(); done += 1 }
        val runs = launch { turn.run() }
        withTimeout(5_000) { begun.await() }
        turn.put { done += 2 }
        turn.put { done += 3 }
        turn.put { done += 4; last.complete(Unit) }
        yield()
        assertEquals(emptyList<Int>(), done)
        go.complete(Unit)
        withTimeout(5_000) { last.await() }
        assertEquals(listOf(1, 4), done)
        runs.cancelAndJoin()
    }

    @Test
    fun `home builds its rows that way, and the logo waits for the first ones`() {
        fun src(name: String) = File("src/main/kotlin/net/ssync/app/$name").readText().replace("\r\n", "\n")
        val home = src("player/TvSpotlightHome.kt")
        assertTrue(home.contains("InTurnEffect(\n        api.baseUrl, continueItems, catalog,"))
        assertTrue(home.contains("BootHold.While(shelves.isEmpty() && !builtOnce)"))
        assertFalse(home.contains("return@LaunchedEffect\n        shelves = built.second"))
        assertTrue(src("MainActivity.kt").contains("SoulSyncBootOverlay(ready = loaded, hold = net.ssync.app.player.BootHold.on)"))
    }
}
