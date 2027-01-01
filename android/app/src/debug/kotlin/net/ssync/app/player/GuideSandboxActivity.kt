package net.ssync.app.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.media3.exoplayer.ExoPlayer
import java.io.ByteArrayOutputStream
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.PlayerApiClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * debug only: the guide with a made-up antenna and playlist behind it.
 * `adb shell am start -n <package>/net.ssync.app.player.GuideSandboxActivity [--ez tv true] [--ez mini true]`
 * mini: a small video plays under it. the logos are plain http ones, which only
 * the server can fetch; channel 7's is gone and channel 11 has none
 */
class GuideSandboxActivity : ComponentActivity() {
    private val names = listOf(
        "Harbor 2", "KMRA East HD", "Northlight", "Channel Five", "Pinewood Kids", "Gone Logo TV", "Redline Sports", "Orchard", "Civic 9 News",
        "Nameless", "Meridian Movies", "Saltwater", "Tin Roof Classics", "Ferry Road", "Lantern", "Quarry Rock", "Old Mill", "Bluebird", "Station 44", "Westmark",
    )
    private val shows = listOf("The Long Night", "Paper Lanterns", "Morning Harbor", "Late Edition", "Two Left Shoes", "The Keeper's House", "Sunday Table", "Overtime")

    private fun logo(text: String): ByteArray {
        val b = Bitmap.createBitmap(320, 140, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.HSVToColor(floatArrayOf((text.hashCode() and 0xFFFF) % 360f, 0.55f, 1f)); textSize = 92f; isFakeBoldText = true }
        Canvas(b).drawText(text.take(6), 6f, 102f, p)
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun channels() = JSONArray().apply {
        names.forEachIndexed { i, n ->
            put(JSONObject().put("id", "c$i").put("guide_number", "${i + 2}").put("name", n).put("source_name", "Antenna").put("groups", JSONArray())
                .put("logo", if (n == "Nameless") JSONObject.NULL else "http://192.0.2.7:9191/logos/$i?n=${n.substringBefore(' ')}"))
        }
    }

    private fun programs(from: Long, to: Long) = JSONObject().apply {
        names.indices.forEach { i ->
            val all = JSONArray()
            var at = from
            var k = i
            while (at < to) {
                val long = if ((i + k) % 3 == 0) 3600L else 1800L
                all.put(JSONObject().put("title", shows[k % shows.size]).put("subtitle", "Local - ${names[i]}").put("start_ts", at.toDouble()).put("end_ts", (at + long).toDouble()).put("is_repeat", k % 2))
                at += long
                k++
            }
            put("c$i", all)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val json = "application/json".toMediaType()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            val said = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("sandbox")
            val picture = url.queryParameter("url")
            when {
                url.host != "sandbox.invalid" -> said.code(404).body("".toResponseBody(null))
                picture != null && "n=Gone" in picture -> said.code(502).body("".toResponseBody(null))
                picture != null -> said.code(200).body(logo(picture.substringAfter("n=")).toResponseBody("image/png".toMediaType()))
                url.encodedPath == "/api/live/channels" -> said.code(200).body("""{"success":true,"channels":${channels()}}""".toResponseBody(json))
                url.encodedPath == "/api/live/programs" ->
                    said.code(200).body("""{"success":true,"programs":${programs(url.queryParameter("start")!!.toLong(), url.queryParameter("end")!!.toLong())}}""".toResponseBody(json))
                else -> said.code(404).body("{}".toResponseBody(json))
            }.build()
        }.build()
        val api = PlayerApiClient("https://sandbox.invalid", http)
        val coordinator = PlaybackCoordinator(api, lifecycleScope, { null })
        val tv = intent.getBooleanExtra("tv", false)
        val mini = intent.getBooleanExtra("mini", false)
        SoulSyncColors.applyAccent("violet")
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val pictures = remember { coil.ImageLoader.Builder(this).okHttpClient(http).build() }
                CompositionLocalProvider(LocalIsTv provides tv, LocalSoulSyncImageLoader provides pictures) {
                    val low = LocalConfiguration.current.screenHeightDp < LOW_SCREEN_DP
                    Box(Modifier.fillMaxSize().background(SoulSyncColors.BgPrimary)) {
                        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                            // the room the shell's bar and rail take
                            Box(Modifier.weight(1f).statusBarsPadding().padding(top = 60.dp, start = if (tv || low) 56.dp else 0.dp)) {
                                GuideScreen(api, coordinator, onDeviceRevoked = {})
                            }
                            if (mini) Spacer(Modifier.height(PhoneMiniRoom.of(low).tall))
                        }
                        if (mini) {
                            val exo = remember { ExoPlayer.Builder(this@GuideSandboxActivity).build() }
                            PhoneMiniVideo(
                                exo, ActivePlayable(itemType = "live_tv", itemId = "c3", title = "Paper Lanterns", subtitle = "CH 5 · Channel Five", artworkUrl = null, streamUrl = "", isVideo = true),
                                600_000L, 1_800_000L, true, false, {}, null, null, {}, null, {},
                            )
                        }
                    }
                }
            }
        }
    }
}
