package net.ssync.app.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkRemove
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.SendToMobile
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.SongRefPayload

data class MediaContextItem(
    val itemType: String, // "movie", "show", "season", "episode", "album", "track", "audiobook", "podcast", "youtube"
    val itemId: String,
    val title: String,
    val subtitle: String = "",
    val artworkUrl: String? = null,
    val streamUrl: String? = null,
    val isVideo: Boolean = false,
    val parentId: String? = null,
    val onOpenDetails: (() -> Unit)? = null,
    val onPlayOverride: (() -> Unit)? = null,
    val songRef: SongRefPayload? = null,
    val owned: Boolean = true,
    val onRequest: (() -> Unit)? = null,
    // a page's own report flow; null uses the plain report dialog where the type has one
    val onReport: (() -> Unit)? = null,
    // a title page's report: playback's sheet, about this title (and the copy it asks for)
    val report: ReportIssueTarget? = null,
    // the ⋯ on a detail page: play, queue and watchlist already sit in the hero
    val actionsOnly: Boolean = false,
    val groupTitle: String = "",
    val sortIndex: Int = 0,
    // where a download sits on the Downloads screen when it isn't the usual show or album
    val groupType: String = "",
    val groupId: String = "",
    // a detail page's own rows, listed first (watch trailer, watch party, mark watched...)
    val extraActions: List<ContextExtraAction> = emptyList(),
    // watched or not, when the page knows: with onSetWatched the menu offers the flip
    // and the page saves it (the menu's own scope ends when it closes)
    val watched: Boolean? = null,
    val onSetWatched: ((Boolean) -> Unit)? = null,
    // what a one-time link to it is, when its type and id don't say (a season)
    val shareAs: net.ssync.player.ShareLinkAsk? = null,
)

/** "Mark watched" / "Mark unwatched" for a card the page knows the state of */
@Composable
private fun WatchedMenuRow(item: MediaContextItem, onDismiss: () -> Unit) {
    val set = item.onSetWatched ?: return
    val watched = item.watched ?: return
    ContextMenuRow(
        icon = if (watched) Icons.Default.Visibility else Icons.Default.CheckCircle,
        label = if (watched) "Mark unwatched" else "Mark watched",
        onClick = {
            onDismiss()
            set(!watched)
        },
    )
}

/** one row a page adds to its ⋯ menu; the menu closes before [onClick] runs */
data class ContextExtraAction(
    val icon: ImageVector,
    val label: String,
    val detail: String? = null,
    val onClick: () -> Unit,
)

private val PLAIN_REPORT_TYPES = setOf("track", "episode", "movie", "audiobook", "podcast_episode", "youtube")

/** builds the menu item for a track row from what the row already has */
fun ActivePlayable.toContextItem(songRef: SongRefPayload? = null) = MediaContextItem(
    itemType = itemType,
    itemId = itemId,
    title = title,
    subtitle = subtitle,
    artworkUrl = artworkUrl,
    streamUrl = streamUrl,
    isVideo = isVideo,
    parentId = parentId,
    songRef = songRef,
)

/** the ⋯ on a row or a detail page; opens the same menu as a long press */
@Composable
fun MoreActionsButton(
    item: MediaContextItem,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 34.dp,
    iconSize: androidx.compose.ui.unit.Dp = 18.dp,
    tint: Color = SoulSyncColors.TextSecondary,
    outlined: Boolean = false,
    /** what a screen reader says: a song row names its song */
    label: String = "More actions",
) {
    val openContext = LocalMediaContextMenu.current
    androidx.compose.material3.IconButton(
        onClick = { openContext(item) },
        modifier = modifier
            .size(size)
            .then(
                if (outlined) Modifier.border(1.dp, SoulSyncColors.Line, androidx.compose.foundation.shape.CircleShape)
                else Modifier,
            )
            .dpadFocusable(androidx.compose.foundation.shape.CircleShape),
    ) {
        Icon(
            imageVector = Icons.Default.MoreHoriz,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

/** what a phone can put on a tv with play on */
internal val REMOTE_PLAYABLE = setOf("movie", "episode", "youtube", "track")

/** what can be sent to someone: what the server keeps notes on */
internal val SHAREABLE_KINDS = setOf("movie", "show", "episode", "track", "album", "audiobook", "youtube", "podcast_episode")

val LocalMediaContextMenu = staticCompositionLocalOf<(MediaContextItem) -> Unit> { {} }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaContextMenuSheet(
    item: MediaContextItem,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val downloads by OfflineDownloads.tasks.collectAsState()
    val dlKey = net.ssync.player.offlineKey(item.itemType, item.itemId)
    val savedDownload = downloads.firstOrNull { it.key == dlKey }
    val isTv = net.ssync.pairing.ui.LocalIsTv.current
    var dlSheet by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var showPlaylistSheet by remember { mutableStateOf(false) }
    var showAdventure by remember { mutableStateOf(false) }
    var showVideoPlaylistSheet by remember { mutableStateOf(false) }
    var infoSheet by remember { mutableStateOf(false) }
    var reportOpen by remember { mutableStateOf(false) }
    var shareOpen by remember { mutableStateOf(false) }
    var rateOpen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { SocialHub.ensure(api) }
    // a one-time link for someone with no account: a phone's to send on, a tv has no way to
    val linkAsk = item.shareAs ?: if (item.owned) net.ssync.player.ShareLinks.ask(item.itemType, item.itemId) else null
    val mayLink = !isTv && !LocalIsGuest.current && !LocalVisiting.current && linkAsk != null
    var linkOpen by remember { mutableStateOf(false) }
    LaunchedEffect(mayLink) { if (mayLink) ShareLinksHub.ensure(api) }
    // the tvs this phone can drive (play on): play it there, or up next there
    var screens by remember { mutableStateOf<List<net.ssync.player.RemoteTarget>>(emptyList()) }
    LaunchedEffect(Unit) {
        if (!isTv && item.itemType in REMOTE_PLAYABLE) {
            screens = (api.fetchRemoteTargets() as? net.ssync.player.MusicApiResult.Success)?.data.orEmpty()
        }
    }
    // a guest plays and opens things, and keeps or asks for nothing
    val guest = LocalIsGuest.current
    val visiting = LocalVisiting.current
    // on the watchlist or not: the menu offers add or remove, never both (nothing until it's known)
    val offersWatchlist = !guest && !item.actionsOnly && item.owned && item.itemType in WatchlistMenu.KINDS
    var watchlistAction by remember { mutableStateOf<WatchlistMenuAction?>(null) }
    LaunchedEffect(offersWatchlist) {
        if (offersWatchlist) {
            val list = (api.fetchWatchlist() as? MusicApiResult.Success)?.data
            watchlistAction = WatchlistMenu.action(list, item.itemType, item.itemId)
        }
    }
    val canReport = !guest && (item.report != null || item.onReport != null || item.itemType in PLAIN_REPORT_TYPES)

    val kindLabel = when (item.itemType) {
        "movie" -> "Movie"
        "show" -> "TV Series"
        "season" -> "Season"
        "episode" -> "Episode"
        "album" -> "Album"
        "track" -> "Track"
        "audiobook" -> "Audiobook"
        "podcast" -> "Podcast"
        "youtube" -> "YouTube"
        "youtube_channel" -> "Channel"
        "home" -> "Home video"
        else -> "Media"
    }

    // partway through: "Play from beginning" (no title page needed, a podcast episode has none)
    val fromStartUrl = item.streamUrl?.takeIf { it.isNotBlank() }
        ?: api.streamUrl(item.itemType, item.itemId).takeIf { item.itemType in setOf("movie", "episode", "youtube", "home", "audiobook") }
    val menuResumeMs = rememberResumePoint(
        api, item.itemType,
        item.itemId.takeIf { item.owned && fromStartUrl != null && item.itemType in net.ssync.player.ResumeRules.RESUMABLE_TYPES },
    )
    val offersFromStart = net.ssync.player.ResumeRules.offersPlayFromBeginning(item.itemType, item.owned && fromStartUrl != null, menuResumeMs)

    // single items and whole groups; a tv sends them to a phone instead
    val canDownload = !guest && item.owned &&
        item.itemType in setOf("movie", "episode", "track", "youtube", "home", "audiobook", "podcast", "podcast_episode", "show", "season", "album", "artist", "playlist")

    if (!dlSheet && !infoSheet && !reportOpen && !showVideoPlaylistSheet && !rateOpen && !linkOpen) AdaptiveTvSheet(
        onDismissRequest = onDismiss,
        containerColor = SoulSyncColors.Panel2,
        contentColor = Color.White,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Header with Artwork + Title + Type
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(bottom = 10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF1D2030))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp)),
                ) {
                    SoulSyncArtwork(
                        url = item.artworkUrl,
                        contentDescription = item.title,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = item.title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOfNotNull(kindLabel, item.subtitle.takeIf { it.isNotBlank() }).joinToString(" · "),
                        color = SoulSyncColors.TextSecondary,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            Spacer(modifier = Modifier.height(4.dp))

            // the page's own rows
            item.extraActions.forEach { a ->
                ContextMenuRow(
                    icon = a.icon,
                    label = a.label,
                    detail = a.detail,
                    onClick = {
                        onDismiss()
                        a.onClick()
                    },
                )
            }

            // 0. Request (for missing / unowned items only — never Play or Download!)
            if (!guest && !item.owned && item.onRequest != null) {
                ContextMenuRow(
                    icon = Icons.Default.Add,
                    label = "Request ${kindLabel.lowercase()}",
                    tint = SoulSyncColors.AccentLight,
                    onClick = {
                        onDismiss()
                        item.onRequest.invoke()
                    },
                )
            }

            // 1. Play Now (owned items only)
            if (!item.actionsOnly && item.owned && (item.onPlayOverride != null || !item.streamUrl.isNullOrBlank() || item.itemType == "album")) {
                ContextMenuRow(
                    icon = Icons.Default.PlayArrow,
                    label = "Play now",
                    tint = SoulSyncColors.AccentLight,
                    onClick = {
                        when {
                            item.onPlayOverride != null -> {
                                onDismiss()
                                item.onPlayOverride.invoke()
                            }
                            item.itemType == "album" -> {
                                val albumId = item.itemId.toIntOrNull()
                                if (albumId != null) {
                                    scope.launch {
                                        val res = api.fetchAlbumDetail(albumId)
                                        val al = (res as? MusicApiResult.Success)?.data
                                        val playable = al?.tracks?.filter { it.isOwned }?.map { t ->
                                            ActivePlayable(
                                                itemType = "track",
                                                itemId = t.id.toString(),
                                                title = t.title,
                                                subtitle = al.primaryArtist?.name ?: al.title,
                                                artworkUrl = api.artwork.resolve(al.imageUrl) ?: api.artwork.albumArtwork(al.id),
                                                streamUrl = api.streamUrl("track", t.id.toString()),
                                                parentId = al.id.toString(),
                                            )
                                        }.orEmpty()
                                        if (playable.isNotEmpty()) {
                                            coordinator.playAudio(playable.first(), playable.drop(1))
                                        }
                                        onDismiss()
                                    }
                                }
                            }
                            !item.streamUrl.isNullOrBlank() -> {
                                val p = ActivePlayable(
                                    itemType = item.itemType,
                                    itemId = item.itemId,
                                    title = item.title,
                                    subtitle = item.subtitle,
                                    artworkUrl = item.artworkUrl,
                                    streamUrl = item.streamUrl,
                                    isVideo = item.isVideo,
                                    parentId = item.parentId,
                                )
                                if (item.isVideo) coordinator.playVideo(p) else coordinator.playAudio(p)
                                onDismiss()
                            }
                        }
                    },
                )
            }

            if (offersFromStart && fromStartUrl != null) {
                ContextMenuRow(
                    icon = Icons.Default.Replay,
                    label = "Play from beginning",
                    onClick = {
                        val video = item.isVideo || item.itemType in setOf("movie", "episode", "youtube", "home")
                        val p = ActivePlayable(
                            itemType = item.itemType,
                            itemId = item.itemId,
                            title = item.title,
                            subtitle = item.subtitle,
                            artworkUrl = item.artworkUrl,
                            streamUrl = fromStartUrl,
                            isVideo = video,
                            parentId = item.parentId,
                        ).startOverFrom(menuResumeMs)
                        onDismiss()
                        if (video) coordinator.playVideo(p) else coordinator.playAudio(p)
                    },
                )
            }

            // 2. Shuffle Album (owned only)
            if (!item.actionsOnly && item.owned && item.itemType == "album") {
                ContextMenuRow(
                    icon = Icons.Default.Shuffle,
                    label = "Shuffle album",
                    onClick = {
                        val albumId = item.itemId.toIntOrNull()
                        if (albumId != null) {
                            scope.launch {
                                val res = api.fetchAlbumDetail(albumId)
                                val al = (res as? MusicApiResult.Success)?.data
                                val playable = al?.tracks?.filter { it.isOwned }?.map { t ->
                                    ActivePlayable(
                                        itemType = "track",
                                        itemId = t.id.toString(),
                                        title = t.title,
                                        subtitle = al.primaryArtist?.name ?: al.title,
                                        artworkUrl = api.artwork.resolve(al.imageUrl) ?: api.artwork.albumArtwork(al.id),
                                        streamUrl = api.streamUrl("track", t.id.toString()),
                                        parentId = al.id.toString(),
                                    )
                                }?.shuffled().orEmpty()
                                if (playable.isNotEmpty()) {
                                    coordinator.playAudio(playable.first(), playable.drop(1))
                                }
                                onDismiss()
                            }
                        }
                    },
                )
            }

            // 3. Play next (owned audio items only): right after the song playing
            if (!item.actionsOnly && item.owned && !item.isVideo && !item.streamUrl.isNullOrBlank() &&
                item.itemType in setOf("track", "podcast_episode", "audiobook")
            ) {
                ContextMenuRow(
                    icon = Icons.AutoMirrored.Filled.PlaylistPlay,
                    label = "Play next",
                    onClick = {
                        coordinator.playAudioNext(
                            listOf(
                                ActivePlayable(
                                    itemType = item.itemType,
                                    itemId = item.itemId,
                                    title = item.title,
                                    subtitle = item.subtitle,
                                    artworkUrl = item.artworkUrl,
                                    streamUrl = item.streamUrl,
                                    isVideo = false,
                                    parentId = item.parentId,
                                ),
                            ),
                        )
                        onDismiss()
                    },
                )
            }

            // 3b. Start radio (a library song): the songs that sound like it
            if (!visiting && !item.actionsOnly && item.owned && item.itemType == "track" && item.itemId.toIntOrNull() != null) {
                ContextMenuRow(
                    icon = Icons.Default.Radio,
                    label = "Start radio",
                    onClick = {
                        val seed = item.streamUrl?.takeIf { it.isNotBlank() }?.let { url ->
                            ActivePlayable(
                                itemType = "track",
                                itemId = item.itemId,
                                title = item.title,
                                subtitle = item.subtitle,
                                artworkUrl = item.artworkUrl,
                                streamUrl = url,
                                parentId = item.parentId,
                            )
                        }
                        scope.launch {
                            val line = TrackRadioStarter.start(api, coordinator, item.itemId.toInt(), seed)
                            android.widget.Toast.makeText(appContext, line, android.widget.Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }
                    },
                )
            }

            // 3c. Sonic adventure (a library song): from here to a song you pick
            if (!visiting && !item.actionsOnly && item.owned && item.itemType == "track" && item.itemId.toIntOrNull() != null) {
                ContextMenuRow(
                    icon = Icons.Default.Explore,
                    label = "Sonic adventure",
                    onClick = { showAdventure = true },
                )
            }

            // 4. Add to Queue (owned audio items only)
            if (!item.actionsOnly && item.owned && !item.isVideo && !item.streamUrl.isNullOrBlank()) {
                ContextMenuRow(
                    icon = Icons.AutoMirrored.Filled.QueueMusic,
                    label = "Add to queue",
                    onClick = {
                        coordinator.enqueueAudio(
                            ActivePlayable(
                                itemType = item.itemType,
                                itemId = item.itemId,
                                title = item.title,
                                subtitle = item.subtitle,
                                artworkUrl = item.artworkUrl,
                                streamUrl = item.streamUrl,
                                isVideo = false,
                                parentId = item.parentId,
                            ),
                        )
                        onDismiss()
                    },
                )
            }

            // 4. Add to Playlist (owned tracks only)
            if (!guest && item.owned && item.songRef != null) {
                ContextMenuRow(
                    icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                    label = "Add to playlist",
                    onClick = { showPlaylistSheet = true },
                )
            }

            // 4b. Add to Video Playlist (owned movies, episodes, YouTube, home videos)
            if (!guest && item.owned && item.itemType in setOf("movie", "episode", "youtube", "home")) {
                ContextMenuRow(
                    icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                    label = "Add to video playlist",
                    onClick = { showVideoPlaylistSheet = true },
                )
            }

            // 5. Watchlist (Movies & Shows)
            // one row that flips its words, so a tv's focus stays on it
            val wl = watchlistAction
            if (offersWatchlist && wl != null) {
                val adding = wl == WatchlistMenuAction.ADD
                ContextMenuRow(
                    icon = if (adding) Icons.Default.BookmarkAdd else Icons.Default.BookmarkRemove,
                    label = if (adding) "Add to Watchlist" else "Remove from Watchlist",
                    onClick = {
                        scope.launch {
                            val r = if (adding) api.addToWatchlist(item.itemType, item.itemId)
                            else api.removeFromWatchlist(item.itemType, item.itemId)
                            if (r is MusicApiResult.Success) {
                                watchlistAction = if (adding) WatchlistMenuAction.REMOVE else WatchlistMenuAction.ADD
                                statusBanner = if (adding) "Saved to Watchlist" else "Removed from Watchlist"
                            } else {
                                statusBanner = "Could not update watchlist"
                            }
                        }
                    },
                )
            }

            // 5b. Watched or not (a guest keeps no watch state)
            if (!guest) WatchedMenuRow(item, onDismiss)

            // 6. Download (sheet with sizes) / remove, or send to a phone on a tv
            if (canDownload) {
                if (!isTv && savedDownload != null && savedDownload.state == net.ssync.player.TaskState.DOWNLOADED) {
                    ContextMenuRow(
                        icon = Icons.Default.DeleteOutline,
                        label = "Remove from this phone",
                        tint = Color(0xFFFDA4AF),
                        onClick = {
                            OfflineDownloads.remove(listOf(savedDownload.key))
                            onDismiss()
                        },
                    )
                } else if (!isTv && savedDownload != null) {
                    ContextMenuRow(
                        icon = Icons.Default.DeleteOutline,
                        label = "Cancel download",
                        tint = Color(0xFFFDA4AF),
                        onClick = {
                            OfflineDownloads.remove(listOf(savedDownload.key))
                            onDismiss()
                        },
                    )
                } else {
                    ContextMenuRow(
                        icon = if (isTv) Icons.Default.SendToMobile else Icons.Default.Download,
                        label = if (isTv) "Send to a phone" else "Download",
                        onClick = { dlSheet = true },
                    )
                }
            }

            // 7. Open Details
            if (item.onOpenDetails != null) {
                ContextMenuRow(
                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                    label = "Open details",
                    onClick = {
                        onDismiss()
                        item.onOpenDetails.invoke()
                    },
                )
            }

            // go to the page it belongs to: an episode's show, a movie's page, a video's channel
            val goTo: Pair<String, PlayerDestination>? = when (item.itemType) {
                "episode" -> item.parentId?.toIntOrNull()?.let {
                    "Go to show" to PlayerDestination.ShowDetail(it, highlightEpisode = item.itemId.toIntOrNull())
                }
                "movie" -> if (item.onOpenDetails == null) item.itemId.toIntOrNull()?.let { "Go to movie" to PlayerDestination.MovieDetail(it) } else null
                "youtube" -> item.parentId?.takeIf { it.isNotBlank() }?.let {
                    "Go to channel" to PlayerDestination.YouTubeChannel(it, item.subtitle.ifBlank { "Channel" }, item.itemId)
                }
                else -> null
            }
            if (goTo != null) {
                ContextMenuRow(
                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                    label = goTo.first,
                    onClick = {
                        onDismiss()
                        onNavigate(goTo.second)
                    },
                )
            }

            // an album or song: its artist, read off the album (a song carries its album id)
            val artistAlbumId = when (item.itemType) {
                "album" -> item.itemId.toIntOrNull()
                "track" -> item.parentId?.toIntOrNull()
                else -> null
            }
            if (artistAlbumId != null) {
                ContextMenuRow(
                    icon = Icons.Default.Person,
                    label = "Go to artist",
                    onClick = {
                        scope.launch {
                            val al = (api.fetchAlbumDetail(artistAlbumId) as? MusicApiResult.Success)?.data
                            onDismiss()
                            al?.primaryArtist?.id?.let { onNavigate(PlayerDestination.ArtistDetail(it)) }
                        }
                    },
                )
            }

            screens.take(2).forEach { tv ->
                val name = tv.name.ifBlank { "TV" }
                fun args(withStart: Boolean) = kotlinx.serialization.json.buildJsonObject {
                    put("item_type", kotlinx.serialization.json.JsonPrimitive(item.itemType))
                    put("item_id", kotlinx.serialization.json.JsonPrimitive(item.itemId))
                    put("title", kotlinx.serialization.json.JsonPrimitive(item.title))
                    put("subtitle", kotlinx.serialization.json.JsonPrimitive(item.subtitle))
                    item.parentId?.let { put("parent_id", kotlinx.serialization.json.JsonPrimitive(it)) }
                    if (withStart) put("position_ms", kotlinx.serialization.json.JsonPrimitive(0L))
                }
                ContextMenuRow(
                    icon = Icons.Default.Tv,
                    label = "Play on $name",
                    onClick = {
                        scope.launch {
                            api.sendRemoteCommand(tv.deviceId, "play_item", args(true))
                            statusBanner = "Playing on $name"
                        }
                    },
                )
                if (tv.now != null) {
                    ContextMenuRow(
                        icon = Icons.AutoMirrored.Filled.QueueMusic,
                        label = "Play next on $name",
                        onClick = {
                            scope.launch {
                                api.sendRemoteCommand(tv.deviceId, "enqueue", args(false))
                                statusBanner = "Up next on $name"
                            }
                        },
                    )
                }
            }

            // your stars (a song's are the music apps' stars too); the sheet follows the server's `can`
            // a title page has its own Rate button, so its ⋯ leaves this out; rows and cards keep it
            if (!guest && !item.actionsOnly && RatingsHub.serverHasRatings && item.itemType in net.ssync.player.MENU_RATE_KINDS) {
                ContextMenuRow(
                    icon = Icons.Default.StarBorder,
                    label = "Rate\u2026",
                    detail = RatingsHub.get(RateTarget(item.itemType, item.itemId))?.rating?.let { "${net.ssync.player.StarMath.text(it)} \u2605" },
                    onClick = { rateOpen = true },
                )
            }

            // send it to someone on this server, with a note
            if (!guest && SocialHub.enabled && item.itemType in SHAREABLE_KINDS) {
                ContextMenuRow(
                    icon = Icons.AutoMirrored.Filled.Send,
                    label = "Send to\u2026",
                    onClick = { shareOpen = true },
                )
            }

            // or a link that opens once, for someone with no account
            if (mayLink && ShareLinksHub.allowed == true) {
                ContextMenuRow(
                    icon = Icons.Default.Link,
                    label = "Share a one-time link",
                    onClick = { linkOpen = true },
                )
            }

            // at a friend's: have your own server copy it (an admin, when the friend lets them)
            val copyHome = LocalCopyHome.current
            if (copyHome != null && !item.actionsOnly && item.owned && copyHome.offers(item.itemType)) {
                val what = CopyAsk(item.itemType, item.itemId, item.title)
                val word = copyHome.words[what.key]
                ContextMenuRow(
                    icon = if (word != null) Icons.Default.CheckCircle else Icons.Default.Download,
                    label = word ?: "Copy to our server",
                    onClick = {
                        onDismiss()
                        copyHome.ask(what)
                    },
                )
            }

            // 8. Info: metadata and file details
            if (!visiting && net.ssync.player.ItemInfoTypes.supports(item.itemType)) {
                ContextMenuRow(
                    icon = Icons.Outlined.Info,
                    label = "Info",
                    onClick = { infoSheet = true },
                )
            }

            // 9. Report a problem with it
            if (canReport) {
                ContextMenuRow(
                    icon = Icons.Default.Flag,
                    label = "Report issue",
                    onClick = {
                        val own = item.onReport
                        if (item.report == null && own != null) {
                            onDismiss()
                            own()
                        } else {
                            reportOpen = true
                        }
                    },
                )
            }

            if (statusBanner != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SoulSyncColors.Accent.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, SoulSyncColors.Accent.copy(alpha = 0.4f)),
                ) {
                    Text(
                        text = statusBanner!!,
                        color = SoulSyncColors.AccentLight,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }

    if (dlSheet) {
        DownloadSheet(
            api = api,
            target = DownloadTarget(
                type = item.itemType,
                id = item.itemId,
                title = item.title,
                subtitle = item.subtitle,
                artwork = relativeArt(item.artworkUrl),
                groupType = item.groupType.ifBlank {
                    when (item.itemType) {
                        "episode" -> if (item.parentId != null) "show" else ""
                        "track" -> if (item.parentId != null) "album" else ""
                        else -> ""
                    }
                },
                groupId = item.groupId.ifBlank {
                    if (item.itemType == "episode" || item.itemType == "track") item.parentId.orEmpty() else ""
                },
                groupTitle = item.groupTitle,
                parentId = item.parentId,
                sortIndex = item.sortIndex,
            ),
            sendMode = isTv,
            onDismiss = {
                dlSheet = false
                onDismiss()
            },
        )
    }

    if (rateOpen) {
        RateSheet(
            api = api,
            t = RateTarget(
                item.itemType, item.itemId,
                net.ssync.player.RateLinks.meta(item.itemType, item.itemId, item.title, item.subtitle, shareArtwork(api, item.artworkUrl), item.parentId),
            ),
            title = item.title,
            subtitle = item.subtitle.ifBlank { null },
            artwork = item.artworkUrl,
            onDismiss = {
                rateOpen = false
                onDismiss()
            },
        )
    }
    if (shareOpen) {
        ShareSheet(
            api = api,
            item = net.ssync.player.ShareItem(
                itemType = item.itemType,
                itemId = item.itemId,
                title = item.title,
                subtitle = item.subtitle.ifBlank { null },
                artwork = shareArtwork(api, item.artworkUrl),
                parentId = item.parentId,
            ),
            onDismiss = {
                shareOpen = false
                onDismiss()
            },
        )
    }
    if (linkOpen && linkAsk != null) {
        ShareLinkSheet(
            api = api,
            ask = linkAsk,
            title = item.title,
            subtitle = item.subtitle,
            artwork = item.artworkUrl,
            onDismiss = {
                linkOpen = false
                onDismiss()
            },
        )
    }
    if (infoSheet) {
        ItemInfoSheet(
            api = api,
            itemType = item.itemType,
            itemId = item.itemId,
            fallbackTitle = item.title,
            fallbackSubtitle = item.subtitle,
            fallbackArtwork = item.artworkUrl,
            initialWatched = item.watched,
            onWatchedChanged = item.onSetWatched,
            onDismiss = {
                infoSheet = false
                onDismiss()
            },
        )
    }

    if (reportOpen) {
        val about = item.report
        ReportIssueDialog(
            api = api,
            itemType = about?.itemType ?: item.itemType,
            itemId = about?.itemId ?: item.itemId,
            title = about?.title ?: item.title,
            subtitle = about?.subtitle ?: item.subtitle,
            askCopy = about?.askCopy ?: false,
            onDismiss = {
                reportOpen = false
                onDismiss()
            },
        )
    }

    if (showAdventure) {
        SonicAdventureSheet(
            fromId = item.itemId.toIntOrNull() ?: 0,
            fromTitle = item.title,
            api = api,
            coordinator = coordinator,
            onDismiss = {
                showAdventure = false
                onDismiss()
            },
        )
    }

    if (showPlaylistSheet && item.songRef != null) {
        AddToPlaylistSheet(
            song = item.songRef,
            api = api,
            onDismiss = {
                showPlaylistSheet = false
                onDismiss()
            },
        )
    }

    if (showVideoPlaylistSheet) {
        AddToVideoPlaylistSheet(
            item = net.ssync.player.VideoPlaylistEntry(
                itemType = item.itemType,
                itemId = item.itemId,
                title = item.title,
                subtitle = item.subtitle,
                artwork = relativeArt(item.artworkUrl),
                parentId = item.parentId,
            ),
            api = api,
            onDismiss = {
                showVideoPlaylistSheet = false
                onDismiss()
            },
        )
    }
}

@Composable
internal fun ContextMenuRow(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White.copy(alpha = 0.9f),
    /** a value on the right, Plex's way ("English (AAC 5.1)", "Off") */
    detail: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .dpadFocusable(RoundedCornerShape(12.dp))
            // a tv: the focused row is white with dark words
            .tvFocusFill(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(21.dp),
        )
        Text(
            text = label,
            color = tint,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        if (!detail.isNullOrBlank()) {
            Text(
                text = detail,
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
