package net.ssync.app.player

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.CatalogMovie
import net.ssync.player.CatalogShow
import net.ssync.player.DiscoverPlaylistSummary
import net.ssync.player.FriendPlace
import net.ssync.player.HomeLayout
import net.ssync.player.HomeLibraries
import net.ssync.player.HomeVideo
import net.ssync.player.HomeVideoText
import net.ssync.player.HomeVideosApiClient
import net.ssync.player.LibraryRow
import net.ssync.player.TitleCopies
import net.ssync.player.LibAlbum
import net.ssync.player.MusicApiResult
import net.ssync.player.OwnedBook
import net.ssync.player.PlayerApiClient
import net.ssync.player.PodcastSub
import net.ssync.player.ProgressRow
import net.ssync.player.StudioCollection
import net.ssync.player.VideoCatalog
import net.ssync.player.WatchlistItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal data class TvSpotlightCard(
    val key: String,
    val title: String,
    val subtitle: String? = null,
    val metaChips: List<String> = emptyList(),
    val ratingText: String? = null,
    val contentRating: String? = null,
    val overview: String? = null,
    val castLine: String? = null,
    val posterUrl: String?,
    val backdropUrl: String?,
    /**
     * the tile's picture on a widescreen shelf (#2819): an episode's still, a
     * movie's backdrop. null: the shelf draws posterUrl, as before
     */
    val wideUrl: String? = null,
    /** wideUrl is a poster (nothing wide): shown whole over a blur of itself */
    val wideWhole: Boolean = false,
    val fallbackIcon: ImageVector = Icons.Default.Movie,
    val progress: Float? = null,
    val badge: String? = null,
    /** a small check in the corner, Plex's way: this profile has watched it */
    val watched: Boolean = false,
    val isLive: Boolean = false,
    val detailKind: String? = null, // "movie" | "show"
    val detailId: Int? = null,
    val tmdbId: Int? = null,
    /** a continue watching episode: the hero previews it, not its show (TvHeroPreview.kt) */
    val previewEpisodeId: Int? = null,
    /** a youtube video: the hero previews it (its place, else its opening) */
    val previewYoutubeId: String? = null,
    /** words over the picture (CardCaption): a youtube video's channel and title */
    val captionShow: String? = null,
    val captionTitle: String? = null,
    /** hold OK: the card's full menu (TvStageBrowse pages) */
    val onLongClick: (() -> Unit)? = null,
    val onClick: () -> Unit,
)

internal data class TvSpotlightShelf(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val cardStyle: TvCardStyle,
    val items: List<TvSpotlightCard>,
)

internal enum class TvCardStyle {
    POSTER,
    WIDESCREEN,
    SQUARE,
}

private data class SpotlightEnrichment(
    val overview: String? = null,
    val castLine: String? = null,
    val logoUrl: String? = null,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvSpotlightHome(
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    continueItems: List<ProgressRow>,
    catalog: VideoCatalog,
    watchlist: List<WatchlistItem>,
    studioCollections: List<StudioCollection>,
    discoverPlaylists: List<DiscoverPlaylistSummary>,
    albums: List<LibAlbum>,
    podcasts: List<PodcastSub>,
    books: List<OwnedBook>,
    homeLayout: HomeLayout,
    liveGuideHighlights: List<HomeLiveHighlight>,
    onNavigate: (PlayerDestination) -> Unit,
    /** home's On this day clips */
    memories: List<HomeVideo> = emptyList(),
    homeClient: HomeVideosApiClient? = null,
    /** home's Favorite channels row (FavoriteChannelsRow.kt) */
    favoriteChannels: List<HomeLiveHighlight> = emptyList(),
    /** a card taken off Continue Watching, or marked watched (TvContinueMenu.kt) */
    onDropContinue: (ProgressRow, Boolean) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val imageLoader = LocalSoulSyncImageLoader.current
    // looked up while the rows are built, off the drawing thread (each on first
    // use): made here they read every episode of every show on each visit
    val look = remember(catalog) { TvHomeLookups(catalog) }
    // the rows are kept between visits, so their cards ask for a page through
    // here, never through the shell of the visit they were built in
    val openNow = onNavigate
    val openFriendNow = LocalOpenFriendTitle.current
    androidx.compose.runtime.SideEffect {
        TvHomeKept.navigate = openNow
        TvHomeKept.navigateFriend = openFriendNow
    }
    val openFriend = TvHomeKept.openFriend
    @Suppress("NAME_SHADOWING")
    val onNavigate = TvHomeKept.open
    fun movie4k(id: Int): String? = if (look.copies.movieHas4k(id)) "4K" else null
    fun show4k(id: Int): String? = if (look.copies.showHas4k(id)) "4K" else null

    fun formatRuntime(seconds: Int?): String? {
        if (seconds == null || seconds <= 60) return null
        val mins = seconds / 60
        val h = mins / 60
        val m = mins % 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    fun formatPrettyDate(raw: String?): String? {
        val datePart = raw?.trim()?.take(10)?.takeIf { it.length == 10 && it[4] == '-' && it[7] == '-' } ?: return null
        val y = datePart.substring(0, 4).toIntOrNull() ?: return null
        val mo = datePart.substring(5, 7).toIntOrNull() ?: return null
        val d = datePart.substring(8, 10).toIntOrNull() ?: return null
        val months = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        val mon = months.getOrNull(mo - 1) ?: return null
        return "$mon $d, $y"
    }

    fun formatViewCount(views: Long?): String? {
        if (views == null || views <= 0L) return null
        return when {
            views >= 1_000_000L -> "${"%.1f".format(views / 1_000_000.0)}M views"
            views >= 1_000L -> "${"%.1f".format(views / 1_000.0)}K views"
            else -> "$views views"
        }
    }

    fun movieCard(keyPrefix: String, m: CatalogMovie, progress: Float? = null): TvSpotlightCard {
        val chips = buildList {
            m.year?.let { add(it.toString()) }
            formatRuntime(m.runtimeSeconds)?.let { add(it) }
            if (m.genres.isNotEmpty()) add(m.genres.take(3).joinToString(", "))
        }
        return TvSpotlightCard(
            key = "$keyPrefix-movie-${m.id}",
            title = m.title,
            subtitle = m.studio?.takeIf { it.isNotBlank() },
            metaChips = chips,
            ratingText = m.rating?.takeIf { it > 0.0 }?.let { "★ ${"%.1f".format(it)}" },
            contentRating = m.contentRating?.takeIf { it.isNotBlank() },
            posterUrl = api.artwork.moviePoster(m.id, width = 500),
            backdropUrl = if (m.hasBackdrop) api.artwork.movieBackdrop(m.id, width = 1280) else api.artwork.moviePoster(m.id, width = 780),
            fallbackIcon = Icons.Default.Movie,
            // continue watching passes its own; every other row has the server's place
            progress = progress ?: m.progress,
            // a part-watched card shows its bar instead
            watched = progress == null && m.progress == null && m.id.toString() in catalog.watched.movies,
            detailKind = "movie",
            detailId = m.id,
            tmdbId = m.tmdbId,
            onClick = { onNavigate(PlayerDestination.MovieDetail(m.id)) },
        )
    }

    fun showCard(keyPrefix: String, s: CatalogShow, subtitleOverride: String? = null, progress: Float? = null, badge: String? = null): TvSpotlightCard {
        val chips = buildList {
            s.year?.let { add(it.toString()) }
            if (s.episodeCount > 0) add("${s.episodeCount} eps")
            if (s.genres.isNotEmpty()) add(s.genres.take(2).joinToString(", "))
        }
        return TvSpotlightCard(
            key = "$keyPrefix-show-${s.id}",
            title = s.title,
            subtitle = subtitleOverride ?: s.network?.takeIf { it.isNotBlank() },
            metaChips = chips,
            ratingText = s.rating?.takeIf { it > 0.0 }?.let { "★ ${"%.1f".format(it)}" },
            contentRating = s.contentRating?.takeIf { it.isNotBlank() },
            posterUrl = api.artwork.showPoster(s.id, width = 500),
            backdropUrl = if (s.hasBackdrop) api.artwork.showBackdrop(s.id, width = 1280) else api.artwork.showPoster(s.id, width = 780),
            fallbackIcon = Icons.Default.Tv,
            progress = progress,
            badge = badge,
            detailKind = "show",
            detailId = s.id,
            tmdbId = s.tmdbId,
            onClick = { onNavigate(PlayerDestination.ShowDetail(s.id)) },
        )
    }

    /** a continue watching card: the main row and a library's own row draw the same */
    fun continueTile(item: ProgressRow, prefix: String): TvSpotlightCard? {
        val frac = item.progressFraction.takeIf { it > 0.01f }
        item.friend?.let { f ->
            // at a friend's: drawn from what was kept with its place, opened there
            val art = api.artwork.resolve(item.meta?.backdrop ?: item.meta?.artwork)
            return TvSpotlightCard(
                key = "$prefix-friend-${item.itemType}-${item.itemId}",
                title = item.meta?.title.orEmpty().ifBlank { "At ${f.name}" },
                subtitle = item.meta?.subtitle ?: "at ${f.name}",
                posterUrl = api.artwork.resolve(item.meta?.artwork) ?: art,
                backdropUrl = art,
                progress = frac,
                onClick = { openFriend(f, friendPage(item.meta?.href)) },
            )
        }
        return when (item.itemType) {
            "movie" -> {
                val id = item.itemId.toIntOrNull()
                val m = id?.let { look.moviesById[it] }
                if (m != null) {
                    movieCard(prefix, m, progress = frac)
                } else {
                    TvSpotlightCard(
                        key = "$prefix-m-${item.itemId}",
                        title = item.meta?.title ?: "Movie",
                        subtitle = item.meta?.subtitle,
                        posterUrl = api.artwork.forItem("movie", item.itemId, preferBackdrop = false),
                        backdropUrl = api.artwork.forItem("movie", item.itemId, preferBackdrop = true),
                        progress = frac,
                        onClick = { id?.let { onNavigate(PlayerDestination.MovieDetail(it)) } },
                    )
                }
            }
            "episode" -> {
                val epId = item.itemId.toIntOrNull()
                val recentEp = epId?.let { look.recentEpById[it] }
                val rawParentId = item.meta?.parentId?.toIntOrNull() ?: recentEp?.showId
                val show = rawParentId?.let { look.showsById[it] }
                    ?: epId?.let { look.showsByEpisodeId[it] }
                    ?: listOfNotNull(
                        item.meta?.parentTitle,
                        item.meta?.subtitle?.substringBefore("•")?.substringBefore("·"),
                        item.meta?.title?.substringBefore("•")?.substringBefore("·"),
                    ).firstNotNullOfOrNull { cand ->
                        look.showsByTitle[cand.trim().lowercase(Locale.US)]
                    }
                val showId = show?.id ?: rawParentId
                val epLine = listOfNotNull(
                    item.meta?.subtitle?.takeIf { it.isNotBlank() },
                    item.meta?.title?.takeIf { it.isNotBlank() && it != show?.title },
                ).joinToString(" · ")
                val preferredPoster = when {
                    recentEp != null && recentEp.hasSeasonPoster && recentEp.seasonId != null ->
                        api.artwork.seasonPoster(recentEp.seasonId!!, width = 500)
                    showId != null -> api.artwork.showPoster(showId, width = 500)
                    else -> item.meta?.artwork?.takeUnless { it.startsWith("file://", ignoreCase = true) }
                        ?.let { api.artwork.resolve(it) }
                        ?: api.artwork.forItem("episode", item.itemId, preferBackdrop = false)
                }
                if (show != null) {
                    showCard(
                        keyPrefix = "$prefix-ep-${item.itemId}",
                        s = show,
                        subtitleOverride = epLine.ifBlank { item.meta?.subtitle },
                        progress = frac,
                    ).copy(
                        posterUrl = preferredPoster,
                        previewEpisodeId = epId,
                        onClick = {
                            if (epId != null) {
                                onNavigate(PlayerDestination.EpisodeDetail(show.id, epId))
                            } else {
                                onNavigate(PlayerDestination.ShowDetail(show.id))
                            }
                        },
                    )
                } else {
                    TvSpotlightCard(
                        key = "$prefix-ep-${item.itemId}",
                        title = item.meta?.parentTitle
                            ?: item.meta?.subtitle?.substringBefore("•")?.substringBefore("·")?.trim()?.takeIf { it.isNotBlank() }
                            ?: item.meta?.title
                            ?: "Episode",
                        subtitle = epLine.ifBlank { item.meta?.subtitle },
                        posterUrl = preferredPoster,
                        backdropUrl = showId?.let { api.artwork.showBackdrop(it, width = 1280) }
                            ?: item.meta?.backdrop?.takeUnless { it.startsWith("file://", ignoreCase = true) }
                                ?.let { api.artwork.resolve(it) }
                            ?: api.artwork.forItem("episode", item.itemId, preferBackdrop = true),
                        fallbackIcon = Icons.Default.Tv,
                        progress = frac,
                        previewEpisodeId = epId,
                        onClick = {
                            when {
                                showId != null && epId != null -> onNavigate(PlayerDestination.EpisodeDetail(showId, epId))
                                showId != null -> onNavigate(PlayerDestination.ShowDetail(showId))
                                else -> coordinator.playVideo(
                                    ActivePlayable(
                                        itemType = "episode",
                                        itemId = item.itemId,
                                        title = item.meta?.title ?: "Episode",
                                        subtitle = item.meta?.subtitle.orEmpty(),
                                        artworkUrl = preferredPoster,
                                        streamUrl = api.streamUrl("episode", item.itemId),
                                        isVideo = true,
                                        resumePositionMs = (item.positionSeconds * 1000.0).toLong(),
                                        startIntent = net.ssync.player.StartIntent.SAVED,
                                        durationMs = ((item.durationSeconds ?: 0.0) * 1000.0).toLong(),
                                    ),
                                )
                            }
                        },
                    )
                }
            }
            "youtube" -> {
                val yt = look.youtubeById[item.itemId]
                val channelName = yt?.channelTitle ?: item.meta?.subtitle
                val videoThumb = api.artwork.resolve(videoPicture(yt?.thumbnailUrl, item.meta?.backdrop, item.meta?.artwork))
                    ?: api.artwork.forItem("youtube", item.itemId, preferBackdrop = true)
                // the channel's own picture, as a show's poster stands for its episode.
                // the season poster is the year drawn big ("2026"): it said nothing
                // about which video this was, so it's only the fallback now
                val channelCover = api.artwork.resolve(
                    yt?.channelAvatar
                        ?: channelName?.trim()?.lowercase(Locale.US)?.let { look.youtubeAvatarByChannel[it] }
                        ?: yt?.seasonPoster,
                ) ?: videoThumb
                val ytChips = buildList {
                    formatPrettyDate(yt?.publishedAt ?: yt?.addedAt)?.let { add(it) }
                    formatRuntime(yt?.durationSeconds ?: item.durationSeconds?.toInt())?.let { add(it) }
                    formatViewCount(yt?.viewCount)?.let { add(it) }
                    yt?.quality?.takeIf { it.isNotBlank() }?.let { add(it) }
                    add("YouTube")
                }
                TvSpotlightCard(
                    key = "$prefix-yt-${item.itemId}",
                    title = item.meta?.title ?: yt?.title ?: "YouTube Video",
                    subtitle = channelName ?: "YouTube",
                    captionShow = channelName ?: "YouTube",
                    captionTitle = item.meta?.title ?: yt?.title,
                    metaChips = ytChips,
                    posterUrl = channelCover,
                    backdropUrl = videoThumb,
                    fallbackIcon = Icons.Default.SmartDisplay,
                    progress = frac,
                    previewYoutubeId = item.itemId,
                    onClick = {
                        // its channel, on this video (its year open, the video focused),
                        // the way an episode opens its season; play is one more press
                        val channel = yt?.channelId ?: item.meta?.parentId
                        if (!channel.isNullOrBlank()) {
                            onNavigate(PlayerDestination.YouTubeChannel(channel, channelName ?: "Channel", item.itemId))
                        } else coordinator.playVideo(
                            ActivePlayable(
                                itemType = "youtube",
                                itemId = item.itemId,
                                title = item.meta?.title ?: yt?.title ?: "YouTube",
                                subtitle = channelName.orEmpty(),
                                artworkUrl = channelCover,
                                streamUrl = api.streamUrl("youtube", item.itemId),
                                isVideo = true,
                                resumePositionMs = (item.positionSeconds * 1000.0).toLong(),
                                startIntent = net.ssync.player.StartIntent.SAVED,
                                durationMs = ((item.durationSeconds ?: yt?.durationSeconds?.toDouble() ?: 0.0) * 1000.0).toLong(),
                            ),
                        )
                    },
                )
            }
            "home" -> {
                val art = api.artwork.resolve(item.meta?.backdrop ?: item.meta?.artwork)
                    ?: api.artwork.forItem("home", item.itemId)
                TvSpotlightCard(
                    key = "$prefix-home-${item.itemId}",
                    title = item.meta?.title ?: "Home video",
                    subtitle = item.meta?.subtitle ?: "Home video",
                    posterUrl = art,
                    backdropUrl = art,
                    fallbackIcon = Icons.Default.Videocam,
                    progress = frac,
                    onClick = {
                        coordinator.playVideo(
                            ActivePlayable(
                                itemType = "home",
                                itemId = item.itemId,
                                title = item.meta?.title ?: "Home video",
                                subtitle = item.meta?.subtitle.orEmpty(),
                                artworkUrl = art,
                                streamUrl = api.streamUrl("home", item.itemId),
                                isVideo = true,
                                resumePositionMs = if (item.finished) 0L else (item.positionSeconds * 1000.0).toLong(),
                                startIntent = net.ssync.player.StartIntent.SAVED,
                            ),
                        )
                    },
                )
            }
            else -> null
        }
    }

    var shelves by remember(api.baseUrl) {
        mutableStateOf(
            if (HomeWarmCache.baseUrl == api.baseUrl) HomeWarmCache.tvShelves else emptyList(),
        )
    }
    val visiting = LocalVisiting.current
    var builtOnce by remember(api.baseUrl) { mutableStateOf(false) }
    BootHold.While(shelves.isEmpty() && !builtOnce)
    InTurnEffect(
        api.baseUrl, continueItems, catalog, watchlist, studioCollections, discoverPlaylists,
        albums, podcasts, books, homeLayout, liveGuideHighlights, memories, homeClient, favoriteChannels,
    ) {
        val built = withContext(Dispatchers.Default) {
            val from = TvShelfInputs(
                same = listOf(catalog, api, coordinator, context, liveGuideHighlights),
                equal = listOf(
                    continueItems, watchlist, studioCollections, discoverPlaylists, albums, podcasts, books,
                    homeLayout, memories, homeClient != null, favoriteChannels, visiting, java.time.LocalDate.now(),
                ),
            )
            // back on Home with nothing changed: the rows it left are the rows
            if (HomeWarmCache.tvShelves.isNotEmpty() && from.matches(HomeWarmCache.tvShelvesFrom)) return@withContext null
            val moviesById = look.moviesById
            val showsById = look.showsById
            val youtubeAvatarByChannel = look.youtubeAvatarByChannel
            val copies = look.copies
            val out = mutableListOf<TvSpotlightShelf>()
        val enabledRows = homeLayout.rows.filter { it.on && !(visiting && VisitNav.hidesRow(it.id)) }

        enabledRows.forEach { row ->
            val libRow = HomeLibraries.parse(row.id)
            val lib = libRow?.let { HomeLibraries.library(it, catalog.libraries) }
            when {
                // a library's rows, under its current name; one this profile can't see is skipped
                !HomeLibraries.visible(row.id, catalog.libraries) -> Unit
                libRow == LibraryRow.Memories -> if (memories.isNotEmpty() && homeClient != null) {
                    val cards = memories.map { v ->
                        val art = homeThumb(homeClient, v)
                        TvSpotlightCard(
                            key = "memory-${v.id}",
                            title = HomeVideoText.title(v),
                            subtitle = listOfNotNull(HomeVideoText.yearsAgo(v), HomeVideoText.date(v).takeIf { it.isNotBlank() }).joinToString(" · "),
                            metaChips = listOfNotNull(
                                HomeVideoText.duration(v.durationS).takeIf { it.isNotBlank() },
                                v.album.takeIf { it.isNotBlank() },
                            ),
                            posterUrl = art,
                            backdropUrl = art,
                            fallbackIcon = Icons.Default.Videocam,
                            progress = v.progressFraction,
                            onClick = { playHomeClip(context, api, homeClient, coordinator, v, memories) },
                        )
                    }
                    out += TvSpotlightShelf(row.id, "On this day", subtitle = HomeVideoText.today(), cardStyle = TvCardStyle.WIDESCREEN, items = cards)
                }
                libRow is LibraryRow.Continue && lib != null -> {
                    val cards = HomeLibraries.continueIn(lib, continueItems, catalog.movies, catalog.shows, catalog.libraries)
                        .take(50)
                        .mapNotNull { continueTile(it, "lc${lib.id}")?.held(it) }
                    if (cards.isNotEmpty()) {
                        out += TvSpotlightShelf(row.id, HomeLibraries.title(row.id, catalog.libraries).orEmpty(), cardStyle = TvCardStyle.POSTER, items = cards)
                    }
                }
                libRow is LibraryRow.Recent && lib != null -> {
                    // a library's own row shows its own copies
                    val cards = if (lib.kind == "movie") {
                        HomeLibraries.recentMovies(lib.id, catalog.movies, catalog.libraries).take(50).map { movieCard("lr${lib.id}", it) }
                    } else {
                        HomeLibraries.recentShows(lib.id, catalog.shows, catalog.libraries).take(50).map { showCard("lr${lib.id}", it) }
                    }
                    if (cards.isNotEmpty()) {
                        out += TvSpotlightShelf(row.id, HomeLibraries.title(row.id, catalog.libraries).orEmpty(), cardStyle = TvCardStyle.POSTER, items = cards)
                    }
                }
                row.id == "continue" && continueItems.isNotEmpty() -> {
                    // the layout's style picks the shape: wide (the default) draws
                    // each episode's own still and each movie's backdrop (#2819)
                    val wideRow = row.style != "standard"
                    val cards = continueItems.take(50).mapNotNull { item ->
                        continueTile(item, "cw")?.held(item)?.let { c ->
                            val picked = if (item.itemType == "movie" || item.itemType == "episode") {
                                wideArtOf({ api.artwork.resolve(it) }, item.landscapeUrl, item.posterUrl)
                            } else null
                            c.copy(wideUrl = picked?.url ?: c.backdropUrl, wideWhole = picked?.whole == true)
                        }
                    }
                    if (cards.isNotEmpty()) {
                        out += TvSpotlightShelf(
                            "continue", "Continue Watching",
                            cardStyle = if (wideRow) TvCardStyle.WIDESCREEN else TvCardStyle.POSTER, items = cards,
                        )
                    }
                }

                row.id == "recent-movies" && catalog.movies.isNotEmpty() -> {
                    val cards = copies.movies(catalog.movies.sortedByDescending { it.addedAt.orEmpty() })
                        .take(50)
                        .map { movieCard("recent-m", it).copy(badge = movie4k(it.id)) }
                    out += TvSpotlightShelf("recent-movies", "Recently Added in Movies", cardStyle = TvCardStyle.POSTER, items = cards)
                }

                row.id == "recent-shows" && catalog.shows.isNotEmpty() -> {
                    val cards = copies.shows(catalog.shows.sortedByDescending { it.addedAt.orEmpty() })
                        .take(50)
                        .map { showCard("recent-s", it, badge = show4k(it.id)) }
                    out += TvSpotlightShelf("recent-shows", "Recently Added in TV Shows", cardStyle = TvCardStyle.POSTER, items = cards)
                }

                row.id == "new-episodes" && catalog.recentEpisodes.isNotEmpty() -> {
                    // one card a show, its newest episode, and how many landed
                    // (four of one show were four identical posters, Dec 6)
                    val cards = net.ssync.player.RecentEpisodeGroups.of(catalog.recentEpisodes).map { g ->
                        val ep = g.newest
                        val more = g.count
                        // opens on the earliest of them, to watch in order
                        val start = g.earliest
                        val show = showsById[ep.showId]
                        val epTag = if (more > 1) "$more new" else "S${ep.seasonNumber}·E${ep.episodeNumber}"
                        val sub = if (more > 1) {
                            "$more new episodes · latest S${ep.seasonNumber} • E${ep.episodeNumber}"
                        } else {
                            listOfNotNull("S${ep.seasonNumber} • E${ep.episodeNumber}", ep.title?.takeIf { it.isNotBlank() }).joinToString(" · ")
                        }
                        TvSpotlightCard(
                            key = "ep-${ep.id}",
                            title = ep.showTitle.ifBlank { show?.title ?: "Episode" },
                            subtitle = sub,
                            metaChips = listOfNotNull(
                                formatPrettyDate(ep.airDate) ?: show?.year?.toString(),
                                formatRuntime(ep.runtimeSeconds),
                                show?.network,
                            ),
                            overview = ep.overview?.takeIf { it.isNotBlank() },
                            ratingText = show?.rating?.takeIf { it > 0.0 }?.let { "★ ${"%.1f".format(it)}" },
                            contentRating = show?.contentRating,
                            posterUrl = if (ep.hasSeasonPoster && ep.seasonId != null) {
                                api.artwork.seasonPoster(ep.seasonId!!, width = 500)
                            } else {
                                api.artwork.showPoster(ep.showId, width = 500)
                            },
                            backdropUrl = if (ep.hasStill) api.artwork.episodeStill(ep.id) else api.artwork.showBackdrop(ep.showId),
                            wideUrl = wideArtOf({ api.artwork.resolve(it) }, ep.landscapeUrl, ep.posterUrl)?.url
                                ?: if (ep.hasStill) api.artwork.episodeStill(ep.id) else api.artwork.showBackdrop(ep.showId),
                            wideWhole = ep.landscapeUrl == null && ep.posterUrl != null,
                            fallbackIcon = Icons.Default.Tv,
                            badge = epTag,
                            progress = ep.progress,
                            watched = ep.progress == null && ep.id.toString() in catalog.watched.episodes,
                            detailKind = if (show != null) "show" else null,
                            detailId = show?.id,
                            tmdbId = show?.tmdbId,
                            // its season, with it focused (Plex's way)
                            onClick = { onNavigate(PlayerDestination.ShowDetail(ep.showId, initialSeason = start.seasonNumber, highlightEpisode = start.episodeNumber)) },
                        )
                    }
                    // a wide row (the default) shows each episode's still, a standard one its poster (#2819)
                    out += TvSpotlightShelf(
                        "new-episodes", "Recently Added Episodes",
                        cardStyle = if (row.style != "standard") TvCardStyle.WIDESCREEN else TvCardStyle.POSTER, items = cards,
                    )
                }

                row.id == "live-guide" && liveGuideHighlights.isNotEmpty() -> {
                    val cards = liveGuideHighlights.take(16).map { ch ->
                        TvSpotlightCard(
                            key = "live-${ch.channelId}",
                            title = ch.programTitle,
                            subtitle = ch.programSubtitle,
                            metaChips = listOf("LIVE NOW"),
                            posterUrl = ch.artworkUrl,
                            backdropUrl = ch.artworkUrl,
                            fallbackIcon = Icons.Default.LiveTv,
                            progress = ch.progressFraction,
                            isLive = true,
                            onClick = { ch.tune(coordinator) },
                        )
                    }
                    out += TvSpotlightShelf("live-guide", "On Live TV Right Now", cardStyle = TvCardStyle.WIDESCREEN, items = cards)
                }

                row.id == HomeFavoriteChannels.ROW && favoriteChannels.isNotEmpty() -> {
                    out += favoriteChannelsShelf(favoriteChannels, coordinator)
                }

                // a collection an admin put on home: its own shelf, titled by the server,
                // posters in the collection's order, the last card opens it
                CollectionShelves.parseRow(row.id) != null -> {
                    val own = CollectionShelves.collectionRow(row.id, studioCollections, moviesById.keys, showsById.keys)
                    if (own != null) {
                        val c = own.collection
                        val cards = own.members.take(50).mapNotNull { id ->
                            if (c.mediaType == "movie") moviesById[id]?.let { movieCard("colrow-${c.id}", it).copy(badge = movie4k(it.id)) }
                            else showsById[id]?.let { showCard("colrow-${c.id}", it, badge = show4k(it.id)) }
                        }
                        if (cards.size >= CollectionShelves.HOME_ROW_MIN) {
                            out += TvSpotlightShelf(
                                row.id, own.title, cardStyle = TvCardStyle.POSTER,
                                items = cards + collectionSeeAllCard(own, onNavigate),
                            )
                        }
                    }
                }
                row.id == "collections" && studioCollections.isNotEmpty() -> {
                    // the first 30 in the server's order, the last card opens every one
                    val shown = CollectionShelves.homeRow(studioCollections, moviesById.keys, showsById.keys)
                    val cards = shown.map { (c, members) ->
                        val safePoster = c.poster?.takeIf { !it.startsWith("/api/video/collections/") }
                        val art = api.artwork.resolve(safePoster ?: c.memberPosters.firstOrNull())
                            ?: api.artwork.forItem(
                                if (c.mediaType == "movie") "movie" else "show",
                                members.first().toString(),
                                preferBackdrop = false,
                            )
                        val backdrop = api.artwork.forItem(
                            if (c.mediaType == "movie") "movie" else "show",
                            members.first().toString(),
                            preferBackdrop = true,
                        ) ?: art
                        TvSpotlightCard(
                            key = "col-${c.id}",
                            title = c.name,
                            subtitle = "${members.size} ${if (members.size == 1) "title" else "titles"} · SoulSync Collection",
                            overview = c.summary,
                            posterUrl = art,
                            backdropUrl = backdrop,
                            fallbackIcon = Icons.Default.Movie,
                            badge = if (c.pinned) "★" else null,
                            onClick = { onNavigate(PlayerDestination.CollectionDetail(c)) },
                        )
                    }
                    if (cards.isNotEmpty()) {
                        out += TvSpotlightShelf(
                            "collections", "Collections", cardStyle = TvCardStyle.POSTER,
                            items = cards + allCollectionsCard(onNavigate),
                        )
                    }
                }

                row.id == "watchlist" && watchlist.isNotEmpty() -> {
                    val cards = watchlist.take(50).mapNotNull { w ->
                        val id = w.itemId.toIntOrNull()
                        if (w.itemType == "movie" && id != null && moviesById[id] != null) {
                            movieCard("wl", moviesById[id]!!)
                        } else if (w.itemType == "show" && id != null && showsById[id] != null) {
                            showCard("wl", showsById[id]!!)
                        } else {
                            TvSpotlightCard(
                                key = "wl-${w.itemType}-${w.itemId}",
                                title = w.meta?.title ?: "Saved Title",
                                subtitle = w.itemType.replaceFirstChar { it.uppercase() },
                                posterUrl = api.artwork.forItem(w.itemType, w.itemId, preferBackdrop = false),
                                backdropUrl = api.artwork.forItem(w.itemType, w.itemId, preferBackdrop = true),
                                onClick = {
                                    if (id != null) {
                                        if (w.itemType == "movie") onNavigate(PlayerDestination.MovieDetail(id))
                                        else onNavigate(PlayerDestination.ShowDetail(id))
                                    }
                                },
                            )
                        }
                    }
                    if (cards.isNotEmpty()) {
                        out += TvSpotlightShelf("watchlist", "Your Watchlist", cardStyle = TvCardStyle.POSTER, items = cards)
                    }
                }

                row.id == "youtube" && catalog.youtube.isNotEmpty() -> {
                    // the row's own style (the server's default is wide): a video is
                    // known by its thumbnail. as posters every card showed the
                    // channel's season art, a big "2026" and no video (Dec 6)
                    val ytWide = row.style != "standard"
                    val cards = catalog.youtube.take(50).map { yt ->
                        val thumb = api.artwork.resolve(yt.thumbnailUrl) ?: api.artwork.forItem("youtube", yt.id, preferBackdrop = true)
                        val channelCover = api.artwork.resolve(
                            yt.channelAvatar
                                ?: yt.channelTitle?.trim()?.lowercase(Locale.US)?.let { youtubeAvatarByChannel[it] }
                                ?: yt.seasonPoster,
                        ) ?: thumb
                        val ytChips = buildList {
                            formatPrettyDate(yt.publishedAt ?: yt.addedAt)?.let { add(it) }
                            formatRuntime(yt.durationSeconds)?.let { add(it) }
                            formatViewCount(yt.viewCount)?.let { add(it) }
                            yt.quality?.takeIf { it.isNotBlank() }?.let { add(it) }
                            add("YouTube")
                        }
                        TvSpotlightCard(
                            key = "yt-${yt.id}",
                            title = yt.title,
                            subtitle = yt.channelTitle ?: "YouTube",
                            captionShow = yt.channelTitle ?: "YouTube",
                            captionTitle = yt.title,
                            metaChips = ytChips,
                            posterUrl = if (ytWide) thumb else channelCover,
                            backdropUrl = thumb,
                            fallbackIcon = Icons.Default.SmartDisplay,
                            progress = yt.progress,
                            previewYoutubeId = yt.id,
                            // a part watched card shows its bar instead
                            watched = yt.progress == null && (yt.watched || yt.id in catalog.watched.youtubeIds),
                            onClick = {
                                // its channel, on this video, like an episode opens its
                                // season: browse first, one more press plays it
                                val channel = yt.channelId
                                if (channel != null) {
                                    onNavigate(PlayerDestination.YouTubeChannel(channel, yt.channelTitle ?: "Channel", yt.id))
                                } else {
                                    coordinator.playVideo(
                                        ActivePlayable(
                                            itemType = "youtube",
                                            itemId = yt.id,
                                            title = yt.title,
                                            subtitle = yt.channelTitle.orEmpty(),
                                            artworkUrl = channelCover,
                                            streamUrl = api.streamUrl("youtube", yt.id),
                                            isVideo = true,
                                            durationMs = (yt.durationSeconds ?: 0) * 1000L,
                                        ),
                                    )
                                }
                            },
                        )
                    }
                    out += TvSpotlightShelf(
                        "youtube", "Recently Added YouTube",
                        cardStyle = if (ytWide) TvCardStyle.WIDESCREEN else TvCardStyle.POSTER, items = cards,
                    )
                }

                row.id == "recent-music" && albums.isNotEmpty() -> {
                    val cards = albums.take(50).map { alb ->
                        val art = api.artwork.resolve(alb.imageUrl) ?: api.artwork.albumArtwork(alb.id)
                        TvSpotlightCard(
                            key = "alb-${alb.id}",
                            title = alb.title,
                            subtitle = alb.artistName,
                            metaChips = listOfNotNull(alb.year?.toString(), tracks(alb.trackCount)),
                            posterUrl = art,
                            backdropUrl = art,
                            fallbackIcon = Icons.Default.MusicNote,
                            onClick = { onNavigate(PlayerDestination.AlbumDetail(alb.id, seed = alb.toSeed(api))) },
                        )
                    }
                    out += TvSpotlightShelf("recent-music", "Recently Added Music", cardStyle = TvCardStyle.SQUARE, items = cards)
                }

                row.id == "discovery-playlists" && discoverPlaylists.isNotEmpty() -> {
                    val cards = discoverPlaylists.take(50).map { pl ->
                        val art = api.artwork.resolve(pl.coverUrl) ?: pl.coverTiles.firstOrNull()?.let { api.artwork.resolve(it) }
                        TvSpotlightCard(
                            key = "disc-${pl.key}",
                            title = pl.title,
                            subtitle = pl.subtitle ?: "${pl.trackCount} tracks · SoulSync Discovery",
                            metaChips = listOfNotNull(pl.sectionLabel.takeIf { it.isNotBlank() }, tracks(pl.trackCount)),
                            posterUrl = art,
                            backdropUrl = art,
                            fallbackIcon = Icons.Default.MusicNote,
                            onClick = { onNavigate(PlayerDestination.DiscoverPlaylistDetail(pl.key, pl.title)) },
                        )
                    }
                    out += TvSpotlightShelf("discovery-playlists", "SoulSync Discovery Playlists", cardStyle = TvCardStyle.SQUARE, items = cards)
                }

                row.id == "podcasts" && podcasts.isNotEmpty() -> {
                    val cards = podcasts.take(50).map { pod ->
                        val art = api.artwork.resolve(pod.artworkUrl)
                        TvSpotlightCard(
                            key = "pod-${pod.id}",
                            title = pod.title,
                            subtitle = pod.author,
                            overview = pod.description,
                            posterUrl = art,
                            backdropUrl = art,
                            fallbackIcon = Icons.Default.Podcasts,
                            onClick = { onNavigate(PlayerDestination.PodcastDetail(pod)) },
                        )
                    }
                    out += TvSpotlightShelf("podcasts", "Podcasts", cardStyle = TvCardStyle.SQUARE, items = cards)
                }

                row.id == "seasonal" && (catalog.movies.isNotEmpty() || catalog.shows.isNotEmpty()) -> {
                    val cal = java.util.Calendar.getInstance()
                    val month = cal.get(java.util.Calendar.MONTH) // 0..11
                    val dayOfMonth = cal.get(java.util.Calendar.DAY_OF_MONTH)
                    val isHolidayWindow = (month == 10 && dayOfMonth >= 15) || month == 11
                    val (seasonTitle, keywords, genres) = when {
                        isHolidayWindow -> Triple(
                            "Holiday & Christmas Cinema",
                            listOf("christmas", "holiday", "santa", "elf", "grinch", "scrooge", "nutcracker", "north pole", "home alone", "polar express", "krampus", "snow", "winter", "reindeer", "miracle on 34"),
                            setOf("family", "fantasy", "animation"),
                        )
                        month == 9 -> Triple(
                            "October Chills & Halloween",
                            listOf("halloween", "haunted", "ghost", "vampire", "zombie", "witch", "monster", "scream", "nightmare", "conjuring", "exorcist", "dracula", "frankenstein", "pumpkin"),
                            setOf("horror", "thriller", "mystery"),
                        )
                        month == 1 && dayOfMonth <= 16 -> Triple(
                            "Valentine's & Date Night",
                            listOf("valentine", "love", "romance", "wedding", "heart", "kiss"),
                            setOf("romance", "drama", "comedy"),
                        )
                        month in 5..7 -> Triple(
                            "Summer Blockbusters",
                            listOf("summer", "beach", "island", "vacation", "shark", "camp"),
                            setOf("action", "adventure", "sci-fi", "science fiction"),
                        )
                        else -> Triple(
                            when (month) {
                                0 -> "Winter Escape"
                                1 -> "Date Night & Romance"
                                2 -> "Spring Awakening"
                                3 -> "Mind-Bending Thrillers"
                                4 -> "Action Blockbuster Season"
                                8 -> "Back-to-School & Drama"
                                else -> "Cozy Autumn Nights"
                            },
                            emptyList(),
                            when (month) {
                                0 -> setOf("adventure", "sci-fi", "science fiction", "fantasy")
                                1 -> setOf("romance", "drama", "comedy")
                                2 -> setOf("comedy", "adventure", "family")
                                3 -> setOf("thriller", "mystery", "sci-fi", "science fiction")
                                4 -> setOf("action", "adventure", "sci-fi", "science fiction")
                                8 -> setOf("drama", "documentary", "biography", "history")
                                else -> setOf("drama", "family", "comedy", "fantasy")
                            },
                        )
                    }
                    fun kwMatch(title: String, col: String?): Boolean {
                        if (keywords.isEmpty()) return false
                        val hay = "${title.lowercase(Locale.US)} ${(col ?: "").lowercase(Locale.US)}"
                        return keywords.any { hay.contains(it) }
                    }
                    val seasonalMovies = copies.movies(catalog.movies)
                        .mapNotNull { m ->
                            val kw = kwMatch(m.title, m.collection)
                            val gm = m.genres.any { it.lowercase(Locale.US) in genres }
                            if (!kw && !gm) null
                            else {
                                val score = (if (kw) 100.0 else 0.0) + (m.rating ?: 0.0) * 2.0
                                score to movieCard("season-m", m).copy(badge = movie4k(m.id))
                            }
                        }
                    val seasonalShows = copies.shows(catalog.shows)
                        .mapNotNull { s ->
                            val kw = kwMatch(s.title, null)
                            val gm = s.genres.any { it.lowercase(Locale.US) in genres }
                            if (!kw && !gm) null
                            else {
                                val score = (if (kw) 100.0 else 0.0) + (s.rating ?: 0.0) * 2.0
                                score to showCard("season-s", s, badge = show4k(s.id))
                            }
                        }
                    val cards = (seasonalMovies + seasonalShows)
                        .sortedByDescending { it.first }
                        .take(50)
                        .map { it.second }
                    if (cards.size >= 4) {
                        out += TvSpotlightShelf("seasonal", seasonTitle, cardStyle = TvCardStyle.POSTER, items = cards)
                    }
                }

                row.id == "audiobooks" && books.isNotEmpty() -> {
                    val cards = books.take(50).map { book ->
                        val art = api.artwork.resolve(book.coverUrl) ?: api.artwork.audiobookCover(book.asin)
                        TvSpotlightCard(
                            key = "book-${book.asin}",
                            title = book.title,
                            subtitle = book.author,
                            metaChips = listOfNotNull(book.seriesTitle, book.runtimeMinutes?.let { "${it / 60}h ${it % 60}m" }),
                            posterUrl = art,
                            backdropUrl = art,
                            fallbackIcon = Icons.Default.Headphones,
                            onClick = { onNavigate(PlayerDestination.AudiobookDetail(book)) },
                        )
                    }
                    out += TvSpotlightShelf("audiobooks", "Audiobooks", cardStyle = TvCardStyle.SQUARE, items = cards)
                }

                // Raw genre spam rows omitted on Cinema Home — replaced below by personalized
                // "Because you watched…" library rows!
                row.id.startsWith("genre:") -> Unit
            }
        }

        // Personalized "Because you watched [Title]" library-only shelves (up to 2 seeds from Continue Watching)
        val becauseSeeds = mutableListOf<String>()
        continueItems.forEach { item ->
            if (becauseSeeds.size >= 2) return@forEach
            when (item.itemType) {
                "movie" -> {
                    val m = item.itemId.toIntOrNull()?.let { moviesById[it] } ?: return@forEach
                    if (m.genres.isEmpty() || "m-${m.id}" in becauseSeeds) return@forEach
                    val seedGenres = m.genres.map { it.lowercase() }.toSet()
                    val matches = copies.movies(catalog.movies)
                        .filter { copies.movieId(it.id) != copies.movieId(m.id) && it.genres.any { g -> g.lowercase() in seedGenres } }
                        .sortedByDescending { cand ->
                            val overlap = cand.genres.count { it.lowercase() in seedGenres } * 2.0
                            val sameStudio = if (!m.studio.isNullOrBlank() && cand.studio == m.studio) 1.5 else 0.0
                            overlap + sameStudio + (cand.rating ?: 0.0) * 0.25
                        }
                        .take(18)
                    if (matches.size >= 4) {
                        becauseSeeds += "m-${m.id}"
                        out += TvSpotlightShelf(
                            id = "because-m-${m.id}",
                            title = "Because you watched ${m.title}",
                            cardStyle = TvCardStyle.POSTER,
                            items = matches.map { movieCard("byw-${m.id}", it).copy(badge = movie4k(it.id)) },
                        )
                    }
                }
                "episode" -> {
                    val sid = item.meta?.parentId?.toIntOrNull() ?: return@forEach
                    val s = showsById[sid] ?: return@forEach
                    if (s.genres.isEmpty() || "s-${s.id}" in becauseSeeds) return@forEach
                    val seedGenres = s.genres.map { it.lowercase() }.toSet()
                    val matches = copies.shows(catalog.shows)
                        .filter { copies.showId(it.id) != copies.showId(s.id) && it.genres.any { g -> g.lowercase() in seedGenres } }
                        .sortedByDescending { cand ->
                            val overlap = cand.genres.count { it.lowercase() in seedGenres } * 2.0
                            val sameNet = if (!s.network.isNullOrBlank() && cand.network == s.network) 1.5 else 0.0
                            overlap + sameNet + (cand.rating ?: 0.0) * 0.25
                        }
                        .take(18)
                    if (matches.size >= 4) {
                        becauseSeeds += "s-${s.id}"
                        out += TvSpotlightShelf(
                            id = "because-s-${s.id}",
                            title = "Because you watched ${s.title}",
                            cardStyle = TvCardStyle.POSTER,
                            items = matches.map { showCard("byw-${s.id}", it, badge = show4k(it.id)) },
                        )
                    }
                }
            }
        }
            from to out
        } ?: return@InTurnEffect
        shelves = built.second
        builtOnce = true
        HomeWarmCache.tvShelves = built.second
        HomeWarmCache.tvShelvesFrom = built.first
    }

    val defaultCard = shelves.firstOrNull()?.items?.firstOrNull()
    var focusedCard by remember { mutableStateOf<TvSpotlightCard?>(null) }
    // the spotlight follows the card focus rests on, not every card it passes (TvFocusSettle.kt)
    val settleFocus = rememberSettledFocus<TvSpotlightCard> { focusedCard = it }
    val activeCard = focusedCard ?: defaultCard
    // the muted clip in the art once focus rests (TvHeroPreview.kt)
    val heroPreview = rememberTvHeroPreview()

    // Lazy cached overview + cast + logo enrichment + upfront batch TMDB logo prefetch
    val enrichmentCache = remember { mutableStateMapOf<String, SpotlightEnrichment>() }
    val prefetchedLogos = remember { mutableStateMapOf<String, String>() }
    val colorCache = remember { mutableStateMapOf<String, Color>() }
    var targetAmbient by remember { mutableStateOf(Color(0xFF161326)) }

    // Batch-prefetch official TMDB wordmark logos for only the top 3 shelves (above/near the fold)
    // so Home opens smoothly without flooding network + recomposition for below-the-fold rows.
    LaunchedEffect(shelves, api) {
        val allKeys = shelves
            .take(3)
            .flatMap { it.items }
            .mapNotNull { c ->
                val kind = c.detailKind
                val tid = c.tmdbId
                if (kind != null && tid != null) "$kind:$tid" else null
            }
            .distinct()
            .filter { !prefetchedLogos.containsKey(it) }
            .take(30)
        if (allKeys.isNotEmpty()) {
            (api.fetchLogos(allKeys) as? MusicApiResult.Success)?.data?.forEach { (k, raw) ->
                api.artwork.resolve(raw)?.let { resolved -> prefetchedLogos[k] = resolved }
            }
        }
    }

    LaunchedEffect(activeCard?.key) {
        val card = activeCard ?: return@LaunchedEffect
        val artUrl = card.backdropUrl ?: card.posterUrl
        if (!artUrl.isNullOrBlank()) {
            val cached = colorCache[artUrl]
            if (cached != null) {
                targetAmbient = cached
            } else {
                val extracted = withContext(Dispatchers.IO) {
                    runCatching {
                        val req = ImageRequest.Builder(context)
                            .data(artUrl)
                            .size(48)
                            .allowHardware(false)
                            .build()
                        val bmp = (imageLoader.execute(req).drawable as? BitmapDrawable)?.bitmap
                        bmp?.let { extractCinemaAmbientColor(it) }
                    }.getOrNull()
                }
                if (extracted != null) {
                    colorCache[artUrl] = extracted
                    targetAmbient = extracted
                }
            }
        }
        // Debounced detail enrichment for overview + cast + TMDB logo
        val kind = card.detailKind
        val id = card.detailId
        if (kind != null && id != null) {
            val cacheKey = "$kind:$id"
            if (!enrichmentCache.containsKey(cacheKey)) {
                delay(220L)
                var overview: String? = null
                var castLine: String? = null
                var logoUrl: String? = card.tmdbId?.let { prefetchedLogos["$kind:$it"] }
                if (kind == "movie") {
                    (api.fetchMovieDetail(id) as? MusicApiResult.Success)?.data?.let { d ->
                        overview = d.overview?.takeIf { it.isNotBlank() }
                        castLine = d.cast.take(4).mapNotNull { it.name.takeIf { n -> n.isNotBlank() } }.joinToString(", ").ifBlank { null }
                    }
                } else if (kind == "show") {
                    (api.fetchShowDetail(id) as? MusicApiResult.Success)?.data?.let { d ->
                        overview = d.overview?.takeIf { it.isNotBlank() }
                        castLine = d.cast.take(4).mapNotNull { it.name.takeIf { n -> n.isNotBlank() } }.joinToString(", ").ifBlank { null }
                    }
                }
                if (logoUrl == null && card.tmdbId != null) {
                    val logoKey = "$kind:${card.tmdbId}"
                    (api.fetchLogos(listOf(logoKey)) as? MusicApiResult.Success)?.data?.get(logoKey)?.let { raw ->
                        logoUrl = api.artwork.resolve(raw)
                    }
                }
                enrichmentCache[cacheKey] = SpotlightEnrichment(overview = overview, castLine = castLine, logoUrl = logoUrl)
            }
        }
    }

    val animatedAmbient by animateColorAsState(
        targetValue = targetAmbient,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "tvSpotlightAmbient",
    )

    // where you left off, so Back lands on that card, with the rows where they were
    val savedAnchor = remember { TvFocusMemory.get("home") }
    val target = remember(shelves, savedAnchor) { tvReturnSpot(shelves, savedAnchor) }
    val targetShelfIdx = target.first
    val targetCardIdx = target.second
    val leftAt = remember { TvHomeKept.scroll.takeIf { savedAnchor != null && shelves.isNotEmpty() } }
    // the list's first item is what friends sent you, then the rows
    val shelfListState = rememberLazyListState(
        initialFirstVisibleItemIndex = leftAt?.first ?: if (targetShelfIdx > 0) targetShelfIdx + 1 else 0,
        initialFirstVisibleItemScrollOffset = leftAt?.second ?: 0,
    )
    DisposableEffect(shelfListState) {
        onDispose {
            TvHomeKept.scroll = shelfListState.firstVisibleItemIndex to shelfListState.firstVisibleItemScrollOffset
        }
    }
    TvContinueHold(api, shelves, onDropContinue)
    val firstCardFocus = remember { FocusRequester() }
    // the sidebar's Home (HomeTop): back to the first card of the first row,
    // even from Home scrolled down. that row's scroll is kept out here so it
    // can be put back to its start too
    val topCardFocus = remember { FocusRequester() }
    val topStart = remember { tvRowStart(TvHomeKept.rows[shelves.firstOrNull()?.id], targetCardIdx.takeIf { targetShelfIdx == 0 }) }
    val topRowState = rememberLazyListState(topStart.first, topStart.second)
    val rest = remember { RowRest() }
    FirstRowTurns(topRowState, shelves.firstOrNull()?.id, remember(shelves) { shelves.firstOrNull()?.items.orEmpty().map { it.key } }, rest, fresh = savedAnchor == null)
    val topAsks by HomeTop.asks
    LaunchedEffect(topAsks, shelves.isNotEmpty()) {
        if (shelves.isEmpty() || !HomeTop.take(topAsks)) return@LaunchedEffect
        // after the shell hands the focus to the page (90 and 290ms)
        delay(340L)
        runCatching { shelfListState.scrollToItem(0) }
        runCatching { topRowState.scrollToItem(0) }
        repeat(10) {
            androidx.compose.runtime.withFrameNanos { }
            if (runCatching { topCardFocus.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
    // up from the top shelf goes to the bell, never the sidebar rail: the rail
    // sits above the first cards, so plain focus search picked it. left at the
    // start of a row and back still open the sidebar.
    val bellFocus = remember { FocusRequester() }
    // once a visit: a row added above later must not pull the focus back
    var placed by remember { mutableStateOf(false) }
    val landed = remember { booleanArrayOf(false) }
    LaunchedEffect(shelves.isNotEmpty()) {
        if (shelves.isEmpty() || placed) return@LaunchedEffect
        placed = true
        // the row and its card have to be laid out before they can take the
        // focus. asked too early nothing happens, and the page's first card got it
        repeat(12) { turn ->
            androidx.compose.runtime.withFrameNanos { }
            runCatching { firstCardFocus.requestFocus() }
            if (landed[0]) return@LaunchedEffect
            if (turn == 4) runCatching { shelfListState.scrollToItem(if (targetShelfIdx > 0) targetShelfIdx + 1 else 0) }
        }
    }

    // Live clock text (updates every 15s)
    var clockText by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        while (true) {
            clockText = fmt.format(Date())
            delay(15_000L)
        }
    }

    val density = androidx.compose.ui.platform.LocalDensity.current
    val shelfBringIntoView = remember(density) {
        val headerClearancePx = with(density) { 42.dp.toPx() }
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float,
            ): Float {
                if (containerSize <= 0f) return 0f
                return if (kotlin.math.abs(offset - headerClearancePx) < 8f) 0f else offset - headerClearancePx
            }
        }
    }
    val rowBringIntoView = remember(density) {
        val pillClearancePx = with(density) { 78.dp.toPx() }
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float,
            ): Float {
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(animatedAmbient),
    ) {
        // 1. Full-bleed feathered HD backdrop anchored top-right
        val activeBackdrop = activeCard?.backdropUrl ?: activeCard?.posterUrl
        AnimatedContent(
            targetState = activeBackdrop,
            transitionSpec = {
                fadeIn(tween(380, easing = FastOutSlowInEasing))
                    .togetherWith(fadeOut(tween(260)))
            },
            label = "tvSpotlightBackdrop",
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.76f)
                .fillMaxHeight(0.68f),
        ) { url ->
            if (!url.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(url)
                        // a backdrop that changes with focus: 720p is what it looks like faded under
                        // the feathering, and a 1080p upload on every focus change was the slow frames
                        .size(1280, 720)
                        .precision(Precision.INEXACT)
                        .crossfade(false)
                        .build(),
                    imageLoader = imageLoader,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = bigPictureAt(url),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        TvHeroPreviewLayer(
            state = heroPreview,
            api = api,
            coordinator = coordinator,
            shelves = shelfListState,
            topRow = topRowState,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.76f)
                .fillMaxHeight(0.68f),
        )

        // Seamless cinema feathering from left & bottom into the living ambient canvas
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to animatedAmbient,
                        0.24f to animatedAmbient,
                        0.32f to animatedAmbient.copy(alpha = 0.96f),
                        0.54f to animatedAmbient.copy(alpha = 0.52f),
                        0.76f to Color.Transparent,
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
                        0.36f to Color.Transparent,
                        0.56f to animatedAmbient.copy(alpha = 0.84f),
                        0.70f to animatedAmbient,
                        1.0f to Color.Black.copy(alpha = 0.24f),
                    ),
                ),
        )

        // 2. Main vertical layout: Pinned Top Spotlight Stage + Scrollable Poster Shelves
        Column(modifier = Modifier.fillMaxSize()) {
            // Pinned top editorial metadata stage (46% height)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.45f)
                    .padding(start = 76.dp, end = 28.dp, top = 28.dp, bottom = 6.dp),
            ) {
                if (activeCard != null) {
                    val enrichKey = if (activeCard.detailKind != null && activeCard.detailId != null) {
                        "${activeCard.detailKind}:${activeCard.detailId}"
                    } else null
                    val enriched = enrichKey?.let { enrichmentCache[it] }
                    val preloadedLogo = if (activeCard.detailKind != null && activeCard.tmdbId != null) {
                        val lKey = "${activeCard.detailKind}:${activeCard.tmdbId}"
                        prefetchedLogos[lKey]
                    } else null
                    val logoUrl = enriched?.logoUrl ?: preloadedLogo
                    val overview = activeCard.overview ?: enriched?.overview
                    val castLine = enriched?.castLine ?: activeCard.castLine

                    AnimatedContent(
                        targetState = activeCard.key,
                        transitionSpec = {
                            fadeIn(tween(220)).togetherWith(fadeOut(tween(140)))
                        },
                        label = "tvSpotlightMeta",
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth(0.56f),
                    ) { _ ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (!logoUrl.isNullOrBlank()) {
                                SubcomposeAsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(logoUrl)
                                        .size(900)
                                        .precision(Precision.INEXACT)
                                        .crossfade(true)
                                        .build(),
                                    imageLoader = imageLoader,
                                    contentDescription = activeCard.title,
                                    contentScale = ContentScale.Fit,
                                    alignment = Alignment.BottomStart,
                                    modifier = Modifier
                                        .fillMaxWidth(0.86f)
                                        .height(66.dp),
                                    error = {
                                        Text(
                                            text = activeCard.title,
                                            color = Color.White,
                                            fontSize = 26.sp,
                                            lineHeight = 36.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = (-0.6).sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            } else {
                                Text(
                                    text = activeCard.title,
                                    color = Color.White,
                                    fontSize = 26.sp,
                                    lineHeight = 36.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-0.6).sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            if (!activeCard.subtitle.isNullOrBlank()) {
                                Text(
                                    text = activeCard.subtitle,
                                    color = Color.White.copy(alpha = 0.92f),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            // Meta line: Year · Runtime · Genres · ★ Rating · Content Rating Pill
                            if (activeCard.metaChips.isNotEmpty() || activeCard.ratingText != null || activeCard.contentRating != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (activeCard.metaChips.isNotEmpty()) {
                                        Text(
                                            text = activeCard.metaChips.joinToString("  ·  "),
                                            color = Color.White.copy(alpha = 0.78f),
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (!activeCard.ratingText.isNullOrBlank()) {
                                        Text(
                                            text = activeCard.ratingText,
                                            color = Color(0xFFFBBF24),
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    if (!activeCard.contentRating.isNullOrBlank()) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .border(1.dp, Color.White.copy(alpha = 0.42f), RoundedCornerShape(4.dp))
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        ) {
                                            Text(
                                                text = activeCard.contentRating,
                                                color = Color.White.copy(alpha = 0.88f),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
                            }

                            if (!overview.isNullOrBlank()) {
                                Text(
                                    text = overview,
                                    color = Color.White.copy(alpha = 0.84f),
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            if (!castLine.isNullOrBlank()) {
                                Text(
                                    text = castLine,
                                    color = Color.White.copy(alpha = 0.56f),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // Bottom 55%: Pure theatrical poster shelves
            CompositionLocalProvider(LocalBringIntoViewSpec provides shelfBringIntoView) {
                LazyColumn(
                    state = shelfListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.55f)
                        .tvHeroPreviewHost(heroPreview) { heroPreview.play(api, coordinator) },
                    contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item(key = "sent-to-you") {
                        Box(Modifier.tvHeroPreviewElsewhere(heroPreview)) {
                            SentToYouRow(
                                api = api,
                                onOpen = { onNavigate(PlayerDestination.ShareDetail(it.id)) },
                                startPadding = 76.dp,
                            )
                        }
                    }
                    itemsIndexed(shelves, key = { _, s -> s.id }) { shelfIdx, shelf ->
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(start = 76.dp, end = 24.dp),
                            ) {
                                Text(
                                    text = shelf.title,
                                    color = Color.White,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.2).sp,
                                )
                                if (!shelf.subtitle.isNullOrBlank()) {
                                    Text(
                                        text = "· ${shelf.subtitle}",
                                        color = Color.White.copy(alpha = 0.52f),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                            val rowStart = remember { tvRowStart(TvHomeKept.rows[shelf.id], targetCardIdx.takeIf { shelfIdx == targetShelfIdx }) }
                            val ownRowState = rememberLazyListState(rowStart.first, rowStart.second)
                            val rowState = if (shelfIdx == 0) topRowState else ownRowState
                            DisposableEffect(rowState, shelf.id) {
                                onDispose {
                                    TvHomeKept.rows[shelf.id] = TvRowScroll(
                                        rowState.firstVisibleItemIndex,
                                        rowState.firstVisibleItemScrollOffset,
                                        rowState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: rowState.firstVisibleItemIndex,
                                    )
                                }
                            }
                            CompositionLocalProvider(LocalBringIntoViewSpec provides rowBringIntoView) {
                                LazyRow(
                                    state = rowState,
                                    contentPadding = PaddingValues(start = 78.dp, end = 36.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    itemsIndexed(shelf.items, key = { _, c -> c.key }) { cardIdx, card ->
                                        TvCinemaPosterTile(
                                            card = card,
                                            style = shelf.cardStyle,
                                            modifier = Modifier
                                                .tvReturnTarget("home", shelfIdx, card.key)
                                                .then(if (shelfIdx == 0) Modifier.focusProperties { up = bellFocus } else Modifier)
                                                .then(
                                                    if (shelfIdx == targetShelfIdx && cardIdx == targetCardIdx) {
                                                        Modifier.focusRequester(firstCardFocus)
                                                    } else {
                                                        Modifier
                                                    },
                                                )
                                                .then(if (shelfIdx == 0 && cardIdx == 0) Modifier.focusRequester(topCardFocus) else Modifier),
                                            onFocused = {
                                                if (shelfIdx == targetShelfIdx && cardIdx == targetCardIdx) landed[0] = true
                                                TvFocusMemory.save("home", shelfIdx, cardIdx, card.key)
                                                rest.on(card.key)
                                                heroPreview.onFocus(card, shelf.id)
                                                settleFocus(card)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    // what people here said lately; no row when nobody reviewed anything
                    item(key = "reviewed-on-server") {
                        Box(Modifier.tvHeroPreviewElsewhere(heroPreview)) {
                            ReviewedOnServerRow(api = api, onNavigate = onNavigate, startPadding = 76.dp)
                        }
                    }
                }
            }
        }

        // 3. Top-Right Floating HUD: Live Clock Pill (and Mini Music Player when playing)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 18.dp, end = 24.dp),
        ) {
            val activeAudio = coordinator.activeItem
            if (activeAudio != null && !activeAudio.isVideo) {
                TvTopRightMiniPlayer(
                    coordinator = coordinator,
                    item = activeAudio,
                )
            }
            // the bell: a tv shows notifications here and in its list, never in a system tray
            val unread by NotificationCenter.unread.collectAsState()
            NotificationBellButton(
                count = unread,
                size = 32.dp,
                onClick = { onNavigate(PlayerDestination.Notifications) },
                modifier = Modifier.focusRequester(bellFocus),
            )
            if (clockText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = 0.34f))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = clockText,
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvCinemaPosterTile(
    card: TvSpotlightCard,
    style: TvCardStyle,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing),
        label = "tvTileScale",
    )
    val tileWidth: Dp
    val tileHeight: Dp
    val cornerRadius: Dp
    when (style) {
        TvCardStyle.POSTER -> {
            // a true 2:3 poster, as the browse pages draw it: 116 wide was
            // 0.59, narrower than any poster, and every one was cropped
            tileWidth = 131.dp
            tileHeight = 196.dp
            cornerRadius = 11.dp
        }
        TvCardStyle.WIDESCREEN -> {
            // 16:9 (196 wide was 1.56, a still cropped at the sides)
            tileWidth = 224.dp
            tileHeight = 126.dp
            cornerRadius = 11.dp
        }
        TvCardStyle.SQUARE -> {
            // square, for album covers (124 x 148 cropped every cover)
            tileWidth = 148.dp
            tileHeight = 148.dp
            cornerRadius = 11.dp
        }
    }
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .width(tileWidth)
            .height(tileHeight)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (focused) Modifier.shadow(16.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
                else Modifier,
            )
            .clip(shape)
            .background(SoulSyncColors.Panel2)
            .then(
                if (focused) Modifier.border(2.5.dp, Color.White, shape)
                else Modifier.border(1.dp, Color.White.copy(alpha = 0.08f), shape),
            )
            .onFocusChanged { state ->
                val now = state.isFocused || state.hasFocus
                if (now != focused) {
                    focused = now
                    if (now) onFocused()
                }
            }
            .then(
                if (card.onLongClick != null) {
                    // a tv-only tile: the default highlight would paint a grey box behind the title
                    Modifier.combinedClickable(
                        interactionSource = null,
                        indication = null,
                        onClick = card.onClick,
                        onLongClick = card.onLongClick,
                    )
                } else {
                    Modifier.clickable(onClick = card.onClick)
                },
            ),
    ) {
        // a widescreen tile draws the card's wide picture when it has one (#2819)
        val wide = if (style == TvCardStyle.WIDESCREEN) card.wideUrl else null
        if (wide != null && card.wideWhole) {
            WholeArtwork(
                url = wide,
                contentDescription = card.title,
                fallbackIcon = card.fallbackIcon,
                maxPx = 360,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            SoulSyncArtwork(
                url = wide ?: card.posterUrl,
                contentDescription = card.title,
                fallbackIcon = card.fallbackIcon,
                maxPx = 360,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Subtle dark bottom gradient if showing progress bar or Live badge
        if (card.progress != null || card.isLive) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(34.dp)
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))),
                    ),
            )
        }

        // Top-left badge (e.g. S4·E6 or ★ pinned)
        if (!card.badge.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = card.badge,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // watched: a small check in the top-right corner
        if (card.watched) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.66f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Check, contentDescription = "Watched", tint = Color.White, modifier = Modifier.size(12.dp))
            }
        }

        // Live emerald pill for Live TV cards
        if (card.isLive) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color(0xCC065F46))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF34D399)),
                )
                Text(
                    text = "LIVE",
                    color = Color.White,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }

        if (card.captionShow != null && card.captionTitle != null && youtubeTitlesOn()) {
            CardCaption(
                show = card.captionShow,
                title = card.captionTitle,
                overProgress = card.progress != null && card.progress > 0f,
                compact = style == TvCardStyle.WIDESCREEN,
            )
        }

        // Sleek Plex-style bottom progress bar on Continue Watching posters
        if (card.progress != null && card.progress > 0f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 7.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.28f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(card.progress.coerceIn(0.04f, 1f))
                        .clip(CircleShape)
                        .background(SoulSyncColors.AccentLight),
                )
            }
        }
    }
}

/**
 * Extracts a rich, cinema-tuned deep ambient hue from artwork so the full-screen canvas
 * shifts smoothly like Plex TV while guaranteeing high-contrast legibility for white text.
 */
internal fun extractCinemaAmbientColor(bitmap: Bitmap): Color {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return Color(0xFF161326)
    var rSum = 0L
    var gSum = 0L
    var bSum = 0L
    var count = 0L
    val stepX = (w / 10).coerceAtLeast(1)
    val stepY = (h / 10).coerceAtLeast(1)
    val hsv = FloatArray(3)
    var bestSat = 0f
    var bestColor = 0
    for (y in 0 until h step stepY) {
        for (x in 0 until w step stepX) {
            val px = bitmap.getPixel(x, y)
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            android.graphics.Color.RGBToHSV(r, g, b, hsv)
            val sat = hsv[1]
            val v = hsv[2]
            if (v > 0.16f && v < 0.92f) {
                val weight = (1 + (sat * 3f).toInt()).toLong()
                rSum += r * weight
                gSum += g * weight
                bSum += b * weight
                count += weight
                if (sat > bestSat && v > 0.24f) {
                    bestSat = sat
                    bestColor = px
                }
            }
        }
    }
    if (count == 0L) return Color(0xFF161326)
    val avgR = (rSum / count).toInt()
    val avgG = (gSum / count).toInt()
    val avgB = (bSum / count).toInt()
    // Blend 65% average + 35% most vibrant accent pixel for rich cinematic warmth
    val mixR = if (bestColor != 0) ((avgR * 0.65f) + (((bestColor shr 16) and 0xFF) * 0.35f)).toInt() else avgR
    val mixG = if (bestColor != 0) ((avgG * 0.65f) + (((bestColor shr 8) and 0xFF) * 0.35f)).toInt() else avgG
    val mixB = if (bestColor != 0) ((avgB * 0.65f) + ((bestColor and 0xFF) * 0.35f)).toInt() else avgB
    android.graphics.Color.RGBToHSV(mixR, mixG, mixB, hsv)
    // Clamp into rich, moody cinema luminance (deep plum, warm mahogany, midnight teal)
    hsv[1] = hsv[1].coerceIn(0.28f, 0.58f)
    hsv[2] = hsv[2].coerceIn(0.16f, 0.26f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

internal data class TvFocusAnchor(val shelfIdx: Int, val cardIdx: Int, val cardKey: String)

/**
 * the card to go back to when you leave the sidebar: the one you were on.
 * focusing the page itself landed on its first composed card, a row or two
 * up, and the page scrolled there each visit. cards on the pages that keep a
 * TvFocusMemory register here ([tvReturnTarget]); the shell asks [restore].
 */
internal object TvReturnFocus {
    private val targets = HashMap<String, FocusRequester>()
    var lastKey: String? = null

    fun key(screenKey: String, shelfIdx: Int, cardKey: String) = "$screenKey|$shelfIdx|$cardKey"

    fun register(key: String, requester: FocusRequester) {
        targets[key] = requester
    }

    fun unregister(key: String, requester: FocusRequester) {
        if (targets[key] === requester) targets.remove(key)
    }

    /** true when that card is on the page and took the focus */
    fun focus(screenKey: String, shelfIdx: Int, cardKey: String): Boolean {
        val requester = targets[key(screenKey, shelfIdx, cardKey)] ?: return false
        return runCatching { requester.requestFocus() }.isSuccess
    }

    // on every other page (Modifier.keptCard), and how many keys the page had when it was left
    private var card: FocusRequester? = null
    private var leftAt = -1

    fun cardFocus(own: FocusRequester, has: Boolean) {
        if (has) {
            card = own
            lastKey = null
            leftAt = -1
        } else if (card === own) {
            leftAt = CardReturn.keys
        }
    }

    /** the card, when the sidebar was opened from it. a key since then: you went to a tab or a button */
    internal fun cardLeft(): FocusRequester? = card.takeIf { lastKey == null && leftAt == CardReturn.keys }

    /** true when the card you left took the focus back */
    fun restore(): Boolean {
        val requester = lastKey?.let { targets[it] } ?: cardLeft() ?: return false
        return runCatching { requester.requestFocus() }.isSuccess
    }
}

@Composable
internal fun Modifier.tvReturnTarget(screenKey: String, shelfIdx: Int, cardKey: String): Modifier {
    val key = TvReturnFocus.key(screenKey, shelfIdx, cardKey)
    val requester = remember(key) { FocusRequester() }
    DisposableEffect(key) {
        TvReturnFocus.register(key, requester)
        onDispose { TvReturnFocus.unregister(key, requester) }
    }
    return this.focusRequester(requester)
}

/** what the tv's Home keeps between visits besides its rows (HomeWarmCache) */
internal object TvHomeKept {
    var navigate: (PlayerDestination) -> Unit = {}
    val open: (PlayerDestination) -> Unit = { navigate(it) }
    var navigateFriend: (FriendPlace, PlayerDestination?) -> Unit = { _, _ -> }
    val openFriend: (FriendPlace, PlayerDestination?) -> Unit = { place, dest -> navigateFriend(place, dest) }

    /** hold OK on a continue watching card (TvContinueMenu.kt) */
    var hold: (ProgressRow, TvSpotlightCard) -> Unit = { _, _ -> }

    /** the rows' scroll as Home was left: (first item, offset) */
    var scroll: Pair<Int, Int>? = null

    /** each row's own, by its id */
    val rows = HashMap<String, TvRowScroll>()
}

/** the card with its menu. a friend's has none: it's their place, not one here */
private fun TvSpotlightCard.held(item: ProgressRow): TvSpotlightCard =
    if (item.friend != null) this else copy(onLongClick = { TvHomeKept.hold(item, this) })

/** a row's scroll as it was left: the first card, how far into it, and the last one on screen */
internal class TvRowScroll(val first: Int, val offset: Int, val last: Int)

/** (card, offset) a row starts at: where it was, unless [card] (the one to come back to) isn't on screen there */
internal fun tvRowStart(left: TvRowScroll?, card: Int?): Pair<Int, Int> = when {
    left != null && (card == null || card in left.first..left.last) -> left.first to left.offset
    else -> (card ?: 0) to 0
}

/** what the rows were built from: the big things by identity, the rest by value */
internal class TvShelfInputs(private val same: List<Any?>, private val equal: List<Any?>) {
    fun matches(other: TvShelfInputs?): Boolean = other != null &&
        same.size == other.same.size && same.indices.all { same[it] === other.same[it] } &&
        equal == other.equal
}

/** (row, card) of the card you left, wherever it is now; its old place when it's gone, else the first */
internal fun tvReturnSpot(shelves: List<TvSpotlightShelf>, left: TvFocusAnchor?): Pair<Int, Int> =
    if (left == null) 0 to 0 else tvReturnSpotIn(shelves.map { s -> s.items.map { it.key } }, left)

/** the same, for a page with rows of its own kind: each row's card keys */
internal fun tvReturnSpotIn(rows: List<List<String>>, left: TvFocusAnchor?): Pair<Int, Int> {
    if (left == null) return 0 to 0
    val there = rows.getOrNull(left.shelfIdx)
    if (there?.getOrNull(left.cardIdx) == left.cardKey) return left.shelfIdx to left.cardIdx
    // a row above came or went, or its row was put in another order
    rows.forEachIndexed { row, keys ->
        val at = keys.indexOf(left.cardKey)
        if (at >= 0) return row to at
    }
    if (there.isNullOrEmpty()) return 0 to 0
    return left.shelfIdx to left.cardIdx.coerceIn(there.indices)
}

/** the catalogue by id and name, each map made the first time it's asked for */
internal class TvHomeLookups(private val catalog: VideoCatalog) {
    val moviesById by lazy { catalog.movies.associateBy { it.id } }
    val showsById by lazy { catalog.shows.associateBy { it.id } }
    val recentEpById by lazy { catalog.recentEpisodes.associateBy { it.id } }
    val showsByTitle by lazy { catalog.shows.associateBy { it.title.trim().lowercase(Locale.US) } }
    val showsByEpisodeId by lazy {
        buildMap<Int, CatalogShow> {
            catalog.recentEpisodes.forEach { ep -> showsById[ep.showId]?.let { put(ep.id, it) } }
            catalog.shows.forEach { s ->
                s.episodes.forEach { arr ->
                    val epId = arr.getOrNull(0)?.let { el -> runCatching { el.toString().trim('"').toInt() }.getOrNull() }
                    if (epId != null) putIfAbsent(epId, s)
                }
            }
        }
    }
    val youtubeById by lazy { catalog.youtube.associateBy { it.id } }
    val youtubeAvatarByChannel by lazy {
        buildMap<String, String> {
            catalog.youtube.forEach { yt ->
                val ch = yt.channelTitle?.trim()?.lowercase(Locale.US)
                val av = yt.channelAvatar?.takeIf { it.isNotBlank() }
                if (!ch.isNullOrBlank() && av != null) putIfAbsent(ch, av)
            }
        }
    }
    // one card per title across libraries on the rows built from the whole catalog
    val copies by lazy { TitleCopies.of(catalog) }
}

internal object TvFocusMemory {
    private val anchors = mutableMapOf<String, TvFocusAnchor>()

    fun save(screenKey: String, shelfIdx: Int, cardIdx: Int, cardKey: String) {
        anchors[screenKey] = TvFocusAnchor(shelfIdx, cardIdx, cardKey)
        TvReturnFocus.lastKey = TvReturnFocus.key(screenKey, shelfIdx, cardKey)
    }

    fun get(screenKey: String): TvFocusAnchor? = anchors[screenKey]

    /** another profile, or another server: its pages start at the top */
    fun forget() {
        anchors.clear()
        PlaylistsLeft.place = null
        TvHomeKept.scroll = null
        TvHomeKept.rows.clear()
        TvReturnFocus.lastKey = null
    }
}
