package net.ssync.app.player.together

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.app.player.SoulSyncArtwork
import net.ssync.app.player.formatTimeMs
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.PlayerApiClient
import net.ssync.player.together.ListeningRoom
import net.ssync.player.together.ListeningRooms
import net.ssync.player.together.PartySong

/** what a jukebox on another device is on, and how far it is */
internal data class JukeboxNow(val song: PartySong?, val seconds: Double, val playing: Boolean) {
    val fraction: Float get() = song?.seconds?.takeIf { it > 0 }?.let { (seconds / it).toFloat().coerceIn(0f, 1f) } ?: 0f
}

/** there's no player here to ask: it counts along by itself between the answers */
@Composable
internal fun rememberJukeboxNow(room: ListeningRoom): JukeboxNow {
    var tick by remember { mutableIntStateOf(0) }
    val runs = room.party.status == "playing"
    LaunchedEffect(runs) {
        while (runs) {
            delay(500L)
            tick++
        }
    }
    return remember(room, tick) {
        val place = ListeningRooms.place()
        JukeboxNow(ListeningRooms.playing(), place?.seconds ?: 0.0, runs && room.party.music?.finished != true)
    }
}

/** under every page of a phone that picks for a jukebox: its song, one tap to add another, and the way into the room */
@Composable
internal fun JukeboxBar(api: PlayerApiClient) {
    val room = ListeningRooms.room.collectAsState().value?.takeIf { it.party.elsewhere } ?: return
    val now = rememberJukeboxNow(room)
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .clip(shape)
            .background(Color(0xFF151724))
            .background(Brush.horizontalGradient(listOf(SoulSyncColors.Accent.copy(alpha = 0.26f), Color.Transparent)))
            .border(1.dp, Color.White.copy(alpha = 0.12f), shape)
            .clickable(onClickLabel = "Open the jukebox") { ListenTogether.open = true },
    ) {
        Hairline(now.fraction)
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            SongLine(
                now.song?.let(RoomText::title) ?: "Nothing on yet",
                listOfNotNull(now.song?.artist, RoomText.whose(room.party)).joinToString(" · "),
                api.artwork.resolve(now.song?.artwork),
                44.dp,
                Modifier.weight(1f),
            ) {}
            if (room.party.steers) {
                RoomButton(if (now.playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (now.playing) "Pause the jukebox" else "Play the jukebox", 24.dp) { playOrPause(now) }
                RoomButton(Icons.Default.SkipNext, "Next on the jukebox", 24.dp) { ListeningRooms.tell { next() } }
            }
            RoomText.find(room.party)?.let { label ->
                RoomButton(Icons.Default.Add, label, 22.dp, filled = true) { ListenTogether.picking = true }
            }
        }
    }
}

private fun playOrPause(now: JukeboxNow) = ListeningRooms.tell { if (now.playing) pause() else resume() }

@Composable
private fun Hairline(fraction: Float) = Box(Modifier.fillMaxWidth().height(2.5.dp).background(Color.White.copy(alpha = 0.08f))) {
    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(SoulSyncColors.AccentLight))
}

@Composable
private fun RoomButton(icon: ImageVector, says: String, size: Dp, box: Dp = 48.dp, filled: Boolean = false, onClick: () -> Unit) =
    IconButton(onClick = onClick, modifier = Modifier.size(box).dpadFocusable(CircleShape)) {
        val look = if (filled) Modifier.size(box - 12.dp).clip(CircleShape).background(SoulSyncColors.Accent) else Modifier
        Box(look, contentAlignment = Alignment.Center) {
            Icon(icon, says, tint = if (filled) Color.Black else Color.White, modifier = Modifier.size(size))
        }
    }

/** in the sheet: how far the song is, the buttons for who may steer, and "Play it here" for its host */
@Composable
internal fun JukeboxPanel(room: ListeningRoom) = Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
    val now = rememberJukeboxNow(room)
    val steers = room.party.steers
    val length = now.song?.seconds ?: 0.0
    if (steers && length > 0 && !LocalIsTv.current) Seek(now, length) else Hairline(now.fraction)
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(now.seconds.coerceAtMost(length), length).forEach { Text(formatTimeMs((it * 1000).toLong()), color = SoulSyncColors.TextSecondary, fontSize = 12.sp) }
    }
    if (steers) {
        Row(Modifier.align(Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            RoomButton(Icons.Default.SkipPrevious, "Previous", 32.dp, 52.dp) { ListeningRooms.tell { previous() } }
            RoomButton(if (now.playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (now.playing) "Pause" else "Play", 30.dp, 68.dp, filled = true) { playOrPause(now) }
            RoomButton(Icons.Default.SkipNext, "Next", 32.dp, 52.dp) { ListeningRooms.tell { next() } }
        }
    }
    if (room.party.isHost) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("It plays on another device of yours.", color = SoulSyncColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
            PressButton("Play it here", Press.PLAIN, small = true) { ListeningRooms.tell { playHere() } }
        }
    }
}

@Composable
private fun Seek(now: JukeboxNow, length: Double) {
    // under a finger it follows the finger
    var to by remember(now.song?.id) { mutableStateOf<Float?>(null) }
    Slider(
        value = to ?: now.fraction,
        onValueChange = { to = it },
        onValueChangeFinished = {
            val at = to ?: return@Slider
            ListeningRooms.tell {
                seek(at * length)
                to = null
            }
        },
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = SoulSyncColors.AccentLight,
            inactiveTrackColor = Color.White.copy(alpha = 0.14f),
        ),
        modifier = Modifier.fillMaxWidth().height(36.dp).semantics { contentDescription = "Where the song is" },
    )
}

private const val FEW = 6

/** as many as a sheet holds without scrolling for ever */
private const val MOST = 60

/** what a jukebox plays next, and who picked it. [all]: more than the first few */
internal fun LazyListScope.comingUp(room: ListeningRoom, api: PlayerApiClient, all: Boolean, onAll: () -> Unit) {
    val at = room.songs.indexOfFirst { it.id == ListeningRooms.playing()?.id }
    val coming = room.songs.drop(at + 1)
    item(key = "coming") {
        Column {
            Heading(RoomText.coming(coming.size))
            if (coming.isEmpty()) Text("Nothing yet. Pick something.", color = SoulSyncColors.TextSecondary, fontSize = 14.sp)
        }
    }
    items(coming.take(if (all) MOST else FEW), key = { "n${it.id}" }) { x ->
        val own = RoomText.own(x, room.party)
        SongLine(RoomText.title(x), RoomText.picked(x, room.party), api.artwork.resolve(x.artwork), 44.dp, Modifier.padding(vertical = 5.dp)) {
            if (room.party.steers || (own && x.asked != 0)) {
                IconButton(onClick = { ListeningRooms.tell { remove(x.id) } }, modifier = Modifier.size(40.dp).dpadFocusable(CircleShape)) {
                    Icon(Icons.Default.Close, "${if (own) "Take back" else "Remove"} ${x.title ?: "this song"}", tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
    if (!all && coming.size > FEW) item(key = "all") {
        PressButton("Show all ${coming.size}", Press.PLAIN, Modifier.padding(top = 8.dp).fillMaxWidth(), small = true, onClick = onAll)
    }
}
