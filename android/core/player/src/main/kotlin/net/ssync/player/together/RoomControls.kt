package net.ssync.player.together

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import net.ssync.player.libraryNumber

/**
 * between the player and everything that presses its buttons: the app, the
 * lock screen, a headset, a car. in a listening party those go to the room
 * (RoomKeeper), which moves the player itself. out of one nothing changes.
 */
@OptIn(UnstableApi::class)
internal class RoomControls(private val player: Player) : ForwardingPlayer(player) {
    /** true: it was for the room */
    private fun room(does: suspend RoomKeeper.() -> Unit): Boolean {
        if (!ListeningRooms.on) return false
        ListeningRooms.tell(does)
        return true
    }

    private fun same() = room { sameForEveryone() }

    override fun play() { if (!room { resume() }) super.play() }
    override fun pause() { if (!room { pause() }) super.pause() }
    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (!room { if (playWhenReady) resume() else pause() }) super.setPlayWhenReady(playWhenReady)
    }

    override fun seekTo(positionMs: Long) { if (!room { seek(positionMs / 1000.0) }) super.seekTo(positionMs) }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        if (!goes(mediaItemIndex, positionMs)) super.seekTo(mediaItemIndex, positionMs)
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        if (!goes(mediaItemIndex, C.TIME_UNSET)) super.seekToDefaultPosition(mediaItemIndex)
    }

    /** a play button on a queue that's over asks for this first: the room says where it goes on */
    override fun seekToDefaultPosition() { if (!ListeningRooms.on) super.seekToDefaultPosition() }

    private fun goes(place: Int, ms: Long): Boolean {
        if (!ListeningRooms.on) return false
        val song = place.takeIf { it in 0 until player.mediaItemCount }?.let { player.getMediaItemAt(it).roomSong() }
        return when {
            place == player.currentMediaItemIndex && ms != C.TIME_UNSET -> room { seek(ms / 1000.0) }
            song != null -> room { jump(song) }
            else -> true
        }
    }

    override fun seekBack() { if (!room { seek((player.currentPosition - seekBackIncrement) / 1000.0) }) super.seekBack() }
    override fun seekForward() { if (!room { seek((player.currentPosition + seekForwardIncrement) / 1000.0) }) super.seekForward() }
    override fun seekToNext() { if (!room { next() }) super.seekToNext() }
    override fun seekToNextMediaItem() { if (!room { next() }) super.seekToNextMediaItem() }
    override fun seekToPrevious() { if (!room { previous() }) super.seekToPrevious() }
    override fun seekToPreviousMediaItem() { if (!room { previous() }) super.seekToPreviousMediaItem() }

    override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) { if (!same()) super.setShuffleModeEnabled(shuffleModeEnabled) }
    override fun setRepeatMode(repeatMode: Int) { if (!same()) super.setRepeatMode(repeatMode) }
    override fun setPlaybackSpeed(speed: Float) { if (!same()) super.setPlaybackSpeed(speed) }
    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        if (!same()) super.setPlaybackParameters(playbackParameters)
    }

    /** the player is closed: out of the room, and quiet */
    override fun stop() {
        room { leave() }
        super.stop()
    }

    // ── songs picked in a car or by voice. the app's own go through ListeningRooms.add ──

    private fun adds(items: List<MediaItem>, where: RoomWhere): Boolean = room {
        val name = items.firstOrNull()?.mediaMetadata?.title?.toString()?.takeIf { items.size == 1 }
        add(items.mapNotNull(::libraryNumber), where, name ?: "${items.size} songs")
    }

    override fun setMediaItem(mediaItem: MediaItem) = setMediaItems(listOf(mediaItem))
    override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) = setMediaItems(listOf(mediaItem), 0, startPositionMs)
    override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) = setMediaItems(listOf(mediaItem), resetPosition)
    override fun setMediaItems(mediaItems: List<MediaItem>) { if (!adds(mediaItems, RoomWhere.NOW)) super.setMediaItems(mediaItems) }
    override fun setMediaItems(mediaItems: List<MediaItem>, resetPosition: Boolean) {
        if (!adds(mediaItems, RoomWhere.NOW)) super.setMediaItems(mediaItems, resetPosition)
    }

    override fun setMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
        if (!adds(mediaItems.drop(startIndex.coerceAtLeast(0)), RoomWhere.NOW)) super.setMediaItems(mediaItems, startIndex, startPositionMs)
    }

    override fun addMediaItem(mediaItem: MediaItem) = addMediaItems(listOf(mediaItem))
    override fun addMediaItem(index: Int, mediaItem: MediaItem) = addMediaItems(index, listOf(mediaItem))
    override fun addMediaItems(mediaItems: List<MediaItem>) { if (!adds(mediaItems, RoomWhere.END)) super.addMediaItems(mediaItems) }
    override fun addMediaItems(index: Int, mediaItems: List<MediaItem>) {
        val next = index == player.currentMediaItemIndex + 1 && index < player.mediaItemCount
        if (!adds(mediaItems, if (next) RoomWhere.NEXT else RoomWhere.END)) super.addMediaItems(index, mediaItems)
    }

    override fun removeMediaItem(index: Int) = removeMediaItems(index, index + 1)
    override fun removeMediaItems(fromIndex: Int, toIndex: Int) { if (!ListeningRooms.on) super.removeMediaItems(fromIndex, toIndex) }
    override fun moveMediaItem(currentIndex: Int, newIndex: Int) { if (!ListeningRooms.on) super.moveMediaItem(currentIndex, newIndex) }
    override fun moveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int) {
        if (!ListeningRooms.on) super.moveMediaItems(fromIndex, toIndex, newIndex)
    }

    override fun replaceMediaItem(index: Int, mediaItem: MediaItem) { if (!ListeningRooms.on) super.replaceMediaItem(index, mediaItem) }
    override fun replaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: List<MediaItem>) {
        if (!ListeningRooms.on) super.replaceMediaItems(fromIndex, toIndex, mediaItems)
    }

    override fun clearMediaItems() {
        room { leave() }
        super.clearMediaItems()
    }
}
