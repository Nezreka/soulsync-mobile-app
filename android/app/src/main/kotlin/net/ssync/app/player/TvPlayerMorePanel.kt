@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package net.ssync.app.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.CastMember
import net.ssync.player.DetailEpisode
import net.ssync.player.DetailSeason
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient

/** what the panel under the picture shows for one item */
private data class MorePanelData(
    val title: String,
    val meta: String,
    val overview: String?,
    val cast: List<CastMember>,
    val showId: Int? = null,
    val showTitle: String? = null,
    val season: DetailSeason? = null,
    val currentEpisodeId: Int? = null,
)

/**
 * plex's "more" under the video: Down past the player's buttons slides this up
 * over the lower part of the picture. an episode shows the rest of its season
 * (press one to play it), then the overview and the cast. Up from its top row,
 * or Back, puts it away.
 */
@Composable
internal fun TvPlayerMorePanel(
    item: ActivePlayable,
    api: PlayerApiClient,
    onPlay: (ActivePlayable) -> Unit,
    onClose: () -> Unit,
) {
    androidx.activity.compose.BackHandler(onBack = onClose)
    var data by remember(item.itemType, item.itemId) { mutableStateOf<MorePanelData?>(null) }
    var failed by remember(item.itemType, item.itemId) { mutableStateOf(false) }
    LaunchedEffect(item.itemType, item.itemId) {
        data = loadMorePanel(api, item)
        if (data == null) failed = true
    }
    val firstFocus = remember { FocusRequester() }
    val shown by animateFloatAsState(if (data != null || failed) 1f else 0.6f, tween(220), label = "morePanel")

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0.0f to Color.Transparent,
                    0.30f to Color.Black.copy(alpha = 0.70f),
                    0.45f to Color.Black.copy(alpha = 0.93f),
                    1.0f to Color.Black.copy(alpha = 0.97f),
                ),
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.66f)
                .align(Alignment.BottomStart)
                .graphicsLayer { alpha = shown }
                .padding(start = 56.dp, end = 40.dp, bottom = 28.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            val d = data
            when {
                d == null && failed -> Text("Nothing more to show for this one.", color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp)
                d == null -> Text("Loading…", color = Color.White.copy(alpha = 0.6f), fontSize = 15.sp)
                else -> {
                    val season = d.season
                    if (season != null && season.episodes.isNotEmpty() && d.showId != null) {
                        Text(
                            "${d.showTitle ?: ""} · ${season.title ?: "Season ${season.seasonNumber}"}",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        MorePanelEpisodes(
                            season = season,
                            currentId = d.currentEpisodeId,
                            api = api,
                            firstFocus = firstFocus,
                            onUp = onClose,
                            onPick = { ep ->
                                if (ep.owned && ep.id != d.currentEpisodeId) {
                                    onPlay(
                                        ActivePlayable(
                                            itemType = "episode",
                                            itemId = ep.id.toString(),
                                            title = ep.title ?: "Episode ${ep.episodeNumber}",
                                            subtitle = "${d.showTitle ?: ""} • S${season.seasonNumber}E${ep.episodeNumber}",
                                            artworkUrl = api.artwork.showPoster(d.showId),
                                            streamUrl = api.streamUrl("episode", ep.id.toString()),
                                            isVideo = true,
                                            durationMs = (ep.runtimeMinutes ?: 0) * 60_000L,
                                            parentId = d.showId.toString(),
                                        ),
                                    )
                                }
                            },
                        )
                    }
                    MorePanelAbout(d, focus = if (season == null) firstFocus else null, onUp = if (season == null) onClose else null)
                    if (d.cast.isNotEmpty()) {
                        Text("Cast", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            itemsIndexed(d.cast.take(16)) { _, p ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.width(96.dp),
                                ) {
                                    SoulSyncArtwork(
                                        url = api.artwork.resolve(p.photo),
                                        contentDescription = p.name,
                                        fallbackIcon = Icons.Default.Tv,
                                        maxPx = 200,
                                        modifier = Modifier.width(72.dp).height(72.dp).clip(RoundedCornerShape(50)),
                                    )
                                    Text(p.name, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    p.character?.let { Text(it, color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(data) {
        if (data != null) {
            delay(60L)
            runCatching { firstFocus.requestFocus() }
        }
    }
}

@Composable
private fun MorePanelAbout(d: MorePanelData, focus: FocusRequester?, onUp: (() -> Unit)?) {
    var focused by remember { mutableStateOf(false) }
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth(0.62f)
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .then(
                if (onUp != null) {
                    Modifier.upCloses(onUp)
                } else {
                    Modifier
                },
            )
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) Color.White.copy(alpha = 0.08f) else Color.Transparent)
            .clickable { }
            .padding(10.dp),
    ) {
        Text(d.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (d.meta.isNotBlank()) Text(d.meta, color = Color.White.copy(alpha = 0.75f), fontSize = 13.5.sp)
        d.overview?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = Color.White.copy(alpha = 0.88f), fontSize = 14.sp, lineHeight = 20.sp, maxLines = 5, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Up from the panel's top row puts it away (the player's buttons are above) */
private fun Modifier.upCloses(onUp: () -> Unit): Modifier =
    this.onPreviewKeyEvent { ev ->
        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
            onUp()
            true
        } else {
            false
        }
    }

@Composable
private fun MorePanelEpisodes(
    season: DetailSeason,
    currentId: Int?,
    api: PlayerApiClient,
    firstFocus: FocusRequester,
    onUp: () -> Unit,
    onPick: (DetailEpisode) -> Unit,
) {
    val startIndex = remember(season.seasonNumber, currentId) {
        season.episodes.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (startIndex - 1).coerceAtLeast(0))
    val density = LocalDensity.current
    val spec = remember(density) {
        val lead = with(density) { 24.dp.toPx() }
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val right = containerSize - lead
                return when {
                    offset < lead -> offset - lead
                    offset + size > right -> offset + size - right
                    else -> 0f
                }
            }
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec) {
        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(end = 40.dp),
        ) {
            itemsIndexed(season.episodes, key = { _, e -> e.id }) { i, ep ->
                var focused by remember { mutableStateOf(false) }
                val current = ep.id == currentId
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .width(236.dp)
                        .then(if (i == startIndex) Modifier.focusRequester(firstFocus) else Modifier)
                        .upCloses(onUp)
                        .onFocusChanged { focused = it.isFocused || it.hasFocus }
                        .clickable { onPick(ep) },
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(133.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(if (focused) 2.5.dp else 0.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(10.dp)),
                    ) {
                        SoulSyncArtwork(
                            url = if (ep.hasStill) api.artwork.episodeStill(ep.id) else null,
                            contentDescription = ep.title,
                            fallbackIcon = Icons.Default.Tv,
                            maxPx = 520,
                            modifier = Modifier.fillMaxSize().alpha(if (ep.owned) 1f else 0.45f),
                        )
                        if (current) {
                            Text(
                                "Now playing",
                                color = Color.Black,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(SoulSyncColors.AccentLight)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        } else if (focused && ep.owned) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = "Play",
                                tint = Color.White,
                                modifier = Modifier.align(Alignment.Center).width(44.dp).height(44.dp),
                            )
                        }
                    }
                    Text(
                        "${ep.episodeNumber}. ${ep.title ?: "Episode ${ep.episodeNumber}"}",
                        color = if (focused) Color.White else Color.White.copy(alpha = 0.8f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!ep.owned) Text("Not in your library", color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp)
                }
            }
        }
    }
}

private suspend fun loadMorePanel(api: PlayerApiClient, item: ActivePlayable): MorePanelData? {
    fun runtime(m: Int?): String? = m?.takeIf { it > 0 }?.let { if (it >= 60) "${it / 60}h ${it % 60}m" else "${it}m" }
    return when (item.itemType) {
        "movie" -> {
            val id = item.itemId.toIntOrNull() ?: return null
            val m = (api.fetchMovieDetail(id) as? MusicApiResult.Success)?.data ?: return null
            MorePanelData(
                title = m.title,
                meta = listOfNotNull(m.year?.toString(), runtime(m.runtimeMinutes), m.contentRating).joinToString("  ·  "),
                overview = m.overview,
                cast = m.cast,
            )
        }
        "episode" -> {
            val id = item.itemId.toIntOrNull() ?: return null
            val ctx = (api.fetchEpisodeContext(id) as? MusicApiResult.Success)?.data
            val showId = ctx?.showId ?: item.parentId?.toIntOrNull() ?: return null
            val show = (api.fetchShowDetail(showId) as? MusicApiResult.Success)?.data ?: return null
            val season = show.seasons.firstOrNull { s -> s.episodes.any { it.id == id } }
                ?: show.seasons.firstOrNull { it.seasonNumber == ctx?.seasonNumber }
            val ep = season?.episodes?.firstOrNull { it.id == id }
            MorePanelData(
                title = ep?.title ?: item.title,
                meta = listOfNotNull(
                    season?.let { "S${it.seasonNumber} E${ep?.episodeNumber ?: ctx?.episodeNumber ?: ""}" },
                    prettyEpisodeDay(ep?.airDate),
                    runtime(ep?.runtimeMinutes),
                    show.contentRating,
                ).joinToString("  ·  "),
                overview = ep?.overview?.takeIf { it.isNotBlank() } ?: show.overview,
                cast = show.cast,
                showId = showId,
                showTitle = show.title,
                season = season,
                currentEpisodeId = id,
            )
        }
        else -> null
    }
}
