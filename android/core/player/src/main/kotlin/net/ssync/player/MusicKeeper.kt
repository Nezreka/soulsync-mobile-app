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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import net.ssync.network.VisitPaths
import net.ssync.player.car.KeptSongs
import okhttp3.Call

/** the profile's music switches as the playback service reads them: the app
 *  writes them when the settings load or change. missing: an older server */
object MusicPrefs {
    const val FILE = "soulsync_player_device_prefs"
    const val KEEP_GOING = "keep_music_going"

    fun write(prefs: SharedPreferences, settings: PlayerSettings) {
        prefs.edit().putBoolean(KEEP_GOING, settings.keepMusicGoing == true)
            .putString(SongSize.PREF_MADE, settings.server.songKbps.joinToString(","))
            .also { LevelRules.write(it, settings) }
            .also { FilmSound.write(it, settings) }
            .also { MyLanguages.write(it, settings) }
            .apply()
    }
}

/** the songs kept on this device: the app's downloads, for the songs the
 *  service queues itself. the app sets [find] once it's open; until then (a
 *  car starts only the service) the list it saved is read */
object SongFiles {
    @Volatile var find: (songId: String) -> String? = { id -> saved?.file(id)?.let { android.net.Uri.fromFile(it).toString() } }
    @Volatile private var saved: KeptSongs? = null

    fun open(context: android.content.Context) {
        if (saved == null) saved = KeptSongs(java.io.File(context.filesDir, CarLibrary.KEPT_DIR))
    }
}

/** a library song as the player plays it: the shape the app queues too (PlaybackCoordinator) */
internal fun songItem(
    base: String,
    id: Int,
    title: String?,
    artist: String?,
    albumId: Int?,
    /** its picture when that's here and not on the server */
    kept: String? = null,
    marks: Bundle.() -> Unit = {},
): MediaItem {
    val url = SongFiles.find("$id").takeIf { VisitPaths.friendId(base) == null } ?: "$base/api/player/stream/track/$id"
    val cover = kept ?: albumId?.let { PlayerArtwork(base).albumArtwork(it) }
    val extras = Bundle().apply {
        putString(QueueMarks.TYPE, "track")
        putString(QueueMarks.STREAM, url)
        albumId?.let { putString(QueueMarks.PARENT, "$it") }
        cover?.let { putString(QueueMarks.ART, it) }
        putString(QueueMarks.ROW, QueueRows.next())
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
 * only the last question counts. a new song tells the queue changed and then
 * that the song did: both asked, and the server picked two radios for one. it
 * waits its turn, so the second is there before the first has left
 */
internal class LastAsk(private val scope: CoroutineScope) {
    private var job: Job? = null

    fun ask(what: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch {
            yield()
            what()
        }
    }

    fun cancel() {
        job?.cancel()
    }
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
    scope: CoroutineScope,
    private val prefs: SharedPreferences,
    private val homeBase: suspend () -> String?,
) : Player.Listener {
    /** the songs played so far, counted; [asked]: the one it asked from last */
    private var run = 0
    private var asked = -1
    private val asking = LastAsk(scope)
    /** the last song wouldn't play and nothing came after it: go on when something does */
    var stuck = false
    /** an edit is being made: it looks once that's done */
    var wait = false
    /** the rows left when what's next was cleared: the shuffle or the radio they came from is over */
    private var over: Set<String> = emptySet()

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

    fun cleared(rows: Set<String>) {
        over = rows
        asking.cancel()
    }

    /** a person changed the queue: with nothing left after this song it may ask once more */
    fun edited() {
        if (player.placesAhead(1).isEmpty()) asked = -1
        look()
    }

    /** the queue from the last time plays again */
    fun woke() = look()

    private fun look() {
        if (wait || asked == run || player.mediaItemCount == 0 || MusicQueue.resting) return
        val ahead = player.placesAhead(KeepGoing.AHEAD + 1)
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
        asking.ask {
            val base = SongPlaysClient.baseOf(now.localConfiguration?.uri?.toString().orEmpty()) ?: homeBase() ?: return@ask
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
            player.placesAhead(KeepGoing.AHEAD + 1).size <= KeepGoing.AHEAD

    private fun append(items: List<MediaItem>) {
        if (items.isEmpty()) return
        val ranOut = player.playWhenReady && (stuck || player.playbackState == Player.STATE_ENDED)
        // they play last, shuffled too (QueueOrder)
        player.addMediaItems(items)
        // it ran out while the answer was on its way: on with the first of them
        if (ranOut && player.hasNextMediaItem()) {
            stuck = false
            player.seekToNextMediaItem()
            player.prepare()
            player.play()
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
        val row = MusicQueue.rowOf(item)
        val song = KeepGoing.Song(
            id = item.mediaId,
            type = extras?.getString(QueueMarks.TYPE) ?: "track",
            added = extras?.getString(QueueMarks.ADDED),
            shuffle = QueueMarks.readShuffle(extras?.getString(QueueMarks.SHUFFLE)),
            queued = QueueRows.number(row),
            closed = extras?.getBoolean(QueueMarks.CLOSED) == true ||
                VisitPaths.friendId(item.localConfiguration?.uri?.toString()) != null,
        )
        return if (row in over) song.leftOver() else song
    }
}
