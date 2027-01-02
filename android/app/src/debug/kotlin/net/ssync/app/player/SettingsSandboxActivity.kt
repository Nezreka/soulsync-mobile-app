package net.ssync.app.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.PlayerApiClient
import net.ssync.storage.PairedServerRecord
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject

/**
 * debug only: the settings of a made-up server, answered in here.
 * `adb shell am start -n <package>/net.ssync.app.player.SettingsSandboxActivity
 * [--es page MUSIC|LINK|...] [--es state old|off|member|joins|password|nopin|plain] [--ez tv true]`
 * the way back out of a page is the system's, the app's top bar isn't here.
 * the code is anything but ZZZ999, the pin is 4711. plain: a server too old for most of it
 */
class SettingsSandboxActivity : ComponentActivity() {
    private val state by lazy { intent.getStringExtra("state") ?: "" }
    private var settings = JSONObject(
        """{"share_activity":true,"autoplay_next":true,"skip_intro":"auto","skip_credits":"ask","skip_recap":"never","still_watching_after":3,"accent_color":"violet"}""",
    )

    private fun rest() = JSONObject(
        """{"ask_resume":true,"keep_music_going":true,"play_missing_songs":false,"loudness_mode":"smart","loudness_target":-18,"loudness_preamp":0,"loudness_prevent_clipping":true,
        "audio_language":"en","subtitle_language":"en","subtitles":"auto","show_youtube_titles":true,"video_loudness":true,"canvas_theme":"dark"}""",
    )

    private fun answer(method: String, path: String, body: String): Pair<Int, String> {
        fun no(code: Int, error: String, words: String) = code to """{"success":false,"error":"$error","message":"$words"}"""
        return when {
            path == "/api/player/settings" -> {
                if (method != "GET") JSONObject(body).let { new -> new.keys().forEach { settings.put(it, new.get(it)) } }
                200 to """{"success":true,"settings":$settings,"server":{"name":"The Attic"},"song_kbps":[320,192,128],"languages":[{"code":"en","name":"English"},{"code":"es","name":"Spanish"},{"code":"ja","name":"Japanese"},{"code":"ru","name":"Russian"}],"social":true}"""
            }
            path == "/api/devices/link" && state == "old" -> no(403, "device_not_allowed", "Paired devices can't use this.")
            path == "/api/devices/link" -> 200 to JSONObject().put("success", true).put("available", state != "off").put("allowed", state != "member")
                .put("words", if (state == "off") "Your server isn't connected to the internet service this needs. Turn it on under Settings, Devices, Reach from outside." else JSONObject.NULL)
                .put("proof", if (state == "nopin") JSONObject.NULL else if (state == "password") "password" else "pin")
                .put("profile_name", "Mara").put("fingerprint", "ae0396a668c3").toString()
            path.endsWith("/link/claim") ->
                if ("ZZZ-999" in body) no(404, "claim_failed", "That code didn't work. Check the code on the device's screen, or start again there for a new one.")
                else 200 to """{"success":true,"claim":{"claim_id":"c1","device_name":"Living room TV","app":"SoulSync Player","app_version":"1.0.35","binds_profile":${state == "joins"}},"profile_name":"Mara"}"""
            path.endsWith("/approve") -> if (state == "nopin" || "4711" in body) 200 to """{"success":true}""" else no(403, "proof_wrong", "That isn't right. Try again.")
            path == "/api/player/commercials/config" ->
                200 to """{"enabled":true,"era":"90s","mode":"cable","can_edit":true,"clips":[],"status":{"total_count":84,"cached_count":84,"cache_mb":212,"max_cache_mb":500}}"""
            path == "/api/player/issues" ->
                200 to """{"success":true,"can_manage":true,"open_count":1,"issues":[{"id":1,"profile_name":"Theo","item_type":"episode","title":"The Long Night, episode 4","category":"audio","note":"The sound is about a second late from the middle on.","file_path":"/tv/The Long Night/S01E04.mkv","status":"open"},{"id":2,"profile_name":"Mara","item_type":"movie","title":"Paper Lanterns","category":"playback","status":"resolved"}]}"""
            path == "/api/player/notifications/prefs" ->
                200 to """{"success":true,"kinds":[{"id":"new_episode","label":"New episodes","help":"Of shows you watch"},{"id":"featured_movie","label":"Films worth your time","help":"Now and then, never every day"},{"id":"home_memories","label":"Home videos from this day","help":"What you filmed on this day in other years"},{"id":"admin","label":"Messages from your admin","locked":true}],"prefs":{"kinds":{"new_episode":true,"featured_movie":false,"home_memories":true},"quiet_hours":true,"quiet_start":"22:00","quiet_end":"08:00","timezone":"Europe/Oslo"}}"""
            path == "/api/player/social" -> 200 to """{"success":true,"enabled":true,"prefs":{"see":"everyone","tell_sender":true,"rate_prompt":true}}"""
            path == "/api/devices/me/switch-profiles" -> 200 to """{"success":true,"profiles":[{"id":2,"name":"Mara","needs":"pin","active":true}]}"""
            path.startsWith("/api/devices/link/") -> 200 to """{"success":true}"""
            else -> 404 to "{}"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (state != "plain") rest().let { all -> all.keys().forEach { settings.put(it, all.get(it)) } }
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val asked = chain.request()
            val body = asked.body?.let { b -> okio.Buffer().also { b.writeTo(it) }.readUtf8() }.orEmpty()
            val (code, said) = answer(asked.method, asked.url.encodedPath, body)
            Response.Builder().request(asked).protocol(Protocol.HTTP_1_1).message("sandbox").code(code).body(said.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val api = PlayerApiClient("http://sandbox.invalid", http)
        val record = PairedServerRecord(
            lookupId = "sandbox", serverPubkey = "", certFingerprintSha256 = "ae0396a668c3", candidateAddresses = emptyList(),
            lastWorkingBaseUrl = "http://sandbox.invalid", deviceToken = "", serverName = "The Attic", profileId = "2", profileName = "Mara",
        )
        val tv = intent.getBooleanExtra("tv", false)
        val page = intent.getStringExtra("page")
        SoulSyncColors.applyAccent("violet")
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalIsTv provides tv) {
                    Box(Modifier.fillMaxSize().background(SoulSyncColors.BgPrimary)) {
                        Box(if (tv) Modifier.fillMaxSize() else Modifier.fillMaxSize().statusBarsPadding().padding(top = 60.dp)) {
                            if (page == null || tv) SettingsScreen(record, api, onCustomizeHome = {}, onUnpair = {})
                            else PhoneSettingsScreen(rememberSettingsDesk(record, api) {}, {}, {}, PhoneSettings.valueOf(page))
                        }
                    }
                }
            }
        }
    }
}
