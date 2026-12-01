package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.YtChannel
import net.ssync.player.YtVideo

/**
 * a youtube channel on a phone, built like its tv page: the banner and the
 * channel's face, play the newest or shuffle, the years as chips (a year is
 * a season), and each video as a picture with its length, how far you got
 * and whether you watched it.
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
    var videos by remember { mutableStateOf<List<YtVideo>>(emptyList()) }
    var channel by remember { mutableStateOf<YtChannel?>(null) }
    var loading by remember { mutableStateOf(true) }
    var watchedIds by remember(channelId) { mutableStateOf<Set<String>>(emptySet()) }
    var year by remember(channelId) { mutableStateOf<String?>(null) }
    var aboutOpen by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val focusVideo = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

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
    val name = channel?.title ?: fallbackTitle
    val newestFirst = remember(videos) { videos.sortedByDescending { it.publishedAt.orEmpty() } }
    val years = remember(newestFirst) { newestFirst.mapNotNull { it.publishedAt?.take(4)?.takeIf { y -> y.length == 4 } }.distinct() }
    val shown = if (year == null) newestFirst else newestFirst.filter { it.publishedAt?.startsWith(year!!) == true }
    val allWatched = videos.isNotEmpty() && videos.all { it.id in watchedIds }

    fun play(v: YtVideo, upcoming: List<YtVideo> = emptyList()) {
        fun item(x: YtVideo) = ActivePlayable(
            itemType = "youtube", itemId = x.id, title = x.title, subtitle = name,
            artworkUrl = api.artwork.resolve(x.thumbnail), streamUrl = api.streamUrl("youtube", x.id), isVideo = true,
        )
        coordinator.playVideo(item(v), upcoming.map(::item))
    }

    // a recently added video opens its channel on it: scrolled to and marked
    LaunchedEffect(focusVideoId, shown) {
        val at = focusVideoId?.let { id -> shown.indexOfFirst { it.id == id } } ?: -1
        if (at >= 0) {
            runCatching { listState.scrollToItem(at + 2) }
            kotlinx.coroutines.delay(80L)
            runCatching { focusVideo.requestFocus() }
        }
    }

    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 120.dp)) {
        item(key = "hero") {
            Column {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 7f)) {
                    val banner = api.artwork.resolve(channel?.banner) ?: newestFirst.firstOrNull()?.thumbnail?.let { api.artwork.resolve(it) }
                    if (banner != null) {
                        AsyncImage(
                            model = banner, imageLoader = LocalSoulSyncImageLoader.current, contentDescription = null,
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2A0F12), Color(0xFF0E0E14)))))
                    }
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, SoulSyncColors.BgPrimary))))
                }
                Row(
                    Modifier.padding(horizontal = 18.dp).offset(y = (-34).dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Box(
                        Modifier.size(78.dp).clip(CircleShape).border(3.dp, SoulSyncColors.BgPrimary, CircleShape).background(Color(0xFF1F1F2A)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(name.take(1).uppercase(), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                        api.artwork.resolve(channel?.avatar)?.let {
                            AsyncImage(
                                model = it, imageLoader = LocalSoulSyncImageLoader.current, contentDescription = name,
                                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(CircleShape),
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f).padding(bottom = 4.dp)) {
                        Text(name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val watched = videos.count { it.id in watchedIds }
                        Text(
                            listOfNotNull(
                                channel?.handle?.takeIf { it.isNotBlank() },
                                "${videos.size} video${if (videos.size == 1) "" else "s"}",
                                if (watched > 0) "$watched watched" else null,
                            ).joinToString(" · "),
                            color = SoulSyncColors.TextSoft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Column(Modifier.offset(y = (-22).dp).padding(horizontal = 18.dp)) {
                    channel?.description?.takeIf { it.isNotBlank() }?.let { about ->
                        Text(
                            about, color = SoulSyncColors.TextSoft, fontSize = 13.sp, lineHeight = 18.sp,
                            maxLines = if (aboutOpen) 12 else 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { aboutOpen = !aboutOpen },
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val next = newestFirst.firstOrNull { it.id !in watchedIds } ?: newestFirst.firstOrNull()
                        ChannelButton(
                            label = if (next != null && next.id !in watchedIds && next != newestFirst.firstOrNull()) "Play next" else "Play newest",
                            primary = true, icon = Icons.Default.PlayArrow, enabled = next != null,
                        ) { next?.let { v -> play(v, newestFirst.dropWhile { it.id != v.id }.drop(1).take(20)) } }
                        ChannelButton("Shuffle", primary = false, icon = Icons.Default.Shuffle, enabled = videos.size > 1) {
                            val mixed = videos.shuffled()
                            mixed.firstOrNull()?.let { play(it, mixed.drop(1).take(30)) }
                        }
                        ChannelButton(
                            if (allWatched) "All watched" else "Mark watched",
                            primary = false, icon = Icons.Default.DoneAll, enabled = videos.isNotEmpty(),
                        ) {
                            val nowAll = !allWatched
                            val ids = videos.map { it.id }
                            watchedIds = if (nowAll) watchedIds + ids else watchedIds - ids.toSet()
                            scope.launch { api.markWatched("youtube", channelId, watched = nowAll, itemIds = ids) }
                        }
                    }
                }
            }
        }
        if (years.size > 1) {
            item(key = "years") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 10.dp),
                ) {
                    item { YearChip("All", year == null) { year = null } }
                    items(years) { y -> YearChip(y, year == y) { year = y } }
                }
            }
        } else {
            item(key = "years") { Spacer(Modifier.height(2.dp)) }
        }
        items(shown, key = { it.id }) { v ->
            val watched = v.id in watchedIds
            val target = v.id == focusVideoId
            val menuItem = MediaContextItem(
                itemType = "youtube", itemId = v.id, title = v.title, subtitle = name,
                artworkUrl = api.artwork.resolve(v.thumbnail), isVideo = true, actionsOnly = true,
                groupType = "youtube", groupId = channelId, groupTitle = name,
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 5.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (target) SoulSyncColors.Accent.copy(alpha = 0.14f) else Color.Transparent)
                    .then(if (target) Modifier.focusRequester(focusVideo) else Modifier)
                    .dpadFocusable(RoundedCornerShape(14.dp))
                    .clickable { play(v, shown.dropWhile { it.id != v.id }.drop(1).take(20)) }
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(150.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.05f))) {
                    api.artwork.resolve(v.thumbnail)?.let {
                        AsyncImage(
                            model = it, imageLoader = LocalSoulSyncImageLoader.current, contentDescription = v.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (watched) 0.55f else 1f },
                        )
                    }
                    v.durationSeconds?.takeIf { it > 0 }?.let { d ->
                        Text(
                            ytClock(d), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp).clip(RoundedCornerShape(4.dp))
                                .background(Color.Black.copy(alpha = 0.75f)).padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                    if (watched) {
                        Icon(
                            Icons.Default.CheckCircle, contentDescription = "Watched", tint = SoulSyncColors.AccentLight,
                            modifier = Modifier.align(Alignment.TopStart).padding(5.dp).size(18.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        v.title, color = if (watched) SoulSyncColors.TextSoft else Color.White, fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 19.sp,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        listOfNotNull(prettyYtDay(v.publishedAt), v.views?.let(::ytViews)).joinToString(" · "),
                        color = SoulSyncColors.TextSecondary, fontSize = 12.sp, maxLines = 1,
                    )
                }
                MoreActionsButton(item = menuItem, size = 38.dp, iconSize = 19.dp)
            }
        }
        if (shown.isEmpty()) {
            item { Text("No videos here yet.", color = SoulSyncColors.TextSoft, modifier = Modifier.padding(24.dp)) }
        }
    }
}

@Composable
private fun ChannelButton(
    label: String,
    primary: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(50))
            .background(
                if (primary) Brush.horizontalGradient(listOf(SoulSyncColors.Accent, SoulSyncColors.AccentLight))
                else Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.07f))),
            )
            .dpadFocusable(RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (primary) SoulSyncColors.OnAccent else Color.White, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = if (primary) SoulSyncColors.OnAccent else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun YearChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (selected) SoulSyncColors.OnAccent else Color.White,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.08f))
            .dpadFocusable(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

/** "Mar 4, 2026" from an iso date */
private fun prettyYtDay(raw: String?): String? {
    val d = raw?.take(10) ?: return null
    return runCatching {
        val parsed = java.time.LocalDate.parse(d)
        parsed.format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy"))
    }.getOrNull()
}
