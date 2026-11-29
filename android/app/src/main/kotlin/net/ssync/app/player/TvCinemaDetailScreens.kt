package net.ssync.app.player

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.CastMember
import net.ssync.player.CrewMember
import net.ssync.player.DetailEpisode
import net.ssync.player.DetailSeason
import net.ssync.player.ExtraTitle
import net.ssync.player.MovieDetail
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.ShowDetail
import net.ssync.player.TitleExtras
import net.ssync.player.VideoRequestResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun fmtDetailRuntime(mins: Int?): String? {
    if (mins == null || mins <= 0) return null
    val h = mins / 60
    val m = mins % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun TvCinemaMovieDetail(
    movie: MovieDetail,
    extras: TitleExtras?,
    discoveryRails: List<DiscoveryRail> = emptyList(),
    inWatchlist: Boolean,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onPlay: () -> Unit,
    onToggleWatchlist: () -> Unit,
    onStartWatchParty: () -> Unit,
    onReportIssue: () -> Unit,
    onNavigate: (PlayerDestination) -> Unit,
    onRequestUnowned: (ExtraTitle) -> Unit,
) {
    val context = LocalContext.current
    val imageLoader = LocalSoulSyncImageLoader.current
    val density = LocalDensity.current
    val trailerAction = rememberTrailerAction(extras?.trailer?.key)

    val posterUrl = api.artwork.moviePoster(movie.id, width = 600)
    val backdropUrl = if (movie.hasBackdrop) api.artwork.movieBackdrop(movie.id, width = 1920) else posterUrl

    // the logo the library already has for this film comes with its page; the lookup below is only
    // for a title that has none stored
    var logoUrl by remember(movie.id) { mutableStateOf(api.artwork.resolve(movie.logo)) }
    var targetAmbient by remember(movie.id) { mutableStateOf(Color(0xFF151326)) }

    LaunchedEffect(movie.id, backdropUrl) {
        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val req = ImageRequest.Builder(context)
                    .data(backdropUrl)
                    .size(48)
                    .allowHardware(false)
                    .build()
                val bmp = (imageLoader.execute(req).drawable as? BitmapDrawable)?.bitmap
                bmp?.let { extractCinemaAmbientColor(it) }
            }.getOrNull()
        }
        if (extracted != null) targetAmbient = extracted

        // Check app-wide logo cache first (0ms), fallback to API
        val tmdbId = HomeWarmCache.catalog.movies.firstOrNull { it.id == movie.id }?.tmdbId
        if (tmdbId != null) {
            val lk = "movie:$tmdbId"
            val cached = HomeWarmCache.resolvedLogos[lk]
            if (!logoUrl.isNullOrBlank()) {
                // the page's own logo stands
            } else if (cached != null) {
                logoUrl = cached
            } else {
                (api.fetchLogos(listOf(lk)) as? MusicApiResult.Success)?.data?.get(lk)?.let { raw ->
                    api.artwork.resolve(raw)?.let { resolved ->
                        HomeWarmCache.resolvedLogos[lk] = resolved
                        logoUrl = resolved
                    }
                }
            }
        }
    }

    val animatedAmbient by animateColorAsState(
        targetValue = targetAmbient,
        animationSpec = tween(480, easing = FastOutSlowInEasing),
        label = "tvMovieDetailAmbient",
    )

    val playFocus = remember { FocusRequester() }
    LaunchedEffect(movie.id) {
        delay(80L)
        runCatching { playFocus.requestFocus() }
    }

    val directors = remember(movie.crew) { movie.crew.filter { it.job.equals("Director", ignoreCase = true) } }
    val writers = remember(movie.crew) {
        movie.crew.filter {
            it.job.equals("Writer", ignoreCase = true) ||
                it.job.equals("Screenplay", ignoreCase = true) ||
                it.job.equals("Story", ignoreCase = true)
        }.distinctBy { it.name }.take(3)
    }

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

    val verticalBringIntoView = remember(density) {
        val topPad = with(density) { 24.dp.toPx() }
        val bottomPad = with(density) { 32.dp.toPx() }
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                if (containerSize <= 0f) return 0f
                return when {
                    offset < topPad -> offset - topPad
                    offset + size > containerSize - bottomPad -> (offset + size) - (containerSize - bottomPad)
                    else -> 0f
                }
            }
        }
    }

    val similarList = remember(extras) {
        val recs = extras?.recommendations.orEmpty()
        val sims = extras?.similar.orEmpty()
        (recs + sims).distinctBy { it.tmdbId }.take(18)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(animatedAmbient),
    ) {
        // Feathered full-bleed backdrop anchored top-right
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(backdropUrl)
                .size(1920, 1080)
                .precision(Precision.INEXACT)
                .crossfade(true)
                .build(),
            imageLoader = imageLoader,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.78f)
                .fillMaxHeight(0.76f),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to animatedAmbient,
                        0.38f to animatedAmbient.copy(alpha = 0.94f),
                        0.60f to animatedAmbient.copy(alpha = 0.45f),
                        0.82f to Color.Transparent,
                        1.0f to Color.Transparent,
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.18f),
                        0.45f to Color.Transparent,
                        0.68f to animatedAmbient.copy(alpha = 0.92f),
                        0.80f to animatedAmbient,
                        1.0f to Color.Black.copy(alpha = 0.28f),
                    ),
                ),
        )

        val listState = rememberLazyListState()
        var heroHasFocus by remember { mutableStateOf(false) }
        var heroFocusTick by remember { mutableIntStateOf(0) }
        LaunchedEffect(heroFocusTick) {
            if (heroFocusTick > 0) {
                delay(60L)
                if (heroHasFocus && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
                    listState.animateScrollToItem(0, 0)
                }
                delay(140L)
                if (heroHasFocus && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
                    listState.animateScrollToItem(0, 0)
                }
            }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides verticalBringIntoView) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 28.dp, bottom = 52.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Theatrical Hero Stage
            item(key = "hero") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged {
                            heroHasFocus = it.hasFocus
                            if (it.hasFocus) heroFocusTick++
                        }
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                                heroFocusTick++
                            }
                            false
                        }
                        .padding(start = 78.dp, end = 36.dp),
                    horizontalArrangement = Arrangement.spacedBy(32.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (!logoUrl.isNullOrBlank()) {
                            SubcomposeAsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(logoUrl)
                                    .size(960)
                                    .precision(Precision.INEXACT)
                                    .crossfade(true)
                                    .build(),
                                imageLoader = imageLoader,
                                contentDescription = movie.title,
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.BottomStart,
                                modifier = Modifier
                                    .fillMaxWidth(0.78f)
                                    .height(74.dp),
                                error = {
                                    Text(
                                        text = movie.title,
                                        color = Color.White,
                                        fontSize = 28.sp,
                                        lineHeight = 40.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = (-0.7).sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        } else {
                            Text(
                                text = movie.title,
                                color = Color.White,
                                fontSize = 28.sp,
                                lineHeight = 40.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.7).sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (!movie.tagline.isNullOrBlank()) {
                            Text(
                                text = "“${movie.tagline}”",
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = 15.sp,
                                fontStyle = FontStyle.Italic,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        // Rich metadata strip
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            val meta = listOfNotNull(
                                movie.year?.toString(),
                                fmtDetailRuntime(movie.runtimeMinutes),
                                movie.studio?.takeIf { it.isNotBlank() },
                            ).joinToString("  ·  ")
                            if (meta.isNotBlank()) {
                                Text(
                                    text = meta,
                                    color = Color.White.copy(alpha = 0.88f),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            if (movie.rating != null && movie.rating!! > 0.0) {
                                Text(
                                    text = "★ ${"%.1f".format(movie.rating)}",
                                    color = Color(0xFFFBBF24),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            }
                            if (!movie.contentRating.isNullOrBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                                        .padding(horizontal = 6.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = movie.contentRating!!,
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            if (movie.watched == true) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(Color(0xFF22C55E).copy(alpha = 0.22f))
                                        .border(1.dp, Color(0xFF22C55E).copy(alpha = 0.55f), CircleShape)
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Icon(Icons.Default.Check, contentDescription = null, tint = Color(0xFF4ADE80), modifier = Modifier.size(12.dp))
                                    Text("Watched", color = Color(0xFF86EFAC), fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        // Clickable Genre pills -> instant search
                        if (movie.genres.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                movie.genres.take(5).forEach { g ->
                                    TvClickableTagChip(
                                        label = g,
                                        onClick = { onNavigate(PlayerDestination.SearchQuery(g)) },
                                    )
                                }
                            }
                        }

                        if (!movie.overview.isNullOrBlank()) {
                            Text(
                                text = movie.overview!!,
                                color = Color.White.copy(alpha = 0.88f),
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        // Key credits line
                        val creditParts = buildList {
                            if (directors.isNotEmpty()) add("Directed by ${directors.joinToString(", ") { it.name }}")
                            if (writers.isNotEmpty()) add("Written by ${writers.joinToString(", ") { it.name }}")
                        }
                        if (creditParts.isNotEmpty()) {
                            Text(
                                text = creditParts.joinToString("   ·   "),
                                color = Color.White.copy(alpha = 0.62f),
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        // Native Color-Shift Action Bar (Zero Double Borders!)
                        val movieScope = rememberCoroutineScope()
                        var movieWatched by remember(movie.id, movie.watched) { mutableStateOf(movie.watched == true) }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TvDetailActionButton(
                                label = "Play Film",
                                icon = Icons.Default.PlayArrow,
                                primary = true,
                                modifier = Modifier.focusRequester(playFocus),
                                onClick = onPlay,
                            )
                            TvDetailActionButton(
                                label = if (inWatchlist) "In Watchlist" else "Watchlist",
                                icon = if (inWatchlist) Icons.Default.BookmarkAdded else Icons.Default.BookmarkAdd,
                                active = inWatchlist,
                                onClick = onToggleWatchlist,
                            )
                            TvDetailActionButton(
                                label = if (movieWatched) "Watched" else "Mark Watched",
                                icon = if (movieWatched) Icons.Default.CheckCircle else Icons.Default.Visibility,
                                active = movieWatched,
                                onClick = {
                                    val next = !movieWatched
                                    movieWatched = next
                                    movieScope.launch {
                                        api.markWatched("movie", movie.id.toString(), watched = next)
                                    }
                                },
                            )
                            trailerAction?.let { play ->
                                TvDetailActionButton(label = "Trailer", icon = Icons.Default.Theaters, onClick = play)
                            }
                            TvDetailActionButton(
                                label = "Watch Party",
                                icon = Icons.Default.Group,
                                onClick = onStartWatchParty,
                            )
                            // send to a phone, info and report live behind one ⋯
                            val openContext = LocalMediaContextMenu.current
                            TvDetailIconAction(
                                icon = Icons.Default.MoreHoriz,
                                contentDescription = "More actions",
                                onClick = {
                                    openContext(
                                        MediaContextItem(
                                            itemType = "movie",
                                            itemId = movie.id.toString(),
                                            title = movie.title,
                                            subtitle = movie.year?.toString() ?: "",
                                            artworkUrl = posterUrl,
                                            isVideo = true,
                                            actionsOnly = true,
                                            onReport = onReportIssue,
                                        ),
                                    )
                                },
                            )
                        }
                    }

                    // Framed Key Art Poster Showcase on the right (clears top-right clock cleanly)
                    Box(
                        modifier = Modifier
                            .padding(top = 36.dp)
                            .width(126.dp)
                            .height(189.dp)
                            .shadow(22.dp, RoundedCornerShape(14.dp), ambientColor = Color.Black, spotColor = Color.Black)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp)),
                    ) {
                        SoulSyncArtwork(
                            url = posterUrl,
                            contentDescription = movie.title,
                            fallbackIcon = Icons.Default.Movie,
                            maxPx = 600,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            // 2. Cast & Crew Showcase
            if (movie.cast.isNotEmpty()) {
                item(key = "cast") {
                    TvDetailCastShelf(
                        title = "Cast & Characters",
                        cast = movie.cast.take(18),
                        api = api,
                        rowBringIntoView = rowBringIntoView,
                        onPersonClick = { p ->
                            p.tmdbId?.let { onNavigate(PlayerDestination.PersonDetail(it, p.name)) }
                        },
                    )
                }
            }

            // 3. About This Film — Rich Data Bento Grid
            item(key = "facts") {
                val facts = buildList {
                    movie.studio?.takeIf { it.isNotBlank() }?.let { add("Studio" to it) }
                    movie.year?.let { add("Release Year" to it.toString()) }
                    fmtDetailRuntime(movie.runtimeMinutes)?.let { add("Runtime" to it) }
                    movie.contentRating?.takeIf { it.isNotBlank() }?.let { add("Rated" to it) }
                    movie.rating?.takeIf { it > 0.0 }?.let { add("TMDB Score" to "★ ${"%.1f".format(it)} / 10") }
                    extras?.collection?.name?.takeIf { it.isNotBlank() }?.let { add("Franchise" to it) }
                    if (directors.isNotEmpty()) add("Director" to directors.joinToString(", ") { it.name })
                }
                if (facts.isNotEmpty()) {
                    TvDetailFactsBento(
                        title = "About This Film",
                        facts = facts,
                        keywords = extras?.keywords.orEmpty().take(10),
                        onKeywordClick = { kw -> onNavigate(PlayerDestination.SearchQuery(kw)) },
                    )
                }
            }

            // 3b. Library-Only Discovery Rails ("More by Director", "More with Actor", "More from Studio")
            val ownedDiscoveryRails = discoveryRails.mapNotNull { rail ->
                val ownedOnly = rail.items.filter { it.libraryId != null }
                if (ownedOnly.size >= 2) rail.copy(items = ownedOnly) else null
            }
            ownedDiscoveryRails.forEach { rail ->
                item(key = "disc-${rail.key}") {
                    TvDetailOwnedDiscoveryShelf(
                        rail = rail,
                        rowBringIntoView = rowBringIntoView,
                        onOpenItem = { item ->
                            val libId = item.libraryId ?: return@TvDetailOwnedDiscoveryShelf
                            if (item.kind == "movie") onNavigate(PlayerDestination.MovieDetail(libId))
                            else onNavigate(PlayerDestination.ShowDetail(libId))
                        },
                    )
                }
            }

            // 4. Franchise Collection Rail (if part of a TMDB franchise)
            val franchise = extras?.collection
            if (franchise != null && franchise.items.size > 1) {
                item(key = "franchise") {
                    TvDetailExtraTitlesShelf(
                        title = franchise.name ?: "Franchise Collection",
                        subtitle = "${franchise.items.size} films in franchise",
                        items = franchise.items,
                        kind = "movie",
                        api = api,
                        rowBringIntoView = rowBringIntoView,
                        onOpenOwned = { id -> onNavigate(PlayerDestination.MovieDetail(id)) },
                        onRequestUnowned = onRequestUnowned,
                    )
                }
            }

            // 5. Recommended & Similar Films
            if (similarList.isNotEmpty()) {
                item(key = "similar") {
                    TvDetailExtraTitlesShelf(
                        title = "More Like This",
                        subtitle = "Recommended & similar",
                        items = similarList,
                        kind = "movie",
                        api = api,
                        rowBringIntoView = rowBringIntoView,
                        onOpenOwned = { id -> onNavigate(PlayerDestination.MovieDetail(id)) },
                        onRequestUnowned = onRequestUnowned,
                    )
                }
            }
        }
        }

        // Top-right Live Clock + Mini Music Player
        TvDetailTopRightHud(coordinator = coordinator, listState = listState, modifier = Modifier.align(Alignment.TopEnd))
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun TvCinemaShowDetail(
    show: ShowDetail,
    extras: TitleExtras?,
    discoveryRails: List<DiscoveryRail> = emptyList(),
    inWatchlist: Boolean,
    initialSeason: Int?,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onPlayEpisode: (DetailEpisode, Int) -> Unit,
    onOpenEpisodeDetail: (Int) -> Unit,
    onToggleWatchlist: () -> Unit,
    onStartWatchParty: () -> Unit,
    onReportIssue: () -> Unit,
    onNavigate: (PlayerDestination) -> Unit,
    onRequestUnowned: (ExtraTitle) -> Unit,
) {
    val context = LocalContext.current
    val imageLoader = LocalSoulSyncImageLoader.current
    val density = LocalDensity.current
    val trailerAction = rememberTrailerAction(extras?.trailer?.key)

    val posterUrl = api.artwork.showPoster(show.id, width = 600)
    val backdropUrl = if (show.hasBackdrop) api.artwork.showBackdrop(show.id, width = 1920) else posterUrl

    var logoUrl by remember(show.id) { mutableStateOf(api.artwork.resolve(show.logo)) }
    val showScope = rememberCoroutineScope()
    val epWatchedOverrides = remember(show.id) { mutableStateMapOf<Int, Boolean>() }
    var infoEpisode by remember(show.id) { mutableStateOf<Pair<DetailEpisode, Int>?>(null) }
    infoEpisode?.let { (ep, seasonNum) ->
        ItemInfoSheet(
            api = api,
            itemType = "episode",
            itemId = ep.id.toString(),
            fallbackTitle = ep.title ?: "Episode ${ep.episodeNumber}",
            fallbackSubtitle = "${show.title} · S${seasonNum}E${ep.episodeNumber}",
            fallbackArtwork = if (ep.hasStill) api.artwork.episodeStill(ep.id) else null,
            initialWatched = epWatchedOverrides[ep.id] ?: (ep.watched == true),
            onWatchedChanged = { epWatchedOverrides[ep.id] = it },
            onDismiss = { infoEpisode = null },
        )
    }
    var targetAmbient by remember(show.id) { mutableStateOf(Color(0xFF151326)) }

    val orderedSeasons = remember(show.seasons) {
        show.seasons.sortedBy { if (it.seasonNumber == 0) 9999 else it.seasonNumber }
    }
    fun isEpWatched(ep: DetailEpisode): Boolean = epWatchedOverrides[ep.id] ?: (ep.watched == true)
    val allShowEps = remember(orderedSeasons) { orderedSeasons.flatMap { it.episodes } }
    val showWatched = allShowEps.isNotEmpty() && allShowEps.all { isEpWatched(it) }
    var selectedSeasonNum by remember(show.id, initialSeason) {
        mutableIntStateOf(
            initialSeason?.takeIf { n -> orderedSeasons.any { it.seasonNumber == n } }
                ?: orderedSeasons.firstOrNull { it.seasonNumber > 0 }?.seasonNumber
                ?: orderedSeasons.firstOrNull()?.seasonNumber
                ?: 1,
        )
    }
    val activeSeason = orderedSeasons.firstOrNull { it.seasonNumber == selectedSeasonNum } ?: orderedSeasons.firstOrNull()
    val totalEpisodes = remember(show.seasons) { show.seasons.sumOf { it.episodes.size } }
    // the server's next up (resume the part-watched one, else the one after the last
    // watched), else the first unwatched owned episode
    val firstPlayable = remember(orderedSeasons, show.nextUp) {
        show.nextUp?.let { nu ->
            orderedSeasons.firstNotNullOfOrNull { s ->
                s.episodes.firstOrNull { ep ->
                    ep.owned && (ep.id == nu.episodeId ||
                        (s.seasonNumber == nu.seasonNumber && ep.episodeNumber == nu.episodeNumber))
                }?.let { s.seasonNumber to it }
            }
        } ?: orderedSeasons.firstNotNullOfOrNull { s ->
            s.episodes.firstOrNull { it.owned && it.watched != true }?.let { s.seasonNumber to it }
        } ?: orderedSeasons.firstNotNullOfOrNull { s ->
            s.episodes.firstOrNull { it.owned }?.let { s.seasonNumber to it }
        }
    }

    LaunchedEffect(show.id, backdropUrl) {
        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val req = ImageRequest.Builder(context)
                    .data(backdropUrl)
                    .size(48)
                    .allowHardware(false)
                    .build()
                val bmp = (imageLoader.execute(req).drawable as? BitmapDrawable)?.bitmap
                bmp?.let { extractCinemaAmbientColor(it) }
            }.getOrNull()
        }
        if (extracted != null) targetAmbient = extracted

        val tmdbId = HomeWarmCache.catalog.shows.firstOrNull { it.id == show.id }?.tmdbId
        if (tmdbId != null) {
            val lk = "show:$tmdbId"
            val cached = HomeWarmCache.resolvedLogos[lk]
            if (!logoUrl.isNullOrBlank()) {
                // the page's own logo stands
            } else if (cached != null) {
                logoUrl = cached
            } else {
                (api.fetchLogos(listOf(lk)) as? MusicApiResult.Success)?.data?.get(lk)?.let { raw ->
                    api.artwork.resolve(raw)?.let { resolved ->
                        HomeWarmCache.resolvedLogos[lk] = resolved
                        logoUrl = resolved
                    }
                }
            }
        }
    }

    val animatedAmbient by animateColorAsState(
        targetValue = targetAmbient,
        animationSpec = tween(480, easing = FastOutSlowInEasing),
        label = "tvShowDetailAmbient",
    )

    val playFocus = remember { FocusRequester() }
    LaunchedEffect(show.id) {
        delay(80L)
        runCatching { playFocus.requestFocus() }
    }

    val creators = remember(show.crew) {
        show.crew.filter {
            it.job.contains("Creator", ignoreCase = true) ||
                it.job.contains("Executive Producer", ignoreCase = true) ||
                it.job.equals("Director", ignoreCase = true)
        }.distinctBy { it.name }.take(3)
    }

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

    val verticalBringIntoView = remember(density) {
        val topPad = with(density) { 24.dp.toPx() }
        val bottomPad = with(density) { 32.dp.toPx() }
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                if (containerSize <= 0f) return 0f
                return when {
                    offset < topPad -> offset - topPad
                    offset + size > containerSize - bottomPad -> (offset + size) - (containerSize - bottomPad)
                    else -> 0f
                }
            }
        }
    }

    val similarList = remember(extras) {
        (extras?.recommendations.orEmpty() + extras?.similar.orEmpty()).distinctBy { it.tmdbId }.take(18)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(animatedAmbient),
    ) {
        // Feathered full-bleed backdrop
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(backdropUrl)
                .size(1920, 1080)
                .precision(Precision.INEXACT)
                .crossfade(true)
                .build(),
            imageLoader = imageLoader,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.78f)
                .fillMaxHeight(0.74f),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to animatedAmbient,
                        0.38f to animatedAmbient.copy(alpha = 0.94f),
                        0.60f to animatedAmbient.copy(alpha = 0.45f),
                        0.82f to Color.Transparent,
                        1.0f to Color.Transparent,
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.18f),
                        0.45f to Color.Transparent,
                        0.68f to animatedAmbient.copy(alpha = 0.92f),
                        0.80f to animatedAmbient,
                        1.0f to Color.Black.copy(alpha = 0.28f),
                    ),
                ),
        )

        val listState = rememberLazyListState()
        var heroHasFocus by remember { mutableStateOf(false) }
        var heroFocusTick by remember { mutableIntStateOf(0) }
        LaunchedEffect(heroFocusTick) {
            if (heroFocusTick > 0) {
                delay(60L)
                if (heroHasFocus && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
                    listState.animateScrollToItem(0, 0)
                }
                delay(140L)
                if (heroHasFocus && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
                    listState.animateScrollToItem(0, 0)
                }
            }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides verticalBringIntoView) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 28.dp, bottom = 52.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Theatrical Hero Stage
            item(key = "hero") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged {
                            heroHasFocus = it.hasFocus
                            if (it.hasFocus) heroFocusTick++
                        }
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                                heroFocusTick++
                            }
                            false
                        }
                        .padding(start = 78.dp, end = 36.dp),
                    horizontalArrangement = Arrangement.spacedBy(32.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (!logoUrl.isNullOrBlank()) {
                            SubcomposeAsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(logoUrl)
                                    .size(960)
                                    .precision(Precision.INEXACT)
                                    .crossfade(true)
                                    .build(),
                                imageLoader = imageLoader,
                                contentDescription = show.title,
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.BottomStart,
                                modifier = Modifier
                                    .fillMaxWidth(0.78f)
                                    .height(74.dp),
                                error = {
                                    Text(
                                        text = show.title,
                                        color = Color.White,
                                        fontSize = 28.sp,
                                        lineHeight = 40.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = (-0.7).sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        } else {
                            Text(
                                text = show.title,
                                color = Color.White,
                                fontSize = 28.sp,
                                lineHeight = 40.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.7).sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (!show.tagline.isNullOrBlank()) {
                            Text(
                                text = "“${show.tagline}”",
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = 15.sp,
                                fontStyle = FontStyle.Italic,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            val meta = listOfNotNull(
                                show.year?.toString(),
                                "${orderedSeasons.size} ${if (orderedSeasons.size == 1) "Season" else "Seasons"}",
                                if (totalEpisodes > 0) "$totalEpisodes Episodes" else null,
                                show.network?.takeIf { it.isNotBlank() },
                            ).joinToString("  ·  ")
                            if (meta.isNotBlank()) {
                                Text(
                                    text = meta,
                                    color = Color.White.copy(alpha = 0.88f),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            if (show.rating != null && show.rating!! > 0.0) {
                                Text(
                                    text = "★ ${"%.1f".format(show.rating)}",
                                    color = Color(0xFFFBBF24),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            }
                            if (!show.contentRating.isNullOrBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                                        .padding(horizontal = 6.dp, vertical = 1.dp),
                                ) {
                                    Text(show.contentRating!!, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        if (show.genres.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                show.genres.take(5).forEach { g ->
                                    TvClickableTagChip(
                                        label = g,
                                        onClick = { onNavigate(PlayerDestination.SearchQuery(g)) },
                                    )
                                }
                            }
                        }

                        if (!show.overview.isNullOrBlank()) {
                            Text(
                                text = show.overview!!,
                                color = Color.White.copy(alpha = 0.88f),
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (creators.isNotEmpty()) {
                            Text(
                                text = "Created & Produced by ${creators.joinToString(", ") { it.name }}",
                                color = Color.White.copy(alpha = 0.62f),
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (firstPlayable != null) {
                                val (sNum, ep) = firstPlayable
                                TvDetailActionButton(
                                    label = (if (show.nextUp?.resume == true && show.nextUp?.episodeNumber == ep.episodeNumber &&
                                        show.nextUp?.seasonNumber == sNum) "Resume" else "Play") + " S${sNum} E${ep.episodeNumber}",
                                    icon = Icons.Default.PlayArrow,
                                    primary = true,
                                    modifier = Modifier.focusRequester(playFocus),
                                    onClick = { onPlayEpisode(ep, sNum) },
                                )
                            }
                            TvDetailActionButton(
                                label = if (inWatchlist) "In Watchlist" else "Watchlist",
                                icon = if (inWatchlist) Icons.Default.BookmarkAdded else Icons.Default.BookmarkAdd,
                                active = inWatchlist,
                                modifier = if (firstPlayable == null) Modifier.focusRequester(playFocus) else Modifier,
                                onClick = onToggleWatchlist,
                            )
                            TvDetailActionButton(
                                label = if (showWatched) "Watched" else "Mark Watched",
                                icon = if (showWatched) Icons.Default.CheckCircle else Icons.Default.Visibility,
                                active = showWatched,
                                onClick = {
                                    val next = !showWatched
                                    allShowEps.forEach { epWatchedOverrides[it.id] = next }
                                    showScope.launch {
                                        api.markWatched("show", show.id.toString(), watched = next)
                                    }
                                },
                            )
                            trailerAction?.let { play ->
                                TvDetailActionButton(label = "Trailer", icon = Icons.Default.Theaters, onClick = play)
                            }
                            TvDetailActionButton(
                                label = "Watch Party",
                                icon = Icons.Default.Group,
                                onClick = onStartWatchParty,
                            )
                            // send to a phone, info and report live behind one ⋯
                            val openContext = LocalMediaContextMenu.current
                            TvDetailIconAction(
                                icon = Icons.Default.MoreHoriz,
                                contentDescription = "More actions",
                                onClick = {
                                    openContext(
                                        MediaContextItem(
                                            itemType = "show",
                                            itemId = show.id.toString(),
                                            title = show.title,
                                            artworkUrl = posterUrl,
                                            isVideo = true,
                                            owned = firstPlayable != null,
                                            actionsOnly = true,
                                            groupTitle = show.title,
                                            onReport = onReportIssue,
                                        ),
                                    )
                                },
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .padding(top = 36.dp)
                            .width(126.dp)
                            .height(189.dp)
                            .shadow(22.dp, RoundedCornerShape(14.dp), ambientColor = Color.Black, spotColor = Color.Black)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp)),
                    ) {
                        SoulSyncArtwork(
                            url = posterUrl,
                            contentDescription = show.title,
                            fallbackIcon = Icons.Default.Tv,
                            maxPx = 600,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            // 2. Interactive Season Selector + Large 16:9 Episode Cards
            if (orderedSeasons.isNotEmpty()) {
                item(key = "seasons-episodes") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides rowBringIntoView) {
                            LazyRow(
                                contentPadding = PaddingValues(start = 78.dp, end = 36.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(orderedSeasons, key = { it.seasonNumber }) { s ->
                                    val lbl = if (s.seasonNumber == 0) "Specials" else "Season ${s.seasonNumber}"
                                    val countTxt = if (s.episodes.isNotEmpty()) " · ${s.episodes.size}" else ""
                                    TvCinemaPillTab(
                                        label = "$lbl$countTxt",
                                        selected = s.seasonNumber == selectedSeasonNum,
                                        onClick = { selectedSeasonNum = s.seasonNumber },
                                    )
                                }
                                activeSeason?.takeIf { it.id > 0 && it.episodes.isNotEmpty() }?.let { s ->
                                    item(key = "season-watched-toggle-${s.id}") {
                                        val sWatched = s.episodes.all { isEpWatched(it) }
                                        TvCinemaPillTab(
                                            label = if (sWatched) "✓ Season Watched" else "Mark Season Watched",
                                            selected = sWatched,
                                            onClick = {
                                                val next = !sWatched
                                                s.episodes.forEach { epWatchedOverrides[it.id] = next }
                                                showScope.launch {
                                                    api.markWatched("season", s.id.toString(), watched = next)
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        val eps = activeSeason?.episodes.orEmpty()
                        if (eps.isNotEmpty()) {
                            CompositionLocalProvider(LocalBringIntoViewSpec provides rowBringIntoView) {
                                LazyRow(
                                    contentPadding = PaddingValues(start = 78.dp, end = 36.dp),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    items(eps, key = { it.id }) { ep ->
                                        TvDetailEpisodeCard(
                                            ep = ep.copy(watched = isEpWatched(ep)),
                                            seasonNum = activeSeason?.seasonNumber ?: 1,
                                            stillUrl = if (ep.hasStill) api.artwork.episodeStill(ep.id, width = 780) else backdropUrl,
                                            onClick = { onOpenEpisodeDetail(ep.id) },
                                            // hold select for the episode's info & quick Mark Watched
                                            onLongClick = { infoEpisode = ep to (activeSeason?.seasonNumber ?: 1) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Cast Showcase
            if (show.cast.isNotEmpty()) {
                item(key = "cast") {
                    TvDetailCastShelf(
                        title = "Series Cast",
                        cast = show.cast.take(18),
                        api = api,
                        rowBringIntoView = rowBringIntoView,
                        onPersonClick = { p ->
                            p.tmdbId?.let { onNavigate(PlayerDestination.PersonDetail(it, p.name)) }
                        },
                    )
                }
            }

            // 4. About This Series — Bento Fact Grid
            item(key = "facts") {
                val facts = buildList {
                    show.network?.takeIf { it.isNotBlank() }?.let { add("Network" to it) }
                    show.year?.let { add("First Aired" to it.toString()) }
                    add("Seasons" to "${orderedSeasons.size}")
                    if (totalEpisodes > 0) add("Episodes" to "$totalEpisodes")
                    show.contentRating?.takeIf { it.isNotBlank() }?.let { add("Rated" to it) }
                    show.rating?.takeIf { it > 0.0 }?.let { add("TMDB Score" to "★ ${"%.1f".format(it)} / 10") }
                }
                if (facts.isNotEmpty()) {
                    TvDetailFactsBento(
                        title = "About This Series",
                        facts = facts,
                        keywords = extras?.keywords.orEmpty().take(10),
                        onKeywordClick = { kw -> onNavigate(PlayerDestination.SearchQuery(kw)) },
                    )
                }
            }

            // 4b. Library-Only Discovery Rails ("More with Actor", "More from Network", "More by Creator")
            val ownedShowRails = discoveryRails.mapNotNull { rail ->
                val ownedOnly = rail.items.filter { it.libraryId != null }
                if (ownedOnly.size >= 2) rail.copy(items = ownedOnly) else null
            }
            ownedShowRails.forEach { rail ->
                item(key = "disc-${rail.key}") {
                    TvDetailOwnedDiscoveryShelf(
                        rail = rail,
                        rowBringIntoView = rowBringIntoView,
                        onOpenItem = { item ->
                            val libId = item.libraryId ?: return@TvDetailOwnedDiscoveryShelf
                            if (item.kind == "movie") onNavigate(PlayerDestination.MovieDetail(libId))
                            else onNavigate(PlayerDestination.ShowDetail(libId))
                        },
                    )
                }
            }

            // 5. Recommended & Similar Shows
            if (similarList.isNotEmpty()) {
                item(key = "similar") {
                    TvDetailExtraTitlesShelf(
                        title = "More Like This",
                        subtitle = "Recommended & similar series",
                        items = similarList,
                        kind = "show",
                        api = api,
                        rowBringIntoView = rowBringIntoView,
                        onOpenOwned = { id -> onNavigate(PlayerDestination.ShowDetail(id)) },
                        onRequestUnowned = onRequestUnowned,
                    )
                }
            }
        }
        }

        TvDetailTopRightHud(coordinator = coordinator, listState = listState, modifier = Modifier.align(Alignment.TopEnd))
    }
}

@Composable
private fun TvDetailTopRightHud(
    coordinator: PlaybackCoordinator,
    /** the page's list: the clock fades once it scrolls, or it sat on the poster (the music player stays) */
    listState: androidx.compose.foundation.lazy.LazyListState? = null,
    modifier: Modifier = Modifier,
) {
    val atTop by remember(listState) {
        derivedStateOf { listState == null || (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 24) }
    }
    val hudAlpha by animateFloatAsState(if (atTop) 1f else 0f, tween(200), label = "hudAlpha")
    var clockText by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        while (true) {
            clockText = fmt.format(Date())
            delay(15_000L)
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.padding(top = 16.dp, end = 24.dp),
    ) {
        val activeAudio = coordinator.activeItem
        if (activeAudio != null && !activeAudio.isVideo) {
            TvTopRightMiniPlayer(coordinator = coordinator, item = activeAudio)
        }
        // only the clock fades; the music player stays reachable
        if (clockText.isNotBlank() && hudAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .graphicsLayer { alpha = hudAlpha }
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.36f))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(clockText, color = Color.White.copy(alpha = 0.92f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun TvDetailActionButton(
    label: String,
    icon: ImageVector,
    primary: Boolean = false,
    active: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = tween(160, easing = FastOutSlowInEasing),
        label = "tvActScale",
    )
    val bg by animateColorAsState(
        targetValue = when {
            primary && focused -> SoulSyncColors.Accent
            primary -> Color.White
            focused -> Color.White
            active -> SoulSyncColors.Accent.copy(alpha = 0.28f)
            else -> Color.Black.copy(alpha = 0.42f)
        },
        animationSpec = tween(150),
        label = "tvActBg",
    )
    val fg by animateColorAsState(
        targetValue = when {
            primary && focused -> Color.White
            primary -> Color(0xFF0B0D14)
            focused -> Color(0xFF0B0D14)
            else -> Color.White
        },
        animationSpec = tween(150),
        label = "tvActFg",
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
            .height(34.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(bg)
            .then(
                if (primary || focused) Modifier
                else Modifier.border(
                    1.dp,
                    if (active) SoulSyncColors.AccentLight.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.18f),
                    CircleShape,
                ),
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp),
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
        Text(label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun TvDetailIconAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.08f else 1f,
        animationSpec = tween(160),
        label = "tvIconActScale",
    )
    Box(
        modifier = Modifier
            .size(34.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(if (focused) Color.White else Color.Black.copy(alpha = 0.42f))
            .then(
                if (focused) Modifier
                else Modifier.border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape),
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (focused) Color(0xFF0B0D14) else Color.White,
            modifier = Modifier.size(16.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvDetailEpisodeCard(
    ep: DetailEpisode,
    seasonNum: Int,
    stillUrl: String?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    /** the episode whose page this is (the episode page's season row) */
    isCurrent: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.045f else 1f,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "tvEpScale",
    )
    // have it / aired but missing / not aired yet: each reads differently at a glance
    val state = remember(ep.owned, ep.airDate) { episodeState(ep) }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .width(216.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            // the rim on the picture shows focus; the default highlight greyed the whole card
            .combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(122.dp)
                .then(
                    if (focused) Modifier.shadow(16.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
                    else Modifier,
                )
                .clip(shape)
                .background(Color(0xFF141622))
                .then(
                    when {
                        focused -> Modifier.border(2.5.dp, Color.White, shape)
                        isCurrent -> Modifier.border(2.dp, SoulSyncColors.AccentLight.copy(alpha = 0.85f), shape)
                        else -> Modifier.border(1.dp, Color.White.copy(alpha = 0.12f), shape)
                    },
                ),
        ) {
            SoulSyncArtwork(
                url = stillUrl,
                contentDescription = ep.title ?: "Episode ${ep.episodeNumber}",
                fallbackIcon = Icons.Default.Tv,
                maxPx = 640,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(
                        when (state) {
                            EpisodeState.OWNED -> 1f
                            EpisodeState.MISSING -> 0.45f
                            EpisodeState.UPCOMING -> 0.28f
                        },
                    ),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.25f), Color.Transparent, Color.Black.copy(alpha = 0.65f))),
                    ),
            )
            // Episode number badge top-left
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text("S${seasonNum}·E${ep.episodeNumber}", color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
            }
            // Resolution + Watched badge top-right
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
            ) {
                if (!ep.resolution.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.Black.copy(alpha = 0.72f))
                            .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    ) {
                        Text(ep.resolution!!, color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
                if (ep.watched == true) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF22C55E)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.Check, contentDescription = "Watched", tint = Color.White, modifier = Modifier.size(13.dp))
                    }
                }
            }
            // Runtime + Rating bottom-right
            val subBadge = listOfNotNull(
                ep.runtimeMinutes?.takeIf { it > 0 }?.let { "${it}m" },
                ep.rating?.takeIf { it > 0.0 }?.let { "★ ${"%.1f".format(it)}" },
            ).joinToString(" · ")
            if (subBadge.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(subBadge, color = Color.White.copy(alpha = 0.92f), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            // what you have: nothing on an owned one, a tag on the rest
            val tag: Pair<String, Color>? = when {
                state == EpisodeState.UPCOMING ->
                    (prettyEpisodeDay(ep.airDate)?.let { "Airs $it" } ?: "Not aired yet") to Color(0xFF60A5FA)
                state == EpisodeState.MISSING -> "Missing" to Color(0xFFF59E0B)
                isCurrent -> "Viewing" to SoulSyncColors.AccentLight
                else -> null
            }
            if (tag != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .border(1.dp, tag.second.copy(alpha = 0.85f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(tag.first, color = tag.second, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
        Text(
            text = ep.title?.takeIf { it.isNotBlank() } ?: "Episode ${ep.episodeNumber}",
            color = if (state == EpisodeState.OWNED) Color.White else Color.White.copy(alpha = 0.72f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // the date on every card: aired, or when it airs
        val day = prettyEpisodeDay(ep.airDate)
        Text(
            text = when (state) {
                EpisodeState.UPCOMING -> day?.let { "Airs $it" } ?: "Air date not announced"
                EpisodeState.MISSING -> listOfNotNull(day, "not in your library").joinToString(" · ")
                EpisodeState.OWNED -> day ?: "Air date unknown"
            },
            color = when (state) {
                EpisodeState.UPCOMING -> Color(0xFF93C5FD)
                EpisodeState.MISSING -> Color(0xFFFCD34D)
                EpisodeState.OWNED -> Color.White.copy(alpha = 0.6f)
            },
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // two lines kept even without a synopsis, so a row of cards lines up
        Text(
            text = ep.overview?.takeIf { it.isNotBlank() } ?: "",
            color = Color.White.copy(alpha = 0.68f),
            fontSize = 11.5.sp,
            lineHeight = 16.sp,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private enum class EpisodeState { OWNED, MISSING, UPCOMING }

/** owned; aired and missing; or not aired yet (no date and not owned counts as not aired) */
private fun episodeState(ep: DetailEpisode): EpisodeState {
    if (ep.owned) return EpisodeState.OWNED
    val aired = episodeDate(ep.airDate) ?: return EpisodeState.UPCOMING
    return if (aired.isAfter(java.time.LocalDate.now())) EpisodeState.UPCOMING else EpisodeState.MISSING
}

private fun episodeDate(raw: String?): java.time.LocalDate? =
    raw?.trim()?.take(10)?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }

/** "2026-11-22" reads "Nov 22, 2026" */
private fun prettyEpisodeDay(raw: String?): String? =
    episodeDate(raw)?.format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy", java.util.Locale.US))

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvDetailCastShelf(
    title: String,
    cast: List<CastMember>,
    api: PlayerApiClient,
    rowBringIntoView: BringIntoViewSpec,
    onPersonClick: (CastMember) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 78.dp),
        )
        CompositionLocalProvider(LocalBringIntoViewSpec provides rowBringIntoView) {
            LazyRow(
                contentPadding = PaddingValues(start = 78.dp, end = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(cast, key = { i, c -> "${c.tmdbId ?: i}-${c.name}" }) { _, person ->
                    var focused by remember { mutableStateOf(false) }
                    val scale by animateFloatAsState(
                        targetValue = if (focused) 1.06f else 1f,
                        animationSpec = tween(160),
                        label = "castScale",
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(104.dp)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                            .onFocusChanged { focused = it.isFocused || it.hasFocus }
                            // the ring on the photo shows focus; the default highlight
                            // drew a grey square round the whole column
                            .clickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null,
                            ) { onPersonClick(person) },
                    ) {
                        Box(
                            modifier = Modifier
                                .size(86.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                                .then(
                                    if (focused) Modifier.border(2.5.dp, Color.White, CircleShape)
                                    else Modifier.border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape),
                                ),
                        ) {
                            SoulSyncArtwork(
                                url = api.artwork.resolve(person.photo),
                                contentDescription = person.name,
                                fallbackIcon = Icons.Default.Person,
                                maxPx = 280,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Spacer(modifier = Modifier.height(7.dp))
                        Text(
                            text = person.name,
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!person.character.isNullOrBlank()) {
                            Text(
                                text = person.character!!,
                                color = Color.White.copy(alpha = 0.62f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvDetailFactsBento(
    title: String,
    facts: List<Pair<String, String>>,
    keywords: List<String>,
    onKeywordClick: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 78.dp, end = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            facts.forEach { (k, v) ->
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.34f))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = k.uppercase(),
                        color = Color.White.copy(alpha = 0.52f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp,
                    )
                    Text(
                        text = v,
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        if (keywords.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                keywords.forEach { kw ->
                    TvClickableTagChip(
                        label = "#$kw",
                        onClick = { onKeywordClick(kw) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TvClickableTagChip(
    label: String,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = tween(150),
        label = "tagChipScale",
    )
    Box(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.10f))
            .border(
                1.dp,
                if (focused) Color.White else Color.White.copy(alpha = 0.18f),
                CircleShape,
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            color = if (focused) Color(0xFF0B0D14) else Color.White.copy(alpha = 0.88f),
            fontSize = 11.5.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvDetailOwnedDiscoveryShelf(
    rail: DiscoveryRail,
    rowBringIntoView: BringIntoViewSpec,
    onOpenItem: (DiscoveryCardItem) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 78.dp),
        ) {
            Text(rail.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text("· In Your Library", color = Color.White.copy(alpha = 0.52f), fontSize = 12.sp)
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides rowBringIntoView) {
            LazyRow(
                contentPadding = PaddingValues(start = 78.dp, end = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(rail.items, key = { it.key }) { item ->
                    var focused by remember { mutableStateOf(false) }
                    val scale by animateFloatAsState(
                        targetValue = if (focused) 1.06f else 1f,
                        animationSpec = tween(170),
                        label = "ownedDiscScale",
                    )
                    val shape = RoundedCornerShape(11.dp)
                    Column(
                        modifier = Modifier
                            .width(126.dp)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                            .onFocusChanged { focused = it.isFocused || it.hasFocus }
                            .clickable { onOpenItem(item) },
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(188.dp)
                                .clip(shape)
                                .background(Color(0xFF141622))
                                .then(
                                    if (focused) Modifier.border(2.5.dp, Color.White, shape)
                                    else Modifier.border(1.dp, Color.White.copy(alpha = 0.10f), shape),
                                ),
                        ) {
                            SoulSyncArtwork(
                                url = item.artworkUrl,
                                contentDescription = item.title,
                                fallbackIcon = if (item.kind == "movie") Icons.Default.Movie else Icons.Default.Tv,
                                maxPx = 500,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Text(
                            text = item.title,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvDetailExtraTitlesShelf(
    title: String,
    subtitle: String?,
    items: List<ExtraTitle>,
    kind: String,
    api: PlayerApiClient,
    rowBringIntoView: BringIntoViewSpec,
    onOpenOwned: (Int) -> Unit,
    onRequestUnowned: (ExtraTitle) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 78.dp),
        ) {
            Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            if (!subtitle.isNullOrBlank()) {
                Text("· $subtitle", color = Color.White.copy(alpha = 0.55f), fontSize = 12.5.sp)
            }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides rowBringIntoView) {
            LazyRow(
                contentPadding = PaddingValues(start = 78.dp, end = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(items, key = { "${kind}-${it.tmdbId}" }) { item ->
                    val ownedId = item.libraryId
                    val isOwned = ownedId != null
                    val art = if (isOwned) {
                        if (kind == "movie") api.artwork.moviePoster(ownedId!!, width = 500)
                        else api.artwork.showPoster(ownedId!!, width = 500)
                    } else {
                        api.artwork.resolve(item.poster)
                    }
                    var focused by remember { mutableStateOf(false) }
                    val scale by animateFloatAsState(
                        targetValue = if (focused) 1.06f else 1f,
                        animationSpec = tween(170),
                        label = "extraScale",
                    )
                    val shape = RoundedCornerShape(11.dp)
                    Column(
                        modifier = Modifier
                            .width(126.dp)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                            .onFocusChanged { focused = it.isFocused || it.hasFocus }
                            .clickable {
                                if (ownedId != null) {
                                    onOpenOwned(ownedId)
                                } else {
                                    onRequestUnowned(item)
                                }
                            },
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(188.dp)
                                .clip(shape)
                                .background(Color(0xFF141622))
                                .then(
                                    if (focused) Modifier.border(2.5.dp, Color.White, shape)
                                    else Modifier.border(1.dp, Color.White.copy(alpha = 0.10f), shape),
                                ),
                        ) {
                            SoulSyncArtwork(
                                url = art,
                                contentDescription = item.title,
                                fallbackIcon = if (kind == "movie") Icons.Default.Movie else Icons.Default.Tv,
                                maxPx = 500,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .alpha(if (isOwned) 1f else 0.65f),
                            )
                            LibraryCornerBadge(
                                inLibrary = isOwned,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp),
                            )
                        }
                        Text(
                            text = item.title,
                            color = if (isOwned) Color.White else Color.White.copy(alpha = 0.72f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun TvCinemaEpisodeDetail(
    show: ShowDetail,
    season: DetailSeason,
    ep: DetailEpisode,
    prev: Pair<DetailSeason, DetailEpisode>?,
    next: Pair<DetailSeason, DetailEpisode>?,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    onPlayEpisode: (Int, DetailEpisode) -> Unit,
) {
    val context = LocalContext.current
    val imageLoader = LocalSoulSyncImageLoader.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val playFocus = remember { FocusRequester() }
    val backdropUrl = if (ep.hasStill) {
        api.artwork.episodeStill(ep.id, width = 1280)
    } else if (show.hasBackdrop) {
        api.artwork.showBackdrop(show.id, width = 1280)
    } else {
        api.artwork.showPoster(show.id, width = 780)
    }
    val seasonPosterUrl = if (season.hasPoster) {
        api.artwork.seasonPoster(season.id, width = 500)
    } else {
        api.artwork.showPoster(show.id, width = 500)
    }
    var targetAmbient by remember(show.id, ep.id) { mutableStateOf(Color(0xFF151326)) }
    val ambient by animateColorAsState(targetAmbient, tween(520), label = "tvEpAmbient")
    LaunchedEffect(backdropUrl) {
        val color = withContext(Dispatchers.IO) {
            runCatching {
                val req = ImageRequest.Builder(context)
                    .data(backdropUrl)
                    .size(96)
                    .allowHardware(false)
                    .build()
                val bmp = (imageLoader.execute(req).drawable as? BitmapDrawable)?.bitmap
                bmp?.let { extractCinemaAmbientColor(it) }
            }.getOrNull()
        }
        if (color != null) targetAmbient = color
    }
    LaunchedEffect(ep.id) {
        delay(90L)
        runCatching { playFocus.requestFocus() }
    }

    val code = "S${season.seasonNumber.toString().padStart(2, '0')} · E${ep.episodeNumber.toString().padStart(2, '0')}"
    val seasonLabel = season.title ?: if (season.seasonNumber == 0) "Specials" else "Season ${season.seasonNumber}"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ambient),
    ) {
        // 1. Feathered HD backdrop anchored top-right (same cinema language as TvCinemaShowDetail)
        AsyncImage(
            model = backdropUrl,
            imageLoader = imageLoader,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.76f)
                .fillMaxHeight(0.72f),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to ambient,
                        0.36f to ambient.copy(alpha = 0.92f),
                        0.66f to ambient.copy(alpha = 0.28f),
                        1.0f to Color.Transparent,
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.16f),
                        0.48f to ambient.copy(alpha = 0.72f),
                        0.76f to Color(0xFF0A0C16),
                        1.0f to Color(0xFF080A12),
                    ),
                ),
        )

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 36.dp, bottom = 42.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "ep-hero") {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged {
                            if (it.hasFocus) {
                                scope.launch { listState.animateScrollToItem(0, 0) }
                            }
                        }
                        .padding(start = 78.dp, end = 44.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(126.dp)
                            .height(189.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp)),
                    ) {
                        SoulSyncArtwork(
                            url = seasonPosterUrl,
                            contentDescription = show.title,
                            fallbackIcon = Icons.Default.Tv,
                            maxPx = 500,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = "${show.title.uppercase()}  ·  $seasonLabel  ·  $code",
                            color = SoulSyncColors.AccentLight,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp,
                        )
                        Text(
                            text = ep.title?.takeIf { it.isNotBlank() } ?: "Episode ${ep.episodeNumber}",
                            color = Color.White,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.ExtraBold,
                            lineHeight = 30.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            ep.airDate?.takeIf { it.isNotBlank() }?.let {
                                Text(prettyEpisodeDay(it) ?: it, color = Color.White.copy(alpha = 0.78f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            ep.runtimeMinutes?.takeIf { it > 0 }?.let {
                                Text("${it}m", color = Color.White.copy(alpha = 0.78f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            if (!ep.owned) {
                                Text("Not in library", color = SoulSyncColors.AccentLight, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (!ep.overview.isNullOrBlank()) {
                            Text(
                                text = ep.overview!!,
                                color = Color.White.copy(alpha = 0.84f),
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(0.86f),
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        var epWatched by remember(ep.id, ep.watched) { mutableStateOf(ep.watched == true) }
                        var showTmdbId by remember(show.id) {
                            mutableStateOf(HomeWarmCache.catalog.shows.firstOrNull { it.id == show.id }?.tmdbId)
                        }
                        var requestMode by remember(show.id, ep.id) { mutableStateOf("ask") }
                        var reqBusy by remember(ep.id) { mutableStateOf(false) }
                        var reqResult by remember(ep.id) { mutableStateOf<VideoRequestResult?>(null) }
                        var reqError by remember(ep.id) { mutableStateOf<String?>(null) }
                        LaunchedEffect(ep.id, ep.owned) {
                            if (!ep.owned) {
                                (api.fetchVideoRequestOptions() as? MusicApiResult.Success)?.let {
                                    requestMode = it.data.show
                                }
                                if (showTmdbId == null) {
                                    (api.fetchVideoCatalog() as? MusicApiResult.Success)?.let { cat ->
                                        showTmdbId = cat.data.shows.firstOrNull { it.id == show.id }?.tmdbId
                                    }
                                }
                            }
                        }
                        val tidVal = showTmdbId
                        val canRequest = !ep.owned && tidVal != null && tidVal > 0 &&
                            (requestMode == "download" || requestMode == "ask")
                        val reqDone = reqResult is VideoRequestResult.Got ||
                            reqResult is VideoRequestResult.Asked ||
                            reqResult is VideoRequestResult.OnTheWay ||
                            reqResult is VideoRequestResult.Owned
                        val reqLabel = when (val r = reqResult) {
                            VideoRequestResult.Got -> "Added to wishlist ✓"
                            is VideoRequestResult.Asked -> if (r.already) "Already requested ✓" else "Requested ✓"
                            VideoRequestResult.OnTheWay -> "On the way ✓"
                            VideoRequestResult.Owned -> "In library ✓"
                            else -> when {
                                reqBusy -> "Requesting…"
                                requestMode == "download" -> "Get Episode"
                                else -> "Request Episode"
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (ep.owned) {
                                TvDetailActionButton(
                                    label = "Play Episode",
                                    icon = Icons.Default.PlayArrow,
                                    primary = true,
                                    modifier = Modifier.focusRequester(playFocus),
                                    onClick = { onPlayEpisode(season.seasonNumber, ep) },
                                )
                            } else if (canRequest) {
                                TvDetailActionButton(
                                    label = reqLabel,
                                    icon = if (reqDone) Icons.Default.Check else Icons.Default.Download,
                                    primary = !reqDone,
                                    active = reqDone,
                                    modifier = Modifier.focusRequester(playFocus),
                                    onClick = {
                                        val tid = tidVal ?: return@TvDetailActionButton
                                        if (reqBusy || reqDone) return@TvDetailActionButton
                                        reqBusy = true
                                        reqError = null
                                        scope.launch {
                                            when (
                                                val res = api.requestVideoTitle(
                                                    kind = "episode",
                                                    tmdbId = tid,
                                                    title = show.title,
                                                    season = season.seasonNumber,
                                                    episode = ep.episodeNumber,
                                                    get = requestMode == "download",
                                                )
                                            ) {
                                                is MusicApiResult.Success -> {
                                                    reqResult = res.data
                                                    if (res.data is VideoRequestResult.Error) {
                                                        reqError = (res.data as VideoRequestResult.Error).message
                                                    }
                                                }
                                                MusicApiResult.DeviceRevoked -> Unit
                                                is MusicApiResult.Error -> reqError = res.message
                                            }
                                            reqBusy = false
                                        }
                                    },
                                )
                            } else {
                                TvDetailActionButton(
                                    label = "Not Available",
                                    icon = Icons.Default.Download,
                                    primary = false,
                                    modifier = Modifier.focusRequester(playFocus),
                                    onClick = {},
                                )
                            }
                            TvDetailActionButton(
                                label = if (epWatched) "Watched" else "Mark Watched",
                                icon = if (epWatched) Icons.Default.CheckCircle else Icons.Default.Visibility,
                                active = epWatched,
                                onClick = {
                                    val next = !epWatched
                                    epWatched = next
                                    scope.launch {
                                        api.markWatched("episode", ep.id.toString(), watched = next)
                                    }
                                },
                            )
                            TvDetailActionButton(
                                label = "Full Show",
                                icon = Icons.Default.Tv,
                                onClick = { onNavigate(PlayerDestination.ShowDetail(show.id)) },
                            )
                            if (prev != null) {
                                TvDetailActionButton(
                                    label = "Prev",
                                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                                    onClick = { onNavigate(PlayerDestination.EpisodeDetail(show.id, prev.second.id)) },
                                )
                            }
                            if (next != null) {
                                TvDetailActionButton(
                                    label = "Next",
                                    icon = Icons.Default.SkipNext,
                                    onClick = { onNavigate(PlayerDestination.EpisodeDetail(show.id, next.second.id)) },
                                )
                            }
                        }
                        if (!reqError.isNullOrBlank()) {
                            Text(
                                text = reqError!!,
                                color = Color(0xFFFCA5A5),
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (season.episodes.size > 1) {
                item(key = "ep-season-rail") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "More in $seasonLabel",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 78.dp),
                        )
                        LazyRow(
                            contentPadding = PaddingValues(start = 78.dp, end = 44.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(season.episodes.sortedBy { it.episodeNumber }, key = { it.id }) { other ->
                                val isCurrent = other.id == ep.id
                                // the same card as the show page: have it, missing, or not aired, with its date
                                TvDetailEpisodeCard(
                                    ep = other,
                                    seasonNum = season.seasonNumber,
                                    stillUrl = if (other.hasStill) api.artwork.episodeStill(other.id, width = 780) else seasonPosterUrl,
                                    isCurrent = isCurrent,
                                    onClick = {
                                        if (isCurrent && other.owned) {
                                            onPlayEpisode(season.seasonNumber, other)
                                        } else {
                                            onNavigate(PlayerDestination.EpisodeDetail(show.id, other.id))
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        TvDetailTopRightHud(
            coordinator = coordinator,
            listState = listState,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 18.dp, end = 24.dp),
        )
    }
}
