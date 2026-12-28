package net.ssync.app.player.together

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.app.player.LinkReady
import net.ssync.app.player.NOTHING_SENDS
import net.ssync.app.player.QrCode
import net.ssync.app.player.sendLink
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.ShareLinkMade
import net.ssync.player.ShareLinks
import net.ssync.player.together.ListeningRoom
import net.ssync.player.together.ListeningRooms
import net.ssync.player.together.RoomMember

/** a link for people with no account here: a browser is all they need. the host's, where they may share */
@OptIn(ExperimentalFoundationApi::class) // bringIntoView
@Composable
internal fun GuestLink(room: ListeningRoom, api: PlayerApiClient) {
    val tv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val party = room.party.id
    // it stays while the room does: a tv with a jukebox shows it beside the music
    val made = ListenTogether.link?.takeIf { it.first == party }?.second
    fun keep(link: ShareLinkMade?) { ListenTogether.link = link?.let { party to it } }
    var busy by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(made) { if (made != null) view.bringIntoView() }

    fun <T> ask(call: suspend () -> MusicApiResult<T>, then: (T) -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            when (val r = call()) {
                is MusicApiResult.Success -> then(r.data)
                is MusicApiResult.Error -> error = r.message
                MusicApiResult.DeviceRevoked -> error = "This device was signed out"
            }
            busy = false
        }
    }

    Column(Modifier.bringIntoViewRequester(view)) {
        Heading("People without an account")
        Text(if (room.party.jukebox) RoomText.GUESTS_PICK else RoomText.GUESTS, color = SoulSyncColors.TextSecondary, fontSize = 14.sp)
        val ready = made
        if (ready != null) {
            Column(Modifier.fillMaxWidth().padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                QrCode(ready.url, "A code to scan, for the same link", Modifier.width(if (tv) 196.dp else 208.dp).align(Alignment.CenterHorizontally))
                LinkReady(ready, once = false)
                if (!tv) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PressButton("Send it\u2026", Press.MAIN, Modifier.weight(1f)) { if (!sendLink(context, ready)) error = NOTHING_SENDS }
                    PressButton(if (copied) "Copied" else "Copy", Press.PLAIN, Modifier.weight(1f)) {
                        clipboard.setText(AnnotatedString(ready.url))
                        copied = true
                    }
                }
            }
        }
        error?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)) }
        // one button for both: a remote stands on it when the link comes
        PressButton(
            RoomText.guestLink(ready != null, busy, room.party.guestLink, room.party.jukebox),
            if (ready != null) Press.HARD else Press.PLAIN,
            Modifier.padding(top = 12.dp).fillMaxWidth(),
            enabled = !busy,
        ) {
            if (ready == null) {
                copied = false
                ask({ api.createShareLink(ShareLinks.party(party)) }) { keep(it) }
            } else {
                ask({ api.endShareLink(ready.link.id) }) { keep(null) }
            }
        }
    }
}

/** on a tv that plays a jukebox: the code beside the music, once its host made one */
@Composable
internal fun JukeboxCode(modifier: Modifier = Modifier) {
    val party = roomHere()?.party?.takeIf { it.jukebox } ?: return
    val link = ListenTogether.link?.takeIf { it.first == party.id }?.second ?: return
    Column(modifier.width(116.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        QrCode(link.url, "A code to scan, to pick songs", Modifier.fillMaxWidth())
        Text("Scan to pick songs", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** the guest a host tapped, with the way out */
@Composable
internal fun GuestOut(guest: RoomMember, done: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(top = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Text("${guest.profile.name} came by your link", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
    PressButton("Ask to leave", Press.HARD, small = true) {
        val id = guest.profile.guestId ?: return@PressButton
        ListeningRooms.tell { putOut(id, guest.profile.name) }
        done()
    }
}
