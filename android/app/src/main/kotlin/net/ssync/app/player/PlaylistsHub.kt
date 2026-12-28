package net.ssync.app.player

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.app.player.playlists.NewPlaylistSheet
import net.ssync.app.player.playlists.NewPlaylistTile
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.DiscoverPlaylistSummary
import net.ssync.player.MusicApiResult
import net.ssync.player.MusicPlaylist
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlaylistOrder
import net.ssync.player.Reply

/** one of soulsync's own shelves, as the server sorts them: "Made for you", "Fresh music" */
internal data class DiscoverShelf(val id: String, val label: String, val playlists: List<DiscoverPlaylistSummary>)

/** what the playlists page shows, in its order: pure, so it's tested */
internal class PlaylistShelves(playlists: List<MusicPlaylist>, discover: List<DiscoverPlaylistSummary>) {
    /** yours, and the smart ones: you wrote their rules. pinned first, then your own order */
    val yours: List<MusicPlaylist> = PlaylistOrder.shown(recent(playlists.filter { !it.mirrored }))
    val mirrored: List<MusicPlaylist> = PlaylistOrder.shown(recent(playlists.filter { it.mirrored }))

    /** the ones you go back to: liked songs, what you pinned, then the last ones touched */
    val shortcuts: List<MusicPlaylist> = recent(playlists).let { all ->
        val (front, rest) = PlaylistOrder.shown(all).partition { it.liked || it.pinned == true }
        front + rest.sortedByDescending { it.updatedAt.orEmpty() }
    }.take(4)

    private val shelves = discover.groupBy { it.sectionLabel.ifBlank { "Made for you" } }
        .map { (label, list) -> DiscoverShelf(list.first().section, label, list) }

    /** the server's shelves in its order; listenbrainz's own go after the mirrored ones */
    val first: List<DiscoverShelf> = shelves.filter { it.id != LISTENBRAINZ }
    val last: List<DiscoverShelf> = shelves.filter { it.id == LISTENBRAINZ }

    val kinds: List<Pair<String, String>> = buildList {
        add(ALL to "All")
        if (yours.isNotEmpty()) add(YOURS to "Yours (${yours.size})")
        first.forEach { add(kindOf(it) to "${it.label} (${it.playlists.size})") }
        if (mirrored.isNotEmpty()) add(MIRRORED to "Mirrored (${mirrored.size})")
        last.forEach { add(kindOf(it) to "${it.label} (${it.playlists.size})") }
    }

    fun shelf(kind: String): DiscoverShelf? = shelves.firstOrNull { kindOf(it) == kind }

    /** the list a playlist stands in, for moving it within */
    fun listOf(p: MusicPlaylist): List<MusicPlaylist> = if (p.mirrored) mirrored else yours

    companion object {
        const val ALL = "all"
        const val YOURS = "yours"
        const val MIRRORED = "mirrored"
        private const val LISTENBRAINZ = "listenbrainz"

        fun kindOf(shelf: DiscoverShelf) = "disc:${shelf.label}"

        /** newest first. servers that don't date them send them in that order already */
        private fun recent(list: List<MusicPlaylist>) = list.sortedByDescending { it.updatedAt.orEmpty() }

        private val MusicPlaylist.mirrored: Boolean get() = kind == "mirrored" && !smart
    }
}

/** a playlist card's words */
internal object PlaylistCardText {
    fun songs(n: Int): String = tracks(n)

    /** "Smart · 24 tracks"; one its service took away says that instead */
    fun under(p: MusicPlaylist): String {
        p.sourceProblem?.text?.takeIf { it.isNotBlank() }?.let { return it }
        return listOfNotNull(
            if (p.smart) "Smart" else null,
            if (p.pinned == true) "Pinned" else null,
            p.sharedBy?.takeIf { it.isNotBlank() }?.let { "From $it" },
            songs(p.trackCount),
        ).joinToString(" · ")
    }

    fun under(p: DiscoverPlaylistSummary): String =
        p.subtitle ?: if (p.trackCount > 0) songs(p.trackCount) else "SoulSync Mix"
}

/** what a card's menu does: pin it, move it, play it. saved at once, taken back when the server says no */
internal class PlaylistShelfActions(
    private val api: PlayerApiClient,
    private val scope: CoroutineScope,
    private val say: (String) -> Unit,
    private val lists: () -> List<MusicPlaylist>,
    private val change: (List<MusicPlaylist>) -> Unit,
) {
    fun pin(p: MusicPlaylist) {
        val id = p.idString.toIntOrNull() ?: return
        val on = p.pinned != true
        scope.launch {
            when (val r = api.shelves.pin(id, on)) {
                is Reply.Ok -> {
                    change(lists().map { if (it.idString == p.idString) it.copy(pinned = r.data.pinned, position = r.data.position) else it })
                    say(if (r.data.pinned) "${p.name} is pinned to the top" else "${p.name} is unpinned")
                }
                else -> say("Couldn't ${if (on) "pin" else "unpin"} ${p.name}. Try again.")
            }
        }
    }

    fun order(ids: List<Int>) {
        val before = lists()
        change(PlaylistOrder.placed(before, ids))
        scope.launch {
            if (api.shelves.order(ids) !is Reply.Ok) {
                change(before)
                say("Couldn't save that order. Try again.")
            }
        }
    }

    fun reset(ids: List<Int>) {
        scope.launch {
            if (api.shelves.reset(ids) is Reply.Ok) change(PlaylistOrder.unplaced(lists(), ids))
            else say("Couldn't reset your order. Try again.")
        }
    }

    /** a card's own menu rows. an older server has no pins, Liked Songs always leads: none of these */
    fun rows(p: MusicPlaylist, shown: List<MusicPlaylist>): List<ContextExtraAction> {
        if (p.pinned == null || p.liked) return emptyList()
        return buildList {
            add(ContextExtraAction(Icons.Default.PushPin, if (p.pinned == true) "Unpin" else "Pin to the top") { pin(p) })
            PlaylistOrder.moved(shown, p.idString, -1)?.let { ids ->
                add(ContextExtraAction(Icons.Default.ArrowUpward, "Move earlier") { order(ids) })
            }
            PlaylistOrder.moved(shown, p.idString, 1)?.let { ids ->
                add(ContextExtraAction(Icons.Default.ArrowDownward, "Move later") { order(ids) })
            }
            if (PlaylistOrder.isArranged(shown)) {
                val all = shown.mapNotNull { it.idString.toIntOrNull() }
                add(ContextExtraAction(Icons.Default.Replay, "Back to the usual order", "Newest first, pinned ones stay on top") { reset(all) })
            }
        }
    }
}

/** where the page was when a playlist was opened from it */
internal class PlaylistsPlace(
    val kind: String,
    /** the card: its row, and which one */
    val spot: String,
    val page: Pair<Int, Int>,
    val grid: Pair<Int, Int>,
    val row: Pair<Int, Int>,
) {
    val rowId: String get() = spot.substringBefore('|')
}

/** kept while the playlist is open, taken by the page as it comes back */
internal object PlaylistsLeft {
    var place: PlaylistsPlace? = null

    fun take(): PlaylistsPlace? = place.also { place = null }
}

/** the page's scrolls, and the card it came back to */
internal class PlaylistSpots(val back: PlaylistsPlace?) {
    val focus = FocusRequester()
    val page = LazyListState(back?.page?.first ?: 0, back?.page?.second ?: 0)
    val grid = LazyGridState(back?.grid?.first ?: 0, back?.grid?.second ?: 0)
    val chips = LazyListState()

    /** a pill was picked: the page is laid out anew around it, and it keeps the focus */
    var pillPicked = false
    private val rows = HashMap<String, LazyListState>()

    fun row(id: String): LazyListState = rows.getOrPut(id) {
        val at = back?.row?.takeIf { back.rowId == id }
        LazyListState(at?.first ?: 0, at?.second ?: 0)
    }

    fun leave(kind: String, spot: String) {
        fun LazyListState.at() = firstVisibleItemIndex to firstVisibleItemScrollOffset
        PlaylistsLeft.place = PlaylistsPlace(
            kind = kind,
            spot = spot,
            page = page.at(),
            grid = grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset,
            row = rows[spot.substringBefore('|')]?.at() ?: (0 to 0),
        )
    }

    /** the card you opened has the focus again when you come back */
    fun mark(spot: String): Modifier = if (back?.spot == spot) Modifier.focusRequester(focus) else Modifier
}

/** the page's cards: where they go, and the menu a long press opens */
private class PlaylistCards(
    val api: PlayerApiClient,
    val spots: PlaylistSpots,
    val menu: (MusicPlaylist) -> MediaContextItem?,
    val mixMenu: (DiscoverPlaylistSummary) -> MediaContextItem?,
    val open: (MusicPlaylist, String) -> Unit,
    val openMix: (DiscoverPlaylistSummary, String) -> Unit,
    /** makes one. null: not here, or not on this server */
    val new: (() -> Unit)? = null,
)

@Composable
internal fun PlaylistsHub(
    playlists: List<MusicPlaylist>,
    discoverPlaylists: List<DiscoverPlaylistSummary>,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    onChanged: (List<MusicPlaylist>) -> Unit,
) {
    val spots = remember { PlaylistSpots(PlaylistsLeft.take()) }
    var picked by remember { mutableStateOf(spots.back?.kind ?: PlaylistShelves.ALL) }
    val shelves = remember(playlists, discoverPlaylists) { PlaylistShelves(playlists, discoverPlaylists) }
    // a kind can go: the last playlist of it was removed meanwhile
    val kind = picked.takeIf { k -> shelves.kinds.any { it.first == k } } ?: PlaylistShelves.ALL
    val pick: (String) -> Unit = {
        spots.pillPicked = it != kind
        picked = it
    }
    val shownKind by rememberUpdatedState(kind)
    val cards = rememberPlaylistCards(playlists, shelves, api, coordinator, onNavigate, onChanged, spots) { shownKind }
    if (LocalIsTv.current && spots.back != null) {
        LaunchedEffect(Unit) {
            // its row can still be loading
            repeat(10) {
                delay(90L)
                if (runCatching { spots.focus.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
    }
    val filters: @Composable (Modifier) -> Unit = { m -> PlaylistFilterBar(shelves.kinds, kind, pick, spots, m) }
    if (kind == PlaylistShelves.ALL) PlaylistOverview(shelves, cards, filters, pick)
    else PlaylistKindGrid(kind, shelves, cards, filters)
}

@Composable
private fun rememberPlaylistCards(
    playlists: List<MusicPlaylist>,
    shelves: PlaylistShelves,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    onChanged: (List<MusicPlaylist>) -> Unit,
    spots: PlaylistSpots,
    kind: () -> String,
): PlaylistCards {
    val scope = rememberCoroutineScope()
    val context: Context = LocalContext.current.applicationContext
    val lists by rememberUpdatedState(playlists)
    val change by rememberUpdatedState(onChanged)
    val go by rememberUpdatedState(onNavigate)
    // a guest keeps nothing, and a friend's shelves are theirs to order
    val mayOrder = !LocalIsGuest.current && !LocalVisiting.current
    val mayCreate by api.playlists.mayCreate.collectAsState()
    // naming one is typing, a phone's
    val mayName = mayCreate && mayOrder && !LocalIsTv.current
    var naming by remember { mutableStateOf(false) }
    if (naming) {
        NewPlaylistSheet(api, onDismiss = { naming = false }) { id, _ ->
            naming = false
            go(PlayerDestination.PlaylistDetail(id))
        }
    }
    val actions = remember(api, scope) {
        PlaylistShelfActions(api, scope, { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }, { lists }, { change(it) })
    }
    return remember(shelves, api, actions, mayOrder, mayName) {
        PlaylistCards(
            api = api,
            spots = spots,
            menu = { p ->
                MediaContextItem(
                    itemType = "playlist",
                    itemId = p.idString,
                    title = p.name,
                    subtitle = PlaylistCardText.under(p),
                    artworkUrl = api.artwork.resolve(p.imageUrl ?: p.coverTiles.firstOrNull()),
                    onPlayOverride = if (p.trackCount > 0) ({ scope.launch { playPlaylist(p, api, coordinator, context) } }) else null,
                    extraActions = if (mayOrder) actions.rows(p, shelves.listOf(p)) else emptyList(),
                    downloadId = (if (p.kind == "yours") "user:" else "mirror:") + p.idString,
                )
            },
            mixMenu = { d ->
                MediaContextItem(
                    itemType = "mix",
                    itemId = d.key,
                    title = d.title,
                    subtitle = PlaylistCardText.under(d),
                    artworkUrl = api.artwork.resolve(d.coverUrl ?: d.coverTiles.firstOrNull()),
                    onPlayOverride = { scope.launch { playMix(d, api, coordinator, context) } },
                )
            },
            open = { p, spot ->
                p.idString.toIntOrNull()?.let {
                    spots.leave(kind(), spot)
                    go(PlayerDestination.PlaylistDetail(it))
                }
            },
            openMix = { d, spot ->
                spots.leave(kind(), spot)
                go(PlayerDestination.DiscoverPlaylistDetail(d.key, d.title))
            },
            new = if (mayName) ({ naming = true }) else null,
        )
    }
}

/** Play now in a playlist's menu: what the Play on its page plays */
private suspend fun playPlaylist(p: MusicPlaylist, api: PlayerApiClient, coordinator: PlaybackCoordinator, context: Context) {
    val id = p.idString.toIntOrNull() ?: return
    play(p.name, (api.fetchPlaylistDetail(id) as? MusicApiResult.Success)?.data?.let { playlistPage(it).songsToPlay(api) }, coordinator, context)
}

private suspend fun playMix(d: DiscoverPlaylistSummary, api: PlayerApiClient, coordinator: PlaybackCoordinator, context: Context) =
    play(d.title, (api.fetchDiscoverPlaylistDetail(d.key) as? MusicApiResult.Success)?.data?.let { mixPage(it, d.key, d.title).songsToPlay(api) }, coordinator, context)

private fun play(name: String, songs: List<ActivePlayable>?, coordinator: PlaybackCoordinator, context: Context) {
    when {
        songs == null -> Toast.makeText(context, "Couldn't load $name. Try again.", Toast.LENGTH_SHORT).show()
        songs.isEmpty() -> Toast.makeText(context, "None of these songs are in your library yet", Toast.LENGTH_SHORT).show()
        else -> coordinator.playAudio(songs.first(), songs.drop(1))
    }
}

@Composable
private fun PlaylistOverview(
    shelves: PlaylistShelves,
    cards: PlaylistCards,
    filters: @Composable (Modifier) -> Unit,
    onKind: (String) -> Unit,
) {
    LazyColumn(
        state = cards.spots.page,
        contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "pl-hero") { PlaylistHero(shelves, cards) }
        if (shelves.shortcuts.isNotEmpty()) item(key = "pl-shortcuts") { PlaylistShortcuts(shelves.shortcuts, cards) }
        if (shelves.kinds.size > 2) item(key = "pl-filters") { filters(Modifier) }
        playlistRail("your-pl-rail", "Your playlists", shelves.yours, cards, cards.new) { onKind(PlaylistShelves.YOURS) }
        shelves.first.forEach { discoverRail(it, cards, onKind) }
        playlistRail("mirrored-pl-rail", "Mirrored playlists", shelves.mirrored, cards) { onKind(PlaylistShelves.MIRRORED) }
        shelves.last.forEach { discoverRail(it, cards, onKind) }
    }
}

private fun LazyListScope.playlistRail(key: String, title: String, list: List<MusicPlaylist>, cards: PlaylistCards, new: (() -> Unit)? = null, onAll: () -> Unit) {
    if (list.isEmpty() && new == null) return
    item(key = key) {
        MediaRail(
            title = title,
            actionLabel = if (list.size > 6) "See all (${list.size})" else null,
            onAction = onAll.takeIf { list.size > 6 },
            state = cards.spots.row(key),
        ) {
            if (new != null) item(key = "new playlist") { NewPlaylistTile(Modifier.width(cardWidth()), new) }
            items(list.take(MOST_IN_A_RAIL), key = { it.idString }) { PlaylistCard(it, cards, key, Modifier.width(cardWidth())) }
        }
    }
}

private fun LazyListScope.discoverRail(shelf: DiscoverShelf, cards: PlaylistCards, onKind: (String) -> Unit) {
    val list = shelf.playlists
    val row = "disc-rail-${shelf.label}"
    item(key = row) {
        MediaRail(
            title = shelf.label,
            actionLabel = if (list.size > 6) "See all (${list.size})" else null,
            onAction = { onKind(PlaylistShelves.kindOf(shelf)) }.takeIf { list.size > 6 },
            state = cards.spots.row(row),
        ) {
            items(list, key = { it.key }) { MixCard(it, cards, row, Modifier.width(cardWidth())) }
        }
    }
}

/** "See all" has the rest */
private const val MOST_IN_A_RAIL = 24

@Composable
private fun cardWidth(): Dp = if (LocalIsTv.current) 128.dp else 118.dp

/** one kind at a time: a dense grid */
@Composable
private fun PlaylistKindGrid(kind: String, shelves: PlaylistShelves, cards: PlaylistCards, filters: @Composable (Modifier) -> Unit) {
    val shelf = shelves.shelf(kind)
    val list = if (kind == PlaylistShelves.MIRRORED) shelves.mirrored else shelves.yours
    Column(modifier = Modifier.fillMaxSize()) {
        filters(Modifier.padding(top = 6.dp, bottom = 10.dp))
        LazyVerticalGrid(
            state = cards.spots.grid,
            columns = GridCells.Adaptive(minSize = cardWidth()),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (shelf != null) gridItems(shelf.playlists, key = { "f-disc-${it.key}" }) { MixCard(it, cards, "grid") }
            else {
                if (cards.new != null && kind == PlaylistShelves.YOURS) item(key = "new playlist") { NewPlaylistTile(onClick = cards.new) }
                gridItems(list, key = { "f-pl-${it.idString}" }) { PlaylistCard(it, cards, "grid") }
            }
        }
    }
}

@Composable
private fun PlaylistCard(p: MusicPlaylist, cards: PlaylistCards, row: String, modifier: Modifier = Modifier) {
    val spot = "$row|${p.idString}"
    val tiles = remember(p.coverTiles) { p.coverTiles.mapNotNull { cards.api.artwork.resolve(it) } }
    AlbumGridTile(
        title = p.name,
        subtitle = PlaylistCardText.under(p),
        artworkUrl = cards.api.artwork.resolve(p.imageUrl),
        mosaicUrls = tiles,
        tracksPresent = 0,
        trackCount = 0,
        modifier = modifier.then(cards.spots.mark(spot)),
        contextItem = remember(p, cards) { cards.menu(p) },
        onClick = { cards.open(p, spot) },
    )
}

@Composable
private fun MixCard(p: DiscoverPlaylistSummary, cards: PlaylistCards, row: String, modifier: Modifier = Modifier) {
    val spot = "$row|${p.key}"
    val tiles = remember(p.coverTiles) { p.coverTiles.mapNotNull { cards.api.artwork.resolve(it) } }
    AlbumGridTile(
        title = p.title,
        subtitle = PlaylistCardText.under(p),
        artworkUrl = cards.api.artwork.resolve(p.coverUrl),
        mosaicUrls = tiles,
        tracksPresent = 0,
        trackCount = 0,
        modifier = modifier.then(cards.spots.mark(spot)),
        contextItem = remember(p, cards) { cards.mixMenu(p) },
        onClick = { cards.openMix(p, spot) },
    )
}

/** the banner on top: what it shows and where it goes */
internal data class PlaylistHeroPick(val mix: DiscoverPlaylistSummary?, val playlist: MusicPlaylist?) {
    val title: String get() = mix?.title ?: playlist?.name.orEmpty()
    val badge: String get() = if (mix != null) "SOULSYNC MIX · MADE FOR YOU" else "QUICK PLAY"
    val art: String? get() = mix?.let { it.coverUrl ?: it.coverTiles.firstOrNull() } ?: playlist?.let { it.imageUrl ?: it.coverTiles.firstOrNull() }
    val about: String
        get() = when {
            mix == null -> PlaylistCardText.songs(playlist?.trackCount ?: 0)
            !mix.subtitle.isNullOrBlank() -> mix.subtitle.orEmpty()
            mix.trackCount > 0 -> "${PlaylistCardText.songs(mix.trackCount)} · Curated by SoulSync"
            else -> "Your library, nonstop"
        }

    companion object {
        /** flow, on repeat, a daily mix, whatever there is, or the playlist you go back to */
        fun of(shelves: PlaylistShelves): PlaylistHeroPick? {
            val mixes = (shelves.first + shelves.last).flatMap { it.playlists }
            val mix = mixes.firstOrNull { it.key == "flow" }
                ?: mixes.firstOrNull { it.key == "on-repeat" }
                ?: mixes.firstOrNull { it.key.startsWith("daily-") }
                ?: mixes.firstOrNull()
            val playlist = shelves.yours.firstOrNull { it.liked } ?: shelves.yours.firstOrNull()
            return if (mix == null && playlist == null) null else PlaylistHeroPick(mix, playlist)
        }
    }
}

private const val HERO = "hero"
private val HeroShape = RoundedCornerShape(18.dp)
private val ShortcutShape = RoundedCornerShape(12.dp)

@Composable
private fun PlaylistHero(shelves: PlaylistShelves, cards: PlaylistCards) {
    val pick = remember(shelves) { PlaylistHeroPick.of(shelves) } ?: return
    val isTv = LocalIsTv.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(if (isTv) 108.dp else 98.dp)
            .tvArtFocus(HeroShape)
            .clip(HeroShape)
            .background(
                Brush.horizontalGradient(
                    listOf(SoulSyncColors.Accent.copy(alpha = 0.28f), Color(0xFF171A2B), Color(0xFF111320)),
                ),
            )
            .border(1.dp, SoulSyncColors.Accent.copy(alpha = 0.35f), HeroShape)
            .then(cards.spots.mark(HERO))
            .ringClick { pick.mix?.let { cards.openMix(it, HERO) } ?: pick.playlist?.let { cards.open(it, HERO) } }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SoulSyncArtwork(
            url = cards.api.artwork.resolve(pick.art),
            contentDescription = pick.title,
            fallbackIcon = Icons.Default.MusicNote,
            modifier = Modifier
                .size(if (isTv) 78.dp else 68.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF1F2336)),
        )
        PlaylistHeroWords(pick, isTv, Modifier.weight(1f))
        PlaylistHeroOpen()
    }
}

@Composable
private fun PlaylistHeroWords(pick: PlaylistHeroPick, isTv: Boolean, modifier: Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            // a phone has no room for both halves: wrapped, they pushed the last line out
            text = if (isTv) pick.badge else pick.badge.substringAfter(" · "),
            color = SoulSyncColors.AccentLight,
            fontSize = 10.5.sp,
            // the usual line is 24 high: three of them pushed the last one out of the card
            lineHeight = 14.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.9.sp,
            maxLines = 1,
        )
        Text(
            text = pick.title,
            color = Color.White,
            fontSize = if (isTv) 21.sp else 18.sp,
            lineHeight = if (isTv) 26.sp else 23.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = pick.about,
            color = Color.White.copy(alpha = 0.72f),
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PlaylistHeroOpen() {
    // a tv keeps white for focus, and the card has the focus, not its badge: a
    // tvFocusFill in here would switch the card's ring off
    val tv = LocalIsTv.current
    val words = if (tv) Color.White else Color.Black
    Surface(shape = CircleShape, color = if (tv) TvFocusLook.PrimaryRest else Color.White) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = words, modifier = Modifier.size(16.dp))
            Text("Open", color = words, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** the ones you go back to, as small tiles */
@Composable
private fun PlaylistShortcuts(list: List<MusicPlaylist>, cards: PlaylistCards) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        list.take(if (LocalIsTv.current) 4 else 2).forEach { PlaylistShortcut(it, cards, Modifier.weight(1f)) }
    }
}

@Composable
private fun PlaylistShortcut(p: MusicPlaylist, cards: PlaylistCards, modifier: Modifier) {
    val tiles = remember(p.coverTiles) { p.coverTiles.mapNotNull { cards.api.artwork.resolve(it) } }
    Row(
        modifier = modifier
            .height(54.dp)
            .tvArtFocus(ShortcutShape)
            .clip(ShortcutShape)
            .background(if (p.liked) SoulSyncColors.Accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (p.liked) SoulSyncColors.Accent.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.09f), ShortcutShape)
            .then(cards.spots.mark("short|${p.idString}"))
            .ringClick { cards.open(p, "short|${p.idString}") },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MosaicArtwork(
            primaryUrl = cards.api.artwork.resolve(p.imageUrl),
            mosaicUrls = tiles,
            contentDescription = p.name,
            modifier = Modifier.size(54.dp).clip(RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp)),
        )
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(p.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(PlaylistCardText.songs(p.trackCount), color = SoulSyncColors.TextSecondary, fontSize = 11.sp, maxLines = 1)
        }
    }
}

@Composable
private fun PlaylistFilterBar(
    chips: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    spots: PlaylistSpots,
    modifier: Modifier = Modifier,
) {
    val pill = remember { FocusRequester() }
    if (LocalIsTv.current) {
        LaunchedEffect(Unit) {
            if (spots.pillPicked) {
                spots.pillPicked = false
                withFrameNanos { }
                runCatching { pill.requestFocus() }
            }
        }
    }
    LazyRow(
        state = spots.chips,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier,
    ) {
        items(chips, key = { it.first }) { (key, label) ->
            val on = selected == key
            ChoicePill(label, on, if (on) Modifier.focusRequester(pill) else Modifier) { onSelect(key) }
        }
    }
}
