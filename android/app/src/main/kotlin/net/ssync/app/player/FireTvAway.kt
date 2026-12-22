package net.ssync.app.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import net.ssync.network.isFireTv

/**
 * home pressed (or the tv put to sleep) with a video open on a fire tv. the
 * box has one good video decoder and amazon wants it back at once: an app
 * that keeps it leaves the next one with a black screen. so the video stops
 * there and then, and carries on from the same spot when the app is back.
 *
 * it's done right in the app's stop, not by closing the screen that plays it:
 * the fades those close with don't run off screen, so they'd hold it till the
 * return.
 */
internal object FireTvAway {
    /** the app is off screen, on a fire tv. never true on anything else */
    @Volatile var away: Boolean = false
        internal set
}

/** one video's part of it, kept free of android so it's tested */
internal class AwayVideo(private val stop: () -> Unit, private val back: (wasPlaying: Boolean) -> Unit) {
    private var gone = false
    private var holds = false
    private var wasPlaying = false

    /** [loaded]: it has something open (a video still being asked for has nothing to stop yet) */
    fun left(loaded: Boolean, playing: Boolean) {
        if (gone) return
        gone = true
        holds = loaded
        wasPlaying = playing
        if (loaded) stop()
    }

    /** it started behind the launcher: an answer that was on its way when home was pressed */
    fun woke() {
        if (!gone) return
        if (!holds) wasPlaying = true
        holds = true
        stop()
    }

    fun returned() {
        if (!gone) return
        gone = false
        if (holds) back(wasPlaying)
        holds = false
    }
}

/**
 * stops [player] while the app is off screen on a fire tv. [onReturn] starts
 * it again; the player still has its video and its spot, so prepare() is
 * enough for a plain file. does nothing at all on any other device.
 */
@Composable
internal fun FreeDecoderWhenAway(player: Player?, onLeave: () -> Unit = {}, onReturn: (wasPlaying: Boolean) -> Unit) {
    val context = LocalContext.current
    if (player == null || !remember(context) { context.isFireTv() }) return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latestLeave by rememberUpdatedState(onLeave)
    val latestReturn by rememberUpdatedState(onReturn)
    DisposableEffect(player, lifecycle) {
        val video = AwayVideo(stop = { player.stop() }, back = { latestReturn(it) })
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_READY) video.woke()
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    FireTvAway.away = true
                    val state = player.playbackState
                    video.left(
                        loaded = state == Player.STATE_BUFFERING || state == Player.STATE_READY,
                        playing = player.playWhenReady,
                    )
                    latestLeave()
                }
                Lifecycle.Event.ON_START -> {
                    FireTvAway.away = false
                    video.returned()
                }
                else -> Unit
            }
        }
        player.addListener(listener)
        lifecycle.addObserver(observer)
        onDispose {
            player.removeListener(listener)
            lifecycle.removeObserver(observer)
        }
    }
}
