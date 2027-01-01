package net.ssync.app.player

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.media3.common.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.app.player.skins.LocalLit
import net.ssync.app.player.together.ListenTogether
import net.ssync.app.player.together.RoomQueue
import net.ssync.app.player.together.RoomText
import net.ssync.app.player.together.roomHere
import net.ssync.player.MissingSongs
import net.ssync.player.MusicQueue
import net.ssync.player.QueueEditor

/** a song of the queue, on a phone and on a tv. [end]: what it has on the right */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun QueueRow(
    item: ActivePlayable,
    isCurrent: Boolean,
    clips: Map<String, Boolean>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    /** the tv player: tighter rows so four or five fit beside the cover, not two */
    compact: Boolean = false,
    end: @Composable RowScope.() -> Unit = {},
) {
    val shape = RoundedCornerShape(12.dp)
    val tv = LocalIsTv.current
    val lit = LocalLit.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .tvArtFocus(shape)
            .clip(shape)
            .background(if (isCurrent) (lit ?: SoulSyncColors.Accent).copy(alpha = 0.22f) else Color.White.copy(alpha = 0.04f))
            .border(1.dp, if (isCurrent) (lit ?: SoulSyncColors.Accent).copy(alpha = 0.55f) else Color.Transparent, shape)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = if (tv) null else LocalIndication.current,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = if (compact) 4.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp),
    ) {
        Box(modifier = Modifier.size(if (compact) 32.dp else 42.dp).clip(RoundedCornerShape(if (compact) 6.dp else 8.dp))) {
            SoulSyncArtwork(url = item.artworkUrl, contentDescription = null, fallbackIcon = audioFallbackIcon(item.itemType), modifier = Modifier.fillMaxSize())
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                color = if (isCurrent) lit ?: SoulSyncColors.AccentLight else Color.White,
                fontSize = if (compact) 13.sp else 14.sp,
                lineHeight = if (compact) 16.sp else TextUnit.Unspecified,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val way = if (item.djWay == null) null else DjText.of(item, MusicQueue.dj.collectAsState().value.modes)
            if (item.subtitle.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (way != null) Icon(Icons.Default.Headphones, "Picked by the DJ", tint = lit ?: SoulSyncColors.AccentLight, modifier = Modifier.size(if (compact) 11.dp else 12.dp))
                Text(
                    text = listOfNotNull(way, MissingPlays.line(item, clips), RoomQueue.picker(item)).joinToString(" · "),
                    color = SoulSyncColors.TextSecondary,
                    fontSize = if (compact) 11.sp else 12.sp,
                    lineHeight = if (compact) 14.sp else TextUnit.Unspecified,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (isCurrent) {
            Text(text = "PLAYING", color = lit ?: SoulSyncColors.AccentLight, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold)
        }
        end()
    }
}

/** the rows with "More like this" above the songs the music went on with by itself */
internal fun androidx.compose.foundation.lazy.LazyListScope.queueRows(
    queue: List<ActivePlayable>,
    row: @Composable LazyItemScope.(ActivePlayable) -> Unit,
) {
    val moreFrom = QueueText.moreFrom(queue)
    // one run of items: a row dragged past the words stays the same row
    val shown: List<ActivePlayable?> = if (moreFrom < 0) queue else queue.take(moreFrom) + null + queue.drop(moreFrom)
    items(
        count = shown.size,
        // a row without a name goes by its place
        key = { i -> shown[i]?.let { it.row.ifEmpty { "$i ${it.itemId}" } } ?: "more like this" },
        contentType = { i -> if (shown[i] == null) "words" else "song" },
    ) { i -> shown[i]?.let { row(it) } ?: MoreLikeThisLabel() }
}

/** where a row is in the list, "More like this" counted in */
internal fun listPlaceOf(queue: List<ActivePlayable>, row: String): Int {
    val at = queue.indexOfFirst { it.row == row }
    val moreFrom = QueueText.moreFrom(queue)
    return if (moreFrom in 0..at) at + 1 else at
}

/** the list keeps showing the same places when the rows in them change, instead of following its first row */
internal fun LazyListState.stay() = requestScrollToItem(firstVisibleItemIndex, firstVisibleItemScrollOffset)

/** the changes a phone offers, each with an Undo at the bottom of the page */
@Stable
internal class QueueChanges(
    private val coordinator: PlaybackCoordinator,
    private val scope: CoroutineScope,
    private val list: LazyListState,
    val bar: SnackbarHostState,
) {
    // in a listening party it's everyone's queue: the change is made there, and there's no undo
    fun next(item: ActivePlayable) = RoomQueue.next(item) || change(QueueText.playsNext(item.title)) { next(item.row) }
    fun remove(item: ActivePlayable) = RoomQueue.remove(item) || change(QueueText.removed(item.title)) { remove(item.row) }
    fun clear() = change(QueueText.CLEARED) { clear() }
    fun up(item: ActivePlayable) = RoomQueue.by(item, -1) || change(QueueText.moved(item.title)) { up(item.row) }
    fun down(item: ActivePlayable) = RoomQueue.by(item, 1) || change(QueueText.moved(item.title)) { down(item.row) }
    fun drop(item: ActivePlayable, above: String?) =
        RoomQueue.after(item, above) || change(QueueText.moved(item.title)) { after(item.row, above) }

    fun orderBySound() = coordinator.orderQueueBySound { went ->
        if (went == QueueText.Ordered.DONE) offerUndo(went.line) else say(went.line)
    }

    private fun change(line: String, edit: QueueEditor<MediaItem>.() -> Boolean): Boolean {
        list.stay()
        val done = coordinator.editQueue(edit)
        if (done) offerUndo(line)
        return done
    }

    private fun offerUndo(line: String) = show(line, "Undo") {
        list.stay()
        coordinator.editQueue { undo() }
    }

    private fun say(line: String) = show(line, null) {}

    private fun show(line: String, action: String?, onAction: () -> Unit) {
        // the last change is the one Undo takes back: its line replaces the one before
        bar.currentSnackbarData?.dismiss()
        scope.launch {
            val answer = bar.showSnackbar(line, action, duration = if (action == null) SnackbarDuration.Short else SnackbarDuration.Long)
            if (answer == SnackbarResult.ActionPerformed) onAction()
        }
    }
}

/** a row in the hand: over the others and solid, so their words don't show through */
@Composable
internal fun Modifier.heldRow(drag: QueueDrag): Modifier =
    zIndex(1f).graphicsLayer { translationY = drag.shift() }.background(SoulSyncColors.CardRaised, RoundedCornerShape(12.dp))

/** a row held by its handle: the queue as it would be, and where the row is on screen */
@Stable
internal class QueueDrag(private val list: LazyListState) {
    var row by mutableStateOf<String?>(null)
        private set
    var queue by mutableStateOf<List<ActivePlayable>>(emptyList())
        private set
    private var top by mutableFloatStateOf(0f)
    private var height = 0

    private fun slots() = list.layoutInfo.visibleItemsInfo.map { QueueDragRules.Slot(it.key.toString(), it.offset, it.size) }

    fun lift(row: String, queue: List<ActivePlayable>) {
        val slot = slots().firstOrNull { it.row == row } ?: return
        this.queue = queue
        top = slot.top.toFloat()
        height = slot.height
        this.row = row
    }

    fun drag(by: Float, now: String) {
        if (row == null) return
        top += by
        settle(now)
    }

    private fun settle(now: String) {
        val held = row ?: return
        val moved = QueueDragRules.moved(queue, slots(), held, top + height / 2f, now)
        if (moved === queue) return
        list.stay()
        queue = moved
    }

    /** how far the row is drawn from its place in the list */
    fun shift(): Float = slots().firstOrNull { it.row == row }?.let { top - it.top } ?: 0f

    /** near the top or the bottom the list comes along */
    suspend fun follow(edge: Float, most: Float, now: () -> String) {
        while (row != null) {
            val info = list.layoutInfo
            val pull = QueueDragRules.scroll(
                top - info.viewportStartOffset,
                top + height - info.viewportStartOffset,
                info.viewportEndOffset - info.viewportStartOffset,
                edge,
            )
            if (pull != 0f) {
                list.scrollBy(pull * most)
                settle(now())
            }
            withFrameNanos { }
        }
    }

    /** let go: the row, and the one it's behind now */
    fun drop(): Pair<ActivePlayable, String?>? {
        val held = row ?: return null
        val item = queue.firstOrNull { it.row == held }
        val above = QueueDragRules.above(queue, held)
        row = null
        return item?.let { it to above }
    }
}

/** the queue page of a phone's Now Playing */
@Composable
internal fun QueuePage(coordinator: PlaybackCoordinator, current: ActivePlayable) {
    val queue = coordinator.queue
    if (queue.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Queue is empty", color = SoulSyncColors.TextSecondary, fontSize = 14.sp)
        }
        return
    }
    val now = queue.getOrNull(AudioQueueEdit.currentIndex(queue, current))?.row.orEmpty()
    // it opens at the song playing, with the one before it in sight
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (listPlaceOf(queue, now) - 1).coerceAtLeast(0))
    val scope = rememberCoroutineScope()
    val changes = remember(coordinator, list) { QueueChanges(coordinator, scope, list, SnackbarHostState()) }
    var menuFor by remember { mutableStateOf<ActivePlayable?>(null) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            QueueActions(coordinator, current, QueueText.after(queue, current), changes)
            QueueRows(coordinator, queue, now, list, changes) { menuFor = it }
        }
        SnackbarHost(changes.bar, Modifier.align(Alignment.BottomCenter)) { data ->
            Snackbar(
                snackbarData = data,
                shape = RoundedCornerShape(12.dp),
                containerColor = SoulSyncColors.CardRaised,
                contentColor = Color.White,
                actionColor = LocalLit.current ?: SoulSyncColors.AccentLight,
            )
        }
    }
    menuFor?.let { item ->
        QueueRowMenu(item, isNext = QueueText.after(queue, current).firstOrNull()?.row == item.row, changes) { menuFor = null }
    }
}

/** says why a song couldn't be queued */
@Composable
internal fun QueueNotices(coordinator: PlaybackCoordinator) {
    val context = LocalContext.current
    val line = coordinator.queueNotice ?: return
    LaunchedEffect(line) {
        Toast.makeText(context.applicationContext, line, Toast.LENGTH_SHORT).show()
        coordinator.queueNotice = null
    }
}

/** what's done to the whole list; on a cast device, why there is nothing to do */
@Composable
private fun QueueActions(coordinator: PlaybackCoordinator, current: ActivePlayable, upcoming: List<ActivePlayable>, changes: QueueChanges) {
    if (coordinator.queueOnCast) {
        Text(
            text = QueueText.onCast(coordinator.castMusicOn),
            color = SoulSyncColors.TextSecondary,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        )
        return
    }
    roomHere()?.let {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 10.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(RoomText.queue(it.party), color = SoulSyncColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
            QueuePill("The room") { ListenTogether.open = true }
        }
        return
    }
    val dj by MusicQueue.dj.collectAsState()
    var picking by remember { mutableStateOf(false) }
    if (picking) DjSheet(coordinator, onDismiss = { picking = false })
    val fits = DjText.fits(current)
    if (coordinator.queueAway != null || (upcoming.isEmpty() && !fits)) return
    // one line that scrolls: on a small phone a second one left room for one song
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (fits) QueuePill(dj.mode?.name ?: "DJ", Icons.Default.Headphones, on = dj.mode != null) { picking = true }
        if (QueueText.canOrder(upcoming)) {
            QueuePill(if (coordinator.orderingQueue) "Ordering…" else "Order by sound") { changes.orderBySound() }
        }
        if (upcoming.isNotEmpty()) QueuePill("Clear what's next") { changes.clear() }
    }
}

@Composable
internal fun QueuePill(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, on: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(999.dp)
    val lit = LocalLit.current ?: SoulSyncColors.Accent
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(shape)
            .background(if (on) lit.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.10f))
            .border(1.dp, if (on) lit.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.16f), shape)
            .dpadFocusable(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = Color.White, modifier = Modifier.size(15.dp))
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun QueueRows(
    coordinator: PlaybackCoordinator,
    queue: List<ActivePlayable>,
    now: String,
    list: LazyListState,
    changes: QueueChanges,
    onMenu: (ActivePlayable) -> Unit,
) {
    val clips by MissingSongs.clips.collectAsState()
    val drag = remember(list) { QueueDrag(list) }
    val playing by rememberUpdatedState(now)
    val latest by rememberUpdatedState(queue)
    val edge = with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.toPx() }
    LaunchedEffect(drag.row) { drag.follow(edge, most = edge / 6f) { playing } }
    val shown = if (drag.row != null) drag.queue else queue
    val playingAt = shown.indexOfFirst { it.row == now }
    val editable = roomHere()?.party?.steers ?: coordinator.queueEditable
    val places = remember(shown) { shown.withIndex().associate { (i, q) -> q.row to i } }
    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        queueRows(shown) { item ->
            val isCurrent = item.row == now
            val ahead = (places[item.row] ?: -1) > playingAt
            val held = drag.row == item.row
            SwipeAway(
                enabled = editable && !isCurrent,
                onGone = { changes.remove(item) },
                modifier = if (held) Modifier.heldRow(drag) else Modifier.animateItem(),
            ) {
                QueueRow(
                    item = item,
                    isCurrent = isCurrent,
                    clips = clips,
                    onClick = { coordinator.playFromQueue(item.row) },
                    onLongClick = if (editable && !isCurrent) ({ onMenu(item) }) else null,
                    modifier = if (editable && ahead) Modifier.moveActions(item, changes) else Modifier,
                ) {
                    if (editable && !isCurrent) {
                        IconButton(onClick = { onMenu(item) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Default.MoreHoriz, contentDescription = "More actions", tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                    if (editable && ahead) {
                        QueueHandle(
                            onLift = { drag.lift(item.row, latest) },
                            onDrag = { drag.drag(it, playing) },
                            onDrop = { drag.drop()?.let { (row, above) -> changes.drop(row, above) } },
                        )
                    }
                }
            }
        }
    }
}

/** a swipe to the left takes the song out. to the right it's the page's own: back to the cover */
@Composable
internal fun SwipeAway(enabled: Boolean, onGone: () -> Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    val shift = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val gone by rememberUpdatedState(onGone)
    Box(modifier) {
        if (enabled && shift.value < 0f) {
            Icon(
                Icons.Default.DeleteOutline,
                contentDescription = null,
                tint = SoulSyncColors.TextSecondary,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 14.dp).size(20.dp),
            )
        }
        Box(
            Modifier
                .graphicsLayer { translationX = shift.value }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var at = 0f
                        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                            if (over < 0f) {
                                change.consume()
                                at = over
                            }
                        } ?: return@awaitEachGesture
                        scope.launch { shift.snapTo(at) }
                        val whole = horizontalDrag(start.id) { change ->
                            at = (at + change.positionChange().x).coerceAtMost(0f)
                            change.consume()
                            scope.launch { shift.snapTo(at) }
                        }
                        scope.launch {
                            if (whole && QueueDragRules.gone(at, size.width)) {
                                shift.animateTo(-size.width.toFloat(), tween(140))
                                if (gone()) return@launch
                            }
                            shift.animateTo(0f)
                        }
                    }
                },
        ) { content() }
    }
}

/** for a screen reader, which can't drag */
private fun Modifier.moveActions(item: ActivePlayable, changes: QueueChanges): Modifier = semantics {
    customActions = listOf(
        CustomAccessibilityAction("Move up") { changes.up(item) },
        CustomAccessibilityAction("Move down") { changes.down(item) },
    )
}

@Composable
internal fun QueueHandle(onLift: () -> Unit, onDrag: (Float) -> Unit, onDrop: () -> Unit) {
    val lift by rememberUpdatedState(onLift)
    val move by rememberUpdatedState(onDrag)
    val drop by rememberUpdatedState(onDrop)
    var held by remember { mutableStateOf(false) }
    // its song started playing, or the page went, under the finger
    DisposableEffect(Unit) { onDispose { if (held) drop() } }
    Box(
        modifier = Modifier
            .size(34.dp)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        held = true
                        lift()
                    },
                    onDragEnd = {
                        held = false
                        drop()
                    },
                    onDragCancel = {
                        held = false
                        drop()
                    },
                ) { change, by ->
                    change.consume()
                    move(by.y)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.DragHandle, contentDescription = "Drag to move", tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun QueueRowMenu(item: ActivePlayable, isNext: Boolean, changes: QueueChanges, onDismiss: () -> Unit) {
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 24.dp)) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(item.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(MissingPlays.line(item), color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!isNext) {
                ContextMenuRow(icon = Icons.AutoMirrored.Filled.PlaylistPlay, label = "Play next") {
                    onDismiss()
                    changes.next(item)
                }
            }
            ContextMenuRow(icon = Icons.Default.DeleteOutline, label = "Remove") {
                onDismiss()
                changes.remove(item)
            }
        }
    }
}
