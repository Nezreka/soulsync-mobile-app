package net.ssync.app.player

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.ssync.app.player.skins.rememberCoverColors
import net.ssync.player.HearEar
import net.ssync.player.HearRecording
import net.ssync.player.HearResult
import net.ssync.player.HearWav
import net.ssync.player.HearWish
import net.ssync.player.HeardSong
import net.ssync.player.HeardSongs
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Hear with made-up songs and a made-up room. --es hear idle|listen|quiet|
 * search|others|none|low|failed|ask|found|elsewhere|likely, and the same with
 * lock- in front. bare is one without a cover
 */
internal object HearSandbox {
    private fun song(i: Int, here: Boolean = true, liked: Boolean? = false, wanted: Boolean? = false, tier: String = "match") = HearResult(
        tier = tier, inLibrary = here, trackId = if (here) i + 1 else null, albumId = i, artistId = i,
        recording = HearRecording(title = SONGS[i].first, artist = SONGS[i].second, album = SONGS[i].third, imageUrl = "http://sandbox.invalid/art/$i.png"),
        liked = liked, wanted = wanted, source = if (here) "local" else "network", witnesses = if (here) 0 else 3,
        songAtS = if (here) 88.0 else null, durationMs = 252_000, micAt = SystemClock.elapsedRealtime() - 6_000,
    )

    private fun ui(mode: String): HearUi = when (mode) {
        "listen", "quiet" -> HearUi.Listening(searching = false)
        "wider" -> HearUi.Listening(searching = false, others = true)
        "search" -> HearUi.Listening(searching = true)
        "others" -> HearUi.Listening(searching = true, others = true)
        "none" -> HearUi.NoMatch(askedOthers = false)
        "low" -> HearUi.CouldntHear
        "failed" -> HearUi.Failed("Hear can't listen without the microphone. Allow it for SoulSync and try again.", settings = true)
        "ask" -> HearUi.FirstAsk
        "found" -> HearUi.Found(song(0))
        "long" -> HearUi.Found(song(1, liked = true))
        "elsewhere" -> HearUi.Found(song(4, here = false))
        "bare" -> HearUi.Found(song(4, here = false).let { it.copy(albumId = null, recording = it.recording?.copy(imageUrl = null)) })
        "likely" -> HearUi.Found(song(3, here = false, tier = "likely"))
        else -> HearUi.Idle
    }

    @Composable
    fun Show(asked: String, context: Context, api: PlayerApiClient, coordinator: PlaybackCoordinator) {
        val locked = asked.startsWith("lock-")
        val mode = asked.removePrefix("lock-")
        val scope = rememberCoroutineScope()
        val listening = remember { HearListening(scope, server = { null }, quiet = {}, onDeviceRevoked = {}) }
        var ui by remember { mutableStateOf(ui(mode)) }
        LaunchedEffect(Unit) { withContext(Dispatchers.Default) { room(listening.live, if (mode == "quiet") 0.002 else 0.5) } }
        val heard = remember {
            val prefs = context.getSharedPreferences("hear_sandbox", Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            prefs.edit().putString("list", HeardSongs.write((0..6).map { HeardSong(now - LONG_AGO[it] * 60_000L, song(it % 5, liked = it == 1)) })).commit()
            HearHeard(prefs, "list").also { if (mode == "new") it.clear() }
        }
        val found = ui as? HearUi.Found
        if (locked) {
            val kept = remember(found) { found?.let { f -> HearKeeping(scope, f.result, { _, on -> MusicApiResult.Success(on) }, { MusicApiResult.Success(HearWish("wishlist")) }, {}) } }
            val art = found?.result?.hearCover(api)
            HearLockPage(
                ui, listening.live, tooQuiet = mode == "quiet", kept, rememberHearColors(rememberCoverColors(art)),
                onListen = { ui = HearUi.Listening(false) }, onStop = { ui = HearUi.Listening(true) }, onOpen = {}, onClose = {},
                sung = if (found?.result?.inLibrary == true) ({ HearSung(found.result, api) }) else null,
            ) { SoulSyncArtwork(url = art, contentDescription = null, fallbackIcon = Icons.Default.MusicNote, modifier = it) }
        } else Box(Modifier.fillMaxSize().background(Color(0xFF07070A))) {
            when {
                found != null -> HearFoundPage(found.result, api, coordinator, heard, {}, {}, onBack = { ui = HearUi.Idle }, onAgain = { ui = HearUi.Listening(false) })
                ui == HearUi.FirstAsk -> HearFirstAsk({ ui = HearUi.Listening(false) }, { ui = HearUi.Idle })
                else -> HearStage(
                    if (mode == "quiet") HearUi.Listening(false) else ui, listening, heard, api,
                    onTap = { ui = if (ui is HearUi.Listening) HearUi.Found(song(0)) else HearUi.Listening(false) }, onSearch = {}, onSong = { ui = HearUi.Found(it) },
                )
            }
        }
    }

    /** a beat, a few held notes and a hat, as a microphone would bring them */
    private suspend fun room(live: HearLive, strength: Double) {
        val rate = HearWav.SAMPLE_RATE
        val n = rate / 20
        val ear = HearEar()
        var t = 0L
        live.since = SystemClock.elapsedRealtime()
        while (true) {
            if (live.part() >= 1f) live.since = SystemClock.elapsedRealtime()
            val pcm = ShortArray(n) {
                val s = (t + it).toDouble() / rate
                val beat = s % 0.5
                val off = (s + 0.25) % 0.5
                val kick = sin(2 * PI * 95 * s) * exp(-beat * 11) * 0.9
                val held = listOf(220.0, 277.2, 329.6, 440.0, 880.0).sumOf { hz -> sin(2 * PI * hz * s) * 0.09 * (1 + sin(s * 2 + hz)) }
                val hat = (Random.nextDouble() - 0.5) * 0.25 * exp(-off * 30)
                ((kick + held + hat) * strength * 26_000).toInt().coerceIn(-32_000, 32_000).toShort()
            }
            live.sound = ear.hear(pcm, n)
            t += n
            delay(50)
        }
    }

    private val LONG_AGO = listOf(4, 190, 1_600, 4_400, 7_300, 20_000, 40_000)
    private val SONGS = listOf(
        Triple("Paper Lanterns", "The Quiet Harbour", "Low Tide"),
        Triple("Everything We Said When the Lights Went Out in September", "Marlow & the Long Way Home", "Letters, Vol. 2"),
        Triple("Weiß", "Nordlicht", "Weiß"),
        Triple("Ночь", "Город", "Окна"),
        Triple("Green Room", "Ada Fields", "Green Room"),
    )
}
