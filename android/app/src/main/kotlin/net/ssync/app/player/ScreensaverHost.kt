package net.ssync.app.player

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * The screensaver: the server's own (Soul City, Toybox '98 and any scene
 * added later). Soul City is drawn natively (player/city, the roku's
 * renderer and the art pack it draws from) when the server has the pack;
 * every other scene, and a server without the pack, is the web player's
 * renderer in a web view (/player/screensaver-embed).
 *
 * It starts itself after a quiet while (Settings: Screensaver), never over
 * a video or a game; any key or the saver's own close ends it. Every
 * request the web view makes goes through the app's pinned connection,
 * so it trusts exactly the server the app does.
 */
object Screensaver {
    var open by mutableStateOf(false)
    /** does this server have the saver page (an older server doesn't): asked once per server */
    @Volatile internal var availableOn: Triple<String, Boolean, Long>? = null
    @Volatile private var lastInput = SystemClock.elapsedRealtime()

    /** a key, a touch, a controller: the app is in use */
    fun noteActivity() {
        lastInput = SystemClock.elapsedRealtime()
    }

    fun idleMs(): Long = SystemClock.elapsedRealtime() - lastInput

    /** any key while it's up wakes the app and does nothing else. only pause still pauses the music, and so on */
    fun consumeKey(keyCode: Int): Boolean {
        if (!open) return false
        open = false
        noteActivity()
        return !net.ssync.player.MediaKeys.isSoundKey(keyCode)
    }

    private const val PREFS = "soulsync_screensaver"
    /** how long ours keeps the TV awake once it shows, before the TV's own sleep may take over */
    const val HOLD_MS = 2 * 60 * 60_000L
    val IDLE_CHOICES = listOf(0, 2, 5, 10, 15)

    /** minutes of quiet before it starts; 0 never. a tv defaults to 5, a phone to off */
    fun idleMinutes(context: Context, isTv: Boolean): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("idle", if (isTv) 5 else 0)

    fun setIdleMinutes(context: Context, minutes: Int) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("idle", minutes).apply()

    fun scene(context: Context): String? = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("scene", null)
    fun audio(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("audio", false)

    /** settings' own switches: on a tv any key closes the saver, so its own
     *  scene and sound controls can't be reached from the remote */
    fun setScene(context: Context, id: String?) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("scene", id).apply()
    fun setAudio(context: Context, on: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("audio", on).apply()

    /** the server and connection the saver loads from (set by the host) */
    @Volatile internal var source: Pair<String, OkHttpClient>? = null

    /** the server's scenes, (id, name), in its order; empty when it can't say */
    suspend fun scenes(): List<Pair<String, String>> {
        val (base, client) = source ?: return emptyList()
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                client.newCall(Request.Builder().url(base.trimEnd('/') + "/static/screensaver/manifest.json").get().build())
                    .execute().use { res ->
                        if (!res.isSuccessful) return@use emptyList()
                        val arr = org.json.JSONObject(res.body?.string().orEmpty()).optJSONArray("scenes")
                            ?: return@use emptyList()
                        (0 until arr.length()).mapNotNull { i ->
                            val o = arr.optJSONObject(i) ?: return@mapNotNull null
                            val id = o.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                            id to (o.optString("name").takeIf { it.isNotBlank() } ?: id)
                        }
                    }
            }.getOrDefault(emptyList())
        }
    }

    internal fun savePrefs(context: Context, json: String) {
        runCatching {
            val o = org.json.JSONObject(json)
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("scene", o.optString("sceneId").takeIf { it.isNotBlank() && it != "null" })
                .putBoolean("audio", o.optBoolean("audio", false))
                .apply()
        }
    }
}

/** the screensaver over everything, and the watcher that starts it */
@Composable
fun ScreensaverHost(
    baseUrl: String,
    pinnedClient: OkHttpClient,
    isTv: Boolean,
    blocked: Boolean,
    /** music is playing: the saver shows, without its own sound over the song */
    musicPlaying: Boolean = false,
    /** what's playing here, lit on soul city's cinema marquee */
    marqueeTitle: String = "",
    /** with nothing playing, the marquee shows what's on Continue Watching (as the web's does) */
    cityApi: net.ssync.player.PlayerApiClient? = null,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val isBlocked by rememberUpdatedState(blocked)
    // files it loads are kept: the bundle and the art are named by their
    // content, so the next start draws at once instead of after a load
    val saverClient = androidx.compose.runtime.remember(pinnedClient) {
        pinnedClient.newBuilder()
            .cache(okhttp3.Cache(java.io.File(context.cacheDir, "screensaver"), 64L * 1024 * 1024))
            .build()
    }
    LaunchedEffect(baseUrl, saverClient) { Screensaver.source = baseUrl to saverClient }
    LaunchedEffect(isTv, baseUrl) {
        while (true) {
            delay(10_000)
            // watching counts as using the app: the idle clock only starts once
            // the video stops, so a buffer or the gap between two videos can't open it
            if (isBlocked) Screensaver.noteActivity()
            val minutes = Screensaver.idleMinutes(context, isTv)
            if (!Screensaver.open && !isBlocked && minutes > 0 && Screensaver.idleMs() >= minutes * 60_000L &&
                serverHasSaver(baseUrl, pinnedClient)
            ) {
                Screensaver.open = true
            }
        }
    }
    // opened by hand on a server without the page: say nothing, show nothing
    LaunchedEffect(Screensaver.open, baseUrl) {
        if (Screensaver.open && !serverHasSaver(baseUrl, pinnedClient)) Screensaver.open = false
    }
    // a video or a game that starts takes the screen back
    LaunchedEffect(blocked) {
        if (blocked) Screensaver.open = false
        // a video starting or stopping is activity too: the idle clock starts over
        Screensaver.noteActivity()
    }

    // Android TV has a screensaver of its own (the Shield's starts after a few
    // quiet minutes) that came up before ours or over it. while ours is on,
    // the app keeps the screen awake so ours is the one that runs; after
    // ours has shown for a while the hold lets go, so the TV still sleeps
    // by its own settings instead of running all night
    // its own view: the root's flag is the video player's (keeps the screen on
    // while a film plays), and one flag shared by two owners was undone by each
    val view = androidx.compose.runtime.remember { android.view.View(context) }
    AndroidView(factory = { view }, modifier = Modifier.size(0.dp))
    var openedAt by androidx.compose.runtime.remember { mutableStateOf(0L) }
    LaunchedEffect(Screensaver.open) { openedAt = if (Screensaver.open) SystemClock.elapsedRealtime() else 0L }
    LaunchedEffect(isTv) {
        while (true) {
            val minutes = Screensaver.idleMinutes(context, isTv)
            val tooLong = openedAt > 0 && SystemClock.elapsedRealtime() - openedAt > Screensaver.HOLD_MS
            // ours should have started by now and didn't (the server has no
            // saver page, or refused it): let go, so the tv's own screensaver
            // runs instead of a still screen staying lit
            val didntStart = !Screensaver.open && minutes > 0 &&
                Screensaver.idleMs() > minutes * 60_000L + 120_000L
            view.keepScreenOn = isTv && minutes > 0 && !tooLong && !didntStart
            delay(30_000)
        }
    }
    DisposableEffect(view) { onDispose { view.keepScreenOn = false } }
    if (!Screensaver.open) return
    val sceneId = Screensaver.scene(context)
    val sound = Screensaver.audio(context) && !musicPlaying
    // soul city natively when the server has its pack; asked once per server
    var cityPack by androidx.compose.runtime.remember(baseUrl) {
        mutableStateOf(net.ssync.app.player.city.CityPacks.state(baseUrl))
    }
    // the server turned out to serve another pack than the one drawn: read
    // city.json again now (the art of the old one is never drawn meanwhile)
    val stalePack by net.ssync.app.player.city.CityPacks.stale.collectAsState()
    LaunchedEffect(baseUrl, sceneId, stalePack) {
        cityPack = net.ssync.app.player.city.CityPacks.state(baseUrl)
        if (net.ssync.app.player.city.SaverPath.wantsCity(sceneId) &&
            cityPack == net.ssync.app.player.city.SaverPath.Pack.UNKNOWN
        ) {
            net.ssync.app.player.city.CityPacks.load(baseUrl, saverClient)
            cityPack = net.ssync.app.player.city.CityPacks.state(baseUrl)
        }
    }
    // a pack held from before keeps drawing while it's asked for again
    val held = cityPack == net.ssync.app.player.city.SaverPath.Pack.UNKNOWN &&
        net.ssync.app.player.city.CityPacks.pack(baseUrl) != null
    val path = net.ssync.app.player.city.SaverPath.choose(
        sceneId, if (held) net.ssync.app.player.city.SaverPath.Pack.PRESENT else cityPack,
    )
    val url = baseUrl.trimEnd('/') + "/player/screensaver-embed?" + buildString {
        Screensaver.scene(context)?.let { append("scene=").append(java.net.URLEncoder.encode(it, "UTF-8")).append('&') }
        append("audio=").append(if (Screensaver.audio(context) && !musicPlaying) "1" else "0")
    }
    var drawn by androidx.compose.runtime.remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // music starting or stopping changes the sound: the page loads again
        // with it (from the cache, so it's quick)
        when (path) {
            net.ssync.app.player.city.SaverPath.Path.NATIVE -> net.ssync.app.player.city.CityPacks.pack(baseUrl)?.let { pack ->
                NativeCity(baseUrl, saverClient, pack, marqueeTitle, cityApi, sound, onDrawn = { drawn = true })
            }
            net.ssync.app.player.city.SaverPath.Path.WEB -> androidx.compose.runtime.key(url) {
                ScreensaverWebView(url, saverClient, onDrawn = { drawn = true })
            }
            // asking the server for the city's pack: the logo shows meanwhile
            net.ssync.app.player.city.SaverPath.Path.WAIT -> Unit
        }
        // the first start loads the scene: the logo, not a black screen
        androidx.compose.animation.AnimatedVisibility(
            visible = !drawn,
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(900)),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = androidx.compose.ui.Alignment.Center) {
                val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "saver-logo")
                val alpha by pulse.animateFloat(
                    0.35f, 0.9f,
                    androidx.compose.animation.core.infiniteRepeatable(
                        androidx.compose.animation.core.tween(1400),
                        androidx.compose.animation.core.RepeatMode.Reverse,
                    ),
                    label = "saver-logo-alpha",
                )
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(id = net.ssync.app.R.drawable.soulsync_logo),
                    contentDescription = null,
                    modifier = Modifier.size(if (isTv) 96.dp else 72.dp)
                        .graphicsLayer { this.alpha = alpha },
                )
            }
        }
    }
}

/** soul city natively, with what's playing (or Continue Watching's first) on the marquee */
@Composable
private fun NativeCity(
    baseUrl: String,
    client: OkHttpClient,
    pack: net.ssync.app.player.city.CityPack,
    marqueeTitle: String,
    cityApi: net.ssync.player.PlayerApiClient?,
    sound: Boolean,
    onDrawn: () -> Unit,
) {
    androidx.compose.runtime.key(cityApi) {
    net.ssync.app.player.city.CitySaver(
        serverUrl = baseUrl,
        client = client,
        pack = pack,
        marquee = marqueeTitle,
        api = cityApi,
        sound = sound,
        onDrawn = onDrawn,
        // a tap on a phone wakes the app, as a key does
        onTouch = { Screensaver.open = false; Screensaver.noteActivity() },
    )
    }
}

/** the server serves /player/screensaver-embed (SoulSync from Dec 15 2026 on) */
private suspend fun serverHasSaver(baseUrl: String, client: OkHttpClient): Boolean {
    // a yes is kept; a no is asked again after 15 minutes (the server may have been updated)
    Screensaver.availableOn?.let { (url, ok, at) ->
        if (url == baseUrl && (ok || SystemClock.elapsedRealtime() - at < 15 * 60_000L)) return ok
    }
    val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            client.newCall(Request.Builder().url(baseUrl.trimEnd('/') + "/player/screensaver-embed").get().build())
                .execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }
    Screensaver.availableOn = Triple(baseUrl, ok, SystemClock.elapsedRealtime())
    return ok
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ScreensaverWebView(url: String, pinnedClient: OkHttpClient, onDrawn: () -> Unit) {
    var view: WebView? = null
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // the scene's ambient sound plays without a tap
                settings.mediaPlaybackRequiresUserGesture = false
                isFocusable = false
                isFocusableInTouchMode = false
                addJavascriptInterface(Bridge(ctx.applicationContext), "SoulSyncHost")
                webViewClient = PinnedWebViewClient(pinnedClient) {
                    // the page is in; give the scene a moment to paint its first frame
                    postDelayed({ onDrawn() }, 700)
                }
                loadUrl(url)
                view = this
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
    DisposableEffect(Unit) {
        onDispose {
            view?.apply {
                stopLoading()
                loadUrl("about:blank")
                destroy()
            }
        }
    }
}

/** what the page can tell the app: it closed, or a scene / sound was picked */
private class Bridge(private val context: Context) {
    @JavascriptInterface
    fun close() {
        android.os.Handler(android.os.Looper.getMainLooper()).post { Screensaver.open = false; Screensaver.noteActivity() }
    }

    @JavascriptInterface
    fun prefs(json: String) = Screensaver.savePrefs(context, json)
}

/**
 * every request of the saver page through the app's pinned client: the
 * same certificate pin and device token as everything else, and nothing
 * else the web view would trust on its own
 */
private class PinnedWebViewClient(
    private val client: OkHttpClient,
    private val onFinished: () -> Unit,
) : WebViewClient() {
    override fun onPageFinished(view: WebView, url: String?) {
        if (url != null && url != "about:blank") onFinished()
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        if (request.method != "GET") return null
        return try {
            val res = client.newCall(Request.Builder().url(request.url.toString()).get().build()).execute()
            val body = res.body ?: return null
            val type = res.header("Content-Type") ?: "application/octet-stream"
            val mime = type.substringBefore(';').trim()
            val charset = type.substringAfter("charset=", "").trim().ifBlank { null }
            // the server's own headers go through (CORS among them: a script from
            // another address, a server's vite dev server, needs it to run)
            val skip = setOf("content-type", "content-length", "content-encoding", "transfer-encoding", "connection")
            val headers = res.headers.names().filter { it.lowercase() !in skip }
                .associateWith { res.header(it) ?: "" }
            WebResourceResponse(mime, charset, res.code, res.message.ifBlank { "OK" }, headers, body.byteStream())
        } catch (e: Exception) {
            WebResourceResponse("text/plain", "utf-8", 502, "Bad Gateway", emptyMap(), "".byteInputStream())
        }
    }
}
