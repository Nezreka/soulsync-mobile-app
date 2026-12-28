package net.ssync.app.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import net.ssync.player.LanguageChoice
import net.ssync.player.MyLanguages
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlayerSettings
import net.ssync.player.ServerPrefs
import net.ssync.player.SubtitleApiClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/** debug only: the languages in the settings ("settings"), and the panel of a converted film ("panel", or "4k" when the server won't draw on it) */
internal object LanguageSandbox {
    private val languages = listOf("en" to "English", "es" to "Spanish", "fr" to "French", "de" to "German", "it" to "Italian", "pt" to "Portuguese", "ru" to "Russian", "ja" to "Japanese", "ko" to "Korean", "zh" to "Chinese", "nl" to "Dutch", "pl" to "Polish", "sv" to "Swedish")
        .map { LanguageChoice(it.first, it.second) }

    private const val TRACKS = """{"success":true,
        "audio":[{"index":0,"language":"jpn","codec":"flac","channels":6,"default":true},{"index":1,"language":"eng","title":"Dubbed","codec":"dts","channels":6},{"index":2,"language":"eng","title":"Commentary with the director and half of the cast","codec":"aac","channels":2}],
        "subtitles":[{"id":"s0","language":"eng","codec":"subrip","kind":"text"},{"id":"s1","language":"eng","title":"Signs & Songs","codec":"hdmv_pgs_subtitle","kind":"image","forced":true},{"id":"s2","language":"fre","codec":"hdmv_pgs_subtitle","kind":"image"}],"""

    private fun server(how: String) = OkHttpClient.Builder().addInterceptor { chain ->
        val burn = if (how == "4k") "null" else "2"
        val asked = chain.request().method == "PUT"
        val body = TRACKS + """"pick":{"audio":1,"subtitle":${if (asked) "\"s2\"" else "null"},"burn":${if (asked) burn else "null"}}}"""
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()

    @Composable
    fun Show(how: String, api: PlayerApiClient, leave: () -> Unit) {
        if (how == "settings") return Settings()
        val scope = rememberCoroutineScope()
        val tracks = remember { FilmTracks { MyLanguages("en", "en", "auto") } }
        val subs = remember { ServerSubtitleState(SubtitleApiClient("http://sandbox.invalid", server(how)), "movie", "1", scope, tracks = tracks) }
        LaunchedEffect(Unit) {
            subs.refreshTracks()
            tracks.startWith(subs.startWith)
        }
        val context = LocalContext.current
        val player = remember { ExoPlayer.Builder(context).build() }
        AudioSubsSheet(
            player = player, api = api, serverSubs = subs, itemType = "movie", itemId = "1", qualities = emptyList(), selectedQuality = "original",
            usingTranscode = true, audioIndex = tracks.audio, syncMs = 0,
            actions = AudioSubsActions(pickQuality = {}, pickPlayerAudio = { _, _ -> }, pickServerAudio = { tracks.pickConverted(it) }, reloadStream = {}, openSync = {}, dismiss = leave),
        )
    }

    @Composable
    private fun Settings() {
        var now by remember { mutableStateOf(PlayerSettings(audioLanguage = "en", subtitleLanguage = "en", subtitles = "auto", server = ServerPrefs(languages = languages))) }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            LanguageSettingsCard(now, enabled = true, error = null) { key, value ->
                now = when (key) {
                    "audio_language" -> now.copy(audioLanguage = value)
                    "subtitle_language" -> now.copy(subtitleLanguage = value)
                    else -> now.copy(subtitles = value)
                }
            }
        }
    }
}
