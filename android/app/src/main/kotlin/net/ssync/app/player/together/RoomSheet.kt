package net.ssync.app.player.together

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.app.player.AdaptiveTvSheet
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.SocialPerson
import net.ssync.player.WatchPartyMessage
import net.ssync.player.together.ListeningParty
import net.ssync.player.together.ListeningRoom
import net.ssync.player.together.ListeningRooms
import net.ssync.player.together.PartyAdds

/** the room: what's on, who's here, who adds, what was suggested, a chat */
@Composable
internal fun RoomSheet(room: ListeningRoom, api: PlayerApiClient, onDismiss: () -> Unit) {
    val list = rememberLazyListState()
    val last = room.party.messages.lastOrNull()?.id
    var seen by remember { mutableStateOf(last) }
    val everyone by produceState(emptyList<SocialPerson>(), api) {
        value = (api.fetchSharePeople() as? MusicApiResult.Success)?.data.orEmpty()
    }
    var inviting by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(emptySet<Int>()) }
    var allComing by remember { mutableStateOf(false) }
    val jukebox = room.party.jukebox
    val missing = everyone.filter { p -> room.party.here.none { it.profileId == p.id } }
    // something was said: it comes into view, when you're down there already
    LaunchedEffect(last) {
        if (last != null && last != seen && !list.canScrollForward) list.animateScrollToItem(list.layoutInfo.totalItemsCount)
        seen = last
    }
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        // a tv's panel is full height from the start: while the list was still short, the
        // remote landing on its button scrolled it, and the title stayed cut off
        val full = LocalIsTv.current
        Column(Modifier.weight(1f, fill = full).imePadding()) {
            LazyColumn(state = list, modifier = Modifier.weight(1f, fill = full).fillMaxWidth().sheetPage()) {
                item(key = "top") { Top(room, api) }
                if (jukebox) {
                    comingUp(room, api, allComing) { allComing = true }
                    suggestions(room, api)
                }
                item(key = "people") { People(room.party, api, if (missing.isEmpty()) null else ({ inviting = !inviting })) }
                if (inviting && missing.isNotEmpty()) item(key = "invite") {
                    Column {
                        Heading("Invite")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(missing, key = { it.id }) { p ->
                                PickPerson(p, p.id in asked, api) {
                                    if (p.id !in asked) {
                                        asked = asked + p.id
                                        ListeningRooms.tell { if (!invite(p.id)) asked = asked - p.id }
                                    }
                                }
                            }
                        }
                    }
                }
                if (room.party.mayLink) item(key = "guests") { GuestLink(room, api) }
                item(key = "rules") { Rules(room) }
                if (!jukebox) suggestions(room, api)
                chat(room.party.messages)
            }
            // a remote is no way to chat. what the others say is still there to read
            if (!LocalIsTv.current) Say()
        }
        Row(Modifier.sheetPage().padding(top = 12.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PressButton("Leave", Press.PLAIN, Modifier.weight(1f)) {
                ListeningRooms.line(RoomText.left(room.party))
                ListeningRooms.tell { leave() }
            }
            if (room.party.isHost) PressButton("End for everyone", Press.HARD, Modifier.weight(1.3f)) { ListeningRooms.tell { end() } }
        }
    }
}

@Composable
private fun Top(room: ListeningRoom, api: PlayerApiClient) = Column {
    Text(room.party.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text(RoomText.host(room.party), color = SoulSyncColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp, bottom = 16.dp))
    val song = ListeningRooms.playing() ?: return@Column
    SongLine(RoomText.title(song), RoomText.under(song, room.party), api.artwork.resolve(song.artwork), 56.dp)
    if (room.away || room.party.music?.finished == true) {
        Text(RoomText.line(room), color = SoulSyncColors.AccentLight, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
    }
    if (room.party.elsewhere) JukeboxPanel(room)
    RoomText.find(room.party)?.let { label ->
        PressButton(label, if (room.party.jukebox) Press.MAIN else Press.PLAIN, Modifier.padding(top = 14.dp).fillMaxWidth()) { ListenTogether.picking = true }
    }
}

@Composable
private fun People(party: ListeningParty, api: PlayerApiClient, onInvite: (() -> Unit)?) = Column {
    val here = party.here
    var guest by remember { mutableStateOf<Int?>(null) }
    Heading(RoomText.who(party))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(here, key = { it.profileId }) { m ->
            val mayGo = party.isHost && m.profile.guestId != null
            val tap = if (mayGo) Modifier.pressable("Ask ${m.profile.name} to leave") { guest = m.profileId.takeIf { it != guest } } else Modifier
            Column(Modifier.width(72.dp).then(tap), horizontalAlignment = Alignment.CenterHorizontally) {
                Face(m.profile, m.profileId, 46.dp, api)
                Text(
                    if (m.you) "You" else m.profile.name,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 5.dp, start = 4.dp, end = 4.dp),
                )
                if (m.isHost) Text("Host", color = SoulSyncColors.AccentLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (onInvite != null) item(key = "more") {
            Column(
                Modifier.width(72.dp).pressable(null, onInvite),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
                Text("Invite", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 5.dp))
            }
        }
    }
    here.firstOrNull { it.profileId == guest }?.let { GuestOut(it) { guest = null } }
}

@Composable
private fun Modifier.pressable(says: String?, onClick: () -> Unit) =
    tvArtFocus(RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClickLabel = says, onClick = onClick)

@Composable
private fun Rules(room: ListeningRoom) {
    val music = room.party.music
    if (!room.party.isHost) {
        Text(RoomText.how(room.party), color = SoulSyncColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(top = 16.dp))
        return
    }
    Column {
        // an older server has no jukebox to make of it
        if (music?.sound != null) Ask("Who hears it", RoomText.HEARD, room.party.jukebox) { ListeningRooms.tell { rules(jukebox = it) } }
        Ask("Who adds songs", RoomText.ADDS, PartyAdds.of(music?.adds)) { ListeningRooms.tell { rules(adds = it) } }
        Ask("Who skips, pauses and seeks", RoomText.STEERS, room.party.controlMode == "everyone") { ListeningRooms.tell { rules(everyoneSteers = it) } }
    }
}

private fun LazyListScope.suggestions(room: ListeningRoom, api: PlayerApiClient) {
    if (room.suggestions.isEmpty()) return
    item(key = "suggested") { Heading("Suggested") }
    items(room.suggestions, key = { "s${it.id}" }) { x ->
        val own = RoomText.own(x, room.party)
        SongLine(RoomText.title(x), RoomText.suggested(x, room.party), api.artwork.resolve(x.artwork), 44.dp, Modifier.padding(vertical = 5.dp)) {
            if (room.party.steers) PressButton("Add", Press.MAIN, small = true) { ListeningRooms.tell { accept(x.id) } }
            if (room.party.steers || own) {
                IconButton(onClick = { ListeningRooms.tell { dismiss(x.id) } }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.Close, if (own) "Take back ${x.title}" else "Turn down ${x.title}", tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

private fun LazyListScope.chat(messages: List<WatchPartyMessage>) {
    val said = messages.filter { it.kind != "reaction" }
    if (said.isEmpty()) return
    item(key = "chat") { Heading("Chat") }
    items(said, key = { "m${it.id}" }) { Said(it) }
}

/** yours on the right; what the room says itself is only a line */
@Composable
private fun Said(m: WatchPartyMessage) {
    val name = m.profile?.name ?: "Someone"
    if (m.kind == "system") {
        // the server's lines begin with a capital
        Text("$name ${m.body.replaceFirstChar { it.lowercase() }}", color = SoulSyncColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
        return
    }
    Box(Modifier.fillMaxWidth().padding(vertical = 3.dp), contentAlignment = if (m.you) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            Modifier
                .widthIn(max = 280.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (m.you) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
                .padding(horizontal = 13.dp, vertical = 8.dp),
        ) {
            if (!m.you) Text(name, color = SoulSyncColors.AccentLight, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(m.body, color = Color.White, fontSize = 14.sp)
        }
    }
}

@Composable
private fun Say() {
    var text by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    fun send() {
        val line = text.trim()
        if (line.isEmpty() || sending) return
        sending = true
        ListeningRooms.tell {
            if (chat(line)) text = ""
            sending = false
        }
    }
    Row(Modifier.sheetPage().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Field(text, "Say something", 300, Modifier.weight(1f), send = ::send) { text = it }
        if (text.isNotBlank()) PressButton("Send", Press.MAIN, enabled = text.isNotBlank() && !sending, onClick = ::send)
    }
}
