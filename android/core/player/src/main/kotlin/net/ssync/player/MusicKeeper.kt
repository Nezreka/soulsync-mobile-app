package net.ssync.player

import android.content.SharedPreferences
import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import net.ssync.network.VisitPaths
import okhttp3.Call

/** the profile's music switches as the playback service reads them: the app
 *  writes them when the settings load or change. missing: an older server */
object MusicPrefs {
    const val FILE = "soulsync_player_device_prefs"
    const val KEEP_GOING = "keep_music_going"

    fun write(prefs: SharedPreferences, settings: PlayerSettings) {
        prefs.edit().putBoolean(KEEP_GOING, settings.keepMusicGoing == true).apply()
    }
}

/** the songs kept on this device: the app's downloads, for the songs the
 *  service queues itself. nothing here when only the service runs (a car) */
object SongFiles {
    @Volatile var find: (songId: String) -> String? = { null }
}

/** a library song as the player plays it: the shape the app queues too (PlaybackCoordinator) */
internal fun songItem(
    base: String,
    id: Int,
    title: String?,
    artist: String?,
    albumId: Int?,
    marks: Bundle.() -> Unit = {},
): MediaItem {
    val url = SongFiles.find("$id").takeIf { VisitPaths.friendId(base) == null } ?: "$base/api/player/stream/track/$id"
    val cover = albumId?.let { PlayerArtwork(base).albumArtwork(it) }
    val extras = Bundle().apply {
        putString(QueueMarks.TYPE, "track")
        putString(QueueMarks.STREAM, url)
        albumId?.let { putString(QueueMarks.PARENT, "$it") }
        cover?.let { putString(QueueMarks.ART, it) }
        marks()
    }
    val meta = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artist)
        .setIsPlayable(true)
        .setIsBrowsable(false)
        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        .setExtras(extras)
        .apply { PlayerArtwork.full(cover)?.let { runCatching { setArtworkUri(android.net.Uri.parse(it)) } } }
        .build()
    return MediaItem.Builder()
        .setMediaId("$id")
        .setUri(url)
        .setCustomCacheKey(VisitPaths.itemKey("track", "$id", url))
        .setMediaMetadata(meta)
        .build()
}

/**
 * keeps the music going (KeepGoing says when and with what). in the service and
 * not the page, so it goes on with the screen off and from the car. one try for
 * each song that plays, and no answer changes nothing: offline, a queue of
 * downloads ends where it ends.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class MusicKeeper(
    private val player: ExoPlayer,
    private val http: Call.Factory,
    private val scope: CoroutineScope,
    private val prefs: SharedPreferences,
    private val homeBase: suspend () -> String?,
) : Player.Listener {
    /** the songs played so far, counted; [asked]: the one it asked from last */
    private var run = 0
    private var asked = -1
    private var asking: Job? = null
    /** the last song wouldn't play and nothing came after it: go on when something does */
    var stuck = false

    // held here: the preferences only keep a weak hold on their listeners
    private val switched = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == MusicPrefs.KEEP_GOING) {
            asked = -1
            look()
        }
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(switched)
    }

    fun release() = prefs.unregisterOnSharedPreferenceChangeListener(switched)

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        run++
        stuck = false
        look()
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) look()
    }

    override fun onRepeatModeChanged(repeatMode: Int) = look()

    private fun look() {
        if (asked == run || player.mediaItemCount == 0) return
        val ahead = walk(KeepGoing.AHEAD + 1) { player.currentTimeline.getNextWindowIndex(it, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled) }
        if (ahead.size > KeepGoing.AHEAD) return
        val at = player.currentMediaItemIndex
        val now = player.getMediaItemAt(at)
        val before = walk(KeepGoing.SEEDS * 4) { player.currentTimeline.getPreviousWindowIndex(it, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled) }
        val ask = KeepGoing.ask(
            queue = queue(),
            played = (listOf(at) + before).map { song(player.getMediaItemAt(it)) },
            ahead = ahead.map { song(player.getMediaItemAt(it)) },
            repeating = player.repeatMode != Player.REPEAT_MODE_OFF,
            wanted = prefs.getBoolean(MusicPrefs.KEEP_GOING, false),
        ) ?: return
        asked = run
        asking?.cancel()
        asking = scope.launch {
            val base = SongPlaysClient.baseOf(now.localConfiguration?.uri?.toString().orEmpty()) ?: homeBase() ?: return@launch
            val client = MusicNextClient(base, http)
            when (ask) {
                is KeepGoing.Ask.Like -> goOn(ask, now, base, client)
                is KeepGoing.Ask.Shuffle -> shuffleOn(ask, now, base, client)
            }
        }
    }

    private suspend fun goOn(ask: KeepGoing.Ask.Like, now: MediaItem, base: String, client: MusicNextClient) {
        val radio = client.radio(ask.from, ask.recent, ask.exclude).orNull() ?: return
        if (!stillOn(now) || player.repeatMode != Player.REPEAT_MODE_OFF) return
        val from = now.mediaMetadata.extras
        append(
            KeepGoing.fresh(queue(), radio.tracks).map { t ->
                songItem(base, t.id, t.title, t.artist, t.albumId) {
                    putString(QueueMarks.ADDED, ask.added)
                    // from a playlist whose plays don't count, these don't either
                    from?.getInt(QueueMarks.PLAYLIST, 0)?.takeIf { it > 0 }?.let { putInt(QueueMarks.PLAYLIST, it) }
                    from?.getString(QueueMarks.MIX)?.let { putString(QueueMarks.MIX, it) }
                }
            },
        )
    }

    private suspend fun shuffleOn(ask: KeepGoing.Ask.Shuffle, now: MediaItem, base: String, client: MusicNextClient) {
        val batch = client.moreShuffled(ask.spot).orNull() ?: return
        if (!stillOn(now)) return
        val spot = QueueMarks.write(batch.spot)
        append(
            KeepGoing.apart(queue(), batch.songs).map { s ->
                songItem(base, s.id, s.title, s.artistName, s.albumId) { putString(QueueMarks.SHUFFLE, spot) }
            },
        )
        // what played long ago leaves the queue. shuffled again, the places don't say what played
        val old = KeepGoing.toTrim(player.currentMediaItemIndex)
        if (old > 0 && !player.shuffleModeEnabled) player.removeMediaItems(0, old)
    }

    /** the queue it was asked for: the song is still in it, and it still runs out */
    private fun stillOn(now: MediaItem): Boolean =
        (0 until player.mediaItemCount).any { player.getMediaItemAt(it) == now } &&
            walk(KeepGoing.AHEAD + 1) { player.currentTimeline.getNextWindowIndex(it, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled) }.size <= KeepGoing.AHEAD

    private fun append(items: List<MediaItem>) {
        if (items.isEmpty()) return
        val from = player.mediaItemCount
        val order = if (player.shuffleModeEnabled) shuffledOrder() else null
        val ranOut = player.playWhenReady && (stuck || player.playbackState == Player.STATE_ENDED)
        player.addMediaItems(items)
        // shuffled, new songs land anywhere, mostly before the one playing: they go last
        if (order != null) {
            val all = order + (from until from + items.size)
            player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(all.toIntArray(), System.nanoTime()))
        }
        // it ran out while the answer was on its way: on with the first of them
        if (ranOut && player.hasNextMediaItem()) {
            stuck = false
            player.seekToNextMediaItem()
            player.prepare()
            player.play()
        }
    }

    private fun shuffledOrder(): List<Int> = buildList {
        val timeline = player.currentTimeline
        var i = timeline.getFirstWindowIndex(true)
        while (i != C.INDEX_UNSET) {
            add(i)
            i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true)
        }
    }

    private fun walk(most: Int, step: (Int) -> Int): List<Int> = buildList {
        var i = step(player.currentMediaItemIndex)
        while (i != C.INDEX_UNSET && size < most) {
            add(i)
            i = step(i)
        }
    }

    private fun queue(): List<KeepGoing.Song> = (0 until player.mediaItemCount).map { song(player.getMediaItemAt(it)) }

    private fun song(item: MediaItem): KeepGoing.Song {
        val extras = item.mediaMetadata.extras
        return KeepGoing.Song(
            id = item.mediaId,
            type = extras?.getString(QueueMarks.TYPE) ?: "track",
            added = extras?.getString(QueueMarks.ADDED),
            shuffle = QueueMarks.readShuffle(extras?.getString(QueueMarks.SHUFFLE)),
            closed = extras?.getBoolean(QueueMarks.CLOSED) == true ||
                VisitPaths.friendId(item.localConfiguration?.uri?.toString()) != null,
        )
    }
}
