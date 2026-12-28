package net.ssync.app.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.channels.Channel

/**
 * one job at a time, the one running always gets to finish, and only the newest of those
 * that came in meanwhile runs after it.
 *
 * home's rows are built out of a dozen lists that come in one after another on a cold start.
 * each used to stop the build that was running, which went on using a core for nothing: four
 * at once on a shield, none of them finished, and an empty page for three seconds.
 */
internal class InTurn {
    private val next = Channel<suspend () -> Unit>(Channel.CONFLATED)

    fun put(job: suspend () -> Unit) {
        next.trySend(job)
    }

    suspend fun run() {
        for (job in next) job()
    }
}

@Composable
internal fun InTurnEffect(owner: Any?, vararg keys: Any?, job: suspend () -> Unit) {
    val turn = remember(owner) { InTurn() }
    LaunchedEffect(turn, *keys) { turn.put(job) }
    LaunchedEffect(turn) { turn.run() }
}

/** the logo stays up while the page under it has nothing to show yet (SoulSyncBootOverlay) */
internal object BootHold {
    var on by mutableStateOf(false)
        private set

    @Composable
    fun While(waits: Boolean) {
        DisposableEffect(waits) {
            on = waits
            onDispose { on = false }
        }
    }
}
