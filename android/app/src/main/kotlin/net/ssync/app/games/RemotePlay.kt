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

/** the in-game menu's rows for a console or PC, in place of save states and discs */
internal class RemoteMenu(val playStation: Boolean, val model: String, val press: (Int) -> Unit)

@Composable
internal fun RemoteMenuItems(remote: RemoteMenu) {
    MenuItem(if (remote.playStation) "PS button" else "Guide button (Steam overlay)", null) { remote.press(GameInput.PAD_HOME) }
    if (remote.playStation) {
        MenuItem("Create button", null) { remote.press(GameInput.RETRO_SELECT) }
        Text("Your controller's Select presses the touchpad.", color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
    }
}
