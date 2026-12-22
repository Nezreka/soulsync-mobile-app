package net.ssync.app.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.ssync.app.MainActivity
import net.ssync.app.R
import net.ssync.network.CertPinningOkHttp
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.ProgressRow
import net.ssync.storage.KeystoreServerVault

/**
 * the Continue Watching home screen widget: up to three stills with how far
 * in and the name; a tap opens that title in the app.
 *
 * it reads the list itself over the device's pinned, signed-in client (the
 * last address that worked, then the others), every half hour and whenever
 * the app asks ([refresh]: a saved position, home loading). a server out of
 * reach keeps the last list on screen.
 */
class ContinueWatchingWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        load(context.applicationContext, goAsync())
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val ART = intArrayOf(R.id.cw_art0, R.id.cw_art1, R.id.cw_art2)
        private val BAR = intArrayOf(R.id.cw_bar0, R.id.cw_bar1, R.id.cw_bar2)
        private val TITLE = intArrayOf(R.id.cw_title0, R.id.cw_title1, R.id.cw_title2)
        private val SUB = intArrayOf(R.id.cw_sub0, R.id.cw_sub1, R.id.cw_sub2)
        private val CELL = intArrayOf(R.id.cw_cell0, R.id.cw_cell1, R.id.cw_cell2)

        /** the app's nudge: progress moved, or home just read the list */
        fun refresh(context: Context) {
            val app = context.applicationContext
            // a tv box can have no widgets at all, and then no service to ask
            val manager: AppWidgetManager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(app, ContinueWatchingWidget::class.java))
            if (ids.isEmpty()) return
            load(app, null)
        }

        private fun load(context: Context, pending: android.content.BroadcastReceiver.PendingResult?) {
            scope.launch {
                try {
                    withTimeoutOrNull(9_000L) { fetchAndRender(context) }
                } finally {
                    pending?.finish()
                }
            }
        }

        private suspend fun fetchAndRender(context: Context) {
            val record = runCatching { KeystoreServerVault(context).load() }.getOrNull() ?: return
            val client = CertPinningOkHttp.createPinnedClient(
                expectedCertFingerprintSha256 = record.certFingerprintSha256,
                deviceTokenProvider = { record.deviceToken },
                connectTimeoutSeconds = 4,
                readTimeoutSeconds = 6,
            )
            val bases = (listOf(record.lastWorkingBaseUrl) + record.candidateAddresses.map { it.url })
                .map { it.trimEnd('/') }
                .filter { it.isNotBlank() }
                .distinct()
            for (base in bases) {
                val api = PlayerApiClient(baseUrl = base, pinnedAuthenticatedClient = client)
                val res = api.fetchContinue(limit = 3)
                if (res is MusicApiResult.Success) {
                    val rows = res.data.filter { !it.finished }.take(3)
                    val art = rows.map { row -> still(client, api, row) }
                    render(context, rows, art)
                    return
                }
            }
        }

        /** a 16:9 still, small enough for a widget update */
        internal fun still(client: okhttp3.OkHttpClient, api: PlayerApiClient, row: ProgressRow): Bitmap? {
            val url = api.artwork.resolve(row.meta?.backdrop)
                ?: api.artwork.resolve(row.meta?.artwork)
                ?: api.artwork.forItem(row.itemType, row.itemId, preferBackdrop = true)
                ?: return null
            return runCatching {
                client.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 360) sample *= 2
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                        ?: return@use null
                    if (bmp.width > 360) Bitmap.createScaledBitmap(bmp, 360, 360 * bmp.height / bmp.width, true) else bmp
                }
            }.getOrNull()
        }

        private fun subtitleOf(row: ProgressRow): String {
            val left = row.durationSeconds?.let { dur -> ((dur - row.positionSeconds) / 60.0).toInt() }
            val leftText = left?.takeIf { it > 0 }?.let { if (it >= 60) "${it / 60}h ${it % 60}m left" else "${it}m left" }
            val who = row.meta?.parentTitle ?: row.meta?.subtitle
            return listOfNotNull(who?.takeIf { it.isNotBlank() }, leftText).joinToString(" · ")
        }

        /** the title's page, the way a notification link opens one */
        private fun linkFor(row: ProgressRow): String = when (row.itemType) {
            "movie" -> "/player/movies/${row.itemId}"
            "episode" -> row.meta?.parentId?.toIntOrNull()?.let { "/player/tv/$it/episode/${row.itemId}" } ?: "/player/home"
            else -> "/player/home"
        }

        private fun render(context: Context, rows: List<ProgressRow>, art: List<Bitmap?>) {
            val manager: AppWidgetManager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, ContinueWatchingWidget::class.java))
            if (ids.isEmpty()) return
            val views = RemoteViews(context.packageName, R.layout.widget_continue_watching)
            views.setViewVisibility(R.id.cw_empty, if (rows.isEmpty()) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.cw_row, if (rows.isEmpty()) View.GONE else View.VISIBLE)
            for (i in 0 until 3) {
                val row = rows.getOrNull(i)
                if (row == null) {
                    views.setViewVisibility(CELL[i], View.INVISIBLE)
                    continue
                }
                views.setViewVisibility(CELL[i], View.VISIBLE)
                views.setImageViewBitmap(ART[i], art.getOrNull(i))
                views.setProgressBar(BAR[i], 1000, (row.progressFraction * 1000).toInt().coerceAtLeast(30), false)
                views.setTextViewText(TITLE[i], row.meta?.title ?: "Untitled")
                views.setTextViewText(SUB[i], subtitleOf(row))
                views.setOnClickPendingIntent(CELL[i], open(context, linkFor(row), 10 + i))
            }
            views.setOnClickPendingIntent(R.id.cw_root, open(context, "/player/home", 9))
            manager.updateAppWidget(ids, views)
        }

        private fun open(context: Context, link: String, code: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                action = NotificationCenter.ACTION_OPEN
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(NotificationCenter.EXTRA_LINK, link)
            }
            return PendingIntent.getActivity(
                context, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}
