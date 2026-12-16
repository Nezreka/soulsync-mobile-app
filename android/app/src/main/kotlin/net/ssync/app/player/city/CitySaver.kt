package net.ssync.app.player.city

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/** soul city's pack on the server the app uses */
object CityPacks {
    /** what was learned from the server, and when */
    private data class Known(val server: String, val pack: CityPack?, val at: Long, val retryMs: Long)

    @Volatile private var known: Known? = null

    /** a pack is asked for again after an hour (city.json is small; a server update may change the city) */
    const val REFRESH_MS = 60 * 60_000L
    /** no pack (an older server, another format): asked again after 15 minutes */
    const val ABSENT_MS = 15 * 60_000L
    /** a server fetching its pack (503, Retry-After 30): asked again after a minute */
    const val COMING_MS = 60_000L

    /** what's known without asking */
    fun state(serverUrl: String): SaverPath.Pack = stateOf(known, serverUrl, SystemClock.elapsedRealtime())

    private fun stateOf(k: Known?, serverUrl: String, now: Long): SaverPath.Pack = SaverPath.packState(
        known = k?.server == serverUrl, present = k?.pack != null, ageMs = now - (k?.at ?: 0L), retryMs = k?.retryMs ?: 0L,
    )

    fun pack(serverUrl: String): CityPack? = known?.takeIf { it.server == serverUrl }?.pack

    /** asks the server for city.json; a server without the pack (older, fetching it, another format) answers no */
    suspend fun load(serverUrl: String, client: OkHttpClient): CityPack? {
        if (state(serverUrl) != SaverPath.Pack.UNKNOWN) return pack(serverUrl)
        val (pack, retry) = withContext(Dispatchers.IO) {
            runCatching {
                client.newCall(Request.Builder().url(CityPack.indexUrl(serverUrl)).get().build()).execute().use { res ->
                    when {
                        res.isSuccessful -> {
                            val p = CityPack.parse(res.body?.string().orEmpty())
                            if (p == null) Log.i(CityArt.TAG, "the server's city.json isn't a format this app draws")
                            p to if (p != null) REFRESH_MS else ABSENT_MS
                        }
                        res.code == 503 -> null to COMING_MS
                        else -> null to ABSENT_MS
                    }
                }
            }.getOrElse { null to COMING_MS }
        }
        // a pack that refreshes to nothing (the server went away a moment) keeps the one it had
        val keep = pack ?: pack(serverUrl).takeIf { retry == COMING_MS }
        known = Known(serverUrl, keep, SystemClock.elapsedRealtime(), if (keep != null) REFRESH_MS else retry)
        return keep
    }
}

/** which art this device draws: 1:1 on a 1080 line screen with memory to spare, else 2/3 */
fun cityArtScale(context: Context): String {
    val dm = context.resources.displayMetrics
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
    // the scene is drawn at most 1080 tall, whichever way a phone is held: the short side decides
    return CityLogic.artScale(minOf(dm.widthPixels, dm.heightPixels), am.isLowRamDevice || am.memoryClass < 128)
}

/**
 * soul city drawn natively. [onDrawn] once its first frame of a whole street
 * is up (the host's logo fades out then); [onTouch] a tap (a phone wakes).
 * [sound]: the city's pad, the roku's wav, looped (off while music plays).
 */
@Composable
fun CitySaver(
    serverUrl: String,
    client: OkHttpClient,
    pack: CityPack,
    marquee: String,
    sound: Boolean,
    onDrawn: () -> Unit,
    onTouch: () -> Unit,
    startAt: Double = 0.0,
) {
    val context = LocalContext.current
    val driver = remember(pack, serverUrl) {
        CityDriver(context, pack, client, serverUrl, cityArtScale(context), onDrawn, startAt).also {
            Log.i(CityArt.TAG, "soul city native, ${it.art.scale} art")
        }
    }
    LaunchedEffect(marquee) { driver.scene.marquee = marquee }
    val surface = remember { CityHost.useSurface() }
    AndroidView(
        factory = { ctx -> if (surface) CitySurfaceView(ctx, driver, onTouch) else CityCanvasView(ctx, driver, onTouch) },
        modifier = Modifier.fillMaxSize(),
    )
    DisposableEffect(driver) { onDispose { driver.close() } }
    if (sound && pack.audio != null) CityPad(serverUrl, client, pack.audio)
}

/** the city's pad, fetched once into the cache through the pinned client, looped while it shows */
@Composable
private fun CityPad(serverUrl: String, client: OkHttpClient, audio: String) {
    val context = LocalContext.current
    val player = remember { arrayOfNulls<MediaPlayer>(1) }
    LaunchedEffect(serverUrl, audio) {
        val file = File(context.cacheDir, "screensaver/" + audio.substringAfterLast('/'))
        val ok = withContext(Dispatchers.IO) {
            if (file.isFile && file.length() > 0) return@withContext true
            runCatching {
                file.parentFile?.mkdirs()
                client.newCall(Request.Builder().url(CityPack.audioUrl(serverUrl, audio)).get().build()).execute().use { res ->
                    if (!res.isSuccessful) return@use false
                    val tmp = File(file.path + ".part")
                    res.body?.byteStream()?.use { input -> tmp.outputStream().use { input.copyTo(it) } } ?: return@use false
                    tmp.renameTo(file)
                }
            }.getOrDefault(false)
        }
        if (!ok) return@LaunchedEffect
        runCatching {
            player[0] = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                setDataSource(file.path)
                isLooping = true
                setOnPreparedListener { it.start() }
                prepareAsync()
            }
        }.onFailure { Log.w(CityArt.TAG, "no pad: ${it.message}") }
    }
    DisposableEffect(Unit) {
        onDispose {
            player[0]?.let { runCatching { it.stop() }; it.release() }
            player[0] = null
        }
    }
}
