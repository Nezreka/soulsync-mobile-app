package net.ssync.app.player.together

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import net.ssync.app.player.ActivePlayable
import net.ssync.app.player.ContextMenuRow
import net.ssync.app.player.LocalVisiting
import net.ssync.app.player.MediaContextItem
import net.ssync.app.player.OfflineDownloads
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.RadioMenu
import net.ssync.app.player.TrackRadioStarter
import net.ssync.app.player.inLibrary
import net.ssync.app.player.toPlayable
import net.ssync.network.VisitPaths
import net.ssync.player.PlayerApiClient
import net.ssync.player.together.ListeningRooms

/** a room to start: these songs, from this one on. [seconds] into it when it plays already */
internal data class ListenAsk(val songs: List<ActivePlayable>, val index: Int = 0, val seconds: Double = 0.0, val title: String? = null)

/** listening together on the app's pages: what's asked for and what's open. the music side is ListeningRooms */
internal object ListenTogether {
    /** the sheet that starts a room */
    var asking by mutableStateOf<ListenAsk?>(null)

    /** the room's own sheet */
    var open by mutableStateOf(false)

    /** the songs of [list] a room can play: this library's */
    fun songs(list: List<ActivePlayable>): List<ActivePlayable> =
        list.filter { it.itemType == "track" && it.inLibrary && it.itemId.toIntOrNull() != null && VisitPaths.friendId(it.streamUrl) == null }

    /** what plays now, as a room. null: there's nothing a room could play */
    fun ofNow(coordinator: PlaybackCoordinator): ListenAsk? {
        val now = coordinator.activeItem?.takeIf { songs(listOf(it)).isNotEmpty() && !it.isLiveGuide } ?: return null
        val songs = coordinator.queue.ifEmpty { listOf(now) }
        return ListenAsk(songs, songs.indexOfFirst { it.row == now.row }.coerceAtLeast(0), coordinator.positionMs / 1000.0)
    }

    suspend fun join(id: String) {
        if (ListeningRooms.join(id)) open = true
    }

    /** an invite was tapped */
    suspend fun follow(link: String?) {
        val id = RoomText.invited(link) ?: return
        if (ListeningRooms.peek(id) != null) join(id)
    }
}

/** "Listen together" in the long-press menu of a song, an album, an artist or a playlist */
@Composable
internal fun ListenTogetherMenuRow(item: MediaContextItem, api: PlayerApiClient, onDone: () -> Unit) {
    val room by ListeningRooms.room.collectAsState()
    // in a room already: playing it plays it there
    if (room != null || !RadioMenu.offered(item.itemType, item.itemId, item.owned, LocalVisiting.current)) return
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    var busy by remember { mutableStateOf(false) }
    ContextMenuRow(
        icon = Icons.Default.Groups,
        label = "Listen together",
        detail = if (busy) "Getting the songs…" else null,
        onClick = {
            if (!busy) {
                busy = true
                scope.launch {
                    val set = RadioMenu.SETS[item.itemType]
                    val songs = if (set != null) TrackRadioStarter.songsOf(api, set, item.itemId.toInt()) else listOfNotNull(item.toPlayable())
                    if (ListenTogether.songs(songs).isEmpty()) Toast.makeText(context, "Nothing here can play in a room", Toast.LENGTH_SHORT).show()
                    else ListenTogether.asking = ListenAsk(songs, 0, 0.0, item.title.takeIf { set != null })
                    onDone()
                }
            }
        },
    )
}

/** what the shell keeps for it: the server, the lines it says, and its two sheets */
@Composable
internal fun ListenTogetherHost(coordinator: PlaybackCoordinator, homeApi: PlayerApiClient, casting: Boolean) {
    val context = LocalContext.current
    remember(homeApi) { ListeningRooms.use(homeApi) { OfflineDownloads.localUri("track", "$it") } }
    LaunchedEffect(Unit) {
        ListeningRooms.said.collect { Toast.makeText(context.applicationContext, it.text, Toast.LENGTH_SHORT).show() }
    }
    // a cast device plays by its own clock
    LaunchedEffect(casting) { if (casting) coordinator.leaveRoom() }
    val room by ListeningRooms.room.collectAsState()
    ListenTogether.asking?.let { ask ->
        StartRoomSheet(ask, homeApi, casting) { ListenTogether.asking = null }
    }
    val now = room
    if (ListenTogether.open && now != null) RoomSheet(now, homeApi) { ListenTogether.open = false }
    LaunchedEffect(now == null) { if (now == null) ListenTogether.open = false }
}
