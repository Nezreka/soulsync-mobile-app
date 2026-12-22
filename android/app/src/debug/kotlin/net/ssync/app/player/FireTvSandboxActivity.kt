package net.ssync.app.player

import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.io.File
import java.io.RandomAccessFile
import net.ssync.app.FireTvMenu
import net.ssync.network.isFireTv
import net.ssync.pairing.pairingDeviceName
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.isAndroidTv
import net.ssync.player.DeviceCaps
import net.ssync.player.PlayerApiClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.buffer
import okio.source

/**
 * debug only: what a fire tv does differently, against a pretend server that
 * plays a file pushed to the app's own folder. nothing is recorded. every
 * request and step is logged under FireTvBox.
 * `adb push t.mp4 /sdcard/Android/data/<package>/files/t.mp4`, or on a real fire tv
 * `adb push t.mp4 /data/local/tmp/` then `adb shell run-as <package> cp /data/local/tmp/t.mp4 files/t.mp4`
 * `adb shell am start -n <package>/net.ssync.app.player.FireTvSandboxActivity --es screen film|converted|live|menu|away|says [--es file t.mp4]`
 */
class FireTvSandboxActivity : ComponentActivity() {
    private fun say(what: String) {
        Log.i("FireTvBox", what)
    }

    // the same hook MainActivity has
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        super.dispatchKeyEvent(event) || (isFireTv() && FireTvMenu.handle(event, window.decorView) { super.dispatchKeyEvent(it) })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val screen = intent.getStringExtra("screen") ?: "film"
        say("fire tv ${isFireTv()}, tv ${isAndroidTv()}, name ${pairingDeviceName(this)}")
        val name = intent.getStringExtra("file") ?: "t.mp4"
        // fire os lets nobody but the app into its folder on the sdcard, so its own storage counts too
        val file = File(filesDir, name).takeIf { it.exists() } ?: File(getExternalFilesDir(null), name)
        val http = OkHttpClient.Builder().addInterceptor { chain -> answer(chain.request(), file, screen) }.build()
        val api = PlayerApiClient("http://sandbox.invalid", http)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(
                    LocalIsTv provides isAndroidTv(),
                    LocalSoulSyncImageLoader provides remember { coil.ImageLoader(this) },
                ) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF101418))) {
                        when (screen) {
                            "menu" -> Cards()
                            "away" -> Away()
                            "says" -> LaunchedEffect(Unit) { say("caps ${DeviceCaps.of(this@FireTvSandboxActivity).query()}") }
                            else -> VideoPlayerOverlay(
                                item = ActivePlayable(
                                    itemType = "movie", itemId = "7", title = "Test film", streamUrl = "http://sandbox.invalid/stream/7",
                                    isVideo = true, durationMs = 180_000L, isLiveGuide = screen == "live",
                                ),
                                api = api,
                                pinnedHttpClient = http,
                                onClose = { pos, _ -> say("closed at $pos") },
                                onSaveProgress = { pos, _ -> say("saved $pos") },
                            )
                        }
                    }
                }
            }
        }
    }

    /** two cards: the first has a held-OK menu, the second only opens */
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    @Composable
    private fun Cards() {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { first.requestFocus() }
        Row(Modifier.padding(80.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Box(
                Modifier.size(160.dp).focusRequester(first).background(Color.DarkGray)
                    .combinedClickable(onLongClick = { say("menu of card 1") }) { say("card 1 opened") },
            ) { Text("has a menu") }
            Box(Modifier.size(160.dp).background(Color.Gray).clickable { say("card 2 opened") }) { Text("opens") }
        }
    }

    /** does a state change made as the app leaves run its effects before the return? */
    @Composable
    private fun Away() {
        var here by remember { mutableStateOf(true) }
        val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        DisposableEffect(life) {
            val o = LifecycleEventObserver { _, e ->
                if (e == Lifecycle.Event.ON_STOP) { say("away: stopped"); here = false }
                if (e == Lifecycle.Event.ON_START) { say("away: started"); here = true }
            }
            life.addObserver(o)
            onDispose { life.removeObserver(o) }
        }
        DisposableEffect(here) {
            say("away: effect runs, here=$here")
            onDispose { say("away: effect disposed, here was $here") }
        }
        androidx.compose.animation.AnimatedVisibility(here, exit = androidx.compose.animation.fadeOut()) {
            DisposableEffect(Unit) { onDispose { say("away: faded content disposed") } }
            Text("on screen")
        }
    }

    private fun answer(req: Request, file: File, screen: String): Response {
        val path = req.url.encodedPath
        val range = req.header("Range")
        if ("presence" !in path) say("ask $path?${req.url.query.orEmpty()} ${range.orEmpty()}".trim())
        fun reply(code: Int) = Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("sandbox")
        fun json(body: String) = reply(200).body(body.toResponseBody("application/json".toMediaType())).build()
        return when {
            path.startsWith("/api/player/playable/") && screen == "converted" ->
                json("""{"url":"/stream/7","duration":180,"transcode":{"reason":"sandbox"}}""")
            path.startsWith("/api/player/playable/") -> json("""{"url":"/stream/7","duration":180}""")
            path.endsWith("/start") -> req.url.queryParameter("t").let { json("""{"start":$it,"seek":$it}""") }
            path.startsWith("/stream/") || path.startsWith("/api/player/transcode/") -> {
                val from = range?.removePrefix("bytes=")?.substringBefore("-")?.toLongOrNull()?.takeIf { path.startsWith("/stream/") }
                val raf = RandomAccessFile(file, "r").apply { seek(from ?: 0L) }
                val left = raf.length() - (from ?: 0L)
                val body = java.nio.channels.Channels.newInputStream(raf.channel).source().buffer().asResponseBody("video/mp4".toMediaType(), left)
                reply(if (from != null) 206 else 200).body(body).apply {
                    if (path.startsWith("/stream/")) header("Accept-Ranges", "bytes")
                    if (from != null) header("Content-Range", "bytes $from-${raf.length() - 1}/${raf.length()}")
                }.build()
            }
            else -> reply(404).body("{}".toResponseBody("application/json".toMediaType())).build()
        }
    }
}
