package net.ssync.app.player.social

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.app.player.ActivePlayable
import net.ssync.app.player.AdaptiveTvSheet
import net.ssync.app.player.ContextMenuRow
import net.ssync.app.player.FocusOnOpen
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.PlayerDestination
import net.ssync.app.player.TvPageEdge
import net.ssync.app.player.keptCard
import net.ssync.app.player.keptList
import net.ssync.app.player.rememberKept
import net.ssync.app.player.together.Field
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.MissingSong
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.social.Followed
import net.ssync.player.social.FollowedPage
import net.ssync.player.social.FollowedSong
import net.ssync.player.social.LinkedList

/** where a followed playlist opens: a mirror is a playlist here, a stream plays from its own page */
internal fun Followed.place(): PlayerDestination? =
    if (mirrors) playlistId?.let { PlayerDestination.PlaylistDetail(it) } else PlayerDestination.FollowedPlaylist(id, name, cover)

/** the playlists you keep from other servers */
@Composable
internal fun FollowingTab(api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit, onCatalog: () -> Unit) {
    val tv = LocalIsTv.current
    var list by rememberKept("followed") { mutableStateOf<List<Followed>?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf<Followed?>(null) }
    var adding by remember { mutableStateOf(false) }
    LaunchedEffect(api, turn) {
        when (val r = api.social.followed()) {
            is Reply.Ok -> {
                list = r.data
                failed = null
            }
            else -> if (list == null) failed = r.why()
        }
    }
    LazyColumn(state = keptList("following"), contentPadding = PaddingValues(bottom = 130.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxSize()) {
        // a link is pasted, and a tv has nothing to paste with
        if (!tv && list != null) item(key = "add") { SocialButton("Add by link", Modifier.padding(horizontal = SocialSide).padding(bottom = 6.dp), Icons.Default.AddLink) { adding = true } }
        val shown = list
        when {
            failed != null -> item(key = "failed") { SocialNote("Couldn't load them", failed.orEmpty(), Modifier.padding(horizontal = SocialSide)) }
            shown == null -> item(key = "waiting") { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = SoulSyncColors.Accent) } }
            shown.isEmpty() -> item(key = "empty") {
                SocialNote(
                    "Nothing from other servers yet",
                    if (tv) "Pick a playlist in the catalog and mirror it: it lands here and stays in step with theirs."
                    else "Pick a playlist in the catalog, or paste a link somebody sent you. A mirror stays in step with theirs.",
                    Modifier.padding(horizontal = SocialSide), below = { SocialButton("Open the catalog", main = true, onClick = onCatalog) },
                )
            }
            else -> items(shown, key = { it.id }) { f -> FollowedRow(f, api, onOpen = { f.place()?.let(onNavigate) }, onMenu = { menu = f }) }
        }
    }
    menu?.let { f -> FollowedMenu(f, api, onOpen = { f.place()?.let(onNavigate) }, onChanged = { turn++ }) { menu = null } }
    if (adding) AddByLink(api, onDismiss = { adding = false }) { place ->
        adding = false
        turn++
        place?.let(onNavigate)
    }
}

@Composable
private fun FollowedRow(f: Followed, api: PlayerApiClient, onOpen: () -> Unit, onMenu: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(Modifier.fillMaxWidth().padding(horizontal = SocialSide - 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).keptCard("follow ${f.id}").tvArtFocus(shape).clip(shape).clickable(role = Role.Button, onClick = onOpen).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            ListCover(f.name, f.cover, api, Modifier.size(58.dp).clip(RoundedCornerShape(10.dp)), letter = 24)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(f.name, color = Color.White, fontSize = 15.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(if (f.mirrors) "Mirrored" else "Plays from their server", f.songCount.takeIf { it > 0 }?.let(::songsOf)).joinToString(" · "),
                    color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(f.problem ?: f.host, color = if (f.problem != null) SoulSyncColors.Warning else SoulSyncColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(
            Modifier.padding(start = 4.dp).size(44.dp).dpadFocusable(CircleShape).clip(CircleShape).clickable(role = Role.Button, onClick = onMenu),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Default.MoreHoriz, contentDescription = "More for ${f.name}", tint = SoulSyncColors.TextSoft) }
    }
}

@Composable
private fun FollowedMenu(f: Followed, api: PlayerApiClient, onOpen: () -> Unit, onChanged: () -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val says = rememberSays()
    var sure by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val run: (suspend () -> String) -> Unit = { call ->
        if (!busy) {
            busy = true
            scope.launch {
                says(call())
                onChanged()
                onDismiss()
            }
        }
    }
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 24.dp)) {
            Text(f.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(12.dp))
            if (f.place() != null) ContextMenuRow(Icons.AutoMirrored.Filled.QueueMusic, "Open") {
                onDismiss()
                onOpen()
            }
            ContextMenuRow(Icons.Default.Sync, if (busy) "One moment…" else "Sync now") {
                run {
                    when (val r = api.social.sync(f.id)) {
                        is Reply.Ok -> r.data ?: "${f.name} is up to date."
                        else -> r.why()
                    }
                }
            }
            ContextMenuRow(Icons.Default.Close, if (!sure) (if (f.mirrors) "Stop mirroring" else "Stop following") else "Really stop? It leaves your playlists.", tint = SoulSyncColors.Warning) {
                if (!sure) sure = true else run {
                    val r = api.social.stop(f.id)
                    if (r is Reply.Ok) "${f.name} is gone from here." else r.why()
                }
            }
        }
    }
}

/** a link somebody sent you: what it leads to first, then mirror or copy */
@Composable
private fun AddByLink(api: PlayerApiClient, onDismiss: () -> Unit, onDone: (PlayerDestination?) -> Unit) {
    val scope = rememberCoroutineScope()
    val says = rememberSays()
    var link by remember { mutableStateOf("") }
    var look by remember { mutableStateOf<LinkedList?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val find: () -> Unit = {
        if (link.isNotBlank() && !busy) {
            busy = true
            scope.launch {
                when (val r = api.social.look(link.trim())) {
                    is Reply.Ok -> look = r.data
                    else -> problem = r.why()
                }
                busy = false
            }
        }
    }
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Add by link", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("A playlist somebody shared from their SoulSync. You see what it is before anything is kept.", color = SoulSyncColors.TextSoft, fontSize = 14.sp, lineHeight = 20.sp)
            Field(link, "Paste the link", 600, Modifier.fillMaxWidth(), send = find, typing = true) {
                link = it
                look = null
                problem = null
            }
            val l = look
            problem?.let { Text(it, color = SoulSyncColors.Warning, fontSize = 13.5.sp, lineHeight = 19.sp) }
            if (l == null) SocialButton(if (busy) "Looking…" else "Look", main = true, enabled = !busy && link.isNotBlank(), onClick = find)
            else LinkedFound(l, api, busy) { copy ->
                busy = true
                scope.launch {
                    val address = link.trim()
                    if (copy) when (val r = api.social.copy(address, stranger = false)) {
                        is Reply.Ok -> {
                            says("${r.data.name} is a playlist of yours now.")
                            onDone(PlayerDestination.PlaylistDetail(r.data.id))
                        }
                        else -> problem = r.why()
                    } else when (val r = api.social.follow(address, stranger = false)) {
                        is Reply.Ok -> {
                            says(if (r.data.mirrors) "${r.data.name} is mirrored here now." else "Following ${r.data.name}.")
                            onDone(r.data.place())
                        }
                        else -> problem = r.why()
                    }
                    busy = false
                }
            }
        }
    }
}

@Composable
private fun LinkedFound(l: LinkedList, api: PlayerApiClient, busy: Boolean, onKeep: (copy: Boolean) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        ListCover(l.name, l.cover, api, Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)), letter = 28)
        Column(Modifier.weight(1f)) {
            Text(l.name, color = Color.White, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${songsOf(l.count)} · from ${l.host}", color = SoulSyncColors.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (l.following == null && l.allowed) SocialButton(if (l.mirrors) "Mirror it" else "Follow", icon = Icons.Default.Sync, main = true, enabled = !busy) { onKeep(false) }
        SocialButton("Copy it", icon = Icons.Default.ContentCopy, enabled = !busy) { onKeep(true) }
    }
    Text(
        if (l.following != null) "You follow this one already. A copy is yours to change."
        else if (l.mirrors) "A mirror changes when theirs does. A copy is yours to change."
        else "Follow it and it plays from their server. A copy plays from your library.",
        color = SoulSyncColors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp,
    )
}

/** a song that plays from the other server: this one passes it on */
internal fun FollowedSong.playable(list: Int, cover: String?, api: PlayerApiClient): ActivePlayable? = id?.let { theirs ->
    ActivePlayable(
        itemType = "track",
        // not a song of this library: no lyrics, radio or download of ours can be asked by it
        itemId = MissingSong(title, artist, album.ifBlank { null }, durationMs).id,
        title = title,
        subtitle = artist,
        artworkUrl = cover,
        streamUrl = api.social.sound(list, theirs),
        durationMs = durationMs,
    )
}

@Stable
private class FollowedOpen {
    var page by mutableStateOf<FollowedPage?>(null)
    var problem by mutableStateOf<String?>(null)
}

/** a followed playlist that plays from the server it's on */
@Composable
internal fun FollowedPlaylistScreen(id: Int, name: String, cover: String?, api: PlayerApiClient, coordinator: PlaybackCoordinator) {
    val tv = LocalIsTv.current
    val open = rememberKept("open", id) { FollowedOpen() }
    LaunchedEffect(open, api) {
        when (val r = api.social.songs(id)) {
            is Reply.Ok -> open.page = r.data
            else -> if (open.page == null) open.problem = r.why()
        }
    }
    val page = open.page
    val songs = page?.songs.orEmpty()
    val art = api.artwork.resolve(page?.follow?.cover ?: cover)
    val queue = remember(songs, art) { songs.mapIndexedNotNull { i, s -> s.playable(id, art, api)?.let { i to it } } }
    val play: (List<ActivePlayable>) -> Unit = { q -> if (q.isNotEmpty()) coordinator.playAudio(q.first(), q.drop(1)) }
    val first = remember { FocusRequester() }
    var held by remember { mutableStateOf(false) }
    var acted by remember { mutableStateOf(false) }
    if (tv && page != null) FocusOnOpen("followed $id", first, holds = { held }, userActed = { acted })
    val side = if (tv) TvPageEdge else SocialSide
    LazyColumn(
        contentPadding = PaddingValues(top = if (tv) 40.dp else 10.dp, bottom = 130.dp),
        modifier = Modifier.fillMaxSize().onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown) acted = true
            false
        },
    ) {
        item(key = "top") {
            Column(Modifier.padding(horizontal = side).padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                FollowedTop(page?.follow?.name ?: name, page, page?.follow?.cover ?: cover, api, tv)
                Row(Modifier.focusRequester(first).onFocusChanged { held = it.hasFocus }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SocialButton("Play", icon = Icons.Default.PlayArrow, main = true, enabled = queue.isNotEmpty()) { play(queue.map { it.second }) }
                    SocialButton("Shuffle", icon = Icons.Default.Shuffle, enabled = queue.isNotEmpty()) { play(queue.map { it.second }.shuffled()) }
                }
                (open.problem ?: page?.follow?.problem)?.let { Text(it, color = SoulSyncColors.Warning, fontSize = 13.5.sp, lineHeight = 19.sp) }
            }
        }
        if (page == null && open.problem == null) item(key = "waiting") { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = SoulSyncColors.Accent) } }
        itemsIndexed(songs, contentType = { _, _ -> "song" }) { i, s ->
            FollowedSongRow(i, s, playing = coordinator.activeItem?.streamUrl?.let { it == queue.firstOrNull { q -> q.first == i }?.second?.streamUrl } == true, side = side - 8.dp) {
                play(queue.filter { it.first >= i }.map { it.second })
            }
        }
    }
}

@Composable
private fun FollowedTop(name: String, page: FollowedPage?, cover: String?, api: PlayerApiClient, tv: Boolean) =
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        ListCover(name, cover, api, Modifier.size(if (tv) 176.dp else 128.dp).clip(RoundedCornerShape(16.dp)), letter = 52)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Plays from their server", color = SoulSyncColors.AccentLight, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(name, color = Color.White, fontSize = if (tv) 30.sp else 23.sp, lineHeight = if (tv) 35.sp else 27.sp, fontWeight = FontWeight.ExtraBold, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (page != null) Text("${songsOf(page.songs.size)} · ${page.follow.host}", color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!page?.description.isNullOrBlank()) Text(page?.description.orEmpty(), color = SoulSyncColors.TextSoft, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }

@Composable
private fun FollowedSongRow(i: Int, s: FollowedSong, playing: Boolean, side: androidx.compose.ui.unit.Dp, onPlay: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    val can = s.id != null
    Row(
        Modifier.fillMaxWidth().padding(horizontal = side).keptCard("song $i").tvArtFocus(shape).clip(shape)
            .clickable(enabled = can, role = Role.Button, onClickLabel = "Play", onClick = onPlay).padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            if (playing) PlayingBars(SoulSyncColors.AccentLight, paused = false, Modifier.size(14.dp)) else Text("${i + 1}", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
        }
        Column(Modifier.weight(1f)) {
            Text(s.title, color = if (playing) SoulSyncColors.AccentLight else if (can) Color.White else SoulSyncColors.TextSecondary, fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(s.artist.ifBlank { null }, s.album.ifBlank { null }, if (can) null else "Not on their server any more").joinToString(" · "),
                color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (s.durationMs > 0) Text(lengthOf(s.durationMs), color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp)
    }
}
