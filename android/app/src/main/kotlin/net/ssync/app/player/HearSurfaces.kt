package net.ssync.app.player

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import net.ssync.app.MainActivity
import net.ssync.app.R
import net.ssync.pairing.theme.SoulSyncColors

/**
 * the ways to Hear from outside the app: a standing notification for the lock
 * screen, a quick settings tile, a widget and a long press on the app's icon.
 * none of them listens. each one opens Hear, on a locked phone the small page
 * over the lock screen (HearLockActivity), otherwise the app (HearArrival). and
 * they're only there while Hear itself is: paired, not the demo, a microphone,
 * music on.
 */
internal object HearSurfaces {
    const val PREFS = "soulsync_hear_prefs"
    private const val KEY_OPEN = "hear_open"
    private const val KEY_NOTICE = "hear_notice"
    private const val CHANNEL = "hear_identify"
    private const val NOTICE_ID = 0x4ea2
    private const val SHORTCUT = "hear"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** whether Hear has a way in, as the app last knew. the tile and the widget ask without the app */
    fun isOpen(context: Context): Boolean = prefs(context).getBoolean(KEY_OPEN, false)

    fun noticeOn(context: Context): Boolean = prefs(context).getBoolean(KEY_NOTICE, false)

    fun mayNotify(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    /** the app knows whether Hear is there: everything outside follows */
    fun update(context: Context, open: Boolean) {
        val app = context.applicationContext
        prefs(app).edit().putBoolean(KEY_OPEN, open).apply()
        showNotice(app)
        shortcut(app, open)
        HearWidget.refresh(app)
        runCatching { TileService.requestListeningState(app, ComponentName(app, HearTileService::class.java)) }
    }

    fun setNotice(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTICE, on).apply()
        showNotice(context.applicationContext)
    }

    /** a restart of the phone or an update of the app takes the notification away */
    fun putBack(context: Context) = showNotice(context.applicationContext)

    private fun showNotice(app: Context) {
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        if (!noticeOn(app) || !isOpen(app) || !mayNotify(app)) {
            nm.cancel(NOTICE_ID)
            return
        }
        // not low: since android 12 those stay off the lock screen, which is all
        // this one is for. no sound and no buzz, and nothing pops up below high
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Identify a song", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A standing button for the lock screen. It listens only when you tap it."
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
        val built = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile_hear)
            .setContentTitle("Identify a song")
            .setContentText("Tap and hold your phone up to the music")
            // no button in it: android wants the unlock for those, never for this
            .setContentIntent(HearLockActivity.pending(app))
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        runCatching { nm.notify(NOTICE_ID, built) }
    }

    /** not in shortcuts.xml: those are there before anything is paired, and can't carry our key */
    private fun shortcut(app: Context, open: Boolean) = runCatching {
        if (!open) {
            ShortcutManagerCompat.disableShortcuts(app, listOf(SHORTCUT), "Hear isn't available right now")
            ShortcutManagerCompat.removeDynamicShortcuts(app, listOf(SHORTCUT))
            return@runCatching
        }
        ShortcutManagerCompat.enableShortcuts(app, listOf(made(app)))
        ShortcutManagerCompat.pushDynamicShortcut(app, made(app))
    }

    private fun made(app: Context) = ShortcutInfoCompat.Builder(app, SHORTCUT)
        .setShortLabel("Identify a song")
        .setIcon(IconCompat.createWithResource(app, R.drawable.ic_shortcut_hear))
        .setIntent(HearArrival.intent(app))
        .build()

    /** android 13+: offers the tile itself, before that it's added by hand */
    fun offerTile(context: Context, answered: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < 33) return
        context.getSystemService(StatusBarManager::class.java)?.requestAddTileService(
            ComponentName(context, HearTileService::class.java), "Hear", Icon.createWithResource(context, R.drawable.ic_tile_hear),
            ContextCompat.getMainExecutor(context),
        ) { said ->
            answered(said == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED || said == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
        }
    }
}

/** the phone started, or the app is a new version: the lock screen button comes back */
class HearBackReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) HearSurfaces.putBack(context)
    }
}

/** the Hear tile. android 14 alone asks for the unlock first, whatever we open */
class HearTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val open = HearSurfaces.isOpen(this)
        tile.state = if (open) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE
        tile.label = "Hear"
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = if (open) "Tap to identify" else "Not available"
        tile.contentDescription = if (open) "Identify a song with Hear" else "Hear isn't available"
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (!HearSurfaces.isOpen(this)) return
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(if (isLocked) HearLockActivity.pending(this) else HearArrival.pending(this))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(if (isLocked) HearLockActivity.intent(this) else HearArrival.intent(this))
        }
    }
}

/** one button for the home screen */
class HearWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = draw(context, manager, ids)

    companion object {
        fun refresh(app: Context) {
            // a tv box can have no widgets at all, and then no service to ask
            val manager: AppWidgetManager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(app, HearWidget::class.java))
            if (ids.isNotEmpty()) draw(app, manager, ids)
        }

        private fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val open = HearSurfaces.isOpen(context)
            val views = RemoteViews(context.packageName, R.layout.widget_hear)
            views.setTextViewText(R.id.hear_label, if (open) "Identify a song" else "Open SoulSync")
            // left over from before: it opens the app, which says what's missing
            val tap = if (open) HearArrival.pending(context) else PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.hear_root, tap)
            manager.updateAppWidget(ids, views)
        }
    }
}

/** the switches for it: in Settings, and on Hear's own page */
@Composable
internal fun HearOutsideRows() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(HearSurfaces.noticeOn(context)) }
    var refused by remember { mutableStateOf(false) }
    var added by remember { mutableStateOf(false) }
    fun set(to: Boolean) {
        on = to
        HearSurfaces.setNotice(context, to)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refused = !granted
        set(granted)
    }
    SettingsToggleRow(
        label = "Identify button on the lock screen",
        help = "A quiet notification that stays there. One tap and Hear listens, without unlocking. Anybody who holds your phone can tap it: they see the song, nothing else.",
        checked = on,
        onCheckedChange = { wanted ->
            refused = false
            when {
                !wanted || HearSurfaces.mayNotify(context) -> set(wanted)
                Build.VERSION.SDK_INT >= 33 -> ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                else -> refused = true
            }
        },
    )
    if (refused) Text(
        "Android blocks SoulSync's notifications. Allow them for SoulSync in Android's settings, then switch this on.",
        color = SoulSyncColors.TextSoft, fontSize = 12.sp,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
    )
    if (Build.VERSION.SDK_INT >= 33) {
        SettingsDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Hear in Quick Settings", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (added) "It's there. Swipe down from the top and tap Hear." else "Adds a tile to the panel you swipe down, on the lock screen too.",
                    color = SoulSyncColors.TextSecondary, fontSize = 12.sp, lineHeight = 17.sp,
                )
            }
            if (!added) HearPills(listOf("Add" to { HearSurfaces.offerTile(context) { added = it } }))
        }
    }
}
