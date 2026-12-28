package net.ssync.app.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadCardFocusable
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.pairing.ui.tvRowArtFocus
import net.ssync.player.SearchRank
import net.ssync.player.GuideChannel
import net.ssync.player.MusicApiResult
import net.ssync.player.MusicChannel
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlayerSettings
import net.ssync.player.TogetherTitle
import net.ssync.player.VideoCatalog
import net.ssync.player.WatchingSession
import net.ssync.player.WatchlistItem
import net.ssync.storage.PairedServerRecord

@Composable
fun WatchlistScreen(
    api: PlayerApiClient,
    onNavigate: (PlayerDestination) -> Unit,
    onDeviceRevoked: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val warmHit = HomeWarmCache.baseUrl == api.baseUrl && HomeWarmCache.watchlist.isNotEmpty()
    var items by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.watchlist else emptyList()) }
    var catalog by remember(api.baseUrl) { mutableStateOf(if (HomeWarmCache.baseUrl == api.baseUrl) HomeWarmCache.catalog else net.ssync.player.VideoCatalog()) }
    var isLoading by remember(api.baseUrl) { mutableStateOf(!warmHit) }
    var kindFilter by rememberKept("kindFilter") { mutableStateOf("all") }
    var sortByTitle by rememberKept("sortByTitle") { mutableStateOf(false) }
    var gridView by rememberKept("gridView") { mutableStateOf(true) }

    LaunchedEffect(api) {
        if (!warmHit) isLoading = true
        coroutineScope {
            launch {
                when (val r = api.fetchWatchlist()) {
                    is MusicApiResult.Success -> {
                        items = r.data
                        HomeWarmCache.watchlist = r.data
                    }
                    MusicApiResult.DeviceRevoked -> onDeviceRevoked()
                    is MusicApiResult.Error -> Unit
                }
                isLoading = false
            }
            launch {
                if (catalog.movies.isEmpty() && catalog.shows.isEmpty()) {
                    (api.fetchVideoCatalog() as? MusicApiResult.Success)?.let { catalog = it.data }
                }
            }
        }
        isLoading = false
    }

    if (isLoading && items.isEmpty()) {
        LoadingBox()
        return
    }
    if (items.isEmpty()) {
        EmptyPage("Watchlist", "Nothing saved yet", "Press Watchlist on any movie or show and it waits here for later.")
        return
    }

    val moviesById = remember(catalog.movies) { catalog.movies.associateBy { it.id } }
    val showsById = remember(catalog.shows) { catalog.shows.associateBy { it.id } }
    val movieCount = items.count { it.itemType == "movie" }
    val showCount = items.count { it.itemType == "show" }
    val ytCount = items.count { it.itemType == "youtube" }

    val tabs = buildList {
        add("all" to "All ${items.size}")
        if (movieCount > 0) add("movie" to "Movies $movieCount")
        if (showCount > 0) add("show" to "TV $showCount")
        if (ytCount > 0) add("youtube" to "YouTube $ytCount")
    }

    fun titleOf(w: WatchlistItem): String {
        val idInt = w.itemId.toIntOrNull()
        return (if (w.itemType == "movie" && idInt != null) moviesById[idInt]?.title else null)
            ?: (if (w.itemType == "show" && idInt != null) showsById[idInt]?.title else null)
            ?: w.meta?.title
            ?: w.itemId
    }

    fun artOf(w: WatchlistItem): String? =
        api.artwork.resolve(w.meta?.artwork)
            ?: if (w.itemId.startsWith("tmdb:")) null else api.artwork.forItem(w.itemType, w.itemId, preferBackdrop = false)

    // a title you don't own is saved by its tmdb id ("tmdb:603", #2845, a
    // synced plex watchlist brings them): it opens its not-in-library page
    fun tmdbOf(w: WatchlistItem): Int? =
        if (w.itemType == "movie" || w.itemType == "show") w.itemId.removePrefix("tmdb:").takeIf { w.itemId.startsWith("tmdb:") }?.toIntOrNull() else null

    fun subtitleOf(w: WatchlistItem): String =
        if (tmdbOf(w) != null) "Not in your library" else w.itemType.replaceFirstChar { it.uppercase() }

    fun openItem(w: WatchlistItem) {
        val tmdb = tmdbOf(w)
        val idInt = w.itemId.toIntOrNull()
        when {
            tmdb != null -> onNavigate(PlayerDestination.UnownedTitle(w.itemType, tmdb, titleOf(w), w.meta?.artwork))
            w.itemType == "movie" && idInt != null -> onNavigate(PlayerDestination.MovieDetail(idInt))
            w.itemType == "show" && idInt != null -> onNavigate(PlayerDestination.ShowDetail(idInt))
        }
    }

    val filtered = remember(items, kindFilter, sortByTitle, catalog) {
        val base = items.filter { kindFilter == "all" || it.itemType == kindFilter }
        if (sortByTitle) base.sortedBy { titleOf(it).lowercase().removePrefix("the ") } else base
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isTv) Modifier.background(
                    androidx.compose.ui.graphics.Brush.radialGradient(
                        listOf(SoulSyncColors.Accent.copy(alpha = 0.12f), SoulSyncColors.Ink),
                    ),
                ) else Modifier,
            ),
    ) {
        BrowseHeaderAndTabs(
            title = "Watchlist",
            tabs = tabs,
            selected = kindFilter,
            onSelect = { kindFilter = it },
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = if (isTv) 78.dp else 16.dp, end = if (isTv) 32.dp else 16.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = !sortByTitle,
                    onClick = { sortByTitle = false },
                    label = { Text("Recently added") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SoulSyncColors.Accent,
                        selectedLabelColor = if (net.ssync.pairing.ui.LocalIsTv.current) Color.White else SoulSyncColors.OnAccent,
                    ),
    modifier = Modifier.dpadFocusable(androidx.compose.foundation.shape.RoundedCornerShape(999.dp)),
                )
                FilterChip(
                    selected = sortByTitle,
                    onClick = { sortByTitle = true },
                    label = { Text("A to Z") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SoulSyncColors.Accent,
                        selectedLabelColor = if (net.ssync.pairing.ui.LocalIsTv.current) Color.White else SoulSyncColors.OnAccent,
                    ),
    modifier = Modifier.dpadFocusable(androidx.compose.foundation.shape.RoundedCornerShape(999.dp)),
                )
            }
            TvAwareTextButton(onClick = { gridView = !gridView }, modifier = Modifier.dpadFocusable(androidx.compose.foundation.shape.RoundedCornerShape(999.dp)),) {
                Text(if (gridView) "List" else "Grid", color = SoulSyncColors.AccentLight)
            }
        }

        if (gridView) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = if (isTv) 148.dp else 116.dp),
                contentPadding = PaddingValues(start = if (isTv) 78.dp else 16.dp, end = if (isTv) 32.dp else 16.dp, top = 12.dp, bottom = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                gridItems(filtered, key = { "${it.itemType}:${it.itemId}" }) { w ->
                    PosterCard(
                        title = titleOf(w),
                        subtitle = subtitleOf(w),
                        artworkUrl = artOf(w),
                        onClick = { openItem(w) },
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = if (isTv) 78.dp else 16.dp, end = if (isTv) 32.dp else 16.dp, top = 10.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(filtered, key = { "${it.itemType}:${it.itemId}" }) { w ->
                    CompactMediaListRow(
                        title = titleOf(w),
                        subtitle = subtitleOf(w),
                        artworkUrl = artOf(w),
                        onClick = { openItem(w) },
                        trailing = {
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        api.removeFromWatchlist(w.itemType, w.itemId)
                                        items = items.filterNot { it.itemType == w.itemType && it.itemId == w.itemId }
                                    }
                                },
                                modifier = Modifier.dpadFocusable(),
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove", tint = SoulSyncColors.TextSecondary)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun SearchScreen(
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    navigate: (PlayerDestination) -> Unit,
    onDeviceRevoked: () -> Unit,
    initialQuery: String = "",
) {
    // a search is worth keeping when it led somewhere: a result opened, or the
    // query sat still while its results were read. leaving with a half-typed
    // word kept "hl" and "hlos" as recent searches (Dec 6)
    var ledSomewhere by remember { mutableStateOf(false) }
    val onNavigate: (PlayerDestination) -> Unit = { dest ->
        ledSomewhere = true
        navigate(dest)
    }
    val warmHit = HomeWarmCache.baseUrl == api.baseUrl
    // back from a result lands on the same search, not an empty one
    var query by remember(initialQuery) { mutableStateOf(initialQuery.ifBlank { SearchSession.query }) }
    var filter by remember { mutableStateOf(if (initialQuery.isBlank()) SearchSession.filter else "all") }
    LaunchedEffect(query, filter) {
        SearchSession.query = query
        SearchSession.filter = filter
    }
    var catalog by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.catalog else VideoCatalog()) }
    var podcasts by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.podcasts else emptyList()) }
    var books by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.books else emptyList()) }
    var studioCollections by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.studioCollections else emptyList()) }
    var savedChannels by remember(api.baseUrl) { mutableStateOf<List<net.ssync.player.SavedGuideChannel>>(emptyList()) }
    var guideLineup by remember(api.baseUrl) { mutableStateOf<List<net.ssync.player.GuideLineupEntry>>(emptyList()) }
    var musicChannels by remember(api.baseUrl) { mutableStateOf<List<net.ssync.player.MusicChannel>>(emptyList()) }
    var musicPlaylists by remember(api.baseUrl) { mutableStateOf<List<net.ssync.player.MusicPlaylist>>(emptyList()) }
    var videoPlaylists by remember(api.baseUrl) { mutableStateOf<List<net.ssync.player.VideoPlaylistSummary>>(emptyList()) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var recent by remember { mutableStateOf(SearchHistory.read(context)) }
    // a search that got somewhere is kept for next time, like the web player's
    val latestQuery = androidx.compose.runtime.rememberUpdatedState(query)
    var querySettled by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        querySettled = false
        kotlinx.coroutines.delay(2_500L)
        querySettled = true
    }
    val keep = androidx.compose.runtime.rememberUpdatedState(ledSomewhere || querySettled)
    androidx.compose.runtime.DisposableEffect(Unit) {
        // a pasted link isn't a search to keep (and carries tracking like ?si=)
        onDispose { if (keep.value && !MusicLinks.isLinkQuery(latestQuery.value)) SearchHistory.remember(context, latestQuery.value) }
    }

    LaunchedEffect(api) {
        coroutineScope {
            val vDef = async { api.fetchVideoCatalog() }
            val pDef = async { api.fetchPodcastSubs() }
            val bDef = async { api.fetchAudiobooks() }
            val colDef = async { api.fetchCollections() }
            val chDef = async { api.fetchSavedGuideChannels() }
            val linDef = async { api.fetchGuideLineup() }
            val mcDef = async { if (musicIsOn()) api.fetchMusicChannels() else null }
            val mplDef = async { if (musicIsOn()) api.fetchPlaylists() else null }
            val vplDef = async { api.fetchVideoPlaylists() }
            val v = vDef.await()
            if (v is MusicApiResult.DeviceRevoked) {
                onDeviceRevoked()
                return@coroutineScope
            }
            (v as? MusicApiResult.Success)?.let { catalog = it.data }
            (pDef.await() as? MusicApiResult.Success)?.let { podcasts = it.data }
            (bDef.await() as? MusicApiResult.Success)?.let { books = it.data }
            (colDef.await() as? MusicApiResult.Success)?.let { studioCollections = it.data }
            (chDef.await() as? MusicApiResult.Success)?.let { savedChannels = it.data }
            (linDef.await() as? MusicApiResult.Success)?.let { guideLineup = it.data }
            (mcDef.await() as? MusicApiResult.Success)?.let { musicChannels = it.data }
            (mplDef.await() as? MusicApiResult.Success)?.let { musicPlaylists = it.data }
            (vplDef.await() as? MusicApiResult.Success)?.let { videoPlaylists = it.data }
        }
    }

    // the whole guide's channels, built off the main thread: built while the
    // screen drew, a big library held the remote over 5s and android closed
    // the app (Shield ANR, Dec 4). search works at once; channels join when ready
    val liveChannels by androidx.compose.runtime.produceState(
        initialValue = emptyList(),
        catalog, studioCollections, savedChannels, guideLineup, musicChannels, api,
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            buildAllLiveGuideChannels(
                catalog = catalog,
                studioCollections = studioCollections,
                savedChannels = savedChannels,
                lineup = guideLineup,
                musicChannels = musicChannels,
                api = api,
            )
        }
    }
    // search runs off the main thread and only after typing settles: every
    // letter used to filter and rank the whole catalogue on the main thread
    // and fire a music request (the tv lagged a beat per key). results stay
    // up while the next ones load; a stale answer never lands over a newer one
    val sources = SearchSources(catalog, liveChannels, videoPlaylists, musicPlaylists, podcasts, books)
    val latestSources = androidx.compose.runtime.rememberUpdatedState(sources)
    var results by remember { mutableStateOf(SearchResults()) }
    var searching by remember { mutableStateOf(false) }
    val searchScope = rememberCoroutineScope()
    val runner = remember(api) {
        SearchRunner<SearchResults>(
            scope = searchScope,
            search = { typed, emit -> coroutineScope {
                val local = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    LocalSearch.run(typed, latestSources.value)
                }
                val wantsMusic = local.query.length >= 2 && musicIsOn()
                val wantsMissing = local.query.length >= net.ssync.player.UnownedSearch.MIN_QUERY
                emit(local.copy(musicPending = wantsMusic, missingPending = wantsMissing))
                // what the library doesn't have asks tmdb alongside the music read;
                // it lands last, under everything owned
                // a child of this search: a newer one cancels it with the rest
                val missingDef = if (wantsMissing) async {
                    val found = (api.searchUnownedTitles(local.query) as? MusicApiResult.Success)?.data.orEmpty()
                    net.ssync.player.UnownedSearch.notAlreadyFound(
                        found,
                        ownedMovieTmdb = local.movieHits.mapNotNull { it.tmdbId }.toSet(),
                        ownedShowTmdb = local.showHits.mapNotNull { it.tmdbId }.toSet(),
                    )
                } else null
                var sofar = local.copy(missingPending = wantsMissing)
                if (wantsMusic) {
                    // one quick read (artists, albums, songs). the three library page
                    // readers took 8-22s; they're only asked when the server predates it
                    val music = when (val quick = api.quickSearchMusic(local.query)) {
                        is MusicApiResult.Success -> local.copy(
                            artists = quick.data.artists,
                            albums = quick.data.albums,
                            songs = quick.data.songs,
                        )
                        else -> coroutineScope {
                            val arDef = async { api.fetchArtists(search = local.query, limit = 12) }
                            val alDef = async { api.fetchAlbums(search = local.query, limit = 12) }
                            val soDef = async { api.fetchSongs(search = local.query, limit = 20) }
                            local.copy(
                                artists = (arDef.await() as? MusicApiResult.Success)?.data.orEmpty(),
                                albums = (alDef.await() as? MusicApiResult.Success)?.data.orEmpty(),
                                songs = (soDef.await() as? MusicApiResult.Success)?.data.orEmpty(),
                            )
                        }
                    }
                    sofar = music.copy(missingPending = wantsMissing)
                    emit(sofar)
                }
                if (missingDef != null) {
                    emit(sofar.copy(missing = missingDef.await(), missingPending = false))
                }
            } },
            onResult = { results = it },
            onBusy = { searching = it },
        )
    }
    // the first query (back from a result) searches at once; typing waits for a pause
    var firstQuery by remember { mutableStateOf(true) }
    LaunchedEffect(query) {
        when {
            // a pasted link shows its card; searching the words of a url finds nothing useful
            query.isBlank() || MusicLinks.isLinkQuery(query) -> {
                runner.clear()
                results = SearchResults()
            }
            firstQuery -> runner.submit(query)
            else -> runner.type(query)
        }
        firstQuery = false
    }
    // the library arrived (or changed): search again for what's on screen
    LaunchedEffect(sources) {
        if (results.query.isNotEmpty() && query.isNotBlank() && !MusicLinks.isLinkQuery(query)) runner.submit(query)
    }

    val q = results.query
    val channelHits = results.channelHits
    val videoPlaylistHits = results.videoPlaylistHits
    val musicPlaylistHits = results.musicPlaylistHits
    val playlistCount = videoPlaylistHits.size + musicPlaylistHits.size
    val movieHits = results.movieHits
    val showHits = results.showHits
    val ytHits = results.ytHits
    val podcastHits = results.podcastHits
    val bookHits = results.bookHits
    val artists = results.artists
    val albums = results.albums
    val songs = results.songs
    val searchLiked = rememberLikedTracksState(api)
    val searchingMusic = results.musicPending
    val missing = results.missing

    val musicCount = artists.size + albums.size + songs.size
    val totalCount = channelHits.size + playlistCount + movieHits.size + showHits.size + musicCount + ytHits.size + podcastHits.size + bookHits.size + missing.size

    val tabs = buildList {
        add("all" to "All $totalCount")
        if (channelHits.isNotEmpty()) add("channels" to "Live Channels ${channelHits.size}")
        if (playlistCount > 0) add("playlists" to "Playlists $playlistCount")
        if (movieHits.isNotEmpty()) add("movies" to "Movies ${movieHits.size}")
        if (showHits.isNotEmpty()) add("tv" to "TV ${showHits.size}")
        if (musicCount > 0) add("music" to "Music $musicCount")
        if (ytHits.isNotEmpty()) add("youtube" to "YouTube ${ytHits.size}")
        if (podcastHits.isNotEmpty()) add("podcasts" to "Podcasts ${podcastHits.size}")
        if (bookHits.isNotEmpty()) add("audiobooks" to "Audiobooks ${bookHits.size}")
        // what the library doesn't have: always the last tab, like its row is the last row
        if (missing.isNotEmpty()) add("request" to "Request ${missing.size}")
    }

    val bestTop = remember(q, channelHits, videoPlaylistHits, musicPlaylistHits, movieHits, showHits, artists, albums, songs, ytHits, podcastHits, bookHits) {
        if (q.isEmpty()) return@remember null
        // Pick the single strongest match across all categories (exact or prefix match first);
        // each row is already best first, so its first hit is its best
        fun scoreOf(t: String): Int = SearchRank.topScore(t, q)
        val candidates = mutableListOf<SearchTopCandidate>()
        channelHits.firstOrNull()?.let { ch ->
            candidates += SearchTopCandidate(
                kindLabel = "LIVE CHANNEL",
                title = ch.channelName,
                subtitle = "CH ${ch.channelNumber} · On now: ${ch.programTitle}",
                artworkUrl = ch.artworkUrl,
                isPoster = false,
                score = scoreOf(ch.channelName),
                onActivate = { ch.tune(coordinator) },
            )
        }
        videoPlaylistHits.firstOrNull()?.let { vp ->
            candidates += SearchTopCandidate(
                kindLabel = "VIDEO PLAYLIST",
                title = vp.name,
                subtitle = "${vp.itemCount} ${if (vp.itemCount == 1) "video" else "videos"}",
                artworkUrl = api.artwork.resolve(vp.coverArtwork),
                isPoster = false,
                score = scoreOf(vp.name),
                onActivate = { onNavigate(PlayerDestination.VideoPlaylists) },
            )
        }
        musicPlaylistHits.firstOrNull()?.let { mp ->
            val pid = mp.idString.toIntOrNull()
            if (pid != null) {
                candidates += SearchTopCandidate(
                    kindLabel = "MUSIC PLAYLIST",
                    title = mp.name,
                    subtitle = "${mp.trackCount} ${if (mp.trackCount == 1) "track" else "tracks"}",
                    artworkUrl = api.artwork.resolve(mp.imageUrl ?: mp.coverTiles.firstOrNull()),
                    isPoster = false,
                    score = scoreOf(mp.name),
                    onActivate = { onNavigate(PlayerDestination.PlaylistDetail(pid)) },
                )
            }
        }
        movieHits.firstOrNull()?.let { m ->
            candidates += SearchTopCandidate(
                kindLabel = "MOVIE",
                title = m.title,
                subtitle = listOfNotNull(m.year?.toString(), m.contentRating, m.rating?.let { "★ %.1f".format(it) }).joinToString(" · "),
                artworkUrl = api.artwork.moviePoster(m.id),
                isPoster = true,
                score = scoreOf(m.title) + 3,
                onActivate = { onNavigate(PlayerDestination.MovieDetail(m.id)) },
            )
        }
        showHits.firstOrNull()?.let { s ->
            candidates += SearchTopCandidate(
                kindLabel = "TV SHOW",
                title = s.title,
                subtitle = listOfNotNull(s.year?.toString(), "${s.episodeCount} episodes", s.network).joinToString(" · "),
                artworkUrl = api.artwork.showPoster(s.id),
                isPoster = true,
                score = scoreOf(s.title) + 3,
                onActivate = { onNavigate(PlayerDestination.ShowDetail(s.id)) },
            )
        }
        SearchRank.rank(artists, q) { it.name }.firstOrNull()?.let { ar ->
            candidates += SearchTopCandidate(
                kindLabel = "ARTIST",
                title = ar.name,
                subtitle = "${ar.albumCount} albums",
                artworkUrl = api.artwork.resolve(ar.imageUrl ?: ar.remoteImageUrl),
                isPoster = false,
                score = scoreOf(ar.name),
                onActivate = { onNavigate(PlayerDestination.ArtistDetail(ar.id, ar.toSeed(api))) },
            )
        }
        SearchRank.rank(albums, q) { it.title }.firstOrNull()?.let { al ->
            candidates += SearchTopCandidate(
                kindLabel = "ALBUM",
                title = al.title,
                subtitle = listOfNotNull(al.artistName, al.year?.toString()).joinToString(" · "),
                artworkUrl = api.artwork.resolve(al.imageUrl) ?: api.artwork.albumArtwork(al.id),
                isPoster = false,
                score = scoreOf(al.title),
                onActivate = { onNavigate(PlayerDestination.AlbumDetail(al.id, seed = al.toSeed(api))) },
            )
        }
        SearchRank.rank(songs, q) { it.title }.firstOrNull()?.let { song ->
            candidates += SearchTopCandidate(
                kindLabel = "SONG",
                title = song.title,
                subtitle = listOfNotNull(song.artistName, song.albumTitle).joinToString(" · "),
                artworkUrl = api.artwork.albumArtwork(song.albumId),
                isPoster = false,
                score = scoreOf(song.title) - 3,
                onActivate = {
                    coordinator.playAudio(
                        ActivePlayable(
                            itemType = "track",
                            itemId = song.id.toString(),
                            title = song.title,
                            subtitle = song.artistName ?: "Unknown Artist",
                            artworkUrl = api.artwork.albumArtwork(song.albumId),
                            streamUrl = api.streamUrl("track", song.id.toString()),
                            parentId = song.albumId?.toString(),
                        ),
                    )
                },
            )
        }
        candidates.maxByOrNull { it.score }?.takeIf { it.score >= 50 }
    }
    // once the cursor is on the top result it stays put: music lands seconds
    // later, and a card that changed under the cursor played a song instead of
    // the show (Nov 29)
    var lockedTop by remember(q) { mutableStateOf<SearchTopCandidate?>(null) }
    val topResult = lockedTop ?: bestTop

    val isTv = LocalIsTv.current
    val chipsFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = if (isTv) 24.dp else 16.dp, vertical = 10.dp)) {
        SearchField(
            value = query,
            onValueChange = {
                query = it
                filter = "all"
            },
            onSubmit = {
                if (!MusicLinks.isLinkQuery(query)) {
                    recent = SearchHistory.remember(context, query)
                    if (query.isNotBlank()) runner.submit(query)
                }
            },
            autoFocus = !isTv,
            modifier = Modifier.fillMaxWidth(),
            downTo = if (q.isNotEmpty() && tabs.size > 1) chipsFocus else null,
        )

        // searching: a thin line under the field, in space that's always there (no jump)
        Box(modifier = Modifier.fillMaxWidth().height(3.dp).padding(horizontal = 24.dp)) {
            // still, not animated: an animated bar redrew the whole screen every frame while a search ran
            if (searching || results.musicPending || results.missingPending) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(SoulSyncColors.AccentLight.copy(alpha = 0.7f)),
                )
            }
        }
        if (q.isNotEmpty() && tabs.size > 1) {
            Spacer(modifier = Modifier.height(7.dp))
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(tabs, key = { it.first }) { (key, label) ->
                    val on = filter == key
                    ChoicePill(label, on, if (on) Modifier.focusRequester(chipsFocus) else Modifier) { filter = key }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // a pasted link (spotify, apple music, youtube...): what it is, not a text search
        val pastedLink = remember(query) { query.trim().takeIf { MusicLinks.isLinkQuery(it) }?.let { MusicLinks.find(it) } }
        if (pastedLink != null) {
            PastedLinkCard(url = pastedLink, api = api, coordinator = coordinator, onNavigate = onNavigate)
            return@Column
        }

        if (q.isEmpty()) {
            androidx.compose.foundation.layout.Column(
                modifier = Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()),
            ) {
                SearchStart(
                    recent = recent,
                    onPickRecent = { query = it },
                    onClearRecent = {
                        SearchHistory.clear(context)
                        recent = emptyList()
                    },
                    browse = browseTargets(
                        hasVideo = catalog.movies.isNotEmpty() || catalog.shows.isNotEmpty() || catalog.youtube.isNotEmpty(),
                        hasMusic = musicIsOn(),
                        hasPodcasts = podcasts.isNotEmpty(),
                        hasBooks = books.isNotEmpty(),
                    ),
                    onBrowse = onNavigate,
                )
            }
        } else if (totalCount == 0 && !searchingMusic && !results.missingPending) {
            EmptyBox("No matches for \"$query\".")
        } else {
            val posterWidth = if (isTv) 136.dp else 116.dp
            val squareWidth = if (isTv) 140.dp else 122.dp
            val wideWidth = if (isTv) 224.dp else 204.dp

            // the top result can arrive after the rows under it: the list then kept
            // its place on the first row and the new card sat above the screen,
            // out of the remote's reach. back to the top unless you scrolled
            val resultsListState = androidx.compose.foundation.lazy.rememberLazyListState()
            LaunchedEffect(q, topResult != null) {
                if (topResult != null && resultsListState.firstVisibleItemIndex <= 1) {
                    resultsListState.scrollToItem(0)
                }
            }
            // the keyboard hid the small player and half the results: a touch on them puts it away
            val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
            LazyColumn(
                state = resultsListState,
                verticalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(bottom = 32.dp),
                modifier = Modifier.fillMaxSize().pointerInput(isTv) {
                    if (!isTv) awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        keyboard?.hide()
                    }
                },
            ) {
                // 1. Elevated Spotlight Top Result (Apple TV / Spotify hero card with blurred ambient glow)
                if (filter == "all" && topResult != null) {
                    item(key = "top-result") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionHeader("Top Result")
                            val isArtistTop = topResult.kindLabel == "ARTIST"
                            val isSongTop = topResult.kindLabel == "SONG"
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color(0xFF141624))
                                    .border(1.dp, SoulSyncColors.Accent.copy(alpha = 0.32f), RoundedCornerShape(18.dp))
                                    .tvArtFocus(RoundedCornerShape(18.dp))
                                    .onFocusChanged { if (it.isFocused || it.hasFocus) lockedTop = topResult }
                                    .clickable { topResult.onActivate() },
                            ) {
                                // Subtle blurred artwork aura inside the Top Result card (no fallback icon on missing art)
                                if (!topResult.artworkUrl.isNullOrBlank()) {
                                    coil.compose.AsyncImage(
                                        model = coil.request.ImageRequest.Builder(context)
                                            .data(topResult.artworkUrl)
                                            .size(220)
                                            .precision(coil.size.Precision.INEXACT)
                                            .build(),
                                        imageLoader = LocalSoulSyncImageLoader.current,
                                        contentDescription = null,
                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                        modifier = Modifier
                                            .matchParentSize()
                                            .blur(36.dp),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .background(
                                            Brush.horizontalGradient(
                                                0.0f to Color(0xD610121E),
                                                0.55f to Color(0xC2131626),
                                                1.0f to Color(0xE80C0E18),
                                            ),
                                        ),
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    SoulSyncArtwork(
                                        url = topResult.artworkUrl,
                                        contentDescription = topResult.title,
                                        fallbackIcon = if (isArtistTop) Icons.Default.Person else Icons.Default.MusicNote,
                                        modifier = Modifier
                                            .width(if (topResult.isPoster) 62.dp else 74.dp)
                                            .height(if (topResult.isPoster) 92.dp else 74.dp)
                                            .clip(if (isArtistTop) CircleShape else RoundedCornerShape(12.dp)),
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(SoulSyncColors.Accent.copy(alpha = 0.28f))
                                                .padding(horizontal = 9.dp, vertical = 2.5.dp),
                                        ) {
                                            Text(
                                                text = topResult.kindLabel,
                                                color = SoulSyncColors.AccentLight,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                letterSpacing = 0.8.sp,
                                            )
                                        }
                                        Text(
                                            text = topResult.title,
                                            color = Color.White,
                                            fontSize = if (isTv) 21.sp else 18.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (topResult.subtitle.isNotBlank()) {
                                            Text(
                                                text = topResult.subtitle,
                                                color = SoulSyncColors.TextSoft,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            // a tv keeps white for focus: the badge rests in the accent there
                                            .tvFocusFill(CircleShape, Color.White, TvFocusLook.PrimaryRest, Color.White)
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (isSongTop) Icons.Default.PlayArrow else Icons.Default.ChevronRight,
                                            contentDescription = null,
                                            tint = Color.Black,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = if (isSongTop) "Play" else "Open",
                                            color = Color.Black,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 1b. Live Channels — Horizontal Shelf
                if ((filter == "all" || filter == "channels") && channelHits.isNotEmpty()) {
                    item(key = "search-channels") {
                        MediaRail(
                            title = "Live Channels",
                            actionLabel = if (filter == "all" && channelHits.size > 6) "${channelHits.size} found" else null,
                            onAction = if (filter == "all" && channelHits.size > 6) ({ filter = "channels" }) else null,
                        ) {
                            items(channelHits, key = { "ch-${it.channelId}" }) { ch ->
                                WideMediaCard(
                                    title = ch.channelName,
                                    subtitle = "CH ${ch.channelNumber} · ${ch.programTitle}",
                                    artworkUrl = ch.artworkUrl,
                                    width = wideWidth,
                                    onClick = { ch.tune(coordinator) },
                                )
                            }
                        }
                    }
                }

                // 1c. Playlists (Video + Music) — Horizontal Shelf
                if ((filter == "all" || filter == "playlists") && playlistCount > 0) {
                    item(key = "search-playlists") {
                        MediaRail(
                            title = "Playlists",
                            actionLabel = if (filter == "all" && playlistCount > 6) "$playlistCount found" else null,
                            onAction = if (filter == "all" && playlistCount > 6) ({ filter = "playlists" }) else null,
                        ) {
                            items(videoPlaylistHits, key = { "vpl-${it.id}" }) { vp ->
                                WideMediaCard(
                                    title = vp.name,
                                    subtitle = "Video playlist · ${vp.itemCount} ${if (vp.itemCount == 1) "video" else "videos"}",
                                    artworkUrl = api.artwork.resolve(vp.coverArtwork),
                                    width = wideWidth,
                                    onClick = { onNavigate(PlayerDestination.VideoPlaylists) },
                                )
                            }
                            items(musicPlaylistHits, key = { "mpl-${it.idString}" }) { mp ->
                                val pid = mp.idString.toIntOrNull()
                                WideMediaCard(
                                    title = mp.name,
                                    subtitle = "Music playlist · ${mp.trackCount} ${if (mp.trackCount == 1) "track" else "tracks"}",
                                    artworkUrl = api.artwork.resolve(mp.imageUrl ?: mp.coverTiles.firstOrNull()),
                                    // a cover that won't load falls back to the playlist's first album
                                    fallbackArtworkUrl = api.artwork.resolve(mp.coverTiles.firstOrNull()),
                                    width = wideWidth,
                                    onClick = {
                                        if (pid != null) onNavigate(PlayerDestination.PlaylistDetail(pid))
                                        else onNavigate(PlayerDestination.Playlists)
                                    },
                                )
                            }
                        }
                    }
                }

                // 2. Movies — Horizontal Poster Shelf (Netflix / Apple TV style)
                if ((filter == "all" || filter == "movies") && movieHits.isNotEmpty()) {
                    item(key = "search-movies") {
                        MediaRail(
                            title = "Movies",
                            actionLabel = if (filter == "all" && movieHits.size > 6) "${movieHits.size} found" else null,
                            onAction = if (filter == "all" && movieHits.size > 6) ({ filter = "movies" }) else null,
                        ) {
                            items(movieHits, key = { "m-${it.id}" }) { m ->
                                PosterCard(
                                    title = m.title,
                                    subtitle = m.year?.toString(),
                                    artworkUrl = api.artwork.moviePoster(m.id),
                                    badge = m.rating?.let { "★ %.1f".format(it) },
                                    width = posterWidth,
                                    onClick = { onNavigate(PlayerDestination.MovieDetail(m.id)) },
                                )
                            }
                        }
                    }
                }

                // 3. TV Shows — Horizontal Poster Shelf
                if ((filter == "all" || filter == "tv") && showHits.isNotEmpty()) {
                    item(key = "search-shows") {
                        MediaRail(
                            title = "TV Shows",
                            actionLabel = if (filter == "all" && showHits.size > 6) "${showHits.size} found" else null,
                            onAction = if (filter == "all" && showHits.size > 6) ({ filter = "tv" }) else null,
                        ) {
                            items(showHits, key = { "s-${it.id}" }) { s ->
                                PosterCard(
                                    title = s.title,
                                    subtitle = s.network ?: s.year?.toString(),
                                    artworkUrl = api.artwork.showPoster(s.id),
                                    badge = if (s.episodeCount > 0) "${s.episodeCount} eps" else null,
                                    width = posterWidth,
                                    onClick = { onNavigate(PlayerDestination.ShowDetail(s.id)) },
                                )
                            }
                        }
                    }
                }

                // 4. Artists — Circular Plexamp / Spotify Artist Medallions
                if ((filter == "all" || filter == "music") && artists.isNotEmpty()) {
                    item(key = "search-artists") {
                        MediaRail(title = "Artists") {
                            items(artists, key = { "ar-${it.id}" }) { ar ->
                                val circleSize = if (isTv) 108.dp else 94.dp
                                Column(
                                    modifier = Modifier
                                        .width(circleSize + 10.dp)
                                        .dpadCardFocusable(RoundedCornerShape(14.dp))
                                        .clickable { onNavigate(PlayerDestination.ArtistDetail(ar.id, ar.toSeed(api))) }
                                        .padding(vertical = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    SoulSyncArtwork(
                                        url = api.artwork.resolve(ar.imageUrl ?: ar.remoteImageUrl),
                                        contentDescription = ar.name,
                                        fallbackIcon = Icons.Default.Person,
                                        modifier = Modifier
                                            .size(circleSize)
                                            .clip(CircleShape)
                                            .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape),
                                    )
                                    Text(
                                        text = ar.name,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${ar.albumCount} ${if (ar.albumCount == 1) "album" else "albums"}",
                                        color = SoulSyncColors.TextSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Albums — Horizontal Square Album Cover Shelf
                if ((filter == "all" || filter == "music") && albums.isNotEmpty()) {
                    item(key = "search-albums") {
                        MediaRail(title = "Albums") {
                            items(albums, key = { "al-${it.id}" }) { al ->
                                SquareMediaCard(
                                    title = al.title,
                                    subtitle = listOfNotNull(al.artistName, al.year?.toString()).joinToString(" · "),
                                    artworkUrl = api.artwork.resolve(al.imageUrl) ?: api.artwork.albumArtwork(al.id),
                                    fallbackIcon = Icons.Default.MusicNote,
                                    width = squareWidth,
                                    onClick = { onNavigate(PlayerDestination.AlbumDetail(al.id, seed = al.toSeed(api))) },
                                )
                            }
                        }
                    }
                }

                // 6. Songs — Clean Borderless Spotify / Plexamp Track List (zero white borders!)
                if ((filter == "all" || filter == "music") && songs.isNotEmpty()) {
                    item(key = "search-songs-hdr") {
                        SectionHeader("Songs")
                    }
                    itemsIndexed(songs, key = { _, song -> "so-${song.id}" }) { idx, song ->
                        SearchSongRow(
                            song = song,
                            artworkUrl = api.artwork.albumArtwork(song.albumId),
                            showDivider = idx < songs.lastIndex,
                            playable = ActivePlayable(
                                itemType = "track",
                                itemId = song.id.toString(),
                                title = song.title,
                                subtitle = song.artistName ?: "Unknown Artist",
                                artworkUrl = api.artwork.albumArtwork(song.albumId),
                                streamUrl = api.streamUrl("track", song.id.toString()),
                                durationMs = (song.duration ?: 0L).let { d -> if (d in 1L..9_999L) d * 1000L else d },
                                parentId = song.albumId?.toString(),
                            ),
                            likedState = searchLiked,
                            onClick = {
                                val playables = songs.map { s ->
                                    ActivePlayable(
                                        itemType = "track",
                                        itemId = s.id.toString(),
                                        title = s.title,
                                        subtitle = s.artistName ?: "Unknown Artist",
                                        artworkUrl = api.artwork.albumArtwork(s.albumId),
                                        streamUrl = api.streamUrl("track", s.id.toString()),
                                        parentId = s.albumId?.toString(),
                                        durationMs = (s.duration ?: 0L).let { d -> if (d in 1L..9_999L) d * 1000L else d },
                                    )
                                }
                                coordinator.playAudio(playables[idx], playables.drop(idx + 1))
                            },
                        )
                    }
                }

                // 7. YouTube — Horizontal 16:9 Widescreen Video Shelf
                if ((filter == "all" || filter == "youtube") && ytHits.isNotEmpty()) {
                    item(key = "search-youtube") {
                        MediaRail(title = "YouTube") {
                            items(ytHits, key = { "y-${it.id}" }) { y ->
                                WideMediaCard(
                                    title = y.title,
                                    subtitle = y.channelTitle.orEmpty(),
                                    artworkUrl = api.artwork.resolve(y.thumbnailUrl),
                                    progress = y.progress,
                                    width = wideWidth,
                                    onClick = {
                                        // its channel, on this video, like a show result opens the show
                                        val cid = y.channelId
                                        if (!cid.isNullOrBlank()) {
                                            onNavigate(PlayerDestination.YouTubeChannel(cid, y.channelTitle ?: "Channel", y.id))
                                        } else coordinator.playVideo(
                                            ActivePlayable(
                                                itemType = "youtube",
                                                itemId = y.id,
                                                title = y.title,
                                                subtitle = y.channelTitle.orEmpty(),
                                                artworkUrl = api.artwork.resolve(y.thumbnailUrl),
                                                streamUrl = api.streamUrl("youtube", y.id),
                                                isVideo = true,
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                // 8. Podcasts — Horizontal Square Cover Shelf
                if ((filter == "all" || filter == "podcasts") && podcastHits.isNotEmpty()) {
                    item(key = "search-podcasts") {
                        MediaRail(title = "Podcasts") {
                            items(podcastHits, key = { "p-${it.id}" }) { p ->
                                SquareMediaCard(
                                    title = p.title,
                                    subtitle = p.author.orEmpty(),
                                    artworkUrl = api.artwork.resolve(p.artworkUrl),
                                    fallbackIcon = Icons.Default.Podcasts,
                                    width = squareWidth,
                                    onClick = { onNavigate(PlayerDestination.PodcastDetail(p)) },
                                )
                            }
                        }
                    }
                }

                // 9. Audiobooks — Horizontal Square Cover Shelf
                if ((filter == "all" || filter == "audiobooks") && bookHits.isNotEmpty()) {
                    item(key = "search-audiobooks") {
                        MediaRail(title = "Audiobooks") {
                            items(bookHits, key = { "b-${it.asin}" }) { b ->
                                SquareMediaCard(
                                    title = b.title,
                                    subtitle = b.author.orEmpty(),
                                    artworkUrl = api.artwork.resolve(b.coverUrl) ?: api.artwork.audiobookCover(b.asin),
                                    fallbackIcon = Icons.Default.Headphones,
                                    width = squareWidth,
                                    onClick = { onNavigate(PlayerDestination.AudiobookDetail(b)) },
                                )
                            }
                        }
                    }
                }

                // 10. Not in your library: tmdb's movies and shows, always the last row.
                // each opens its own page, with Request where Play would be
                if ((filter == "all" || filter == "request") && missing.isNotEmpty()) {
                    item(key = "search-missing") {
                        MediaRail(
                            title = "Not in your library",
                            actionLabel = if (filter == "all" && missing.size > 6) "${missing.size} to request" else null,
                            onAction = if (filter == "all" && missing.size > 6) ({ filter = "request" }) else null,
                        ) {
                            items(missing, key = { "x-${it.kind}-${it.tmdbId}" }) { t ->
                                SearchMissingCard(t, api, posterWidth, onNavigate)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** a title the library doesn't have: its poster with the request mark, opening its own page */
@Composable
private fun SearchMissingCard(
    t: net.ssync.player.ExtraTitle,
    api: PlayerApiClient,
    width: androidx.compose.ui.unit.Dp,
    onNavigate: (PlayerDestination) -> Unit,
) {
    val kindLabel = if (t.kind == "show") "TV" else "Movie"
    val poster = api.artwork.resolve(t.poster)
    PosterCard(
        title = t.title,
        subtitle = listOfNotNull(kindLabel, t.yearText).joinToString(" · "),
        artworkUrl = poster,
        inLibrary = false,
        width = width,
        onClick = { onNavigate(PlayerDestination.UnownedTitle(t.kind, t.tmdbId, t.title, poster)) },
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SearchSongRow(
    song: net.ssync.player.LibSong,
    artworkUrl: String?,
    showDivider: Boolean,
    playable: ActivePlayable,
    likedState: LikedTracksState,
    onClick: () -> Unit,
) {
    // like and ⋯ on a song found by search (it had neither, on any device), and
    // on a tv the remote reaches them (TvTrackRowFocus)
    val songRef = remember(song.id) {
        net.ssync.player.SongRefPayload(
            title = song.title,
            artist = song.artistName ?: "Unknown Artist",
            album = song.albumTitle,
            durationMs = playable.durationMs.takeIf { it > 0L },
            lib2TrackId = song.id,
        )
    }
    val openContext = LocalMediaContextMenu.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val menu = { openContext(playable.toContextItem(songRef)) }
    val longPress = {
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        menu()
    }
    val tvRow = rememberTvTrackRow()
    val rawDur = song.duration ?: 0L
    val durSec = (if (rawDur > 10_000L) rawDur / 1000L else rawDur).coerceAtLeast(0L)
    val durText = if (durSec > 0L) "%d:%02d".format(durSec / 60L, durSec % 60L) else null
    var rowSelf by remember { mutableStateOf(false) }
    var rowHasFocus by remember { mutableStateOf(false) }
    val paint = trackRowPaint(rowSelf, rowHasFocus, rowFocusable = true)
    androidx.compose.runtime.CompositionLocalProvider(LocalTvTrackRow provides tvRow) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(if (paint == TrackRowPaint.Tint) Color.White.copy(alpha = 0.10f) else Color.Transparent)
                .onFocusChanged { rowSelf = it.isFocused; rowHasFocus = it.hasFocus }
                .tvTrackRow(tvRow, onMenu = menu)
                .tvRowArtFocus(RoundedCornerShape(10.dp))
                .combinedClickable(interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = if (net.ssync.pairing.ui.LocalIsTv.current) null else androidx.compose.foundation.LocalIndication.current, onLongClick = longPress, onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SoulSyncArtwork(
                url = artworkUrl,
                contentDescription = song.title,
                fallbackIcon = Icons.Default.MusicNote,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = song.title,
                    color = Color.White,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = listOfNotNull(song.artistName, song.albumTitle).joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        color = SoulSyncColors.TextSecondary,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!durText.isNullOrBlank()) {
                Text(
                    text = durText,
                    color = SoulSyncColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            TrackRowActionIcons(song = songRef, playable = playable, likedState = likedState)
        }
        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 68.dp, end = 8.dp)
                    .height(0.5.dp)
                    .background(Color.White.copy(alpha = 0.06f)),
            )
        }
    }
    }
}

private data class SearchTopCandidate(
    val kindLabel: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String?,
    val isPoster: Boolean,
    val score: Int,
    val onActivate: () -> Unit,
)
