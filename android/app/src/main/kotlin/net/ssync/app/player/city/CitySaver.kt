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
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import net.ssync.network.isFireTv
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/** soul city's pack on the server the app uses */
object CityPacks {
    /** what was learned from the server, and when */
    private data class Known(val server: String, val pack: CityPack?, val at: Long, val retryMs: Long)

    @Volatile private var known: Known? = null
    @Volatile private var shapeRecheckAt = Long.MIN_VALUE / 2

    /**
     * moves each time the server turns out to serve another pack than the
     * one drawn: the host reads city.json again then (not an hour later)
     */
    val stale = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** a bad shape (no word from the server) reads city.json again at most this often */
    const val SHAPE_RECHECK_MS = 5 * 60_000L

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

    /**
     * art of pack [drawn] wasn't the server's: it serves [served] (null when
     * it didn't say: a file's shape disagreed with its box). the next
     * [state] is UNKNOWN, so city.json is read again. true when it will be
     */
    fun markStale(serverUrl: String, drawn: String, served: String?, now: Long = SystemClock.elapsedRealtime()): Boolean {
        val k = known ?: return false
        val held = k.pack ?: return false
        // another server's, or the new pack is already in (an old view's late answer)
        if (k.server != serverUrl || held.version != drawn || served == drawn) return false
        if (served == null) {
            // a file that is simply cut oddly must not read city.json in a loop
            if (now - shapeRecheckAt < SHAPE_RECHECK_MS) return false
            shapeRecheckAt = now
        }
        known = k.copy(at = now - k.retryMs)
        stale.update { it + 1 }
        return true
    }

    /** for tests: what was learned from [serverUrl] at [now] */
    internal fun seed(serverUrl: String, pack: CityPack?, now: Long) {
        known = Known(serverUrl, pack, now, REFRESH_MS)
        shapeRecheckAt = Long.MIN_VALUE / 2
    }

    internal fun stateAt(serverUrl: String, now: Long): SaverPath.Pack = stateOf(known, serverUrl, now)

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
    return CityLogic.artScale(minOf(dm.widthPixels, dm.heightPixels), am.isLowRamDevice || am.memoryClass < 128 || context.isFireTv())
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
    api: net.ssync.player.PlayerApiClient? = null,
    startAt: Double = 0.0,
) {
    val context = LocalContext.current
    val driver = remember(pack, serverUrl) {
        CityDriver(context, pack, client, serverUrl, cityArtScale(context), onDrawn, startAt).also {
            Log.i(CityArt.TAG, "soul city native, ${it.art.scale} art")
        }
    }
    LaunchedEffect(driver, api) {
        if (api == null) return@LaunchedEffect
        while (true) {
            val weather = api.fetchSidebarWeather()
            if (weather is net.ssync.player.MusicApiResult.Success) driver.scene.report = weather.data
            kotlinx.coroutines.delay(900_000)
        }
    }
    LaunchedEffect(driver, api, client) {
        if (api == null) return@LaunchedEffect
        while (true) {
            val result = api.fetchContinue(30)
            if (result is net.ssync.player.MusicApiResult.Success) {
                val rows = result.data.filter { !it.finished && it.meta != null }
                    .distinctBy { it.meta?.parentTitle ?: it.meta?.title }.take(6)
                driver.scene.continueTitle = rows.firstOrNull()?.meta?.let { it.parentTitle ?: it.title }.orEmpty()
                driver.scene.boards = withContext(Dispatchers.IO) {
                    rows.mapNotNull { row ->
                        val title = row.meta?.parentTitle ?: row.meta?.title ?: return@mapNotNull null
                        net.ssync.app.player.ContinueWatchingWidget.still(client,api,row)?.let { title to it }
                    }
                }
            }
            kotlinx.coroutines.delay(300_000)
        }
    }
    LaunchedEffect(marquee) { driver.scene.marquee = marquee }
    LaunchedEffect(driver) { driver.scene.h24 = android.text.format.DateFormat.is24HourFormat(context) }
    val surface = remember { CityHost.useSurface() }
    // a new driver (another pack or server mid-show) gets a new view: the
    // factory runs once, and the old view would go on drawing a closed driver
    key(driver) {
        AndroidView(
            factory = { ctx -> if (surface) CitySurfaceView(ctx, driver, onTouch) else CityCanvasView(ctx, driver, onTouch) },
            modifier = Modifier.fillMaxSize(),
        )
    }
    DisposableEffect(driver) { onDispose { driver.close() } }
    // one pad per server, pack and file: a change lets go of the old player first
    if (sound && pack.audio != null) key(serverUrl, pack.version, pack.audio) { CityPad(serverUrl, client, pack.version, pack.audio) }
}

/**
 * the city's pad, the roku's wav, looped while the saver shows. it's kept in
 * its own folder by the pack's version (never in the http cache, never a
 * stale city's), pauses while the app is out of sight (home, the tv's own
 * saver after the 2 h hold) and asks for the speaker politely: something
 * else that wants it ducks or pauses the pad, and a lasting loss stops it
 */
@Composable
private fun CityPad(serverUrl: String, client: OkHttpClient, version: String, audio: String) {
    val context = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val pad = remember { CityPadPlayer(context.applicationContext) }
    LaunchedEffect(Unit) {
        val file = CityPack.padFile(File(context.cacheDir, CityPack.PAD_DIR), version, audio)
        for (attempt in 0..2) {
            val ok = withContext(Dispatchers.IO) {
                CityPack.prunePads(File(context.cacheDir, CityPack.PAD_DIR), file)
                if (file.isFile && file.length() > 44) return@withContext true
                runCatching {
                    file.parentFile?.mkdirs()
                    client.newCall(Request.Builder().url(CityPack.audioUrl(serverUrl, audio, version)).get().build()).execute().use { res ->
                        if (PackFreshness.staleAnswer(res.code)) {
                            // the server's pack changed: city.json again, and this pad is never played
                            CityPacks.markStale(serverUrl, version, PackFreshness.servedVersion(runCatching { res.body?.string() }.getOrNull()))
                            return@use false
                        }
                        if (!res.isSuccessful) return@use false
                        val tmp = File(file.path + ".part")
                        res.body?.byteStream()?.use { input -> tmp.outputStream().use { input.copyTo(it) } } ?: return@use false
                        tmp.length() > 44 && tmp.renameTo(file)
                    }
                }.getOrDefault(false)
            }
            if (ok) {
                pad.load(file, started = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
                break
            }
            kotlinx.coroutines.delay(2500L * (attempt+1))
        }
    }
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> pad.onStart()
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> pad.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            pad.release()
        }
    }
}

/** the pad's player: its media player, its hold on the speaker, and what each change does to them */
private class CityPadPlayer(context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private var player: MediaPlayer? = null
    private var prepared = false
    private var visible = true
    private var state = PadFocus.State()
    private var released = false
    private val focus = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { change ->
            state = PadFocus.onChange(state, change)
            if (state.lost) abandon()
            apply()
        }
        .build()

    fun load(file: File, started: Boolean) {
        if (released) return
        visible = started
        runCatching {
            player = MediaPlayer().apply {
                setAudioAttributes(attributes)
                setDataSource(file.path)
                isLooping = true
                setOnErrorListener { _, _, _ -> prepared = false; abandon(); file.delete(); true }
                setOnPreparedListener { prepared = true; askAndApply() }
                prepareAsync()
            }
        }.onFailure { Log.w(CityArt.TAG, "no pad: ${it.message}") }
    }

    fun onStart() {
        visible = true
        askAndApply()
    }

    fun onStop() {
        visible = false
        apply()
        abandon()
    }

    private fun askAndApply() {
        if (released || !prepared || !visible) return apply()
        if (!state.held && !state.lost) {
            val granted = audioManager.requestAudioFocus(focus) == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            state = state.copy(held = granted, paused = false, ducked = false)
        }
        apply()
    }

    private fun apply() {
        val p = player ?: return
        if (!prepared) return
        runCatching {
            if (PadFocus.plays(state, visible)) {
                p.setVolume(PadFocus.volume(state), PadFocus.volume(state))
                if (!p.isPlaying) p.start()
            } else if (p.isPlaying) {
                p.pause()
            }
        }
    }

    private fun abandon() {
        if (state.held) audioManager.abandonAudioFocusRequest(focus)
        state = state.copy(held = false)
    }

    fun release() {
        released = true
        abandon()
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
    }
}
