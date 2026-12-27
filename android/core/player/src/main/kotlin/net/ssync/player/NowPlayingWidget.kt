package net.ssync.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.RemoteViews
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import java.io.File
import java.util.concurrent.Executors

/**
 * the Now Playing home screen widget: the cover, the song or video and who
 * made it, and previous / play-pause / next.
 *
 * the playback service tells it what's playing ([push]); it keeps that in
 * prefs and a small cover file so a widget added later, or after a reboot,
 * shows the last thing. a button reaches the player through a
 * MediaController (binding the service is allowed from the background,
 * starting it isn't), and a tap anywhere else opens the app.
 */
class NowPlayingWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action !in BUTTONS) return
        val pending = goAsync()
        // a receiver's own context may not bind a service (it crashed:
        // ReceiverCallNotAllowedException); the application's may
        val app = context.applicationContext
        val token = SessionToken(app, ComponentName(app, SoulSyncPlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener({
            val controller = runCatching { future.get() }.getOrNull()
            var starting = false
            try {
                if (controller != null) {
                    when (action) {
                        // with nothing in the player it goes on with the last queue
                        ACTION_TOGGLE -> if (controller.isPlaying) controller.pause() else {
                            controller.play()
                            starting = true
                        }
                        ACTION_NEXT -> if (controller.hasNextMediaItem()) controller.seekToNextMediaItem()
                        ACTION_PREV -> controller.seekToPrevious()
                    }
                }
            } finally {
                // let go of before it plays, the player would end with this
                letGo(controller.takeIf { starting }, tries = 16) {
                    MediaController.releaseFuture(future)
                    pending.finish()
                }
            }
        }, java.util.concurrent.Executor { android.os.Handler(android.os.Looper.getMainLooper()).post(it) })
    }

    private fun letGo(waitFor: MediaController?, tries: Int, done: () -> Unit) {
        if (waitFor == null || tries == 0 || waitFor.isPlaying) return done()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ letGo(waitFor, tries - 1, done) }, 250)
    }

    companion object {
        private const val PREFS = "soulsync_now_playing_widget"
        private const val ART_FILE = "widget_now_playing_art.png"
        const val ACTION_TOGGLE = "net.ssync.player.widget.TOGGLE"
        const val ACTION_NEXT = "net.ssync.player.widget.NEXT"
        const val ACTION_PREV = "net.ssync.player.widget.PREV"
        /** the link the app reads to start a library shuffle (PlayerShell) */
        const val SHUFFLE_LINK = "/player/shuffle-library"
        private val BUTTONS = setOf(ACTION_TOGGLE, ACTION_NEXT, ACTION_PREV)

        /** the saving and the drawing, off the main thread. the disk of a busy
         * tv box takes seconds, and songs being skipped waited for it */
        private val desk = LatestOnly<Pair<Context, WidgetSong<Bitmap>>>(
            thread = Executors.newSingleThreadExecutor { Thread(it, "now-playing-widget").apply { isDaemon = true } },
            merge = { before, now -> now.first to now.second.after(before.second) },
            work = { (context, song) ->
                save(context, song)
                render(context)
            },
        )

        /** the service says what's playing. art null keeps the last cover
         * when it's the same item (the cover arrives a moment later) */
        fun push(context: Context, key: String?, title: String?, subtitle: String?, playing: Boolean, art: Bitmap?) =
            desk.put(context.applicationContext to WidgetSong(key, title, subtitle, playing, art))

        // commit, not apply: android makes the main thread wait for every
        // apply that isn't on the disk yet, each time a service is started
        @android.annotation.SuppressLint("ApplySharedPref")
        private fun save(context: Context, song: WidgetSong<Bitmap>) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val sameItem = song.key != null && song.key == prefs.getString("key", null)
            prefs.edit()
                .putString("key", song.key)
                .putString("title", song.title)
                .putString("subtitle", song.subtitle)
                .putBoolean("playing", song.playing)
                .commit()
            val file = File(context.cacheDir, ART_FILE)
            val art = song.art
            if (art != null) {
                runCatching {
                    // small: a widget's whole update has to fit one binder call
                    val scaled = Bitmap.createScaledBitmap(art, 240, 240 * art.height / art.width.coerceAtLeast(1), true)
                    file.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 90, it) }
                }
            } else if (!sameItem) {
                file.delete()
            }
        }

        fun render(context: Context) {
            // a tv box can have no widgets at all, and then no service to ask
            val manager: AppWidgetManager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, NowPlayingWidget::class.java))
            if (ids.isEmpty()) return
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val title = prefs.getString("title", null)
            val playing = prefs.getBoolean("playing", false)
            val views = RemoteViews(context.packageName, R.layout.widget_now_playing)
            if (title.isNullOrBlank()) {
                views.setTextViewText(R.id.w_title, "Nothing playing")
                views.setTextViewText(R.id.w_subtitle, "Tap to open SoulSync")
                views.setImageViewBitmap(R.id.w_art, null)
                views.setImageViewBitmap(R.id.w_backdrop, null)
            } else {
                views.setTextViewText(R.id.w_title, title)
                views.setTextViewText(R.id.w_subtitle, prefs.getString("subtitle", null).orEmpty())
                val art = File(context.cacheDir, ART_FILE)
                    .takeIf { it.isFile }
                    ?.let { runCatching { BitmapFactory.decodeFile(it.path) }.getOrNull() }
                views.setImageViewBitmap(R.id.w_art, art)
                views.setImageViewBitmap(R.id.w_backdrop, art?.let { soften(it) })
            }
            views.setImageViewResource(R.id.w_play, if (playing) R.drawable.ic_w_pause_dark else R.drawable.ic_w_play_dark)
            views.setContentDescription(R.id.w_play, if (playing) "Pause" else "Play")
            // nothing loaded (the player closed): play starts a shuffle of the
            // library in the app, where a profile's pin is still asked
            views.setOnClickPendingIntent(
                R.id.w_play,
                if (title.isNullOrBlank()) shuffleInApp(context) ?: button(context, ACTION_TOGGLE, 1)
                else button(context, ACTION_TOGGLE, 1),
            )
            if (title.isNullOrBlank()) {
                views.setTextViewText(R.id.w_subtitle, "Tap play to shuffle your library")
                views.setContentDescription(R.id.w_play, "Shuffle your library")
            }
            views.setOnClickPendingIntent(R.id.w_next, button(context, ACTION_NEXT, 2))
            views.setOnClickPendingIntent(R.id.w_prev, button(context, ACTION_PREV, 3))
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { launch ->
                views.setOnClickPendingIntent(
                    R.id.w_root,
                    PendingIntent.getActivity(
                        context, 0, launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )
            }
            manager.updateAppWidget(ids, views)
        }

        /** the cover, blurred for the background: down to a few pixels and
         * back up with filtering (no RenderScript), soft and cheap */
        private fun soften(art: Bitmap): Bitmap? = runCatching {
            val tiny = Bitmap.createScaledBitmap(art, 12, 12, true)
            Bitmap.createScaledBitmap(tiny, 240, 240, true)
        }.getOrNull()

        private fun shuffleInApp(context: Context): PendingIntent? {
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
            val intent = Intent(launch).apply {
                action = "net.ssync.app.OPEN_NOTIFICATION"
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("ssn_link", SHUFFLE_LINK)
            }
            return PendingIntent.getActivity(
                context, 4, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }

        private fun button(context: Context, action: String, code: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                code,
                Intent(context, NowPlayingWidget::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
    }
}
