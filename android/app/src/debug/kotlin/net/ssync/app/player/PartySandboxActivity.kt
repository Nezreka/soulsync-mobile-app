package net.ssync.app.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.lifecycleScope
import kotlinx.serialization.json.Json
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.PlayerApiClient
import net.ssync.player.WatchParty
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * debug only: the tv watch party screens against a pretend server in memory,
 * nothing leaves the device and nobody is invited.
 * `adb shell am start -n net.ssync.app/.player.PartySandboxActivity --es screen room --es status lobby --ez host true`
 * screen: start (from a page, finish together), pick (from Watching Now), room, panel.
 * status: lobby, scheduled, playing, paused, break.
 */
class PartySandboxActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val screen = intent.getStringExtra("screen") ?: "room"
        val fake = FakePartyServer(intent.getStringExtra("status") ?: "lobby", intent.getBooleanExtra("host", true))
        val api = PlayerApiClient("http://sandbox.invalid", OkHttpClient.Builder().addInterceptor { fake.answer(it) }.build())
        val coordinator = PlaybackCoordinator(api, lifecycleScope, { null })
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalIsTv provides true, LocalSoulSyncImageLoader provides remember { coil.ImageLoader(this@PartySandboxActivity) }) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF101418))) {
                        when (screen) {
                            "start" -> TvPartyStartScreen(
                                api,
                                MobilePartySeed("movie", "1", "Blade Runner 2049", "2017", startAtSec = 2530.0),
                                onDismiss = { finish() },
                                onCreated = { _, _ -> },
                            )
                            "pick" -> TvPartyStartScreen(api, null, onDismiss = { finish() }, onCreated = { _, _ -> })
                            "panel" -> {
                                val p = remember { fake.party() }
                                TvPartyPanel(p, null, muted = false, cooling = false, a = TvPartyPanelActions({}, {}, {}, {}, {}, {}, { finish() }))
                            }
                            else -> {
                                PartyStartPoints.remember("p1", 2530.0)
                                TvPartyRoom("p1", api, coordinator, onDismiss = { finish() })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** a watch party server in memory: the room's state changes as its buttons are pressed */
private class FakePartyServer(private var status: String, private val host: Boolean) {
    private var meReady = host
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    fun party(): WatchParty = json.decodeFromJsonElement(WatchParty.serializer(), json.parseToJsonElement(partyJson()).let { (it as kotlinx.serialization.json.JsonObject)["party"]!! })

    private fun partyJson(): String {
        val now = System.currentTimeMillis() / 1000.0
        val onBreak = status == "break"
        val st = if (onBreak) "paused" else status
        val ready = (if (meReady) 1 else 0) + 1
        val members = listOf(
            """{"profile_id":1,"profile":{"name":"Boulder"},"ready":$host,"is_host":true,"you":$host}""",
            """{"profile_id":2,"profile":{"name":"Mia"},"ready":true,"you":${!host}}""",
            """{"profile_id":3,"profile":{"name":"Sam"},"ready":false,"status":"${if (status == "scheduled") "rsvp" else "joined"}"}""",
        ).joinToString(",")
        val lobby = if (st == "lobby" || st == "scheduled") ""","lobby_track":{"track_id":"9","title":"Tears in Rain","artist":"Vangelis"}""" else ""
        val pee = if (onBreak) ""","pee_break":{"profile_id":2,"profile":{"name":"Mia"},"ends_at":${now + 220}}""" else ""
        val sched = if (status == "scheduled") ""","scheduled_for":${now + 1500}""" else ""
        return """{"success":true,"party":{"id":"p1","host_profile_id":1,"host_profile":{"name":"Boulder"},"is_host":$host,"is_member":true,
            "can_control":$host,"title":"Blade Runner 2049","item_type":"movie","item_id":"1","meta":{"title":"Blade Runner 2049","subtitle":"2017"},
            "status":"$st","control_mode":"host","position":2530,"live_position":2530,"server_now":$now,"member_count":3,"ready_count":$ready,
            "members":[$members],"messages":[{"id":1,"kind":"system","profile":{"name":"Boulder"},"body":"Opened the lobby"},
            {"id":2,"kind":"chat","profile":{"name":"Mia"},"body":"popcorn's ready"}]$lobby$pee$sched}}"""
    }

    fun answer(chain: okhttp3.Interceptor.Chain): Response {
        val req = chain.request()
        val path = req.url.encodedPath
        val body = when {
            path.endsWith("/parties/p1/join") -> {
                meReady = !meReady
                partyJson()
            }
            path.endsWith("/parties/p1/state") -> {
                status = if (status == "playing") "paused" else "playing"
                partyJson()
            }
            path.endsWith("/parties/p1/chat") -> """{"success":true,"message":{"id":${System.nanoTime() % 100000},"kind":"chat","body":"hi"}}"""
            path.endsWith("/parties/p1") -> partyJson()
            path.endsWith("/video-catalog") -> """{"movies":[{"id":1,"title":"Blade Runner 2049","year":2017},{"id":2,"title":"Arrival","year":2016},
                {"id":3,"title":"Dune","year":2021},{"id":4,"title":"Heat","year":1995},{"id":5,"title":"Alien","year":1979}],
                "shows":[{"id":6,"title":"Severance"},{"id":7,"title":"The Bear"}]}"""
            else -> null
        }
        return Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
            .code(if (body == null) 404 else 200).message("sandbox")
            .body((body ?: "{}").toResponseBody("application/json".toMediaType())).build()
    }
}
