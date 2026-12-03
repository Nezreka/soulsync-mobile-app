package net.ssync.app.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.DetailEpisode
import net.ssync.player.DetailSeason
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.VideoRequestResult
import net.ssync.player.YtChannel
import net.ssync.player.YtVideo

/**
 * a youtube channel on a phone, built from the show page's own parts: the
 * hero, the years as season posters, the open year's header and each video
 * as an episode card. a video without a file is a missing episode: dimmed,
 * tagged, and its card asks for it instead of playing. no "get all".
 */
@Composable
internal fun PhoneYoutubeChannel(
    channelId: String,
    fallbackTitle: String,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onDeviceRevoked: () -> Unit,
    focusVideoId: String? = null,
) {
    var videos by remember(channelId) { mutableStateOf<List<YtVideo>>(emptyList()) }
    var channel by remember(channelId) { mutableStateOf<YtChannel?>(null) }
    var loading by remember(channelId) { mutableStateOf(true) }
    var watchedIds by remember(channelId) { mutableStateOf<Set<String>>(emptySet()) }
    var requestMode by remember(channelId) { mutableStateOf("ask") }

    LaunchedEffect(channelId, api) {
        (api.fetchVideoRequestOptions() as? MusicApiResult.Success)?.let { requestMode = it.data.youtube }
    }
    LaunchedEffect(channelId, api) {
        loading = true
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
    if (loading) {
        LoadingBox()
        return
    }
    PhoneYoutubeChannelBody(channelId, channel, videos, watchedIds, requestMode, fallbackTitle, api, coordinator, focusVideoId)
}

@Composable
private fun PhoneYoutubeChannelBody(
    channelId: String,
    channel: YtChannel?,
    videos: List<YtVideo>,
    watchedIds: Set<String>,
    requestMode: String,
    fallbackTitle: String,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    focusVideoId: String?,
) {
    val name = channel?.title ?: fallbackTitle
    val scope = rememberCoroutineScope()
    val intIdOf = remember(videos) { videos.mapIndexed { i, v -> v.id to (i + 1) }.toMap() }
    val videoOf = remember(videos) { videos.mapIndexed { i, v -> (i + 1) to v }.toMap() }
    val watchedOverrides = remember(channelId) { mutableStateMapOf<String, Boolean>() }
    val wantedOverrides = remember(channelId) { mutableStateMapOf<String, String>() }
    val watchedNow = watchedOverrides.toMap()
    val wantedNow = wantedOverrides.toMap()
    fun watched(v: YtVideo): Boolean = watchedNow[v.id] ?: (v.id in watchedIds)
    val seasons = remember(videos, watchedIds, watchedNow, wantedNow) {
        ytChannelSeasons(
            videos, intIdOf,
            { watchedNow[it.id] ?: (it.id in watchedIds) },
            { wantedNow[it.id] ?: it.wanted },
        )
    }
    val focusYear = remember(focusVideoId, videos) {
        focusVideoId?.let { id -> videos.firstOrNull { it.id == id } }?.publishedAt?.take(4)?.toIntOrNull()
    }
    var selectedSeasonIndex by remember(channelId) {
        mutableIntStateOf(seasons.indexOfFirst { it.seasonNumber == focusYear }.coerceAtLeast(0))
    }
    var ownedOnly by remember(channelId) { mutableStateOf(false) }
    var overviewExpanded by remember(channelId) { mutableStateOf(false) }
    val activeSeason = seasons.getOrNull(selectedSeasonIndex.coerceIn(0, (seasons.size - 1).coerceAtLeast(0)))
    val activeEpisodes = remember(activeSeason, ownedOnly) {
        val sorted = activeSeason?.episodes.orEmpty().sortedBy { it.episodeNumber }
        if (ownedOnly) sorted.filter { it.owned } else sorted
    }
    val newest = remember(videos) { videos.maxByOrNull { it.publishedAt ?: "" } }
    val backdropUrl = api.artwork.resolve(channel?.banner) ?: api.artwork.resolve(newest?.thumbnail)
    val allWatched = videos.isNotEmpty() && videos.all { watched(it) }
    val haveFiles = remember(videos) { videos.filter { it.downloaded }.sortedByDescending { it.publishedAt ?: "" } }
    val next = haveFiles.firstOrNull { !watched(it) } ?: haveFiles.firstOrNull()

    val play: (YtVideo, List<YtVideo>) -> Unit = { v, upcoming ->
        coordinator.playVideo(ytPlayable(api, v, name), upcoming.map { ytPlayable(api, it, name) })
    }
    // the next video partway through: Resume 4:10 and Start over, like a show's next episode
    val nextResumeMs = rememberResumePoint(api, "youtube", next?.id)
    val playNextAt: (Boolean) -> Unit = { startOver ->
        next?.let { v ->
            val first = ytPlayable(api, v, name).let { if (startOver) it.startOverFrom(nextResumeMs) else it.resumeAt(nextResumeMs) }
            coordinator.playVideo(first, haveFiles.dropWhile { it.id != v.id }.drop(1).take(20).map { ytPlayable(api, it, name) })
        }
    }
    val onPlayNext: () -> Unit = { playNextAt(false) }
    val onToggleAllWatched: () -> Unit = {
        val nowAll = !allWatched
        videos.forEach { watchedOverrides[it.id] = nowAll }
        scope.launch { api.markWatched("youtube", channelId, watched = nowAll, itemIds = videos.map { it.id }) }
    }
    val onShuffle: () -> Unit = {
        val mixed = haveFiles.shuffled()
        mixed.firstOrNull()?.let { play(it, mixed.drop(1).take(30)) }
    }
    val onToggleYearWatched: () -> Unit = {
        val year = activeSeason?.episodes.orEmpty().mapNotNull { videoOf[it.id] }
        val nowAll = !(year.isNotEmpty() && year.all { watched(it) })
        year.forEach { watchedOverrides[it.id] = nowAll }
        scope.launch { api.markWatched("youtube", channelId, watched = nowAll, itemIds = year.map { it.id }) }
    }
    val onToggleVideoWatched: (YtVideo) -> Unit = { v ->
        val w = watched(v)
        watchedOverrides[v.id] = !w
        scope.launch { api.markWatched("youtube", v.id, watched = !w) }
    }
    val onRequested: (YtVideo, VideoRequestResult) -> Unit = { v, r ->
        ytWantedAfter(r)?.let { wantedOverrides[v.id] = it }
    }
    val onSelectYear: (Int) -> Unit = { selectedSeasonIndex = it }
    val onToggleOwnedOnly: () -> Unit = { ownedOnly = !ownedOnly }
    val onToggleAbout: () -> Unit = { overviewExpanded = !overviewExpanded }
    val posterOf: (DetailSeason) -> String? = { s ->
        s.episodes.mapNotNull { videoOf[it.id] }.filter { it.downloaded }
            .maxByOrNull { it.publishedAt ?: "" }
            ?.let { api.artwork.resolve("/api/player/youtube-poster/${it.id}") }
            ?: api.artwork.resolve(channel?.avatar)
    }

    // a recently added video opens its channel on it: scrolled to and opened
    val listState = rememberLazyListState()
    val about = channel?.description?.takeIf { it.isNotBlank() }
    val headerItems = 2 + (if (about != null) 1 else 0) + (if (seasons.isNotEmpty()) 1 else 0) + (if (activeSeason != null) 1 else 0)
    LaunchedEffect(focusVideoId, activeEpisodes) {
        val target = focusVideoId?.let { intIdOf[it] } ?: return@LaunchedEffect
        val at = activeEpisodes.indexOfFirst { it.id == target }
        if (at >= 0) runCatching { listState.scrollToItem(at + headerItems) }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "hero") {
            HeroSpotlight(
                title = name,
                subtitle = ytChannelMeta(channel, videos),
                backdropUrl = backdropUrl,
                eyebrow = next?.let { "Up Next • " + it.title.take(40) } ?: "YouTube Channel",
                onPlay = onPlayNext,
                playLabel = if (nextResumeMs > 0L) net.ssync.player.ResumeRules.resumeLabel(nextResumeMs) else "Play",
                onStartOver = if (nextResumeMs > 0L) ({ playNextAt(true) }) else null,
            )
        }
        item(key = "actions") {
            PhoneChannelActions(allWatched, onToggleAllWatched, haveFiles.size > 1, onShuffle)
        }
        if (about != null) {
            item(key = "about") {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    PhoneOverviewCard(tagline = null, overview = about, expanded = overviewExpanded, onToggle = onToggleAbout)
                }
            }
        }
        if (seasons.isNotEmpty()) {
            item(key = "years") {
                PhoneSeasonPosterStrip(
                    seasons = seasons,
                    selectedIndex = selectedSeasonIndex,
                    onSelect = onSelectYear,
                    posterOf = posterOf,
                    heading = if (seasons.size == 1) "Year" else "Years (${seasons.size})",
                    countWord = "videos",
                )
            }
        }
        if (activeSeason != null) {
            item(key = "year-header") {
                PhoneYearHeader(activeSeason, ownedOnly, onToggleOwnedOnly, onToggleYearWatched)
            }
            items(activeEpisodes, key = { it.id }) { ep ->
                PhoneYtVideoCard(
                    ep = ep,
                    season = activeSeason,
                    channelId = channelId,
                    channelTitle = name,
                    requestMode = requestMode,
                    backdropUrl = backdropUrl,
                    api = api,
                    focusVideoId = focusVideoId,
                    upcoming = activeEpisodes,
                    videoOf = videoOf,
                    onPlay = play,
                    onToggleWatched = onToggleVideoWatched,
                    onRequested = onRequested,
                )
            }
        }
        if (videos.isEmpty()) {
            item { Text("No videos here yet.", color = SoulSyncColors.TextSoft, modifier = Modifier.padding(24.dp)) }
        }
    }
}

private fun ytPlayable(api: PlayerApiClient, v: YtVideo, channelTitle: String) = ActivePlayable(
    itemType = "youtube",
    itemId = v.id,
    title = v.title,
    subtitle = channelTitle,
    artworkUrl = api.artwork.resolve(v.thumbnail),
    streamUrl = api.streamUrl("youtube", v.id),
    isVideo = true,
    durationMs = (v.durationSeconds ?: 0) * 1000L,
)

/** "@handle • 120 videos • 14 downloaded • YouTube", the show hero's chips */
private fun ytChannelMeta(channel: YtChannel?, videos: List<YtVideo>): String {
    val have = videos.count { it.downloaded }
    return listOfNotNull(
        channel?.handle?.takeIf { it.isNotBlank() },
        "${videos.size} video${if (videos.size == 1) "" else "s"}",
        have.takeIf { it > 0 }?.let { "$it downloaded" },
        "YouTube",
    ).joinToString("  •  ")
}

/** the show page's button row: mark the channel watched, shuffle what's on disk */
@Composable
private fun PhoneChannelActions(
    allWatched: Boolean,
    onToggleWatched: () -> Unit,
    canShuffle: Boolean,
    onShuffle: () -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { PhoneChannelPill(if (allWatched) "✓ Watched" else "Mark Watched", allWatched, onToggleWatched) }
        if (canShuffle) item { PhoneChannelPill("Shuffle", false, onShuffle) }
    }
}

@Composable
private fun PhoneChannelPill(label: String, active: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = CircleShape,
        border = BorderStroke(1.dp, if (active) SoulSyncColors.Accent else Color.White.copy(alpha = 0.25f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (active) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
            contentColor = Color.White,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        modifier = Modifier.height(34.dp).dpadFocusable(CircleShape),
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PhoneYearHeader(
    season: DetailSeason,
    ownedOnly: Boolean,
    onToggleOwnedOnly: () -> Unit,
    onToggleYearWatched: () -> Unit,
) {
    val owned = season.episodes.count { it.owned }
    val total = season.episodes.size
    PhoneSeasonHeader(
        heading = season.title ?: season.seasonNumber.toString(),
        ownedCount = owned,
        total = total,
        seasonWatched = season.episodes.takeIf { it.isNotEmpty() }?.all { it.watched == true },
        onToggleSeasonWatched = onToggleYearWatched,
        hasMissing = owned < total,
        ownedOnly = ownedOnly,
        onToggleOwnedOnly = onToggleOwnedOnly,
        countWord = "videos",
        markLabel = "Mark Year",
    )
}

/** one video as the show page's episode card */
@Composable
private fun PhoneYtVideoCard(
    ep: DetailEpisode,
    season: DetailSeason,
    channelId: String,
    channelTitle: String,
    requestMode: String,
    backdropUrl: String?,
    api: PlayerApiClient,
    focusVideoId: String?,
    upcoming: List<DetailEpisode>,
    videoOf: Map<Int, YtVideo>,
    onPlay: (YtVideo, List<YtVideo>) -> Unit,
    onToggleWatched: (YtVideo) -> Unit,
    onRequested: (YtVideo, VideoRequestResult) -> Unit,
) {
    val video = videoOf[ep.id] ?: return
    val hooks = remember(video.id, channelId, requestMode) {
        YtEpisodeCardHooks(
            menuItem = MediaContextItem(
                itemType = "youtube",
                itemId = video.id,
                title = video.title,
                subtitle = channelTitle,
                artworkUrl = api.artwork.resolve(video.thumbnail),
                isVideo = true,
                owned = video.downloaded,
                actionsOnly = true,
                groupType = "youtube",
                groupId = channelId,
                groupTitle = channelTitle,
            ),
            request = { requestYtVideo(api, video, channelId, channelTitle, requestMode) },
            onRequested = { onRequested(video, it) },
            extraMeta = video.views?.let(::ytViews),
        )
    }
    val play: () -> Unit = {
        // the rest of the year that's on disk plays after it
        val after = upcoming.dropWhile { it.id != ep.id }.drop(1).mapNotNull { videoOf[it.id] }.filter { it.downloaded }
        onPlay(video, after.take(20))
    }
    val toggleWatched: () -> Unit = { onToggleWatched(video) }
    ShowEpisodeCard(
        episode = ep,
        showId = 0,
        showTitle = channelTitle,
        seasonNumber = season.seasonNumber,
        showTmdbId = null,
        requestMode = requestMode,
        stillUrl = api.artwork.resolve(video.thumbnail).orEmpty(),
        fallbackBackdropUrl = backdropUrl,
        api = api,
        initialExpanded = video.id == focusVideoId,
        onPlay = play,
        onToggleWatched = toggleWatched,
        youtube = hooks,
    )
}
