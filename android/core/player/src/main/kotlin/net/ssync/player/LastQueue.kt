package net.ssync.player

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.ssync.network.VisitPaths
import net.ssync.storage.PairedServerRecord

/**
 * the queue is still there after the app was closed or the phone went off:
 * paused, where it was, shuffled as it was. play on the headphones, in the car
 * or on the widget goes on with it without the app being opened. on phones; a
 * tv turned on for a film doesn't want last week's song on it.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalCoroutinesApi::class)
internal class LastQueue(
    private val player: ExoPlayer,
    private val shelf: QueueShelf,
    private val scope: CoroutineScope,
    private val server: suspend () -> PairedServerRecord?,
    /** it plays again: what waited for that can go on */
    private val woke: () -> Unit,
) : Player.Listener {
    /** brought back and not played yet: shown, but nothing is loaded, asked or told for it */
    var resting = false
        private set

    /** the queue in the player is the one on the shelf */
    var mine = false
        private set

    /** one thing after the other, the last one stays */
    private val desk = Dispatchers.IO.limitedParallelism(1)
    /** the profile it was started with. null: a new one, and nobody looked yet */
    private var owner: String? = null
    private var rows: Set<String> = emptySet()
    /** brought back it has new rows, and the shelf has the old ones until it's written again */
    private var onShelf: Map<String, String> = emptyMap()
    private var writing: Job? = null
    /** the player is about to be given these songs without their order */
    private var shuffle: Pair<List<String>, List<Int>>? = null

    private class Was(
        val profile: String,
        val items: List<MediaItem>,
        val order: List<Int>?,
        val at: Int,
        val spot: SavedSpot?,
        val names: Map<String, String>,
    )

    /** until the scope ends: how far the song is, for a phone that goes off without a word */
    fun follow() = scope.launch {
        while (isActive) {
            delay(SPOT_EVERY_MS)
            if (player.isPlaying) spot()
        }
    }

    /** the last queue into an empty player */
    fun back() = scope.launch {
        val was = load() ?: return@launch
        if (player.mediaItemCount == 0) put(was)
    }

    /** another profile, or home from a friend: its own last queue. one that was played goes on */
    fun moved() = scope.launch {
        // the app may just have told the player to stop, and that takes its own way here
        delay(MOVED_AFTER_MS)
        if (player.mediaItemCount > 0 && !resting) return@launch
        val was = load()
        if (player.mediaItemCount > 0 && !resting) return@launch
        if (was != null) put(was) else drop()
    }

    /** it stops now but isn't done with: it stays on the shelf */
    fun setAside() {
        writing?.cancel()
        mine = false
    }

    /** nothing is paired any more */
    fun forget() {
        setAside()
        if (resting) drop()
    }

    private fun drop() {
        setAside()
        resting = false
        player.stop()
        player.clearMediaItems()
    }

    /** play was pressed with nothing in the player. null: nothing to go on with */
    suspend fun again(): MediaSession.MediaItemsWithStartPosition? {
        val was = if (player.mediaItemCount == 0) load() else null
        if (player.mediaItemCount > 0) {
            // back() was faster
            val items = items()
            if (player.shuffleModeEnabled) shuffle = items.map(MusicQueue::rowOf) to player.playOrder()
            return MediaSession.MediaItemsWithStartPosition(items, player.currentMediaItemIndex, player.currentPosition.coerceAtLeast(0))
        }
        if (was == null) return null
        take(was)
        was.order?.let { shuffle = was.items.map(MusicQueue::rowOf) to it }
        player.repeatMode = was.spot?.repeat ?: Player.REPEAT_MODE_OFF
        return MediaSession.MediaItemsWithStartPosition(was.items, was.at, was.spot?.positionMs ?: 0)
    }

    private fun take(was: Was) {
        resting = true
        mine = true
        owner = was.profile
        rows = was.items.mapTo(HashSet(), MusicQueue::rowOf)
        onShelf = was.names
    }

    private fun put(was: Was) {
        take(was)
        // a play button with nothing to play leaves the player wanting to
        player.stop()
        player.playWhenReady = false
        player.repeatMode = was.spot?.repeat ?: Player.REPEAT_MODE_OFF
        player.setMediaItems(was.items, was.at, was.spot?.positionMs ?: 0)
        player.shuffleModeEnabled = was.order != null
        was.order?.let { player.setShuffleOrder(QueueOrder(it)) }
        // as it's written already
        writing?.cancel()
    }

    private suspend fun load(): Was? = withContext(desk) {
        runCatching {
            val record = server() ?: return@runCatching null
            val text = shelf.songs(record.profileId) ?: return@runCatching null
            val base = record.lastWorkingBaseUrl.trimEnd('/')
            val queue = SavedQueue.read(text, base) ?: return@runCatching null
            val spot = shelf.spot(record.profileId)?.let(SavedSpot::read)?.takeIf { queue.at(it.row) >= 0 }
            val at = spot?.let { queue.at(it.row) } ?: queue.order?.firstOrNull() ?: 0
            val new = queue.renewed()
            val items = new.songs.mapIndexed { i, song -> song.item(base, spot?.durationMs?.takeIf { i == at && it > 0 }) }
            Was(record.profileId, items, queue.order, at, spot, new.namesIn(queue))
        }.getOrNull()
    }

    private fun items(): List<MediaItem> = (0 until player.mediaItemCount).map(player::getMediaItemAt)

    // ── following the player ──

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (reason != Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) return
        val now = items().map(MusicQueue::rowOf)
        val order = shuffle?.takeIf { it.first == now }?.second
        shuffle = null
        if (now.isEmpty()) return emptied()
        if (now.none { it in rows }) {
            // another queue
            owner = null
            resting = false
            mine = SavedQueue.worth(listOfNotNull(player.currentMediaItem?.saved()))
        }
        rows = now.toHashSet()
        if (order != null) {
            player.shuffleModeEnabled = true
            player.setShuffleOrder(QueueOrder(order))
        }
        write()
    }

    /** stopped by somebody: it's not there the next time either */
    private fun emptied() {
        writing?.cancel()
        rows = emptySet()
        resting = false
        val who = owner
        if (mine) scope.launch(desk) { runCatching { (who ?: server()?.profileId)?.let(shelf::clear) } }
        mine = false
        owner = null
    }

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = write()
    override fun onRepeatModeChanged(repeatMode: Int) = spot()
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = spot()

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) spot()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady) wake() else spot()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState != Player.STATE_IDLE) wake()
        if (playbackState == Player.STATE_ENDED) spot()
    }

    private fun wake() {
        if (!resting || player.mediaItemCount == 0) return
        resting = false
        woke()
    }

    /** the songs, once they stopped changing: a drag through the queue is many changes */
    private fun write() {
        writing?.cancel()
        writing = scope.launch {
            delay(WRITE_AFTER_MS)
            val items = items()
            val now = MusicQueue.rowOf(player.currentMediaItem)
            val order = if (player.shuffleModeEnabled) player.playOrder() else null
            val had = owner
            val who = withContext(desk) {
                runCatching {
                    val songs = items.map { it.saved() }
                    if (MusicQueue.guest || !SavedQueue.worth(songs)) return@runCatching null
                    val record = server() ?: return@runCatching null
                    val bases = (listOf(record.lastWorkingBaseUrl) + record.candidateAddresses.map { it.url }).map { it.trimEnd('/') }.distinct()
                    val profile = had ?: record.profileId
                    shelf.putSongs(profile, SavedQueue(songs, order).cut(now).write(bases))
                    profile
                }.getOrNull()
            }
            mine = who != null
            owner = who ?: had
            if (who != null) onShelf = emptyMap()
            spot()
        }
    }

    private fun spot() {
        val who = owner ?: return
        val song = player.currentMediaItem ?: return
        if (!mine) return
        // heard to the end: the next time it's from the top
        val done = player.playbackState == Player.STATE_ENDED
        val row = if (done) player.playOrder().firstOrNull()?.let(player::getMediaItemAt) else song
        val length = if (done) 0L else player.duration.takeIf { it > 0 } ?: song.mediaMetadata.durationMs ?: 0L
        val name = MusicQueue.rowOf(row)
        val spot = SavedSpot(onShelf[name] ?: name, if (done) 0L else player.currentPosition.coerceAtLeast(0), length, player.repeatMode)
        scope.launch(desk) { runCatching { shelf.putSpot(who, spot.write()) } }
    }

    private companion object {
        const val WRITE_AFTER_MS = 1_500L
        const val SPOT_EVERY_MS = 10_000L
        const val MOVED_AFTER_MS = 400L
    }
}

@Suppress("DEPRECATION") // the typed ones ask for the kind first, and this wants to know it
internal fun MediaItem.saved(): SavedSong {
    val extras = mediaMetadata.extras ?: Bundle.EMPTY
    return SavedSong(
        id = mediaId,
        uri = localConfiguration?.uri?.toString().orEmpty(),
        key = localConfiguration?.customCacheKey,
        title = mediaMetadata.title?.toString(),
        artist = mediaMetadata.artist?.toString(),
        cover = mediaMetadata.artworkUri?.toString(),
        marks = extras.keySet().mapNotNull { name ->
            extras.get(name)?.takeIf { it is String || it is Int || it is Long || it is Boolean }?.let { name to it }
        }.toMap(),
    )
}

/** as the player plays it. downloaded or deleted since: from where it is now */
internal fun SavedSong.item(base: String, durationMs: Long? = null): MediaItem {
    val library = id.toIntOrNull() != null && (marks[QueueMarks.TYPE] ?: "track") == "track" && VisitPaths.friendId(uri) == null
    val url = when {
        !library -> uri
        else -> SongFiles.find(id) ?: uri.takeIf { !it.startsWith("file:") } ?: "$base/api/player/stream/track/$id"
    }
    val extras = Bundle()
    marks.forEach { (name, value) ->
        when (value) {
            is String -> extras.putString(name, value)
            is Int -> extras.putInt(name, value)
            is Long -> extras.putLong(name, value)
            is Boolean -> extras.putBoolean(name, value)
        }
    }
    if (QueueMarks.STREAM in marks) extras.putString(QueueMarks.STREAM, url)
    val meta = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artist)
        .setIsPlayable(true)
        .setIsBrowsable(false)
        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        .setDurationMs(durationMs)
        .setExtras(extras)
        .apply { cover?.let { setArtworkUri(Uri.parse(it)) } }
        .build()
    return MediaItem.Builder().setMediaId(id).setUri(url).setCustomCacheKey(key).setMediaMetadata(meta).build()
}
