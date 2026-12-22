package net.ssync.app.player

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadCardFocusable
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.HomeLayout
import net.ssync.player.HomeLibraries
import net.ssync.player.HomeVideo
import net.ssync.player.HomeVideosApiClient
import net.ssync.player.LibraryRow
import net.ssync.player.TitleCopies
import net.ssync.player.HomeLayoutResponse
import net.ssync.player.LayoutCatalog
import net.ssync.player.PHONE_LAYOUT_DEVICE
import net.ssync.player.LibAlbum
import net.ssync.player.MusicApiResult
import net.ssync.player.OwnedBook
import net.ssync.player.PlayerApiClient
import net.ssync.player.PodcastSub
import net.ssync.player.ProgressRow
import net.ssync.player.VideoCatalog
import net.ssync.player.WatchlistItem

private data class BillboardSlide(
    val kind: String, // "movie" | "show"
    val id: Int,
    val tmdbId: Int?,
    val title: String,
    val eyebrow: String,
    val subtitle: String,
    val backdropUrl: String,
    val posterUrl: String,
    val addedAt: String,
    val previewStreamUrl: String? = null,
)

internal object HomeWarmCache {
    var baseUrl: String? = null
    var continueItems: List<ProgressRow> = emptyList()
    /** the libraries with a page of their own, observable: the sidebar lists them and the browse pages split by them */
    val ownPageLibraries = mutableStateOf<List<net.ssync.player.PlayerLibrary>>(emptyList())
    var catalog: VideoCatalog = VideoCatalog()
        set(value) {
            field = value
            val pages = value.libraries.filter { it.hasOwnPage }
            if (pages != ownPageLibraries.value) ownPageLibraries.value = pages
        }
    var catalogFetchedAtMs: Long = 0L
    var secondaryFetchedAtMs: Long = 0L
    var tvShelves: List<TvSpotlightShelf> = emptyList()
    var watchlist: List<WatchlistItem> = emptyList()
    var studioCollections: List<net.ssync.player.StudioCollection> = emptyList()
    var discoverPlaylists: List<net.ssync.player.DiscoverPlaylistSummary> = emptyList()
    var albums: List<LibAlbum> = emptyList()
    var podcasts: List<PodcastSub> = emptyList()
    var books: List<OwnedBook> = emptyList()
    var homeLayout: HomeLayout = HomeLayout()
    /** home's On this day clips */
    var memories: List<HomeVideo> = emptyList()
    var layoutShared: Boolean = true
    var liveGuideHighlights: List<HomeLiveHighlight> = emptyList()
    /** home's Favorite channels row (FavoriteChannelsRow.kt) */
    var favoriteChannels: List<HomeLiveHighlight> = emptyList()
    var hasLoadedOnce: Boolean = false
    val movieDetails: MutableMap<Int, net.ssync.player.MovieDetail> = java.util.Collections.synchronizedMap(LinkedHashMap(32, 0.75f, true))
    val showDetails: MutableMap<Int, net.ssync.player.ShowDetail> = java.util.Collections.synchronizedMap(LinkedHashMap(32, 0.75f, true))
    val artistDetails: MutableMap<Int, net.ssync.player.LibArtistDetail> = java.util.Collections.synchronizedMap(LinkedHashMap(32, 0.75f, true))
    val albumDetails: MutableMap<Int, net.ssync.player.LibAlbumDetail> = java.util.Collections.synchronizedMap(LinkedHashMap(32, 0.75f, true))
    val titleExtras: MutableMap<String, net.ssync.player.TitleExtras> = java.util.Collections.synchronizedMap(LinkedHashMap(48, 0.75f, true))
    val resolvedLogos: MutableMap<String, String> = java.util.Collections.synchronizedMap(HashMap())
    var musicArtists: List<net.ssync.player.LibArtist> = emptyList()
    var musicSongs: List<net.ssync.player.LibSong> = emptyList()
    var musicPlaylists: List<net.ssync.player.MusicPlaylist> = emptyList()
    var musicStations: List<net.ssync.player.MusicChannel> = emptyList()
    var musicStats30d: net.ssync.player.ListeningStatsSnapshot = net.ssync.player.ListeningStatsSnapshot()
    var musicStatsAll: net.ssync.player.ListeningStatsSnapshot = net.ssync.player.ListeningStatsSnapshot()
    var musicRecentTracks: List<net.ssync.player.StatsRecentTrack> = emptyList()
    var musicMoreByArtistRails: List<Pair<String, List<net.ssync.player.LibAlbum>>> = emptyList()
    var musicSimilarAlbums: Pair<String, List<net.ssync.player.LibAlbum>>? = null
    var musicGenreRails: List<Pair<String, List<net.ssync.player.LibAlbum>>> = emptyList()
    var ytChannels: List<net.ssync.player.YtChannel> = emptyList()
    var ytDownloads: List<net.ssync.player.YtVideo> = emptyList()
    var ytLatest: List<net.ssync.player.YtVideo> = emptyList()

    /** the device switched profile or place: everything here was the last one's
     * (continue watching, watchlist, layout, even which titles it may see). all of
     * it, by name: what was left out turned up on the next one's home (your
     * playlists at a friend's). WarmCacheForgetTest holds this to the fields */
    fun forgetProfile() {
        TvFocusMemory.forget()
        baseUrl = null
        continueItems = emptyList()
        catalog = VideoCatalog()
        catalogFetchedAtMs = 0L
        secondaryFetchedAtMs = 0L
        tvShelves = emptyList()
        watchlist = emptyList()
        studioCollections = emptyList()
        discoverPlaylists = emptyList()
        albums = emptyList()
        podcasts = emptyList()
        books = emptyList()
        liveGuideHighlights = emptyList()
        favoriteChannels = emptyList()
        layoutShared = true
        homeLayout = HomeLayout()
        memories = emptyList()
        hasLoadedOnce = false
        artistDetails.clear()
        albumDetails.clear()
        musicArtists = emptyList()
        musicSongs = emptyList()
        musicMoreByArtistRails = emptyList()
        musicSimilarAlbums = null
        musicGenreRails = emptyList()
        ytChannels = emptyList()
        ytDownloads = emptyList()
        ytLatest = emptyList()
        movieDetails.clear()
        showDetails.clear()
        titleExtras.clear()
        musicPlaylists = emptyList()
        musicStations = emptyList()
        musicStats30d = net.ssync.player.ListeningStatsSnapshot()
        musicStatsAll = net.ssync.player.ListeningStatsSnapshot()
        musicRecentTracks = emptyList()
    }

    // an empty catalog counts when video is off for the server (soulsync #2783)
    fun isCatalogFresh(url: String, maxAgeMs: Long = 90_000L): Boolean =
        net.ssync.player.ServerSides.catalogFresh(
            sameServer = baseUrl == url,
            hasTitles = catalog.movies.isNotEmpty() || catalog.shows.isNotEmpty(),
            videoOff = ServerSidesHub.isOff(net.ssync.player.ServerSides.VIDEO),
            ageMs = System.currentTimeMillis() - catalogFetchedAtMs,
            maxAgeMs = maxAgeMs,
        )
}

@kotlin.OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)
@Composable
fun HomeScreen(
    api: PlayerApiClient,
    pinnedHttpClient: OkHttpClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    onDeviceRevoked: () -> Unit,
    onScrolledChanged: (Boolean) -> Unit = {},
    onHasHeroChanged: (Boolean) -> Unit = {},
    openEditorInitially: Boolean = false,
    onEditorConsumed: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    // youtube marked watched from a card's long press: the card follows before home reloads
    val ytWatchedNow = remember(api.baseUrl) { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    val appCacheDir = LocalContext.current.applicationContext.cacheDir
    val layoutContext = LocalContext.current.applicationContext
    val layoutIsTv = LocalIsTv.current
    val layoutDevice = remember { PlayerDevicePrefs.layoutDeviceId(layoutContext, layoutIsTv) }
    var layoutCatalog by remember(api.baseUrl) { mutableStateOf(LayoutCatalog()) }
    var moreLikeRails by remember(api.baseUrl) { mutableStateOf<List<net.ssync.player.ExtraRail>>(emptyList()) }

    /**
     * this screen's Home rows. the first time an install asks, a layout saved
     * under the id every Android device used to share is moved to this
     * device's own id, so nobody's arrangement is lost by the id changing.
     */
    suspend fun layoutForThisScreen(): MusicApiResult<HomeLayoutResponse> {
        val mine = api.fetchHomeLayout(device = layoutDevice)
        if (mine is MusicApiResult.Success && mine.data.scope != "device" &&
            PlayerDevicePrefs.takeLegacyLayoutCheck(layoutContext)
        ) {
            val old = api.fetchHomeLayout(device = PHONE_LAYOUT_DEVICE)
            if (old is MusicApiResult.Success && old.data.scope == "device") {
                api.saveHomeLayout(layout = old.data.layout, device = layoutDevice, shared = false)
                return old
            }
        }
        return mine
    }
    // at a friend's: only the rows made of what they share
    val visiting = LocalVisiting.current
    val warmHit = HomeWarmCache.hasLoadedOnce && HomeWarmCache.baseUrl == api.baseUrl
    var isLoading by remember(api.baseUrl) { mutableStateOf(!warmHit) }
    var isRefreshing by remember { mutableStateOf(false) }
    var continueItems by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.continueItems else emptyList()) }
    // a watched / unwatched mark made anywhere (a title page, a card's menu): continue and the checks catch up at once
    val watchedNow = remember(api.baseUrl) { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    FollowWatchedMarks { m ->
        continueItems = continueItems.filterNot { m.covers(it.itemType, it.itemId, it.meta?.parentId) }
        m.ids.forEach {
            watchedNow["${m.itemType}:$it"] = m.watched
            if (m.itemType == "youtube") ytWatchedNow[it] = m.watched
        }
    }
    var catalog by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.catalog else VideoCatalog()) }
    var watchlist by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.watchlist else emptyList()) }
    var studioCollections by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.studioCollections else emptyList()) }
    var discoverPlaylists by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.discoverPlaylists else emptyList()) }
    var albums by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.albums else emptyList()) }
    var podcasts by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.podcasts else emptyList()) }
    var books by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.books else emptyList()) }
    var logos by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var homeLayout by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.homeLayout else HomeLayout()) }
    var layoutShared by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.layoutShared else true) }
    var showEditor by remember { mutableStateOf(openEditorInitially) }

    LaunchedEffect(openEditorInitially) {
        if (openEditorInitially) {
            showEditor = true
            onEditorConsumed()
        }
    }

    var billboardIndex by remember { mutableIntStateOf(0) }

    suspend fun loadHomeData(forceRefresh: Boolean, revalidate: Boolean = false) {
        HomeWarmCache.baseUrl = api.baseUrl
        // Fast path when returning to Home within 2 minutes: only refresh lightweight Continue Watching
        // so navigation back to Home is instant and never triggers a 10-request recomposition storm.
        val catalogFresh = !forceRefresh && !revalidate && HomeWarmCache.isCatalogFresh(api.baseUrl, maxAgeMs = 120_000L)
        if (catalogFresh) {
            when (val c = api.fetchContinue(friends = true)) {
                is MusicApiResult.Success -> {
                    continueItems = c.data
                    HomeWarmCache.continueItems = c.data
                    ContinueWatchingWidget.refresh(layoutContext)
                }
                MusicApiResult.DeviceRevoked -> onDeviceRevoked()
                is MusicApiResult.Error -> Unit
            }
            isLoading = false
            return
        }
        coroutineScope {
            // 1. Prioritize above-the-fold primary endpoints so Billboard + Continue Watching paint ASAP
            //    without contending with 6 below-the-fold secondary requests on cold start.
            val cDef = async { api.fetchContinue(friends = true) }
            val vDef = async { api.fetchVideoCatalog(forceRefresh = forceRefresh, revalidate = revalidate) }
            val lDef = async { layoutForThisScreen() }

            var catalogChanged = true
            when (val v = vDef.await()) {
                is MusicApiResult.Success -> {
                    // the minute's check found the same catalogue: the same object, nothing to redo
                    catalogChanged = v.data !== catalog
                    catalog = v.data
                    HomeWarmCache.catalog = v.data
                }
                MusicApiResult.DeviceRevoked -> {
                    onDeviceRevoked()
                    return@coroutineScope
                }
                is MusicApiResult.Error -> Unit
            }
            (cDef.await() as? MusicApiResult.Success)?.let {
                continueItems = it.data
                HomeWarmCache.continueItems = it.data
                ContinueWatchingWidget.refresh(layoutContext)
            }
            (lDef.await() as? MusicApiResult.Success)?.let { resp ->
                if (resp.data.catalog.rows.isNotEmpty()) layoutCatalog = resp.data.catalog
                if (resp.data.layout.rows.isNotEmpty()) {
                    homeLayout = resp.data.layout
                    layoutShared = resp.data.shared
                    HomeWarmCache.homeLayout = resp.data.layout
                    HomeWarmCache.layoutShared = resp.data.shared
                }
            }
            HomeWarmCache.hasLoadedOnce = true
            isLoading = false

            HomeWarmCache.catalogFetchedAtMs = System.currentTimeMillis()
            // Persist lightweight cold-start snapshot to disk so next app launch renders instantaneously
            // (the minute's check rewrote it each time; only a changed catalogue does now)
            // (never a friend's: the next launch is at home)
            if ((!revalidate || catalogChanged) && Visiting.place == null) launch(Dispatchers.IO) {
                net.ssync.player.HomeDiskSnapshot.write(
                    appCacheDir,
                    net.ssync.player.HomeDiskSnapshot(
                        baseUrl = api.baseUrl,
                        continueItems = HomeWarmCache.continueItems,
                        catalog = HomeWarmCache.catalog,
                        studioCollections = HomeWarmCache.studioCollections,
                        homeLayout = HomeWarmCache.homeLayout,
                        layoutShared = HomeWarmCache.layoutShared,
                        albums = HomeWarmCache.albums,
                    ),
                )
            }

            // 2. Hydrate fast secondary sections in ONE batch (so Recently Added Music never waits
            //    on slower endpoints like Discover Playlists), and stream Discover Playlists independently.
            val secondaryFresh = !forceRefresh &&
                (System.currentTimeMillis() - HomeWarmCache.secondaryFetchedAtMs) < 180_000L &&
                HomeWarmCache.secondaryFetchedAtMs > 0L
            if (!secondaryFresh) {
                launch {
                    // each row shows the moment its own answer lands: waiting for
                    // all five held Recently Added Music behind the slowest
                    val jobs = listOf(
                        launch {
                            (api.fetchWatchlist() as? MusicApiResult.Success)?.data?.let { wl ->
                                watchlist = wl; HomeWarmCache.watchlist = wl
                            }
                        },
                        launch {
                            (api.fetchRecentAlbums(limit = 50) as? MusicApiResult.Success)?.data?.let { alb ->
                                albums = alb; HomeWarmCache.albums = alb
                            }
                        },
                        launch {
                            (api.fetchCollections() as? MusicApiResult.Success)?.data?.let { col ->
                                studioCollections = col; HomeWarmCache.studioCollections = col
                            }
                        },
                        launch {
                            (api.fetchPodcastSubs() as? MusicApiResult.Success)?.data?.let { pod ->
                                podcasts = pod; HomeWarmCache.podcasts = pod
                            }
                        },
                        launch {
                            (api.fetchAudiobooks() as? MusicApiResult.Success)?.data?.let { bk ->
                                books = bk; HomeWarmCache.books = bk
                            }
                        },
                    )
                    jobs.forEach { it.join() }
                    HomeWarmCache.secondaryFetchedAtMs = System.currentTimeMillis()
                }
                launch {
                    (api.fetchDiscoverPlaylists() as? MusicApiResult.Success)?.let {
                        discoverPlaylists = it.data
                        HomeWarmCache.discoverPlaylists = it.data
                    }
                }
            }
            // Silently warm Guide favorites & custom channels in background so Favorites appear on frame 1
            launch {
                val favs = (api.fetchGuideFavoritesList() as? MusicApiResult.Success)?.data
                val saved = (api.fetchSavedGuideChannels() as? MusicApiResult.Success)?.data
                if (favs != null || saved != null) {
                    seedGuideWarmMeta(api.baseUrl, favorites = favs, saved = saved)
                }
            }
        }
    }

    val onScreen = rememberOnScreen()
    LaunchedEffect(api) {
        if (!warmHit) {
            // Instant cold-start paint from persistent disk snapshot (<20ms) while live refresh runs
            val snap = withContext(Dispatchers.IO) {
                net.ssync.player.HomeDiskSnapshot.read(appCacheDir, api.baseUrl)
            }
            if (snap != null) {
                catalog = snap.catalog
                continueItems = snap.continueItems
                studioCollections = snap.studioCollections
                if (snap.albums.isNotEmpty() && albums.isEmpty()) {
                    albums = snap.albums
                    HomeWarmCache.albums = snap.albums
                }
                if (snap.homeLayout.rows.isNotEmpty()) {
                    homeLayout = snap.homeLayout
                    layoutShared = snap.layoutShared
                }
                HomeWarmCache.baseUrl = api.baseUrl
                HomeWarmCache.catalog = snap.catalog
                HomeWarmCache.continueItems = snap.continueItems
                HomeWarmCache.studioCollections = snap.studioCollections
                HomeWarmCache.homeLayout = homeLayout
                HomeWarmCache.layoutShared = layoutShared
                HomeWarmCache.hasLoadedOnce = true
                isLoading = false
            } else {
                isLoading = true
            }
        }
        loadHomeData(forceRefresh = false)
        isLoading = false
        // Auto-refresh silently every 60s so newly added episodes & movies land ASAP
        while (true) {
            delay(60_000L)
            // the server's own cache is fine: what's new shows up within the minute
            if (onScreen.value) loadHomeData(forceRefresh = false, revalidate = true)
        }
    }

    // one card per title across libraries on the rows built from the whole catalog
    val copies = remember(catalog) { TitleCopies.of(catalog) }
    fun movie4k(id: Int): String? = if (copies.movieHas4k(id)) "4K" else null
    fun show4k(id: Int): String? = if (copies.showHas4k(id)) "4K" else null

    // Build New Releases Billboard slides from newest Movies + TV Shows (1:1 with desktop /player)
    val billboardSlides = remember(catalog, copies) {
        val movieSlides = copies.movies(catalog.movies.sortedByDescending { it.addedAt.orEmpty() })
            .take(4)
            .map { m ->
                BillboardSlide(
                    kind = "movie",
                    id = m.id,
                    tmdbId = m.tmdbId,
                    title = m.title,
                    eyebrow = "New Release",
                    subtitle = listOfNotNull(
                        m.year?.toString(),
                        m.contentRating,
                        m.rating?.let { "★ %.1f".format(it) },
                        m.genres.firstOrNull(),
                    ).joinToString(" • "),
                    backdropUrl = api.artwork.movieBackdrop(m.id),
                    posterUrl = api.artwork.moviePoster(m.id),
                    addedAt = m.addedAt.orEmpty(),
                    previewStreamUrl = api.streamUrl("movie", m.id.toString()),
                )
            }
        val showSlides = copies.shows(catalog.shows.sortedByDescending { it.addedAt.orEmpty() })
            .take(3)
            .map { s ->
                val firstEpId = s.episodes.firstOrNull()?.firstOrNull()?.toString()?.trim('"')
                BillboardSlide(
                    kind = "show",
                    id = s.id,
                    tmdbId = s.tmdbId,
                    title = s.title,
                    eyebrow = "New Series",
                    subtitle = listOfNotNull(
                        s.year?.toString(),
                        s.contentRating,
                        s.rating?.let { "★ %.1f".format(it) },
                        s.genres.firstOrNull(),
                    ).joinToString(" • "),
                    backdropUrl = api.artwork.showBackdrop(s.id),
                    posterUrl = api.artwork.showPoster(s.id),
                    addedAt = s.addedAt.orEmpty(),
                    previewStreamUrl = firstEpId?.let { api.streamUrl("episode", it) },
                )
            }
        (movieSlides + showSlides)
            .sortedByDescending { it.addedAt }
            .take(6)
    }

    // Fetch official TMDB wordmark logos for the billboard slides
    LaunchedEffect(billboardSlides) {
        val keys = billboardSlides.mapNotNull { slide ->
            slide.tmdbId?.let { "${slide.kind}:$it" }
        }
        if (keys.isNotEmpty()) {
            (api.fetchLogos(keys) as? MusicApiResult.Success)?.let { logos = it.data }
        }
    }

    val showBillboard = homeLayout.billboard && billboardSlides.isNotEmpty()
    LaunchedEffect(showBillboard) {
        onHasHeroChanged(showBillboard)
    }

    var heroMuted by remember { mutableStateOf(true) }
    var heroVideoReady by remember { mutableStateOf(false) }

    LaunchedEffect(billboardSlides.size, heroVideoReady) {
        if (billboardSlides.size > 1) {
            while (true) {
                delay(if (heroVideoReady) 18_000L else 8_000L)
                billboardIndex = (billboardIndex + 1) % billboardSlides.size
            }
        }
    }

    if (isLoading) {
        // Sleek cinema skeleton placeholder on cold start (0ms warm cache on subsequent visits!)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(SoulSyncColors.BgPrimary)
                .padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(SoulSyncColors.Card),
            )
            repeat(2) {
                Box(
                    modifier = Modifier
                        .width(140.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(SoulSyncColors.Card),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(3) {
                        Box(
                            modifier = Modifier
                                .width(116.dp)
                                .height(172.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(SoulSyncColors.Card),
                        )
                    }
                }
            }
        }
        return
    }

    val listState = rememberLazyListState()
    // the sidebar's Home: back to the top, and on a tv onto Continue Watching
    // (after the shell hands the focus to the page, or that lands where the
    // focus last was, far down the list)
    val continueFocus = remember { FocusRequester() }
    val heroPlayFocusRef = remember { mutableStateOf<FocusRequester?>(null) }
    val topOnTv = LocalIsTv.current
    val topAsks by HomeTop.asks
    LaunchedEffect(topAsks) {
        if (topAsks == 0) return@LaunchedEffect
        listState.scrollToItem(0)
        if (topOnTv) {
            // after the shell has put the focus back in the page (90 and 290ms),
            // or that focus, far down, pulls the list back to itself
            delay(340L)
            listState.scrollToItem(0)
            // the row has to be laid out before it can take the focus: a frame
            // or two after the jump, so try a few times
            repeat(8) {
                androidx.compose.runtime.withFrameNanos { }
                if (runCatching { continueFocus.requestFocus() }.isSuccess) return@LaunchedEffect
            }
            runCatching { heroPlayFocusRef.value?.requestFocus() }
        }
    }
    val scrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 24
        }
    }
    LaunchedEffect(scrolled) {
        onScrolledChanged(scrolled)
    }

    val moviesById = remember(catalog.movies) { catalog.movies.associateBy { it.id } }
    val showsById = remember(catalog.shows) { catalog.shows.associateBy { it.id } }
    // the rails of "because you have x": fetched once the row is on, narrowed to what is owned
    val wantsBecause = homeLayout.rows.any { it.on && it.id == "because" }
    LaunchedEffect(api.baseUrl, wantsBecause) {
        if (wantsBecause && moreLikeRails.isEmpty()) {
            (api.fetchDiscoverMoreLike() as? MusicApiResult.Success)?.let { moreLikeRails = it.data }
        }
    }
    val becauseRails: List<Pair<String, List<Pair<String, Int>>>> = remember(moreLikeRails, catalog.movies, catalog.shows, copies) {
        val movieByTmdb = catalog.movies.mapNotNull { m -> m.tmdbId?.let { it to m.id } }.toMap()
        val showByTmdb = catalog.shows.mapNotNull { sh -> sh.tmdbId?.let { it to sh.id } }.toMap()
        moreLikeRails.map { rail ->
            val cards = rail.items.mapNotNull { t ->
                when (t.kind) {
                    "movie" -> movieByTmdb[t.tmdbId]?.let { "movie" to it }
                    "show" -> showByTmdb[t.tmdbId]?.let { "show" to it }
                    else -> null
                }
            }.let { copies.cards(it) }
            rail.title.replaceFirst(Regex("^More like "), "Because you have ") to cards
        }.filter { it.second.size >= 4 }.take(2)
    }
    val sortedMovies = remember(catalog.movies, copies) { copies.movies(catalog.movies.sortedByDescending { it.addedAt.orEmpty() }) }
    val sortedShows = remember(catalog.shows, copies) { copies.shows(catalog.shows.sortedByDescending { it.addedAt.orEmpty() }) }
    val topMovies = remember(catalog.movies, copies) { copies.movies(catalog.movies.sortedByDescending { it.rating ?: 0.0 }).take(10) }
    val topShows = remember(catalog.shows, copies) { copies.shows(catalog.shows.sortedByDescending { it.rating ?: 0.0 }).take(10) }

    // the rows of one library: its newest titles, and what you started in it
    val libraryRowIds = homeLayout.rows.filter { it.on && HomeLibraries.parse(it.id) != null }.map { it.id }
    val libRecentMovies = remember(libraryRowIds, catalog) {
        libraryRowIds.mapNotNull { id ->
            val lib = (HomeLibraries.parse(id) as? LibraryRow.Recent)?.let { HomeLibraries.library(it, catalog.libraries) }
            if (lib?.kind == "movie") id to HomeLibraries.recentMovies(lib.id, catalog.movies, catalog.libraries).take(20) else null
        }.toMap()
    }
    val libRecentShows = remember(libraryRowIds, catalog) {
        libraryRowIds.mapNotNull { id ->
            val lib = (HomeLibraries.parse(id) as? LibraryRow.Recent)?.let { HomeLibraries.library(it, catalog.libraries) }
            if (lib?.kind == "show") id to HomeLibraries.recentShows(lib.id, catalog.shows, catalog.libraries).take(20) else null
        }.toMap()
    }
    val libContinue = remember(libraryRowIds, catalog, continueItems) {
        libraryRowIds.mapNotNull { id ->
            val lib = (HomeLibraries.parse(id) as? LibraryRow.Continue)?.let { HomeLibraries.library(it, catalog.libraries) }
                ?: return@mapNotNull null
            id to HomeLibraries.continueIn(lib, continueItems, catalog.movies, catalog.shows, catalog.libraries)
        }.toMap()
    }

    // On this day: the profile's home videos filmed on this day in earlier years
    val homeContext = LocalContext.current
    val homeClient = remember(api) { HomeVideosApiClient(api.baseUrl, api.pinnedAuthenticatedClient) }
    var memories by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.memories else emptyList()) }
    val wantsMemories = homeLayout.rows.any { it.on && it.id == HomeLibraries.MEMORIES } &&
        HomeLibraries.hasHomeLibrary(catalog.libraries)
    val today = java.time.LocalDate.now().toString()
    LaunchedEffect(api.baseUrl, wantsMemories, today, catalog.libraries) {
        if (wantsMemories) (homeClient.memories(today) as? MusicApiResult.Success)?.let {
            memories = it.data
            HomeWarmCache.memories = it.data
        }
    }

    // 1:1 Desktop Parity: On Live TV Right Now, Seasonal Spotlight, Today's Picks & Rediscover
    // Computed off the main thread on Dispatchers.Default so initial Home composition never drops frames!
    var liveGuideHighlights by remember(api.baseUrl) {
        mutableStateOf(if (warmHit) HomeWarmCache.liveGuideHighlights else emptyList())
    }
    var homePremieres by remember(api.baseUrl) { mutableStateOf<List<HomePremiere>>(emptyList()) }
    LaunchedEffect(catalog, studioCollections, api) {
        if (!visiting && (catalog.movies.isNotEmpty() || catalog.shows.isNotEmpty())) {
            // what's new and when it airs, first: the live row below airs premieres too
            homePremieres = withContext(Dispatchers.Default) {
                runCatching { loadHomePremieres(catalog, studioCollections, api) }.getOrDefault(emptyList())
            }
            val built = withContext(Dispatchers.Default) {
                buildHomeLiveGuideHighlights(
                    catalog = catalog,
                    studioCollections = studioCollections,
                    api = api,
                )
            }
            liveGuideHighlights = built
            HomeWarmCache.liveGuideHighlights = built
        }
    }
    // Favorite channels: what's on the profile's favorites, from the server's guide;
    // asked again every two minutes so the cards stay on what's airing
    var favoriteChannels by remember(api.baseUrl) {
        mutableStateOf(if (warmHit) HomeWarmCache.favoriteChannels else emptyList())
    }
    val wantsFavorites = homeLayout.rows.any { it.on && it.id == HomeFavoriteChannels.ROW }
    LaunchedEffect(api.baseUrl, wantsFavorites) {
        while (wantsFavorites) {
            val got = HomeFavoriteChannels.load(api)
            favoriteChannels = got
            HomeWarmCache.favoriteChannels = got
            delay(120_000L)
        }
    }
    val seasonalBundle = remember(catalog.movies, catalog.shows, copies) {
        val cal = java.util.Calendar.getInstance()
        val month = cal.get(java.util.Calendar.MONTH) // 0..11
        val daySeed = cal.get(java.util.Calendar.YEAR) * 1000 + cal.get(java.util.Calendar.DAY_OF_YEAR)
        val (label, genres) = when (month) {
            0 -> "Winter escape" to setOf("adventure", "sci-fi", "science fiction", "fantasy")
            1 -> "Date night & romance" to setOf("romance", "drama", "comedy")
            2 -> "Spring awakening" to setOf("comedy", "adventure", "family")
            3 -> "Mind-bending thrillers" to setOf("thriller", "mystery", "sci-fi", "science fiction")
            4 -> "Action blockbuster season" to setOf("action", "adventure", "sci-fi", "science fiction")
            5 -> "Summer vibes" to setOf("comedy", "adventure", "music", "family")
            6 -> "Summer blockbusters" to setOf("action", "adventure", "fantasy")
            7 -> "Late summer mysteries" to setOf("mystery", "crime", "thriller")
            8 -> "Back-to-school & drama" to setOf("drama", "documentary", "biography", "history")
            9 -> "October chills & Halloween" to setOf("horror", "thriller", "mystery")
            10 -> "Cozy autumn nights" to setOf("drama", "family", "comedy", "fantasy")
            else -> "Holiday & winter cinema" to setOf("family", "fantasy", "comedy", "animation")
        }
        val movieMatches = catalog.movies.filter { m -> m.genres.any { it.lowercase() in genres } }
            .map { Triple("movie", it.id, it.title) }
        val showMatches = catalog.shows.filter { s -> s.genres.any { it.lowercase() in genres } }
            .map { Triple("show", it.id, it.title) }
        val combined = (movieMatches + showMatches)
            .map { (k, id, t) -> Triple(k, if (k == "movie") copies.movieId(id) else copies.showId(id), t) }
            .distinctBy { it.first to it.second }
            .sortedBy { (k, id, _) -> ((id * 2654435761L) xor daySeed.toLong() xor k.hashCode().toLong()) }
            .take(18)
        label to combined
    }
    val dailyGenrePick = remember(catalog.movies, copies) {
        val counts = mutableMapOf<String, Int>()
        catalog.movies.forEach { m -> m.genres.forEach { g -> counts[g] = (counts[g] ?: 0) + 1 } }
        val eligible = counts.entries.filter { it.value >= 4 }.map { it.key }.sorted()
        if (eligible.isEmpty()) null else {
            val daySeed = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR)
            val chosen = eligible[daySeed % eligible.size]
            chosen to copies.movies(
                catalog.movies.filter { m -> m.genres.any { it.equals(chosen, ignoreCase = true) } }
                    .sortedByDescending { it.rating ?: 0.0 },
            ).take(18)
        }
    }
    // the genre rows the layout turns on, filtered once per catalog: they were
    // filtered over the whole catalogue every time the list was rebuilt
    val genreRowIds = homeLayout.rows.filter { it.on && it.id.startsWith("genre:") }.map { it.id }
    val genreMovieRows = remember(catalog.movies, copies, genreRowIds) {
        genreRowIds.filter { it.startsWith("genre:movie:") }.associateWith { id ->
            val genre = id.removePrefix("genre:movie:")
            copies.movies(catalog.movies.filter { m -> m.genres.any { it.equals(genre, ignoreCase = true) } })
        }
    }
    val genreShowRows = remember(catalog.shows, copies, genreRowIds) {
        genreRowIds.filter { it.startsWith("genre:show:") }.associateWith { id ->
            val genre = id.removePrefix("genre:show:")
            copies.shows(catalog.shows.filter { s -> s.genres.any { it.equals(genre, ignoreCase = true) } })
        }
    }
    val rediscoverMovies = remember(catalog.movies, copies) {
        val daySeed = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR).toLong()
        copies.movies(catalog.movies.sortedBy { it.addedAt.orEmpty() })
            .take(40)
            .sortedBy { (it.id.toLong() * 1103515245L) xor daySeed }
            .take(18)
    }

    val isTv = LocalIsTv.current
    if (isTv) {
        TvSpotlightHome(
            api = api,
            coordinator = coordinator,
            continueItems = continueItems,
            catalog = catalog,
            watchlist = watchlist,
            studioCollections = studioCollections,
            discoverPlaylists = discoverPlaylists,
            albums = albums,
            podcasts = podcasts,
            books = books,
            homeLayout = homeLayout,
            liveGuideHighlights = liveGuideHighlights,
            favoriteChannels = favoriteChannels,
            logos = logos,
            onNavigate = onNavigate,
            memories = memories,
            homeClient = homeClient,
        )
        if (showEditor) {
            HomeEditorSheet(
                initialLayout = homeLayout,
                initialShared = layoutShared,
                availableMovieGenres = catalog.movies.flatMap { it.genres }.distinct().sorted(),
                onSave = { updated, shared ->
                    homeLayout = updated
                    layoutShared = shared
                    showEditor = false
                    scope.launch {
                        // the server cleans what it stores (a style a row can't take goes back): show that
                        when (val saved = api.saveHomeLayout(layout = updated, device = layoutDevice, shared = shared)) {
                            is MusicApiResult.Success -> if (saved.data.layout.rows.isNotEmpty()) homeLayout = saved.data.layout
                            else -> (layoutForThisScreen() as? MusicApiResult.Success)?.let {
                                // it didn't save: back to what the server has, not a layout that only exists here
                                homeLayout = it.data.layout
                                layoutShared = it.data.shared
                            }
                        }
                    }
                },
                onReset = {
                    showEditor = false
                    scope.launch {
                        // a screen with its own rows goes back to the shared ones; a screen already
                        // on the shared ones puts the profile back to the default, on every screen
                        api.resetHomeLayout(device = if (layoutShared) null else layoutDevice)
                        (layoutForThisScreen() as? MusicApiResult.Success)?.let {
                            homeLayout = it.data.layout
                            layoutShared = it.data.shared
                        }
                    }
                },
                catalog = layoutCatalog,
                availableShowGenres = catalog.shows.flatMap { it.genres }.distinct().sorted(),
                libraries = catalog.libraries,
                onDismiss = { showEditor = false },
            )
        }
        return
    }
    // a movie or episode card's menu flips watched: the catalog knows every movie's and the recent episodes'
    fun withWatched(ctx: MediaContextItem): MediaContextItem {
        val key = "${ctx.itemType}:${ctx.itemId}"
        val known = watchedNow[key] ?: when (ctx.itemType) {
            "movie" -> ctx.itemId in catalog.watched.movies || ctx.itemId.toIntOrNull()?.let { moviesById[it]?.watched } == true
            "episode" -> ctx.itemId in catalog.watched.episodes
            else -> return ctx
        }
        return ctx.copy(watched = known, onSetWatched = { next ->
            watchedNow[key] = next
            scope.launch { api.markWatched(ctx.itemType, ctx.itemId, watched = next) }
        })
    }
    // a continue watching card: the main row and a library's own row draw the same
    // a continue card taken off its row: gone at once, then the server (watched marks it, else the place is forgotten)
    fun dropContinue(item: ProgressRow, watched: Boolean?) {
        continueItems = continueItems.filterNot { it.itemType == item.itemType && it.itemId == item.itemId }
        HomeWarmCache.continueItems = continueItems
        scope.launch {
            if (watched == true) api.markWatched(item.itemType, item.itemId) else api.removeProgress(item.itemType, item.itemId)
        }
    }
    val continueCard: @Composable (ProgressRow) -> Unit = continueCard@{ item ->
        val openFriend = LocalOpenFriendTitle.current
        item.friend?.let { f ->
            // at a friend's: drawn from what was kept with its place, opened there
            WideMediaCard(
                title = item.meta?.title.orEmpty().ifBlank { "At ${f.name}" },
                subtitle = item.meta?.subtitle ?: "at ${f.name}",
                artworkUrl = api.artwork.resolve(item.meta?.backdrop ?: item.meta?.artwork),
                progress = item.progressFraction,
                onClick = { openFriend(f, friendPage(item.meta?.href)) },
            )
            return@continueCard
        }
        val idInt = item.itemId.toIntOrNull()
        // a progress row often comes without its show's id: find the show the
        // way the artwork does (the recent episodes, then the show's name), so
        // Open details and Go to show have somewhere to go
        val parentInt = item.meta?.parentId?.toIntOrNull() ?: if (item.itemType == "episode") {
            idInt?.let { id -> catalog.recentEpisodes.firstOrNull { it.id == id }?.showId }
                ?: listOfNotNull(
                    item.meta?.parentTitle,
                    item.meta?.subtitle?.substringBefore("•")?.substringBefore("·"),
                ).firstNotNullOfOrNull { cand ->
                    val low = cand.trim().lowercase()
                    catalog.shows.firstOrNull { it.title.trim().lowercase() == low }?.id
                }
        } else null
        // a youtube video's channel, for Go to channel
        val ytChannelId = if (item.itemType == "youtube") {
            catalog.youtube.firstOrNull { it.id == item.itemId || it.youtubeId == item.itemId }?.channelId
                ?: item.meta?.parentId
        } else null
        val catalogTitle = when (item.itemType) {
            "movie" -> idInt?.let { moviesById[it]?.title }
            "show" -> idInt?.let { showsById[it]?.title }
            "episode" -> parentInt?.let { showsById[it]?.title }
            "youtube" -> catalog.youtube.firstOrNull { it.id == item.itemId || it.youtubeId == item.itemId }?.title
            "audiobook" -> books.firstOrNull { it.asin == item.itemId }?.title
            else -> null
        }
        val displayTitle = item.meta?.title
            ?.takeIf { it.isNotBlank() && !it.equals("Untitled", ignoreCase = true) }
            ?: catalogTitle
            ?: item.itemId
        // the server's pick by shape (#2819): the episode's still, the movie's
        // backdrop; a poster only when there's nothing wide, shown whole
        val picked = if (item.itemType == "movie" || item.itemType == "episode") {
            wideArtOf({ api.artwork.resolve(it) }, item.landscapeUrl, item.posterUrl)
        } else null
        val resolvedArt = picked?.url ?: when (item.itemType) {
            "youtube" -> {
                val ytItem = catalog.youtube.firstOrNull { it.id == item.itemId || it.youtubeId == item.itemId }
                val channelCover = ytItem?.channelAvatar?.takeIf { it.isNotBlank() }
                    ?: item.meta?.subtitle?.trim()?.lowercase()?.let { chLower ->
                        catalog.youtube.firstOrNull { it.channelTitle?.trim()?.lowercase() == chLower }?.channelAvatar
                    }
                val metaArt = (item.meta?.backdrop ?: item.meta?.artwork)
                    ?.takeIf { it.isNotBlank() && !it.contains("/api/image-proxy") && !it.startsWith("file://", ignoreCase = true) }
                api.artwork.resolve(channelCover ?: metaArt ?: ytItem?.thumbnailUrl)
                    ?: api.artwork.forItem("youtube", item.itemId, preferBackdrop = true)
            }
            "episode" -> {
                val epIdInt = item.itemId.toIntOrNull()
                val recEp = epIdInt?.let { id -> catalog.recentEpisodes.firstOrNull { it.id == id } }
                val showIdInt = item.meta?.parentId?.toIntOrNull()
                    ?: recEp?.showId
                    ?: item.meta?.subtitle?.substringBefore("•")?.substringBefore("·")?.trim()?.lowercase()?.let { showLower ->
                        catalog.shows.firstOrNull { it.title.trim().lowercase() == showLower }?.id
                    }
                when {
                    recEp != null && recEp.hasSeasonPoster && recEp.seasonId != null ->
                        api.artwork.seasonPoster(recEp.seasonId!!)
                    showIdInt != null -> api.artwork.showPoster(showIdInt)
                    else -> (item.meta?.artwork ?: item.meta?.backdrop)
                        ?.takeUnless { it.startsWith("file://", ignoreCase = true) }
                        ?.let { api.artwork.resolve(it) }
                        ?: api.artwork.forItem("episode", item.itemId, preferBackdrop = false, parentId = item.meta?.parentId)
                }
            }
            else -> {
                (item.meta?.backdrop ?: item.meta?.artwork)
                    ?.takeUnless { it.startsWith("file://", ignoreCase = true) }
                    ?.let { api.artwork.resolve(it) }
                    ?: api.artwork.forItem(
                        itemType = item.itemType,
                        itemId = item.itemId,
                        preferBackdrop = true,
                        parentId = item.meta?.parentId,
                    )
            }
        }
        WideMediaCard(
            title = displayTitle,
            subtitle = item.meta?.subtitle ?: item.itemType.replaceFirstChar { it.uppercase() },
            artworkUrl = resolvedArt,
            wholeArtwork = picked?.whole == true,
            progress = item.progressFraction,
            captionShow = if (item.itemType == "youtube") item.meta?.subtitle?.takeIf { it.isNotBlank() } ?: "YouTube" else null,
            captionTitle = if (item.itemType == "youtube") displayTitle else null,
            contextItem = MediaContextItem(
                itemType = item.itemType,
                itemId = item.itemId,
                title = displayTitle,
                subtitle = item.meta?.subtitle.orEmpty(),
                artworkUrl = resolvedArt,
                streamUrl = api.streamUrl(item.itemType, item.itemId),
                isVideo = item.itemType in setOf("movie", "episode", "youtube", "home"),
                parentId = when (item.itemType) {
                    "episode" -> parentInt?.toString()
                    "youtube" -> ytChannelId
                    else -> item.meta?.parentId
                },
                // off the row, or watched (which takes it off too), like the web player
                extraActions = continueRowActions { dropContinue(item, null) },
                watched = false.takeIf { item.itemType in CONTINUE_MARKABLE },
                onSetWatched = { dropContinue(item, true) },
                onOpenDetails = {
                    when (item.itemType) {
                        "movie" -> idInt?.let { onNavigate(PlayerDestination.MovieDetail(it)) }
                        "show" -> idInt?.let { onNavigate(PlayerDestination.ShowDetail(it)) }
                        "episode" -> parentInt?.let { onNavigate(PlayerDestination.ShowDetail(it)) }
                        "track" -> parentInt?.let { onNavigate(PlayerDestination.AlbumDetail(it)) }
                    }
                },
            ),
            onClick = {
                when (item.itemType) {
                    "movie" -> if (idInt != null) onNavigate(PlayerDestination.MovieDetail(idInt))
                    "show" -> if (idInt != null) onNavigate(PlayerDestination.ShowDetail(idInt))
                    "episode" -> if (parentInt != null) {
                        onNavigate(PlayerDestination.ShowDetail(parentInt))
                    } else {
                        coordinator.playVideo(
                            ActivePlayable(
                                itemType = item.itemType,
                                itemId = item.itemId,
                                title = displayTitle,
                                subtitle = item.meta?.subtitle.orEmpty(),
                                artworkUrl = resolvedArt,
                                streamUrl = api.streamUrl(item.itemType, item.itemId),
                                isVideo = true,
                                resumePositionMs = (item.positionSeconds * 1000.0).toLong(),
                                startIntent = net.ssync.player.StartIntent.SAVED,
                                durationMs = ((item.durationSeconds ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L),
                            ),
                        )
                    }
                    "track" -> if (parentInt != null) {
                        onNavigate(PlayerDestination.AlbumDetail(parentInt, highlightTrackId = idInt))
                    } else {
                        onNavigate(PlayerDestination.Music)
                    }
                    "audiobook" -> {
                        val book = books.firstOrNull { it.asin == item.itemId }
                        if (book != null) onNavigate(PlayerDestination.AudiobookDetail(book))
                        else onNavigate(PlayerDestination.Audiobooks)
                    }
                    "podcast" -> onNavigate(PlayerDestination.Podcasts)
                    "youtube" -> {
                        val ytMatch = catalog.youtube.firstOrNull {
                            it.id == item.itemId || it.youtubeId == item.itemId
                        }
                        val chId = item.meta?.parentId ?: ytMatch?.channelId
                        val chTitle = item.meta?.subtitle?.takeIf { it.isNotBlank() }
                            ?: ytMatch?.channelTitle.orEmpty()
                        // its channel, on this video, the way an episode opens its show
                        if (!chId.isNullOrBlank()) {
                            onNavigate(PlayerDestination.YouTubeChannel(chId, chTitle.ifBlank { "Channel" }, item.itemId))
                        } else coordinator.playVideo(
                            ActivePlayable(
                                itemType = "youtube",
                                itemId = item.itemId,
                                title = displayTitle,
                                subtitle = chTitle,
                                artworkUrl = resolvedArt,
                                streamUrl = api.streamUrl("youtube", item.itemId),
                                isVideo = true,
                                resumePositionMs = (item.positionSeconds * 1000.0).toLong(),
                                startIntent = net.ssync.player.StartIntent.SAVED,
                                durationMs = ((item.durationSeconds ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L),
                                parentId = chId,
                            ),
                        )
                    }
                    else -> coordinator.playVideo(
                        ActivePlayable(
                            itemType = item.itemType,
                            itemId = item.itemId,
                            title = displayTitle,
                            subtitle = item.meta?.subtitle.orEmpty(),
                            artworkUrl = resolvedArt,
                            streamUrl = api.streamUrl(item.itemType, item.itemId),
                            isVideo = true,
                            resumePositionMs = (item.positionSeconds * 1000.0).toLong(),
                            startIntent = net.ssync.player.StartIntent.SAVED,
                        ),
                    )
                }
            },
        )
    }

    val heroPlayFocus = remember { FocusRequester() }
    androidx.compose.runtime.SideEffect { heroPlayFocusRef.value = heroPlayFocus }
    LaunchedEffect(isTv, showBillboard) {
        if (isTv && showBillboard) {
            delay(120L)
            runCatching { heroPlayFocus.requestFocus() }
        }
    }

    val homeBringIntoViewSpec = remember {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float,
            ): Float {
                if (containerSize <= 0f) return 0f
                val topMargin = 16f
                val bottomMargin = 24f
                return when {
                    offset < topMargin -> offset - topMargin
                    offset + size > containerSize - bottomMargin -> (offset + size) - (containerSize - bottomMargin)
                    else -> 0f
                }
            }
        }
    }

    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            if (!isRefreshing) {
                scope.launch {
                    isRefreshing = true
                    loadHomeData(forceRefresh = true)
                    isRefreshing = false
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides homeBringIntoViewSpec,
    ) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 36.dp),
    ) {
        if (showBillboard) {
            item(key = "billboard") {
                val hero = billboardSlides[billboardIndex % billboardSlides.size]
                val saved = watchlist.any { it.itemType == hero.kind && it.itemId == hero.id.toString() }
                val logoKey = hero.tmdbId?.let { "${hero.kind}:$it" }
                // Use hardware-cached backdrop artwork on mobile Home instead of spinning up an
                // ExoPlayer TextureView decoding full-bitrate movie files inside the LazyColumn.
                val allowHeroVideo = false
                var heroHadFocus by remember { mutableStateOf(false) }
                Box(
                    modifier = Modifier.onFocusChanged { state ->
                        val nowHasFocus = state.hasFocus
                        if (isTv && nowHasFocus && !heroHadFocus) {
                            scope.launch {
                                if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                                    listState.animateScrollToItem(0, 0)
                                }
                            }
                        }
                        heroHadFocus = nowHasFocus
                    },
                ) {
                    HeroSpotlight(
                        title = hero.title,
                        subtitle = hero.subtitle,
                        backdropUrl = hero.backdropUrl,
                        eyebrow = hero.eyebrow,
                        logoUrl = logoKey?.let { logos[it] }?.let { api.artwork.resolve(it) },
                        inWatchlist = saved,
                        playButtonModifier = Modifier.focusRequester(heroPlayFocus),
                        backgroundVideo = if (allowHeroVideo) {
                            {
                                HeroVideoBackdrop(
                                    streamUrl = hero.previewStreamUrl!!,
                                    pinnedHttpClient = pinnedHttpClient,
                                    muted = heroMuted,
                                    onReadyChanged = { heroVideoReady = it },
                                )
                            }
                        } else {
                            null
                        },
                        onPlay = {
                            if (hero.kind == "movie") {
                                coordinator.playVideo(
                                    ActivePlayable(
                                        itemType = "movie",
                                        itemId = hero.id.toString(),
                                        title = hero.title,
                                        subtitle = hero.subtitle,
                                        artworkUrl = hero.posterUrl,
                                        streamUrl = api.streamUrl("movie", hero.id.toString()),
                                        isVideo = true,
                                    ),
                                )
                            } else {
                                onNavigate(PlayerDestination.ShowDetail(hero.id))
                            }
                        },
                        onDetails = {
                            if (hero.kind == "movie") onNavigate(PlayerDestination.MovieDetail(hero.id))
                            else onNavigate(PlayerDestination.ShowDetail(hero.id))
                        },
                        onToggleWatchlist = {
                            scope.launch {
                                if (saved) api.removeFromWatchlist(hero.kind, hero.id.toString())
                                else api.addToWatchlist(hero.kind, hero.id.toString())
                                (api.fetchWatchlist() as? MusicApiResult.Success)?.let { watchlist = it.data }
                            }
                        },
                    )
                    if (allowHeroVideo && heroVideoReady) {
                        IconButton(
                            onClick = { heroMuted = !heroMuted },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 16.dp, bottom = 50.dp)
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.56f))
                                .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape).dpadFocusable(androidx.compose.foundation.shape.CircleShape),
                        ) {
                            Icon(
                                imageVector = if (heroMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = if (heroMuted) "Unmute preview" else "Mute preview",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    if (billboardSlides.size > 1) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 18.dp, bottom = 26.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            billboardSlides.indices.forEach { idx ->
                                val active = idx == billboardIndex % billboardSlides.size
                                Box(
                                    modifier = Modifier
                                        .width(if (active) 20.dp else 6.dp)
                                        .height(6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (active) SoulSyncColors.AccentLight
                                            else Color.White.copy(alpha = 0.35f),
                                        )
                                        .clickable { billboardIndex = idx },
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Guaranteed top safe-zone when no hero billboard is shown so header NEVER overlaps row 1
            item(key = "top-header-spacer") {
                Spacer(modifier = Modifier.statusBarsPadding().height(68.dp))
            }
        }

        // Sleek Plex/Apple-TV-style Quick-Jump Category Pill Strip on mobile (redundant on TV since left rail has all sections)
        if (!isTv) {
            item(key = "quick-pills") {
                QuickJumpStrip(onNavigate = onNavigate)
            }
        }
        // what people sent this profile, while it hasn't played it through
        item(key = "row-sent") {
            SentToYouRow(
                api = api,
                onOpen = { onNavigate(PlayerDestination.ShareDetail(it.id)) },
                modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
            )
        }

        // Dynamic customizable rows driven by HomeLayout (order, visibility, style, genre rows)
        homeLayout.rows.filter { it.on && !(visiting && VisitNav.hidesRow(it.id)) }.forEach { row ->
            val cardWidth = if (row.style == "large") 150.dp else 124.dp
            when {
                // a library's rows, under its current name; one this profile can't see is skipped
                !HomeLibraries.visible(row.id, catalog.libraries) -> Unit
                row.id == HomeLibraries.MEMORIES -> if (memories.isNotEmpty()) {
                    item(key = "row-${row.id}") {
                        MediaRail(title = "On this day") {
                            items(memories, key = { "memory-${it.id}" }) { v ->
                                MemoryCard(
                                    v = v,
                                    home = homeClient,
                                    modifier = Modifier
                                        .width(if (row.style == "large") 320.dp else 260.dp)
                                        .dpadCardFocusable(RoundedCornerShape(14.dp)),
                                    onClick = { playHomeClip(homeContext, api, homeClient, coordinator, v, memories) },
                                )
                            }
                        }
                    }
                }
                row.id in libContinue -> {
                    val started = libContinue[row.id].orEmpty()
                    if (started.isNotEmpty()) item(key = "row-${row.id}") {
                        MediaRail(title = HomeLibraries.title(row.id, catalog.libraries).orEmpty()) {
                            items(started, key = { "${it.itemType}:${it.itemId}" }) { item -> continueCard(item) }
                        }
                    }
                }
                row.id in libRecentMovies || row.id in libRecentShows -> {
                    val lib = (HomeLibraries.parse(row.id) as? LibraryRow.Recent)?.let { HomeLibraries.library(it, catalog.libraries) }
                    val films = libRecentMovies[row.id].orEmpty()
                    val series = libRecentShows[row.id].orEmpty()
                    if (lib != null && (films.isNotEmpty() || series.isNotEmpty())) item(key = "row-${row.id}") {
                        MediaRail(
                            title = HomeLibraries.title(row.id, catalog.libraries).orEmpty(),
                            actionLabel = "All",
                            onAction = { onNavigate(libraryDestination(lib)) },
                        ) {
                            val cards = films.map { m ->
                                LibraryTitleCard("movie", m.id, m.title, m.year?.toString(), m.rating,
                                    api.artwork.moviePoster(m.id), api.artwork.movieBackdrop(m.id))
                            } + series.map { sh ->
                                LibraryTitleCard("show", sh.id, sh.title, "${sh.episodeCount} episodes", sh.rating,
                                    api.artwork.showPoster(sh.id), api.artwork.showBackdrop(sh.id))
                            }
                            val shown = if (row.style == "ranked") cards.take(10) else cards
                            itemsIndexed(shown, key = { _, c -> "${row.id}-${c.kind}-${c.id}" }) { idx, c ->
                                val open = {
                                    onNavigate(if (c.kind == "movie") PlayerDestination.MovieDetail(c.id) else PlayerDestination.ShowDetail(c.id))
                                }
                                val ctx = withWatched(MediaContextItem(
                                    itemType = c.kind,
                                    itemId = c.id.toString(),
                                    title = c.title,
                                    subtitle = c.subtitle.orEmpty(),
                                    artworkUrl = c.poster,
                                    streamUrl = if (c.kind == "movie") api.streamUrl("movie", c.id.toString()) else null,
                                    isVideo = true,
                                    onOpenDetails = open,
                                ))
                                when (row.style) {
                                    "ranked" -> RankedPosterCard(rank = idx + 1, title = c.title, artworkUrl = c.poster, contextItem = ctx, onClick = open)
                                    "wide" -> WideMediaCard(title = c.title, subtitle = c.subtitle, artworkUrl = c.backdrop, fallbackArtworkUrl = c.poster, contextItem = ctx, onClick = open)
                                    else -> PosterCard(
                                        title = c.title,
                                        subtitle = c.subtitle,
                                        artworkUrl = c.poster,
                                        badge = c.rating?.let { "%.1f".format(it) },
                                        width = cardWidth,
                                        contextItem = ctx,
                                        onClick = open,
                                    )
                                }
                            }
                        }
                    }
                }
                row.id == "continue" && continueItems.isNotEmpty() -> {
                    item(key = "row-continue") {
                        MediaRail(title = "Continue Watching") {
                            itemsIndexed(continueItems, key = { _, it -> "${it.itemType}:${it.itemId}" }) { idx, item ->
                                if (idx == 0) {
                                    Box(Modifier.focusRequester(continueFocus)) { continueCard(item) }
                                } else {
                                    continueCard(item)
                                }
                            }
                        }
                    }
                }
                row.id == "watchlist" -> Unit
                row.id == "live-guide" && liveGuideHighlights.isNotEmpty() -> {
                    item(key = "row-live-guide") {
                        MediaRail(
                            title = "On Live TV Right Now",
                            actionLabel = "Guide",
                            onAction = { onNavigate(PlayerDestination.Guide) },
                        ) {
                            items(liveGuideHighlights, key = { "live-${it.channelId}" }) { ch ->
                                WideMediaCard(
                                    title = ch.programTitle,
                                    subtitle = "LIVE · ${ch.programSubtitle}",
                                    artworkUrl = ch.artworkUrl,
                                    fallbackArtworkUrl = ch.artworkUrl?.replace("/backdrop/", "/poster/"),
                                    progress = ch.progressFraction,
                                    onClick = { ch.tune(coordinator) },
                                )
                            }
                        }
                    }
                }
                row.id == HomeFavoriteChannels.ROW && favoriteChannels.isNotEmpty() -> {
                    item(key = "row-favorite-channels") {
                        FavoriteChannelsRail(favoriteChannels, coordinator) { onNavigate(PlayerDestination.Guide) }
                    }
                }
                row.id == "premieres" && homePremieres.isNotEmpty() -> {
                    item(key = "row-premieres") {
                        MediaRail(
                            title = "Premieres Tonight",
                            actionLabel = "Guide",
                            onAction = { onNavigate(PlayerDestination.Guide) },
                        ) {
                            items(homePremieres, key = { "premiere-${it.key}" }) { p ->
                                WideMediaCard(
                                    title = p.title,
                                    subtitle = "NEW · ${p.subtitle}",
                                    artworkUrl = p.artworkUrl,
                                    fallbackArtworkUrl = p.artworkUrl?.replace("/backdrop/", "/poster/"),
                                    onClick = { onNavigate(PlayerDestination.Guide) },
                                )
                            }
                        }
                    }
                }
                row.id == "seasonal" && seasonalBundle.second.isNotEmpty() -> {
                    item(key = "row-seasonal") {
                        MediaRail(
                            title = seasonalBundle.first,
                            actionLabel = "Movies",
                            onAction = { onNavigate(PlayerDestination.Movies) },
                        ) {
                            items(seasonalBundle.second, key = { (k, id, _) -> "season-$k-$id" }) { (kind, id, title) ->
                                if (kind == "movie") {
                                    val m = moviesById[id]
                                    PosterCard(
                                        title = title,
                                        subtitle = m?.year?.toString(),
                                        artworkUrl = api.artwork.moviePoster(id),
                                        badge = m?.rating?.let { "%.1f".format(it) },
                                        width = cardWidth,
                                        chip = movie4k(id),
                                        onClick = { onNavigate(PlayerDestination.MovieDetail(id)) },
                                    )
                                } else {
                                    val s = showsById[id]
                                    PosterCard(
                                        title = title,
                                        subtitle = s?.episodeCount?.let { "$it episodes" },
                                        artworkUrl = api.artwork.showPoster(id),
                                        badge = s?.rating?.let { "%.1f".format(it) },
                                        width = cardWidth,
                                        chip = show4k(id),
                                        onClick = { onNavigate(PlayerDestination.ShowDetail(id)) },
                                    )
                                }
                            }
                        }
                    }
                }
                row.id == "genre-picks" && dailyGenrePick != null && dailyGenrePick.second.isNotEmpty() -> {
                    item(key = "row-genre-picks") {
                        MediaRail(
                            title = "Today's Picks: ${dailyGenrePick.first}",
                            actionLabel = "Movies",
                            onAction = { onNavigate(PlayerDestination.Movies) },
                        ) {
                            items(dailyGenrePick.second, key = { "gpick-${it.id}" }) { m ->
                                PosterCard(
                                    title = m.title,
                                    subtitle = m.year?.toString(),
                                    artworkUrl = api.artwork.moviePoster(m.id),
                                    badge = m.rating?.let { "%.1f".format(it) },
                                    width = cardWidth,
                                    chip = movie4k(m.id),
                                    onClick = { onNavigate(PlayerDestination.MovieDetail(m.id)) },
                                )
                            }
                        }
                    }
                }
                // "because you have x": tmdb's picks for a title you own, only the ones you also
                // own, at most two rails of four or more (the web player's rule, row for row)
                row.id == "because" -> {
                    becauseRails.forEachIndexed { i, (title, cards) ->
                        item(key = "row-because-$i") {
                            MediaRail(title = title) {
                                items(cards, key = { "because-$i-${it.first}-${it.second}" }) { (kind, id) ->
                                    if (kind == "movie") {
                                        val m = moviesById[id] ?: return@items
                                        PosterCard(
                                            title = m.title,
                                            subtitle = m.year?.toString(),
                                            artworkUrl = api.artwork.moviePoster(m.id),
                                            width = cardWidth,
                                            chip = movie4k(m.id),
                                            onClick = { onNavigate(PlayerDestination.MovieDetail(m.id)) },
                                        )
                                    } else {
                                        val sh = showsById[id] ?: return@items
                                        PosterCard(
                                            title = sh.title,
                                            subtitle = "${sh.episodeCount} episodes",
                                            artworkUrl = api.artwork.showPoster(sh.id),
                                            width = cardWidth,
                                            chip = show4k(sh.id),
                                            onClick = { onNavigate(PlayerDestination.ShowDetail(sh.id)) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                row.id == "rediscover" && rediscoverMovies.isNotEmpty() -> {
                    item(key = "row-rediscover") {
                        MediaRail(
                            title = "Rediscover",
                            actionLabel = "All",
                            onAction = { onNavigate(PlayerDestination.Movies) },
                        ) {
                            items(rediscoverMovies, key = { "redisc-${it.id}" }) { m ->
                                PosterCard(
                                    title = m.title,
                                    subtitle = m.year?.toString(),
                                    artworkUrl = api.artwork.moviePoster(m.id),
                                    badge = m.rating?.let { "%.1f".format(it) },
                                    width = cardWidth,
                                    chip = movie4k(m.id),
                                    onClick = { onNavigate(PlayerDestination.MovieDetail(m.id)) },
                                )
                            }
                        }
                    }
                }
                // a collection an admin put on home: its own row, titled by the server
                CollectionShelves.parseRow(row.id) != null -> {
                    val own = CollectionShelves.collectionRow(row.id, studioCollections, moviesById.keys, showsById.keys)
                    if (own != null) {
                        item(key = "row-${row.id}") {
                            CollectionHomeRail(
                                row = own,
                                moviesById = moviesById,
                                showsById = showsById,
                                api = api,
                                cardWidth = cardWidth,
                                chipFor = { kind, id -> if (kind == "movie") movie4k(id) else show4k(id) },
                                onNavigate = onNavigate,
                            )
                        }
                    }
                }
                row.id == "collections" && studioCollections.isNotEmpty() -> {
                    // the first 30 in the server's order, see all has every one
                    val visibleCols = CollectionShelves.homeRow(studioCollections, moviesById.keys, showsById.keys)
                    if (visibleCols.isNotEmpty()) {
                        item(key = "row-collections") {
                            MediaRail(
                                title = "Collections",
                                actionLabel = "See all",
                                onAction = { onNavigate(PlayerDestination.AllCollections) },
                            ) {
                                items(visibleCols, key = { "col-${it.collection.id}" }) { (c, members) ->
                                    val safePoster = c.poster?.takeIf { !it.startsWith("/api/video/collections/") }
                                    val art = api.artwork.resolve(safePoster ?: c.memberPosters.firstOrNull())
                                        ?: api.artwork.forItem(
                                            if (c.mediaType == "movie") "movie" else "show",
                                            members.first().toString(),
                                            preferBackdrop = false,
                                        )
                                    PosterCard(
                                        title = c.name,
                                        subtitle = "${members.size} ${if (members.size == 1) "title" else "titles"}",
                                        artworkUrl = art,
                                        badge = if (c.pinned) "Pinned" else null,
                                        inLibrary = true,
                                        width = cardWidth,
                                        onClick = {
                                            onNavigate(PlayerDestination.CollectionDetail(c))
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                row.id == "discovery-playlists" && discoverPlaylists.isNotEmpty() -> {
                    item(key = "row-discovery-playlists") {
                        MediaRail(
                            title = "SoulSync Discovery Playlists",
                            actionLabel = "All ${discoverPlaylists.size}",
                            onAction = { onNavigate(PlayerDestination.Music) },
                        ) {
                            items(discoverPlaylists.take(24), key = { "home-disc-${it.key}" }) { dp ->
                                val tiles = dp.coverTiles.mapNotNull { api.artwork.resolve(it) }
                                AlbumGridTile(
                                    title = dp.title,
                                    subtitle = dp.subtitle ?: "${dp.trackCount} tracks",
                                    artworkUrl = api.artwork.resolve(dp.coverUrl),
                                    mosaicUrls = tiles,
                                    tracksPresent = 0,
                                    trackCount = 0,
                                    modifier = Modifier.width(142.dp),
                                    // its own page: play, shuffle or download it
                                    onClick = { onNavigate(PlayerDestination.DiscoverPlaylistDetail(dp.key, dp.title)) },
                                )
                            }
                        }
                    }
                }
                row.id == "new-episodes" && catalog.recentEpisodes.isNotEmpty() -> {
                    item(key = "row-new-episodes") {
                        MediaRail("Recently Added Episodes", actionLabel = "TV", onAction = { onNavigate(PlayerDestination.Tv) }) {
                            // one poster a show, its newest episode and how many landed
                            // (four of one show were four identical posters, Dec 6)
                            val newByShow = net.ssync.player.RecentEpisodeGroups.of(catalog.recentEpisodes)
                            items(newByShow, key = { it.newest.id }) { g ->
                                val ep = g.newest
                                // opens on the earliest of them, to watch in order (the tv's way)
                                val start = g.earliest
                                // a poster row: the season's poster, else the show's, like plex.
                                // a wide row (its default): the episode's own still, else the
                                // show's backdrop, as the server picked it (#2819)
                                val art = if (ep.hasSeasonPoster && ep.seasonId != null) {
                                    api.artwork.seasonPoster(ep.seasonId!!)
                                } else {
                                    api.artwork.showPoster(ep.showId)
                                }
                                val wideArt = wideArtOf({ api.artwork.resolve(it) }, ep.landscapeUrl, ep.posterUrl)
                                    ?: WideArt(if (ep.hasStill) api.artwork.episodeStill(ep.id) else api.artwork.showBackdrop(ep.showId), whole = false)
                                val epSubtitle = if (g.count > 1) {
                                    "${g.count} new · latest S${ep.seasonNumber} E${ep.episodeNumber}"
                                } else {
                                    "S${ep.seasonNumber} E${ep.episodeNumber}" + (ep.title?.let { " · $it" } ?: "")
                                }
                                val epProgress = ep.progress.takeUnless { "episode:${ep.id}" in watchedNow }
                                val epWatched = (watchedNow["episode:${ep.id}"] ?: (ep.progress == null && ep.id.toString() in catalog.watched.episodes))
                                val epCtx = MediaContextItem(
                                        itemType = "episode",
                                        itemId = ep.id.toString(),
                                        title = "${ep.showTitle} · S${ep.seasonNumber}E${ep.episodeNumber}",
                                        subtitle = ep.title.orEmpty(),
                                        artworkUrl = art,
                                        streamUrl = api.streamUrl("episode", ep.id.toString()),
                                        isVideo = true,
                                        parentId = ep.showId.toString(),
                                        onOpenDetails = { onNavigate(PlayerDestination.ShowDetail(ep.showId)) },
                                    ).let { if (g.count == 1) withWatched(it) else it }
                                val epOpen = {
                                    onNavigate(
                                        PlayerDestination.ShowDetail(
                                            showId = ep.showId,
                                            initialSeason = start.seasonNumber,
                                            highlightEpisode = start.episodeNumber,
                                        ),
                                    )
                                }
                                if (row.style == "wide") {
                                    WideMediaCard(
                                        title = ep.showTitle,
                                        subtitle = epSubtitle,
                                        artworkUrl = wideArt.url,
                                        wholeArtwork = wideArt.whole,
                                        progress = epProgress,
                                        watched = epWatched,
                                        contextItem = epCtx,
                                        onClick = epOpen,
                                    )
                                } else {
                                    PosterCard(
                                        title = ep.showTitle,
                                        subtitle = epSubtitle,
                                        artworkUrl = art,
                                        inLibrary = null,
                                        // part watched: the bar, like a youtube card
                                        progress = epProgress,
                                        watched = epWatched,
                                        contextItem = epCtx,
                                        onClick = epOpen,
                                    )
                                }
                            }
                        }
                    }
                }
                (row.id == "top-rated" || row.id == "top-movies") && catalog.movies.isNotEmpty() -> {
                    item(key = "row-${row.id}") {
                        val top10 = topMovies
                        MediaRail("Top 10 in Your Library") {
                            itemsIndexed(top10, key = { _, m -> "${row.id}-${m.id}" }) { idx, m ->
                                val movieCtx = withWatched(MediaContextItem(
                                    itemType = "movie",
                                    itemId = m.id.toString(),
                                    title = m.title,
                                    subtitle = m.year?.toString().orEmpty(),
                                    artworkUrl = api.artwork.moviePoster(m.id),
                                    streamUrl = api.streamUrl("movie", m.id.toString()),
                                    isVideo = true,
                                    onOpenDetails = { onNavigate(PlayerDestination.MovieDetail(m.id)) },
                                ))
                                if (row.style == "ranked") {
                                    RankedPosterCard(
                                        rank = idx + 1,
                                        title = m.title,
                                        artworkUrl = api.artwork.moviePoster(m.id),
                                        contextItem = movieCtx,
                                        chip = movie4k(m.id),
                                        onClick = { onNavigate(PlayerDestination.MovieDetail(m.id)) },
                                    )
                                } else {
                                    PosterCard(
                                        title = m.title,
                                        subtitle = m.year?.toString(),
                                        artworkUrl = api.artwork.moviePoster(m.id),
                                        badge = m.rating?.let { "%.1f".format(it) },
                                        width = cardWidth,
                                        contextItem = movieCtx,
                                        chip = movie4k(m.id),
                                        onClick = { onNavigate(PlayerDestination.MovieDetail(m.id)) },
                                    )
                                }
                            }
                        }
                    }
                }
                row.id == "top-shows" && catalog.shows.isNotEmpty() -> {
                    item(key = "row-top-shows") {
                        val top10 = topShows
                        MediaRail("Top 10 TV Shows") {
                            itemsIndexed(top10, key = { _, s -> "top-show-${s.id}" }) { idx, s ->
                                RankedPosterCard(
                                    rank = idx + 1,
                                    title = s.title,
                                    artworkUrl = api.artwork.showPoster(s.id),
                                    contextItem = MediaContextItem(
                                        itemType = "show",
                                        itemId = s.id.toString(),
                                        title = s.title,
                                        subtitle = "${s.episodeCount} episodes",
                                        artworkUrl = api.artwork.showPoster(s.id),
                                        isVideo = true,
                                        onOpenDetails = { onNavigate(PlayerDestination.ShowDetail(s.id)) },
                                    ),
                                    chip = show4k(s.id),
                                    onClick = { onNavigate(PlayerDestination.ShowDetail(s.id)) },
                                )
                            }
                        }
                    }
                }
                row.id == "recent-movies" && sortedMovies.isNotEmpty() -> {
                    item(key = "row-movies") {
                        MediaRail("Recently Added Movies", actionLabel = "All", onAction = { onNavigate(PlayerDestination.Movies) }) {
                            items(sortedMovies.take(20), key = { it.id }) { m ->
                                val mCtx = withWatched(MediaContextItem(
                                    itemType = "movie",
                                    itemId = m.id.toString(),
                                    title = m.title,
                                    subtitle = m.year?.toString().orEmpty(),
                                    artworkUrl = api.artwork.moviePoster(m.id),
                                    streamUrl = api.streamUrl("movie", m.id.toString()),
                                    isVideo = true,
                                    onOpenDetails = { onNavigate(PlayerDestination.MovieDetail(m.id)) },
                                ))
                                if (row.style == "wide") {
                                    WideMediaCard(
                                        title = m.title,
                                        subtitle = m.year?.toString(),
                                        artworkUrl = api.artwork.movieBackdrop(m.id),
                                        contextItem = mCtx,
                                        chip = movie4k(m.id),
                                        onClick = { onNavigate(PlayerDestination.MovieDetail(m.id)) },
                                    )
                                } else {
                                    PosterCard(
                                        title = m.title,
                                        subtitle = m.year?.toString(),
                                        artworkUrl = api.artwork.moviePoster(m.id),
                                        badge = m.rating?.let { "%.1f".format(it) },
                                        width = cardWidth,
                                        contextItem = mCtx,
                                        chip = movie4k(m.id),
                                        inLibrary = null,
                                        // a mark since the catalog came: its check, no bar
                                        progress = m.progress.takeUnless { mCtx.watched != null && "movie:${m.id}" in watchedNow },
                                        watched = mCtx.watched == true && (m.progress == null || "movie:${m.id}" in watchedNow),
                                        onClick = { onNavigate(PlayerDestination.MovieDetail(m.id)) },
                                    )
                                }
                            }
                        }
                    }
                }
                row.id == "recent-shows" && sortedShows.isNotEmpty() -> {
                    item(key = "row-shows") {
                        MediaRail("Recently Added Shows", actionLabel = "All", onAction = { onNavigate(PlayerDestination.Tv) }) {
                            items(sortedShows.take(20), key = { it.id }) { show ->
                                PosterCard(
                                    title = show.title,
                                    subtitle = "${show.episodeCount} episodes",
                                    artworkUrl = api.artwork.showPoster(show.id),
                                    badge = show.rating?.let { "%.1f".format(it) },
                                    width = cardWidth,
                                    contextItem = MediaContextItem(
                                        itemType = "show",
                                        itemId = show.id.toString(),
                                        title = show.title,
                                        subtitle = "${show.episodeCount} episodes",
                                        artworkUrl = api.artwork.showPoster(show.id),
                                        isVideo = true,
                                        onOpenDetails = { onNavigate(PlayerDestination.ShowDetail(show.id)) },
                                    ),
                                    chip = show4k(show.id),
                                    onClick = { onNavigate(PlayerDestination.ShowDetail(show.id)) },
                                )
                            }
                        }
                    }
                }
                row.id == "recent-music" && albums.isNotEmpty() -> {
                    item(key = "row-music") {
                        MediaRail("Recently Added Music", actionLabel = "Library", onAction = { onNavigate(PlayerDestination.Music) }) {
                            items(albums.take(20), key = { it.id }) { album ->
                                val alArt = api.artwork.resolve(album.imageUrl) ?: api.artwork.albumArtwork(album.id)
                                SquareMediaCard(
                                    title = album.title,
                                    subtitle = album.artistName,
                                    artworkUrl = alArt,
                                    contextItem = MediaContextItem(
                                        itemType = "album",
                                        itemId = album.id.toString(),
                                        title = album.title,
                                        subtitle = album.artistName.orEmpty(),
                                        artworkUrl = alArt,
                                        isVideo = false,
                                        onOpenDetails = { onNavigate(PlayerDestination.AlbumDetail(album.id, seed = album.toSeed(api))) },
                                    ),
                                    onClick = { onNavigate(PlayerDestination.AlbumDetail(album.id, seed = album.toSeed(api))) },
                                )
                            }
                        }
                    }
                }
                row.id == "youtube" && catalog.youtube.isNotEmpty() -> {
                    item(key = "row-yt") {
                        MediaRail("Recently Added YouTube", actionLabel = "All", onAction = { onNavigate(PlayerDestination.YouTube) }) {
                            items(catalog.youtube.take(15), key = { it.id }) { yt ->
                                // the channel's own picture: its season poster is the year
                                // drawn big ("2026"), which said nothing about the video
                                val ytArt = api.artwork.resolve(yt.channelAvatar ?: yt.seasonPoster ?: yt.thumbnailUrl)
                                    ?: api.artwork.forItem("youtube", yt.id)
                                val seen = ytWatchedNow[yt.id] ?: (yt.watched || yt.id in catalog.watched.youtubeIds)
                                PosterCard(
                                    title = yt.title,
                                    subtitle = yt.channelTitle,
                                    artworkUrl = ytArt,
                                    captionShow = yt.channelTitle ?: "YouTube",
                                    captionTitle = yt.title,
                                    inLibrary = null,
                                    // a part watched card shows its bar, a watched one the check
                                    progress = yt.progress.takeUnless { seen },
                                    watched = seen,
                                    contextItem = MediaContextItem(
                                        itemType = "youtube",
                                        itemId = yt.id,
                                        title = yt.title,
                                        subtitle = yt.channelTitle.orEmpty(),
                                        artworkUrl = ytArt,
                                        streamUrl = api.streamUrl("youtube", yt.id),
                                        isVideo = true,
                                        parentId = yt.channelId,
                                        watched = seen,
                                        onSetWatched = { next ->
                                            ytWatchedNow[yt.id] = next
                                            scope.launch { api.markWatched("youtube", yt.id, watched = next) }
                                        },
                                    ),
                                    onClick = {
                                        // its channel, on this video (like an episode opens its
                                        // season, and the tv and web do the same)
                                        val channel = yt.channelId
                                        if (channel != null) {
                                            onNavigate(PlayerDestination.YouTubeChannel(channel, yt.channelTitle ?: "Channel", yt.id))
                                        } else {
                                            coordinator.playVideo(
                                                ActivePlayable(
                                                    itemType = "youtube",
                                                    itemId = yt.id,
                                                    title = yt.title,
                                                    subtitle = yt.channelTitle.orEmpty(),
                                                    artworkUrl = api.artwork.resolve(yt.thumbnailUrl)
                                                        ?: api.artwork.forItem("youtube", yt.id),
                                                    streamUrl = api.streamUrl("youtube", yt.id),
                                                    isVideo = true,
                                                    durationMs = (yt.durationSeconds ?: 0) * 1000L,
                                                    parentId = yt.channelId,
                                                ),
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                row.id == "podcasts" && podcasts.isNotEmpty() -> {
                    item(key = "row-podcasts") {
                        MediaRail("Podcasts", actionLabel = "All", onAction = { onNavigate(PlayerDestination.Podcasts) }) {
                            items(podcasts.take(15), key = { it.id }) { sub ->
                                val podArt = api.artwork.resolve(sub.artworkUrl)
                                SquareMediaCard(
                                    title = sub.title,
                                    subtitle = sub.author,
                                    artworkUrl = podArt,
                                    fallbackIcon = Icons.Default.Podcasts,
                                    contextItem = MediaContextItem(
                                        itemType = "podcast",
                                        itemId = sub.id.toString(),
                                        title = sub.title,
                                        subtitle = sub.author.orEmpty(),
                                        artworkUrl = podArt,
                                        isVideo = false,
                                        onOpenDetails = { onNavigate(PlayerDestination.PodcastDetail(sub)) },
                                    ),
                                    onClick = { onNavigate(PlayerDestination.PodcastDetail(sub)) },
                                )
                            }
                        }
                    }
                }
                row.id == "audiobooks" && books.isNotEmpty() -> {
                    item(key = "row-books") {
                        MediaRail("Audiobooks", actionLabel = "All", onAction = { onNavigate(PlayerDestination.Audiobooks) }) {
                            items(books.take(15), key = { it.asin }) { book ->
                                val bookArt = api.artwork.resolve(book.coverUrl) ?: api.artwork.audiobookCover(book.asin)
                                SquareMediaCard(
                                    title = book.title,
                                    subtitle = book.author,
                                    artworkUrl = bookArt,
                                    fallbackIcon = Icons.Default.Headphones,
                                    contextItem = MediaContextItem(
                                        itemType = "audiobook",
                                        itemId = book.asin,
                                        title = book.title,
                                        subtitle = book.author.orEmpty(),
                                        artworkUrl = bookArt,
                                        streamUrl = api.streamUrl("audiobook", book.asin),
                                        isVideo = false,
                                        onOpenDetails = { onNavigate(PlayerDestination.AudiobookDetail(book)) },
                                    ),
                                    onClick = { onNavigate(PlayerDestination.AudiobookDetail(book)) },
                                )
                            }
                        }
                    }
                }
                row.id.startsWith("genre:movie:") -> {
                    val genre = row.id.removePrefix("genre:movie:")
                    val matches = genreMovieRows[row.id].orEmpty()
                    if (matches.isNotEmpty()) {
                        item(key = "row-${row.id}") {
                            MediaRail("$genre Movies") {
                                items(matches.take(20), key = { it.id }) { m ->
                                    PosterCard(
                                        title = m.title,
                                        subtitle = m.year?.toString(),
                                        artworkUrl = api.artwork.moviePoster(m.id),
                                        width = cardWidth,
                                        contextItem = withWatched(MediaContextItem(
                                            itemType = "movie",
                                            itemId = m.id.toString(),
                                            title = m.title,
                                            subtitle = m.year?.toString().orEmpty(),
                                            artworkUrl = api.artwork.moviePoster(m.id),
                                            streamUrl = api.streamUrl("movie", m.id.toString()),
                                            isVideo = true,
                                            onOpenDetails = { onNavigate(PlayerDestination.MovieDetail(m.id)) },
                                        )),
                                        chip = movie4k(m.id),
                                        onClick = { onNavigate(PlayerDestination.MovieDetail(m.id)) },
                                    )
                                }
                            }
                        }
                    }
                }
                row.id.startsWith("genre:show:") -> {
                    val genre = row.id.removePrefix("genre:show:")
                    val matches = genreShowRows[row.id].orEmpty()
                    if (matches.isNotEmpty()) {
                        item(key = "row-${row.id}") {
                            MediaRail("$genre Shows") {
                                items(matches.take(20), key = { it.id }) { s ->
                                    PosterCard(
                                        title = s.title,
                                        subtitle = "${s.episodeCount} episodes",
                                        artworkUrl = api.artwork.showPoster(s.id),
                                        width = cardWidth,
                                        chip = show4k(s.id),
                                        onClick = { onNavigate(PlayerDestination.ShowDetail(s.id)) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // what people here said lately; no row when nobody reviewed anything
        item(key = "row-reviewed") {
            ReviewedOnServerRow(api = api, onNavigate = onNavigate, modifier = Modifier.padding(top = 6.dp, bottom = 10.dp))
        }

        // Customize Home footer action
        item(key = "customize-home") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                TvAwareOutlinedButton(
                    onClick = { showEditor = true },
                    border = BorderStroke(1.dp, SoulSyncColors.LineStrong),
                    shape = CircleShape,
                    modifier = Modifier.dpadFocusable(CircleShape),
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp), tint = SoulSyncColors.TextSoft)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Customize Home", color = SoulSyncColors.TextSoft)
                }
            }
        }
    }
    }
    }

    if (showEditor) {
        HomeEditorSheet(
            initialLayout = homeLayout,
            initialShared = layoutShared,
            availableMovieGenres = catalog.movies.flatMap { it.genres }.distinct().sorted(),
            onSave = { updated, shared ->
                homeLayout = updated
                layoutShared = shared
                showEditor = false
                scope.launch {
                    // the server cleans what it stores (a style a row can't take goes back): show that
                    when (val saved = api.saveHomeLayout(layout = updated, device = layoutDevice, shared = shared)) {
                        is MusicApiResult.Success -> if (saved.data.layout.rows.isNotEmpty()) homeLayout = saved.data.layout
                        else -> (layoutForThisScreen() as? MusicApiResult.Success)?.let {
                            // it didn't save: back to what the server has, not a layout that only exists here
                            homeLayout = it.data.layout
                            layoutShared = it.data.shared
                        }
                    }
                }
            },
            onReset = {
                showEditor = false
                scope.launch {
                    // a screen with its own rows goes back to the shared ones; a screen already
                    // on the shared ones puts the profile back to the default, on every screen
                    api.resetHomeLayout(device = if (layoutShared) null else layoutDevice)
                    (layoutForThisScreen() as? MusicApiResult.Success)?.let {
                        homeLayout = it.data.layout
                        layoutShared = it.data.shared
                    }
                }
            },
            catalog = layoutCatalog,
            availableShowGenres = catalog.shows.flatMap { it.genres }.distinct().sorted(),
            libraries = catalog.libraries,
            onDismiss = { showEditor = false },
        )
    }
}

private data class QuickChip(val label: String, val icon: ImageVector, val dest: PlayerDestination)

@Composable
private fun QuickJumpStrip(onNavigate: (PlayerDestination) -> Unit) {
    val guest = LocalIsGuest.current
    val sidesOff = ServerSidesHub.off.value
    val chips = remember(guest, sidesOff) {
        listOfNotNull(
            QuickChip("Movies", Icons.Default.Movie, PlayerDestination.Movies),
            QuickChip("TV Shows", Icons.Default.Tv, PlayerDestination.Tv),
            QuickChip("Music", Icons.Default.MusicNote, PlayerDestination.Music),
            QuickChip("Live Guide", Icons.Default.LiveTv, PlayerDestination.Guide),
            if (guest) null else QuickChip("Watchlist", Icons.Default.Bookmark, PlayerDestination.Watchlist),
            if (guest) null else QuickChip("Your ratings", Icons.Default.StarBorder, PlayerDestination.YourRatings),
            QuickChip("Watching Now", Icons.Default.Group, PlayerDestination.WatchingNow),
            QuickChip("YouTube", Icons.Default.SmartDisplay, PlayerDestination.YouTube),
            QuickChip("Podcasts", Icons.Default.Podcasts, PlayerDestination.Podcasts),
            QuickChip("Audiobooks", Icons.Default.Headphones, PlayerDestination.Audiobooks),
        ).filter { shownWithSides(it.dest, sidesOff) }
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(chips, key = { it.label }) { chip ->
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(999.dp))
                    .dpadFocusable(RoundedCornerShape(999.dp))
                    .clickable { onNavigate(chip.dest) }
                    .padding(horizontal = 13.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = chip.icon,
                    contentDescription = null,
                    tint = SoulSyncColors.TextSoft,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = chip.label,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/**
 * Netflix / Apple TV style muted live video preview inside the Home Hero Billboard.
 * Uses TextureView (so it clips & fades smoothly inside LazyColumn) + ExoPlayer with our
 * authenticated OkHttpDataSource, seeks 10% into the title to skip black studio logos,
 * and silently falls back to the high-res backdrop image on any codec/network error.
 */
@OptIn(UnstableApi::class)
@Composable
private fun HeroVideoBackdrop(
    streamUrl: String,
    pinnedHttpClient: OkHttpClient,
    muted: Boolean,
    onReadyChanged: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    var startPreview by remember(streamUrl) { mutableStateOf(false) }
    var firstFrameRendered by remember(streamUrl) { mutableStateOf(false) }

    LaunchedEffect(streamUrl) {
        firstFrameRendered = false
        onReadyChanged(false)
        delay(1_400L)
        startPreview = true
    }

    if (!startPreview) return

    val exoPlayer = remember(streamUrl) {
        val dataSourceFactory = OkHttpDataSource.Factory(pinnedHttpClient)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                setMediaItem(MediaItem.fromUri(streamUrl))
                prepare()
                playWhenReady = true
            }
    }

    LaunchedEffect(exoPlayer, muted) {
        exoPlayer.volume = if (muted) 0f else 0.85f
    }
    FreeDecoderWhenAway(exoPlayer, onReturn = { exoPlayer.prepare() })

    var textureViewRef by remember(streamUrl) { mutableStateOf<TextureView?>(null) }

    DisposableEffect(exoPlayer) {
        var soughtPreview = false
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && !soughtPreview) {
                    val dur = exoPlayer.duration
                    if (dur > 60_000L) {
                        soughtPreview = true
                        exoPlayer.seekTo((dur * 0.10).toLong().coerceAtMost(180_000L))
                    }
                }
            }

            override fun onRenderedFirstFrame() {
                firstFrameRendered = true
                onReadyChanged(true)
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                val tv = textureViewRef ?: return
                if (videoSize.width > 0 && videoSize.height > 0 && tv.width > 0 && tv.height > 0) {
                    val viewW = tv.width.toFloat()
                    val viewH = tv.height.toFloat()
                    val videoRatio = videoSize.width.toFloat() / videoSize.height.toFloat()
                    val viewRatio = viewW / viewH
                    val scaleX: Float
                    val scaleY: Float
                    if (videoRatio > viewRatio) {
                        scaleX = videoRatio / viewRatio
                        scaleY = 1f
                    } else {
                        scaleX = 1f
                        scaleY = viewRatio / videoRatio
                    }
                    val matrix = android.graphics.Matrix()
                    matrix.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
                    tv.setTransform(matrix)
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                firstFrameRendered = false
                onReadyChanged(false)
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.clearVideoTextureView(textureViewRef)
            exoPlayer.release()
            onReadyChanged(false)
        }
    }

    val videoAlpha by animateFloatAsState(
        targetValue = if (firstFrameRendered) 1f else 0f,
        animationSpec = tween(durationMillis = 650),
        label = "hero_video_fade",
    )

    AndroidView(
        factory = { ctx ->
            TextureView(ctx).also { tv ->
                textureViewRef = tv
                exoPlayer.setVideoTextureView(tv)
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .alpha(videoAlpha),
    )
}

/** the sidebar's Home asks Home to go back to the top (PlayerShell.navigateTo) */
internal object HomeTop {
    val asks = androidx.compose.runtime.mutableIntStateOf(0)
    fun request() {
        asks.intValue++
    }
}
