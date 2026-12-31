package net.ssync.app.player

import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.CatalogMovie
import net.ssync.player.CatalogRecentEpisode
import net.ssync.player.CatalogShow
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient

private enum class VideoBrowseTab(val label: String) {
    FOR_YOU("For you"),
    LIBRARY("Library"),
    COLLECTIONS("Collections"),
    CATEGORIES("Categories"),
}

private fun decadeOf(year: Int?): String? = year?.let { "${(it / 10) * 10}s" }

@Composable
fun MoviesScreen(
    api: PlayerApiClient,
    onMovieClick: (Int) -> Unit,
    onDeviceRevoked: () -> Unit,
    coordinator: PlaybackCoordinator? = null,
    onNavigate: ((PlayerDestination) -> Unit)? = null,
    /** one library's page: only its films. null is Movies itself: every film not in a library with its own page */
    library: net.ssync.player.PlayerLibrary? = null,
) {
    val warmHit = HomeWarmCache.baseUrl == api.baseUrl && HomeWarmCache.catalog.movies.isNotEmpty()
    val cardWatched = rememberCardWatched(api)
    var allMovies by remember(api.baseUrl) {
        mutableStateOf(if (warmHit) HomeWarmCache.catalog.movies else emptyList())
    }
    var studioCollections by remember(api.baseUrl) {
        mutableStateOf(
            if (warmHit) HomeWarmCache.studioCollections.filter { it.mediaType == "movie" }
            else emptyList(),
        )
    }
    var isLoading by remember(api.baseUrl) { mutableStateOf(!warmHit) }
    var tab by rememberKept("tab") { mutableStateOf(VideoBrowseTab.FOR_YOU) }
    val filterPage = library?.let { "movies:lib:${it.id}" } ?: "movies"
    val smartFilters = rememberSmartFilterState(filterPage)
    var selectedGenre by rememberKept("selectedGenre") { mutableStateOf<String?>(null) }
    var selectedDecade by rememberKept("selectedDecade") { mutableStateOf<String?>(null) }
    var selectedCollection by rememberKept("selectedCollection") { mutableStateOf<String?>(null) }
    var selectedStudioIds by rememberKept("selectedStudioIds") { mutableStateOf<Set<Int>?>(null) }
    var gridView by rememberKept("gridView") { mutableStateOf(true) }
    var pendingRequest by remember { mutableStateOf<UnownedTitleTarget?>(null) }

    LaunchedEffect(api) {
        if (HomeWarmCache.isCatalogFresh(api.baseUrl) && HomeWarmCache.studioCollections.isNotEmpty()) {
            isLoading = false
            return@LaunchedEffect
        }
        if (allMovies.isEmpty()) isLoading = true
        coroutineScope {
            val catDef = async { api.fetchVideoCatalog() }
            val colDef = async { api.fetchCollections() }
            when (val res = catDef.await()) {
                is MusicApiResult.Success -> {
                    allMovies = res.data.movies
                    HomeWarmCache.baseUrl = api.baseUrl
                    HomeWarmCache.catalog = res.data
                    HomeWarmCache.catalogFetchedAtMs = System.currentTimeMillis()
                    isLoading = false
                }
                MusicApiResult.DeviceRevoked -> onDeviceRevoked()
                is MusicApiResult.Error -> Unit
            }
            (colDef.await() as? MusicApiResult.Success)?.let {
                HomeWarmCache.studioCollections = it.data
                studioCollections = it.data.filter { c -> c.mediaType == "movie" }
            }
        }
        isLoading = false
    }

    if (isLoading) {
        LoadingBox()
        return
    }
    val ownPages = HomeWarmCache.ownPageLibraries.value
    val movies = remember(allMovies, library, ownPages) {
        val split = ownPages.map { it.id }.toSet()
        if (library != null) allMovies.filter { it.libraryId == library.id }
        else allMovies.filter { it.libraryId == null || it.libraryId !in split }
    }
    if (movies.isEmpty()) {
        EmptyPage(library?.name ?: "Movies", "Nothing here yet", "Movies show up here once SoulSync has them in this library.")
        return
    }

    if (LocalIsTv.current && coordinator != null && onNavigate != null) {
        TvCinemaMoviesHub(
            api = api,
            coordinator = coordinator,
            movies = movies,
            studioCollections = studioCollections,
            onNavigate = onNavigate,
            pageTitle = library?.name ?: "Movies",
        )
        return
    }

    val genres = remember(movies) {
        movies.flatMap { it.genres }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.map { it.key }
    }
    val decades = remember(movies) {
        movies.mapNotNull { decadeOf(it.year) }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.key }.map { it.key to it.value }
    }
    val collections = remember(movies) {
        val byCol = movies.filter { !it.collection.isNullOrBlank() }
            .groupBy { it.collection!! }
            .filter { it.value.size >= 2 }
        if (byCol.isNotEmpty()) {
            byCol.entries.sortedByDescending { it.value.size }
        } else {
            movies.filter { !it.studio.isNullOrBlank() }
                .groupBy { it.studio!! }
                .filter { it.value.size >= 2 }
                .entries.sortedByDescending { it.value.size }
        }
    }

    val filtered = remember(movies, selectedGenre, selectedDecade, selectedCollection, selectedStudioIds, smartFilters.filter) {
        val base = movies.filter { m ->
            (selectedGenre == null || m.genres.any { it.equals(selectedGenre, ignoreCase = true) }) &&
                (selectedDecade == null || decadeOf(m.year) == selectedDecade) &&
                (selectedStudioIds == null || selectedStudioIds!!.contains(m.id)) &&
                (selectedStudioIds != null || selectedCollection == null || m.collection == selectedCollection || m.studio == selectedCollection)
        }
        SmartFilters.apply(base, smartFilters.filter, SmartFilters::movieFacts)
    }
    val filterChoices = remember(movies, genres) {
        SmartFilterChoices(
            genres = genres,
            decades = movies.mapNotNull { SmartFilters.decadeOf(it.year) }.distinct().sortedDescending(),
            contentRatings = SmartFilters.options(movies) { it.contentRating },
            studios = SmartFilters.options(movies) { it.studio },
            studioLabel = "Studio",
            offersWatch = true,
            offersLength = true,
        )
    }

    pendingRequest?.let { target ->
        UnownedTitleRequestSheet(
            target = target,
            api = api,
            onDeviceRevoked = onDeviceRevoked,
            onDismiss = { pendingRequest = null },
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        BrowseHeaderAndTabs(
            title = library?.name ?: "Movies",
            tabs = VideoBrowseTab.entries.map { it to it.label },
            selected = tab,
            onSelect = { next ->
                tab = next
                if (next != VideoBrowseTab.LIBRARY) {
                    selectedCollection = null
                }
            },
        )

        when (tab) {
            VideoBrowseTab.FOR_YOU -> {
                // the rows this page's layout names (the same layout the web player's Movies page draws)
                VideoForYouRows(
                    kind = "movie",
                    page = library?.let { "movies:lib:${it.id}" } ?: "movies",
                    pageName = library?.name ?: "Movies",
                    api = api,
                    movies = movies,
                    shows = emptyList(),
                    recentEpisodes = emptyList(),
                    onOpen = onMovieClick,
                    onSeeAll = { genre, decade ->
                        selectedGenre = genre
                        selectedDecade = decade
                        selectedCollection = null
                        tab = VideoBrowseTab.LIBRARY
                    },
                    onRequest = { extra ->
                        pendingRequest = UnownedTitleTarget(
                            kind = "movie",
                            tmdbId = extra.tmdbId,
                            title = extra.title,
                            year = extra.yearText,
                            posterUrl = api.artwork.resolve(extra.poster),
                        )
                    },
                    makers = collections.map { it.key to it.value.first().id },
                    onPickMaker = { name ->
                        selectedGenre = null
                        selectedDecade = null
                        selectedCollection = name
                        tab = VideoBrowseTab.LIBRARY
                    },
                )
            }

            VideoBrowseTab.LIBRARY -> {
                LibraryFilterBar(
                    countLabel = "${filtered.size} ${if (filtered.size == 1) "film" else "films"}",
                    strip = { SmartFilterBarFor(smartFilters, filtered.size, filterChoices) },
                    genres = genres,
                    selectedGenre = selectedGenre,
                    onGenreChange = { selectedGenre = it },
                    activeChip = selectedCollection ?: selectedDecade,
                    onClearActiveChip = {
                        selectedCollection = null
                        selectedStudioIds = null
                        selectedDecade = null
                    },
                    gridView = gridView,
                    onToggleView = { gridView = !gridView },
                )
                if (filtered.isEmpty()) {
                    EmptyBox("No movies match your filters.")
                } else if (gridView) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = if (LocalIsTv.current) 148.dp else 116.dp),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(filtered, key = { it.id }) { m ->
                            val seen = cardWatched.state("movie", m.id.toString(), m.watched || m.id.toString() in HomeWarmCache.catalog.watched.movies)
                            PosterCard(
                                title = m.title,
                                subtitle = m.year?.toString(),
                                artworkUrl = api.artwork.moviePoster(m.id),
                                badge = m.rating?.let { "%.1f".format(it) },
                                // hold: its menu, Mark watched / unwatched with the rest
                                progress = m.progress.takeUnless { seen || cardWatched.marked("movie", m.id.toString()) },
                                watched = seen,
                                contextItem = cardWatched.menu(
                                    MediaContextItem(
                                        itemType = "movie",
                                        itemId = m.id.toString(),
                                        title = m.title,
                                        subtitle = m.year?.toString().orEmpty(),
                                        artworkUrl = api.artwork.moviePoster(m.id),
                                        streamUrl = api.streamUrl("movie", m.id.toString()),
                                        isVideo = true,
                                        onOpenDetails = { onMovieClick(m.id) },
                                    ),
                                    seen,
                                ),
                                onClick = { onMovieClick(m.id) },
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(filtered, key = { it.id }) { m ->
                            CompactMediaListRow(
                                title = m.title,
                                subtitle = listOfNotNull(
                                    m.year?.toString(),
                                    m.contentRating,
                                    m.rating?.let { "★ %.1f".format(it) },
                                    m.genres.take(2).joinToString(", ").takeIf { it.isNotBlank() },
                                ).joinToString(" · "),
                                artworkUrl = api.artwork.moviePoster(m.id),
                                onClick = { onMovieClick(m.id) },
                            )
                        }
                    }
                }
            }

            VideoBrowseTab.COLLECTIONS -> {
                val movieIds = remember(movies) { movies.map { it.id }.toSet() }
                val visibleStudio = remember(studioCollections, movieIds) {
                    studioCollections.mapNotNull { c ->
                        val mem = c.members.filter { movieIds.contains(it) }
                        if (mem.isEmpty()) null else c to mem
                    }
                }
                if (visibleStudio.isEmpty() && collections.isEmpty()) {
                    EmptyBox("No collections found yet.")
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (visibleStudio.isNotEmpty()) {
                            items(visibleStudio, key = { (c, _) -> "studio-col-${c.id}" }) { (c, mem) ->
                                val posters = buildList {
                                    c.poster?.takeIf { !it.startsWith("/api/video/collections/") }?.let {
                                        api.artwork.resolve(it)?.let { resolved -> add(resolved) }
                                    }
                                    mem.take(4).forEach { id ->
                                        val u = api.artwork.moviePoster(id)
                                        if (u !in this) add(u)
                                    }
                                }.take(4)
                                CollectionRowCard(
                                    name = if (c.pinned) "★ ${c.name}" else c.name,
                                    countLabel = "${mem.size} films · SoulSync Collection",
                                    posterUrls = posters,
                                    onClick = {
                                        selectedCollection = c.name
                                        selectedStudioIds = mem.toSet()
                                        selectedGenre = null
                                        selectedDecade = null
                                        tab = VideoBrowseTab.LIBRARY
                                    },
                                )
                            }
                        }
                        items(collections, key = { "tmdb-col-${it.key}" }) { (name, films) ->
                            CollectionRowCard(
                                name = name,
                                countLabel = "${films.size} films",
                                posterUrls = films.take(4).map { api.artwork.moviePoster(it.id) },
                                onClick = {
                                    selectedCollection = name
                                    selectedStudioIds = null
                                    selectedGenre = null
                                    selectedDecade = null
                                    tab = VideoBrowseTab.LIBRARY
                                },
                            )
                        }
                    }
                }
            }

            VideoBrowseTab.CATEGORIES -> {
                CategoriesTabView(
                    genres = genres.map { g -> g to movies.count { it.genres.contains(g) } },
                    decades = decades,
                    onPickGenre = { g ->
                        selectedGenre = g
                        selectedDecade = null
                        selectedCollection = null
                        tab = VideoBrowseTab.LIBRARY
                    },
                    onPickDecade = { d ->
                        selectedDecade = d
                        selectedGenre = null
                        selectedCollection = null
                        tab = VideoBrowseTab.LIBRARY
                    },
                )
            }
        }
    }
}

@Composable
fun TvScreen(
    api: PlayerApiClient,
    onShowClick: (Int) -> Unit,
    onDeviceRevoked: () -> Unit,
    coordinator: PlaybackCoordinator? = null,
    onNavigate: ((PlayerDestination) -> Unit)? = null,
    /** one library's page: only its shows. null is TV Shows itself: every show not in a library with its own page */
    library: net.ssync.player.PlayerLibrary? = null,
) {
    val warmHit = HomeWarmCache.baseUrl == api.baseUrl && HomeWarmCache.catalog.shows.isNotEmpty()
    var allShows by remember(api.baseUrl) {
        mutableStateOf(if (warmHit) HomeWarmCache.catalog.shows else emptyList())
    }
    var allRecentEpisodes by remember(api.baseUrl) {
        mutableStateOf(if (warmHit) HomeWarmCache.catalog.recentEpisodes else emptyList())
    }
    var tvStudioCollections by remember(api.baseUrl) {
        mutableStateOf(
            if (warmHit) HomeWarmCache.studioCollections.filter { it.mediaType != "movie" }
            else emptyList(),
        )
    }
    var isLoading by remember(api.baseUrl) { mutableStateOf(!warmHit) }
    var tab by rememberKept("tab") { mutableStateOf(VideoBrowseTab.FOR_YOU) }
    val filterPage = library?.let { "shows:lib:${it.id}" } ?: "shows"
    val smartFilters = rememberSmartFilterState(filterPage)
    var selectedGenre by rememberKept("selectedGenre") { mutableStateOf<String?>(null) }
    var selectedDecade by rememberKept("selectedDecade") { mutableStateOf<String?>(null) }
    var selectedNetwork by rememberKept("selectedNetwork") { mutableStateOf<String?>(null) }
    var gridView by rememberKept("gridView") { mutableStateOf(true) }
    var pendingRequest by remember { mutableStateOf<UnownedTitleTarget?>(null) }

    LaunchedEffect(api) {
        if (HomeWarmCache.isCatalogFresh(api.baseUrl) && HomeWarmCache.studioCollections.isNotEmpty()) {
            isLoading = false
            return@LaunchedEffect
        }
        if (allShows.isEmpty()) isLoading = true
        coroutineScope {
            val catDef = async { api.fetchVideoCatalog() }
            val colDef = async { api.fetchCollections() }
            when (val res = catDef.await()) {
                is MusicApiResult.Success -> {
                    allShows = res.data.shows
                    allRecentEpisodes = res.data.recentEpisodes
                    HomeWarmCache.baseUrl = api.baseUrl
                    HomeWarmCache.catalog = res.data
                    HomeWarmCache.catalogFetchedAtMs = System.currentTimeMillis()
                    isLoading = false
                }
                MusicApiResult.DeviceRevoked -> onDeviceRevoked()
                is MusicApiResult.Error -> Unit
            }
            (colDef.await() as? MusicApiResult.Success)?.let {
                HomeWarmCache.studioCollections = it.data
                tvStudioCollections = it.data.filter { c -> c.mediaType != "movie" }
            }
        }
        isLoading = false
    }

    if (isLoading) {
        LoadingBox()
        return
    }
    val ownPages = HomeWarmCache.ownPageLibraries.value
    val shows = remember(allShows, library, ownPages) {
        val split = ownPages.map { it.id }.toSet()
        if (library != null) allShows.filter { it.libraryId == library.id }
        else allShows.filter { it.libraryId == null || it.libraryId !in split }
    }
    val recentEpisodes = remember(allRecentEpisodes, shows) {
        val mine = shows.map { it.id }.toSet()
        allRecentEpisodes.filter { it.showId in mine }
    }
    if (shows.isEmpty()) {
        EmptyPage(library?.name ?: "TV Shows", "Nothing here yet", "Shows appear here once SoulSync has them in this library.")
        return
    }

    if (LocalIsTv.current && coordinator != null && onNavigate != null) {
        TvCinemaTvHub(
            api = api,
            coordinator = coordinator,
            shows = shows,
            recentEpisodes = recentEpisodes,
            studioCollections = tvStudioCollections,
            onNavigate = onNavigate,
            pageTitle = library?.name ?: "TV Shows",
        )
        return
    }

    val genres = remember(shows) {
        shows.flatMap { it.genres }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.map { it.key }
    }
    val decades = remember(shows) {
        shows.mapNotNull { decadeOf(it.year) }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.key }.map { it.key to it.value }
    }
    val networks = remember(shows) {
        shows.filter { !it.network.isNullOrBlank() }
            .groupBy { it.network!! }
            .entries.sortedByDescending { it.value.size }
    }

    val filtered = remember(shows, selectedGenre, selectedDecade, selectedNetwork, smartFilters.filter) {
        val base = shows.filter { s ->
            (selectedGenre == null || s.genres.any { it.equals(selectedGenre, ignoreCase = true) }) &&
                (selectedDecade == null || decadeOf(s.year) == selectedDecade) &&
                (selectedNetwork == null || s.network == selectedNetwork)
        }
        SmartFilters.apply(base, smartFilters.filter, SmartFilters::showFacts)
    }
    val filterChoices = remember(shows, genres) {
        SmartFilterChoices(
            genres = genres,
            decades = shows.mapNotNull { SmartFilters.decadeOf(it.year) }.distinct().sortedDescending(),
            contentRatings = SmartFilters.options(shows) { it.contentRating },
            studios = SmartFilters.options(shows) { it.network },
            studioLabel = "Network",
            offersWatch = false,
            offersLength = false,
        )
    }

    pendingRequest?.let { target ->
        UnownedTitleRequestSheet(
            target = target,
            api = api,
            onDeviceRevoked = onDeviceRevoked,
            onDismiss = { pendingRequest = null },
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        BrowseHeaderAndTabs(
            title = library?.name ?: "TV Shows",
            tabs = VideoBrowseTab.entries.map { it to it.label },
            selected = tab,
            onSelect = { next ->
                tab = next
                if (next != VideoBrowseTab.LIBRARY) {
                    selectedNetwork = null
                }
            },
        )

        when (tab) {
            VideoBrowseTab.FOR_YOU -> {
                // the rows this page's layout names (the same layout the web player's TV page draws)
                VideoForYouRows(
                    kind = "show",
                    page = library?.let { "tv:lib:${it.id}" } ?: "tv",
                    pageName = library?.name ?: "TV Shows",
                    api = api,
                    movies = emptyList(),
                    shows = shows,
                    recentEpisodes = recentEpisodes,
                    onOpen = onShowClick,
                    onSeeAll = { genre, decade ->
                        selectedGenre = genre
                        selectedDecade = decade
                        selectedNetwork = null
                        tab = VideoBrowseTab.LIBRARY
                    },
                    onRequest = { extra ->
                        pendingRequest = UnownedTitleTarget(
                            kind = "show",
                            tmdbId = extra.tmdbId,
                            title = extra.title,
                            year = extra.yearText,
                            posterUrl = api.artwork.resolve(extra.poster),
                        )
                    },
                    makers = networks.filter { it.value.size >= 2 }.map { it.key to it.value.first().id },
                    onPickMaker = { name ->
                        selectedGenre = null
                        selectedDecade = null
                        selectedNetwork = name
                        tab = VideoBrowseTab.LIBRARY
                    },
                )
            }

            VideoBrowseTab.LIBRARY -> {
                LibraryFilterBar(
                    countLabel = "${filtered.size} ${if (filtered.size == 1) "show" else "shows"}",
                    strip = { SmartFilterBarFor(smartFilters, filtered.size, filterChoices) },
                    genres = genres,
                    selectedGenre = selectedGenre,
                    onGenreChange = { selectedGenre = it },
                    activeChip = selectedNetwork ?: selectedDecade,
                    onClearActiveChip = {
                        selectedNetwork = null
                        selectedDecade = null
                    },
                    gridView = gridView,
                    onToggleView = { gridView = !gridView },
                )
                if (filtered.isEmpty()) {
                    EmptyBox("No TV shows match your filters.")
                } else if (gridView) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = if (LocalIsTv.current) 148.dp else 116.dp),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(filtered, key = { it.id }) { s ->
                            PosterCard(
                                title = s.title,
                                subtitle = "${s.episodeCount} episodes",
                                artworkUrl = api.artwork.showPoster(s.id),
                                badge = s.rating?.let { "%.1f".format(it) },
                                onClick = { onShowClick(s.id) },
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(filtered, key = { it.id }) { s ->
                            CompactMediaListRow(
                                title = s.title,
                                subtitle = listOfNotNull(
                                    s.year?.toString(),
                                    s.network,
                                    "${s.episodeCount} eps",
                                    s.rating?.let { "★ %.1f".format(it) },
                                ).joinToString(" · "),
                                artworkUrl = api.artwork.showPoster(s.id),
                                onClick = { onShowClick(s.id) },
                            )
                        }
                    }
                }
            }

            VideoBrowseTab.COLLECTIONS -> {
                if (networks.isEmpty()) {
                    EmptyBox("No network collections available yet.")
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(networks, key = { it.key }) { (net, list) ->
                            CollectionRowCard(
                                name = net,
                                countLabel = "${list.size} ${if (list.size == 1) "show" else "shows"}",
                                posterUrls = list.take(4).map { api.artwork.showPoster(it.id) },
                                onClick = {
                                    selectedNetwork = net
                                    selectedGenre = null
                                    selectedDecade = null
                                    tab = VideoBrowseTab.LIBRARY
                                },
                            )
                        }
                    }
                }
            }

            VideoBrowseTab.CATEGORIES -> {
                CategoriesTabView(
                    genres = genres.map { g -> g to shows.count { it.genres.contains(g) } },
                    decades = decades,
                    onPickGenre = { g ->
                        selectedGenre = g
                        selectedDecade = null
                        selectedNetwork = null
                        tab = VideoBrowseTab.LIBRARY
                    },
                    onPickDecade = { d ->
                        selectedDecade = d
                        selectedGenre = null
                        selectedNetwork = null
                        tab = VideoBrowseTab.LIBRARY
                    },
                )
            }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun <T> BrowseHeaderAndTabs(
    title: String,
    tabs: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    /** tv: Down from the tabs lands here (a page's first action) instead of the nearest card */
    downTo: FocusRequester? = null,
) {
    val isTv = LocalIsTv.current
    if (isTv) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // the music player in the corner lay over the last tab
                // the small player is taller than the tabs: the page starts under it too, not behind it
                .padding(
                    start = 78.dp, end = if (TvMiniPlayerState.shown) TvMiniReserve else 32.dp,
                    top = 18.dp, bottom = if (TvMiniPlayerState.shown) 22.dp else 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.4).sp,
            )
            Spacer(modifier = Modifier.width(4.dp))
            // coming up from the page lands on the tab you're on, not the nearest one
            val selectedTab = remember { FocusRequester() }
            var selectedTabShown by remember { mutableStateOf(false) }
            var onTabs by remember { mutableStateOf(false) }
            var last by remember { mutableStateOf(selected) }
            LaunchedEffect(selected) {
                if (last == selected) return@LaunchedEffect
                last = selected
                // a rail's "All" opened this tab and went away with its page: the remote is on the new tab
                if (!onTabs) runCatching { selectedTab.requestFocus() }
            }
            val row = rememberLazyListState()
            LaunchedEffect(TvMiniPlayerState.shown) {
                // music starts and the row gets shorter: the tab you're on stays in it
                val at = tabs.indexOfFirst { it.first == selected }
                withFrameNanos { }
                val seen = row.layoutInfo.visibleItemsInfo.firstOrNull { it.index == at }
                if (at >= 0 && (seen == null || seen.offset + seen.size > row.layoutInfo.viewportEndOffset)) row.scrollToItem(at)
            }
            LazyRow(
                state = row,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    // beside the small player not all of them fit: "Pla" cut off clean looked broken
                    .fadesWhileMore { row.canScrollForward }
                    .onFocusChanged { onTabs = it.hasFocus }
                    .focusProperties { enter = { if (selectedTabShown) selectedTab else FocusRequester.Default } }
                    .focusGroup()
                    .onPreviewKeyEvent { e ->
                        if (downTo != null && e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown) {
                            runCatching { downTo.requestFocus() }.isSuccess
                        } else {
                            false
                        }
                    },
            ) {
                items(tabs, key = { it.second }) { (value, label) ->
                    if (value == selected) {
                        // scrolled out of the row, its requester isn't attached: fall back to plain search
                        DisposableEffect(Unit) {
                            selectedTabShown = true
                            onDispose { selectedTabShown = false }
                        }
                    }
                    TvCinemaPillTab(
                        label = label,
                        selected = value == selected,
                        onClick = { onSelect(value) },
                        modifier = if (value == selected) Modifier.focusRequester(selectedTab) else Modifier,
                    )
                }
            }
        }
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        // more tabs than fit run off the edge of the screen, not off a line before it
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(tabs, key = { it.second }) { (value, label) ->
                val on = value == selected
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.05f))
                        .border(
                            1.dp,
                            if (on) SoulSyncColors.Accent.copy(alpha = 0.6f) else SoulSyncColors.Line,
                            RoundedCornerShape(999.dp),
                        )
                        .dpadFocusable(RoundedCornerShape(999.dp))
                        .clickable { onSelect(value) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = label,
                        color = if (on) Color.White else SoulSyncColors.TextSoft,
                        fontSize = 13.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryFilterBar(
    countLabel: String,
    /** filters and sort: the smart filter strip */
    strip: @Composable () -> Unit,
    genres: List<String>,
    selectedGenre: String?,
    onGenreChange: (String?) -> Unit,
    activeChip: String?,
    onClearActiveChip: () -> Unit,
    gridView: Boolean,
    onToggleView: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = countLabel, color = SoulSyncColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                if (activeChip != null) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(SoulSyncColors.Accent.copy(alpha = 0.18f))
                            .border(1.dp, SoulSyncColors.Accent.copy(alpha = 0.5f), CircleShape)
                            .dpadFocusable(CircleShape).clickable(onClick = onClearActiveChip)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(text = activeChip, color = SoulSyncColors.AccentLight, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = SoulSyncColors.AccentLight, modifier = Modifier.size(13.dp))
                    }
                }
            }
            IconButton(
                onClick = onToggleView,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.06f))
                    .dpadFocusable(CircleShape),
            ) {
                Icon(
                    imageVector = if (gridView) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                    contentDescription = "Toggle grid/list",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        strip()
        if (genres.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item(key = "all-genres") {
                    GenrePill(label = "All genres", selected = selectedGenre == null) { onGenreChange(null) }
                }
                items(genres, key = { it }) { g ->
                    GenrePill(label = g, selected = selectedGenre == g) {
                        onGenreChange(if (selectedGenre == g) null else g)
                    }
                }
            }
        }
    }
}

@Composable
private fun GenrePill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) SoulSyncColors.Accent.copy(alpha = 0.2f) else Color.Transparent)
            .border(1.dp, if (selected) SoulSyncColors.Accent.copy(alpha = 0.55f) else SoulSyncColors.Line, CircleShape)
            .dpadFocusable(CircleShape).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            color = if (selected) SoulSyncColors.AccentLight else SoulSyncColors.TextSoft,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
internal fun CompactMediaListRow(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .tvArtFocus(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .width(52.dp)
                .height(74.dp)
                .clip(RoundedCornerShape(8.dp)),
        ) {
            SoulSyncArtwork(url = artworkUrl, contentDescription = title, modifier = Modifier.fillMaxSize())
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = SoulSyncColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun CollectionRowCard(
    name: String,
    countLabel: String,
    posterUrls: List<String>,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.055f), Color.White.copy(alpha = 0.02f)),
                ),
            )
            .border(1.dp, SoulSyncColors.Line, RoundedCornerShape(14.dp))
            .tvArtFocus(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(text = countLabel, color = SoulSyncColors.AccentLight, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            posterUrls.forEach { url ->
                Box(
                    modifier = Modifier
                        .width(64.dp)
                        .height(94.dp)
                        .clip(RoundedCornerShape(8.dp)),
                ) {
                    SoulSyncArtwork(url = url, contentDescription = name, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
private fun CategoriesTabView(
    genres: List<Pair<String, Int>>,
    decades: List<Pair<String, Int>>,
    onPickGenre: (String) -> Unit,
    onPickDecade: (String) -> Unit,
) {
    val isTv = LocalIsTv.current
    val cols = if (isTv) 5 else 2
    LazyColumn(
        contentPadding = PaddingValues(if (isTv) 24.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 14.dp else 16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (genres.isNotEmpty()) {
            item {
                Text("Genres", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            items(genres.chunked(cols)) { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { (g, count) ->
                        CategoryTile(
                            title = g,
                            subtitle = "$count titles",
                            modifier = Modifier.weight(1f),
                            onClick = { onPickGenre(g) },
                        )
                    }
                    repeat(cols - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                }
            }
        }
        if (decades.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(6.dp))
                Text("Decades", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            items(decades.chunked(cols)) { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { (d, count) ->
                        CategoryTile(
                            title = d,
                            subtitle = "$count titles",
                            modifier = Modifier.weight(1f),
                            onClick = { onPickDecade(d) },
                        )
                    }
                    repeat(cols - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun CategoryTile(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.linearGradient(
                    listOf(SoulSyncColors.Accent.copy(alpha = 0.14f), Color.White.copy(alpha = 0.03f)),
                ),
            )
            .border(1.dp, SoulSyncColors.Line, RoundedCornerShape(12.dp))
            .dpadFocusable(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
    ) {
        Text(text = title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(modifier = Modifier.height(2.dp))
        Text(text = subtitle, color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
    }
}

@Composable
fun CollectionDetailScreen(
    collection: net.ssync.player.StudioCollection,
    api: PlayerApiClient,
    onNavigate: (PlayerDestination) -> Unit,
    onDeviceRevoked: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val warmHit = HomeWarmCache.hasLoadedOnce && HomeWarmCache.baseUrl == api.baseUrl
    var catalog by remember(api.baseUrl) {
        mutableStateOf(if (warmHit) HomeWarmCache.catalog else net.ssync.player.VideoCatalog())
    }
    var isLoading by remember(api.baseUrl) { mutableStateOf(!warmHit) }

    LaunchedEffect(api, collection.id) {
        if (!warmHit || (catalog.movies.isEmpty() && catalog.shows.isEmpty())) {
            isLoading = true
            when (val r = api.fetchVideoCatalog()) {
                is MusicApiResult.Success -> {
                    catalog = r.data
                    HomeWarmCache.catalog = r.data
                }
                MusicApiResult.DeviceRevoked -> onDeviceRevoked()
                is MusicApiResult.Error -> Unit
            }
            isLoading = false
        }
    }

    val isMovieCol = collection.mediaType == "movie"
    val memberMovies = remember(catalog.movies, collection.members, isMovieCol) {
        if (!isMovieCol) emptyList() else {
            val byId = catalog.movies.associateBy { it.id }
            collection.members.mapNotNull { byId[it] }
        }
    }
    val memberShows = remember(catalog.shows, collection.members, isMovieCol) {
        if (isMovieCol) emptyList() else {
            val byId = catalog.shows.associateBy { it.id }
            collection.members.mapNotNull { byId[it] }
        }
    }
    val totalCount = if (isMovieCol) memberMovies.size else memberShows.size

    if (isLoading && totalCount == 0) {
        LoadingBox()
        return
    }

    // a tv's page starts at the screen's own edge, under the side menu
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = if (isTv) TvPageEdge else 16.dp, end = if (isTv) 40.dp else 16.dp),
    ) {
        Spacer(modifier = Modifier.height(if (isTv) 28.dp else 12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = collection.name,
                color = Color.White,
                fontSize = if (isTv) 26.sp else 22.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(SoulSyncColors.Accent.copy(alpha = 0.22f))
                    .border(1.dp, SoulSyncColors.AccentLight.copy(alpha = 0.45f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "$totalCount ${if (isMovieCol) (if (totalCount == 1) "film" else "films") else (if (totalCount == 1) "show" else "shows")}",
                    color = SoulSyncColors.AccentLight,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (!collection.summary.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = collection.summary!!,
                color = SoulSyncColors.TextSecondary,
                fontSize = 13.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.height(14.dp))

        if (totalCount == 0) {
            EmptyBox("No matching titles found in this collection.")
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = if (isTv) 136.dp else 108.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp), // the ring round the top row
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (isMovieCol) {
                    items(memberMovies, key = { it.id }) { m ->
                        PosterCard(
                            title = m.title,
                            subtitle = listOfNotNull(m.year?.toString(), m.rating?.let { "★ ${"%.1f".format(it)}" }).joinToString(" · ").ifBlank { null },
                            artworkUrl = api.artwork.moviePoster(m.id),
                            width = if (isTv) 136.dp else 108.dp,
                            onClick = { onNavigate(PlayerDestination.MovieDetail(m.id)) },
                        )
                    }
                } else {
                    items(memberShows, key = { it.id }) { s ->
                        PosterCard(
                            title = s.title,
                            subtitle = listOfNotNull(s.year?.toString(), s.rating?.let { "★ ${"%.1f".format(it)}" }).joinToString(" · ").ifBlank { null },
                            artworkUrl = api.artwork.showPoster(s.id),
                            width = if (isTv) 136.dp else 108.dp,
                            onClick = { onNavigate(PlayerDestination.ShowDetail(s.id)) },
                        )
                    }
                }
            }
        }
    }
}
