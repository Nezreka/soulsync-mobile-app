package net.ssync.app.player.together

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.app.player.AdaptiveTvSheet
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.tvRowArtFocus
import net.ssync.player.LibSong
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.together.ListeningRoom
import net.ssync.player.together.ListeningRooms
import net.ssync.player.together.RoomWhere

/** find a song and tap it: it's in the room's queue, or up for the host to decide. it stays open for the next one */
@Composable
internal fun PickSongs(room: ListeningRoom, api: PlayerApiClient, onDismiss: () -> Unit) {
    val tv = LocalIsTv.current
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<LibSong>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(emptySet<Int>()) }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            found = null
            failed = false
            return@LaunchedEffect
        }
        delay(300L)
        val answer = api.quickSearchMusic(q, artists = 0, albums = 0, songs = 40)
        failed = answer !is MusicApiResult.Success
        found = (answer as? MusicApiResult.Success)?.data?.songs
    }
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        // the panel is a window of its own: asked out there, the arrows moved on the page behind
        val focus = LocalFocusManager.current
        // as high as it gets from the start: it doesn't jump with every letter
        Column(Modifier.weight(1f).fillMaxHeight().imePadding()) {
            Column(Modifier.sheetPage()) {
                Text(RoomText.find(room.party) ?: "Pick a song", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Text(room.party.title, color = SoulSyncColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp, bottom = 14.dp))
                Field(
                    query,
                    "Search songs",
                    100,
                    // a text field keeps a remote's arrows to itself: the songs under it were out of reach
                    Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                        tv && e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown && focus.moveFocus(FocusDirection.Down)
                    },
                    typing = true,
                ) { query = it }
                val note = if (failed) "The server didn't answer" else if (found?.isEmpty() == true) "No songs by that name" else null
                if (note != null) Text(note, color = SoulSyncColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(top = 14.dp))
            }
            LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                items(found.orEmpty(), key = { it.id }) { song ->
                    val on = song.id in picked
                    val shape = RoundedCornerShape(12.dp)
                    SongLine(
                        song.title,
                        listOfNotNull(song.artistName, song.albumTitle).filter { it.isNotBlank() }.joinToString(" · "),
                        api.artwork.albumArtwork(song.albumId),
                        46.dp,
                        Modifier.tvRowArtFocus(shape).clip(shape).clickable {
                            // still a button once it's picked: a remote on it fell back into the field, and the keyboard came up
                            if (!on) ListeningRooms.tell { if (add(listOf(song.id), RoomWhere.END, song.title)) picked = picked + song.id }
                        }.padding(horizontal = 8.dp, vertical = 7.dp),
                    ) {
                        Icon(
                            if (on) Icons.Default.Check else Icons.Default.Add,
                            if (on) "Picked" else "Pick",
                            tint = if (on) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}
