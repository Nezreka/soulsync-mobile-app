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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
 * The screensaver: the server's own (Soul City, Sea, Voyage and any scene
 * added later), drawn by the web player's renderer in a web view
 * (/player/screensaver-embed). Every scene and all its art come from the
 * server, so the app never falls behind it.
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

    /** any key while it's up wakes the app (the key does nothing else) */
    fun consumeKey(): Boolean {
        if (!open) return false
        open = false
        noteActivity()
        return true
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
fun ScreensaverHost(baseUrl: String, pinnedClient: OkHttpClient, isTv: Boolean, blocked: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val isBlocked by rememberUpdatedState(blocked)
    LaunchedEffect(isTv, baseUrl) {
        while (true) {
            delay(10_000)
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
    LaunchedEffect(blocked) { if (blocked) Screensaver.open = false }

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
    val url = baseUrl.trimEnd('/') + "/player/screensaver-embed?" + buildString {
        Screensaver.scene(context)?.let { append("scene=").append(java.net.URLEncoder.encode(it, "UTF-8")).append('&') }
        append("audio=").append(if (Screensaver.audio(context)) "1" else "0")
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        ScreensaverWebView(url, pinnedClient)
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
private fun ScreensaverWebView(url: String, pinnedClient: OkHttpClient) {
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
                webViewClient = PinnedWebViewClient(pinnedClient)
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
private class PinnedWebViewClient(private val client: OkHttpClient) : WebViewClient() {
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
                .associateWith { res.header(it) ?: "" } + ("Cache-Control" to "no-cache")
            WebResourceResponse(mime, charset, res.code, res.message.ifBlank { "OK" }, headers, body.byteStream())
        } catch (e: Exception) {
            WebResourceResponse("text/plain", "utf-8", 502, "Bad Gateway", emptyMap(), "".byteInputStream())
        }
    }
}
