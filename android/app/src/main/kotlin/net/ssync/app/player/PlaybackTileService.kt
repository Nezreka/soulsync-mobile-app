package net.ssync.app.player

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import net.ssync.app.MainActivity
import net.ssync.app.R
import net.ssync.player.SoulSyncPlaybackService

/**
 * the SoulSync tile in Quick Settings: play and pause what's playing, and
 * says what it is. with nothing playing a tap opens the app.
 */
class PlaybackTileService : TileService() {

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }

    override fun onStartListening() {
        super.onStartListening()
        refresh()
        if (controllerFuture != null) return
        val token = SessionToken(this, ComponentName(this, SoulSyncPlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            controller = runCatching { future.get() }.getOrNull()?.also { it.addListener(listener) }
            refresh()
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onStopListening() {
        controller?.removeListener(listener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val c = controller
        if (c != null && c.mediaItemCount > 0) {
            if (c.isPlaying) c.pause() else c.play()
            refresh()
            return
        }
        openApp()
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val c = controller
        val has = c != null && c.mediaItemCount > 0
        val playing = has && c!!.isPlaying
        tile.state = when {
            playing -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = if (has) c!!.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() } ?: "SoulSync" else "SoulSync"
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = when {
                !has -> "Open"
                playing -> c!!.mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() } ?: "Playing"
                else -> "Paused"
            }
        }
        tile.icon = Icon.createWithResource(
            this,
            if (playing) R.drawable.ic_tile_pause else R.drawable.ic_tile_play,
        )
        tile.contentDescription = when {
            !has -> "Open SoulSync"
            playing -> "Pause ${tile.label}"
            else -> "Play ${tile.label}"
        }
        tile.updateTile()
    }
}
