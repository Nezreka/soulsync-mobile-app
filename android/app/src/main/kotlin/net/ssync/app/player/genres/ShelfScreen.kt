package net.ssync.app.player.genres

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.ButtonDefaults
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import net.ssync.app.player.ActivePlayable
import net.ssync.app.player.AlbumGridTile
import net.ssync.app.player.ArtistSeed
import net.ssync.app.player.EmptyBox
import net.ssync.app.player.FocusOnOpen
import net.ssync.app.player.LoadingBox
import net.ssync.app.player.MosaicArtwork
import net.ssync.app.player.MusicSorts
import net.ssync.app.player.PageTop
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.PlayerDestination
import net.ssync.app.player.QueuePill
import net.ssync.app.player.SoulSyncArtwork
import net.ssync.app.player.TvAwareButton
import net.ssync.app.player.albumCoverUrl
import net.ssync.app.player.keptCard
import net.ssync.app.player.keptGrid
import net.ssync.app.player.keptList
import net.ssync.app.player.menu
import net.ssync.app.player.playables
import net.ssync.app.player.rememberKept
import net.ssync.app.player.toSeed
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.GenreShelf
import net.ssync.player.LibAlbum
import net.ssync.player.MusicApiResult
import net.ssync.player.MusicChannel
import net.ssync.player.MusicChannelTrack
import net.ssync.player.PlayerApiClient

internal enum class ShelfKind(val word: String) { GENRE("Genre"), LABEL("Label") }

/** the albums of a genre or a label, a page at a time */
@Stable
internal class Shelf(val kind: ShelfKind, val name: String, private val api: PlayerApiClient) {
    var albums by mutableStateOf<List<LibAlbum>>(emptyList())
        private set
    var total by mutableStateOf<Int?>(null)
        private set
    var more by mutableStateOf(true)
        private set
    var sort by mutableStateOf("year_desc")
    var sortedBy by mutableStateOf<String?>(null)
        private set
    /** the last ask came to nothing: it isn't asked again by itself */
    var stuck by mutableStateOf(false)
        private set
    private var channel: MusicChannel? = null
    private var page = 0
    private var asked = 0

    val artists by androidx.compose.runtime.derivedStateOf { GenreShelf.artists(albums) }

    /** the first page, in the order that's picked. nothing when it's here already */
    suspend fun open(onDeviceRevoked: () -> Unit) {
        if (sortedBy != sort) ask(first = true, onDeviceRevoked)
    }

    suspend fun goOn(onDeviceRevoked: () -> Unit) {
        if (more) ask(first = false, onDeviceRevoked)
    }

    private suspend fun ask(first: Boolean, onDeviceRevoked: () -> Unit) {
        // another order picked meanwhile: the late answer belongs to no list
        val mine = ++asked
        val by = sort
        val at = if (first) 1 else page + 1
        stuck = false
        val r = api.fetchAlbumsPage(
            limit = 60, page = at, sort = by,
            genre = name.takeIf { kind == ShelfKind.GENRE }.orEmpty(),
            label = name.takeIf { kind == ShelfKind.LABEL }.orEmpty(),
        )
        if (mine != asked) return
        when (r) {
            is MusicApiResult.Success -> {
                albums = if (first) r.data.items else (albums + r.data.items).distinctBy { it.id }
                more = r.data.hasNext
                total = r.data.total
                page = at
                sortedBy = by
            }
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> {
                stuck = true
                // the order on screen is the one the pill names
                sortedBy?.let { sort = it }
            }
        }
    }

    /** songs from all over it: the server's own pick of a genre, else a few of its albums */
    suspend fun shuffled(): List<ActivePlayable> {
        if (kind == ShelfKind.GENRE && channel == null) {
            channel = (api.fetchMusicChannels() as? MusicApiResult.Success)?.data?.let { GenreShelf.channel(it, name) }
        }
        channel?.let { of -> return of.trackItems.shuffled().take(SONGS).map { it.playable(api) } }
        return GenreShelf.some(albums, ALBUMS).chunked(AT_ONCE).flatMap { few ->
            coroutineScope {
                few.map { al -> async { (api.fetchAlbumDetail(al.id) as? MusicApiResult.Success)?.data?.playables(api).orEmpty() } }.awaitAll().flatten()
            }
        }.shuffled().take(SONGS)
    }

    private companion object {
        const val SONGS = 100
        const val ALBUMS = 12
        const val AT_ONCE = 4
    }
}

internal fun MusicChannelTrack.playable(api: PlayerApiClient) = ActivePlayable(
    itemType = "track",
    itemId = id.toString(),
    title = title,
    subtitle = artist,
    artworkUrl = api.artwork.albumArtwork(albumId),
    streamUrl = api.streamUrl("track", id.toString()),
    parentId = albumId?.toString(),
)

/** a genre's page, or a label's: shuffle it, who makes it, and its albums */
@Composable
internal fun ShelfScreen(
    kind: ShelfKind,
    name: String,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    onDeviceRevoked: () -> Unit,
) {
    val shelf = rememberKept("shelf") { Shelf(kind, name, api) }
    LaunchedEffect(shelf, shelf.sort) { shelf.open(onDeviceRevoked) }
    if (shelf.albums.isEmpty()) {
        return when {
            shelf.stuck -> EmptyBox("Couldn't reach your library. Try again in a moment.")
            shelf.sortedBy == null -> LoadingBox()
            else -> EmptyBox("Nothing in your library is filed under $name.")
        }
    }
    val tv = LocalIsTv.current
    val shuffleFocus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var userActed by remember { mutableStateOf(false) }
    if (tv) FocusOnOpen("$kind:$name", shuffleFocus, holds = { focused }, userActed = { userActed })
    LazyVerticalGrid(
        state = keptGrid("shelf"),
        columns = GridCells.Adaptive(minSize = if (tv) 176.dp else 152.dp),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = PageTop + 10.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown) userActed = true
            false
        },
    ) {
        item(key = "top", span = { GridItemSpan(maxLineSpan) }) {
            ShelfTop(shelf, api, coordinator, Modifier.focusRequester(shuffleFocus).onFocusChanged { focused = it.hasFocus })
        }
        if (shelf.artists.size > 1) {
            item(key = "artists", span = { GridItemSpan(maxLineSpan) }) { ShelfArtists(shelf.artists, api, onNavigate) }
        }
        item(key = "albums", span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Albums", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                QueuePill(MusicSorts.label(MusicSorts.ALBUMS, shelf.sort)) { shelf.sort = MusicSorts.next(MusicSorts.ALBUMS, shelf.sort) }
            }
        }
        items(shelf.albums, key = { it.id }, contentType = { "album" }) { album ->
            val art = albumCoverUrl(api, album.id, album.imageUrl ?: album.remoteImageUrl)
            AlbumGridTile(
                title = album.title,
                subtitle = listOfNotNull(album.artistName, album.year?.toString()).joinToString(" · "),
                artworkUrl = art,
                tracksPresent = album.tracksPresent,
                trackCount = album.trackCount,
                modifier = Modifier.keptCard("album-${album.id}"),
                contextItem = album.menu(art),
                onClick = { onNavigate(PlayerDestination.AlbumDetail(album.id, seed = album.toSeed(api))) },
            )
        }
        if (shelf.more) {
            item(key = "more", span = { GridItemSpan(maxLineSpan) }) { MoreAlbums(shelf, onDeviceRevoked) }
        }
    }
}

/** scrolled to: the next page comes by itself */
@Composable
private fun MoreAlbums(shelf: Shelf, onDeviceRevoked: () -> Unit) {
    val scope = rememberCoroutineScope()
    if (shelf.stuck) {
        QueuePill("Couldn't load more. Try again") { scope.launch { shelf.goOn(onDeviceRevoked) } }
    } else {
        LaunchedEffect(shelf.albums.size) { shelf.goOn(onDeviceRevoked) }
        Text("Loading…", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
    }
}

@Composable
private fun ShelfTop(shelf: Shelf, api: PlayerApiClient, coordinator: PlaybackCoordinator, shuffleModifier: Modifier) {
    val tiles = remember(shelf.albums.firstOrNull()?.id) {
        shelf.albums.mapNotNull { albumCoverUrl(api, it.id, it.imageUrl ?: it.remoteImageUrl) }.distinct().take(4)
    }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            val shape = RoundedCornerShape(12.dp)
            Box(
                Modifier
                    .size(if (LocalIsTv.current) 148.dp else 116.dp)
                    .clip(shape)
                    .background(SoulSyncColors.CardRaised)
                    .border(0.75.dp, Color.White.copy(alpha = 0.09f), shape),
            ) {
                MosaicArtwork(null, tiles, contentDescription = "", modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(shelf.kind.word, color = SoulSyncColors.AccentLight, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(
                    shelf.name,
                    color = Color.White,
                    fontSize = 26.sp,
                    lineHeight = 29.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    GenreShelf.line(shelf.total, shelf.albums.size, shelf.artists.size, all = !shelf.more),
                    color = SoulSyncColors.TextSecondary,
                    fontSize = 12.5.sp,
                )
            }
        }
        ShuffleShelf(shelf, coordinator, shuffleModifier)
    }
}

@Composable
private fun ShuffleShelf(shelf: Shelf, coordinator: PlaybackCoordinator, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    TvAwareButton(
        onClick = {
            if (!busy) {
                busy = true
                scope.launch {
                    val songs = shelf.shuffled()
                    busy = false
                    if (songs.isNotEmpty()) coordinator.playAudio(songs.first(), songs.drop(1))
                    else android.widget.Toast.makeText(context, "None of it can be played right now", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        },
        enabled = true,
        shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.buttonColors(containerColor = SoulSyncColors.Accent, contentColor = SoulSyncColors.OnAccent),
        modifier = modifier.then(if (LocalIsTv.current) Modifier.width(220.dp) else Modifier.fillMaxWidth()).height(44.dp).dpadFocusable(),
    ) {
        Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (busy) "Starting…" else "Shuffle", fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun ShelfArtists(artists: List<GenreShelf.ShelfArtist>, api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Artists", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        LazyRow(state = keptList("shelf-artists"), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(artists, key = { it.id }) { artist ->
                val face = api.artwork.resolve("/api/library/v2/artwork/artist/${artist.id}?size=thumb")
                val shape = RoundedCornerShape(14.dp)
                Column(
                    modifier = Modifier
                        .width(92.dp)
                        .keptCard("artist-${artist.id}")
                        .tvArtFocus(shape)
                        .clip(shape)
                        .clickable { onNavigate(PlayerDestination.ArtistDetail(artist.id, ArtistSeed(artist.name, face))) }
                        .padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SoulSyncArtwork(
                        face,
                        contentDescription = null,
                        fallbackIcon = Icons.Default.Person,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape).background(SoulSyncColors.CardRaised),
                    )
                    Text(artist.name, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
