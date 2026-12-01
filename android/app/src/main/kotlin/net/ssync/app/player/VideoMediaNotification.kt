package net.ssync.app.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import net.ssync.app.R

/**
 * a video playing on a phone shows in the shade and on the lock screen like
 * music does: its poster, its title, back 10, play or pause, forward 10.
 * the buttons go to the player through the same bus "play on" uses. it's
 * cleared when the video closes. a tv has no shade, so never there.
 */
@UnstableApi
internal object VideoMediaNotification {
    private const val CHANNEL = "ssn_video_playing"
    private const val ID = 0x5501
    const val ACTION = "net.ssync.app.VIDEO_CONTROL"
    const val EXTRA = "cmd"

    fun show(
        context: Context,
        session: MediaSession,
        title: String,
        subtitle: String,
        art: Bitmap?,
        playing: Boolean,
    ) {
        val app = context.applicationContext
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Now watching", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "What's playing, with play and pause, while a video plays."
                    setShowBadge(false)
                },
            )
        }
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return
        val open = app.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
            it.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            PendingIntent.getActivity(app, 0x5502, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        fun action(icon: Int, label: String, cmd: String, code: Int) = NotificationCompat.Action(
            icon, label,
            PendingIntent.getBroadcast(
                app, code,
                Intent(ACTION).setPackage(app.packageName).setClass(app, VideoControlReceiver::class.java).putExtra(EXTRA, cmd),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_soulsync)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setLargeIcon(art)
            .setContentIntent(open)
            .setOngoing(playing)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(action(android.R.drawable.ic_media_rew, "Back 10 seconds", "back", 0x5510))
            .addAction(
                if (playing) action(android.R.drawable.ic_media_pause, "Pause", "toggle", 0x5511)
                else action(android.R.drawable.ic_media_play, "Play", "toggle", 0x5511),
            )
            .addAction(action(android.R.drawable.ic_media_ff, "Forward 10 seconds", "fwd", 0x5512))
            .setStyle(MediaStyleNotificationHelper.MediaStyle(session).setShowActionsInCompactView(0, 1, 2))
            .build()
        runCatching { nm.notify(ID, n) }
    }

    fun clear(context: Context) {
        runCatching { context.applicationContext.getSystemService(NotificationManager::class.java)?.cancel(ID) }
    }
}

/** the notification's buttons, to the open player */
class VideoControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getStringExtra(VideoMediaNotification.EXTRA)) {
            "toggle" -> RemoteVideoBus.commands.tryEmit("toggle" to 0L)
            "back" -> RemoteVideoBus.commands.tryEmit("seek_by" to -10_000L)
            "fwd" -> RemoteVideoBus.commands.tryEmit("seek_by" to 10_000L)
        }
    }
}
