package net.ssync.app.player.together

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.app.player.AdaptiveTvSheet
import net.ssync.app.player.PersonAvatar
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.SocialPerson
import net.ssync.player.together.ListeningRooms
import net.ssync.player.together.PartyAdds
import net.ssync.player.together.RoomStart

/** a listening party from what plays, or from the songs it was asked for */
@Composable
internal fun StartRoomSheet(ask: ListenAsk, api: PlayerApiClient, casting: Boolean, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val people by produceState(emptyList<SocialPerson>(), api) {
        value = (api.fetchSharePeople() as? MusicApiResult.Success)?.data.orEmpty()
    }
    var title by remember { mutableStateOf(ask.title.orEmpty()) }
    var adds by remember { mutableStateOf(PartyAdds.SUGGEST) }
    var everyoneSteers by remember { mutableStateOf(false) }
    var invite by remember { mutableStateOf(emptySet<Int>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(if (casting) "It plays on this phone. Stop casting first" else null) }

    fun start() {
        val songs = ListenTogether.songs(ask.songs)
        if (songs.isEmpty()) {
            error = "Only songs in the library can play here"
            return
        }
        busy = true
        error = null
        // left out before the one it starts at, the count changes; left out itself, the next one starts
        val before = ListenTogether.songs(ask.songs.take(ask.index)).size
        val first = ListenTogether.songs(ask.songs.drop(ask.index).take(1)).isNotEmpty()
        scope.launch {
            val no = ListeningRooms.start(
                RoomStart(
                    tracks = songs.map { it.itemId.toInt() },
                    index = before.coerceAtMost(songs.size - 1),
                    seconds = if (first) ask.seconds else 0.0,
                    title = title.trim(),
                    adds = adds,
                    everyoneSteers = everyoneSteers,
                    invite = invite.toList(),
                ),
            )
            busy = false
            if (no != null) {
                error = no
                return@launch
            }
            val left = ask.songs.size - songs.size
            if (left > 0) Toast.makeText(context.applicationContext, RoomText.leftOut(left), Toast.LENGTH_SHORT).show()
            ListenTogether.open = true
            onDismiss()
        }
    }

    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).sheetPage()) {
            Text("Listen together", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text(RoomText.HOW, color = SoulSyncColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
            Field(title, "Give it a name", 120, Modifier.fillMaxWidth()) { title = it }
            if (people.isNotEmpty()) {
                Heading("Who's listening?")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(people, key = { it.id }) { p ->
                        Person(p, p.id in invite, api) { invite = if (p.id in invite) invite - p.id else invite + p.id }
                    }
                }
            }
            Ask("Who adds songs", RoomText.ADDS, adds) { adds = it }
            Ask("Who skips, pauses and seeks", RoomText.STEERS, everyoneSteers) { everyoneSteers = it }
        }
        Column(Modifier.sheetPage().padding(top = 20.dp, bottom = 20.dp)) {
            error?.let { Text(it, color = Color(0xFFFB7185), fontSize = 14.sp, modifier = Modifier.padding(bottom = 10.dp)) }
            PressButton(
                when {
                    busy -> "Starting…"
                    invite.isEmpty() -> "Start listening"
                    else -> "Invite ${invite.size} and start"
                },
                Press.MAIN,
                Modifier.fillMaxWidth(),
                enabled = !busy && !casting,
                onClick = ::start,
            )
        }
    }
}

@Composable
private fun Person(p: SocialPerson, on: Boolean, api: PlayerApiClient, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .width(76.dp)
            .tvArtFocus(shape)
            .clip(shape)
            .clickable(role = Role.Checkbox, onClick = onClick)
            .semantics { selected = on }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            Box(Modifier.border(2.5.dp, if (on) SoulSyncColors.AccentLight else Color.Transparent, CircleShape).padding(4.dp)) {
                PersonAvatar(p.name, p.avatarColor, p.avatarUrl, p.id, 48.dp, api)
            }
            if (on) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(20.dp).clip(CircleShape).background(SoulSyncColors.AccentLight).padding(3.dp),
                )
            }
        }
        Text(
            p.name ?: "Someone",
            color = if (on) Color.White else SoulSyncColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp),
        )
    }
}
