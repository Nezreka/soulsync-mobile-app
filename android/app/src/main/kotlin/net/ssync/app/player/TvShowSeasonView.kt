@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package net.ssync.app.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.DetailEpisode
import net.ssync.player.DetailPresentation
import net.ssync.player.DetailSeason
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.ShowDetail
import net.ssync.player.VideoRequestResult

/* the tv show page's two views, Plex's way: the show (hero, a row of season
   posters, cast...) and a season (the hero follows the focused episode, the
   episodes in a strip under it, that episode's buttons under the strip).
   no separate episode page on a tv: opening an episode lands on its season. */

internal fun seasonLabel(s: DetailSeason): String =
    s.title?.takeIf { it.isNotBlank() } ?: if (s.seasonNumber == 0) "Specials" else "Season ${s.seasonNumber}"

/** Show | Season 1 | Season 2 ... at the top of the page */
@Composable
internal fun TvShowTabs(
    seasons: List<DetailSeason>,
    selected: Int?,
    onSelect: (Int?) -> Unit,
    rowBringIntoView: BringIntoViewSpec,
    modifier: Modifier = Modifier,
    /** the top right the clock and music player take: the tabs stop short of it */
    endReserve: Dp = 0.dp,
) {
    // coming up from the episodes lands on the season you're in, not the nearest tab
    val selectedTab = remember { FocusRequester() }
    var selectedTabShown by remember { mutableStateOf(false) }
    val row = rememberLazyListState()
    var here by remember { mutableStateOf(false) }
    LaunchedEffect(selected, seasons.size, here) {
        // while the remote is on the tabs the row is where it takes it. when it's off them
        // again the season you're in is back in view (a page that opens passes over them too)
        if (here) return@LaunchedEffect
        // season 14 of 17 is past the end of the row: bring it in, or there's nothing to land on
        val at = if (selected == null) 0 else seasons.indexOfFirst { it.seasonNumber == selected } + 1
        withFrameNanos { }
        val seen = row.layoutInfo.visibleItemsInfo.firstOrNull { it.index == at }
        if (seen == null || seen.offset < 0 || seen.offset + seen.size > row.layoutInfo.viewportEndOffset) row.scrollToItem((at - 1).coerceAtLeast(0))
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides rowBringIntoView) {
        LazyRow(
            state = row,
            // capped like plex's: a show with 17 seasons filled the top of the
            // screen edge to edge, under the music player and the clock. the
            // rest scroll in as focus moves along
            modifier = modifier
                .padding(end = endReserve)
                .widthIn(max = 520.dp)
                .fadesWhileMore { row.canScrollForward }
                .onFocusChanged { here = it.hasFocus }
                .focusProperties { enter = { if (selectedTabShown) selectedTab else FocusRequester.Default } }
                .focusGroup(),
            contentPadding = PaddingValues(start = TvDetailGutter, end = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val mark: (Boolean) -> Unit = { selectedTabShown = it }
            item(key = "tab-show") { TvTab("Show", selected == null, selectedTab, mark) { onSelect(null) } }
            items(seasons, key = { "tab-${it.seasonNumber}" }) { s ->
                TvTab(seasonLabel(s), selected == s.seasonNumber, selectedTab, mark) { onSelect(s.seasonNumber) }
            }
        }
    }
}

/** the end of a row fades while there's more to come. cut off clean between two tabs it
 *  looked like the last season */
private fun Modifier.fadesWhileMore(more: () -> Boolean): Modifier = this
    .graphicsLayer { compositingStrategy = if (more()) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
    .drawWithContent {
        drawContent()
        if (more()) {
            val from = size.width - 56.dp.toPx()
            drawRect(
                Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = from, endX = size.width),
                topLeft = Offset(from, 0f),
                blendMode = BlendMode.DstIn,
            )
        }
    }

@Composable
private fun TvTab(label: String, selected: Boolean, whenSelected: FocusRequester, onSelectedShown: (Boolean) -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    if (selected) {
        // scrolled out of the row its requester isn't attached: then plain search has to do
        DisposableEffect(Unit) {
            onSelectedShown(true)
            onDispose { onSelectedShown(false) }
        }
    }
    Box(
        modifier = (if (selected) Modifier.focusRequester(whenSelected) else Modifier)
            .clip(CircleShape)
            .background(
                when {
                    focused -> Color.White
                    selected -> Color.White.copy(alpha = 0.16f)
                    else -> Color.Transparent
                },
            )
            .then(if (selected && !focused) Modifier.border(1.dp, Color.White.copy(alpha = 0.55f), CircleShape) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 5.dp),
    ) {
        Text(
            label,
            color = if (focused) SoulSyncColors.Ink else if (selected) Color.White else Color.White.copy(alpha = 0.66f),
            fontSize = 12.5.sp,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** "5 Seasons": a poster per season, select opens it */
@Composable
internal fun TvSeasonsShelf(
    show: ShowDetail,
    seasons: List<DetailSeason>,
    api: PlayerApiClient,
    isWatched: (DetailEpisode) -> Boolean,
    rowBringIntoView: BringIntoViewSpec,
    onOpen: (DetailSeason) -> Unit,
    /** a season's poster; null asks the library (a youtube channel's years bring their own) */
    posterOf: ((DetailSeason) -> String?)? = null,
    heading: String? = null,
    countWord: String = "Episode",
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // specials aren't a season: the facts line above counts without them, and
        // "11 Seasons" over "12 Seasons" read as a mistake (Dec 6)
        val numbered = seasons.count { it.seasonNumber > 0 }
        val specials = seasons.any { it.seasonNumber == 0 }
        TvSectionTitle(
            heading ?: when {
                numbered == 0 -> "Specials"
                specials -> "${if (numbered == 1) "1 Season" else "$numbered Seasons"} + Specials"
                numbered == 1 -> "1 Season"
                else -> "$numbered Seasons"
            },
        )
        CompositionLocalProvider(LocalBringIntoViewSpec provides rowBringIntoView) {
            LazyRow(
                contentPadding = PaddingValues(start = TvDetailGutter, end = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(seasons, key = { it.seasonNumber }) { s ->
                    var focused by remember { mutableStateOf(false) }
                    val scale by animateFloatAsState(if (focused) 1.05f else 1f, tween(160), label = "seasonScale")
                    val shape = RoundedCornerShape(10.dp)
                    val eps = s.episodes
                    val allWatched = eps.isNotEmpty() && eps.all(isWatched)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(118.dp)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                            .onFocusChanged { focused = it.isFocused || it.hasFocus }
                            .clickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null,
                            ) { onOpen(s) },
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(177.dp)
                                .clip(shape)
                                .background(SoulSyncColors.Panel2)
                                .border(if (focused) 2.5.dp else 0.dp, if (focused) Color.White else Color.Transparent, shape),
                        ) {
                            SoulSyncArtwork(
                                url = posterOf?.invoke(s)
                                    ?: if (s.hasPoster) api.artwork.seasonPoster(s.id, width = 400) else api.artwork.showPoster(show.id, width = 400),
                                contentDescription = seasonLabel(s),
                                fallbackIcon = Icons.Default.Tv,
                                maxPx = 400,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (allWatched) TvTinyCheck(Modifier.align(Alignment.TopEnd).padding(6.dp))
                        }
                        Text(seasonLabel(s), color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        val count = eps.size.takeIf { it > 0 } ?: s.episodeTotal
                        if (count > 0) {
                            Text(
                                "$count ${if (count == 1) countWord else countWord + "s"}",
                                color = Color.White.copy(alpha = 0.55f),
                                fontSize = 11.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TvTinyCheck(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(15.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.Check, contentDescription = "Watched", tint = Color.White, modifier = Modifier.size(11.dp))
    }
}

/** a small tag without a border: "E4", "1080", "Missing" */
@Composable
internal fun TvTinyTag(text: String, color: Color = Color.White, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color.Black.copy(alpha = 0.6f))
            .padding(horizontal = 4.dp, vertical = 1.dp),
    ) {
        Text(text, color = color, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * one episode in the season strip. the picture says it all: the number in a
 * corner, a small check once watched, a word when it's missing or not aired.
 * resolution, runtime and rating show only with the "episode badges" setting.
 * the focused one is bright, the rest are dimmed, Plex's way.
 */
@Composable
internal fun TvSeasonEpisodeCard(
    ep: DetailEpisode,
    stillUrl: String?,
    watched: Boolean,
    badges: Boolean,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** the corner tag: "E4" for an episode, a length for a youtube video */
    cornerTag: String? = "E${ep.episodeNumber}",
    /** a youtube video with no date and no file is missing, not "not aired yet" */
    undatedIsMissing: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.04f else 1f, tween(150), label = "seasonEpScale")
    val state = remember(ep.owned, ep.airDate, undatedIsMissing) {
        episodeState(ep).let { if (undatedIsMissing && it == EpisodeState.UPCOMING && ep.airDate == null) EpisodeState.MISSING else it }
    }
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .width(208.dp)
            .height(117.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(SoulSyncColors.Panel2)
            .border(if (focused) 2.5.dp else 0.dp, if (focused) Color.White else Color.Transparent, shape)
            .onFocusChanged {
                focused = it.isFocused || it.hasFocus
                if (focused) onFocused()
            }
            .combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        SoulSyncArtwork(
            url = stillUrl,
            contentDescription = ep.title ?: "Episode ${ep.episodeNumber}",
            fallbackIcon = Icons.Default.Tv,
            maxPx = 520,
            modifier = Modifier
                .fillMaxSize()
                .alpha(
                    when {
                        state == EpisodeState.UPCOMING -> 0.3f
                        state == EpisodeState.MISSING && ep.wanted != PREVIEW_EPISODE -> 0.45f
                        focused -> 1f
                        else -> 0.62f
                    },
                ),
        )
        cornerTag?.let { TvTinyTag(it, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp)) }
        if (watched) TvTinyCheck(Modifier.align(Alignment.TopStart).padding(5.dp))
        else CardProgressBar(ep.bar, Modifier.align(Alignment.BottomCenter))
        val word = when (state) {
            EpisodeState.UPCOMING -> prettyEpisodeDay(ep.airDate)?.let { "Airs $it" } ?: "Not aired yet"
            EpisodeState.MISSING -> if (ep.wanted == PREVIEW_EPISODE) null else wantedWord(ep) ?: "Missing"
            EpisodeState.OWNED -> null
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.align(Alignment.BottomStart).padding(5.dp),
        ) {
            if (word != null) {
                TvTinyTag(word, if (state == EpisodeState.MISSING) Color(0xFFFCD34D) else Color(0xFF93C5FD))
            }
            if (badges) {
                ep.resolution?.takeIf { it.isNotBlank() }?.let { TvTinyTag(DetailPresentation.resolutionLabel(it) ?: it) }
                ep.runtimeMinutes?.takeIf { it > 0 }?.let { TvTinyTag("${it}m") }
                ep.rating?.takeIf { it > 0.0 }?.let { TvTinyTag("★ ${"%.1f".format(it)}") }
            }
        }
    }
}

/** the focused episode, where the show's hero was: logo, title, date, synopsis */
@Composable
internal fun TvSeasonHero(
    show: ShowDetail,
    logoUrl: String?,
    season: DetailSeason,
    ep: DetailEpisode?,
    watched: Boolean,
    /** the line under the title; null is "S1 · E4  date  runtime" */
    metaLine: String? = null,
    /** given: the episode's score on this server beside its outside one */
    api: PlayerApiClient? = null,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val imageLoader = LocalSoulSyncImageLoader.current
    Column(
        modifier = Modifier.padding(start = TvDetailGutter, end = 36.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!logoUrl.isNullOrBlank()) {
            SubcomposeAsyncImage(
                model = coil.request.ImageRequest.Builder(context).data(logoUrl).size(720).crossfade(true).build(),
                imageLoader = imageLoader,
                contentDescription = show.title,
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomStart,
                modifier = Modifier.fillMaxWidth(0.3f).height(52.dp),
                error = { Text(show.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1) },
            )
        } else {
            Text(show.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (ep == null) {
            Text(seasonLabel(season), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            return@Column
        }
        Text(
            ep.title?.takeIf { it.isNotBlank() } ?: "Episode ${ep.episodeNumber}",
            color = Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(0.62f),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val meta = metaLine ?: listOfNotNull(
                "S${season.seasonNumber} · E${ep.episodeNumber}",
                prettyEpisodeDay(ep.airDate),
                ep.runtimeMinutes?.takeIf { it > 0 }?.let { "${it}m" },
            ).joinToString("   ")
            Text(meta, color = Color.White.copy(alpha = 0.82f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            show.contentRating?.takeIf { it.isNotBlank() }?.let {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 0.dp),
                ) { Text(it, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
            }
            ep.rating?.takeIf { it > 0.0 }?.let { TvScoresRow(imdb = null, rt = null, metacritic = null, tmdb = it) }
            if (api != null) ServerScoreBadge(api, RateTarget("episode", ep.id.toString()))
            if (watched) Text("Watched", color = Color(0xFF86EFAC), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            text = ep.overview?.takeIf { it.isNotBlank() } ?: " ",
            color = Color.White.copy(alpha = 0.86f),
            fontSize = 13.5.sp,
            lineHeight = 19.sp,
            minLines = 3,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(0.56f),
        )
    }
}

/**
 * a season's episodes in a strip. it opens on [startEpisodeId] (the next one up, or the one
 * you came for) and focuses it when [focusOnOpen]; focusing a card tells the hero.
 */
@Composable
internal fun TvSeasonStrip(
    season: DetailSeason,
    startEpisodeId: Int?,
    focusOnOpen: Boolean,
    api: PlayerApiClient,
    fallbackStill: String?,
    isWatched: (DetailEpisode) -> Boolean,
    badges: Boolean,
    rowBringIntoView: BringIntoViewSpec,
    onFocusEpisode: (DetailEpisode) -> Unit,
    onActivate: (DetailEpisode) -> Unit,
    onLongPress: (DetailEpisode) -> Unit,
    /** a card's picture; null asks the library for the episode still */
    stillOf: ((DetailEpisode) -> String?)? = null,
    cornerTagOf: ((DetailEpisode) -> String?)? = null,
    undatedIsMissing: Boolean = false,
) {
    val eps = remember(season) { season.episodes.sortedBy { it.episodeNumber } }
    val state = rememberLazyListState()
    val startFocus = remember(season.seasonNumber) { FocusRequester() }
    val startIndex = eps.indexOfFirst { it.id == startEpisodeId }.coerceAtLeast(0)
    // back in from the buttons or the tabs: the episode the page is about. the nearest card was E1
    // for the Resume under E2, and the page turned to that one
    val lastFocus = remember(season.seasonNumber) { FocusRequester() }
    var last by remember(season.seasonNumber, startEpisodeId) { mutableStateOf(eps.getOrNull(startIndex)?.id) }
    LaunchedEffect(season.seasonNumber, startEpisodeId) {
        state.scrollToItem((startIndex - 1).coerceAtLeast(0))
        if (focusOnOpen) {
            delay(120L)
            runCatching { startFocus.requestFocus() }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides rowBringIntoView) {
        LazyRow(
            state = state,
            modifier = Modifier
                .focusProperties {
                    enter = { from ->
                        val shown = state.layoutInfo.visibleItemsInfo.any { it.key == last }
                        if (shown && from != FocusDirection.Enter) lastFocus else FocusRequester.Default
                    }
                }
                .focusGroup(),
            contentPadding = PaddingValues(start = TvDetailGutter, end = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(eps, key = { it.id }) { ep ->
                TvSeasonEpisodeCard(
                    ep = ep,
                    stillUrl = stillOf?.invoke(ep)
                        ?: if (ep.hasStill) api.artwork.episodeStill(ep.id, width = 520) else fallbackStill,
                    watched = isWatched(ep),
                    badges = badges,
                    onFocused = { last = ep.id; onFocusEpisode(ep) },
                    onClick = { onActivate(ep) },
                    onLongClick = { onLongPress(ep) },
                    modifier = (if (ep.id == eps.getOrNull(startIndex)?.id) Modifier.focusRequester(startFocus) else Modifier)
                        .then(if (ep.id == last) Modifier.focusRequester(lastFocus) else Modifier),
                    cornerTag = if (cornerTagOf != null) cornerTagOf(ep) else "E${ep.episodeNumber}",
                    undatedIsMissing = undatedIsMissing,
                )
            }
        }
    }
}

/**
 * get or ask for an episode the library doesn't have, from the season view's
 * buttons: the request choice the server allows (download / ask / none).
 */
@Composable
internal fun TvEpisodeRequestButton(
    show: ShowDetail,
    seasonNumber: Int,
    ep: DetailEpisode,
    api: PlayerApiClient,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var showTmdbId by remember(show.id) { mutableStateOf(HomeWarmCache.catalog.shows.firstOrNull { it.id == show.id }?.tmdbId) }
    var requestMode by remember(show.id) { mutableStateOf("ask") }
    var busy by remember(ep.id) { mutableStateOf(false) }
    // asked for already (this visit or before it): the button says so
    var result by remember(ep.id, ep.wanted) {
        mutableStateOf<VideoRequestResult?>(
            when {
                ep.wanted == "requested" -> VideoRequestResult.Asked(already = true)
                onItsWay(ep) -> VideoRequestResult.Got
                else -> null
            },
        )
    }
    LaunchedEffect(show.id) {
        if (showTmdbId == null) {
            (api.fetchVideoCatalog() as? MusicApiResult.Success)?.let { cat ->
                showTmdbId = cat.data.shows.firstOrNull { it.id == show.id }?.tmdbId
            }
        }
        (api.fetchVideoRequestOptions(showTmdbId) as? MusicApiResult.Success)?.let { requestMode = it.data.show }
    }
    val tid = showTmdbId
    val canRequest = tid != null && tid > 0 && (requestMode == "download" || requestMode == "ask")
    val done = result is VideoRequestResult.Got || result is VideoRequestResult.Asked ||
        result is VideoRequestResult.OnTheWay || result is VideoRequestResult.Owned
    val label = when (val r = result) {
        VideoRequestResult.Got -> "Added to wishlist"
        is VideoRequestResult.Asked -> if (r.already) "Already requested" else "Requested"
        VideoRequestResult.OnTheWay -> "On the way"
        VideoRequestResult.Owned -> "In library"
        is VideoRequestResult.Error -> r.message
        else -> when {
            !canRequest -> "Not available"
            busy -> "Requesting…"
            requestMode == "download" -> "Get episode"
            else -> "Request episode"
        }
    }
    TvHeroButton(
        label = label,
        icon = if (done) Icons.Default.Check else Icons.Default.Download,
        primary = canRequest && !done,
        active = done,
        alwaysLabelled = true,
        modifier = modifier,
        onClick = {
            val t = tid ?: return@TvHeroButton
            if (!canRequest || busy || done) return@TvHeroButton
            busy = true
            scope.launch {
                when (
                    val res = api.requestVideoTitle(
                        kind = "episode", tmdbId = t, title = show.title,
                        season = seasonNumber, episode = ep.episodeNumber, get = requestMode == "download",
                    )
                ) {
                    is MusicApiResult.Success -> result = res.data
                    is MusicApiResult.Error -> result = VideoRequestResult.Error(res.message)
                    MusicApiResult.DeviceRevoked -> Unit
                }
                busy = false
            }
        },
    )
}

/**
 * every aired episode of the season the library doesn't have, in one press:
 * each episode button only got its own. the same request each of those
 * sends, one after another, so the server's rules (download, ask) hold.
 */
@Composable
internal fun TvSeasonMissingButton(
    show: ShowDetail,
    season: DetailSeason,
    api: PlayerApiClient,
) {
    val missing = remember(season) {
        season.episodes.filter { episodeState(it) == EpisodeState.MISSING && !onItsWay(it) }
    }
    // the rest of the missing ones were asked for already
    val asked = remember(season) { season.episodes.count { episodeState(it) == EpisodeState.MISSING && onItsWay(it) } }
    if (missing.isEmpty() && asked == 0) return
    val scope = rememberCoroutineScope()
    var showTmdbId by remember(show.id) { mutableStateOf(HomeWarmCache.catalog.shows.firstOrNull { it.id == show.id }?.tmdbId) }
    var requestMode by remember(show.id) { mutableStateOf("ask") }
    var busy by remember(season.id) { mutableStateOf(false) }
    var done by remember(season.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(show.id) {
        if (showTmdbId == null) {
            (api.fetchVideoCatalog() as? MusicApiResult.Success)?.let { cat ->
                showTmdbId = cat.data.shows.firstOrNull { it.id == show.id }?.tmdbId
            }
        }
        (api.fetchVideoRequestOptions(showTmdbId) as? MusicApiResult.Success)?.let { requestMode = it.data.show }
    }
    val tid = showTmdbId
    val canRequest = tid != null && tid > 0 && (requestMode == "download" || requestMode == "ask")
    if (!canRequest) return
    val n = missing.size
    if (n == 0 && done == null) {
        val allRequested = season.episodes.filter { episodeState(it) == EpisodeState.MISSING }.all { it.wanted == "requested" }
        TvHeroButton(
            label = if (allRequested) "$asked requested" else "$asked on wishlist",
            icon = Icons.Default.Check,
            active = true,
            alwaysLabelled = true,
            onClick = {},
        )
        return
    }
    val label = done ?: when {
        busy -> "Requesting…"
        requestMode == "download" -> "Get $n missing"
        else -> "Request $n missing"
    }
    TvHeroButton(
        label = label,
        icon = if (done != null) Icons.Default.Check else Icons.Default.Download,
        active = done != null,
        alwaysLabelled = true,
        onClick = {
            val t = tid ?: return@TvHeroButton
            if (busy || done != null) return@TvHeroButton
            busy = true
            scope.launch {
                var ok = 0
                // already in the library through another copy of the show: not "added"
                var had = 0
                var failed: String? = null
                for (ep in missing) {
                    when (
                        val res = api.requestVideoTitle(
                            kind = "episode", tmdbId = t, title = show.title,
                            season = season.seasonNumber, episode = ep.episodeNumber,
                            get = requestMode == "download",
                        )
                    ) {
                        is MusicApiResult.Success -> when (val r = res.data) {
                            is VideoRequestResult.Error -> failed = r.message
                            VideoRequestResult.Owned -> had++
                            else -> ok++
                        }
                        is MusicApiResult.Error -> failed = res.message
                        MusicApiResult.DeviceRevoked -> return@launch
                    }
                }
                busy = false
                done = when {
                    ok == 0 && had > 0 && failed == null -> "Already in your library"
                    ok == 0 -> failed ?: "Couldn't request them"
                    requestMode == "download" -> "$ok added to wishlist"
                    else -> "$ok requested"
                }
            }
        },
    )
}

/** the focused episode's buttons, under the strip */
@Composable
internal fun TvSeasonButtons(
    show: ShowDetail,
    season: DetailSeason,
    ep: DetailEpisode?,
    resume: Boolean,
    watched: Boolean,
    seasonWatched: Boolean,
    api: PlayerApiClient,
    posterUrl: String?,
    actionFocus: FocusRequester,
    onPlay: (DetailEpisode) -> Unit,
    /** Resume or Start over, from the episode's saved point */
    onPlayAt: ((DetailEpisode, net.ssync.player.StartIntent, Long) -> Unit)? = null,
    onToggleWatched: (DetailEpisode) -> Unit,
    onToggleSeasonWatched: () -> Unit,
    /** this episode's party (the server plays episodes, not shows) */
    onStartWatchParty: (DetailEpisode) -> Unit,
) {
    // the season's own stars, from its ⋯ (an episode's are in the same menu)
    var rateSeason by remember { mutableStateOf(false) }
    if (rateSeason) {
        RateSheet(
            api = api,
            t = RateTarget("season", season.id.toString()),
            title = "${show.title} · ${seasonLabel(season)}",
            subtitle = null,
            artwork = posterUrl,
            onDismiss = { rateSeason = false },
        )
    }
    // the season itself has no page of its own on a tv: its report rides this ⋯
    var seasonIssue by remember(show.id, season.seasonNumber) { mutableStateOf(false) }
    if (seasonIssue) TvSeasonReport(api, show, season) { seasonIssue = false }
    val reportSeason: () -> Unit = { seasonIssue = true }
    val epResumeMs = rememberResumePoint(
        api, "episode", ep?.takeIf { it.owned }?.id?.toString(),
        fallbackMs = if (resume) show.nextUp?.viewOffsetMs ?: 0L else 0L,
        groups = listOf("show" to show.id.toString(), "season" to season.id.toString()),
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = TvDetailGutter, end = 36.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ep == null) return@Row
        if (ep.owned) {
            TvHeroButton(
                label = if (epResumeMs > 0L) net.ssync.player.ResumeRules.resumeLabel(epResumeMs) else "Play",
                icon = Icons.Default.PlayArrow,
                primary = true,
                modifier = Modifier.focusRequester(actionFocus),
                onClick = {
                    val at = onPlayAt
                    if (at != null && epResumeMs > 0L) at(ep, net.ssync.player.StartIntent.RESUME, epResumeMs) else onPlay(ep)
                },
            )
            if (onPlayAt != null) {
                TvStartOverButton(visible = epResumeMs > 0L) { onPlayAt(ep, net.ssync.player.StartIntent.START_OVER, epResumeMs) }
            }
        } else {
            TvEpisodeRequestButton(show, season.seasonNumber, ep, api, Modifier.focusRequester(actionFocus))
        }
        // a guest watches and keeps nothing
        // the focused episode's stars, beside Watched
        TvRateButton(api, RateTarget("episode", ep.id.toString()), ep.title ?: "Episode ${ep.episodeNumber}", "${show.title} · S${season.seasonNumber}E${ep.episodeNumber}", posterUrl)
        val guest = LocalIsGuest.current
        if (!guest) {
            TvHeroButton(
                label = if (watched) "Watched" else "Mark watched",
                icon = if (watched) Icons.Default.CheckCircle else Icons.Default.Check,
                active = watched,
                onClick = { onToggleWatched(ep) },
            )
        }
        if (ep.owned) TvCopyHomeButton(CopyAsk("episode", ep.id.toString(), "${show.title} S${season.seasonNumber}E${ep.episodeNumber}"))
        val copySeason = LocalCopyHome.current?.takeIf { it.offers("show") }?.let { copy ->
            val what = CopyAsk("show", show.id.toString(), "${show.title} · ${seasonLabel(season)}", season.seasonNumber)
            listOf(
                ContextExtraAction(Icons.Default.Download, copy.words[what.key] ?: "Copy ${seasonLabel(season).lowercase()} to our server") {
                    copy.ask(what)
                },
            )
        }.orEmpty()
        val openContext = LocalMediaContextMenu.current
        TvHeroButton(
            label = "More",
            icon = Icons.Default.MoreHoriz,
            onClick = {
                openContext(
                    MediaContextItem(
                        itemType = "episode",
                        itemId = ep.id.toString(),
                        title = ep.title ?: "Episode ${ep.episodeNumber}",
                        subtitle = "${show.title} · S${season.seasonNumber}E${ep.episodeNumber}",
                        artworkUrl = posterUrl,
                        isVideo = true,
                        parentId = show.id.toString(),
                        owned = ep.owned,
                        actionsOnly = true,
                        groupTitle = show.title,
                        report = IssueReport.episode(
                            ep.id,
                            "${show.title} · S${season.seasonNumber}E${ep.episodeNumber}${ep.title?.let { " · $it" } ?: ""}",
                        ),
                        extraActions = copySeason + if (guest) emptyList() else listOf(
                            ContextExtraAction(
                                if (seasonWatched) Icons.Default.Visibility else Icons.Default.CheckCircle,
                                if (seasonWatched) "Mark ${seasonLabel(season).lowercase()} unwatched" else "Mark ${seasonLabel(season).lowercase()} watched",
                                onClick = onToggleSeasonWatched,
                            ),
                            ContextExtraAction(Icons.Default.Tv, "Start a watch party for this episode", onClick = { onStartWatchParty(ep) }),
                            ContextExtraAction(Icons.Default.Flag, "Report an issue with ${seasonLabel(season).lowercase()}", onClick = reportSeason),
                        ) + if (season.id > 0) listOf(
                            ContextExtraAction(Icons.Default.StarBorder, "Rate ${seasonLabel(season).lowercase()}", onClick = { rateSeason = true }),
                        ) else emptyList(),
                    ),
                )
            },
        )
        // the whole season's gaps at once, beside the one episode's
        if (!guest) TvSeasonMissingButton(show, season, api)
        Spacer(Modifier.weight(1f))
        ep.resolution?.takeIf { it.isNotBlank() }?.let { res ->
            TvMediaChips(listOfNotNull(DetailPresentation.resolutionLabel(res)))
        }
    }
}

/** playback's report sheet, about a whole season */
@Composable
private fun TvSeasonReport(api: PlayerApiClient, show: ShowDetail, season: DetailSeason, onDismiss: () -> Unit) {
    val target = IssueReport.season(show.id, show.title, season.seasonNumber)
    ReportIssueDialog(
        api = api,
        itemType = target.itemType,
        itemId = target.itemId,
        title = target.title,
        onDismiss = onDismiss,
    )
}

/** a missing episode already wished for or requested (a failed one can be asked again) */
internal fun onItsWay(ep: DetailEpisode): Boolean =
    ep.wanted != null && ep.wanted != "failed" && ep.wanted != PREVIEW_EPISODE

/** an episode of a title not in the library (its preview page): nothing is "missing" there */
internal const val PREVIEW_EPISODE = "preview"

/** what a missing episode's tag says once it was asked for */
internal fun wantedWord(ep: DetailEpisode): String? = when (ep.wanted) {
    null, "failed" -> null
    "requested" -> "Requested"
    "downloading", "searching" -> "Downloading"
    "downloaded" -> "Downloaded"
    else -> "On wishlist"
}
