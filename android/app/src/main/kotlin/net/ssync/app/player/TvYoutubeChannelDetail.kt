@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package net.ssync.app.player

import androidx.compose.material.icons.filled.SmartDisplay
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
import net.ssync.player.DetailPresentation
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
import net.ssync.player.YtMarkWords
import net.ssync.player.YtVideo
import net.ssync.player.ytMarkWords
import net.ssync.player.YtChannel
import androidx.compose.material.icons.filled.Shuffle

/**
 * a youtube channel, built like a show page (Boulder: "they are the same
 * thing. seasons by year"): Show | 2026 | 2025 ... tabs, the channel's hero
 * with its years as season posters, and a year opens the same season view a
 * show's season does, the focused video in the hero and the strip under it.
 * videos are numbered within their year, oldest first, like episodes.
 */
@Composable
internal fun TvYoutubeChannelDetail(
    channelId: String,
    fallbackTitle: String,
    /** open on this video's year with it focused (recently added) */
    focusVideoId: String?,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onDeviceRevoked: () -> Unit,
) {
    var channel by remember(channelId) { mutableStateOf<YtChannel?>(null) }
    var videos by remember(channelId) { mutableStateOf<List<YtVideo>>(emptyList()) }
    var loading by remember(channelId) { mutableStateOf(true) }
    var watchedIds by remember(channelId) { mutableStateOf<Set<String>>(emptySet()) }
    // what this profile may do about a video without a file: download / ask / none
    var requestMode by remember(channelId) { mutableStateOf("ask") }
    LaunchedEffect(channelId) {
        (api.fetchVideoRequestOptions() as? MusicApiResult.Success)?.let { requestMode = it.data.youtube }
    }
    LaunchedEffect(channelId) {
        when (val r = api.fetchYoutubeChannel(channelId)) {
            is MusicApiResult.Success -> {
                channel = r.data.channel
                videos = r.data.videos
            }
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> Unit
        }
        (api.fetchWatchedIds("youtube") as? MusicApiResult.Success)?.let { watchedIds = it.data }
        loading = false
    }
    AfterPlayback(coordinator, channelId) {
        val fresh = (api.fetchYoutubeChannel(channelId) as? MusicApiResult.Success)?.data?.videos?.associateBy { it.id } ?: return@AfterPlayback
        (api.fetchWatchedIds("youtube") as? MusicApiResult.Success)?.let { watchedIds = it.data }
        // in the order they're shown: a video that came out meanwhile doesn't move the row
        videos = videos.map { fresh[it.id] ?: it }
    }
    if (loading) {
        LoadingBox()
        return
    }
    val title = channel?.title ?: fallbackTitle

    // the video behind each card: episodes carry an int id
    val intIdOf = remember(videos) { videos.mapIndexed { i, v -> v.id to (i + 1) }.toMap() }
    val videoOf = remember(videos) { videos.mapIndexed { i, v -> (i + 1) to v }.toMap() }
    val watchedOverrides = remember(channelId, videos) { mutableStateMapOf<String, Boolean>() }
    // the server says it on each video now; the id list covers an older server
    fun watched(v: YtVideo): Boolean = watchedOverrides[v.id] ?: (v.watched || v.id in watchedIds)
    fun watchedEp(ep: DetailEpisode): Boolean = videoOf[ep.id]?.let { watched(it) } == true

    // a video asked for on this visit: its tag says so before the page reloads
    val wantedOverrides = remember(channelId) { mutableStateMapOf<String, String>() }
    val wantedNow = wantedOverrides.toMap()
    // "Unwatched": what was left when it was turned on. frozen, so marking the
    // focused video watched never pulls its card out from under the remote
    var unwatchedOnly by remember(channelId) { mutableStateOf<Set<String>?>(null) }
    val shownVideos = remember(videos, unwatchedOnly) { unwatchedOnly?.let { k -> videos.filter { it.id in k } } ?: videos }
    val seasons = remember(shownVideos, watchedIds, wantedNow) {
        ytChannelSeasons(shownVideos, intIdOf, { it.watched || it.id in watchedIds }, { wantedNow[it.id] ?: it.wanted })
    }
    var ask by remember(channelId) { mutableStateOf<TvYtAsk?>(null) }
    val show = remember(channelId, title) { ShowDetail(id = 0, title = title) }
    val newest = remember(videos) { videos.maxByOrNull { it.publishedAt ?: "" } }
    val backdropUrl = api.artwork.resolve(channel?.banner) ?: api.artwork.resolve(newest?.thumbnail)
    val thumbOf: (DetailEpisode) -> String? = { ep -> videoOf[ep.id]?.let { api.artwork.resolve(it.thumbnail) } }
    // a year's poster: the one soulsync composes for a season it downloaded into
    // (from its newest download), else the channel's own picture
    val posterOf: (DetailSeason) -> String? = { s ->
        s.episodes.mapNotNull { videoOf[it.id] }.filter { it.downloaded }
            .maxByOrNull { it.publishedAt ?: "" }
            ?.let { api.artwork.resolve("/api/player/youtube-poster/${it.id}") }
            ?: api.artwork.resolve(channel?.avatar)
    }

    fun playAt(v: YtVideo, intent: net.ssync.player.StartIntent, atMs: Long) {
        coordinator.playVideo(
            ActivePlayable(
                itemType = "youtube",
                itemId = v.id,
                title = v.title,
                subtitle = title,
                artworkUrl = api.artwork.resolve(v.thumbnail),
                streamUrl = api.streamUrl("youtube", v.id),
                isVideo = true,
                durationMs = (v.durationSeconds ?: 0) * 1000L,
                // the channel, so continue watching opens it on this video
                parentId = channelId,
                resumePositionMs = atMs,
                startIntent = intent,
            ),
        )
    }

    fun play(v: YtVideo) = playAt(v, net.ssync.player.StartIntent.AUTO, 0L)

    val scope = rememberCoroutineScope()
    // the season view's first button: play, or the request for a missing video
    val videoActionFocus = remember { FocusRequester() }
    val onActivateVideo: (DetailEpisode) -> Unit = { ep ->
        val v = videoOf[ep.id]
        if (v != null && v.downloaded) play(v) else runCatching { videoActionFocus.requestFocus() }
    }
    val onToggleVideoWatched: (YtVideo) -> Unit = { v ->
        val w = watched(v)
        watchedOverrides[v.id] = !w
        scope.launch { api.markWatched("youtube", v.id, watched = !w) }
    }
    val onVideoRequested: (YtVideo, VideoRequestResult) -> Unit = { v, r ->
        ytWantedAfter(r)?.let { wantedOverrides[v.id] = it }
    }
    // a bulk mark asks first; the whole channel goes by the server's list (past the page's 400)
    val onAskChannel: () -> Unit = {
        ask = TvYtAsk(ytMarkWords("channel", videos.count { !watched(it) }, videos.size), videos, wholeChannel = true)
    }
    val onAskYear: (DetailSeason) -> Unit = { s ->
        val year = s.episodes.mapNotNull { videoOf[it.id] }
        if (year.isNotEmpty()) {
            ask = TvYtAsk(ytMarkWords(s.title ?: s.seasonNumber.toString(), year.count { !watched(it) }, year.size), year, wholeChannel = false)
        }
    }
    val onConfirmAsk: (Boolean) -> Unit = { next ->
        val a = ask
        ask = null
        if (a != null) {
            a.videos.forEach { watchedOverrides[it.id] = next }
            scope.launch {
                if (a.wholeChannel) api.markWatched("youtube_channel", channelId, watched = next)
                else api.markWatched("youtube", channelId, watched = next, itemIds = a.videos.map { it.id })
            }
        }
    }
    val onToggleUnwatchedOnly: () -> Unit = {
        unwatchedOnly = if (unwatchedOnly == null) ytUnwatchedIds(videos, ::watched) else null
    }
    val focusYear = remember(focusVideoId, videos) {
        focusVideoId?.let { id -> videos.firstOrNull { it.id == id } }?.publishedAt?.take(4)?.toIntOrNull()
    }
    var seasonTab by remember(channelId, focusVideoId) { mutableStateOf(focusYear) }
    val tabSeason = seasonTab?.let { n -> seasons.firstOrNull { it.seasonNumber == n } }
    var focusedEpisodeId by remember(channelId, seasonTab) {
        mutableStateOf(
            tabSeason?.let { s ->
                (focusVideoId?.let { intIdOf[it] }?.takeIf { id -> s.episodes.any { it.id == id } })
                    ?: s.episodes.firstOrNull { it.owned && !watchedEp(it) }?.id
                    ?: s.episodes.firstOrNull { !watchedEp(it) }?.id
                    ?: s.episodes.lastOrNull()?.id
            },
        )
    }
    var focusStripOnOpen by remember(channelId) { mutableStateOf(focusVideoId != null) }
    androidx.activity.compose.BackHandler(enabled = seasonTab != null) { seasonTab = null }

    val context = LocalContext.current
    val imageLoader = LocalSoulSyncImageLoader.current
    val density = LocalDensity.current
    var textPanel by remember(channelId) { mutableStateOf<String?>(null) }
    textPanel?.let { body -> TvTextPanel(title = title, subtitle = channel?.handle, body = body, onDismiss = { textPanel = null }) }

    var targetAmbient by remember(channelId) { mutableStateOf(Color(0xFF151326)) }
    LaunchedEffect(channelId, backdropUrl) {
        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val req = ImageRequest.Builder(context).data(backdropUrl).size(48).allowHardware(false).build()
                (imageLoader.execute(req).drawable as? BitmapDrawable)?.bitmap?.let { extractCinemaAmbientColor(it) }
            }.getOrNull()
        }
        if (extracted != null) targetAmbient = extracted
    }
    val animatedAmbient by animateColorAsState(targetAmbient, tween(480, easing = FastOutSlowInEasing), label = "tvYtAmbient")

    val playFocus = remember { FocusRequester() }
    var heroButtonFocused by remember(channelId) { mutableStateOf(false) }
    var userActed by remember(channelId) { mutableStateOf(false) }
    FocusOnOpen(channelId, playFocus, holds = { heroButtonFocused }, userActed = { userActed }, playerOpen = coordinator.showVideoOverlay)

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
    var lastTab by remember(channelId) { mutableStateOf(seasonTab) }
    LaunchedEffect(seasonTab) {
        if (lastTab != seasonTab) {
            listState.scrollToItem(0)
            if (seasonTab == null) {
                delay(120L)
                runCatching { playFocus.requestFocus() }
            }
        }
        lastTab = seasonTab
    }
    val allWatched = videos.isNotEmpty() && videos.all { watched(it) }
    val downloaded = videos.count { it.downloaded }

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
            alignment = bigPictureAt(backdropUrl),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.78f)
                .fillMaxHeight(0.80f)
                .graphicsLayer {
                    alpha = backdropAlpha
                    // taller than the others: a bit of the bars would be left
                    if (hasBars(backdropUrl)) { scaleX = 1.05f; scaleY = 1.05f }
                },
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
                if (seasons.isNotEmpty()) {
                    item(key = "tabs") {
                        TvShowTabs(
                            seasons = seasons,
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
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                SoulSyncArtwork(
                                    url = api.artwork.resolve(channel?.avatar),
                                    contentDescription = title,
                                    fallbackIcon = Icons.Default.SmartDisplay,
                                    maxPx = 200,
                                    modifier = Modifier.size(64.dp).clip(CircleShape),
                                )
                                TvHeroTitleText(title)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                val meta = listOfNotNull(
                                    channel?.handle?.takeIf { it.isNotBlank() },
                                    "${seasons.size} ${if (seasons.size == 1) "Year" else "Years"}",
                                    "${videos.size} ${if (videos.size == 1) "video" else "videos"}",
                                    downloaded.takeIf { it > 0 }?.let { "$it downloaded" },
                                    "YouTube",
                                ).joinToString("  ·  ")
                                Text(meta, color = Color.White.copy(alpha = 0.88f), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                                if (allWatched) TvWatchedTag()
                            }
                            channel?.description?.takeIf { it.isNotBlank() }?.let { about ->
                                TvFocusableSynopsis(
                                    text = about,
                                    modifier = Modifier.fillMaxWidth(0.56f),
                                    downTo = playFocus,
                                    onOpen = { textPanel = about },
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                // only a video with a file plays, like a show's owned episodes
                                val next = nextYtVideo(videos, ::watched)
                                val nextResumeMs = rememberResumePoint(api, "youtube", next?.id)
                                if (next != null) {
                                    val short = next.title.take(28) + if (next.title.length > 28) "…" else ""
                                    TvHeroButton(
                                        label = if (nextResumeMs > 0L) net.ssync.player.ResumeRules.resumeLabel(nextResumeMs) + " · " + short else "Play $short",
                                        icon = Icons.Default.PlayArrow,
                                        primary = true,
                                        modifier = Modifier.focusRequester(playFocus).onFocusChanged { heroButtonFocused = it.isFocused || it.hasFocus },
                                        onClick = {
                                            if (nextResumeMs > 0L) playAt(next, net.ssync.player.StartIntent.RESUME, nextResumeMs) else play(next)
                                        },
                                    )
                                    TvStartOverButton(visible = nextResumeMs > 0L) { playAt(next, net.ssync.player.StartIntent.START_OVER, nextResumeMs) }
                                }
                                TvHeroButton(
                                    label = if (allWatched) "Watched" else "Mark watched",
                                    icon = if (allWatched) Icons.Default.CheckCircle else Icons.Default.Check,
                                    active = allWatched,
                                    // nothing to play yet: the page opens here instead
                                    modifier = if (next == null) Modifier.focusRequester(playFocus) else Modifier,
                                    onClick = onAskChannel,
                                )
                                TvUnwatchedOnlyButton(unwatchedOnly != null, onToggleUnwatchedOnly)
                            }
                        }
                    }
                    item(key = "years") {
                        Box(Modifier.tvSnapOnFocus(listState, 1)) {
                            TvSeasonsShelf(
                                show = show,
                                seasons = seasons,
                                api = api,
                                isWatched = { watchedEp(it) },
                                rowBringIntoView = rowBringIntoView,
                                onOpen = { s ->
                                    focusStripOnOpen = true
                                    seasonTab = s.seasonNumber
                                },
                                posterOf = posterOf,
                                heading = if (seasons.size == 1) "1 Year" else "${seasons.size} Years",
                                countWord = "Video",
                            )
                        }
                    }
                } else if (tabSeason != null) {
                    item(key = "year-${tabSeason.seasonNumber}") {
                        val focusedEp = tabSeason.episodes.firstOrNull { it.id == focusedEpisodeId }
                        val focusedVideo = focusedEp?.let { videoOf[it.id] }
                        val stripStart = remember(tabSeason.seasonNumber) { focusedEpisodeId }
                        Column(
                            modifier = Modifier.fillMaxWidth().tvSnapOnFocus(listState, 0, TvSnap.PAGE_TOP),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            TvSeasonHero(
                                show = show,
                                logoUrl = null,
                                season = tabSeason,
                                ep = focusedEp,
                                watched = focusedEp?.let { watchedEp(it) } == true,
                                metaLine = focusedVideo?.let { v ->
                                    listOfNotNull(
                                        prettyEpisodeDay(v.publishedAt),
                                        v.durationSeconds?.takeIf { it > 0 }?.let { ytClock(it) },
                                        v.views?.let { ytViews(it) },
                                        if (v.downloaded) "Downloaded" else null,
                                    ).joinToString("   ")
                                },
                            )
                            TvSeasonStrip(
                                season = tabSeason,
                                startEpisodeId = stripStart,
                                focusOnOpen = focusStripOnOpen,
                                api = api,
                                fallbackStill = backdropUrl,
                                isWatched = { watchedEp(it) },
                                badges = false,
                                rowBringIntoView = rowBringIntoView,
                                onFocusEpisode = { focusedEpisodeId = it.id },
                                onActivate = onActivateVideo,
                                onLongPress = { },
                                stillOf = thumbOf,
                                cornerTagOf = { ep -> videoOf[ep.id]?.durationSeconds?.takeIf { it > 0 }?.let { ytClock(it) } },
                                undatedIsMissing = true,
                            )
                            if (focusedVideo != null && focusedEp != null) {
                                TvYoutubeVideoButtons(
                                    video = focusedVideo,
                                    ep = focusedEp,
                                    watched = watched(focusedVideo),
                                    channelId = channelId,
                                    channelTitle = title,
                                    requestMode = requestMode,
                                    api = api,
                                    actionFocus = videoActionFocus,
                                    onPlay = ::play,
                                    onPlayAt = ::playAt,
                                    onToggleWatched = onToggleVideoWatched,
                                    onRequested = onVideoRequested,
                                    yearWatched = tabSeason.episodes.isNotEmpty() && tabSeason.episodes.all { watchedEp(it) },
                                    onMarkYear = { onAskYear(tabSeason) },
                                )
                            }
                        }
                    }
                }
            }
        }
        TvDetailTopRightHud(coordinator = coordinator, listState = listState, modifier = Modifier.align(Alignment.TopEnd))
    }
    ask?.let { a -> YtMarkAsk(a.words, title, onDismiss = { ask = null }, onConfirm = onConfirmAsk) }
}

/** a bulk mark waiting on its yes */
private data class TvYtAsk(val words: YtMarkWords, val videos: List<YtVideo>, val wholeChannel: Boolean)

/** the channel hero's "Unwatched": the years and their videos, just what's left */
@Composable
private fun TvUnwatchedOnlyButton(on: Boolean, onClick: () -> Unit) {
    TvHeroButton(
        label = "Unwatched",
        icon = Icons.Default.Visibility,
        active = on,
        onClick = onClick,
    )
}

/** the newest unwatched video with a file, else the newest with one; null when none has */
private fun nextYtVideo(videos: List<YtVideo>, watched: (YtVideo) -> Boolean): YtVideo? {
    val have = videos.filter { it.downloaded }.sortedByDescending { it.publishedAt ?: "" }
    return have.firstOrNull { !watched(it) } ?: have.firstOrNull()
}

/** the focused video's buttons under the strip: play it, or ask for it when it has no file */
@Composable
private fun TvYoutubeVideoButtons(
    video: YtVideo,
    ep: DetailEpisode,
    watched: Boolean,
    channelId: String,
    channelTitle: String,
    requestMode: String,
    api: PlayerApiClient,
    actionFocus: FocusRequester,
    onPlay: (YtVideo) -> Unit,
    onPlayAt: (YtVideo, net.ssync.player.StartIntent, Long) -> Unit,
    onToggleWatched: (YtVideo) -> Unit,
    onRequested: (YtVideo, VideoRequestResult) -> Unit,
    yearWatched: Boolean,
    onMarkYear: () -> Unit,
) {
    val videoResumeMs = rememberResumePoint(api, "youtube", video.id.takeIf { video.downloaded })
    Row(
        modifier = Modifier.padding(start = TvDetailGutter, end = 36.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (video.downloaded) {
            TvHeroButton(
                label = if (videoResumeMs > 0L) net.ssync.player.ResumeRules.resumeLabel(videoResumeMs) else "Play",
                icon = Icons.Default.PlayArrow,
                primary = true,
                modifier = Modifier.focusRequester(actionFocus),
                onClick = {
                    if (videoResumeMs > 0L) onPlayAt(video, net.ssync.player.StartIntent.RESUME, videoResumeMs) else onPlay(video)
                },
            )
            TvStartOverButton(visible = videoResumeMs > 0L) { onPlayAt(video, net.ssync.player.StartIntent.START_OVER, videoResumeMs) }
        } else {
            TvYoutubeRequestButton(
                video = video,
                ep = ep,
                channelId = channelId,
                channelTitle = channelTitle,
                mode = requestMode,
                api = api,
                onRequested = { onRequested(video, it) },
                modifier = Modifier.focusRequester(actionFocus),
            )
        }
        if (!LocalIsGuest.current) {
            TvHeroButton(
                label = if (watched) "Watched" else "Mark watched",
                icon = if (watched) Icons.Default.CheckCircle else Icons.Default.Check,
                active = watched,
                onClick = { onToggleWatched(video) },
            )
            // the whole year, like a season's (it asks first)
            TvHeroButton(
                label = if (yearWatched) "Mark year unwatched" else "Mark year watched",
                icon = Icons.Default.Visibility,
                onClick = onMarkYear,
            )
        }
    }
}

/** 1:02:03, 14:05 */
internal fun ytClock(seconds: Int): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** 194K views */
internal fun ytViews(n: Long): String = when {
    n >= 1_000_000 -> "%.1fM views".format(n / 1_000_000.0).replace(".0M", "M")
    n >= 1_000 -> "%.1fK views".format(n / 1_000.0).replace(".0K", "K")
    else -> "$n views"
}
