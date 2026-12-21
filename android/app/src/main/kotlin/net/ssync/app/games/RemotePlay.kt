package net.ssync.app.games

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.GamesApiClient
import net.ssync.player.GamesResult
import net.ssync.player.RemoteApp
import net.ssync.player.RemoteHost

/** a console user's passcode: 4 to 8 digits, as the server takes it */
internal fun passcodeReady(digits: String): Boolean = digits.length in 4..8 && digits.all { it.isDigit() }

/** the line under a console's name */
internal fun remoteLine(host: RemoteHost): String = when {
    !host.canPlay -> "Update the remote bridge in SoulSync's settings to play"
    host.isPlayStation -> "Remote Play · wakes it if it's asleep"
    else -> "Steam and PC games · wakes it if it's asleep"
}

/**
 * The paired PS5 / PS4 and PC, on the Games page: nothing at all unless this
 * is an admin's device and the server lets the apps play them.
 */
@Composable
internal fun RemotePlayRow(games: GamesApiClient, pad: Dp) {
    var hosts by remember { mutableStateOf(RemoteHosts.last) }
    var picking by remember { mutableStateOf<RemoteHost?>(null) }
    LaunchedEffect(Unit) {
        (games.remoteHosts() as? GamesResult.Ok)?.let { hosts = it.data; RemoteHosts.last = it.data }
    }
    if (hosts.isEmpty()) return
    Column {
        Text(
            "Remote play", color = Color.White, fontSize = if (LocalIsTv.current) 20.sp else 17.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = pad, bottom = 10.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(hosts, key = { it.id }) { h ->
                RemoteHostCard(h) {
                    // a console has one thing to start; a PC has its apps
                    if (h.canPlay) { if (h.isPlayStation) GameHost.request = GameRequest.Remote(h) else picking = h }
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
}

/** the last answer, so the row is there at once on the way back from a game */
internal object RemoteHosts {
    var last: List<RemoteHost> = emptyList()
}

@Composable
private fun RemoteHostCard(host: RemoteHost, onClick: () -> Unit) {
    val isTv = LocalIsTv.current
    var focused by remember { mutableStateOf(false) }
    val tint = if (host.isPlayStation) Color(0xFF1F5FD6) else Color(0xFF2A7F62)
    Column(
        Modifier
            .width(if (isTv) 300.dp else 240.dp)
            .scale(if (focused) 1.06f else 1f)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.linearGradient(listOf(tint.copy(alpha = if (host.canPlay) 0.85f else 0.3f), Color(0xFF0F1220))))
                .border(if (focused) 3.dp else 1.dp, if (focused) Color.White else SoulSyncColors.Line, RoundedCornerShape(12.dp)),
        ) {
            Icon(
                if (host.isPlayStation) Icons.Default.SportsEsports else Icons.Default.DesktopWindows, null,
                tint = Color.White.copy(alpha = if (host.canPlay) 0.92f else 0.4f),
                modifier = Modifier.align(Alignment.Center).size(if (isTv) 64.dp else 52.dp),
            )
            Text(
                host.model.ifBlank { if (host.isPlayStation) "PS5" else "PC" },
                color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Text(host.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(remoteLine(host), color = SoulSyncColors.TextSecondary, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** what to start on a PC: carry on with what's running, or one of its apps */
@Composable
private fun RemoteAppsDialog(games: GamesApiClient, host: RemoteHost, onDismiss: () -> Unit, onPick: (RemoteApp?) -> Unit) {
    var apps by remember { mutableStateOf<List<RemoteApp>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(host.id) {
        when (val r = games.remoteApps(host.id)) {
            is GamesResult.Ok -> apps = r.data
            is GamesResult.Failed -> error = r.message
            GamesResult.Revoked -> error = "This device was signed out."
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFF14161E)).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(host.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            MenuItem("Pick up where it is", first) { onPick(null) }
            val list = apps
            when {
                error != null -> Text(
                    "Its apps didn't load: it may be asleep. \"Pick up where it is\" wakes it.",
                    color = SoulSyncColors.TextSecondary, fontSize = 13.sp,
                )
                list == null -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = SoulSyncColors.Accent, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Loading its apps…", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
                }
                else -> LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(list, key = { it.id }) { a -> MenuItem(a.title.ifBlank { "App ${a.id}" }, null) { onPick(a) } }
                }
            }
        }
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
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f)), contentAlignment = Alignment.Center) {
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
