package net.ssync.app.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.app.player.playlists.Fits
import net.ssync.app.player.playlists.PlaylistSongsBar
import net.ssync.app.player.playlists.PlaylistView
import net.ssync.app.player.playlists.rememberPlaylistChanges
import net.ssync.app.player.playlists.rememberShownSongs
import net.ssync.app.player.playlists.songsThatFit
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.DiscoverPlaylistDetail
import net.ssync.player.MissingSongs
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlaylistDetail
import net.ssync.player.PlaylistTrackItem
import net.ssync.player.RadioSet
import net.ssync.player.SongRefPayload
import net.ssync.player.SongSort
import net.ssync.player.SourceProblem
import net.ssync.player.TasteThing

/** a playlist's page, whoever made it: yours, a mirrored one, a daily mix */
internal class PlaylistPage(
    val name: String,
    val about: String?,
    val songs: List<PlaylistTrackItem>,
    /** null: it can't be kept on the device */
    val download: DownloadTarget?,
    /** the playlist a radio can start from; a mix has none */
    val radioFrom: Int? = null,
    val playlistId: Int? = null,
    val mixKey: String? = null,
    /** what kind it is, over the name: "Smart playlist", "Mirrored from Deezer" */
    val kind: String? = null,
    val problem: SourceProblem? = null,
    /** its own picture. null: made of its albums */
    val cover: String? = null,
) {
    /** the same page with its songs in another order */
    fun listing(songs: List<PlaylistTrackItem>) =
        if (songs === this.songs) this else PlaylistPage(name, about, songs, download, radioFrom, playlistId, mixKey, kind, problem, cover)

    /** the covers of its first four albums */
    fun tiles(api: PlayerApiClient): List<String> =
        songs.mapNotNull { api.artwork.albumArtwork(it.albumId) ?: api.artwork.resolve(it.imageUrl) }.distinct().take(4)

    /** what its Play plays: each song that plays, and where it sits on the page */
    fun queue(api: PlayerApiClient, missing: Boolean): List<Pair<Int, ActivePlayable>> = songs.mapIndexedNotNull { i, song ->
        val plays = song.playable(api) ?: song.missing?.takeIf { missing }?.let { MissingPlays.playable(it, api.artwork.resolve(song.imageUrl), api) }
        plays?.let { i to it.copy(playlistId = playlistId, mixKey = mixKey) }
    }

    val taste: TasteThing? = when {
        playlistId != null -> TasteThing("playlist", name, key = "$playlistId")
        mixKey != null -> TasteThing("mix", name, key = mixKey)
        else -> null
    }

    /** every song that plays, for a Play without the page */
    fun songsToPlay(api: PlayerApiClient): List<ActivePlayable> = queue(api, MissingPlays.here()).map { it.second }

    /** the queue from the row at [row] on, and the song it starts with */
    fun from(row: Int, queue: List<Pair<Int, ActivePlayable>>): List<ActivePlayable> =
        queue.filter { it.first >= row }.map { it.second }.takeIf { queue.any { q -> q.first == row } }.orEmpty()
}

internal fun playlistPage(pl: PlaylistDetail) = PlaylistPage(
    name = pl.name,
    about = pl.description,
    songs = pl.tracks,
    download = DownloadTarget(
        type = "playlist",
        id = (if (pl.kind == "yours") "user:" else "mirror:") + pl.id,
        title = pl.name,
        artwork = relativeArt(pl.imageUrl),
        groupTitle = pl.name,
    ),
    radioFrom = pl.id,
    playlistId = pl.id,
    kind = PlaylistText.kind(pl),
    problem = pl.sourceProblem,
    cover = pl.imageUrl,
)

@Composable
fun PlaylistDetailScreen(
    playlistId: Int,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onDeviceRevoked: () -> Unit,
) {
    var playlist by rememberKept("playlist") { mutableStateOf<PlaylistDetail?>(null) }
    var isLoading by rememberKept("isLoading") { mutableStateOf(true) }
    // it was changed: read again under the page, which stays as it is meanwhile
    var turn by remember { mutableIntStateOf(0) }
    LaunchedEffect(playlistId, api, turn) {
        if (turn == 0) isLoading = true
        when (val r = api.fetchPlaylistDetail(playlistId)) {
            is MusicApiResult.Success -> playlist = r.data
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> Unit
        }
        isLoading = false
    }
    val pl = playlist
    if (isLoading) return LoadingBox()
    if (pl == null) return EmptyBox("Playlist not found.")
    val page = remember(pl) { playlistPage(pl) }
    // a friend's playlist is theirs, and a guest changes nothing
    val may = pl.may?.takeUnless { LocalVisiting.current || LocalIsGuest.current }
    PlaylistBody(page, "playlist:$playlistId", api, coordinator, pl.takeIf { may?.songs == true || may?.playlist == true }) { turn++ }
}

internal fun mixPage(pl: DiscoverPlaylistDetail, key: String, title: String): PlaylistPage {
    val name = pl.name.ifBlank { title }
    return PlaylistPage(
        name = name,
        about = pl.blurb,
        songs = pl.songs,
        // the same key the web player sends: discover:<key>
        download = DownloadTarget(type = "playlist", id = "discover:$key", title = name, groupTitle = name),
        mixKey = key,
    )
}

/**
 * one of soulsync's own playlists (a daily mix, a mood, fresh tape, flow,
 * listenbrainz)
 */
@Composable
fun DiscoverPlaylistDetailScreen(
    key: String,
    title: String,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onDeviceRevoked: () -> Unit,
) {
    var playlist by rememberKept("playlist") { mutableStateOf<DiscoverPlaylistDetail?>(null) }
    var isLoading by rememberKept("isLoading") { mutableStateOf(true) }
    LaunchedEffect(key, api) {
        isLoading = true
        when (val r = api.fetchDiscoverPlaylistDetail(key)) {
            is MusicApiResult.Success -> playlist = r.data
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> Unit
        }
        isLoading = false
    }
    val pl = playlist
    if (isLoading) return LoadingBox()
    if (pl == null) return EmptyBox("Playlist not found.")
    val page = remember(pl) { mixPage(pl, key, title) }
    PlaylistBody(page, "mix:$key", api, coordinator)
}

@Composable
internal fun PlaylistBody(
    whole: PlaylistPage,
    pageKey: String,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    /** the playlist, when this profile may change it */
    mine: PlaylistDetail? = null,
    onChanged: () -> Unit = {},
) {
    val likedState = rememberLikedTracksState(api)
    val missing = MissingPlays.here()
    val view = rememberKept("view") { PlaylistView() }
    val shown = rememberShownSongs(whole.songs, view)
    val page = remember(whole, shown.all) { if (view.sort == SongSort.ORDER) whole else whole.listing(shown.all.map { it.song }) }
    val changes = rememberPlaylistChanges(mine, view, api, onChanged)
    val queue = remember(page, api, missing) { page.queue(api, missing) }
    val songs = remember(queue) { queue.map { it.second } }
    // the ones in this library: what can be downloaded, or start a radio
    val here = remember(songs) { songs.count { it.inLibrary } }
    val playingId = coordinator.activeItem?.takeIf { it.itemType == "track" }?.itemId
    // a tv opens the playlist on play, not the sidebar; a key press stops it pulling focus
    val playFocus = remember { FocusRequester() }
    var playFocused by remember(pageKey) { mutableStateOf(false) }
    var userActed by remember(pageKey) { mutableStateOf(false) }
    if (LocalIsTv.current) FocusOnOpen(pageKey, playFocus, holds = { playFocused }, userActed = { userActed })
    val playFrom: (Int) -> Unit = remember(page, queue, coordinator) {
        { row ->
            val songs = page.from(row, queue)
            if (songs.isNotEmpty()) coordinator.playAudio(songs.first(), songs.drop(1))
        }
    }

    // a mix has no number the server could suggest songs by
    val fits = if (mine?.may?.songs == true) rememberKept("fits") { Fits(mine.id, api) } else null
    val list = rememberLazyListState()
    // the tv's own rule put play in the middle, and the picture over the top edge
    CalmScroll(on = LocalIsTv.current) { Box {
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(top = PageTop, bottom = 32.dp),
        modifier = Modifier.onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown) userActed = true
            false
        },
    ) {
        item {
            val tv = LocalIsTv.current
            Column(modifier = (if (tv) Modifier.holdsTop(list) else Modifier).padding(horizontal = 18.dp).padding(top = 10.dp)) {
                PlaylistTitle(page, here, remember(whole) { whole.tiles(api) }, api)
                Spacer(modifier = Modifier.height(14.dp))
                PlaylistButtons(
                    page = page,
                    songs = songs,
                    api = api,
                    coordinator = coordinator,
                    playModifier = Modifier
                        .focusRequester(playFocus)
                        .onFocusChanged { playFocused = it.isFocused || it.hasFocus },
                )
                if (tv) {
                    PlaylistQueueRow(songs, coordinator)
                    PlaylistExtras(page, here, api)
                }
            }
            if (!tv) PlaylistMoreButtons(page, songs, here, api, coordinator)
            Column(modifier = Modifier.padding(horizontal = 18.dp).padding(bottom = 10.dp)) {
                if (page.songs.size > 1 || changes != null) {
                    Spacer(modifier = Modifier.height(14.dp))
                    // a friend's playlist: this server has nothing to say about its sound
                    PlaylistSongsBar(view, whole.songs, page.playlistId.takeUnless { LocalVisiting.current }, api, changes?.edit, changes?.keep)
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
        if (shown.found.isEmpty() && whole.songs.isNotEmpty()) item(key = "none") { EmptyBox("No song like that in here.") }
        itemsIndexed(shown.found, key = { _, s -> "song ${s.place}" }, contentType = { _, _ -> "song" }) { idx, placed ->
            PlaylistSongRow(
                placed.song, api, likedState, playing = playingId, last = idx == shown.found.lastIndex, missing = missing,
                takeOut = changes?.takeOut?.takeIf { placed.song.key != null }?.let { out -> { out(placed) } },
                onPlay = { playFrom(shown.playsAt(placed)) },
            )
        }
        if (fits != null && !view.finding) songsThatFit(fits, api, coordinator, onAdded = onChanged)
    }
    changes?.Dialogs(Modifier.align(Alignment.BottomCenter))
    } }
}

/** its picture, with the words beside it */
@Composable
private fun PlaylistTitle(page: PlaylistPage, plays: Int, tiles: List<String>, api: PlayerApiClient) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (tiles.isNotEmpty() || !page.cover.isNullOrBlank()) {
            val shape = RoundedCornerShape(12.dp)
            Box(
                Modifier
                    .size(if (LocalIsTv.current) 148.dp else 116.dp)
                    .clip(shape)
                    .background(SoulSyncColors.CardRaised)
                    .border(0.75.dp, Color.White.copy(alpha = 0.09f), shape),
            ) {
                MosaicArtwork(api.artwork.resolve(page.cover), tiles, contentDescription = "", modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.weight(1f)) { PlaylistWords(page, plays) }
    }
    // a friend's playlist: theirs to sort out
    if (page.problem != null && !LocalVisiting.current) SourceProblemNote(page.problem)
}

@Composable
private fun PlaylistWords(page: PlaylistPage, plays: Int) {
    page.kind?.let {
        Text(text = it, color = SoulSyncColors.AccentLight, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(4.dp))
    }
    // a long name beside the picture, a very long one ends in dots
    Text(
        text = page.name,
        color = SoulSyncColors.TextPrimary,
        fontSize = if (page.name.length > 28 && !LocalIsTv.current) 20.sp else 24.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 4,
        overflow = TextOverflow.Ellipsis,
    )
    if (!page.about.isNullOrBlank()) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = page.about, color = SoulSyncColors.TextSecondary, fontSize = 13.5.sp)
    }
    Spacer(modifier = Modifier.height(4.dp))
    Text(text = PlaylistText.count(page.songs, plays), color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
}

/** the service it comes from took it away, or wants a new sign-in: the songs it had stay */
@Composable
private fun SourceProblemNote(problem: SourceProblem) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .padding(top = 12.dp)
            .clip(shape)
            .background(SoulSyncColors.Warning.copy(alpha = 0.10f))
            .border(1.dp, SoulSyncColors.Warning.copy(alpha = 0.35f), shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(problem.text, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
        if (problem.detail.isNotBlank()) Text(problem.detail, color = SoulSyncColors.TextSoft, fontSize = 12.5.sp)
    }
}

/** a playlist's words, pure so they're tested */
internal object PlaylistText {
    private val SERVICES = mapOf(
        "spotify" to "Spotify", "deezer" to "Deezer", "tidal" to "Tidal", "youtube" to "YouTube",
        "youtube_music" to "YouTube Music", "apple" to "Apple Music", "qobuz" to "Qobuz", "beatport" to "Beatport",
        "listenbrainz" to "ListenBrainz", "lastfm" to "Last.fm", "soundcloud" to "SoundCloud",
        "soulsync_mix" to "your mix", "file" to "a file", "m3u" to "a file",
    )

    /** spotify_public, deezer_link: the service is what counts */
    private fun service(source: String?): String? = source?.lowercase()?.let { SERVICES[it] ?: SERVICES[it.substringBefore('_').substringBefore('-')] }

    /** null: an older server that doesn't say, so nothing is claimed */
    fun kind(pl: PlaylistDetail): String? = when {
        pl.smart -> "Smart playlist"
        !pl.sharedBy.isNullOrBlank() -> "Shared by ${pl.sharedBy}"
        pl.liked -> null
        pl.kind == "yours" -> "Your playlist"
        else -> service(pl.source)?.let { "Mirrored from $it" }
    }

    /** "24 songs · 3 not in your library · 1 explicit, hidden for this profile" */
    fun count(songs: List<PlaylistTrackItem>, here: Int): String {
        val hidden = songs.count { it.unplayable == "explicit" }
        return listOfNotNull(
            AudioQueueEdit.songCount(songs.size),
            (songs.size - here - hidden).takeIf { it > 0 }?.let { "$it not in your library" },
            hidden.takeIf { it > 0 }?.let { "$it explicit, hidden for this profile" },
        ).joinToString(" · ")
    }

    /** a row's second line, with why it can't be played as it is; [clip] once that's known */
    fun line(song: PlaylistTrackItem, clip: Boolean): String = listOfNotNull(
        song.artist.ifBlank { null },
        song.album?.ifBlank { null },
        when {
            song.trackId != null -> null
            song.unplayable == "explicit" -> "Explicit, hidden for this profile"
            clip -> MissingPlays.CLIP
            else -> MissingPlays.NOT_HERE
        },
    ).joinToString(" · ")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaylistButtons(
    page: PlaylistPage,
    songs: List<ActivePlayable>,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    playModifier: Modifier,
) {
    // three buttons with words don't fit a phone side by side: its radio is in the row below
    val tv = LocalIsTv.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        maxItemsInEachRow = if (tv) 3 else 2,
    ) {
        TvAwareButton(
            onClick = { if (songs.isNotEmpty()) coordinator.playAudio(songs.first(), songs.drop(1)) },
            enabled = songs.isNotEmpty(),
            shape = RoundedCornerShape(999.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = SoulSyncColors.Accent,
                contentColor = SoulSyncColors.OnAccent,
            ),
            modifier = playModifier.weight(1f).height(44.dp).dpadFocusable(),
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(19.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Play", fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        PlaylistButton(
            icon = Icons.Default.Shuffle,
            label = "Shuffle",
            modifier = Modifier.weight(1f),
            enabled = songs.isNotEmpty(),
            onClick = {
                val shuffled = songs.shuffled()
                if (shuffled.isNotEmpty()) coordinator.playAudio(shuffled.first(), shuffled.drop(1))
            },
        )
        if (tv) PlaylistRadio(page, songs, api, coordinator, Modifier.weight(1f))
    }
}

@Composable
private fun PlaylistRadio(page: PlaylistPage, songs: List<ActivePlayable>, api: PlayerApiClient, coordinator: PlaybackCoordinator, modifier: Modifier) {
    if (page.radioFrom == null || LocalVisiting.current || songs.none { it.inLibrary }) return
    PlaylistRadioButton(page.radioFrom, page.name, api, coordinator, modifier)
}

/** a phone: everything but play and shuffle in one row that scrolls sideways, so the songs start higher up */
@Composable
private fun PlaylistMoreButtons(page: PlaylistPage, songs: List<ActivePlayable>, plays: Int, api: PlayerApiClient, coordinator: PlaybackCoordinator) {
    Row(
        modifier = Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaylistRadio(page, songs, api, coordinator, Modifier)
        PlaylistQueueRow(songs, coordinator, wide = false)
        if (plays > 0) PlaylistDownload(page, plays, api, Modifier)
        PlaylistTaste(page, api, Modifier)
    }
    // a sentence, not a button
    if (plays == 0) Column(Modifier.padding(horizontal = 18.dp).padding(top = 10.dp)) { PlaylistDownload(page, 0, api, Modifier) }
}

@Composable
private fun PlaylistRadioButton(id: Int, name: String, api: PlayerApiClient, coordinator: PlaybackCoordinator, modifier: Modifier) {
    val start = rememberRadioStarter()
    var busy by remember(id) { mutableStateOf(false) }
    PlaylistButton(
        icon = Icons.Default.Radio,
        label = if (busy) "Starting…" else "Start radio",
        modifier = modifier,
        // a tv has it beside play
        small = !LocalIsTv.current,
        onClick = {
            if (!busy) {
                busy = true
                start({ busy = false }) { TrackRadioStarter.start(api, coordinator, RadioSet.PLAYLIST, id, name) }
            }
        },
    )
}

/** something playing: the songs can go next or at the end of its queue (held while focused, for the tv) */
@Composable
private fun PlaylistQueueRow(songs: List<ActivePlayable>, coordinator: PlaybackCoordinator, wide: Boolean = true) {
    val context = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    if (songs.isEmpty() || !(AudioQueueEdit.showsPlaylistQueueActions(songs.size, coordinator.activeItem) || focused)) return
    if (wide) Spacer(modifier = Modifier.height(10.dp))
    Row(
        horizontalArrangement = Arrangement.spacedBy(if (wide) 10.dp else 8.dp),
        modifier = Modifier.onFocusChanged { focused = it.hasFocus },
    ) {
        val each = if (wide) Modifier.weight(1f) else Modifier
        PlaylistButton(
            icon = Icons.AutoMirrored.Filled.PlaylistPlay,
            label = "Play next",
            modifier = each,
            small = !wide,
            onClick = {
                if (coordinator.playAudioNext(songs)) android.widget.Toast.makeText(context, "${AudioQueueEdit.songCount(songs.size)} up next", android.widget.Toast.LENGTH_SHORT).show()
            },
        )
        PlaylistButton(
            icon = Icons.AutoMirrored.Filled.QueueMusic,
            label = "Add to queue",
            modifier = each,
            small = !wide,
            onClick = {
                if (coordinator.enqueueAudio(songs)) android.widget.Toast.makeText(context, "${AudioQueueEdit.songCount(songs.size)} added to the queue", android.widget.Toast.LENGTH_SHORT).show()
            },
        )
    }
}

/** a tv's download and taste */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaylistExtras(page: PlaylistPage, plays: Int, api: PlayerApiClient) {
    Spacer(modifier = Modifier.height(10.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val middle = Modifier.align(Alignment.CenterVertically)
        PlaylistDownload(page, plays, api, middle)
        PlaylistTaste(page, api, middle)
    }
}

@Composable
private fun PlaylistDownload(page: PlaylistPage, plays: Int, api: PlayerApiClient, modifier: Modifier) {
    val target = page.download ?: return
    if (page.songs.isEmpty()) return
    if (plays == 0) {
        NothingToDownload("None of these songs are in your library yet, so there is nothing to download.")
    } else {
        // the playlist on the phone, kept in step if wanted (send to a phone on a tv)
        GroupDownloadButton(api = api, target = target.copy(subtitle = "$plays songs"), modifier = modifier)
    }
}

@Composable
private fun PlaylistTaste(page: PlaylistPage, api: PlayerApiClient, modifier: Modifier) {
    val taste = rememberTasteSwitch(remember(page) { page.taste }, api) ?: return
    PlaylistButton(icon = tasteIcon(taste), label = taste.label, modifier = modifier, small = true, onClick = taste.toggle)
}

@Composable
private fun PlaylistSongRow(
    song: PlaylistTrackItem,
    api: PlayerApiClient,
    likedState: LikedTracksState,
    playing: String?,
    last: Boolean,
    missing: Boolean,
    takeOut: (() -> Unit)?,
    onPlay: () -> Unit,
) {
    val playable = song.playable(api)
    val clips by MissingSongs.clips.collectAsState()
    val lookedFor = song.missing?.id?.takeIf { missing }
    val ref = SongRefPayload(
        title = song.title,
        artist = song.artist,
        album = song.album,
        durationMs = song.durationMs,
        lib2TrackId = song.trackId,
    )
    MusicTrackRow(
        title = song.title,
        subtitle = PlaylistText.line(song, clip = clips[lookedFor] == true),
        artworkUrl = api.artwork.albumArtwork(song.albumId) ?: api.artwork.resolve(song.imageUrl),
        duration = formatTrackDuration(song.durationMs),
        isActive = playing != null && playing == (playable?.itemId ?: lookedFor),
        showDivider = !last,
        playable = playable != null || lookedFor != null,
        contextItem = playable?.toContextItem(ref)?.let { menu ->
            if (takeOut == null) menu
            else menu.copy(extraActions = listOf(ContextExtraAction(Icons.Default.RemoveCircleOutline, "Take out of this playlist", onClick = takeOut)))
        },
        trailingActions = playable?.let { p -> { TrackRowActionIcons(song = ref, playable = p, likedState = likedState) } },
        onClick = onPlay,
    )
}

/** a playlist's second buttons, and a folder's: shuffle, a radio, play next, add to queue */
@Composable
internal fun PlaylistButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier,
    enabled: Boolean = true,
    /** as small as the download pill beside it */
    small: Boolean = false,
    onClick: () -> Unit,
) {
    TvAwareOutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, SoulSyncColors.Line),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = SoulSyncColors.Card,
            contentColor = SoulSyncColors.TextPrimary,
        ),
        contentPadding = if (small) PaddingValues(horizontal = 14.dp) else ButtonDefaults.ContentPadding,
        modifier = modifier.height(if (small) 36.dp else 44.dp).dpadFocusable(),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(if (small) 16.dp else 18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(label, fontSize = if (small) 12.5.sp else 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** a download button that can't do anything yet, saying why */
@Composable
private fun NothingToDownload(why: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.Download, contentDescription = null, tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(16.dp))
        Text(why, color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp)
    }
}
