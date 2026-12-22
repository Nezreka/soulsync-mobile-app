package net.ssync.app.player

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.SnapshotStateMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.ssync.player.PlayerApiClient
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import net.ssync.player.WatchedMarks

/**
 * what the app does when a watched / unwatched mark lands (WatchedMarks): the
 * server already forgot the place, so the app forgets its copies too. a
 * download's own place, the warm continue row, and every title page's resume
 * point (ProgressTicks) all start over. pages that keep their own lists
 * (home's rows) listen on [marks].
 */
internal object WatchedMarksWiring {
    private val main = Handler(Looper.getMainLooper())
    private val _marks = MutableSharedFlow<WatchedMarks.Mark>(extraBufferCapacity = 16)
    val marks: SharedFlow<WatchedMarks.Mark> = _marks.asSharedFlow()

    private val listener: (WatchedMarks.Mark) -> Unit = { m ->
        // (what's downloaded here is this server's, never a friend's)
        if (WatchedMarks.place == null) OfflineDownloads.forgetPlace(m)
        HomeWarmCache.continueItems = HomeWarmCache.continueItems.filterNot {
            m.covers(it.itemType, it.itemId, it.meta?.parentId)
        }
        main.post {
            ProgressTicks.tick++
            _marks.tryEmit(m)
        }
    }

    fun attach() = WatchedMarks.addListener(listener)
}

/** a page's own lists follow every mark made while it's open */
@Composable
internal fun FollowWatchedMarks(onMark: (WatchedMarks.Mark) -> Unit) {
    val latest by rememberUpdatedState(onMark)
    LaunchedEffect(Unit) { WatchedMarksWiring.marks.collect { latest(it) } }
}

/**
 * a browse page's cards: the menu's Mark watched / Mark unwatched, and the
 * card's check, from what the list says until a mark is made here
 */
internal class CardWatched(
    private val api: PlayerApiClient,
    private val now: SnapshotStateMap<String, Boolean>,
    private val scope: CoroutineScope,
) {
    fun state(itemType: String, itemId: String, listSays: Boolean): Boolean = now["$itemType:$itemId"] ?: listSays

    /** marked since the list came: its old bar goes */
    fun marked(itemType: String, itemId: String): Boolean = "$itemType:$itemId" in now

    fun menu(ctx: MediaContextItem, listSays: Boolean): MediaContextItem = ctx.copy(
        watched = state(ctx.itemType, ctx.itemId, listSays),
        onSetWatched = { next ->
            now["${ctx.itemType}:${ctx.itemId}"] = next
            scope.launch { api.markWatched(ctx.itemType, ctx.itemId, watched = next) }
        },
    )
}

@Composable
internal fun rememberCardWatched(api: PlayerApiClient): CardWatched {
    val scope = rememberCoroutineScope()
    val now = remember(api.baseUrl) { mutableStateMapOf<String, Boolean>() }
    FollowWatchedMarks { m -> m.ids.forEach { now["${m.itemType}:$it"] = m.watched } }
    return remember(api, now, scope) { CardWatched(api, now, scope) }
}
