@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package net.ssync.app.player

import net.ssync.pairing.ui.dpadFocusable
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.DetailEpisode
import net.ssync.player.DetailSeason
import net.ssync.player.ExtraTitle
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.ShowDetail
import net.ssync.player.ShowSeasons
import net.ssync.player.TitleExtras
import net.ssync.player.TmdbSeasonDetail
import net.ssync.player.TmdbTitle
import net.ssync.player.VideoRequestModes
import net.ssync.player.VideoRequestResult

/**
 * the shell's way to open a title's page: every "not in your library" tap
 * went to a request pop-in, now it opens the title's page (plex's way) and
 * the pop-in only stands in where there's no shell to navigate with
 */
internal val LocalOpenUnownedTitle = staticCompositionLocalOf<((UnownedTitleTarget) -> Unit)?> { null }

/** where an ExtraTitle goes: its library page when owned, else its own page */
internal fun extraTitleDestination(t: ExtraTitle): PlayerDestination {
    val lib = t.libraryId
    return when {
        lib != null && t.kind == "show" -> PlayerDestination.ShowDetail(lib)
        lib != null -> PlayerDestination.MovieDetail(lib)
        else -> PlayerDestination.UnownedTitle(t.kind, t.tmdbId, t.title, t.poster)
    }
}

/** the request a title (or one episode) makes, and what came back */
private class TitleRequester(
    val api: PlayerApiClient,
    val scope: kotlinx.coroutines.CoroutineScope,
    val onDeviceRevoked: () -> Unit,
) {
    var modes by mutableStateOf<VideoRequestModes?>(null)

    /** the sheet with a show's seasons is open */
    var asking by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var result by mutableStateOf<VideoRequestResult?>(null)
    val episodeResults = mutableStateMapOf<Pair<Int, Int>, VideoRequestResult>()

    fun mode(kind: String): String = if (kind == "show") modes?.show ?: "ask" else modes?.movie ?: "ask"

    /** the main button: a movie goes right away, a show is asked about first */
    fun ask(t: TmdbTitle) {
        if (busy) return
        if (t.kind == "show") asking = true else request(t)
    }

    fun request(t: TmdbTitle, seasons: ShowSeasons? = null, follow: Boolean? = null) {
        if (busy) return
        busy = true
        scope.launch {
            when (
                val r = api.requestVideoTitle(
                    kind = t.kind, tmdbId = t.tmdbId, title = t.title, year = t.year,
                    posterUrl = t.posterUrl, get = mode(t.kind) == "download",
                    seasons = seasons, follow = follow,
                )
            ) {
                is MusicApiResult.Success -> result = r.data
                is MusicApiResult.Error -> result = VideoRequestResult.Error(r.message)
                MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            }
            busy = false
        }
    }

    fun requestEpisode(t: TmdbTitle, season: Int, episode: Int) {
        val key = season to episode
        if (episodeResults[key] != null) return
        scope.launch {
            when (
                val r = api.requestVideoTitle(
                    kind = "episode", tmdbId = t.tmdbId, title = t.title,
                    season = season, episode = episode, get = mode("show") == "download",
                )
            ) {
                is MusicApiResult.Success -> episodeResults[key] = r.data
                is MusicApiResult.Error -> episodeResults[key] = VideoRequestResult.Error(r.message)
                MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            }
        }
    }

    /** the main button's words */
    fun label(kind: String, what: String = if (kind == "show") "show" else "movie"): String = when (val r = result) {
        VideoRequestResult.Got -> "Added to wishlist"
        is VideoRequestResult.Asked -> if (r.already) "Already requested" else "Requested"
        VideoRequestResult.OnTheWay -> "On the way"
        VideoRequestResult.Owned -> "In your library"
        is VideoRequestResult.Error -> r.message
        null -> when {
            busy -> "Requesting…"
            mode(kind) == "download" -> "Get $what"
            mode(kind) == "none" -> "Can't request"
            else -> "Request $what"
        }
    }

    val done: Boolean
        get() = result != null && result !is VideoRequestResult.Error
}

private fun episodeWord(r: VideoRequestResult?, mode: String): String = when (r) {
    VideoRequestResult.Got -> "Added to wishlist"
    is VideoRequestResult.Asked -> if (r.already) "Already requested" else "Requested"
    VideoRequestResult.OnTheWay -> "On the way"
    VideoRequestResult.Owned -> "In your library"
    is VideoRequestResult.Error -> r.message
    null -> if (mode == "download") "Get episode" else "Request episode"
}

@Composable
internal fun UnownedTitleScreen(
    dest: PlayerDestination.UnownedTitle,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    onReplace: (PlayerDestination) -> Unit,
    onDeviceRevoked: () -> Unit,
) {
    var title by remember(dest) { mutableStateOf<TmdbTitle?>(null) }
    var extras by remember(dest) { mutableStateOf<TitleExtras?>(null) }
    var failed by remember(dest) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val requester = remember(dest) { TitleRequester(api, scope, onDeviceRevoked) }
    LaunchedEffect(dest) {
        launch {
            when (val r = api.fetchVideoRequestOptions(dest.tmdbId.takeIf { dest.kind == "show" })) {
                is MusicApiResult.Success -> requester.modes = r.data
                MusicApiResult.DeviceRevoked -> onDeviceRevoked()
                is MusicApiResult.Error -> requester.modes = VideoRequestModes(movie = "ask", show = "ask")
            }
        }
        when (val r = api.fetchTmdbTitle(dest.kind, dest.tmdbId)) {
            is MusicApiResult.Success -> {
                val (t, x) = r.data
                val redirect = t.redirect
                if (redirect != null && redirect.id > 0) {
                    // in the library after all: its own page
                    onReplace(
                        if (redirect.kind == "show") PlayerDestination.ShowDetail(redirect.id)
                        else PlayerDestination.MovieDetail(redirect.id),
                    )
                    return@LaunchedEffect
                }
                title = t
                extras = x
            }
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> failed = true
        }
    }
    val t = title
    if (t == null) {
        if (failed) EmptyBox("Couldn't load ${dest.title}.") else LoadingBox()
        return
    }
    if (LocalIsTv.current) {
        TvUnownedTitle(t, extras, requester, api, coordinator, onNavigate)
    } else {
        PhoneUnownedTitle(t, extras, requester, api, onNavigate)
    }
    if (requester.asking) {
        AskShowSheet(
            title = t.title,
            gets = requester.mode("show") == "download",
            mayFollow = requester.modes?.follow == true,
            onDismiss = { requester.asking = false },
        ) { seasons, follow ->
            requester.asking = false
            requester.request(t, seasons, follow)
        }
    }
}

private fun metaLine(t: TmdbTitle): String = listOfNotNull(
    t.year?.takeIf { it.isNotBlank() },
    if (t.kind == "show") {
        val n = t.seasons.count { it.seasonNumber > 0 }
        if (n > 0) "$n ${if (n == 1) "Season" else "Seasons"}" else null
    } else {
        t.runtimeMinutes?.takeIf { it > 0 }?.let { m -> if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m" }
    },
    (t.network ?: t.studio)?.takeIf { it.isNotBlank() },
    t.genres.take(3).joinToString(", ").takeIf { it.isNotBlank() },
).joinToString("  ·  ")

/** a tmdb season as the season views draw one: ids made from season and episode numbers */
private fun TmdbSeasonDetail.asDetailSeason(): DetailSeason = DetailSeason(
    id = seasonNumber,
    seasonNumber = seasonNumber,
    title = if (seasonNumber == 0) "Specials" else "Season $seasonNumber",
    episodeTotal = episodes.size,
    episodes = episodes.map { e ->
        DetailEpisode(
            id = seasonNumber * 10_000 + e.episodeNumber,
            episodeNumber = e.episodeNumber,
            title = e.title,
            overview = e.overview,
            airDate = e.airDate,
            runtimeMinutes = e.runtimeMinutes,
            hasStill = e.stillUrl != null,
            owned = false,
            wanted = PREVIEW_EPISODE,
            rating = e.rating,
        )
    },
)

// ── tv ──────────────────────────────────────────────────────────────────────

@Composable
private fun TvUnownedTitle(
    t: TmdbTitle,
    extras: TitleExtras?,
    requester: TitleRequester,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
) {
    val context = LocalContext.current
    val imageLoader = LocalSoulSyncImageLoader.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val key = "${t.kind}:${t.tmdbId}"
    val backdropUrl = api.artwork.resolve(t.backdropUrl) ?: api.artwork.resolve(t.posterUrl)
    val trailerAction = rememberTrailerAction(extras?.trailer?.key, t.title)

    var targetAmbient by remember(key) { mutableStateOf(Color(0xFF151326)) }
    LaunchedEffect(key, backdropUrl) {
        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val req = ImageRequest.Builder(context).data(backdropUrl).size(48).allowHardware(false).build()
                (imageLoader.execute(req).drawable as? BitmapDrawable)?.bitmap?.let { extractCinemaAmbientColor(it) }
            }.getOrNull()
        }
        if (extracted != null) targetAmbient = extracted
    }
    val animatedAmbient by animateColorAsState(targetAmbient, tween(480, easing = FastOutSlowInEasing), label = "tvUnownedAmbient")

    // a show's seasons load as they're opened
    val loadedSeasons = remember(key) { mutableStateMapOf<Int, DetailSeason>() }
    val seasonPosters = remember(t) { t.seasons.associate { it.seasonNumber to api.artwork.resolve(it.posterUrl) } }
    val stills = remember(key) { mutableStateMapOf<Int, String?>() }
    val shelfSeasons = remember(t, loadedSeasons.size) {
        t.seasons.filter { it.episodeTotal > 0 }.map { s ->
            loadedSeasons[s.seasonNumber] ?: DetailSeason(
                id = s.seasonNumber, seasonNumber = s.seasonNumber,
                title = s.title ?: if (s.seasonNumber == 0) "Specials" else "Season ${s.seasonNumber}",
                episodeTotal = s.episodeTotal,
            )
        }
    }
    val show = remember(key) { ShowDetail(id = 0, title = t.title) }
    var seasonTab by remember(key) { mutableStateOf<Int?>(null) }
    var focusedEpisodeId by remember(key, seasonTab) { mutableStateOf<Int?>(null) }
    var focusStripOnOpen by remember(key) { mutableStateOf(false) }
    LaunchedEffect(seasonTab) {
        val n = seasonTab ?: return@LaunchedEffect
        if (loadedSeasons[n] == null) {
            (api.fetchTmdbSeason(t.tmdbId, n) as? MusicApiResult.Success)?.data?.let { d ->
                d.episodes.forEach { e -> stills[n * 10_000 + e.episodeNumber] = api.artwork.resolve(e.stillUrl) }
                loadedSeasons[n] = d.asDetailSeason()
            }
        }
        if (focusedEpisodeId == null) focusedEpisodeId = loadedSeasons[n]?.episodes?.firstOrNull()?.id
    }
    androidx.activity.compose.BackHandler(enabled = seasonTab != null) { seasonTab = null }

    var textPanel by remember(key) { mutableStateOf<String?>(null) }
    textPanel?.let { body -> TvTextPanel(title = t.title, subtitle = t.tagline, body = body, onDismiss = { textPanel = null }) }

    val requestFocus = remember { FocusRequester() }
    var heroButtonFocused by remember(key) { mutableStateOf(false) }
    var userActed by remember(key) { mutableStateOf(false) }
    FocusOnOpen(key, requestFocus, holds = { heroButtonFocused }, userActed = { userActed })

    val rowBringIntoView = remember(density) {
        val pillClearancePx = with(density) { 78.dp.toPx() }
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                if (containerSize <= 0f) return 0f
                val rightEdge = containerSize - with(density) { 32.dp.toPx() }
                return when {
                    offset < pillClearancePx -> offset - pillClearancePx
                    offset + size > rightEdge -> (offset + size) - rightEdge
                    else -> 0f
                }
            }
        }
    }
    val listState = rememberLazyListState()
    val backdropAlpha = rememberBackdropAlpha(listState)
    var lastTab by remember(key) { mutableStateOf(seasonTab) }
    LaunchedEffect(seasonTab) {
        if (lastTab != seasonTab) {
            listState.scrollToItem(0)
            if (seasonTab == null) {
                delay(120L)
                runCatching { requestFocus.requestFocus() }
            }
        }
        lastTab = seasonTab
    }
    val similar = remember(extras) {
        (extras?.recommendations.orEmpty() + extras?.similar.orEmpty()).distinctBy { it.tmdbId }.take(18)
    }
    val tabSeason = seasonTab?.let { loadedSeasons[it] }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) userActed = true; false }
            .background(animatedAmbient),
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context).data(backdropUrl).size(1920, 1080)
                .precision(Precision.INEXACT).crossfade(true).build(),
            imageLoader = imageLoader,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.78f)
                .fillMaxHeight(0.80f)
                .graphicsLayer { alpha = backdropAlpha },
        )
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0.0f to animatedAmbient,
                    0.22f to animatedAmbient,
                    0.38f to animatedAmbient.copy(alpha = 0.94f),
                    0.60f to animatedAmbient.copy(alpha = 0.45f),
                    0.82f to Color.Transparent,
                    1.0f to Color.Transparent,
                ),
            ),
        )
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.0f to Color.Black.copy(alpha = 0.18f),
                    0.45f to Color.Transparent,
                    0.68f to animatedAmbient.copy(alpha = 0.92f),
                    0.80f to animatedAmbient,
                    1.0f to Color.Black.copy(alpha = 0.28f),
                ),
            ),
        )

        CompositionLocalProvider(LocalBringIntoViewSpec provides TvNoAutoScroll) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 28.dp, bottom = 300.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                if (t.kind == "show" && shelfSeasons.isNotEmpty()) {
                    item(key = "tabs") {
                        TvShowTabs(
                            seasons = shelfSeasons,
                            selected = seasonTab,
                            onSelect = { n ->
                                focusStripOnOpen = false
                                seasonTab = n
                            },
                            rowBringIntoView = rowBringIntoView,
                            modifier = Modifier.tvSnapOnFocus(listState, 0, TvSnap.PAGE_TOP),
                            endReserve = if (coordinator.activeItem?.isVideo == false) TvHudReserveWithMusic else TvHudReserve,
                        )
                    }
                }
                if (seasonTab == null) {
                    item(key = "hero") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvSnapOnFocus(listState, 0, TvSnap.PAGE_TOP)
                                .padding(start = TvDetailGutter, end = 36.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Spacer(Modifier.height(if (t.kind == "show") 10.dp else 40.dp))
                            val logo = api.artwork.resolve(t.logo)
                            if (!logo.isNullOrBlank()) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context).data(logo).size(720).crossfade(true).build(),
                                    imageLoader = imageLoader,
                                    contentDescription = t.title,
                                    contentScale = ContentScale.Fit,
                                    alignment = Alignment.CenterStart,
                                    modifier = Modifier.heightIn(max = 120.dp).widthIn(max = 480.dp),
                                )
                            } else {
                                TvHeroTitleText(t.title)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(metaLine(t), color = Color.White.copy(alpha = 0.88f), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                                t.rating?.takeIf { it > 0 }?.let {
                                    Text("★ %.1f".format(it), color = Color(0xFFFBBF24), fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                                }
                                t.contentRating?.takeIf { it.isNotBlank() }?.let { TvTinyTag(it) }
                            }
                            Text(
                                "Not in your library",
                                color = SoulSyncColors.AccentLight,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            t.overview?.takeIf { it.isNotBlank() }?.let { about ->
                                TvFocusableSynopsis(
                                    text = about,
                                    modifier = Modifier.fillMaxWidth(0.56f),
                                    downTo = requestFocus,
                                    onOpen = { textPanel = about },
                                )
                            }
                            t.cast.take(4).joinToString(", ") { it.name }.takeIf { it.isNotBlank() }?.let {
                                Text(it, color = Color.White.copy(alpha = 0.55f), fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(2.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                val canAsk = requester.mode(t.kind) != "none"
                                TvHeroButton(
                                    label = requester.label(t.kind),
                                    icon = if (requester.done) Icons.Default.Check else Icons.Default.Download,
                                    primary = canAsk && !requester.done,
                                    active = requester.done,
                                    alwaysLabelled = true,
                                    modifier = Modifier.focusRequester(requestFocus).onFocusChanged { heroButtonFocused = it.isFocused || it.hasFocus },
                                    onClick = { if (canAsk && !requester.done) requester.ask(t) },
                                )
                                if (trailerAction != null) {
                                    TvHeroButton(label = "Trailer", icon = Icons.Default.PlayArrow, alwaysLabelled = true, onClick = trailerAction)
                                }
                            }
                        }
                    }
                    var idx = 1
                    if (t.kind == "show" && shelfSeasons.isNotEmpty()) {
                        val i = idx++
                        item(key = "seasons") {
                            Box(Modifier.tvSnapOnFocus(listState, i)) {
                                TvSeasonsShelf(
                                    show = show,
                                    seasons = shelfSeasons,
                                    api = api,
                                    isWatched = { false },
                                    rowBringIntoView = rowBringIntoView,
                                    onOpen = { s ->
                                        focusStripOnOpen = true
                                        seasonTab = s.seasonNumber
                                    },
                                    posterOf = { s -> seasonPosters[s.seasonNumber] ?: api.artwork.resolve(t.posterUrl) },
                                )
                            }
                        }
                    }
                    if (t.cast.isNotEmpty()) {
                        val i = idx++
                        item(key = "cast") {
                            Box(Modifier.tvSnapOnFocus(listState, i)) {
                                TvDetailCastShelf(
                                    title = "Cast",
                                    cast = t.cast.take(24),
                                    api = api,
                                    rowBringIntoView = rowBringIntoView,
                                    onPersonClick = { p -> p.tmdbId?.let { onNavigate(PlayerDestination.PersonDetail(it, p.name)) } },
                                )
                            }
                        }
                    }
                    if (similar.isNotEmpty()) {
                        val i = idx++
                        item(key = "similar") {
                            Box(Modifier.tvSnapOnFocus(listState, i)) {
                                TvDetailExtraTitlesShelf(
                                    title = "More Like This",
                                    subtitle = "Recommended & similar",
                                    items = similar,
                                    kind = t.kind,
                                    api = api,
                                    rowBringIntoView = rowBringIntoView,
                                    onOpenOwned = { id ->
                                        onNavigate(if (t.kind == "show") PlayerDestination.ShowDetail(id) else PlayerDestination.MovieDetail(id))
                                    },
                                    onRequestUnowned = { x -> onNavigate(extraTitleDestination(x)) },
                                )
                            }
                        }
                    }
                } else if (tabSeason == null) {
                    item(key = "season-loading") {
                        Box(Modifier.fillMaxWidth().height(320.dp), contentAlignment = Alignment.Center) { LoadingBox() }
                    }
                } else {
                    item(key = "season-${tabSeason.seasonNumber}") {
                        val focusedEp = tabSeason.episodes.firstOrNull { it.id == focusedEpisodeId }
                        val stripStart = remember(tabSeason.seasonNumber) { focusedEpisodeId }
                        val showMode = requester.mode("show")
                        Column(
                            modifier = Modifier.fillMaxWidth().tvSnapOnFocus(listState, 0, TvSnap.PAGE_TOP),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            TvSeasonHero(
                                show = show,
                                logoUrl = api.artwork.resolve(t.logo),
                                season = tabSeason,
                                ep = focusedEp,
                                watched = false,
                            )
                            TvSeasonStrip(
                                season = tabSeason,
                                startEpisodeId = stripStart,
                                focusOnOpen = focusStripOnOpen,
                                api = api,
                                fallbackStill = backdropUrl,
                                isWatched = { false },
                                badges = false,
                                rowBringIntoView = rowBringIntoView,
                                onFocusEpisode = { focusedEpisodeId = it.id },
                                onActivate = { ep ->
                                    if (showMode != "none") requester.requestEpisode(t, tabSeason.seasonNumber, ep.episodeNumber)
                                },
                                onLongPress = { },
                                stillOf = { ep -> stills[ep.id] },
                                cornerTagOf = { ep -> "E${ep.episodeNumber}" },
                            )
                            Row(
                                modifier = Modifier.padding(start = TvDetailGutter, end = 36.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (focusedEp != null && showMode != "none") {
                                    val r = requester.episodeResults[tabSeason.seasonNumber to focusedEp.episodeNumber]
                                    val done = r != null && r !is VideoRequestResult.Error
                                    TvHeroButton(
                                        label = episodeWord(r, showMode),
                                        icon = if (done) Icons.Default.Check else Icons.Default.Download,
                                        primary = !done,
                                        active = done,
                                        alwaysLabelled = true,
                                        onClick = { requester.requestEpisode(t, tabSeason.seasonNumber, focusedEp.episodeNumber) },
                                    )
                                }
                                // the whole show, from any season
                                TvHeroButton(
                                    label = requester.label(t.kind),
                                    icon = if (requester.done) Icons.Default.Check else Icons.Default.Tv,
                                    active = requester.done,
                                    alwaysLabelled = true,
                                    onClick = { if (requester.mode(t.kind) != "none" && !requester.done) requester.ask(t) },
                                )
                            }
                        }
                    }
                }
            }
        }
        TvDetailTopRightHud(coordinator = coordinator, listState = listState, modifier = Modifier.align(Alignment.TopEnd))
    }
}

// ── phone ───────────────────────────────────────────────────────────────────

@Composable
private fun PhoneUnownedTitle(
    t: TmdbTitle,
    extras: TitleExtras?,
    requester: TitleRequester,
    api: PlayerApiClient,
    onNavigate: (PlayerDestination) -> Unit,
) {
    val trailerAction = rememberTrailerAction(extras?.trailer?.key, t.title)
    val similar = remember(extras) {
        (extras?.recommendations.orEmpty() + extras?.similar.orEmpty()).distinctBy { it.tmdbId }.take(18)
    }
    val seasons = remember(t) { t.seasons.filter { it.episodeTotal > 0 } }
    var openSeason by remember(t) { mutableStateOf<Int?>(null) }
    val loaded = remember(t) { mutableStateMapOf<Int, TmdbSeasonDetail>() }
    LaunchedEffect(openSeason) {
        val n = openSeason ?: return@LaunchedEffect
        if (loaded[n] == null) {
            (api.fetchTmdbSeason(t.tmdbId, n) as? MusicApiResult.Success)?.data?.let { loaded[n] = it }
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(SoulSyncColors.BgPrimary),
        contentPadding = PaddingValues(bottom = 120.dp),
    ) {
        item(key = "hero") {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f)) {
                SoulSyncArtwork(
                    url = api.artwork.resolve(t.backdropUrl) ?: api.artwork.resolve(t.posterUrl),
                    contentDescription = null,
                    fallbackIcon = if (t.kind == "show") Icons.Default.Tv else Icons.Default.Movie,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(0.4f to Color.Transparent, 1f to SoulSyncColors.BgPrimary),
                    ),
                )
            }
        }
        item(key = "head") {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                SoulSyncArtwork(
                    url = api.artwork.resolve(t.posterUrl),
                    contentDescription = t.title,
                    fallbackIcon = Icons.Default.Movie,
                    modifier = Modifier.width(96.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(t.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                    Text(metaLine(t), color = SoulSyncColors.TextSoft, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        t.rating?.takeIf { it > 0 }?.let {
                            Text("★ %.1f".format(it), color = Color(0xFFFBBF24), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        t.contentRating?.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = SoulSyncColors.TextSoft, fontSize = 12.sp)
                        }
                    }
                    Text("Not in your library", color = SoulSyncColors.AccentLight, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        item(key = "actions") {
            Row(
                modifier = Modifier.padding(16.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val canAsk = requester.mode(t.kind) != "none"
                Button(
                    onClick = { if (canAsk && !requester.done) requester.ask(t) },
                    enabled = canAsk && !requester.busy,
                    modifier = Modifier.weight(1f).height(46.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (requester.done) SoulSyncColors.Accent.copy(alpha = 0.3f) else SoulSyncColors.Accent,
                        contentColor = SoulSyncColors.OnAccent,
                    ),
                ) {
                    Icon(if (requester.done) Icons.Default.Check else Icons.Default.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(requester.label(t.kind), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (trailerAction != null) {
                    OutlinedButton(onClick = trailerAction, modifier = Modifier.height(46.dp)) {
                        Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp), tint = Color.White)
                        Spacer(Modifier.width(4.dp))
                        Text("Trailer", color = Color.White)
                    }
                }
            }
        }
        t.overview?.takeIf { it.isNotBlank() }?.let { about ->
            item(key = "about") {
                Text(about, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
        if (seasons.isNotEmpty()) {
            item(key = "seasons-h") { PhoneSectionTitle("Seasons") }
            item(key = "seasons") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(seasons, key = { it.seasonNumber }) { s ->
                        val on = openSeason == s.seasonNumber
                        Text(
                            s.title ?: "Season ${s.seasonNumber}",
                            color = if (on) SoulSyncColors.OnAccent else Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (on) SoulSyncColors.Accent else Color.White.copy(alpha = 0.1f))
                                .clickable { openSeason = if (on) null else s.seasonNumber }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            val n = openSeason
            val d = n?.let { loaded[it] }
            if (n != null && d == null) {
                item(key = "season-loading") { Box(Modifier.fillMaxWidth().height(80.dp)) { LoadingBox() } }
            }
            if (n != null && d != null) {
                val mode = requester.mode("show")
                items(d.episodes, key = { "ep-$n-${it.episodeNumber}" }) { e ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SoulSyncArtwork(
                            url = api.artwork.resolve(e.stillUrl),
                            contentDescription = null,
                            fallbackIcon = Icons.Default.Tv,
                            modifier = Modifier.width(112.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)),
                        )
                        Column(Modifier.weight(1f)) {
                            Text("${e.episodeNumber}. ${e.title.orEmpty()}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            prettyEpisodeDay(e.airDate)?.let { Text(it, color = SoulSyncColors.TextSecondary, fontSize = 12.sp) }
                        }
                        if (mode != "none") {
                            val r = requester.episodeResults[n to e.episodeNumber]
                            val done = r != null && r !is VideoRequestResult.Error
                            Icon(
                                if (done) Icons.Default.Check else Icons.Default.Download,
                                contentDescription = episodeWord(r, mode),
                                tint = if (done) SoulSyncColors.AccentLight else Color.White,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .dpadFocusable(CircleShape).clickableWhile(!done) { requester.requestEpisode(t, n, e.episodeNumber) }
                                    .padding(10.dp)
                                    .size(20.dp),
                            )
                        }
                    }
                }
            }
        }
        if (t.cast.isNotEmpty()) {
            item(key = "cast-h") { PhoneSectionTitle("Cast") }
            item(key = "cast") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(t.cast.take(24), key = { "${it.tmdbId}-${it.name}" }) { p ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.width(78.dp).clickable { p.tmdbId?.let { onNavigate(PlayerDestination.PersonDetail(it, p.name)) } },
                        ) {
                            SoulSyncArtwork(
                                url = api.artwork.resolve(p.photo),
                                contentDescription = p.name,
                                fallbackIcon = Icons.Default.Person,
                                modifier = Modifier.size(64.dp).clip(CircleShape),
                            )
                            Text(p.name, color = Color.White, fontSize = 11.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (similar.isNotEmpty()) {
            item(key = "sim-h") { PhoneSectionTitle("More like this") }
            item(key = "sim") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(similar, key = { it.tmdbId }) { x ->
                        Column(Modifier.width(104.dp).clickable { onNavigate(extraTitleDestination(x)) }) {
                            SoulSyncArtwork(
                                url = api.artwork.resolve(x.poster),
                                contentDescription = x.title,
                                fallbackIcon = Icons.Default.Movie,
                                modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)),
                            )
                            Text(x.title, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhoneSectionTitle(text: String) {
    Text(
        text,
        color = Color.White,
        fontSize = 17.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 10.dp),
    )
}
