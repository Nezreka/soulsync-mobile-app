package net.ssync.app.player.social

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.app.player.AdaptiveTvSheet
import net.ssync.app.player.PlayerDestination
import net.ssync.app.player.eq.SwitchLine
import net.ssync.app.player.keptCard
import net.ssync.app.player.keptList
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.PlayerApiClient
import net.ssync.player.social.ChatFriend
import net.ssync.player.social.Conversations

/** who you write with, the newest first */
@Composable
internal fun MessagesTab(api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit) {
    val talks = remember(api) { Talks.of(api) }
    WhileInFront(talks, every = Talks.LIST_MS) {
        talks.load()
        true
    }
    val data = talks.all
    if (data == null) {
        talks.problem?.let { Box(Modifier.padding(SocialSide)) { SocialNote("Couldn't load your messages", it) } }
            ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = SoulSyncColors.Accent) }
        return
    }
    val now = rememberNow(60_000)
    var settings by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    val open: (ChatFriend) -> Unit = { onNavigate(PlayerDestination.SocialTalk(it.handle, it.person)) }
    LazyColumn(
        state = keptList("messages"),
        contentPadding = PaddingValues(top = 4.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        val nothing = data.conversations.isEmpty()
        when {
            data.state == "no_profile" -> item(key = "no page") {
                SocialNote("Make a page to write to friends", "You pick a name and what it shows. After that your friends can write to you, and you to them.", Modifier.padding(horizontal = SocialSide)) {
                    SocialButton("Make your page", main = true) { onNavigate(PlayerDestination.SocialEdit) }
                }
            }
            nothing && data.state == "off" -> item(key = "off") { TurnOn(talks) }
            nothing && !data.standing.writes -> item(key = "not here") {
                SocialNote("Messages don't work on this server yet", data.words.orEmpty(), Modifier.padding(horizontal = SocialSide))
            }
            else -> {
                item(key = "buttons") {
                    Row(Modifier.padding(horizontal = SocialSide).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (data.standing.writes && data.friends.isNotEmpty() && !nothing) SocialButton("New message", icon = Icons.Default.Edit) { writing = true }
                        SocialButton("Settings", icon = Icons.Default.Tune) { settings = true }
                    }
                }
                data.words?.let { item(key = "words") { Line(it) } }
                when {
                    !nothing -> items(data.conversations, key = { it.handle }) { TalkRow(it, now, Modifier.keptCard("talk ${it.handle}")) { open(it) } }
                    data.friends.isNotEmpty() -> {
                        item(key = "start") { Line("Nothing written yet. Pick a friend to start.") }
                        items(data.friends, key = { it.handle }) { TalkRow(it, now, Modifier.keptCard("talk ${it.handle}")) { open(it) } }
                    }
                    else -> item(key = "nobody") { Line("You can write to the friends you have on other servers.") }
                }
            }
        }
    }
    if (settings) MessageSettings(talks, data) { settings = false }
    if (writing) PickFriend(data.friends, onDismiss = { writing = false }) {
        writing = false
        open(it)
    }
}

@Composable
private fun Line(text: String) = Text(
    text, color = SoulSyncColors.TextSoft, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = SocialSide, vertical = 6.dp),
)

@Composable
private fun TurnOn(talks: Talks) {
    val context = LocalContext.current
    SocialNote(
        "Write to your friends",
        "Only you two can read it: every message is sealed on your server and opened on theirs. Nobody in between can look inside, MetaSync neither.",
        Modifier.padding(horizontal = SocialSide),
    ) {
        SocialButton(if (talks.saving) "Turning on…" else "Turn on messages", main = true, enabled = !talks.saving) { talks.save(context, on = true) }
    }
}

private val ROW = RoundedCornerShape(16.dp)

/** a friend, the last thing said, and how many you haven't read */
@Composable
private fun TalkRow(friend: ChatFriend, now: Long, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val new = friend.unread > 0
    Row(
        Modifier.padding(horizontal = SocialSide - 8.dp).then(modifier).fillMaxWidth().tvArtFocus(ROW).clip(ROW)
            .clickable(role = Role.Button, onClickLabel = "Open the conversation", onClick = onOpen).padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Face(friend.person, 48.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(friend.person.name, color = Color.White, fontSize = 15.5.sp, lineHeight = 20.sp, fontWeight = if (new) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                underOf(friend), color = if (new) Color.White else SoulSyncColors.TextSecondary, fontSize = 13.5.sp, lineHeight = 18.sp,
                fontWeight = if (new) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        friend.last?.let { last ->
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(whenOf(last.at, now), color = if (new) SoulSyncColors.AccentLight else SoulSyncColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1)
                if (new) Count(friend.unread)
            }
        }
    }
}

internal fun underOf(friend: ChatFriend): String {
    val last = friend.last ?: return friend.whyNot ?: "@${friend.handle}"
    val words = if (last.isText) last.text.replace(Regex("\\s+"), " ").trim() else "Something new"
    return if (last.mine) "You: $words" else words
}

@Composable
internal fun Count(n: Int) = Text(
    if (n > 99) "99+" else "$n", color = SoulSyncColors.OnAccent, fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1,
    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    modifier = Modifier.clip(CircleShape).background(SoulSyncColors.Accent).defaultMinSize(minWidth = 20.dp).padding(horizontal = 6.dp, vertical = 2.5.dp)
        .semantics { contentDescription = "$n unread" },
)

@Composable
private fun SheetTitle(title: String) =
    Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = SocialSide))

@Composable
private fun PickFriend(friends: List<ChatFriend>, onDismiss: () -> Unit, onPick: (ChatFriend) -> Unit) = AdaptiveTvSheet(onDismissRequest = onDismiss) {
    Column(Modifier.padding(bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetTitle("Write to a friend")
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(friends, key = { it.handle }) { f -> TalkRow(f, 0) { onPick(f) } }
        }
    }
}

@Composable
private fun MessageSettings(talks: Talks, data: Conversations, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val tv = LocalIsTv.current
    var sure by remember { mutableStateOf(false) }
    val on = data.state != "off"
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = if (tv) SocialSide - 10.dp else SocialSide).padding(bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Messages", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = if (tv) 10.dp else 0.dp))
            SwitchLine("Let friends write to you", "Off, nobody can write to you and you can't write. What's here stays readable.", on) { talks.save(context, on = it) }
            SwitchLine("Say when you've read something", "Off, a friend only sees that it arrived.", data.receipts) { talks.save(context, receipts = it) }
            if (on) Column(Modifier.padding(start = if (tv) 10.dp else 0.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Make a new key", color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "For when somebody may have got at your server. Everything you wrote and got stays, and your friends see that your safety code changed.",
                    color = SoulSyncColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp,
                )
                SocialButton(if (sure) "Really make a new one?" else "New key", enabled = !talks.saving) {
                    if (sure) talks.save(context, newKey = true, done = "You have a new key.")
                    sure = !sure
                }
            }
        }
    }
}
