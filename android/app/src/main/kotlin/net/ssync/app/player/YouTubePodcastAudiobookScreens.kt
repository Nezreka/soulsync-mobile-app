package net.ssync.app.player

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.filled.Flag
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import net.ssync.player.PageShelves
import net.ssync.player.MusicApiResult
import net.ssync.player.OwnedBook
import net.ssync.player.PlayerApiClient
import net.ssync.player.PodcastShow
import net.ssync.player.PodcastSub
import net.ssync.player.YtChannel
import net.ssync.player.YtVideo

private enum class YtTab(val label: String) {
    FOR_YOU("For you"),
    DOWNLOADED("Downloaded"),
    CHANNELS("Channels"),
    CATEGORIES("Categories"),
}

@Composable
fun YouTubeScreen(
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onChannelClick: (String, String) -> Unit,
    onDeviceRevoked: () -> Unit,
    /** a video opens its channel on it (channel id, channel title, video id), like an episode opens its show */
    onVideoClick: ((String, String, String) -> Unit)? = null,
) {
    val warmHit = HomeWarmCache.baseUrl == api.baseUrl &&
        (HomeWarmCache.ytChannels.isNotEmpty() || HomeWarmCache.ytDownloads.isNotEmpty() || HomeWarmCache.ytLatest.isNotEmpty())
    var channels by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.ytChannels else emptyList()) }
    var downloads by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.ytDownloads else emptyList()) }
    var latest by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.ytLatest else emptyList()) }
    var isLoading by remember(api.baseUrl) { mutableStateOf(!warmHit) }
    var tab by remember { mutableStateOf(YtTab.FOR_YOU) }
    val pageRows = rememberPageRows(api, "youtube")

    LaunchedEffect(api) {
        if (!warmHit) isLoading = true
        when (val r = api.fetchYoutubeOverview()) {
            is MusicApiResult.Success -> {
                channels = r.data.channels
                downloads = r.data.downloadedVideos
                latest = r.data.latest
                HomeWarmCache.ytChannels = r.data.channels
                HomeWarmCache.ytDownloads = r.data.downloadedVideos
                HomeWarmCache.ytLatest = r.data.latest
            }
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> Unit
        }
        isLoading = false
    }

    val videos = remember(downloads, latest) { (downloads + latest).distinctBy { it.id } }
    // marked on this page: the cards follow before it reloads
    val scope = rememberCoroutineScope()
    val watchedNow = remember(api.baseUrl) { mutableStateMapOf<String, Boolean>() }
    val channelLeft = remember(api.baseUrl) { mutableStateMapOf<String, Int>() }
    var askChannel by remember(api.baseUrl) { mutableStateOf<YtChannel?>(null) }
    val guest = LocalIsGuest.current

    if (isLoading) {
        LoadingBox()
        return
    }
    if (channels.isEmpty() && videos.isEmpty()) {
        EmptyBox("No YouTube channels or videos yet.")
        return
    }

    fun thumbOf(v: YtVideo): String? =
        api.artwork.resolve(v.thumbnail) ?: api.artwork.forItem("youtube", v.id)

    fun isWatched(v: YtVideo): Boolean = watchedNow[v.id] ?: v.watched
    // a finished video has the check, not a full bar
    fun barOf(v: YtVideo): Float? = if (isWatched(v)) null else v.progress
    fun setWatched(v: YtVideo, next: Boolean) {
        watchedNow[v.id] = next
        scope.launch { api.markWatched("youtube", v.id, watched = next) }
    }
    fun leftOf(ch: YtChannel): Int? = channelLeft[ch.id] ?: ch.unwatchedCount

    // long-press: play, download, info, watched or not
    fun ytContext(v: YtVideo, owned: Boolean = true) = MediaContextItem(
        itemType = "youtube",
        itemId = v.id,
        title = v.title,
        subtitle = v.channelTitle.orEmpty(),
        artworkUrl = thumbOf(v),
        streamUrl = api.streamUrl("youtube", v.id),
        isVideo = true,
        parentId = v.channelId,
        owned = owned,
        watched = isWatched(v),
        onSetWatched = { setWatched(v, it) },
    )

    fun channelContext(ch: YtChannel) = ytChannelContext(
        api, ch, leftOf(ch).takeUnless { guest },
        onOpen = { onChannelClick(ch.id, ch.title) },
        onMark = { askChannel = it },
    )

    fun playYt(v: YtVideo) {
        coordinator.playVideo(
            ActivePlayable(
                itemType = "youtube",
                itemId = v.id,
                title = v.title,
                subtitle = v.channelTitle.orEmpty(),
                artworkUrl = thumbOf(v),
                streamUrl = api.streamUrl("youtube", v.id),
                isVideo = true,
                parentId = v.channelId,
            ),
        )
    }

    // a card opens the video on its channel page; play is one more press there
    fun openYt(v: YtVideo) {
        val cid = v.channelId
        if (!cid.isNullOrBlank() && onVideoClick != null) onVideoClick(cid, v.channelTitle ?: "Channel", v.id) else playYt(v)
    }

    val isTv = LocalIsTv.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isTv) Modifier.background(
                    Brush.radialGradient(listOf(SoulSyncColors.Accent.copy(alpha = 0.12f), SoulSyncColors.Ink)),
                ) else Modifier,
            ),
    ) {
        BrowseHeaderAndTabs(
            title = "YouTube",
            tabs = YtTab.entries.map { it to it.label },
            selected = tab,
            onSelect = { tab = it },
        )

        Box(modifier = Modifier.fillMaxSize().padding(start = if (isTv) 62.dp else 0.dp)) {
        when (tab) {
            YtTab.FOR_YOU -> {
                val lead = downloads.firstOrNull() ?: latest.firstOrNull()
                val byChannel = remember(channels, videos) {
                    channels.mapNotNull { ch ->
                        val chVids = videos.filter { it.channelId == ch.id || it.channelTitle == ch.title }
                        if (chVids.isNotEmpty()) ch to chVids else null
                    }.take(10)
                }
                // each row as its own piece: the page's layout (the web player's YouTube page
                // draws from the same one) decides which show and in what order
                val downloadedRows: LazyListScope.() -> Unit = {
                    if (downloads.isNotEmpty()) {
                        item(key = "yt-downloads") {
                            MediaRail(
                                title = "Latest Downloads (${downloads.size})",
                                actionLabel = "All",
                                onAction = { tab = YtTab.DOWNLOADED },
                            ) {
                                items(downloads.take(24), key = { "dl-${it.id}" }) { v ->
                                    WideMediaCard(
                                        title = v.title,
                                        subtitle = v.channelTitle,
                                        artworkUrl = thumbOf(v),
                                        progress = barOf(v),
                                        watched = isWatched(v),
                                        contextItem = ytContext(v),
                                        onClick = { openYt(v) },
                                    )
                                }
                            }
                        }
                    }
                }
                val latestRows: LazyListScope.() -> Unit = {
                    if (latest.isNotEmpty()) {
                        item(key = "yt-latest") {
                            MediaRail(title = "New From Followed Channels") {
                                items(latest.take(24), key = { "lat-${it.id}" }) { v ->
                                    WideMediaCard(
                                        title = v.title,
                                        subtitle = v.channelTitle,
                                        artworkUrl = thumbOf(v),
                                        progress = barOf(v),
                                        watched = isWatched(v),
                                        contextItem = ytContext(v, owned = v.downloaded),
                                        onClick = { openYt(v) },
                                    )
                                }
                            }
                        }
                    }
                }
                val channelsRows: LazyListScope.() -> Unit = {
                    if (channels.isNotEmpty()) {
                        item(key = "yt-ch") {
                            MediaRail(
                                title = "Followed Channels (${channels.size})",
                                actionLabel = "All",
                                onAction = { tab = YtTab.CHANNELS },
                            ) {
                                items(channels, key = { it.id }) { ch ->
                                    SquareMediaCard(
                                        title = ch.title,
                                        subtitle = ytChannelLine(leftOf(ch), "${ch.downloadedCount} downloaded"),
                                        artworkUrl = api.artwork.resolve(ch.avatar),
                                        width = 112.dp,
                                        contextItem = channelContext(ch),
                                        badge = ch.copy(unwatchedCount = leftOf(ch)).unwatchedBadge,
                                        watched = ch.copy(unwatchedCount = leftOf(ch)).allWatched,
                                        onClick = { onChannelClick(ch.id, ch.title) },
                                    )
                                }
                            }
                        }
                    }
                }
                val byChannelRows: LazyListScope.() -> Unit = {
                    byChannel.forEach { (ch, chVids) ->
                        item(key = "yt-ch-${ch.id}") {
                            MediaRail(
                                title = ch.title,
                                actionLabel = "Channel",
                                onAction = { onChannelClick(ch.id, ch.title) },
                            ) {
                                items(chVids.take(12), key = { "${ch.id}-${it.id}" }) { v ->
                                    WideMediaCard(
                                        title = v.title,
                                        subtitle = ch.title,
                                        artworkUrl = thumbOf(v),
                                        progress = barOf(v),
                                        watched = isWatched(v),
                                        contextItem = ytContext(v),
                                        onClick = { openYt(v) },
                                    )
                                }
                            }
                        }
                    }
                }
                val nowMs = remember { System.currentTimeMillis() }
                val sections: Map<String, LazyListScope.() -> Unit> = mapOf(
                    "downloaded" to downloadedRows, "latest" to latestRows,
                    "channels" to channelsRows, "by-channel" to byChannelRows,
                )
                LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), modifier = Modifier.fillMaxSize()) {
                    if (lead != null) {
                        item(key = "yt-lead") {
                            HeroSpotlight(
                                title = lead.title,
                                subtitle = lead.channelTitle.orEmpty(),
                                backdropUrl = thumbOf(lead),
                                eyebrow = "Latest Video",
                                onPlay = { playYt(lead) },
                            )
                        }
                    }
                    pageRows.rows.forEach { row ->
                        val piece = sections[row.id]
                        if (piece != null) {
                            piece()
                        } else {
                            // the rows cut from the videos themselves: this week, by length, most viewed
                            val shelf = PageShelves.youtube(row.id, videos, nowMs)
                            if (shelf != null && shelf.items.isNotEmpty()) {
                                item(key = "yt-${shelf.key}") {
                                    MediaRail(title = shelf.title) {
                                        items(shelf.items, key = { "${shelf.key}-${it.id}" }) { v ->
                                            WideMediaCard(
                                                title = v.title,
                                                subtitle = v.channelTitle,
                                                artworkUrl = thumbOf(v),
                                                progress = barOf(v),
                                                watched = isWatched(v),
                                                contextItem = ytContext(v),
                                                onClick = { openYt(v) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item(key = "customize") { CustomizePageButton { pageRows.editing = true } }
                }
                PageRowsEditor(pageRows, "YouTube")
            }

            YtTab.DOWNLOADED -> {
                val dlList = downloads.ifEmpty { videos }
                if (dlList.isEmpty()) {
                    EmptyBox("No downloaded YouTube videos yet.")
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
                        items(dlList, key = { it.id }) { v ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 5.dp)
                                    .tvArtFocus(RoundedCornerShape(12.dp))
                                    .clickable { openYt(v) },
                                colors = CardDefaults.cardColors(containerColor = SoulSyncColors.Card),
                                border = BorderStroke(1.dp, SoulSyncColors.Line),
                            ) {
                                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(width = 118.dp, height = 68.dp).clip(RoundedCornerShape(8.dp))) {
                                        SoulSyncArtwork(
                                            url = thumbOf(v),
                                            contentDescription = v.title,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        CardProgressBar(barOf(v), Modifier.align(Alignment.BottomCenter))
                                        if (isWatched(v)) WatchedCornerCheck(Modifier.align(Alignment.TopEnd).padding(4.dp))
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(v.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(v.channelTitle.orEmpty(), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                    }
                                    MoreActionsButton(
                                        item = MediaContextItem(
                                            itemType = "youtube",
                                            itemId = v.id,
                                            title = v.title,
                                            subtitle = v.channelTitle.orEmpty(),
                                            artworkUrl = thumbOf(v),
                                            isVideo = true,
                                            actionsOnly = true,
                                            watched = isWatched(v),
                                            onSetWatched = { setWatched(v, it) },
                                        ),
                                        size = 40.dp,
                                        iconSize = 20.dp,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            YtTab.CHANNELS -> {
                if (channels.isEmpty()) {
                    EmptyBox("No YouTube channels followed yet.")
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = if (LocalIsTv.current) 220.dp else 140.dp),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(channels, key = { it.id }) { ch ->
                            SquareMediaCard(
                                title = ch.title,
                                subtitle = ytChannelLine(leftOf(ch), "${ch.downloadedCount} videos"),
                                artworkUrl = api.artwork.resolve(ch.avatar),
                                contextItem = channelContext(ch),
                                badge = ch.copy(unwatchedCount = leftOf(ch)).unwatchedBadge,
                                watched = ch.copy(unwatchedCount = leftOf(ch)).allWatched,
                                onClick = { onChannelClick(ch.id, ch.title) },
                            )
                        }
                    }
                }
            }

            YtTab.CATEGORIES -> {
                val quick = remember(videos) { videos.filter { (it.durationSeconds ?: 0) in 1..599 } }
                val sitDown = remember(videos) { videos.filter { (it.durationSeconds ?: 0) in 600..1799 } }
                val longVids = remember(videos) { videos.filter { (it.durationSeconds ?: 0) >= 1800 } }
                LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), modifier = Modifier.fillMaxSize()) {
                    if (quick.isNotEmpty()) {
                        item {
                            MediaRail("Quick watches · under 10 minutes") {
                                items(quick.take(18), key = { it.id }) { v ->
                                    WideMediaCard(
                                        title = v.title,
                                        subtitle = v.channelTitle,
                                        artworkUrl = thumbOf(v),
                                        progress = barOf(v),
                                        watched = isWatched(v),
                                        contextItem = ytContext(v),
                                        onClick = { openYt(v) },
                                    )
                                }
                            }
                        }
                    }
                    if (sitDown.isNotEmpty()) {
                        item {
                            MediaRail("Sit-down watches · 10 to 30 minutes") {
                                items(sitDown.take(18), key = { it.id }) { v ->
                                    WideMediaCard(
                                        title = v.title,
                                        subtitle = v.channelTitle,
                                        artworkUrl = thumbOf(v),
                                        progress = barOf(v),
                                        watched = isWatched(v),
                                        contextItem = ytContext(v),
                                        onClick = { openYt(v) },
                                    )
                                }
                            }
                        }
                    }
                    if (longVids.isNotEmpty()) {
                        item {
                            MediaRail("Long watches · 30 minutes or more") {
                                items(longVids.take(18), key = { it.id }) { v ->
                                    WideMediaCard(
                                        title = v.title,
                                        subtitle = v.channelTitle,
                                        artworkUrl = thumbOf(v),
                                        progress = barOf(v),
                                        watched = isWatched(v),
                                        contextItem = ytContext(v),
                                        onClick = { openYt(v) },
                                    )
                                }
                            }
                        }
                    }
                    if (quick.isEmpty() && sitDown.isEmpty() && longVids.isEmpty()) {
                        item {
                            MediaRail("All Videos") {
                                items(videos.take(24), key = { it.id }) { v ->
                                    WideMediaCard(
                                        title = v.title,
                                        subtitle = v.channelTitle,
                                        artworkUrl = thumbOf(v),
                                        progress = barOf(v),
                                        watched = isWatched(v),
                                        contextItem = ytContext(v),
                                        onClick = { openYt(v) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
    askChannel?.let { ch ->
        YtChannelMarkAsk(
            channel = ch.copy(unwatchedCount = leftOf(ch)),
            onDismiss = { askChannel = null },
            onConfirm = { watched ->
                askChannel = null
                channelLeft[ch.id] = if (watched) 0 else maxOf(ch.videoCount, ch.downloadedCount, ch.unwatchedCount ?: 0)
                videos.filter { it.channelId == ch.id }.forEach { watchedNow[it.id] = watched }
                scope.launch { api.markWatched("youtube_channel", ch.id, watched = watched) }
            },
        )
    }
}

@Composable
fun PodcastsScreen(
    api: PlayerApiClient,
    onPodcastClick: (PodcastSub) -> Unit,
    onDeviceRevoked: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val warmHit = HomeWarmCache.baseUrl == api.baseUrl && HomeWarmCache.podcasts.isNotEmpty()
    var subs by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.podcasts else emptyList()) }
    var isLoading by remember(api.baseUrl) { mutableStateOf(!warmHit) }

    LaunchedEffect(api) {
        if (!warmHit) isLoading = true
        when (val r = api.fetchPodcastSubs()) {
            is MusicApiResult.Success -> {
                subs = r.data
                HomeWarmCache.podcasts = r.data
            }
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> Unit
        }
        isLoading = false
    }

    if (isLoading && subs.isEmpty()) {
        LoadingBox()
        return
    }
    if (subs.isEmpty()) {
        EmptyBox("No podcast subscriptions yet.")
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isTv) Modifier.background(
                    Brush.radialGradient(listOf(SoulSyncColors.Accent.copy(alpha = 0.12f), SoulSyncColors.Ink)),
                ) else Modifier,
            ),
    ) {
        if (isTv) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(start = 78.dp, end = 32.dp, top = 20.dp, bottom = 8.dp),
            ) {
                Text("Podcasts", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                Text("${subs.size} shows", color = Color.White.copy(alpha = 0.56f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = if (isTv) 168.dp else 140.dp),
            contentPadding = PaddingValues(start = if (isTv) 78.dp else 16.dp, end = if (isTv) 32.dp else 16.dp, top = 12.dp, bottom = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(subs, key = { it.id }) { sub ->
                SquareMediaCard(
                    title = sub.title,
                    subtitle = sub.author,
                    artworkUrl = api.artwork.resolve(sub.artworkUrl),
                    fallbackIcon = Icons.Default.Podcasts,
                    onClick = { onPodcastClick(sub) },
                )
            }
        }
    }
}

@Composable
fun PodcastDetailScreen(
    sub: PodcastSub,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onDeviceRevoked: () -> Unit,
) {
    var show by remember { mutableStateOf<PodcastShow?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var watchedIds by remember(sub.id) { mutableStateOf<Set<String>>(emptySet()) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(sub.feedUrl, api) {
        isLoading = true
        when (val r = api.fetchPodcastShow(sub.feedUrl)) {
            is MusicApiResult.Success -> show = r.data
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> Unit
        }
        (api.fetchWatchedIds("podcast_episode") as? MusicApiResult.Success)?.let { watchedIds = it.data }
        isLoading = false
    }

    if (isLoading) {
        LoadingBox()
        return
    }
    val episodes = show?.episodes.orEmpty()
    val allEpisodeKeys = remember(episodes) {
        episodes.map { (it.guid ?: it.enclosureUrl ?: it.title).take(200) }
    }
    val allPlayed = allEpisodeKeys.isNotEmpty() && allEpisodeKeys.all { it in watchedIds }
    val isTv = LocalIsTv.current
    val coverUrl = api.artwork.resolve(show?.artworkUrl ?: sub.artworkUrl)
    val toggleAllPlayed: () -> Unit = {
        val next = !allPlayed
        watchedIds = if (next) watchedIds + allEpisodeKeys else watchedIds - allEpisodeKeys.toSet()
        scope.launch {
            api.markWatched("podcast_episode", sub.id.toString(), watched = next, itemIds = allEpisodeKeys)
        }
    }
    val podcastMenu = MediaContextItem(
        itemType = "podcast",
        itemId = sub.id.toString(),
        title = sub.title,
        subtitle = sub.author.orEmpty(),
        artworkUrl = coverUrl,
        actionsOnly = true,
        groupTitle = sub.title,
    )
    // the newest episode that has audio: what "Play latest" plays
    val latest = episodes.firstOrNull { it.enclosureUrl != null }
    LazyColumn(
        contentPadding = if (isTv) PaddingValues(start = 40.dp, end = 40.dp, bottom = 32.dp) else PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isTv) item(key = "tv-header") {
            TvPodcastHeader(
                title = sub.title,
                author = sub.author ?: show?.author,
                description = show?.description,
                coverUrl = coverUrl,
                meta = listOfNotNull(
                    "${episodes.size} ${if (episodes.size == 1) "episode" else "episodes"}",
                    prettyDay(episodes.firstOrNull()?.pubDate)?.let { "latest $it" },
                ).joinToString("  ·  "),
                allPlayed = allPlayed,
                canMarkAll = allEpisodeKeys.isNotEmpty(),
                onPlayLatest = latest?.let { ep ->
                    {
                        coordinator.playAudio(
                            ActivePlayable(
                                itemType = "podcast_episode",
                                itemId = (ep.guid ?: ep.enclosureUrl ?: ep.title).take(200),
                                title = ep.title,
                                subtitle = sub.title,
                                artworkUrl = api.artwork.resolve(ep.artworkUrl ?: sub.artworkUrl),
                                streamUrl = ep.enclosureUrl!!,
                            ),
                        )
                    }
                },
                onToggleAllPlayed = toggleAllPlayed,
                menuItem = podcastMenu,
            )
        }
        if (!isTv) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SoulSyncArtwork(
                    url = api.artwork.resolve(show?.artworkUrl ?: sub.artworkUrl),
                    contentDescription = sub.title,
                    fallbackIcon = Icons.Default.Podcasts,
                    modifier = Modifier.size(88.dp).clip(RoundedCornerShape(12.dp)),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(sub.title, style = MaterialTheme.typography.titleLarge)
                    Text(sub.author.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (allEpisodeKeys.isNotEmpty()) {
                    TvAwareOutlinedButton(
                        onClick = toggleAllPlayed,
                        border = BorderStroke(1.dp, if (allPlayed) SoulSyncColors.Accent else Color.White.copy(alpha = 0.25f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (allPlayed) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.Transparent,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.dpadFocusable(),
                    ) {
                        Text(if (allPlayed) "✓ All Played" else "Mark All Played", fontSize = 12.sp)
                    }
                }
                // the newest episodes on the phone, and smart downloads that keep them coming
                MoreActionsButton(item = podcastMenu, outlined = true)
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
        items(episodes) { ep ->
            // the episode's own audio: the server has no podcast stream to fall back on
            val stream = ep.enclosureUrl
            // the web player's key for an episode, so a resume carries between them
            val episodeKey = (ep.guid ?: ep.enclosureUrl ?: ep.title).take(200)
            val isWatched = episodeKey in watchedIds
            var showEpReport by remember(ep.guid ?: ep.title) { mutableStateOf(false) }
            val menuItem = MediaContextItem(
                itemType = "podcast_episode",
                itemId = "${sub.id}:$episodeKey",
                title = ep.title,
                subtitle = sub.title,
                artworkUrl = api.artwork.resolve(ep.artworkUrl ?: sub.artworkUrl),
                owned = stream != null,
                actionsOnly = true,
                parentId = sub.id.toString(),
                groupType = "podcast",
                groupId = sub.id.toString(),
                groupTitle = sub.title,
                onReport = { showEpReport = true },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    SimpleTrackRow(
                        title = ep.title,
                        subtitle = listOfNotNull(
                            prettyDay(ep.pubDate),
                            ep.durationSeconds?.let { "${it / 60}m" },
                            if (isWatched) "Played" else null,
                        ).joinToString(" • "),
                        artworkUrl = api.artwork.resolve(ep.artworkUrl ?: sub.artworkUrl),
                        contextItem = menuItem,
                        onClick = {
                            if (stream == null) return@SimpleTrackRow
                            coordinator.playAudio(
                                ActivePlayable(
                                    itemType = "podcast_episode",
                                    itemId = episodeKey,
                                    title = ep.title,
                                    subtitle = sub.title,
                                    artworkUrl = api.artwork.resolve(ep.artworkUrl ?: sub.artworkUrl),
                                    streamUrl = stream,
                                ),
                            )
                        },
                    )
                }
                IconButton(
                    onClick = {
                        val next = !isWatched
                        watchedIds = if (next) watchedIds + episodeKey else watchedIds - episodeKey
                        scope.launch {
                            api.markWatched("podcast_episode", episodeKey, watched = next)
                        }
                    },
                    modifier = Modifier.size(40.dp).dpadFocusable(),
                ) {
                    Icon(
                        imageVector = if (isWatched) Icons.Default.CheckCircle else Icons.Default.Visibility,
                        contentDescription = if (isWatched) "Mark unwatched" else "Mark watched",
                        tint = if (isWatched) SoulSyncColors.AccentLight else SoulSyncColors.TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                MoreActionsButton(item = menuItem, size = 40.dp, iconSize = 20.dp)
            }
            if (showEpReport) {
                ReportIssueDialog(
                    api = api,
                    itemType = "podcast_episode",
                    itemId = episodeKey,
                    title = ep.title,
                    subtitle = sub.title,
                    onDismiss = { showEpReport = false },
                )
            }
        }
    }
}

@Composable
fun AudiobooksScreen(
    api: PlayerApiClient,
    onBookClick: (OwnedBook) -> Unit,
    onDeviceRevoked: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val warmHit = HomeWarmCache.baseUrl == api.baseUrl && HomeWarmCache.books.isNotEmpty()
    var books by remember(api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.books else emptyList()) }
    var isLoading by remember(api.baseUrl) { mutableStateOf(!warmHit) }

    LaunchedEffect(api) {
        if (!warmHit) isLoading = true
        when (val r = api.fetchAudiobooks()) {
            is MusicApiResult.Success -> {
                books = r.data
                HomeWarmCache.books = r.data
            }
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> Unit
        }
        isLoading = false
    }

    // a link to one book (a review, a rating): open it once the list is here
    LaunchedEffect(books) {
        val want = TitleLinks.audiobook ?: return@LaunchedEffect
        books.firstOrNull { it.asin == want }?.let {
            TitleLinks.audiobook = null
            onBookClick(it)
        }
    }
    if (isLoading && books.isEmpty()) {
        LoadingBox()
        return
    }
    if (books.isEmpty()) {
        EmptyBox("No audiobooks in your library yet.")
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isTv) Modifier.background(
                    Brush.radialGradient(listOf(SoulSyncColors.Accent.copy(alpha = 0.12f), SoulSyncColors.Ink)),
                ) else Modifier,
            ),
    ) {
        if (isTv) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(start = 78.dp, end = 32.dp, top = 20.dp, bottom = 8.dp),
            ) {
                Text("Audiobooks", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                Text("${books.size} titles", color = Color.White.copy(alpha = 0.56f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = if (isTv) 168.dp else 140.dp),
            contentPadding = PaddingValues(start = if (isTv) 78.dp else 16.dp, end = if (isTv) 32.dp else 16.dp, top = 12.dp, bottom = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
        items(books, key = { it.asin }) { book ->
            SquareMediaCard(
                title = book.title,
                subtitle = book.author,
                artworkUrl = api.artwork.resolve(book.coverUrl),
                fallbackIcon = Icons.Default.Headphones,
                onClick = { onBookClick(book) },
            )
        }
        }
    }
}

@Composable
fun AudiobookDetailScreen(
    book: OwnedBook,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
) {
    val scope = rememberCoroutineScope()
    var bookWatched by remember(book.asin) { mutableStateOf(false) }
    LaunchedEffect(book.asin, api) {
        (api.fetchWatchedIds("audiobook") as? MusicApiResult.Success)?.let {
            bookWatched = book.asin in it.data
        }
    }
    val bookRate = remember(book.asin) {
        RateTarget(
            "audiobook", book.asin,
            net.ssync.player.RateMeta(title = book.title, subtitle = book.author, artwork = book.coverUrl, href = "/player/audiobooks/${book.asin}"),
        )
    }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SoulSyncArtwork(
            url = api.artwork.resolve(book.coverUrl),
            contentDescription = book.title,
            fallbackIcon = Icons.Default.Headphones,
            modifier = Modifier.size(200.dp).clip(RoundedCornerShape(16.dp)),
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(book.title, style = MaterialTheme.typography.headlineMedium)
        if (!book.author.isNullOrBlank()) {
            Text("By ${book.author}", style = MaterialTheme.typography.titleMedium, color = SoulSyncColors.TextSoft)
        }
        if (!book.narrator.isNullOrBlank()) {
            Text("Narrated by ${book.narrator}", style = MaterialTheme.typography.bodyMedium)
        }
        book.runtimeMinutes?.let { mins ->
            Text("${mins / 60}h ${mins % 60}m", style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(modifier = Modifier.height(12.dp))
        HeroRating(api, bookRate)
        Spacer(modifier = Modifier.height(16.dp))
        // partway through: Resume 1:02:03 and Start over, like the web
        val bookResumeMs = rememberResumePoint(api, "audiobook", book.asin)
        val bookPlayable = ActivePlayable(
            itemType = "audiobook",
            itemId = book.asin,
            title = book.title,
            subtitle = book.author.orEmpty(),
            artworkUrl = api.artwork.resolve(book.coverUrl),
            streamUrl = api.streamUrl("audiobook", book.asin),
        )
        AudiobookActions(
            resumeMs = bookResumeMs,
            watched = bookWatched,
            onPlay = { coordinator.playAudio(bookPlayable.resumeAt(bookResumeMs)) },
            onStartOver = { coordinator.playAudio(bookPlayable.startOverFrom(bookResumeMs)) },
            onToggleWatched = {
                val next = !bookWatched
                bookWatched = next
                scope.launch {
                    api.markWatched("audiobook", book.asin, watched = next)
                }
            },
            // download, info and report live behind one ⋯
            menuItem = MediaContextItem(
                itemType = "audiobook",
                itemId = book.asin,
                title = book.title,
                subtitle = book.author.orEmpty(),
                artworkUrl = api.artwork.resolve(book.coverUrl),
                actionsOnly = true,
                groupTitle = book.title,
            ),
            // the book's stars beside Watched (ratings-reviews)
            rate = { PhoneRateButton(api, bookRate, book.title, book.author, book.coverUrl, height = 50.dp) },
        )
        Spacer(modifier = Modifier.height(18.dp))
        ServerReviewsSection(api, bookRate, book.title)
    }
}

/** "2026-11-27T08:00:01+00:00" reads as "Nov 27, 2026"; anything else passes through */
private fun prettyDay(raw: String?): String? {
    val t = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val d = t.take(10)
    if (d.length != 10 || d[4] != '-' || d[7] != '-') return t
    val y = d.substring(0, 4).toIntOrNull() ?: return t
    val m = d.substring(5, 7).toIntOrNull() ?: return t
    val day = d.substring(8, 10).toIntOrNull() ?: return t
    val mon = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec").getOrNull(m - 1) ?: return t
    return "$mon $day, $y"
}

/**
 * the podcast page's top on a tv, in the cinema style of the movie and show
 * pages: the show's art across the top under a dark fade, a big cover, the
 * words, then the actions. the phone keeps its compact header.
 */
@Composable
private fun TvPodcastHeader(
    title: String,
    author: String?,
    description: String?,
    coverUrl: String?,
    meta: String,
    allPlayed: Boolean,
    canMarkAll: Boolean,
    onPlayLatest: (() -> Unit)?,
    onToggleAllPlayed: () -> Unit,
    menuItem: MediaContextItem,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 18.dp)
            .clip(RoundedCornerShape(18.dp)),
    ) {
        // the art, dimmed, behind everything (no blur: the shield is android 11)
        SoulSyncArtwork(
            url = coverUrl,
            contentDescription = null,
            fallbackIcon = Icons.Default.Podcasts,
            modifier = Modifier.matchParentSize(),
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        0f to SoulSyncColors.BgPrimary.copy(alpha = 0.97f),
                        0.55f to SoulSyncColors.BgPrimary.copy(alpha = 0.90f),
                        1f to SoulSyncColors.BgPrimary.copy(alpha = 0.62f),
                    ),
                ),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SoulSyncArtwork(
                url = coverUrl,
                contentDescription = title,
                fallbackIcon = Icons.Default.Podcasts,
                modifier = Modifier.size(196.dp).clip(RoundedCornerShape(14.dp)),
            )
            Spacer(modifier = Modifier.width(28.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!author.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(author, color = Color.White.copy(alpha = 0.82f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                if (meta.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(meta, color = Color.White.copy(alpha = 0.62f), fontSize = 13.sp)
                }
                if (!description.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        // feeds send html: show the words
                        text = description.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim(),
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (onPlayLatest != null) {
                        TvAwareButton(
                            onClick = onPlayLatest,
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = SoulSyncColors.Ink),
                            modifier = Modifier.dpadFocusable(onLightSurface = true),
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Play latest", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                    if (canMarkAll) {
                        TvAwareOutlinedButton(
                            onClick = onToggleAllPlayed,
                            border = BorderStroke(1.dp, if (allPlayed) SoulSyncColors.Accent else Color.White.copy(alpha = 0.25f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (allPlayed) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.Transparent,
                                contentColor = Color.White,
                            ),
                            modifier = Modifier.dpadFocusable(),
                        ) {
                            Text(if (allPlayed) "✓ All Played" else "Mark All Played", fontSize = 13.sp)
                        }
                    }
                    MoreActionsButton(item = menuItem, outlined = true)
                }
            }
        }
    }
}

/**
 * which buttons share a line on the audiobook page. partway through, Resume
 * and Start over get a line to themselves: four buttons in one row clipped
 * "Resume 1:02:03" on a 360 dp phone
 */
internal fun audiobookActionRows(resuming: Boolean): List<List<String>> =
    if (resuming) listOf(listOf("resume", "start_over"), listOf("watched", "more"))
    else listOf(listOf("play", "watched", "more"))

@Composable
private fun AudiobookActions(
    resumeMs: Long,
    watched: Boolean,
    onPlay: () -> Unit,
    onStartOver: () -> Unit,
    onToggleWatched: () -> Unit,
    menuItem: MediaContextItem,
    /** the Rate button (only shows on a server with ratings), drawn before the ⋯ */
    rate: (@Composable () -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        audiobookActionRows(resuming = resumeMs > 0L).forEach { line ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                line.forEach { b ->
                    when (b) {
                        "play", "resume" -> TvAwareButton(
                            onClick = onPlay,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SoulSyncColors.Accent,
                                contentColor = SoulSyncColors.OnAccent,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier.weight(1f).height(50.dp).dpadFocusable(),
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                if (b == "resume") net.ssync.player.ResumeRules.resumeLabel(resumeMs) else "Listen",
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                        "start_over" -> TvAwareOutlinedButton(
                            onClick = onStartOver,
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.Transparent, contentColor = Color.White),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier.weight(1f).height(50.dp).dpadFocusable(),
                        ) {
                            Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Start over", fontSize = 13.sp, maxLines = 1)
                        }
                        "watched" -> TvAwareOutlinedButton(
                            onClick = onToggleWatched,
                            border = BorderStroke(1.dp, if (watched) SoulSyncColors.Accent else Color.White.copy(alpha = 0.25f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (watched) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.Transparent,
                                contentColor = Color.White,
                            ),
                            modifier = Modifier.height(50.dp).dpadFocusable(),
                        ) {
                            Icon(
                                imageVector = if (watched) Icons.Default.CheckCircle else Icons.Default.Visibility,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (watched) "Watched" else "Mark Watched", fontSize = 13.sp, maxLines = 1)
                        }
                        else -> {
                            rate?.invoke()
                            MoreActionsButton(item = menuItem, size = 50.dp, iconSize = 22.dp, outlined = true)
                        }
                    }
                }
            }
        }
    }
}
