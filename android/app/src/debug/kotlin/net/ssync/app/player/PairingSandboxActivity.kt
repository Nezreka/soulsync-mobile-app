package net.ssync.app.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import net.ssync.connect.DeviceCodeClient
import net.ssync.pairing.PairingScreen
import net.ssync.pairing.PairingSignInPreview
import net.ssync.pairing.PairingViewModel
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.storage.PairedServerRecord
import net.ssync.storage.ServerVault
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * debug only. `adb shell am start -n net.ssync.app/.player.PairingSandboxActivity --ez tv false --es code ABCD... [--es short ABC-123]`:
 * the real first pairing screen as a phone (or tv) at whatever size the screen is,
 * for checking it on handheld sizes (`wm size`). nothing is saved. short: it opens with that code to type elsewhere.
 * `--es signin password|sso [--es name Den]`: the sign-in page that comes after it.
 */
class PairingSandboxActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tv = intent.getBooleanExtra("tv", false)
        val code = intent.getStringExtra("code").orEmpty()
        val short = intent.getStringExtra("short")
        val signIn = intent.getStringExtra("signin")
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalIsTv provides tv) {
                    if (signIn != null) {
                        Box(Modifier.fillMaxSize().background(Color(0xFF0A0C14)).padding(24.dp).verticalScroll(rememberScrollState()), Alignment.Center) {
                            PairingSignInPreview(if (signIn == "sso") emptyList() else listOf("password"), intent.getStringExtra("name")) {}
                        }
                        return@CompositionLocalProvider
                    }
                    val vm = remember {
                        PairingViewModel(vault = object : ServerVault {
                            override suspend fun load(): PairedServerRecord? = null
                            override suspend fun save(record: PairedServerRecord) = Unit
                            override suspend fun clear() = Unit
                        }, deviceCodes = short?.let(::codes), codeFirst = tv).also {
                            if (code.isNotBlank()) it.onCodeChanged(code)
                            if (short != null && !tv) it.startShortCode()
                        }
                    }
                    PairingScreen(viewModel = vm, onPaired = {}, onTryDemo = {})
                }
            }
        }
    }

    /** connect.ssync.net as far as this page goes: one code, and nobody types it */
    private fun codes(short: String) = DeviceCodeClient(okHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
        val asked = chain.request()
        val said = when {
            asked.url.encodedPath.endsWith("/status") -> """{"ok":true,"version":"0.2.0","time":"t","features":["device_codes"]}"""
            asked.url.encodedPath.endsWith("/poll") -> """{"state":"waiting"}"""
            else -> """{"short_code":"$short","poll_token":"t","session_hash":"${"ab".repeat(32)}","expires_in":600,"interval":5}"""
        }
        Response.Builder().request(asked).protocol(Protocol.HTTP_1_1).message("sandbox").code(200).body(said.toResponseBody("application/json".toMediaType())).build()
    }.build())
}
