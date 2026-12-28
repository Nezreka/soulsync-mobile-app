package net.ssync.app.player.together

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.app.player.AdaptiveTvSheet
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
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
    var jukebox by remember { mutableStateOf(false) }
    var everyoneSteers by remember { mutableStateOf(false) }
    var invite by remember { mutableStateOf(emptySet<Int>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(if (casting) "It plays on this phone. Stop casting first" else null) }

    fun start() {
        val from = ask.again() ?: ask
        val songs = ListenTogether.songs(from.songs)
        if (songs.isEmpty()) {
            error = "Only songs in the library can play here"
            return
        }
        busy = true
        error = null
        // left out before the one it starts at, the count changes; left out itself, the next one starts
        val before = ListenTogether.songs(from.songs.take(from.index)).size
        val first = ListenTogether.songs(from.songs.drop(from.index).take(1)).isNotEmpty()
        scope.launch {
            val no = ListeningRooms.start(
                RoomStart(
                    tracks = songs.map { it.itemId.toInt() },
                    index = before.coerceAtMost(songs.size - 1),
                    seconds = if (first) from.seconds else 0.0,
                    title = title.trim(),
                    adds = adds,
                    everyoneSteers = everyoneSteers,
                    invite = invite.toList(),
                    jukebox = jukebox,
                ),
            )
            busy = false
            if (no != null) {
                error = no
                return@launch
            }
            val left = from.songs.size - songs.size
            if (left > 0) Toast.makeText(context.applicationContext, RoomText.leftOut(left), Toast.LENGTH_SHORT).show()
            ListenTogether.open = true
            onDismiss()
        }
    }

    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        // full height on a tv, like the room's own panel: a short one scrolled its title away
        Column(Modifier.weight(1f, fill = LocalIsTv.current).verticalScroll(rememberScrollState()).sheetPage()) {
            Text("Listen together", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text(if (jukebox) RoomText.HOW_JUKEBOX else RoomText.HOW, color = SoulSyncColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
            // on a tv the field took the focus and the keyboard covered the rest. it's named after who starts it there
            if (!LocalIsTv.current) Field(title, "Give it a name", 120, Modifier.fillMaxWidth()) { title = it }
            Ask("Who hears it", RoomText.HEARD, jukebox) {
                jukebox = it
                // everyone picking is what a jukebox is for
                adds = if (it) PartyAdds.EVERYONE else PartyAdds.SUGGEST
            }
            if (people.isNotEmpty()) {
                Heading(if (jukebox) "Who's there?" else "Who's listening?")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(people, key = { it.id }) { p ->
                        PickPerson(p, p.id in invite, api) { invite = if (p.id in invite) invite - p.id else invite + p.id }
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
                    invite.isEmpty() -> if (jukebox) "Start the jukebox" else "Start listening"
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
