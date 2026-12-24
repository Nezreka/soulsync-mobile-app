package net.ssync.app.games

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.app.player.tvReturnTarget
import net.ssync.app.R
import net.ssync.app.player.LocalSoulSyncImageLoader
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.GamesApiClient
import net.ssync.player.GamesResult
import net.ssync.player.RemoteApp
import net.ssync.player.RemoteHost
import net.ssync.player.RemoteHostList
import net.ssync.player.RemoteState

/** a console user's passcode: 4 to 8 digits, as the server takes it */
internal fun passcodeReady(digits: String): Boolean = digits.length in 4..8 && digits.all { it.isDigit() }

/** what it's doing, in a line */
internal fun remoteLine(host: RemoteHost, state: RemoteState?): String = when {
    host.playing != null -> if (host.playing!!.me) "You're playing" else "${host.playing!!.by.ifBlank { "Someone" }} is playing"
    !host.canPlay -> "Needs a bridge update in SoulSync's settings"
    state == null -> ""
    state.state == "awake" -> if (state.running.isBlank()) "Ready" else "On · ${state.running}"
    state.state == "standby" -> "Rest mode · wakes when you play"
    host.isPlayStation -> "Not answering"
    else -> "Asleep or off · Play tries to wake it"
}

/** the dot beside it */
private fun remoteDot(host: RemoteHost, state: RemoteState?): Color = when {
    host.playing != null -> SoulSyncColors.Accent
    state?.state == "awake" -> Color(0xFF3DD68C)
    state?.state == "standby" -> Color(0xFFFFB224)
    else -> Color.White.copy(alpha = 0.35f)
}

/**
 * The paired PS5s, PS4s and PCs on the Games page: an admin's, and any an
 * admin shared with this profile. Nothing at all otherwise.
 */
@Composable
internal fun RemotePlayRow(games: GamesApiClient, pad: Dp, onFocused: (RemoteHost, RemoteState?) -> Unit = { _, _ -> }) {
    var list by remember { mutableStateOf(RemoteHosts.last) }
    var states by remember { mutableStateOf(RemoteHosts.states) }
    var picking by remember { mutableStateOf<RemoteHost?>(null) }
    var busy by remember { mutableStateOf<RemoteHost?>(null) }
    var asked by remember { mutableIntStateOf(0) }
    // not while something plays over it: the consoles were asked every 20 s through a whole game
    val covered = GameHost.request != null
    LaunchedEffect(asked, covered) {
        while (!covered) {
            (games.remoteHosts() as? GamesResult.Ok)?.let { list = it.data; RemoteHosts.last = it.data }
            if (list.hosts.isNotEmpty()) (games.remoteStates() as? GamesResult.Ok)?.let { states = it.data; RemoteHosts.states = it.data }
            delay(20_000)
        }
    }
    if (list.hosts.isEmpty()) return
    val isTv = LocalIsTv.current
    Column {
        Text(
            "Remote play", color = Color.White, fontSize = if (isTv) 14.5.sp else 17.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = pad, bottom = 10.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(list.hosts, key = { it.id }) { h ->
                RemoteHostCard(games, h, states[h.id], onFocused = { onFocused(h, states[h.id]) }, modifier = if (isTv) Modifier.tvReturnTarget("games", -1, "host-${h.id}") else Modifier) {
                    when {
                        h.playing?.me == false -> busy = h
                        !h.canPlay -> Unit
                        // a console has one thing to start; a PC has its games
                        h.isPlayStation -> GameHost.request = GameRequest.Remote(h)
                        else -> picking = h
                    }
                }
            }
        }
    }
    picking?.let { h ->
        RemoteAppsDialog(games, h, onDismiss = { picking = null }) { app ->
            picking = null
            GameHost.request = GameRequest.Remote(h, app)
        }
    }
    busy?.let { h ->
        RemoteBusyDialog(games, h, manage = list.canManage, onDone = { busy = null; asked++ }) {
            busy = null
            GameHost.request = GameRequest.Remote(h, takeOver = true)
        }
    }
}

/** the last answer, so the row is there at once on the way back from a game */
internal object RemoteHosts {
    var last = RemoteHostList()
    var states: Map<String, RemoteState> = emptyMap()
}

/** the machine itself in its own light, its name, and what it's doing */
@Composable
private fun RemoteHostCard(games: GamesApiClient, host: RemoteHost, state: RemoteState?, onFocused: () -> Unit, modifier: Modifier, onClick: () -> Unit) {
    val isTv = LocalIsTv.current
    var focused by remember { mutableStateOf(false) }
    val tint = if (host.isPlayStation) Color(0xFF0070D1) else Color(0xFF22A559)
    val shape = RoundedCornerShape(if (isTv) 12.dp else 16.dp)
    val height = 156.dp
    // on it, and again when it wakes or starts something: the page says what it's doing
    LaunchedEffect(focused, state) { if (focused) onFocused() }
    Box(
        modifier
            .width(290.dp)
            .height(height)
            .scale(if (focused) 1.05f else 1f)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(Color(0xFF10131C))
            .background(Brush.radialGradient(listOf(tint.copy(alpha = if (host.canPlay) 0.75f else 0.25f), Color.Transparent), center = Offset(Float.POSITIVE_INFINITY, 0f)))
            .background(Brush.horizontalGradient(listOf(tint.copy(alpha = 0.10f), tint.copy(alpha = 0.40f))))
            .border(if (focused) 3.dp else 1.dp, if (focused) Color.White else SoulSyncColors.Line, shape)
            .clickable(onClick = onClick),
    ) {
        val photo = when (host.model) { "PS5" -> R.drawable.console_ps5; "PS4" -> R.drawable.console_ps4; else -> null }
        if (photo != null) {
            // a PS5 stands tall: close up, its foot out of the frame
            val tall = photo == R.drawable.console_ps5
            Image(
                painterResource(photo), contentDescription = null,
                contentScale = if (tall) ContentScale.FillWidth else ContentScale.Fit,
                alignment = if (tall) Alignment.TopCenter else Alignment.Center,
                modifier = if (tall) Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 30.dp).width(84.dp).height(height)
                else Modifier.align(Alignment.CenterEnd).padding(end = 14.dp).width(140.dp),
            )
        } else {
            PcArt(games, host, state, Modifier.align(Alignment.CenterEnd))
        }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth(0.62f).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(host.model.ifBlank { "PC" }, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(host.name, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = remoteLine(host, state)
            if (line.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(remoteDot(host, state)))
                    Text(line, color = Color.White.copy(alpha = 0.85f), fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            host.account?.let { Text("as $it", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** a PC's own games fanned out; a screen when it's asleep and can't say */
@Composable
private fun PcArt(games: GamesApiClient, host: RemoteHost, state: RemoteState?, modifier: Modifier) {
    val awake = state?.state == "awake"
    var apps by remember(host.id) { mutableStateOf(RemoteApps.last[host.id].orEmpty()) }
    LaunchedEffect(host.id, awake) {
        if (awake && host.canPlay) (games.remoteApps(host.id) as? GamesResult.Ok)?.let { apps = it.data; RemoteApps.last[host.id] = it.data }
    }
    if (apps.isEmpty()) {
        Icon(
            Icons.Default.DesktopWindows, null, tint = Color.White.copy(alpha = if (host.canPlay) 0.85f else 0.4f),
            modifier = modifier.padding(end = 26.dp).size(76.dp),
        )
        return
    }
    Box(modifier.padding(end = 18.dp).width(146.dp), contentAlignment = Alignment.Center) {
        // what's running on it is the cover on top
        apps.sortedByDescending { it.title == state?.running }.take(3).withIndex().reversed().forEach { (i, app) ->
            AppCover(
                games, host.id, app,
                Modifier.offset(x = ((i - 1) * 34).dp).rotate((i - 1) * 5f).width(78.dp).aspectRatio(3f / 4f).clip(RoundedCornerShape(8.dp)),
            )
        }
    }
}

private object RemoteApps {
    val last = mutableMapOf<String, List<RemoteApp>>()
}

/** a PC game's own cover, over its name in case the PC has none */
@Composable
private fun AppCover(games: GamesApiClient, hostId: String, app: RemoteApp, modifier: Modifier) {
    Box(modifier.background(Color(0xFF232734)), contentAlignment = Alignment.Center) {
        Text(app.title, color = Color.White, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(6.dp))
        AsyncImage(
            model = GameHost.art(games.remoteArt(hostId, app.id)), imageLoader = LocalSoulSyncImageLoader.current,
            contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
        )
    }
}

/** someone else is on it: an admin can stop them or play instead, anyone else hears who it is */
@Composable
private fun RemoteBusyDialog(games: GamesApiClient, host: RemoteHost, manage: Boolean, onDone: () -> Unit, onTakeOver: () -> Unit) {
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val who = host.playing?.by.orEmpty().ifBlank { "Someone" }
    Dialog(onDismissRequest = onDone) {
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFF14161E)).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("$who is playing on ${host.name}", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("It plays to one screen at a time.", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
            MenuItem("Leave them to it", first, onDone)
            val sid = host.playing?.sessionId
            if (manage && host.canPlay) MenuItem("Take over", null, onTakeOver)
            if (manage && sid != null) MenuItem("Stop their stream", null) { scope.launch { games.remoteEnd(sid); onDone() } }
        }
    }
}

/** what to start on a PC: carry on with what's running, or one of its games by its cover */
@Composable
private fun RemoteAppsDialog(games: GamesApiClient, host: RemoteHost, onDismiss: () -> Unit, onPick: (RemoteApp?) -> Unit) {
    var apps by remember { mutableStateOf(RemoteApps.last[host.id]) }
    var failed by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(host.id) {
        when (val r = games.remoteApps(host.id)) {
            is GamesResult.Ok -> { apps = r.data; RemoteApps.last[host.id] = r.data }
            else -> failed = apps == null
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(16.dp).widthIn(max = 640.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFF14161E)).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(host.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            MenuItem("Pick up where it is", first) { onPick(null) }
            val list = apps
            when {
                failed -> Text(
                    "Its games didn't load: it may be asleep. \"Pick up where it is\" wakes it.",
                    color = SoulSyncColors.TextSecondary, fontSize = 13.sp,
                )
                list == null -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = SoulSyncColors.Accent, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Loading its games…", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
                }
                else -> LazyVerticalGrid(
                    GridCells.Adaptive(104.dp), Modifier.heightIn(max = 380.dp), contentPadding = PaddingValues(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(list, key = { it.id }) { a -> AppTile(games, host.id, a) { onPick(a) } }
                }
            }
        }
    }
}

@Composable
private fun AppTile(games: GamesApiClient, hostId: String, app: RemoteApp, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.scale(if (focused) 1.05f else 1f).onFocusChanged { focused = it.isFocused }.clip(shape).clickable(onClick = onClick)) {
        AppCover(
            games, hostId, app,
            Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(shape).border(if (focused) 3.dp else 1.dp, if (focused) Color.White else SoulSyncColors.Line, shape),
        )
        Text(
            app.title.ifBlank { "App ${app.id}" }, color = if (focused) Color.White else SoulSyncColors.TextSoft, fontSize = 12.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp),
        )
    }
}

/**
 * The passcode the PS5's user signs in with, on keys a remote, a controller
 * and a finger all reach. The server keeps it with the pairing: asked once.
 */
@Composable
internal fun RemotePasscode(model: String, wrong: Boolean, onPlay: (String) -> Unit, onCancel: () -> Unit) {
    var digits by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f)).keepsFocus(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                if (wrong) "That passcode was wrong. Try again" else "Your $model passcode",
                color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            )
            Text(
                "The digits you enter to sign in on the console. Kept with the pairing, so it's asked for once.",
                color = SoulSyncColors.TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 360.dp),
            )
            Text(if (digits.isEmpty()) "– – – –" else "● ".repeat(digits.length).trim(), color = Color.White, fontSize = 22.sp, modifier = Modifier.padding(vertical = 6.dp))
            for (row in listOf("123", "456", "789")) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (c in row) PasscodeKey("$c", if (c == '1') first else null) { if (digits.length < 8) digits += c }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PasscodeKey("⌫", null) { digits = digits.dropLast(1) }
                PasscodeKey("0", null) { if (digits.length < 8) digits += '0' }
                PasscodeKey("OK", null, on = passcodeReady(digits)) { if (passcodeReady(digits)) onPlay(digits) }
            }
            PillButton("Cancel") { onCancel() }
        }
    }
}

@Composable
private fun PasscodeKey(label: String, focus: FocusRequester?, on: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .size(56.dp)
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(CircleShape)
            .background(if (focused) Color.White else if (on) SoulSyncColors.Accent else Color.White.copy(alpha = 0.10f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (focused) Color(0xFF0B0D14) else Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
}

/**
 * How a PC or a console is asked to send its picture and sound to this screen:
 * what the device shows and plays, less what was picked or switched off here.
 * A change takes effect when the menu closes: the stream starts again with it.
 */
@androidx.compose.runtime.Stable
internal class RemoteWants(
    private val context: android.content.Context,
    private val host: RemoteHost,
    private val kept: android.content.SharedPreferences,
    private val input: GameInput,
) {
    private data class Picked(val size: Int, val hdr: Boolean, val speakers: Int)

    private var picked by mutableStateOf(Picked(kept.getInt("remote_size", 0), kept.getBoolean("remote_hdr", true), kept.getInt("remote_speakers", 0)))
    private val playing = PlayingNow<Picked>()
    /** the chip wouldn't draw it here after all */
    private var hdrFailed = false

    /** a PlayStation controller is one on the PC too, as its owner picked it */
    private var asPlayStation by mutableStateOf(!host.isPlayStation && kept.getBoolean("remote_pad_playstation", false))
    init { input.asPlayStation = asPlayStation }
    /** the PC that's playing can be told (an older bridge can't) */
    var padKinds by mutableStateOf(false)
    private fun oneIsHere() = GameInput.connectedControllers().any { GameInput.isPlayStation(it) }
    /** the PC takes the controller here for a PlayStation one: it has a PS button and a touchpad */
    val playStationPad: Boolean get() = padKinds && asPlayStation && oneIsHere()
    val fps = if (host.isPlayStation) 60 else screenFps(context)
    // found out on the way to the first start: asking the video chip takes a moment
    private val screen by lazy { StreamScreen.ask(context, fps) }
    private val speakers by lazy { StreamScreen.claimed(StreamScreen.output(context)) }

    /** not from the main thread */
    fun ask(): net.ssync.player.StreamAsk {
        playing.starts(picked)
        screen
        speakers
        // a console sends 1080 lines and two channels, whatever it's asked
        return if (host.isPlayStation) StreamScreen.ask(context, fps, hdrOn = picked.hdr && !hdrFailed, speakers = 2)
        else StreamScreen.ask(context, fps, picked.size, picked.hdr && !hdrFailed, picked.speakers).copy(fresh = playing.fresh, padKind = input.kind() ?: 0)
    }

    /** a slow network left [lines] of the picture */
    fun eased(lines: Int) = playing.eased(lines)

    /** something was picked since the stream started */
    val changed: Boolean get() = playing.changed(picked)

    /** HDR couldn't be drawn: true when it's worth starting again without it */
    fun withoutHdr(): Boolean = !hdrFailed && screen.hdr && picked.hdr && run { hdrFailed = true; true }

    private fun pick(now: Picked) {
        picked = now
        kept.edit().putInt("remote_size", now.size).putBoolean("remote_hdr", now.hdr).putInt("remote_speakers", now.speakers).apply()
    }

    /** the menu's choices, only those this device has any use for */
    fun settings(): List<HudSetting> = listOfNotNull(
        playing.eased?.let {
            HudSetting("Picture", "${RemoteWords.lines(it)} for now", "Your network was too slow for more. Press to try the full picture again. $AGAIN", playing::full)
        } ?: if (host.isPlayStation || RemoteWords.sizes(screen.lines).size < 2) null else HudSetting(
            "Picture", RemoteWords.size(picked.size, screen.lines),
            "How sharp it is. Smaller is easier on the PC and the network. $AGAIN",
        ) { pick(picked.copy(size = RemoteWords.next(picked.size, RemoteWords.sizes(screen.lines)))) },
        if (!screen.hdr) null else HudSetting(
            "HDR", if (picked.hdr) "On" else "Off", "Brighter lights and deeper colors, in games that have them. $AGAIN",
        ) { pick(picked.copy(hdr = !picked.hdr)) },
        if (host.isPlayStation || speakers < 6) null else HudSetting(
            "Speakers", RemoteWords.speakerWords(picked.speakers, screen.channels),
            "Surround needs a receiver or a soundbar. If voices sound far away, pick Stereo. $AGAIN",
        ) { pick(picked.copy(speakers = RemoteWords.next(picked.speakers, RemoteWords.speakers(screen.channels, among = speakers)))) },
        if (!padKinds || !oneIsHere()) null else HudSetting(
            "Controller type", if (asPlayStation) "PlayStation" else "Xbox",
            "What the PC takes yours for. Xbox works in every game. PlayStation shows its own buttons in games that know it, and a DualSense on a cable brings its motion and touchpad.",
        ) {
            asPlayStation = !asPlayStation
            input.asPlayStation = asPlayStation
            kept.edit().putBoolean("remote_pad_playstation", asPlayStation).apply()
        },
    )

    private companion object {
        const val AGAIN = "The stream restarts when you go back."
    }
}

/** what the stream that's playing was started with, and what a slow network made of it since */
internal class PlayingNow<P : Any> {
    private var asked: Pair<P, Boolean>? = null
    /** the lines that are left of the picture; null: it's as asked for */
    var eased by mutableStateOf<Int?>(null)
        private set
    /** the full one is wanted again, whatever the network did to the last one */
    var fresh by mutableStateOf(false)
        private set

    fun starts(with: P) {
        asked = with to fresh
        eased = null
    }

    fun eased(lines: Int) {
        eased = lines.takeIf { it > 0 }
        fresh = false
        asked = asked?.copy(second = false)
    }

    fun full() {
        eased = null
        fresh = true
    }

    /** [now]: what's picked. true when it's worth starting again */
    fun changed(now: P): Boolean = asked.let { it != null && it != now to fresh }
}

/** what the choices and a start are called */
internal object RemoteWords {
    fun lines(n: Int): String = if (n >= 2160) "4K" else "${n}p"

    /** the largest a screen this size shows whole */
    private fun best(screen: Int): Int = StreamScreen.SIZES.lastOrNull { it <= screen } ?: StreamScreen.SIZES.first()

    /** the best for this screen (0), and the ones below it: its own twice would be a restart for nothing */
    fun sizes(screen: Int): List<Int> = listOf(0) + StreamScreen.SIZES.filter { it < best(screen) }.reversed()

    fun size(picked: Int, screen: Int): String = best(screen).let { if (picked == 0) "Best (${lines(it)})" else lines(minOf(picked, it)) }

    /** a PC's stream came back smaller: with fewer lines, or only with less in each */
    fun eased(was: Int, now: Int): String =
        if (now in 1 until was) "Slow network: picture lowered to ${lines(now)}" else "Slow network: picture quality lowered"

    /** it starts with what fit the last time */
    fun stillEased(now: Int): String = "Slow network last time: ${lines(now)} for now"

    /** what the output says (0), and the others it takes. [own]: what it says, [among]: the most it takes */
    fun speakers(own: Int, among: Int): List<Int> = listOf(0, 2, 6, 8).filter { it <= among && it != own }

    fun speakerWords(picked: Int, own: Int): String = when (picked) {
        0 -> "Auto (${speakerWords(own, own)})"
        6 -> "5.1"
        8 -> "7.1"
        else -> "Stereo"
    }

    fun next(now: Int, among: List<Int>): Int = among[(among.indexOf(now) + 1) % among.size]

    /** what a start is waiting for. [stage] null: not asked yet; an older server has no answer ("old") */
    fun starting(host: RemoteHost, stage: String?, seconds: Double): String = when (stage) {
        "old" -> "Waking ${host.name}. This can take half a minute."
        "waking" -> if (host.isPlayStation) "Waking ${host.name}. This can take half a minute." else "Waking ${host.name}. A PC can take a minute."
        "letting_go" -> "${host.name} is still closing the last stream. A few more seconds."
        // the first start after an update or a restart, on a drive that's busy with something else
        "loading" -> "SoulSync is busy. Getting the stream ready…"
        // Sunshine and Apollo try out every way to encode when the PC's screens or its driver changed
        "opening" -> if (seconds < 3) "Connecting to ${host.name}…" else "${host.name} is testing its graphics card. It does that once after a change."
        else -> "Connecting to ${host.name}…"
    }
}

/** what a console or PC that's starting is busy with, asked as it goes */
@Composable
internal fun RemoteStartingWords(games: GamesApiClient, host: RemoteHost) {
    var stage by remember { mutableStateOf<String?>(null) }
    var seconds by remember { mutableStateOf(0.0) }
    LaunchedEffect(host.id) {
        delay(400) // most starts are through before the first question
        while (stage != "old") {
            when (val r = games.remoteStarting(host.id)) {
                is GamesResult.Ok -> { stage = r.data.stage; seconds = r.data.seconds }
                is GamesResult.Failed -> if (saidNo(r)) stage = "old"
                GamesResult.Revoked -> return@LaunchedEffect
            }
            delay(700)
        }
    }
    Text(RemoteWords.starting(host, stage, seconds), color = SoulSyncColors.TextSecondary)
}

/** the in-game menu's rows for a console or PC, in place of save states and discs.
 *  [settings]: its picture and sound here. [rest]: the console goes to rest mode; null when it can't be told to.
 *  [playStationPad]: a PC that takes the controller here for a PlayStation one */
internal class RemoteMenu(
    val playStation: Boolean, val model: String, val settings: List<HudSetting>, val rest: (() -> Unit)?,
    val playStationPad: Boolean = false, val press: (Int) -> Unit,
)

@Composable
internal fun RemoteMenuItems(remote: RemoteMenu) {
    MenuItem(
        when {
            remote.playStation -> "PS button"
            remote.playStationPad -> "PS button (Steam overlay)"
            else -> "Guide button (Steam overlay)"
        },
        null,
    ) { remote.press(GameInput.PAD_HOME) }
    if (remote.playStationPad) MenuItem("Touchpad press", null) { remote.press(GameInput.PAD_TOUCHPAD) }
    if (remote.playStation) {
        MenuItem("Create button", null) { remote.press(GameInput.RETRO_SELECT) }
        Text("If your controller has no touchpad, its Select presses that.", color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
    }
    for (s in remote.settings) MenuItem("${s.label}: ${s.value}", null, s.run)
}
