package net.ssync.app.player.playlists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.app.player.AdaptiveTvSheet
import net.ssync.app.player.ContextMenuRow
import net.ssync.app.player.QueuePill
import net.ssync.app.player.together.Field
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.PlaylistSongs
import net.ssync.player.PlaylistTrackItem
import net.ssync.player.PlacedSong
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.SongSort
import net.ssync.player.SoundOrder

/** how a playlist's page lists its songs. what's played is the whole list in this order, found or not */
@Stable
internal class PlaylistView {
    var sort by mutableStateOf(SongSort.ORDER)
    var finding by mutableStateOf(false)
    var typed by mutableStateOf("")
    var flow by mutableStateOf<SoundOrder?>(null)
        private set
    var failed by mutableStateOf(false)
        private set

    /** the songs changed: an order by sound of the old ones is worth nothing */
    fun forget() {
        flow = null
        failed = false
    }

    suspend fun askForSound(id: Int, api: PlayerApiClient) {
        failed = false
        when (val r = api.playlists.soundOrder(id)) {
            is Reply.Ok -> flow = r.data
            else -> failed = true
        }
    }
}

/** what the page has over its songs: how they're listed, finding one, changing them */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaylistSongsBar(
    view: PlaylistView,
    songs: List<PlaylistTrackItem>,
    playlistId: Int?,
    api: PlayerApiClient,
    /** null: this profile, or this server, doesn't let it be changed here */
    onEdit: (() -> Unit)?,
    /** makes what's shown the playlist's own order. null: not this profile's to say */
    onKeep: (suspend () -> Unit)?,
) {
    val tv = LocalIsTv.current
    var picking by remember { mutableStateOf(false) }
    // just opened, not come back to
    var typing by remember { mutableStateOf(false) }
    var keeping by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val sorts = remember(songs, playlistId) { PlaylistSongs.sorts(songs, byServer = playlistId != null) }
    if (view.sort == SongSort.SOUND && playlistId != null && view.flow == null) {
        LaunchedEffect(playlistId, songs) { view.askForSound(playlistId, api) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            QueuePill(if (view.sort == SongSort.ORDER) "Sort" else "Sort: ${view.sort.label}") { picking = true }
            // typing is a phone's
            if (!tv) {
                QueuePill(if (view.finding) "Stop finding" else "Find") {
                    view.finding = !view.finding
                    typing = view.finding
                    view.typed = ""
                }
            }
            if (onEdit != null && !tv) QueuePill("Edit", onClick = onEdit)
            if (onKeep != null && view.sort != SongSort.ORDER && (view.sort != SongSort.SOUND || PlaylistSongs.hasFlow(view.flow))) {
                QueuePill(if (keeping) "Saving…" else "Keep this order") {
                    if (!keeping) {
                        keeping = true
                        scope.launch {
                            onKeep()
                            keeping = false
                        }
                    }
                }
            }
        }
        if (view.finding) Field(view.typed, "Find in this playlist", 80, Modifier.fillMaxWidth(), typing = typing) { view.typed = it }
        if (view.sort == SongSort.SOUND) {
            Text(PlaylistSongs.soundLine(view.flow, view.failed), color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp)
        }
    }
    if (picking) SortSheet(sorts, view.sort, onDismiss = { picking = false }) { view.sort = it }
}

private val SongSort.icon: ImageVector
    get() = when (this) {
        SongSort.ORDER -> Icons.Default.FormatListNumbered
        SongSort.ADDED -> Icons.Default.Schedule
        SongSort.TITLE -> Icons.Default.SortByAlpha
        SongSort.ARTIST -> Icons.Default.Person
        SongSort.ALBUM -> Icons.Default.Album
        SongSort.LENGTH -> Icons.Default.Timer
        SongSort.SOUND -> Icons.Default.GraphicEq
    }

@Composable
private fun SortSheet(sorts: List<SongSort>, on: SongSort, onDismiss: () -> Unit, onPick: (SongSort) -> Unit) {
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 24.dp)) {
            Text(
                "Sort songs",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            )
            sorts.forEach { sort ->
                ContextMenuRow(
                    icon = if (sort == on) Icons.Default.Check else sort.icon,
                    label = sort.label,
                    tint = if (sort == on) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.9f),
                    detail = if (sort == SongSort.SOUND) "Each song leads into the next" else null,
                ) {
                    onPick(sort)
                    onDismiss()
                }
            }
        }
    }
}

/** the songs the page shows, each with where it stands in what's played */
internal class ShownSongs(val all: List<PlacedSong>, val found: List<PlacedSong>) {
    private val at = all.withIndex().associate { (i, s) -> s.place to i }
    fun playsAt(song: PlacedSong): Int = at[song.place] ?: 0
}

@Composable
internal fun rememberShownSongs(songs: List<PlaylistTrackItem>, view: PlaylistView): ShownSongs {
    val placed = remember(songs) { PlaylistSongs.placed(songs) }
    val sorted = remember(placed, view.sort, view.flow) { PlaylistSongs.sorted(placed, view.sort, view.flow) }
    return remember(sorted, view.typed) { ShownSongs(sorted, PlaylistSongs.find(sorted, view.typed)) }
}
