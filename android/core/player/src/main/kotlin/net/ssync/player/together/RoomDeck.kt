package net.ssync.player.together

import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.abs
import net.ssync.network.VisitPaths
import net.ssync.player.MusicQueue
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlayerArtwork
import net.ssync.player.QueueMarks
import net.ssync.player.QueueRows
import net.ssync.player.libraryNumber

/** the song's number in the listening party it came from, null for anything else */
fun MediaItem.roomSong(): Int? = mediaMetadata.extras?.getInt(QueueMarks.ROOM, 0)?.takeIf { it > 0 }

/** a room's songs as the player plays them: from [api]'s server, or from the phone when it's downloaded */
internal class RoomItems(private val api: PlayerApiClient, private val local: (Int) -> String?) {
    fun url(song: PartySong): String = local(song.trackId ?: 0) ?: api.streamUrl("track", "${song.trackId}")

    /** [like]: the same song playing here already. with its address and its row it plays on */
    fun of(song: PartySong, like: MediaItem? = null): MediaItem {
        val url = like?.localConfiguration?.uri?.toString() ?: url(song)
        val art = api.artwork.resolve(song.artwork)
        val marks = Bundle().apply {
            putString(QueueMarks.TYPE, "track")
            putString(QueueMarks.ROW, like?.let(MusicQueue::rowOf)?.ifEmpty { null } ?: QueueRows.next())
            putString(QueueMarks.STREAM, url)
            putInt(QueueMarks.ROOM, song.id)
            putBoolean(QueueMarks.CLOSED, true)
            song.albumId?.let { putString(QueueMarks.PARENT, "$it") }
            art?.let { putString(QueueMarks.ART, it) }
        }
        val words = MediaMetadata.Builder().setTitle(song.title).setArtist(song.artist).setExtras(marks)
        art?.let { words.setArtworkUri(Uri.parse(PlayerArtwork.full(it) ?: it)) }
        return MediaItem.Builder()
            .setMediaId("${song.trackId}")
            .setUri(url)
            .setCustomCacheKey(like?.localConfiguration?.customCacheKey ?: VisitPaths.itemKey("track", "${song.trackId}", url))
            .setMediaMetadata(words.build())
            .build()
    }
}

/** the service's player as a room uses it. on the main thread */
@OptIn(UnstableApi::class)
internal class RoomDeck(private val player: ExoPlayer, private val items: () -> RoomItems) : RoomPlayer {
    override fun now(): RoomPlayer.Now {
        val state = when (player.playbackState) {
            Player.STATE_IDLE -> RoomState.IDLE
            Player.STATE_ENDED -> RoomState.ENDED
            else -> when {
                !player.playWhenReady -> RoomState.PAUSED
                player.isPlaying -> RoomState.PLAYING
                // also while a call or a voice message has the speaker: it comes back by itself
                else -> RoomState.BUFFERING
            }
        }
        return RoomPlayer.Now(
            song = player.currentMediaItem?.roomSong(),
            state = state,
            seconds = player.currentPosition / 1000.0,
            length = (player.duration.takeIf { it != C.TIME_UNSET } ?: 0L) / 1000.0,
        )
    }

    override fun queue(songs: List<PartySong>, on: PartySong?) {
        // one order for everyone, at one speed
        if (player.shuffleModeEnabled) player.shuffleModeEnabled = false
        if (player.repeatMode != Player.REPEAT_MODE_OFF) player.repeatMode = Player.REPEAT_MODE_OFF
        val make = items()
        val list = songs.filter { it.mayPlay && it.trackId != null }
        val current = player.currentMediaItem
        val was = current?.roomSong()
        val keep = when {
            current == null -> -1
            was != null -> list.indexOfFirst { it.id == was }
            on != null && libraryNumber(current) == on.trackId -> list.indexOfFirst { it.id == on.id }
            else -> -1
        }
        if (keep < 0) {
            val from = songs.indexOf(on).coerceAtLeast(0)
            val start = list.indexOfFirst { songs.indexOf(it) >= from }.coerceAtLeast(0)
            player.playWhenReady = false
            player.setMediaItems(list.map { make.of(it) }, start, 0L)
            player.prepare()
            return
        }
        val at = player.currentMediaItemIndex
        if (was == null) player.replaceMediaItem(at, make.of(list[keep], like = current))
        // only what's different: the next song may be loaded already
        val after = list.drop(keep + 1)
        val had = (at + 1 until player.mediaItemCount).map { player.getMediaItemAt(it).roomSong() }
        val same = after.zip(had).takeWhile { (new, old) -> new.id == old }.size
        if (same < had.size) player.removeMediaItems(at + 1 + same, player.mediaItemCount)
        if (same < after.size) player.addMediaItems(after.drop(same).map { make.of(it) })
        val before = list.take(keep)
        if (before.map { it.id } != (0 until at).map { player.getMediaItemAt(it).roomSong() }) {
            if (at > 0) player.removeMediaItems(0, at)
            if (before.isNotEmpty()) player.addMediaItems(0, before.map { make.of(it) })
        }
    }

    override fun go(song: PartySong, seconds: Double, play: Boolean) {
        val at = (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).roomSong() == song.id } ?: return
        // the server is at another address now (home wifi to mobile data)
        val url = items().url(song)
        if (player.getMediaItemAt(at).localConfiguration?.uri?.toString() != url) player.replaceMediaItem(at, items().of(song))
        rate(1f)
        player.seekTo(at, (seconds * 1000).toLong().coerceAtLeast(0))
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.playWhenReady = play
    }

    override fun pause() = player.pause()

    override fun play() {
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    override fun seek(seconds: Double) = player.seekTo((seconds * 1000).toLong().coerceAtLeast(0))

    override fun rate(rate: Float) {
        val now = player.playbackParameters.speed
        if (now == rate || (rate != 1f && now != 1f && abs(now - rate) < 0.01f)) return
        player.playbackParameters = PlaybackParameters(rate)
    }

    /** the songs without the room's marks: they can be moved and skipped again */
    override fun released() {
        if (player.mediaItemCount == 0) return
        val mine = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }.map { item ->
            val marks = Bundle(item.mediaMetadata.extras ?: Bundle.EMPTY)
            marks.remove(QueueMarks.ROOM)
            marks.remove(QueueMarks.CLOSED)
            item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(marks).build()).build()
        }
        player.replaceMediaItems(0, mine.size, mine)
    }
}
