package net.ssync.app.player.social

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.app.player.AdaptiveTvSheet
import net.ssync.app.player.AudioQueueEdit
import net.ssync.app.player.ChoicePill
import net.ssync.app.player.FocusOnOpen
import net.ssync.app.player.PlayerDestination
import net.ssync.app.player.SoulSyncArtwork
import net.ssync.app.player.TvPageEdge
import net.ssync.app.player.keptCard
import net.ssync.app.player.keptGrid
import net.ssync.app.player.rememberKept
import net.ssync.app.player.together.Field
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.social.CatalogEntry
import net.ssync.player.social.CatalogFilter
import net.ssync.player.social.CatalogFollow
import net.ssync.player.social.CatalogPage
import net.ssync.player.social.CatalogSong

internal fun songsOf(n: Int): String = AudioQueueEdit.songCount(n)

private const val NO_CATALOG = "The MetaSync your server is connected to doesn't have the catalog yet."

/** what's looked for and what was found. kept while its page is, so Back is where you left */
@Stable
internal class CatalogShelf {
    var words by mutableStateOf("")
    var filter by mutableStateOf<CatalogFilter?>(null)
    var bestFirst by mutableStateOf(false)
    var found by mutableStateOf<List<CatalogEntry>>(emptyList())
        private set
    var more by mutableStateOf(false)
        private set
    /** why there's nothing: null is no reason, it's just empty */
    var note by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(true)
        private set
    private var asked: Pair<String, CatalogFilter?>? = null
    private var seen = 0

    /** newest first, or the ones with most of your artists */
    val shown: List<CatalogEntry> get() = if (bestFirst) found.sortedByDescending { it.fit } else found

    suspend fun look(api: PlayerApiClient) {
        val want = words.trim() to filter
        if (asked == want && note == null) return
        // while you type nothing is asked for: the catalog only takes so many questions an hour
        if (asked != null && want.first != asked?.first) delay(500)
        loading = true
        take(api.social.catalog(want.first, want.second), fresh = true)
        asked = want
        loading = false
    }

    suspend fun next(api: PlayerApiClient) {
        if (!more || loading) return
        loading = true
        val of = asked
        val r = api.social.catalog(of?.first.orEmpty(), of?.second, seen)
        // you looked for something else meanwhile: these belong to the old words
        if (asked == of) take(r, fresh = false)
        loading = false
    }

    internal fun take(r: Reply<CatalogPage>, fresh: Boolean) {
        val page = (r as? Reply.Ok)?.data
        if (page == null || page.error != null || !page.configured) {
            more = false
            if (fresh) {
                found = emptyList()
                note = when {
                    page == null -> r.why()
                    !page.configured -> "Connect your server to MetaSync to see what others share."
                    page.error == "no_catalog" -> NO_CATALOG
                    else -> "The catalog didn't answer. Try again in a moment."
                }
            }
            return
        }
        note = null
        seen = (if (fresh) 0 else seen) + page.results.size
        found = ((if (fresh) emptyList() else found) + page.results).distinctBy { it.key }
        more = page.more && page.results.isNotEmpty()
    }

    /** the one you just mirrored says so when you come back */
    fun changed(entry: CatalogEntry) {
        found = found.map { if (it.key == entry.key) entry else it }
    }
}

/** the last shelf: a playlist's page tells it what you did there */
private var shelfNow: CatalogShelf? = null

/** playlists people on other servers published. newest first until you look for something */
@Composable
internal fun CatalogTab(api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit) {
    val tv = LocalIsTv.current
    val shelf = rememberKept("catalog") { CatalogShelf() }
    shelfNow = shelf
    LaunchedEffect(shelf, shelf.words, shelf.filter) { shelf.look(api) }
    val grid = keptGrid("catalog")
    LaunchedEffect(grid, shelf) {
        snapshotFlow { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) to shelf.found.size }
            .collect { (last, size) -> if (size > 0 && last > size - 8) shelf.next(api) }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (tv) 156.dp else 148.dp), state = grid,
        contentPadding = PaddingValues(start = SocialSide - 6.dp, end = SocialSide - 6.dp, bottom = 130.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize(),
    ) {
        whole("find") { CatalogFinder(shelf, tv) }
        val list = shelf.shown
        when {
            list.isNotEmpty() -> items(list, key = { it.key }) { e -> CatalogCard(e, api) { onNavigate(PlayerDestination.CatalogPlaylist(e)) } }
            shelf.loading -> whole("waiting") { Busy() }
            shelf.note != null -> whole("note") { SocialNote("Nothing to show", shelf.note.orEmpty(), Modifier.padding(6.dp)) }
            shelf.words.isNotBlank() || shelf.filter != null -> whole("none") { SocialNote("Nothing like that", "Try another word, or fewer of them.", Modifier.padding(6.dp)) }
            else -> whole("empty") { SocialNote("The catalog is empty", "You can be the first: in the web player, open a playlist, then Share, and publish it.", Modifier.padding(6.dp)) }
        }
        if (list.isNotEmpty() && shelf.loading) whole("more") { Busy() }
    }
}

internal fun LazyGridScope.whole(key: String, content: @Composable () -> Unit) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
internal fun Busy() = Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = SoulSyncColors.Accent) }

@Composable
private fun CatalogFinder(shelf: CatalogShelf, tv: Boolean) = Column(Modifier.padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    if (!tv) Field(shelf.words, "Search playlists, people, artists", 80, Modifier.fillMaxWidth().padding(horizontal = 6.dp)) { shelf.words = it }
    val chips = remember(shelf.found, shelf.filter) { CatalogFilter.row(shelf.found, shelf.filter) }
    if (chips.isNotEmpty() || tv) LazyRow(contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (tv) item(key = "search") { TvSearch(shelf) }
        if (chips.isNotEmpty()) item(key = "best") { ChoicePill("Fits your library", shelf.bestFirst) { shelf.bestFirst = !shelf.bestFirst } }
        itemsIndexed(chips) { _, c ->
            val on = c.same(shelf.filter)
            ChoicePill(if (c.tag) "#${c.value}" else c.value, on) { shelf.filter = if (on) null else c }
        }
    }
}

/** a remote types in a panel of its own: moving over a box in the page would bring the keyboard up every time */
@Composable
private fun TvSearch(shelf: CatalogShelf) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    var typing by remember { mutableStateOf(false) }
    val button = remember { FocusRequester() }
    SocialButton(shelf.words.ifBlank { "Search" }, Modifier.focusRequester(button).widthIn(max = 260.dp), icon = Icons.Default.Search, main = shelf.words.isNotBlank()) { typing = true }
    if (shelf.words.isNotBlank()) SocialButton("Clear", icon = Icons.Default.Close) {
        // this one is about to go, and the remote shouldn't go with it
        runCatching { button.requestFocus() }
        shelf.words = ""
    }
    if (typing) AdaptiveTvSheet(onDismissRequest = { typing = false }) {
        var words by remember { mutableStateOf(shelf.words) }
        val keyboard = LocalSoftwareKeyboardController.current
        val go = {
            keyboard?.hide()
            shelf.words = words.trim()
            typing = false
        }
        Column(Modifier.padding(horizontal = SocialSide), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Search the catalog", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Field(words, "A playlist, a person or an artist", 80, Modifier.fillMaxWidth(), send = go, typing = true) { words = it }
            SocialButton("Search", icon = Icons.Default.Search, main = true, onClick = go)
        }
    }
}

private val TILES = listOf(0xFF3A1C71 to 0xFFD76D77, 0xFF134E5E to 0xFF71B280, 0xFF42275A to 0xFF734B6D, 0xFF0F2027 to 0xFF2C5364, 0xFF614385 to 0xFF516395, 0xFF603813 to 0xFFB29F94)

/** a published playlist's picture, or a colour of its own with its name's first letter */
@Composable
internal fun ListCover(name: String, cover: String?, api: PlayerApiClient, modifier: Modifier, letter: Int = 44) {
    var failed by remember(cover) { mutableStateOf(false) }
    val url = api.artwork.resolve(cover)
    if (url != null && !failed) return SoulSyncArtwork(url, null, modifier, fallbackIcon = Icons.AutoMirrored.Filled.QueueMusic, maxPx = 480, onAllFailed = { failed = true })
    val (from, to) = TILES[Math.floorMod(name.hashCode(), TILES.size)]
    Box(modifier.background(Brush.linearGradient(listOf(Color(from), Color(to)))), contentAlignment = Alignment.Center) {
        Text(name.trim().take(1).uppercase(), color = Color.White.copy(alpha = 0.92f), fontSize = letter.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
internal fun CatalogCard(e: CatalogEntry, api: PlayerApiClient, first: Modifier = Modifier, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        first.keptCard("cat ${e.key}").tvArtFocus(shape).clip(shape).clickable(role = Role.Button, onClick = onOpen).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).padding(bottom = 6.dp)) {
            ListCover(e.name, e.cover, api, Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)))
            e.yours?.let { YoursTag(it, Modifier.align(Alignment.TopStart).padding(7.dp)) }
        }
        Text(e.name, color = Color.White, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(listOf(e.owner, songsOf(e.songCount)).filter { it.isNotBlank() }.joinToString(" · "), color = SoulSyncColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (e.artistsHere > 0) {
            Meter(e.fit.toFloat(), Modifier.padding(top = 5.dp, bottom = 3.dp))
            Text(
                if (e.artistsHere == e.artists) "All ${e.artists} artists here" else "${e.artistsHere} of ${e.artists} artists here",
                color = SoulSyncColors.TextSecondary, fontSize = 11.5.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun YoursTag(word: String, modifier: Modifier) = Row(
    modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.68f)).padding(horizontal = 8.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
) {
    Icon(Icons.Default.Check, contentDescription = null, tint = SoulSyncColors.AccentLight, modifier = Modifier.size(12.dp))
    Text(word, color = Color.White, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
}

/** how much of it is here already */
@Composable
private fun Meter(part: Float, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f))) {
    Box(Modifier.fillMaxHeight().fillMaxWidth(part.coerceIn(0f, 1f)).clip(CircleShape).background(SoulSyncColors.Accent))
}

/** what the page of one knows and does */
@Stable
private class CatalogOpen(first: CatalogEntry) {
    var entry by mutableStateOf(first)
    var have by mutableStateOf<List<Boolean>?>(null)
    var loading by mutableStateOf(true)
    var failed by mutableStateOf(false)
    /** "mirror" or "copy" while it's under way */
    var busy by mutableStateOf<String?>(null)
    /** the copy you made just now */
    var copy by mutableStateOf<Int?>(null)

    suspend fun load(api: PlayerApiClient) {
        when (val r = api.social.whole(entry.key)) {
            is Reply.Ok -> {
                entry = r.data.entry
                have = r.data.have
            }
            else -> failed = true
        }
        loading = false
    }

    /** keeps it here in step with theirs, or plays it from there. what to say about it */
    suspend fun follow(api: PlayerApiClient): String {
        busy = "mirror"
        val r = api.social.follow(entry.link)
        busy = null
        if (r !is Reply.Ok) return r.why()
        val made = r.data
        entry = entry.copy(followed = true, follow = CatalogFollow(made.id, made.mode, made.playlistId))
        shelfNow?.changed(entry)
        return if (made.mirrors) "${entry.name} is mirrored here now." else "Following ${entry.name}."
    }

    suspend fun copy(api: PlayerApiClient): String {
        busy = "copy"
        val r = api.social.copy(entry.link)
        busy = null
        if (r !is Reply.Ok) return r.why()
        copy = r.data.id
        return "${r.data.name} is a playlist of yours now."
    }
}

/** a published playlist: whose it is, every song with the ones you have ticked, and what to do with it */
@Composable
internal fun CatalogPlaylistScreen(first: CatalogEntry, api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit) {
    val tv = LocalIsTv.current
    val open = rememberKept("open", first.key) { CatalogOpen(first) }
    LaunchedEffect(open) { if (open.loading) open.load(api) }
    val e = open.entry
    val target = remember { FocusRequester() }
    var held by remember { mutableStateOf(false) }
    var acted by remember { mutableStateOf(false) }
    if (tv) FocusOnOpen("catalog ${first.key}", target, holds = { held }, userActed = { acted })
    val side = if (tv) TvPageEdge else SocialSide
    LazyColumn(
        contentPadding = PaddingValues(top = if (tv) 40.dp else 10.dp, bottom = 130.dp),
        modifier = Modifier.fillMaxSize().onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown) acted = true
            false
        },
    ) {
        item(key = "top") {
            Column(Modifier.padding(horizontal = side), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                CatalogTop(e, open.have, api, tv)
                CatalogActions(open, api, onNavigate, Modifier.focusRequester(target).onFocusChanged { held = it.hasFocus })
            }
        }
        itemsIndexed(e.tracks, contentType = { _, _ -> "song" }) { i, s -> CatalogSongRow(i, s, open.have?.getOrNull(i) == true, side, tv) { onNavigate(PlayerDestination.SearchQuery("${s.title} ${s.artist}".trim())) } }
        val rest = e.songCount - e.tracks.size
        if (open.loading) item(key = "waiting") { Busy() }
        else if (rest > 0) item(key = "rest") {
            Text(
                if (open.failed) "${songsOf(rest)} more. Look for it again to see them." else "${songsOf(rest)} more on their server.",
                color = SoulSyncColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = side, vertical = 14.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogTop(e: CatalogEntry, have: List<Boolean>?, api: PlayerApiClient, tv: Boolean) {
    val context = LocalContext.current
    val size: Dp = if (tv) 176.dp else 128.dp
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        ListCover(e.name, e.cover, api, Modifier.size(size).clip(RoundedCornerShape(16.dp)), letter = 52)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                e.name, color = Color.White, fontSize = if (tv) 30.sp else if (e.name.length > 28) 20.sp else 24.sp, lineHeight = if (tv) 35.sp else 27.sp,
                fontWeight = FontWeight.ExtraBold, maxLines = 4, overflow = TextOverflow.Ellipsis,
            )
            val by = listOfNotNull(e.owner.ifBlank { null }?.let { "by $it" }, e.server.ifBlank { null }).joinToString(" · ")
            if (by.isNotBlank()) Text(by, color = SoulSyncColors.TextSoft, fontSize = 13.5.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val at = e.updatedAt?.let { DateFormat.getMediumDateFormat(context).format(Date((it * 1000).toLong())) }
            Text(listOfNotNull(songsOf(e.songCount), at?.let { "updated $it" }).joinToString(" · "), color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
        }
    }
    val got = have?.count { it } ?: 0
    if (!have.isNullOrEmpty()) Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Meter(got.toFloat() / have.size)
        Text(
            if (got == have.size) "You have every song on it" else if (got > 0) "You have $got of ${have.size}" else "None of these are in your library yet",
            color = SoulSyncColors.TextSoft, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        )
    }
    if (e.description.isNotBlank()) Text(e.description, color = SoulSyncColors.TextSoft, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
    val chips = e.genres + e.tags.map { "#$it" }
    if (chips.isNotEmpty()) FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        chips.take(12).forEach {
            Text(
                it, color = SoulSyncColors.TextSoft, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.08f)).padding(horizontal = 11.dp, vertical = 5.dp),
            )
        }
    }
}

/** where it is, once it's yours */
internal fun CatalogEntry.place(): PlayerDestination? = when {
    here != null -> PlayerDestination.PlaylistDetail(here!!)
    streamed != null -> PlayerDestination.FollowedPlaylist(streamed!!, name, cover)
    else -> null
}

internal fun CatalogEntry.taken(): Boolean = playlistId != null || follow != null || followed || fromHere

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogActions(open: CatalogOpen, api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit, first: Modifier) {
    val e = open.entry
    val scope = rememberCoroutineScope()
    val says = rememberSays()
    val place = e.place()
    val idle = open.busy == null
    var reporting by remember { mutableStateOf(false) }
    if (reporting) ReportSheet(Reported.Playlist(e.catalogId, e.name), remember(api) { SocialPeople.of(api) }, api) { reporting = false }
    Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(first, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when {
                place != null -> SocialButton("Open", icon = Icons.AutoMirrored.Filled.QueueMusic, main = true) { onNavigate(place) }
                e.taken() -> Unit
                else -> SocialButton(
                    if (e.mirrors) (if (open.busy == "mirror") "Mirroring…" else "Mirror it") else if (open.busy == "mirror") "Following…" else "Follow",
                    icon = Icons.Default.Sync, main = true, enabled = idle,
                ) { scope.launch { says(open.follow(api)) } }
            }
            val made = open.copy
            if (made != null) SocialButton("Open your copy", icon = Icons.AutoMirrored.Filled.QueueMusic) { onNavigate(PlayerDestination.PlaylistDetail(made)) }
            else if (e.playlistId == null) SocialButton(if (open.busy == "copy") "Copying…" else "Copy it", icon = Icons.Default.ContentCopy, enabled = idle) { scope.launch { says(open.copy(api)) } }
            if (e.owner.isNotBlank() && e.playlistId == null) SocialButton("More by ${e.owner}", Modifier.widthIn(max = 280.dp), icon = Icons.Default.Person) { onNavigate(PlayerDestination.CatalogBy(e.owner)) }
            if (e.catalogId.isNotBlank() && e.playlistId == null && !e.fromHere) SocialButton("Report", icon = Icons.Default.Flag) { reporting = true }
        }
        Text(what(e), color = SoulSyncColors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

/** what the buttons do, or what it is to you already */
internal fun what(e: CatalogEntry): String = when {
    e.playlistId != null -> "This one is yours: other people find it here and mirror or copy it."
    e.follow != null || e.followed ->
        if ((e.follow?.mode ?: e.mode) == "mirror") "You have this one. It stays in step with theirs." else "You follow this one. It plays from their server."
    e.fromHere -> "Somebody else on this server shares this one."
    e.mirrors -> "A mirror changes when theirs does. A copy is yours to change."
    else -> "Follow it and it plays from their server. A copy plays from your library."
}

internal fun lengthOf(ms: Long): String = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)

@Composable
private fun CatalogSongRow(i: Int, s: CatalogSong, here: Boolean, side: Dp, tv: Boolean, onFind: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        // your copy of it when you have one, else what else is by them
        Modifier.fillMaxWidth().padding(horizontal = side - 8.dp).then(if (tv) Modifier.tvArtFocus(shape) else Modifier).clip(shape)
            .clickable(onClickLabel = "Look it up", onClick = onFind).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            if (here) Icon(Icons.Default.Check, contentDescription = "In your library", tint = SoulSyncColors.AccentLight, modifier = Modifier.size(18.dp))
            else Text("${i + 1}", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
        }
        Column(Modifier.weight(1f)) {
            Text(s.title, color = Color.White, fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(s.artist, s.album).filter { it.isNotBlank() }.joinToString(" · "), color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (s.durationMs > 0) Text(lengthOf(s.durationMs), color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp)
    }
}
