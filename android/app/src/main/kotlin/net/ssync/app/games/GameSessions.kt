package net.ssync.app.games

import android.content.Context
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import net.ssync.app.player.TvReturnFocus
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.GameSession
import net.ssync.player.GameStart
import net.ssync.player.GamesApiClient
import net.ssync.player.GamesResult
import net.ssync.player.LoadedState
import net.ssync.player.ServerState

/** what a game's session needs around the picture: starting it, waiting for you, and who else plays on this screen */

/** a server that restarts is back sooner */
private const val SERVER_BACK_MS = 60_000L
private const val START_MS = 600_000L
private const val ASK_EVERY_MS = 2_000L
/** what nginx and Cloudflare answer when the server takes longer than they wait */
private val CUT_SHORT = setOf(504, 524)

/**
 * [again]: a try after the first. the game may have stopped because the server
 * did, and that's back in a moment: a press that comes too early counts too
 * ([onAway]: it's waiting for that). and a proxy that lost patience isn't the
 * end of a start: asking again joins it
 */
internal suspend fun startGame(
    games: GamesApiClient, gameId: Int, clientKind: String, resume: Boolean, again: Boolean,
    now: () -> Long = { System.nanoTime() / 1_000_000 }, onAway: (Boolean) -> Unit = {},
): GamesResult<GameStart> {
    val pressed = now()
    fun within(ms: Long) = now() - pressed < ms
    var ask = again
    while (true) {
        while (ask) {
            val state = games.serverState()
            if (state == ServerState.Up) break
            if (!within(SERVER_BACK_MS)) {
                return GamesResult.Failed(if (state == ServerState.Starting) "SoulSync is still starting." else GamesApiClient.UNREACHABLE)
            }
            onAway(true)
            delay(ASK_EVERY_MS)
        }
        onAway(false)
        val r = startOnce(games, gameId, clientKind, resume)
        val cutShort = r is GamesResult.Failed && r.code in CUT_SHORT
        when {
            r !is GamesResult.Failed -> return r
            cutShort && !within(START_MS) -> return r.copy(message = "The game takes too long to start.")
            !cutShort && !(again && r.away && within(SERVER_BACK_MS)) -> return r
        }
        ask = true
        delay(ASK_EVERY_MS)
    }
}

/** a big game takes a while to start: backing out meanwhile still puts it away, and frees its place */
private suspend fun startOnce(games: GamesApiClient, gameId: Int, clientKind: String, resume: Boolean): GamesResult<GameStart> {
    val ask = outliving.async { games.start(gameId, clientKind, instantResume = resume) }
    try {
        return ask.await()
    } catch (e: kotlinx.coroutines.CancellationException) {
        // one that was running before is somebody's on another screen
        outliving.launch {
            (ask.await() as? GamesResult.Ok)?.data?.takeIf { it.resumedFrom != "running" }?.let { games.park(it.session.id, leftEarly = true) }
        }
        throw e
    }
}

/** the players of [session] on this screen only: the seats its other controllers have */
internal fun localSeats(session: GameSession): Set<Int> = session.slots.mapNotNull { (slot, who) ->
    slot.toIntOrNull()?.takeIf { it > 1 && ((who as? JsonObject)?.get("local") as? JsonPrimitive)?.content == "true" }
}.toSet()

/** someone on another screen is in this game: it isn't only ours to stop */
internal fun hasGuests(session: GameSession): Boolean =
    session.driverProfileId != session.hostProfileId || session.slots.keys.mapNotNull { it.toIntOrNull() }.any { it > 1 && it !in localSeats(session) }

/** the server answered, and it's a no. an older one has no such call at all, and says that in several ways */
internal fun saidNo(r: GamesResult.Failed): Boolean = r.code in 400..499

/** what Load did, in words: the game may not take a state another version of its emulator saved */
internal fun loadedWords(r: GamesResult<LoadedState>): String = when (r) {
    is GamesResult.Ok -> if (r.data.loaded) "Loaded" else r.data.toast ?: r.data.error ?: "Couldn't load"
    is GamesResult.Failed -> when (r.code) {
        404 -> "Nothing saved yet"
        400 -> "Nothing saved since the game started" // an older server can't look any further back
        else -> r.message
    }
    GamesResult.Revoked -> "Couldn't load"
}

/** the game waits while the app is off the screen: it ran on with nobody at it */
internal class GameAway(private val games: GamesApiClient) {
    private var asked: Deferred<Unit>? = null

    fun leave(sessionId: String) {
        asked = outliving.async {
            val now = (games.session(sessionId) as? GamesResult.Ok)?.data
            if (now == null || !hasGuests(now)) games.pause(sessionId)
        }
    }

    /** back: true when it goes on, false when it has to be started again (from where it was) */
    suspend fun back(sessionId: String): Boolean {
        (asked ?: return true).await()
        asked = null
        repeat(3) {
            val r = games.resume(sessionId)
            if (r !is GamesResult.Failed) return true
            if (saidNo(r)) {
                // put away meanwhile, or a server from before it could: its Instant Resume was just made
                games.park(sessionId)
                return false
            }
            delay(1000) // the network may only just be back, and a game still paused has no picture
        }
        return true
    }
}

/**
 * More controllers on this screen, each its own player: a PC takes four, an
 * emulated game as many as it has seats for. One with no seat to give (a
 * single-player game, someone else's game) plays along as this screen's player.
 */
internal class OtherPlayers(
    private val games: GamesApiClient,
    private val request: GameRequest,
    private val input: GameInput,
    private val clientKind: String,
    private val scope: CoroutineScope,
    private val say: (String) -> Unit,
) {
    @Volatile private var sessionId: String? = null
    /** the PC's bridge tells controllers apart. one from before says each is the first, and two fought over it */
    private val manyPlayers = MutableStateFlow<Boolean?>(null)
    /** seats this screen has with nobody in them: its controllers', from before the app was away */
    private val spare = sortedSetOf<Int>()

    /** the game can have more players on this screen */
    val possible = request is GameRequest.Play || (request is GameRequest.Remote && !request.host.isPlayStation)

    fun sees(session: GameSession) {
        if (sessionId == session.id) return
        sessionId = session.id
        val seats = localSeats(session)
        input.reseat(seats)
        synchronized(spare) {
            spare.clear()
            spare += seats.filter { input.padOf(it) == null }
        }
    }

    /** the other end answered, and reads input packets of [version] */
    fun answered(version: Int) {
        manyPlayers.value = version >= 2
    }

    fun set(apart: Boolean) {
        input.onAnother = if (apart && possible) ::ask else null
        if (!apart) gone(input.shareAll())
    }

    /** the seats of controllers that left */
    fun gone(slots: List<Int>) {
        val id = sessionId ?: return
        if (request !is GameRequest.Play) return
        for (slot in slots) outliving.launch { games.coopLeave(id, slot) }
    }

    private fun ask(device: Int) {
        if (request is GameRequest.Remote) {
            scope.launch {
                val slot = if (manyPlayers.first { it != null } == true) (2..4).firstOrNull { input.padOf(it) == null } else null
                input.seat(device, slot)
                if (slot != null) say("Controller $slot connected")
            }
            return
        }
        scope.launch {
            val id = sessionId
            val kept = synchronized(spare) { spare.firstOrNull()?.also { spare -= it } }
            val slot = kept ?: if (id == null) null else (games.coopAdd(id, clientKind) as? GamesResult.Ok)?.data?.slot
            input.seat(device, slot)
            if (slot != null) say("That controller is player $slot")
        }
    }
}

/** the most pictures a second this screen and its decoder take: a PC can send more than 60 */
internal fun screenFps(context: Context): Int = runCatching {
    val display = if (Build.VERSION.SDK_INT >= 30) context.display!!
    else @Suppress("DEPRECATION") (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
    val now = display.mode
    val most = display.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
        .maxOf { it.refreshRate }
    val fps = if (most >= 119f) 120 else if (most >= 89f) 90 else 60
    if (fps > 60 && decodes(fps)) fps else 60
}.getOrDefault(60)

private fun decodes(fps: Int): Boolean = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { c ->
    !c.isEncoder && !(Build.VERSION.SDK_INT >= 29 && c.isSoftwareOnly) && runCatching {
        c.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities.areSizeAndRateSupported(1920, 1080, fps.toDouble())
    }.getOrDefault(false)
}

/** a TV remote stays on what's drawn over the page: its arrows went on into the page underneath */
@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.keepsFocus(): Modifier = focusProperties { exit = { FocusRequester.Cancel } }.focusGroup()

/** a game over the page took the highlight, and it went with the game: back to where it was */
@Composable
internal fun GameFocusReturn(pageHasFocus: () -> Boolean, page: FocusRequester) {
    val isTv = LocalIsTv.current
    val playing = GameHost.request != null
    val was = remember { booleanArrayOf(false) }
    LaunchedEffect(playing) {
        val back = was[0] && !playing
        was[0] = playing
        if (!back || !isTv) return@LaunchedEffect
        repeat(8) {
            withFrameNanos { }
            if (pageHasFocus()) return@LaunchedEffect
            if (!TvReturnFocus.restore()) runCatching { page.requestFocus() }
            delay(60)
        }
    }
}
