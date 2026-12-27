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
    var tab by rememberKept("tab") { mutableStateOf(YtTab.FOR_YOU) }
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
        EmptyPage("YouTube", "No channels yet", "Follow a channel in SoulSync and its videos show up here.")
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

