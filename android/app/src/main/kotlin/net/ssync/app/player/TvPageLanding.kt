package net.ssync.app.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * a page opened with the remote gets it as soon as it has something to stand on.
 * podcasts and playlists load first, and with music on the small player in the
 * corner was the only thing there: you opened a page and stood on that instead.
 */
internal class TvPageLanding(
    private val scope: CoroutineScope,
    private val page: FocusRequester,
    /** the remote is on the page, or somebody went to the sidebar meanwhile */
    private val settled: () -> Boolean,
) {
    private var job: Job? = null
    private var turns = 0

    fun start(afterMs: Long) {
        job?.cancel()
        val turn = ++turns
        waiting = true
        job = scope.launch {
            try {
                delay(afterMs)
                repeat(TRIES) {
                    if (settled()) return@launch
                    runCatching { page.requestFocus() }
                    delay(STEP_MS)
                }
            } finally {
                // not when a newer page is already waiting
                if (turn == turns) waiting = false
            }
            // an empty page: the small player is better than nothing
            if (!settled()) runCatching { page.requestFocus() }
        }
    }

    companion object {
        /** a page is still loading: the small player doesn't take the remote */
        var waiting by mutableStateOf(false)
            private set
        const val TRIES = 30
        const val STEP_MS = 150L
    }
}
