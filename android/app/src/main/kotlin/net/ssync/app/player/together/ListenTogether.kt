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
import net.ssync.app.player.PlayerDevicePrefs
import net.ssync.app.player.RadioMenu
import net.ssync.app.player.TrackRadioStarter
import net.ssync.app.player.inLibrary
import net.ssync.app.player.toPlayable
import net.ssync.network.VisitPaths
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.PlayerApiClient
import net.ssync.player.ShareLinkMade
import net.ssync.player.together.ListeningRoom
import net.ssync.player.together.ListeningRooms
import net.ssync.player.together.RoomWhere

/**
 * a room to start: these songs, from this one on. [seconds] into it when it plays already.
 * [again]: the same asked once more. the music plays on while the sheet is open, and the
 * room used to jump back to where it was when it opened
 */
internal data class ListenAsk(
    val songs: List<ActivePlayable>,
    val index: Int = 0,
    val seconds: Double = 0.0,
    val title: String? = null,
    val again: () -> ListenAsk? = { null },
)

/** listening together on the app's pages: what's asked for and what's open. the music side is ListeningRooms */
internal object ListenTogether {
    /** the sheet that starts a room */
    var asking by mutableStateOf<ListenAsk?>(null)

    /** the room's own sheet */
    var open by mutableStateOf(false)

    /** the sheet that looks for a song to add */
    var picking by mutableStateOf(false)

    /** the link for people without an account, once it was made or asked for here, and the room it's for */
    var link by mutableStateOf<Pair<String, ShareLinkMade>?>(null)

    /** the songs of [list] a room can play: this library's */
    fun songs(list: List<ActivePlayable>): List<ActivePlayable> =
        list.filter { it.itemType == "track" && it.inLibrary && it.itemId.toIntOrNull() != null && VisitPaths.friendId(it.streamUrl) == null }

    /** something plays that a room could play too */
    fun fits(item: ActivePlayable?): Boolean = item != null && songs(listOf(item)).isNotEmpty() && !item.isLiveGuide

    /** what plays now, as a room. null: there's nothing a room could play */
    fun ofNow(coordinator: PlaybackCoordinator): ListenAsk? {
        val now = coordinator.activeItem?.takeIf { fits(it) } ?: return null
        val songs = coordinator.queue.ifEmpty { listOf(now) }
        return ListenAsk(songs, songs.indexOfFirst { it.row == now.row }.coerceAtLeast(0), coordinator.positionMs / 1000.0) { ofNow(coordinator) }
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

/** the room whose music this player plays. null too when it's a jukebox on another device: the player here is your own then */
@Composable
internal fun roomHere(): ListeningRoom? = ListeningRooms.room.collectAsState().value?.takeIf { !it.party.elsewhere }

/** "Listen together" in the long-press menu of a song, an album, an artist or a playlist. near a jukebox: "Add to the jukebox" */
@Composable
internal fun ListenTogetherMenuRow(item: MediaContextItem, api: PlayerApiClient, onDone: () -> Unit) {
    val room by ListeningRooms.room.collectAsState()
    if (!RadioMenu.offered(item.itemType, item.itemId, item.owned, LocalVisiting.current)) return
    val jukebox = room?.party?.takeIf { it.elsewhere }
    // in a room already: playing it plays it there
    if (room != null && jukebox == null) return
    val label = if (jukebox != null) RoomText.menu(jukebox) ?: return else "Listen together"
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    var busy by remember { mutableStateOf(false) }
    ContextMenuRow(
        icon = Icons.Default.Groups,
        label = label,
        detail = if (busy) "Getting the songs…" else null,
        onClick = {
            if (!busy) {
                busy = true
                scope.launch {
                    val set = RadioMenu.SETS[item.itemType]
                    val songs = if (set != null) TrackRadioStarter.songsOf(api, set, item.itemId.toInt()) else listOfNotNull(item.toPlayable())
                    val ids = ListenTogether.songs(songs).map { it.itemId.toInt() }
                    if (jukebox != null) ListeningRooms.tell { add(ids, RoomWhere.END, item.title) }
                    else if (ListenTogether.songs(songs).isEmpty()) Toast.makeText(context, "Nothing here can play in a room", Toast.LENGTH_SHORT).show()
                    else ListenTogether.asking = ListenAsk(songs, 0, 0.0, item.title.takeIf { set != null })
                    onDone()
                }
            }
        },
    )
}

/** what the shell keeps for it: the server and the lines it says */
@Composable
internal fun ListenTogetherHost(coordinator: PlaybackCoordinator, homeApi: PlayerApiClient, casting: Boolean) {
    val context = LocalContext.current
    val tv = LocalIsTv.current
    remember(homeApi) { ListeningRooms.use(homeApi, PlayerDevicePrefs.layoutDeviceId(context, tv)) { OfflineDownloads.localUri("track", "$it") } }
    LaunchedEffect(Unit) {
        ListeningRooms.said.collect { Toast.makeText(context.applicationContext, it.text, Toast.LENGTH_SHORT).show() }
    }
    // a cast device plays by its own clock
    LaunchedEffect(casting) { if (casting) coordinator.leaveRoom() }
}

/** its sheets. they show people and covers, so they go where the shell's picture loader is */
@Composable
internal fun ListenTogetherSheets(homeApi: PlayerApiClient, casting: Boolean) {
    val room by ListeningRooms.room.collectAsState()
    ListenTogether.asking?.let { ask ->
        StartRoomSheet(ask, homeApi, casting) { ListenTogether.asking = null }
    }
    val now = room
    if (ListenTogether.open && now != null) RoomSheet(now, homeApi) { ListenTogether.open = false }
    if (ListenTogether.picking && now != null) PickSongs(now, homeApi) { ListenTogether.picking = false }
    LaunchedEffect(now?.party?.id) {
        if (ListenTogether.link?.first != now?.party?.id) ListenTogether.link = null
        if (now == null) {
            ListenTogether.open = false
            ListenTogether.picking = false
        }
    }
}
