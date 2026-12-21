package net.ssync.app.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import net.ssync.app.games.GameInput
import net.ssync.app.games.GameInputHook
import net.ssync.app.games.PcControls
import net.ssync.app.games.PcKeyboardPanel
import net.ssync.app.games.PcTrackpad
import net.ssync.app.games.RemotePlayRow
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.GamesApiClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.ByteArrayOutputStream

/**
 * debug only: remote play's cards, and a PC's mouse mode and keyboard, against
 * a pretend server. nothing is woken or streamed; what a PC would be sent is
 * listed on screen.
 * `am start -n <app id>/net.ssync.app.player.PcPlaySandboxActivity --es screen cards|keyboard|mouse|stopped --ez tv true`
 */
class PcPlaySandboxActivity : ComponentActivity() {
    private val input = GameInput()
    private var pc: PcControls? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val screen = intent.getStringExtra("screen") ?: "cards"
        val tv = intent.getBooleanExtra("tv", true)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            val art = path.endsWith("/art")
            val body = if (art) cover(path.substringAfter("/apps/").substringBefore("/").toIntOrNull() ?: 0)
            else when {
                path.endsWith("/state") -> STATES
                path.endsWith("/apps") -> APPS
                else -> HOSTS
            }.toByteArray()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("ok")
                .body(body.toResponseBody((if (art) "image/png" else "application/json").toMediaType())).build()
        }.build()
        val sent = mutableStateListOf<String>()
        if (screen == "stopped") {
            GameInputHook.active = input
            GameInputHook.onMenu = { sent.add(0, "back") }
        } else if (screen != "cards") {
            val controls = PcControls(input, lifecycleScope)
            controls.send = { m -> runOnUiThread { sent.add(0, m); while (sent.size > 14) sent.removeAt(sent.lastIndex) } }
            controls.setMouse(true)
            if (screen == "keyboard") controls.setKeyboard(true)
            pc = controls
            GameInputHook.active = input
            GameInputHook.pc = controls
            GameInputHook.onMenu = { if (controls.keyboardOpen) controls.setKeyboard(false) else finish() }
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(
                    LocalIsTv provides tv,
                    LocalSoulSyncImageLoader provides remember { coil.ImageLoader.Builder(this).okHttpClient(http).build() },
                ) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF16202B))) {
                        val controls = pc
                        if (screen == "stopped") {
                            Text(sent.joinToString("\n"), color = Color.White, modifier = Modifier.padding(24.dp))
                            androidx.compose.foundation.layout.Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                                net.ssync.app.games.GameStopped(
                                    "PC stream disconnected unexpectedly.", onShown = { GameInputHook.menuOpen = it },
                                    onRetry = { sent.add(0, "try again") }, onBack = { sent.add(0, "back button") },
                                )
                            }
                        } else if (controls == null) {
                            Box(Modifier.padding(top = 40.dp)) { RemotePlayRow(remember { net.ssync.app.games.GameHost.client(net.ssync.player.PlayerApiClient("http://sandbox.invalid", http)) }, 40.dp) }
                        } else {
                            Text(sent.joinToString("\n"), color = Color.White, modifier = Modifier.padding(24.dp))
                            if (!tv) PcTrackpad(controls)
                            if (controls.keyboardOpen) PcKeyboardPanel(controls, hasPad = GameInput.connectedControllers().isNotEmpty(), Modifier.align(Alignment.BottomCenter))
                        }
                    }
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent) = GameInputHook.dispatchKey(event) { super.dispatchKeyEvent(it) } || super.dispatchKeyEvent(event)
    override fun dispatchGenericMotionEvent(ev: MotionEvent) = GameInputHook.dispatchMotion(ev) || super.dispatchGenericMotionEvent(ev)

    override fun onDestroy() {
        pc?.close()
        GameInputHook.active = null
        GameInputHook.pc = null
        GameInputHook.onMenu = null
        GameInputHook.menuOpen = false
        super.onDestroy()
    }

    private fun cover(n: Int): ByteArray {
        val b = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
        fun hue(h: Float, v: Float) = android.graphics.Color.HSVToColor(floatArrayOf((h + 360f) % 360f, 0.7f, v))
        Canvas(b).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 300f, 400f, hue(n * 67f, 0.85f), hue(n * 67f + 60f, 0.3f), Shader.TileMode.CLAMP) })
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private companion object {
        const val HOSTS = """{"can_manage":true,"hosts":[{"id":"a","kind":"chiaki","name":"Living room","model":"PS5","can_play":true},{"id":"c","kind":"moonlight","name":"Gaming PC","model":"PC","can_play":true},{"id":"b","kind":"chiaki","name":"Bedroom","model":"PS4","can_play":true,"account":"Ada","playing":{"by":"Ada","me":false,"session_id":"s"}},{"id":"d","kind":"moonlight","name":"Office","model":"PC","can_play":true}]}"""
        const val STATES = """{"states":{"a":{"state":"standby","running":""},"b":{"state":"awake","running":""},"c":{"state":"awake","running":"Elden Ring"},"d":{"state":"off","running":""}}}"""
        const val APPS = """{"apps":[{"id":"0","title":"Steam Big Picture"},{"id":"1","title":"Desktop"},{"id":"2","title":"Hades II"},{"id":"3","title":"Elden Ring"},{"id":"4","title":"Celeste"}]}"""
    }
}
