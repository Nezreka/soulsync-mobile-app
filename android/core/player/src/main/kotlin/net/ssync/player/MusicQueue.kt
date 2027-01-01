package net.ssync.player

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.ssync.network.VisitPaths

/** the queue as it plays, one after the other */
class QueueShot(val items: List<MediaItem>, val now: Int, val shuffled: Boolean)

/**
 * the music queue for the app's own screens. the playback service runs in the
 * app's process, so an edit is made on the player itself, at once, and the
 * list on screen is the one that plays. on the main thread.
 */
object MusicQueue {
    private val now = MutableStateFlow<QueueShot?>(null)
    /** null: the service isn't up, or its queue is empty */
    val shot: StateFlow<QueueShot?> = now.asStateFlow()

    /** makes the edits; null while the service isn't up */
    var editor: QueueEditor<MediaItem>? = null
        private set

    /** the queue of the last time. null: the service isn't up, or it's a tv */
    internal var last: LastQueue? = null

    /** the queue was brought back and didn't play yet: nobody is listening to it */
    val resting: Boolean get() = last?.resting == true

    private val djNow = MutableStateFlow(DjState())
    /** the DJ: what's on, and what it can do */
    val dj: StateFlow<DjState> = djNow.asStateFlow()

    /** puts songs of its own into the queue; null while the service isn't up */
    var desk: MusicDj? = null
        internal set

    internal fun djShows(state: DjState) {
        djNow.value = state
    }

    /** the profile is a guest's: nothing is kept for the next one */
    @Volatile var guest = false

    /** another profile, or home from a friend's: its own last queue */
    fun moved() {
        last?.moved()
    }

    /** the player is told to stop, but the queue is wanted again later */
    fun setAside() {
        last?.setAside()
    }

    /** this phone isn't paired any more */
    fun forget(context: android.content.Context) {
        last?.forget()
        val shelf = QueueShelf(java.io.File(context.filesDir, QueueShelf.DIR))
        val places = PlaceBooks.of(context.applicationContext)
        kotlin.concurrent.thread(isDaemon = true) {
            shelf.clear()
            places.clear()
        }
    }

    internal fun open(with: QueueEditor<MediaItem>) {
        editor = with
    }

    internal fun show(shot: QueueShot?) {
        now.value = shot
    }

    internal fun close() {
        editor = null
        last = null
        desk = null
        now.value = null
        djNow.value = DjState()
    }

    fun rowOf(item: MediaItem?): String = item?.mediaMetadata?.extras?.getString(QueueMarks.ROW).orEmpty()

    /** [item] with a row of its own; [taken]: the rows there are */
    internal fun withRow(item: MediaItem, taken: Set<String> = emptySet()): MediaItem {
        val row = rowOf(item)
        if (row.isNotEmpty() && row !in taken) return item
        val extras = android.os.Bundle(item.mediaMetadata.extras ?: android.os.Bundle.EMPTY)
        extras.putString(QueueMarks.ROW, QueueRows.next())
        return item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build()).build()
    }
}

/** the service's player as the queue editor works on it, and as the screens see it */
@androidx.annotation.OptIn(UnstableApi::class)
internal class MusicDeck(private val player: ExoPlayer, private val keeper: () -> MusicKeeper?) : QueueDeck<MediaItem>, Player.Listener {
    /** the rows of the queue shown last: any other row is new */
    private var known: Set<String> = emptySet()
    private var byRow: Map<String, MediaItem>? = null
    private var busy = false

    init {
        player.setShuffleOrder(QueueOrder(emptyList()))
    }

    override fun look(): PlayQueue? {
        val count = player.mediaItemCount
        if (count == 0) return null
        val list = (0 until count).map(::rowAt)
        val order = if (player.shuffleModeEnabled) player.playOrder().map(list::get) else list
        return PlayQueue(list, order, list[player.currentMediaItemIndex], player.shuffleModeEnabled)
    }

    private fun rowAt(i: Int): String = MusicQueue.rowOf(player.getMediaItemAt(i)).ifEmpty { "at $i" }

    override fun item(row: String): MediaItem? = (byRow ?: rows().also { byRow = it })[row]

    private fun rows(): Map<String, MediaItem> = (0 until player.mediaItemCount).associate { rowAt(it) to player.getMediaItemAt(it) }

    override fun remove(from: Int, to: Int) = player.removeMediaItems(from, to)
    override fun move(from: Int, to: Int) = player.moveMediaItem(from, to)
    override fun put(at: Int, items: List<MediaItem>) = player.addMediaItems(at, items)
    override fun swap(from: Int, to: Int, items: List<MediaItem>) = player.replaceMediaItems(from, to, items)
    override fun order(places: List<Int>) = player.setShuffleOrder(QueueOrder(places))
    override fun cleared(rows: Set<String>) {
        keeper()?.cleared(rows)
        MusicQueue.desk?.cleared()
    }

    override fun moved(row: String) {
        MusicQueue.desk?.moved(row)
    }

    override fun together(steps: () -> Unit) {
        busy = true
        keeper()?.wait = true
        try {
            steps()
        } finally {
            busy = false
            keeper()?.wait = false
        }
        show()
        keeper()?.edited()
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        byRow = null
        if (busy || reason != Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) return
        settle()
        show()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (!busy) show()
    }

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
        // the song playing first, then every other one: media3's order skipped the ones before it
        if (shuffleModeEnabled) player.setShuffleOrder(QueueOrder.startingWith(player.currentMediaItemIndex, player.mediaItemCount))
        show()
    }

    /** songs that came in from outside an edit take the place they were meant for */
    private fun settle() {
        val q = look() ?: return
        if (q.list.none { it in known }) {
            // a new queue, started in the middle: that song first, the others after it
            if (q.shuffled && q.at > 0) order(QueueOrder.startingWith(player.currentMediaItemIndex, q.list.size).places)
            return
        }
        // the song playing may have changed while "Play next" was on its way
        val next = q.list.filter { it !in known && item(it)?.mediaMetadata?.extras?.getBoolean(QueueMarks.NEXT) == true }
        if (next.isEmpty()) return
        val to = QueueEdits.lead(q, next) ?: return
        make(q, to) { item(it) }
    }

    private fun show() {
        val count = player.mediaItemCount
        val order = if (player.shuffleModeEnabled) player.playOrder() else (0 until count).toList()
        known = (0 until count).mapTo(HashSet(), ::rowAt)
        MusicQueue.show(
            if (count == 0) null
            else QueueShot(order.map(player::getMediaItemAt), order.indexOf(player.currentMediaItemIndex), player.shuffleModeEnabled),
        )
    }
}

/** the places of the list in the order they play */
fun Player.playOrder(): List<Int> = buildList {
    val timeline = currentTimeline
    var i = timeline.getFirstWindowIndex(shuffleModeEnabled)
    while (i != C.INDEX_UNSET) {
        add(i)
        i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, shuffleModeEnabled)
    }
}

/** the places after the one playing, at most [most], as they'll play (repeat aside) */
internal fun Player.placesAhead(most: Int): List<Int> = buildList {
    val timeline = currentTimeline
    if (timeline.isEmpty) return@buildList
    var i = timeline.getNextWindowIndex(currentMediaItemIndex, Player.REPEAT_MODE_OFF, shuffleModeEnabled)
    while (i != C.INDEX_UNSET && size < most) {
        add(i)
        i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, shuffleModeEnabled)
    }
}

/** a radio, a shuffle or "Keep the music going" put it there, at the end. the DJ's songs have a place of their own */
internal fun MediaItem.addedItself(): Boolean = !isPick() &&
    mediaMetadata.extras?.let { it.containsKey(QueueMarks.ADDED) || it.containsKey(QueueMarks.SHUFFLE) } == true

/** the DJ put it there */
internal fun MediaItem.isPick(): Boolean = mediaMetadata.extras?.getString(QueueMarks.ADDED) == QueueMarks.DJ

/** the song's number in this library; a friend's or one that isn't in it has none */
internal fun libraryNumber(item: MediaItem): Int? {
    if ((item.mediaMetadata.extras?.getString(QueueMarks.TYPE) ?: "track") != "track") return null
    if (VisitPaths.friendId(item.localConfiguration?.uri?.toString()) != null) return null
    return item.mediaId.toIntOrNull()
}

internal fun MediaItem.albumSong() = SameAlbum.Song(
    type = mediaMetadata.extras?.getString(QueueMarks.TYPE),
    albumId = mediaMetadata.extras?.getString(QueueMarks.PARENT),
    url = localConfiguration?.uri?.toString(),
)
