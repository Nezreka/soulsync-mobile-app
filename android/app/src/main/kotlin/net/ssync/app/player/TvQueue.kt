package net.ssync.app.player

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.MissingSongs

/** the queue on the tv player: the row the remote is on, and the one whose options are open */
@Stable
internal class TvQueueState(val list: LazyListState) {
    var focused by mutableStateOf<String?>(null)
    var open by mutableStateOf<String?>(null)

    /**
     * the rows drawn, a step behind the queue while the remote is in it. a row
     * that goes while it has the focus drops it somewhere on the page, so the
     * focus moves on first and the row goes after
     */
    var drawn by mutableStateOf<List<ActivePlayable>>(emptyList())

    /** an edit is on its way to the screen: the list keeps its place instead of going along with a row */
    var edited = false

    private val requesters = HashMap<String, FocusRequester>()

    val held: Boolean by derivedStateOf { focused != null || open != null }

    fun requester(row: String): FocusRequester = requesters.getOrPut(row) { FocusRequester() }

    fun sync(upcoming: List<ActivePlayable>) {
        if (edited) list.stay()
        edited = false
        drawn = upcoming
        val there = upcoming.mapTo(HashSet()) { it.row }
        requesters.keys.retainAll { it in there }
    }

    /** scrolls only when the row is out of sight */
    suspend fun reveal(row: String) {
        if (list.layoutInfo.visibleItemsInfo.any { it.key == row }) return
        val at = listPlaceOf(drawn, row)
        if (at >= 0) list.scrollToItem((at - 1).coerceAtLeast(0))
    }

    /** false: it isn't there to take the focus */
    suspend fun focusOn(row: String): Boolean {
        reveal(row)
        repeat(TRIES) {
            runCatching { requester(row).requestFocus() }
            if (focused == row) return true
            withFrameNanos { }
        }
        return false
    }

    private companion object {
        const val TRIES = 8
    }
}

/** what's next on the tv player. OK plays a song, a held OK or the menu key opens its options */
@Composable
internal fun TvQueueList(state: TvQueueState, upcoming: List<ActivePlayable>, editable: Boolean, onPlay: (ActivePlayable) -> Unit, toPlayer: () -> Unit) {
    val clips by MissingSongs.clips.collectAsState()
    LaunchedEffect(upcoming) {
        val after = upcoming.map { it.row }
        val on = state.focused
        if (on != null && on !in after) {
            // the song started, or it left the queue: on to the next one
            val to = QueueFocus.follow(state.drawn.map { it.row }, after, on)
            if (to == null || !state.focusOn(to)) toPlayer()
        }
        state.sync(upcoming)
        // sorted or moved out of sight: the list comes along
        (state.focused ?: state.open)?.takeIf { it in after }?.let {
            withFrameNanos { }
            state.reveal(it)
        }
    }
    val rows = if (state.held) state.drawn else upcoming
    LazyColumn(
        state = state.list,
        modifier = Modifier.fillMaxSize().fadesUpAndDown(state.list, on = { state.focused == null }),
        contentPadding = PaddingValues(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        queueRows(rows) { item ->
            val options = if (editable) ({ state.open = item.row }) else null
            DisposableEffect(item.row) { onDispose { if (state.focused == item.row) state.focused = null } }
            QueueRow(
                item = item,
                isCurrent = false,
                clips = clips,
                compact = true,
                onClick = { onPlay(item) },
                onLongClick = options,
                modifier = Modifier
                    .focusRequester(state.requester(item.row))
                    .onFocusChanged {
                        if (it.isFocused) state.focused = item.row else if (state.focused == item.row) state.focused = null
                    }
                    .onPreviewKeyEvent { ev ->
                        if (options == null || ev.key != Key.Menu) return@onPreviewKeyEvent false
                        // a held Menu opens it once
                        if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) options()
                        true
                    },
            )
        }
    }
}

/** the rows of a song's options, always the same ones, so the remote's place among them never goes */
internal fun tvQueueActions(
    at: Int,
    count: Int,
    canOrder: Boolean,
    onNext: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRemove: () -> Unit,
    onOrder: () -> Unit,
    onClear: () -> Unit,
): List<TvPlayerAction> = buildList {
    add(TvPlayerAction(Icons.AutoMirrored.Filled.PlaylistPlay, "Play next", "It's next already".takeIf { at == 0 }, onClick = onNext))
    add(TvPlayerAction(Icons.Default.ArrowUpward, "Move up", "It's at the top".takeIf { at == 0 }, keepOpen = true, onClick = onUp))
    add(TvPlayerAction(Icons.Default.ArrowDownward, "Move down", "It's at the end".takeIf { at == count - 1 }, keepOpen = true, onClick = onDown))
    add(TvPlayerAction(Icons.Default.DeleteOutline, "Remove", onClick = onRemove))
    if (canOrder) add(TvPlayerAction(Icons.Default.GraphicEq, "Order by sound", "All the songs still to come", onClick = onOrder))
    add(TvPlayerAction(Icons.Default.ClearAll, "Clear what's next", "The song playing stays", onClick = onClear))
}

/** a song's options, over the player like More */
@Composable
internal fun BoxScope.TvQueuePanel(state: TvQueueState, coordinator: PlaybackCoordinator, upcoming: List<ActivePlayable>, toPlayer: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val open = state.open
    val at = upcoming.indexOfFirst { it.row == open }
    // the queue as it was with this song in it: what the panel says while it slides out
    var seen by remember { mutableStateOf<List<ActivePlayable>>(emptyList()) }
    var place by remember { mutableIntStateOf(0) }
    if (at >= 0) {
        seen = upcoming
        place = at
    }
    val item = seen.getOrNull(place) ?: return
    val row = item.row
    // a choice was made: the panel closes itself
    var leaving by remember(open) { mutableStateOf(false) }

    // the focus goes to the list first, then the panel goes
    fun close(to: String?) {
        if (leaving) return
        leaving = true
        scope.launch {
            // the list has drawn what changed
            withFrameNanos { }
            if (to == null || !state.focusOn(to)) toPlayer()
            state.open = null
        }
    }

    fun change(where: (List<String>, List<String>, String) -> String?, edit: () -> Boolean) {
        val before = upcoming.map { it.row }
        state.edited = edit()
        close(where(before, QueueText.after(coordinator.queue, coordinator.activeItem ?: item).map { it.row }, row))
    }

    // its song started playing while the options were open
    LaunchedEffect(open, at) {
        if (open != null && at < 0) close(QueueFocus.follow(seen.map { it.row }, upcoming.map { it.row }, open))
    }

    TvSidePanel(
        visible = open != null,
        title = item.title,
        subtitle = if (place == 0) "Plays next" else "${place + 1} of ${seen.size} to come",
        actions = tvQueueActions(
            at = place,
            count = seen.size,
            canOrder = QueueText.canOrder(upcoming),
            onNext = { change(QueueFocus::place) { coordinator.editQueue { next(row) } } },
            onUp = { state.edited = coordinator.editQueue { up(row) } },
            onDown = { state.edited = coordinator.editQueue { down(row) } },
            onRemove = { change(QueueFocus::follow) { coordinator.editQueue { remove(row) } } },
            onOrder = {
                coordinator.orderQueueBySound { Toast.makeText(context.applicationContext, it.line, Toast.LENGTH_SHORT).show() }
                close(row)
            },
            onClear = { change({ _, _, _ -> null }) { coordinator.editQueue { clear() } } },
        ),
        onBack = { close(row) },
        onPick = { it.onClick() },
    )
}

/** a panel from the right with every option in words, over a dimmed page. its first row takes the focus */
@Composable
internal fun BoxScope.TvSidePanel(
    visible: Boolean,
    title: String,
    subtitle: String,
    actions: List<TvPlayerAction>,
    onBack: () -> Unit,
    onPick: (TvPlayerAction) -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(visible) {
        if (visible) {
            delay(60L)
            runCatching { first.requestFocus() }
        }
    }
    AnimatedVisibility(visible = visible, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(160)) + slideInHorizontally(tween(220)) { it / 3 },
        exit = fadeOut(tween(140)) + slideOutHorizontally(tween(180)) { it / 3 },
        modifier = Modifier.align(Alignment.CenterEnd),
    ) {
        BackHandler(enabled = visible, onBack = onBack)
        Column(
            Modifier
                .fillMaxHeight()
                .widthIn(min = 300.dp, max = 340.dp)
                .background(SoulSyncColors.Ink)
                .border(1.dp, Color.White.copy(alpha = 0.06f))
                .padding(horizontal = 18.dp, vertical = 28.dp),
        ) {
            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = Color.White.copy(alpha = 0.55f), fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                itemsIndexed(actions, key = { _, a -> a.label }) { i, a ->
                    MoreRow(
                        a,
                        modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier)
                            .onPreviewKeyEvent { TvPanelKeys.stays(it.key, isFirst = i == 0, isLast = i == actions.lastIndex) },
                    ) { onPick(a) }
                }
            }
        }
    }
}

/** the remote stays in an open panel: Back is the way out */
internal object TvPanelKeys {
    fun stays(key: Key, isFirst: Boolean, isLast: Boolean): Boolean = when (key) {
        Key.DirectionLeft, Key.DirectionRight -> true
        Key.DirectionUp -> isFirst
        Key.DirectionDown -> isLast
        else -> false
    }
}
