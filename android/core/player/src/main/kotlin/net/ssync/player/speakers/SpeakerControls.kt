package net.ssync.player.speakers

import androidx.annotation.OptIn
import androidx.media3.common.DeviceInfo
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.max

/**
 * between the player and everything that presses its buttons, while a speaker
 * is on: the volume buttons are the speaker's, a pause and a skip are heard at
 * once, and the time shown is the one that's heard. without one nothing changes.
 */
@OptIn(UnstableApi::class)
internal class SpeakerControls(private val player: Player, scope: CoroutineScope, private val alone: () -> Boolean) : ForwardingPlayer(player) {
    private val listeners = LinkedHashSet<Player.Listener>()
    /** where the sound began that plays now */
    private var from = 0L
    private var told = false

    init {
        player.addListener(object : Player.Listener {
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason != Player.DISCONTINUITY_REASON_INTERNAL) from = if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) 0 else newPosition.positionMs
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (playWhenReady) from = player.currentPosition
            }
        })
        scope.launch {
            Speakers.now.distinctUntilChanged { a, b -> a?.ready == b?.ready && a?.volume == b?.volume && a?.muted == b?.muted && a?.speaker?.id == b?.speaker?.id }.collect { tell() }
        }
    }

    private fun tell() {
        val on = Speakers.on
        if (!on && !told) return
        listeners.toList().forEach {
            if (on != told) {
                it.onAvailableCommandsChanged(availableCommands)
                it.onDeviceInfoChanged(deviceInfo)
            }
            it.onDeviceVolumeChanged(deviceVolume, isDeviceMuted)
        }
        told = on
    }

    override fun addListener(listener: Player.Listener) {
        listeners += listener
        super.addListener(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        listeners -= listener
        super.removeListener(listener)
    }

    // ── the time ──

    private fun heard(at: Long): Long = if (Speakers.on && !isPlayingAd) max(at - Speakers.lagMs, minOf(from, at)) else at
    override fun getCurrentPosition(): Long = heard(super.getCurrentPosition())
    override fun getContentPosition(): Long = heard(super.getContentPosition())

    // ── pause and skip ──

    override fun pause() {
        val back = Speakers.on && alone() && player.isPlaying && Speakers.hush()
        super.pause()
        // what was on its way isn't heard, so it comes again when it goes on
        if (back) super.seekTo(max(0, player.currentPosition - Speakers.lagMs))
    }

    override fun play() {
        Speakers.wake()
        super.play()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) = if (!Speakers.on) super.setPlayWhenReady(playWhenReady) else if (playWhenReady) play() else pause()

    private fun skip(does: () -> Unit) {
        if (Speakers.on && alone() && player.isPlaying) Speakers.hush()
        does()
    }

    override fun seekTo(positionMs: Long) = skip { super.seekTo(positionMs) }
    override fun seekTo(mediaItemIndex: Int, positionMs: Long) = skip { super.seekTo(mediaItemIndex, positionMs) }
    override fun seekToDefaultPosition(mediaItemIndex: Int) = skip { super.seekToDefaultPosition(mediaItemIndex) }
    override fun seekBack() = skip { super.seekBack() }
    override fun seekForward() = skip { super.seekForward() }
    override fun seekToNext() = skip { super.seekToNext() }
    override fun seekToNextMediaItem() = skip { super.seekToNextMediaItem() }
    override fun seekToPrevious() = skip { super.seekToPrevious() }
    override fun seekToPreviousMediaItem() = skip { super.seekToPreviousMediaItem() }
    override fun setMediaItems(mediaItems: List<MediaItem>) = skip { super.setMediaItems(mediaItems) }
    override fun setMediaItems(mediaItems: List<MediaItem>, resetPosition: Boolean) = skip { super.setMediaItems(mediaItems, resetPosition) }
    override fun setMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) =
        skip { super.setMediaItems(mediaItems, startIndex, startPositionMs) }

    // ── the volume ──

    override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().let {
        if (!Speakers.on) it else it.buildUpon().addAll(
            Player.COMMAND_GET_DEVICE_VOLUME, Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS, Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS,
        ).build()
    }

    override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)

    override fun getDeviceInfo(): DeviceInfo =
        if (Speakers.on) DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMinVolume(0).setMaxVolume(100).build() else super.getDeviceInfo()

    override fun getDeviceVolume(): Int = if (Speakers.on) Speakers.now.value?.volume ?: 0 else super.getDeviceVolume()
    override fun isDeviceMuted(): Boolean = if (Speakers.on) Speakers.now.value?.muted == true else super.isDeviceMuted()

    override fun setDeviceVolume(volume: Int, flags: Int) = if (Speakers.on) Speakers.volume(volume) else super.setDeviceVolume(volume, flags)
    override fun increaseDeviceVolume(flags: Int) = turn(STEP) { super.increaseDeviceVolume(flags) }
    override fun decreaseDeviceVolume(flags: Int) = turn(-STEP) { super.decreaseDeviceVolume(flags) }
    override fun setDeviceMuted(muted: Boolean, flags: Int) = if (Speakers.on) Speakers.mute(muted) else super.setDeviceMuted(muted, flags)

    private fun turn(by: Int, usual: () -> Unit) {
        if (!Speakers.on) return usual()
        Speakers.volume((Speakers.now.value?.volume ?: return) + by)
    }

    private companion object {
        /** a press of a volume button. a phone's own has fifteen steps, a speaker is loud long before the last of them */
        const val STEP = 3
    }
}
