package net.ssync.app.player.folders

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.app.player.ActivePlayable
import net.ssync.app.player.AudioQueueEdit
import net.ssync.app.player.EmptyBox
import net.ssync.app.player.FocusOnOpen
import net.ssync.app.player.LibSongRow
import net.ssync.app.player.ListEnd
import net.ssync.app.player.PageTop
import net.ssync.app.player.LoadingBox
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.PlayerDestination
import net.ssync.app.player.PlaylistButton
import net.ssync.app.player.QueuePill
import net.ssync.app.player.TvAwareButton
import net.ssync.app.player.below
import net.ssync.app.player.genres.songs
import net.ssync.app.player.keptCard
import net.ssync.app.player.keptList
import net.ssync.app.player.rememberKept
import net.ssync.app.player.rememberLikedTracksState
import net.ssync.app.player.toPlayables
import net.ssync.app.player.together.Field
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvRowArtFocus
import net.ssync.player.FolderClient
import net.ssync.player.FolderName
import net.ssync.player.PlayerApiClient

private const val TYPING_MS = 250L
private val EDGE = 18.dp

/** the top of the library by folder, as a tab of Music */
@Composable
internal fun FoldersTab(api: PlayerApiClient, coordinator: PlaybackCoordinator, onNavigate: (PlayerDestination) -> Unit) {
    val page = rememberKept("folders", api.baseUrl) { FolderPage("", api) }
    FolderBody(page, "folders", null, PaddingValues(top = 6.dp, bottom = 28.dp), api, coordinator, onNavigate, Modifier) { FolderButtons(page, api, coordinator, Modifier) }
}

/** a folder's own page */
@Composable
internal fun FolderScreen(to: PlayerDestination.MusicFolder, api: PlayerApiClient, coordinator: PlaybackCoordinator, onNavigate: (PlayerDestination) -> Unit) {
    val page = rememberKept("folder", to.path) { FolderPage(to.path, api) }
    val play = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var userActed by remember { mutableStateOf(false) }
    if (LocalIsTv.current && page.here != null) FocusOnOpen(to.path, play, holds = { focused }, userActed = { userActed })
    val keys = Modifier.onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown) userActed = true
        false
    }
    FolderBody(page, "folder", to, PaddingValues(top = PageTop + 10.dp, bottom = 32.dp), api, coordinator, onNavigate, keys) {
        FolderTop(page, to, onNavigate)
        FolderButtons(page, api, coordinator, Modifier.focusRequester(play).onFocusChanged { focused = it.hasFocus })
    }
}

@Composable
private fun FolderBody(
    page: FolderPage,
    list: String,
    to: PlayerDestination.MusicFolder?,
    room: PaddingValues,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    modifier: Modifier,
    top: @Composable () -> Unit,
) {
    LaunchedEffect(page, page.typed) {
        if (page.here != null) {
            if (page.typed.trim() == page.found) return@LaunchedEffect
            delay(TYPING_MS)
        }
        page.read()
    }
    val here = page.here ?: return page.trouble?.let { EmptyBox(it) } ?: LoadingBox()
    if (here.folderCount + here.songCount == 0 && page.found.isEmpty()) return EmptyBox("There's no music in here yet.")
    val scope = rememberCoroutineScope()
    val liked = rememberLikedTracksState(api)
    val playing = coordinator.activeItem?.takeIf { it.itemType == "track" }?.itemId
    val end = ListEnd(here.page to page.found, page.more && page.trouble == null, page.busy, sorting = false) { scope.launch { page.goOn() } }
    val state = keptList(list)
    end.LoadsOn { state.below() }
    LazyColumn(state = state, contentPadding = room, modifier = modifier) {
        item(key = "top") {
            Column(Modifier.padding(start = EDGE, end = EDGE, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                top()
                if (page.long && !LocalIsTv.current) FolderFind(page)
                val note = when {
                    page.typed.trim() != page.found -> page.trouble
                    page.found.isNotEmpty() && here.folderCount + here.songCount == 0 -> "Nothing called that in here."
                    else -> null
                }
                if (note != null) Text(note, color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
            }
        }
        items(page.folders, key = { it.path }, contentType = { "folder" }) { folder ->
            FolderRow(folder) { onNavigate(PlayerDestination.MusicFolder(folder.path, folder.name, folder.songs)) }
        }
        if (page.more) {
            item(key = "more") {
                Box(Modifier.padding(horizontal = EDGE, vertical = 10.dp)) {
                    if (page.trouble == null) Text("Loading…", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
                    else QueuePill("Couldn't load more. Try again") { end.load() }
                }
            }
        } else {
            // the songs that lie right in it come after its folders, as in a file manager
            items(here.songs.size, key = { here.songs[it].id }, contentType = { "song" }) { at ->
                LibSongRow(here.songs, at, api, coordinator, playing, liked)
            }
        }
    }
}

/** the way back up, what it's called, and how much is in it */
@Composable
private fun FolderTop(page: FolderPage, to: PlayerDestination.MusicFolder, onNavigate: (PlayerDestination) -> Unit) {
    val here = page.here ?: return
    val tv = LocalIsTv.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (here.up.isNotEmpty()) {
            val way = rememberScrollState()
            // deep down, the nearest ones are at the end
            LaunchedEffect(way.maxValue) { way.scrollTo(way.maxValue) }
            Row(Modifier.horizontalScroll(way), verticalAlignment = Alignment.CenterVertically) {
                here.up.forEach { above ->
                    // a tv has its Back button for this
                    val tap = if (tv) Modifier else Modifier.clip(RoundedCornerShape(6.dp)).clickable { onNavigate(PlayerDestination.MusicFolder(above.path, above.name)) }
                    Text(
                        above.name,
                        color = SoulSyncColors.AccentLight,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = tap.padding(vertical = 6.dp),
                    )
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }
        Text(here.name.ifEmpty { to.name }, color = Color.White, fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
        // looked through, its numbers are the ones that were found
        if (page.found.isEmpty()) Text(here.line(to.songs), color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp)
    }
}

/** it and every folder in it: play, shuffle, and behind what's playing */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FolderButtons(page: FolderPage, api: PlayerApiClient, coordinator: PlaybackCoordinator, first: Modifier) {
    // more than one place with music: there's no folder that has them all
    if (page.here?.path.isNullOrEmpty()) return
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    fun with(shuffled: Boolean, use: (List<ActivePlayable>) -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            val found = page.songs(shuffled)?.toPlayables(api)
            busy = false
            when {
                found == null -> Toast.makeText(context, "Couldn't reach your library. Try again in a moment.", Toast.LENGTH_SHORT).show()
                found.isEmpty() -> Toast.makeText(context, "None of it can be played right now", Toast.LENGTH_SHORT).show()
                else -> use(found)
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val each = if (LocalIsTv.current) Modifier.width(200.dp) else Modifier.weight(1f)
            TvAwareButton(
                onClick = {
                    with(shuffled = false) {
                        coordinator.playAudio(it.first(), it.drop(1))
                        if (it.size >= FolderClient.MOST) say(context, it.size, "are in the queue")
                    }
                },
                enabled = true,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = SoulSyncColors.Accent, contentColor = SoulSyncColors.OnAccent),
                modifier = first.then(each).height(44.dp).dpadFocusable(),
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (busy) "One moment…" else "Play", fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            PlaylistButton(Icons.Default.Shuffle, "Shuffle", each) { with(shuffled = true) { coordinator.playAudio(it.first(), it.drop(1)) } }
        }
        if (AudioQueueEdit.showsPlaylistQueueActions(1, coordinator.activeItem)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PlaylistButton(Icons.AutoMirrored.Filled.PlaylistPlay, "Play next", Modifier, small = true) {
                    with(shuffled = false) { if (coordinator.playAudioNext(it)) say(context, it.size, "up next") }
                }
                PlaylistButton(Icons.AutoMirrored.Filled.QueueMusic, "Add to queue", Modifier, small = true) {
                    with(shuffled = false) { if (coordinator.enqueueAudio(it)) say(context, it.size, "added to the queue") }
                }
            }
        }
    }
}

/** a big folder's first 500 go in, and it says so */
private fun say(context: android.content.Context, songs: Int, what: String) = Toast.makeText(
    context,
    if (songs >= FolderClient.MOST) "The first ${FolderClient.MOST} songs $what" else "${AudioQueueEdit.songCount(songs)} $what",
    Toast.LENGTH_SHORT,
).show()

@Composable
private fun FolderFind(page: FolderPage) {
    // just opened, not come back to
    var typing by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row {
            QueuePill(if (page.finding) "Stop finding" else "Find") {
                page.finding = !page.finding
                typing = page.finding
                page.typed = ""
            }
        }
        if (page.finding) Field(page.typed, "Find in this folder", 80, Modifier.fillMaxWidth(), typing = typing) { page.typed = it }
    }
}

@Composable
private fun FolderRow(folder: FolderName, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .keptCard("folder-${folder.path}")
            .tvRowArtFocus(shape)
            .clip(shape)
            .clickable(onClick = onOpen)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(SoulSyncColors.CardRaised), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Folder, contentDescription = null, tint = SoulSyncColors.AccentLight, modifier = Modifier.size(23.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(folder.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(songs(folder.songs), color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, maxLines = 1)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(20.dp))
    }
}
