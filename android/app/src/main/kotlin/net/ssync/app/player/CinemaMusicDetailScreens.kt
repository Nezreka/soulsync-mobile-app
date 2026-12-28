package net.ssync.app.player

import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.ArtistListeningStats
import net.ssync.player.ArtistTopTrack
import net.ssync.player.LibAlbum
import net.ssync.player.LibAlbumDetail
import net.ssync.player.LibArtistDetail
import net.ssync.player.LibTrack
import net.ssync.player.albumKind
import net.ssync.player.lastPlayedOn
import net.ssync.player.MissingSongs
import net.ssync.player.MusicApiResult
import net.ssync.player.MusicTrackRequestResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.RadioSet
import net.ssync.player.TasteThing
import net.ssync.player.SongRefPayload

private fun fmtMusicBytes(bytes: Long): String? {
    if (bytes <= 0L) return null
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) "${"%.2f".format(mb / 1024.0)} GB" else "${"%.0f".format(mb)} MB"
}

private fun fmtMusicDuration(raw: Long?): String? {
    if (raw == null || raw <= 0L) return null
    val sec = if (raw > 10_000L) raw / 1000L else raw
    val m = sec / 60L
    val s = sec % 60L
    return "$m:${s.toString().padStart(2, '0')}"
}

private fun fmtAlbumTotalRuntime(tracks: List<LibTrack>): String? {
    val totalSec = tracks.sumOf { t ->
        val raw = t.duration ?: 0L
        if (raw > 10_000L) raw / 1000L else raw
    }
    if (totalSec <= 0L) return null
    val hrs = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    return if (hrs > 0) "${hrs}h ${mins}m" else "${mins} min"
}

@Composable
internal fun rememberMusicAmbientColor(artUrl: String?): Color {
    val context = LocalContext.current
    val imageLoader = LocalSoulSyncImageLoader.current
    var target by remember(artUrl) { mutableStateOf(Color(0xFF141126)) }
    LaunchedEffect(artUrl) {
        if (artUrl.isNullOrBlank()) return@LaunchedEffect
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
        if (extracted != null) target = extracted
    }
    val animated by animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "musicDetailAmbient",
    )
    return animated
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberCinemaViewportSpec(): BringIntoViewSpec {
    val density = LocalDensity.current
    return remember(density) {
        val padPx = with(density) { 40.dp.toPx() }
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                if (containerSize <= 0f) return 0f
                val bottom = containerSize - padPx
                return when {
                    offset < padPx -> offset - padPx
                    offset + size > bottom -> (offset + size) - bottom
                    else -> 0f
                }
            }
        }
    }
}

/** Rate with the album's buttons: "Rate", then your stars ("★ 4½"). the music apps' stars too */
@Composable
private fun AlbumRatePill(api: PlayerApiClient, t: RateTarget, title: String, artist: String?, cover: String?) {
    val label = rateButtonLabel(api, t) ?: return
    var open by remember { mutableStateOf(false) }
    val rated = RatingsHub.get(t)?.rating != null
    CinemaMusicActionPill(
        label = label.removePrefix("★ "),
        icon = if (rated) androidx.compose.material.icons.Icons.Default.Star else androidx.compose.material.icons.Icons.Default.StarBorder,
        onClick = { open = true },
    )
    if (open) RateSheet(api, t, title, artist, cover) { open = false }
}

/** left (pressed, not held) runs [open] instead of the focus search */
private fun Modifier.leftOpens(open: () -> Unit): Modifier = onPreviewKeyEvent {
    if (it.key == Key.DirectionLeft) {
        // a held left stops here; a fresh press opens the sidebar
        if (it.type == KeyEventType.KeyDown && TvLeftEdge.opensSidebar(it.nativeKeyEvent.repeatCount)) open()
        true
    } else {
        false
    }
}

/** a focused tv button grows a little and wears an accent ring over white */
internal const val TV_FOCUS_SCALE = 1.08f
internal val TV_FOCUS_RING = 2.5.dp

@Composable
internal fun CinemaMusicActionPill(
    label: String,
    icon: ImageVector,
    primary: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    // the row's first pill: left goes to the sidebar, not the page's things below
    onLeft: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    // on a tv only the focused pill is white: a white play at rest read as focused
    val tvLook = LocalIsTv.current
    val bg = when {
        focused -> Color.White
        primary && tvLook -> SoulSyncColors.Accent
        primary -> Color.White.copy(alpha = 0.92f)
        else -> Color.White.copy(alpha = 0.12f)
    }
    val fg = when {
        focused -> SoulSyncColors.Ink
        primary && !tvLook -> SoulSyncColors.Ink
        else -> Color.White
    }
    val borderColor = when {
        focused && tvLook -> SoulSyncColors.AccentLight
        focused -> Color.White
        primary && tvLook -> SoulSyncColors.AccentLight.copy(alpha = 0.55f)
        primary -> Color.White
        else -> Color.White.copy(alpha = 0.24f)
    }
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (focused && tvLook) TV_FOCUS_SCALE else 1f,
        label = "musicPillScale",
    )
    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(bg)
            .border(if (focused && tvLook) TV_FOCUS_RING else 1.2.dp, borderColor, CircleShape)
            .then(if (onLeft != null) Modifier.leftOpens(onLeft) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            // the pill paints its own focus; the tv-wide wash would tint the white
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = if (tvLook) null else androidx.compose.foundation.LocalIndication.current,
                onClick = onClick,
            )
            .padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
        Text(text = label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun CinemaMusicTagChip(
    label: String,
    accent: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> Color.White
        accent -> Color(0x2E34D399)
        else -> Color.White.copy(alpha = 0.10f)
    }
    val fg = when {
        focused -> SoulSyncColors.Ink
        accent -> Color(0xFF6EE7B7)
        else -> Color.White.copy(alpha = 0.88f)
    }
    val border = when {
        focused -> Color.White
        accent -> Color(0x6634D399)
        else -> Color.White.copy(alpha = 0.18f)
    }
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .border(0.8.dp, border, CircleShape)
            .then(
                if (onClick != null) {
                    Modifier
                        .onFocusChanged { focused = it.isFocused || it.hasFocus }
                        .clickable(onClick = onClick)
                } else Modifier,
            )
            .padding(horizontal = 11.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

// ── Cinema Artist Detail Screen (Plexamp-Beating, TV + Mobile) ────────────────

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun CinemaArtistDetailScreen(
    artistId: Int,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    onDeviceRevoked: () -> Unit,
    seed: ArtistSeed? = null,
) {
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val warmHit = HomeWarmCache.baseUrl == api.baseUrl && HomeWarmCache.artistDetails.containsKey(artistId)
    var artist by remember(artistId, api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.artistDetails[artistId] else null) }
    var isLoading by remember(artistId, api.baseUrl) { mutableStateOf(!warmHit) }
    var topTracks by rememberKept("topTracks", artistId) { mutableStateOf<List<ArtistTopTrack>>(emptyList()) }
    var yourPlays by rememberKept("yourPlays", artistId) { mutableStateOf<ArtistListeningStats?>(null) }
    var similarAlbums by rememberKept("similarAlbums", artistId) { mutableStateOf<List<LibAlbum>>(emptyList()) }
    var bioExpanded by remember(artistId) { mutableStateOf(false) }

    LaunchedEffect(artistId, api) {
        if (!warmHit) isLoading = true
        coroutineScope {
            launch {
                when (val r = api.fetchArtistDetail(artistId, resolve = MissingPlays.here())) {
                    is MusicApiResult.Success -> {
                        artist = r.data
                        HomeWarmCache.artistDetails[artistId] = r.data
                        isLoading = false
                        if (r.data.isListingPending) launch {
                            api.pollArtistListing(artistId) {
                                artist = it
                                HomeWarmCache.artistDetails[artistId] = it
                            }
                        }
                        // Pull same-genre albums by OTHER artists in library for "Fans Also Like"
                        val primaryGenre = (r.data.genres + r.data.about?.tags.orEmpty())
                            .map { it.trim() }
                            .firstOrNull { it.isNotBlank() }
                        if (primaryGenre != null) {
                            launch {
                                val gAlbums = (api.fetchAlbums(limit = 32, page = 1, genre = primaryGenre) as? MusicApiResult.Success)
                                    ?.data.orEmpty()
                                    .filter { it.artistId != r.data.id && !it.artistName.equals(r.data.name, ignoreCase = true) }
                                    .distinctBy { it.artistId ?: it.id }
                                    .take(14)
                                similarAlbums = gAlbums
                            }
                        }
                    }
                    MusicApiResult.DeviceRevoked -> onDeviceRevoked()
                    is MusicApiResult.Error -> Unit
                }
                isLoading = false
            }
            launch {
                (api.fetchArtistTopTracks(artistId, limit = 10) as? MusicApiResult.Success)?.let {
                    topTracks = it.data
                }
            }
            launch {
                (api.fetchArtistYourPlays(artistId) as? MusicApiResult.Success)?.let {
                    yourPlays = it.data
                }
            }
        }
    }

    val a = artist
    if (isLoading && a == null) {
        if (seed != null && seed.name.isNotBlank()) ArtistSeedSkeleton(seed, isTv) else LoadingBox()
        return
    }
    if (a == null) {
        EmptyBox("Artist not found.")
        return
    }

    val heroUrl = api.artwork.resolve(a.imageUrl ?: a.remoteImageUrl)
        ?: a.albums.firstOrNull()?.let { api.artwork.resolve(it.imageUrl ?: it.remoteImageUrl) ?: api.artwork.albumArtwork(it.id) }
    val ambient = rememberMusicAmbientColor(heroUrl)
    val bio = a.about?.bio ?: a.summary
    val activeTrackId = coordinator.activeItem?.takeIf { it.itemType == "track" }?.itemId
    val topLiked = rememberLikedTracksState(api)
    val sideStart = if (isTv) 78.dp else 18.dp
    val sideEnd = if (isTv) 32.dp else 18.dp

    fun playArtistTracks(shuffle: Boolean) {
        if (topTracks.isNotEmpty()) {
            val base = topTracks.map { t ->
                ActivePlayable(
                    itemType = "track",
                    itemId = t.id.toString(),
                    title = t.title,
                    subtitle = t.artist.ifBlank { a.name },
                    artworkUrl = api.artwork.resolve(t.imageUrl) ?: t.albumId?.let { api.artwork.albumArtwork(it) } ?: heroUrl,
                    streamUrl = api.streamUrl("track", t.id.toString()),
                    parentId = t.albumId?.toString(),
                )
            }
            // shuffled: everything of theirs, not just the top songs
            if (shuffle) scope.launch { LibraryShuffle.start(api, coordinator, mapOf("artist" to "$artistId"), loaded = base) }
            else coordinator.playAudio(base.first(), base.drop(1))
        } else {
            // nothing of theirs is here: their newest release, looked for song by song
            val first = (a.albums + a.eps + a.singles).let { all -> all.firstOrNull { it.tracksPresent > 0 } ?: all.firstOrNull() }
            if (first != null) {
                scope.launch {
                    if (shuffle && LibraryShuffle.start(api, coordinator, mapOf("artist" to "$artistId"))) return@launch
                    val list = api.albumSongs(first.id).let { if (shuffle) it.shuffled() else it }
                    if (list.isNotEmpty()) coordinator.playAudio(list.first(), list.drop(1))
                }
            }
        }
    }

    // an older server has no radio from an artist: their songs with a few that share their genre
    val olderArtistRadio: suspend () -> String = {
        val pool = mutableListOf<ActivePlayable>()
        topTracks.forEach { t ->
            pool += ActivePlayable(
                itemType = "track",
                itemId = t.id.toString(),
                title = t.title,
                subtitle = t.artist.ifBlank { a.name },
                artworkUrl = api.artwork.resolve(t.imageUrl) ?: t.albumId?.let { api.artwork.albumArtwork(it) } ?: heroUrl,
                streamUrl = api.streamUrl("track", t.id.toString()),
                parentId = t.albumId?.toString(),
            )
        }
        similarAlbums.take(4).forEach { sim ->
            val det = (api.fetchAlbumDetail(sim.id) as? MusicApiResult.Success)?.data ?: return@forEach
            val cover = api.artwork.resolve(det.imageUrl) ?: api.artwork.albumArtwork(det.id)
            det.tracks.filter { it.isOwned }.take(3).forEach { tr ->
                pool += ActivePlayable(
                    itemType = "track",
                    itemId = tr.id.toString(),
                    title = tr.title,
                    subtitle = det.primaryArtist?.name ?: sim.artistName.orEmpty(),
                    artworkUrl = cover,
                    streamUrl = api.streamUrl("track", tr.id.toString()),
                    parentId = det.id.toString(),
                )
            }
        }
        val shuffled = pool.distinctBy { it.itemId }.shuffled()
        if (shuffled.isNotEmpty()) coordinator.playAudio(shuffled.first(), shuffled.drop(1))
        if (shuffled.isEmpty()) "No radio from ${a.name} yet" else "Radio from ${a.name}"
    }

    val viewportSpec = rememberCinemaViewportSpec()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ambient),
    ) {
        // Feathered full-bleed artist backdrop anchored top-right (TV) or top (Mobile)
        if (!heroUrl.isNullOrBlank()) {
            AsyncImage(
                model = heroUrl,
                imageLoader = LocalSoulSyncImageLoader.current,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = if (isTv) {
                    Modifier.align(Alignment.TopEnd).fillMaxWidth(0.72f).fillMaxHeight(0.68f).alpha(0.45f)
                } else {
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().height(340.dp).alpha(0.38f)
                },
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to ambient,
                        (if (isTv) 0.28f else 0f) to ambient,
                        0.38f to ambient.copy(alpha = 0.88f),
                        0.72f to Color.Transparent,
                        1.0f to Color.Transparent,
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.20f),
                        0.42f to ambient.copy(alpha = 0.84f),
                        0.68f to SoulSyncColors.Ink,
                        1.0f to Color(0xFF080A12),
                    ),
                ),
        )

        val artistListState = keptList("page")
        // a tv opens the artist on play, not the sidebar; a key press stops it pulling focus
        val artistPlayFocus = remember { FocusRequester() }
        var artistHeroFocused by remember(artistId) { mutableStateOf(false) }
        var artistUserActed by remember(artistId) { mutableStateOf(false) }
        if (isTv) FocusOnOpen(artistId, artistPlayFocus, holds = { artistHeroFocused }, userActed = { artistUserActed })
        val artistToSidebar: (() -> Unit)? = if (!isTv) null else {
            {
                TvReturnFocus.lastKey = TvReturnFocus.key("artist:$artistId", 0, "hero")
                TvSidebarDoor.open?.invoke()
            }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides viewportSpec) {
            LazyColumn(
                state = artistListState,
                contentPadding = PaddingValues(top = if (isTv) 22.dp else 64.dp, bottom = 44.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) artistUserActed = true; false },
            ) {
                // 1. Hero Header (TV landscape split vs Mobile centered)
                item(key = "artist-hero") {
                    val releaseSummary = buildList {
                        // what's in the library, not all they released
                        fun count(of: List<LibAlbum>, one: String) = of.count { it.isHere }.let { n -> if (n > 0) add(if (n == 1) "1 $one" else "$n ${one}s") }
                        count(a.albums, "Album")
                        count(a.eps, "EP")
                        count(a.singles, "Single")
                        fmtMusicBytes(a.totalSizeBytes)?.let { add(it) }
                    }.joinToString(" · ")

                    if (isTv) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged {
                                    if (it.hasFocus) {
                                        scope.launch { artistListState.animateScrollToItem(0, 0) }
                                    }
                                }
                                .padding(start = sideStart, end = sideEnd),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(144.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(2.dp, Color.White.copy(alpha = 0.28f), CircleShape),
                            ) {
                                SoulSyncArtwork(
                                    url = heroUrl,
                                    contentDescription = a.name,
                                    fallbackIcon = Icons.Default.Person,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "ARTIST",
                                    color = Color.White.copy(alpha = 0.62f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 1.4.sp,
                                )
                                Text(
                                    text = a.name,
                                    color = Color.White,
                                    fontSize = 30.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    lineHeight = 34.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (releaseSummary.isNotBlank()) {
                                    Text(
                                        text = releaseSummary,
                                        color = Color.White.copy(alpha = 0.78f),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                                if (a.genres.isNotEmpty() || !a.style.isNullOrBlank()) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        a.genres.take(4).forEach { g ->
                                            CinemaMusicTagChip(
                                                label = g,
                                                onClick = { onNavigate(PlayerDestination.MusicGenre(g)) },
                                            )
                                        }
                                        a.style?.takeIf { it.isNotBlank() }?.let {
                                            CinemaMusicTagChip(label = it)
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .focusRequester(artistPlayFocus)
                                        .tvReturnTarget("artist:$artistId", 0, "hero")
                                        .onFocusChanged { artistHeroFocused = it.hasFocus },
                                ) {
                                    CinemaMusicActionPill(
                                        label = "Play Top",
                                        icon = Icons.Default.PlayArrow,
                                        primary = true,
                                        onClick = { playArtistTracks(shuffle = false) },
                                        onLeft = artistToSidebar,
                                    )
                                    CinemaMusicActionPill(
                                        label = "Shuffle",
                                        icon = Icons.Default.Shuffle,
                                        onClick = { playArtistTracks(shuffle = true) },
                                    )
                                    RadioPill(RadioSet.ARTIST, artistId, a.name, api, coordinator, label = "Artist Radio", older = olderArtistRadio)
                                    TastePill(TasteThing("artist", a.name), api)
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(138.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(2.dp, Color.White.copy(alpha = 0.26f), CircleShape),
                            ) {
                                SoulSyncArtwork(
                                    url = heroUrl,
                                    contentDescription = a.name,
                                    fallbackIcon = Icons.Default.Person,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Text(
                                text = a.name,
                                color = Color.White,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.ExtraBold,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (releaseSummary.isNotBlank()) {
                                Text(
                                    text = releaseSummary,
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 13.sp,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            if (a.genres.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    a.genres.take(4).forEach { g ->
                                        CinemaMusicTagChip(
                                            label = g,
                                            onClick = { onNavigate(PlayerDestination.MusicGenre(g)) },
                                        )
                                    }
                                }
                            }
                            // the last one is long: it goes under the others, a row cut it to "Don't"
                            FlowRow(
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CinemaMusicActionPill(
                                    label = "Play",
                                    icon = Icons.Default.PlayArrow,
                                    primary = true,
                                    onClick = { playArtistTracks(shuffle = false) },
                                )
                                CinemaMusicActionPill(
                                    label = "Shuffle",
                                    icon = Icons.Default.Shuffle,
                                    onClick = { playArtistTracks(shuffle = true) },
                                )
                                RadioPill(RadioSet.ARTIST, artistId, a.name, api, coordinator, older = olderArtistRadio)
                                TastePill(TasteThing("artist", a.name), api)
                            }
                        }
                    }
                }

                // the artist's albums in one go (send to a phone on a tv)
                item(key = "artist-download") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = sideStart, end = sideEnd),
                        horizontalArrangement = if (isTv) Arrangement.Start else Arrangement.Center,
                    ) {
                        GroupDownloadButton(
                            api = api,
                            target = DownloadTarget(
                                type = "artist",
                                id = a.id.toString(),
                                title = a.name,
                                artwork = relativeArt(heroUrl),
                                groupTitle = a.name,
                            ),
                        )
                    }
                }

                // 2. "You & [Artist]" Personal Listening Card (beats Plexamp!)
                yourPlays?.takeIf { it.playCount > 0 }?.let { stats ->
                    item(key = "artist-your-plays") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = sideStart, end = sideEnd, top = 12.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "You & ${a.name}",
                                    color = Color.White,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.weight(1f),
                                )
                                lastPlayedOn(stats.lastPlayed, System.currentTimeMillis() / 1000)?.let { on ->
                                    Text(
                                        text = "Last played $on",
                                        color = Color.White.copy(alpha = 0.56f),
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        modifier = Modifier.padding(start = 12.dp),
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                ArtistStatTile(
                                    label = "TOTAL PLAYS",
                                    value = stats.playCount.toString(),
                                    modifier = Modifier.weight(1f),
                                )
                                ArtistStatTile(
                                    label = "LAST 30 DAYS",
                                    value = stats.plays30d.toString(),
                                    modifier = Modifier.weight(1f),
                                )
                                stats.rank?.let { rk ->
                                    ArtistStatTile(
                                        label = "YOUR RANK",
                                        // a phone's tile has no room for "of how many"
                                        value = "#$rk" + stats.artistsPlayed?.takeIf { isTv }?.let { " / $it" }.orEmpty(),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            if (stats.months.any { it.plays > 0 }) {
                                val maxM = (stats.months.maxOfOrNull { it.plays } ?: 1).coerceAtLeast(1)
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "12-MONTH LISTENING ACTIVITY",
                                        color = Color.White.copy(alpha = 0.50f),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.9.sp,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth().height(42.dp),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalAlignment = Alignment.Bottom,
                                    ) {
                                        stats.months.forEach { m ->
                                            val frac = (m.plays.toFloat() / maxM.toFloat()).coerceIn(0.08f, 1f)
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxHeight(frac)
                                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                                    .background(
                                                        if (m.plays > 0) Color.White.copy(alpha = 0.78f)
                                                        else Color.White.copy(alpha = 0.12f),
                                                    ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Popular Tracks (ranked playable list!)
                if (topTracks.isNotEmpty()) {
                    item(key = "artist-popular-header") {
                        Text(
                            text = "Popular Tracks",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(start = sideStart, end = sideEnd, top = 14.dp, bottom = 4.dp),
                        )
                    }
                    itemsIndexed(topTracks.take(8), key = { idx, t -> "top-$idx-${t.id}" }) { idx, tr ->
                        val isPlaying = activeTrackId == tr.id.toString()
                        val art = api.artwork.resolve(tr.imageUrl) ?: tr.albumId?.let { api.artwork.albumArtwork(it) } ?: heroUrl
                        var rowSelf by remember { mutableStateOf(false) }
                        var rowHasFocus by remember { mutableStateOf(false) }
                        val topPaint = trackRowPaint(rowSelf, rowHasFocus, rowFocusable = true)
                        val rowFocused = topPaint == TrackRowPaint.Lit
                        // like and ⋯ on a popular track too (they had neither, on any
                        // device), and the remote reaches them (TvTrackRowFocus)
                        val topSong = SongRefPayload(
                            title = tr.title,
                            artist = tr.artist.ifBlank { a.name },
                            album = tr.album,
                            durationMs = tr.durationMs,
                            lib2TrackId = tr.id,
                        )
                        val topPlayable = ActivePlayable(
                            itemType = "track",
                            itemId = tr.id.toString(),
                            title = tr.title,
                            subtitle = tr.artist.ifBlank { a.name },
                            artworkUrl = art,
                            streamUrl = api.streamUrl("track", tr.id.toString()),
                            durationMs = tr.durationMs ?: 0L,
                            parentId = tr.albumId?.toString(),
                        )
                        val openTopContext = LocalMediaContextMenu.current
                        val topMenu = { openTopContext(topPlayable.toContextItem(topSong)) }
                        val tvRow = rememberTvTrackRow()
                        CompositionLocalProvider(LocalTvTrackRow provides tvRow) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = sideStart, end = sideEnd)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    when (topPaint) {
                                        TrackRowPaint.Lit -> Color.White
                                        TrackRowPaint.Tint -> Color.White.copy(alpha = 0.16f)
                                        TrackRowPaint.Rest -> if (isPlaying) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.04f)
                                    },
                                )
                                .onFocusChanged { rowSelf = it.isFocused; rowHasFocus = it.hasFocus }
                                .tvTrackRow(tvRow, onMenu = topMenu)
                                .combinedClickable(interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = if (net.ssync.pairing.ui.LocalIsTv.current) null else androidx.compose.foundation.LocalIndication.current, onLongClick = topMenu) {
                                    val queue = topTracks.map { q ->
                                        ActivePlayable(
                                            itemType = "track",
                                            itemId = q.id.toString(),
                                            title = q.title,
                                            subtitle = q.artist.ifBlank { a.name },
                                            artworkUrl = api.artwork.resolve(q.imageUrl) ?: q.albumId?.let { api.artwork.albumArtwork(it) } ?: heroUrl,
                                            streamUrl = api.streamUrl("track", q.id.toString()),
                                            parentId = q.albumId?.toString(),
                                        )
                                    }
                                    coordinator.playAudio(queue[idx], queue.drop(idx + 1))
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(modifier = Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                                if (isPlaying) {
                                    Icon(
                                        imageVector = Icons.Default.GraphicEq,
                                        contentDescription = "Playing",
                                        tint = if (rowFocused) SoulSyncColors.Ink else Color.White,
                                        modifier = Modifier.size(16.dp),
                                    )
                                } else {
                                    Text(
                                        text = "${idx + 1}",
                                        color = if (rowFocused) Color(0xFF475569) else Color.White.copy(alpha = 0.55f),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            SoulSyncArtwork(
                                url = art,
                                contentDescription = tr.title,
                                fallbackIcon = Icons.Default.MusicNote,
                                modifier = Modifier.size(38.dp).clip(RoundedCornerShape(7.dp)),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr.title,
                                    color = if (rowFocused) SoulSyncColors.Ink else Color.White,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val sub = buildList {
                                    tr.album?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    if (tr.playCount > 0) add("${tr.playCount} plays")
                                }.joinToString(" · ")
                                if (sub.isNotBlank()) {
                                    Text(
                                        text = sub,
                                        color = if (rowFocused) Color(0xFF475569) else Color.White.copy(alpha = 0.62f),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            fmtMusicDuration(tr.durationMs)?.let { dur ->
                                Text(
                                    text = dur,
                                    color = if (rowFocused) Color(0xFF475569) else Color.White.copy(alpha = 0.62f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            TrackRowActionIcons(song = topSong, playable = topPlayable, likedState = topLiked)
                        }
                        }
                    }
                }

                // 4. Discography Rails (Albums, EPs, Singles, Appears On)
                if (a.albums.isNotEmpty()) {
                    item(key = "artist-albums") {
                        CinemaDiscographyRail(
                            title = "Albums",
                            releases = a.albums,
                            api = api,
                            startPad = sideStart,
                            endPad = sideEnd,
                            onAlbumClick = { rel -> onNavigate(PlayerDestination.AlbumDetail(rel.id, seed = rel.toSeed(api))) },
                        )
                    }
                }
                if (a.eps.isNotEmpty()) {
                    item(key = "artist-eps") {
                        CinemaDiscographyRail(
                            title = "EPs",
                            releases = a.eps,
                            api = api,
                            startPad = sideStart,
                            endPad = sideEnd,
                            onAlbumClick = { rel -> onNavigate(PlayerDestination.AlbumDetail(rel.id, seed = rel.toSeed(api))) },
                        )
                    }
                }
                if (a.singles.isNotEmpty()) {
                    item(key = "artist-singles") {
                        CinemaDiscographyRail(
                            title = "Singles",
                            releases = a.singles,
                            api = api,
                            startPad = sideStart,
                            endPad = sideEnd,
                            onAlbumClick = { rel -> onNavigate(PlayerDestination.AlbumDetail(rel.id, seed = rel.toSeed(api))) },
                        )
                    }
                }
                if (a.appearsOn.isNotEmpty()) {
                    item(key = "artist-appears-on") {
                        CinemaDiscographyRail(
                            title = "Appears On",
                            releases = a.appearsOn,
                            api = api,
                            startPad = sideStart,
                            endPad = sideEnd,
                            onAlbumClick = { rel -> onNavigate(PlayerDestination.AlbumDetail(rel.id, seed = rel.toSeed(api))) },
                        )
                    }
                }

                if (a.isListingPending) {
                    item(key = "artist-listing") {
                        Text(
                            text = "Looking up everything ${a.name} has released…",
                            color = Color.White.copy(alpha = 0.62f),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(start = sideStart, end = sideEnd, top = 14.dp),
                        )
                    }
                }

                // 5. Fans Also Like (In Your Library)
                if (similarAlbums.size >= 2) {
                    item(key = "artist-similar") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = if (LocalVisiting.current) "Fans Also Like · In Their Library" else "Fans Also Like · In Your Library",
                                color = Color.White,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(start = sideStart, end = sideEnd),
                            )
                            LazyRow(
                                state = keptList("similar"),
                                contentPadding = PaddingValues(start = sideStart, end = sideEnd),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                items(similarAlbums, key = { "sim-al-${it.id}" }) { sim ->
                                    val simArt = api.artwork.resolve(sim.imageUrl ?: sim.remoteImageUrl)
                                        ?: api.artwork.albumArtwork(sim.id)
                                    AlbumGridTile(
                                        title = sim.artistName?.takeIf { it.isNotBlank() } ?: sim.title,
                                        subtitle = sim.title,
                                        artworkUrl = simArt,
                                        tracksPresent = sim.tracksPresent,
                                        trackCount = sim.trackCount,
                                        modifier = Modifier.width(if (isTv) 156.dp else 138.dp).keptCard("similar-${sim.id}"),
                                        onClick = {
                                            if (sim.artistId != null) {
                                                onNavigate(PlayerDestination.ArtistDetail(sim.artistId!!, sim.artistName?.takeIf { it.isNotBlank() }?.let { ArtistSeed(it) }))
                                            } else {
                                                onNavigate(PlayerDestination.AlbumDetail(sim.id, seed = sim.toSeed(api)))
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // 6. About [Artist] Bento Card
                if (!bio.isNullOrBlank() || !a.label.isNullOrBlank() || !a.mood.isNullOrBlank() || a.about?.tags.orEmpty().isNotEmpty()) {
                    item(key = "artist-about") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = sideStart, end = sideEnd)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
                                .clickable { bioExpanded = !bioExpanded }
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "About ${a.name}",
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            if (!bio.isNullOrBlank()) {
                                Text(
                                    text = bio,
                                    color = Color.White.copy(alpha = 0.76f),
                                    fontSize = 13.5.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (bioExpanded) Int.MAX_VALUE else 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (bio.length > 180) {
                                    Text(
                                        text = if (bioExpanded) "Show less" else "Read full biography",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            val tags = (a.about?.tags.orEmpty() + listOfNotNull(a.mood, a.label))
                                .map { it.trim() }
                                .filter { it.isNotBlank() }
                                .distinctBy { it.lowercase() }
                                .take(8)
                            if (tags.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    tags.forEach { tag ->
                                        CinemaMusicTagChip(
                                            label = "#$tag",
                                            onClick = { onNavigate(PlayerDestination.SearchQuery(tag)) },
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
}

/** the label, the date, the sound: boxes on a tv, one under the other on a phone */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReleaseFacts(al: LibAlbumDetail, sound: String?, isTv: Boolean) {
    val facts = listOfNotNull(
        al.label?.takeIf { it.isNotBlank() }?.let { Triple("RECORD LABEL", it, 200.dp) },
        (al.releaseDate?.takeIf { it.isNotBlank() } ?: al.year?.toString())?.let { Triple("RELEASED", it, 150.dp) },
        sound?.let { Triple("AUDIO FORMAT", it, 210.dp) },
        listOfNotNull(al.style?.takeIf { it.isNotBlank() }, al.mood?.takeIf { it.isNotBlank() })
            .joinToString(" · ").takeIf { it.isNotBlank() }?.let { Triple("STYLE & MOOD", it, 210.dp) },
    )
    if (isTv) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            facts.forEach { (label, value, width) ->
                ArtistStatTile(label = label, value = value, modifier = Modifier.width(width))
            }
        }
        return
    }
    Column {
        facts.forEachIndexed { i, (label, value, _) ->
            if (i > 0) HorizontalDivider(thickness = 0.75.dp, color = Color.White.copy(alpha = 0.10f))
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = label,
                    color = Color.White.copy(alpha = 0.56f),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp,
                )
                Text(
                    text = value,
                    color = Color.White,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ArtistStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.28f))
            .border(0.75.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.52f),
            fontSize = 9.5.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.8.sp,
        )
        Text(
            text = value,
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun CinemaDiscographyRail(
    title: String,
    releases: List<LibAlbum>,
    api: PlayerApiClient,
    startPad: androidx.compose.ui.unit.Dp,
    endPad: androidx.compose.ui.unit.Dp,
    onAlbumClick: (LibAlbum) -> Unit,
) {
    val isTv = LocalIsTv.current
    Column(
        modifier = Modifier.padding(top = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = startPad, end = endPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                text = "${releases.size}",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        LazyRow(
            state = keptList("albums-$title"),
            contentPadding = PaddingValues(start = startPad, end = endPad),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(releases, key = { it.id }) { album ->
                val alArt = api.artwork.resolve(album.imageUrl ?: album.remoteImageUrl)
                    ?: api.artwork.albumArtwork(album.id)
                AlbumGridTile(
                    title = album.title,
                    subtitle = listOfNotNull(
                        album.year?.toString(),
                        if (!album.isHere) MissingPlays.NOT_HERE else if (album.trackCount > 0) tracks(album.trackCount) else null,
                    ).joinToString(" · "),
                    artworkUrl = alArt,
                    tracksPresent = album.tracksPresent,
                    trackCount = album.trackCount,
                    contextItem = MediaContextItem(
                        itemType = "album",
                        itemId = album.id.toString(),
                        title = album.title,
                        subtitle = album.artistName.orEmpty(),
                        artworkUrl = alArt,
                        isVideo = false,
                        onOpenDetails = { onAlbumClick(album) },
                    ),
                    onClick = { onAlbumClick(album) },
                    modifier = Modifier.width(if (isTv) 162.dp else 144.dp).keptCard("albums-$title-${album.id}"),
                )
            }
        }
    }
}

// ── Cinema Album Detail Screen (Plexamp-Beating, TV + Mobile) ─────────────────

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun CinemaAlbumDetailScreen(
    albumId: Int,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onDeviceRevoked: () -> Unit,
    onNavigate: (PlayerDestination) -> Unit,
    highlightTrackId: Int? = null,
    seed: AlbumSeed? = null,
) {
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val warmHit = HomeWarmCache.baseUrl == api.baseUrl && HomeWarmCache.albumDetails.containsKey(albumId)
    var album by remember(albumId, api.baseUrl) { mutableStateOf(if (warmHit) HomeWarmCache.albumDetails[albumId] else null) }
    var isLoading by remember(albumId, api.baseUrl) { mutableStateOf(!warmHit) }
    var loadError by remember(albumId) { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableStateOf(0) }
    var moreByArtist by rememberKept("moreByArtist", albumId) { mutableStateOf<List<LibAlbum>>(emptyList()) }
    // playlists with its songs, and albums that sound like it (AlbumMoreRows)
    var albumMore by rememberKept("albumMore", albumId, api.baseUrl) { mutableStateOf<net.ssync.player.AlbumMore?>(null) }
    LaunchedEffect(albumId, api.baseUrl) {
        albumMore = (api.fetchAlbumMore(albumId) as? MusicApiResult.Success)?.data
    }
    val likedState = rememberLikedTracksState(api)

    LaunchedEffect(albumId, api, reloadNonce) {
        if (!warmHit) isLoading = true
        loadError = null
        when (val r = api.fetchAlbumDetail(albumId, resolve = true)) {
            is MusicApiResult.Success -> {
                album = r.data
                HomeWarmCache.albumDetails[albumId] = r.data
                isLoading = false
                val aid = r.data.primaryArtist?.id
                if (aid != null) {
                    launch {
                        val aDet = HomeWarmCache.artistDetails[aid]
                            ?: (api.fetchArtistDetail(aid) as? MusicApiResult.Success)?.data?.also {
                                HomeWarmCache.artistDetails[aid] = it
                            }
                        if (aDet != null) {
                            moreByArtist = (aDet.albums + aDet.eps)
                                .filter { it.id != albumId && it.isHere }
                                .distinctBy { it.id }
                                .take(16)
                        }
                    }
                }
            }
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> loadError = r.message
        }
        isLoading = false
        // the server is fetching the release's real tracklist: refresh until missing songs have names
        if (album?.isTracklistPending == true) {
            api.pollAlbumTracklist(albumId, onDeviceRevoked = onDeviceRevoked) {
                album = it
                HomeWarmCache.albumDetails[albumId] = it
            }
        }
    }

    val al = album
    if (isLoading && al == null) {
        // the card's own title, artist, art and year at once, songs to follow
        if (seed != null) AlbumSeedSkeleton(seed, isTv) else LoadingBox()
        return
    }
    if (al == null) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EmptyBox(loadError ?: "Album not found.")
            if (loadError != null) {
                Spacer(modifier = Modifier.height(12.dp))
                TvAwareOutlinedButton(
                    onClick = { reloadNonce += 1 },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.dpadFocusable(RoundedCornerShape(999.dp)),
                ) {
                    Text("Retry", color = Color.White)
                }
            }
        }
        return
    }

    val reqState = remember(albumId) { mutableStateMapOf<String, String>() }
    var requestingAll by remember { mutableStateOf(false) }

    val coverUrl = albumCoverUrl(api, al.id, al.imageUrl)
    val ambient = rememberMusicAmbientColor(coverUrl)
    val activeTrackId = coordinator.activeItem?.takeIf { it.itemType == "track" }?.itemId
    val sideStart = if (isTv) 78.dp else 18.dp
    val sideEnd = if (isTv) 32.dp else 18.dp

    // each song that plays and its row: the ones that aren't in the library too, when this profile plays those
    val playsMissing = MissingPlays.here()
    val queue = remember(al, coverUrl, playsMissing) { al.queue(api, playsMissing) }
    val playableTracks = remember(queue) { queue.map { it.second } }
    val ownedCount = remember(al.tracks) { al.tracks.count { it.isOwned } }
    val clips by MissingSongs.clips.collectAsState()
    val missingEntries = al.tracks.mapIndexedNotNull { idx, t ->
        if (t.isRequestable) Triple(idx, t, "${t.id ?: "m-$idx"}") else null
    }
    val unrequestedMissing = missingEntries.filter { (_, _, key) ->
        val st = reqState[key]
        st == null || st == "error"
    }
    val distinctDiscs = al.tracks.mapNotNull { it.discNumber }.distinct()
    val showDiscHeaders = distinctDiscs.size > 1
    val totalDuration = fmtAlbumTotalRuntime(al.tracks)

    // the album says what it is at the top. a row says it again only when its songs differ, or a tv has the room
    val showsFormat = remember(al.tracks, isTv) { isTv || al.tracks.mapNotNull { it.file?.format?.uppercase()?.ifBlank { null } }.distinct().size > 1 }

    // Audio quality rollup from owned track files (Plexamp-grade Lossless / Hi-Res / Bitrate badge!)
    val audioBadge = remember(al.tracks) {
        val files = al.tracks.mapNotNull { it.file }
        val fmt = files.mapNotNull { it.format?.uppercase()?.takeIf { f -> f.isNotBlank() } }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        val avgBr = files.mapNotNull { it.bitrate?.takeIf { b -> b > 0 } }.takeIf { it.isNotEmpty() }?.average()?.toInt()
        val isLossless = fmt in setOf("FLAC", "ALAC", "WAV", "AIFF", "DSD")
        if (fmt != null) {
            val brLabel = avgBr?.let { if (it > 10_000) "${it / 1000} kbps" else "$it kbps" }
            val text = listOfNotNull(fmt, brLabel).joinToString(" · ")
            text to isLossless
        } else null
    }

    suspend fun requestTrack(idx: Int, t: LibTrack, key: String) {
        // an untitled track would send an empty title: wait for the real tracklist
        if (!t.isRequestable) return
        val cur = reqState[key]
        if (cur == "sending" || cur == "wishlist" || cur == "requested" || cur == "owned") return
        reqState[key] = "sending"
        when (val r = api.requestMusicTrack(
            title = t.title,
            artist = al.primaryArtist?.name ?: "Unknown Artist",
            album = al.title,
            albumId = al.id,
            artistId = al.primaryArtist?.id,
            trackId = t.id,
            trackNumber = t.trackNumber ?: (idx + 1),
            discNumber = t.discNumber ?: 1,
            durationMs = t.duration,
            year = al.year,
            imageUrl = al.imageUrl,
        )) {
            is MusicApiResult.Success -> reqState[key] = when (r.data) {
                MusicTrackRequestResult.Wishlist -> "wishlist"
                MusicTrackRequestResult.Requested -> "requested"
                MusicTrackRequestResult.Owned -> "owned"
                is MusicTrackRequestResult.Error -> "error"
            }
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> reqState[key] = "error"
        }
    }

    val albumListState = keptList("page")
    val albumRate = remember(albumId) { RateTarget("album", albumId.toString()) }
    JumpToReviews(albumListState)
    LaunchedEffect(al.tracks, highlightTrackId) {
        val idx = if (highlightTrackId == null) -1 else al.tracks.indexOfFirst { it.id == highlightTrackId }
        if (idx >= 0) {
            // the page's top and the list's head come before the first song.
            // one that can be seen already leaves the cover where it is
            val page = snapshotFlow { albumListState.layoutInfo }.first { it.visibleItemsInfo.isNotEmpty() }
            val row = page.visibleItemsInfo.firstOrNull { it.index == idx + 2 }
            if (row == null || row.offset + row.size > page.viewportEndOffset - page.afterContentPadding) {
                albumListState.animateScrollToItem(idx + 1)
            }
        }
    }

    val viewportSpec = rememberCinemaViewportSpec()
    // a tv opens the album on play, not the sidebar; a key press stops it pulling focus
    val albumPlayFocus = remember { FocusRequester() }
    var albumHeroFocused by remember(albumId) { mutableStateOf(false) }
    var albumUserActed by remember(albumId) { mutableStateOf(false) }
    if (isTv) FocusOnOpen(albumId, albumPlayFocus, holds = { albumHeroFocused }, userActed = { albumUserActed })
    // left from the first button: the sidebar, and right comes back to it
    val albumReturnKey = TvReturnFocus.key("album:$albumId", 0, "hero")
    val albumToSidebar: (() -> Unit)? = if (!isTv) null else {
        {
            TvReturnFocus.lastKey = albumReturnKey
            TvSidebarDoor.open?.invoke()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) albumUserActed = true; false }
            .background(ambient),
    ) {
        if (!coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = coverUrl,
                imageLoader = LocalSoulSyncImageLoader.current,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = if (isTv) {
                    Modifier.align(Alignment.TopEnd).fillMaxWidth(0.72f).fillMaxHeight(0.68f).alpha(0.36f)
                } else {
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().height(380.dp).alpha(0.32f)
                },
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to ambient,
                        (if (isTv) 0.28f else 0f) to ambient,
                        0.40f to ambient.copy(alpha = 0.88f),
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
                        0.0f to Color.Black.copy(alpha = 0.18f),
                        0.42f to ambient.copy(alpha = 0.86f),
                        0.72f to SoulSyncColors.Ink,
                        1.0f to Color(0xFF080A12),
                    ),
                ),
        )

        CompositionLocalProvider(LocalBringIntoViewSpec provides viewportSpec) {
            LazyColumn(
                state = albumListState,
                contentPadding = PaddingValues(top = if (isTv) 22.dp else 64.dp, bottom = 44.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                // 1. Hero Stage (TV split vs Mobile centered Plexamp hero)
                item(key = "album-hero") {
                    val metaParts = buildList {
                        albumKind(al.albumType)?.let { add(it) }
                        al.year?.let { add(it.toString()) }
                        if (ownedCount == al.tracks.size) {
                            add(tracks(al.tracks.size))
                        } else {
                            add("$ownedCount/${tracks(al.tracks.size)}")
                        }
                        totalDuration?.let { add(it) }
                        fmtMusicBytes(al.totalSizeBytes)?.let { add(it) }
                    }
                    val artistName = al.primaryArtist?.name
                    val artistRefId = al.primaryArtist?.id

                    if (isTv) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged {
                                    if (it.hasFocus) {
                                        scope.launch { albumListState.animateScrollToItem(0, 0) }
                                    }
                                }
                                .padding(start = sideStart, end = sideEnd, bottom = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(26.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(168.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(14.dp)),
                            ) {
                                SoulSyncArtwork(
                                    url = coverUrl,
                                    contentDescription = al.title,
                                    fallbackIcon = Icons.Default.MusicNote,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = al.title,
                                    color = Color.White,
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    lineHeight = 32.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    // wrap before the corner mini player instead of running under it
                                    modifier = Modifier.padding(end = if (TvMiniPlayerState.shown) 300.dp else 0.dp),
                                )
                                if (!artistName.isNullOrBlank()) {
                                    // up from play lands here: it shows it like the buttons do
                                    var artistLinkFocused by remember { mutableStateOf(false) }
                                    Text(
                                        text = artistName,
                                        color = if (artistLinkFocused) SoulSyncColors.Ink else Color.White.copy(alpha = 0.88f),
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (artistLinkFocused) Color.White else Color.Transparent)
                                            .then(if (albumToSidebar != null) Modifier.leftOpens(albumToSidebar) else Modifier)
                                            .onFocusChanged { artistLinkFocused = it.isFocused || it.hasFocus }
                                            .clickable(enabled = artistRefId != null) {
                                                artistRefId?.let { onNavigate(PlayerDestination.ArtistDetail(it, ArtistSeed(al.primaryArtist?.name.orEmpty()))) }
                                            }
                                            .padding(horizontal = if (artistLinkFocused) 8.dp else 0.dp, vertical = 2.dp),
                                    )
                                }
                                Text(
                                    text = metaParts.joinToString(" · "),
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                HeroRating(api, albumRate)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    audioBadge?.let { (text, isLossless) ->
                                        CinemaMusicTagChip(label = if (isLossless) "LOSSLESS · $text" else text, accent = isLossless)
                                    }
                                    al.label?.takeIf { it.isNotBlank() }?.let { CinemaMusicTagChip(label = it, onClick = { onNavigate(PlayerDestination.MusicLabel(it)) }) }
                                    al.genres.take(3).forEach { g ->
                                        CinemaMusicTagChip(label = g, onClick = { onNavigate(PlayerDestination.MusicGenre(g)) })
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                // the page opens here, on its first button (play when there are songs)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .focusRequester(albumPlayFocus)
                                        .then(if (isTv) Modifier.tvReturnTarget("album:$albumId", 0, "hero") else Modifier)
                                        .onFocusChanged { albumHeroFocused = it.hasFocus },
                                ) {
                                    if (playableTracks.isNotEmpty()) {
                                        CinemaMusicActionPill(
                                            label = "Play Album",
                                            icon = Icons.Default.PlayArrow,
                                            primary = true,
                                            onClick = { coordinator.playAudio(playableTracks.first(), playableTracks.drop(1)) },
                                            onLeft = albumToSidebar,
                                        )
                                        CinemaMusicActionPill(
                                            label = "Shuffle",
                                            icon = Icons.Default.Shuffle,
                                            onClick = {
                                                val s = playableTracks.shuffled()
                                                coordinator.playAudio(s.first(), s.drop(1))
                                            },
                                        )
                                        if (ownedCount > 0) RadioPill(RadioSet.ALBUM, albumId, al.title, api, coordinator)
                                    }
                                    AlbumRatePill(api, albumRate, al.title, artistName, coverUrl)
                                    if (artistRefId != null) {
                                        CinemaMusicActionPill(
                                            label = "Artist",
                                            icon = Icons.Default.Person,
                                            onClick = { onNavigate(PlayerDestination.ArtistDetail(artistRefId, ArtistSeed(al.primaryArtist?.name.orEmpty()))) },
                                            // no songs here: artist is the first button
                                            onLeft = albumToSidebar?.takeIf { playableTracks.isEmpty() },
                                        )
                                    }
                                    if (unrequestedMissing.isNotEmpty()) {
                                        CinemaMusicActionPill(
                                            label = if (requestingAll) "Requesting…" else "Get Missing (${unrequestedMissing.size})",
                                            icon = Icons.Default.Download,
                                            onClick = {
                                                if (!requestingAll) {
                                                    scope.launch {
                                                        requestingAll = true
                                                        for ((i, t, key) in unrequestedMissing) requestTrack(i, t, key)
                                                        requestingAll = false
                                                    }
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(224.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(1.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(18.dp)),
                            ) {
                                SoulSyncArtwork(
                                    url = coverUrl,
                                    contentDescription = al.title,
                                    fallbackIcon = Icons.Default.MusicNote,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = al.title,
                                color = Color.White,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.ExtraBold,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!artistName.isNullOrBlank()) {
                                Text(
                                    text = artistName,
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .dpadFocusable(RoundedCornerShape(8.dp)).clickable(enabled = artistRefId != null) {
                                            artistRefId?.let { onNavigate(PlayerDestination.ArtistDetail(it, ArtistSeed(al.primaryArtist?.name.orEmpty()))) }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                            Text(
                                text = metaParts.joinToString(" · "),
                                color = Color.White.copy(alpha = 0.68f),
                                fontSize = 12.5.sp,
                                textAlign = TextAlign.Center,
                            )
                            HeroRating(api, albumRate)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                audioBadge?.let { (text, isLossless) ->
                                    CinemaMusicTagChip(label = if (isLossless) "LOSSLESS · $text" else text, accent = isLossless)
                                }
                                al.label?.takeIf { it.isNotBlank() }?.let { CinemaMusicTagChip(label = it, onClick = { onNavigate(PlayerDestination.MusicLabel(it)) }) }
                                al.genres.take(3).forEach { g ->
                                    CinemaMusicTagChip(label = g, onClick = { onNavigate(PlayerDestination.MusicGenre(g)) })
                                }
                            }
                            // five buttons don't fit a narrow phone: they wrap
                            FlowRow(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (playableTracks.isNotEmpty()) {
                                    CinemaMusicActionPill(
                                        label = "Play",
                                        icon = Icons.Default.PlayArrow,
                                        primary = true,
                                        onClick = { coordinator.playAudio(playableTracks.first(), playableTracks.drop(1)) },
                                    )
                                    CinemaMusicActionPill(
                                        label = "Shuffle",
                                        icon = Icons.Default.Shuffle,
                                        onClick = {
                                            val s = playableTracks.shuffled()
                                            coordinator.playAudio(s.first(), s.drop(1))
                                        },
                                    )
                                    if (ownedCount > 0) RadioPill(RadioSet.ALBUM, albumId, al.title, api, coordinator)
                                    AlbumRatePill(api, albumRate, al.title, artistName, coverUrl)
                                }
                                if (unrequestedMissing.isNotEmpty()) {
                                    CinemaMusicActionPill(
                                        label = if (requestingAll) "…" else "Get (${unrequestedMissing.size})",
                                        icon = Icons.Default.Download,
                                        onClick = {
                                            if (!requestingAll) {
                                                scope.launch {
                                                    requestingAll = true
                                                    for ((i, t, key) in unrequestedMissing) requestTrack(i, t, key)
                                                    requestingAll = false
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Tracklist Header (with the whole album's download, or send to a phone on a tv)
                item(key = "album-tracks-head") {
                    if (ownedCount > 0) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = sideStart, end = sideEnd, top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "$ownedCount ${if (ownedCount == 1) "song" else "songs"}",
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            GroupDownloadButton(
                                api = api,
                                target = DownloadTarget(
                                    type = "album",
                                    id = al.id.toString(),
                                    title = al.title,
                                    subtitle = al.primaryArtist?.name.orEmpty(),
                                    artwork = relativeArt(coverUrl),
                                    groupTitle = al.title,
                                ),
                            )
                        }
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(start = sideStart, end = sideEnd, top = 6.dp, bottom = 6.dp),
                        thickness = 0.75.dp,
                        color = Color.White.copy(alpha = 0.12f),
                    )
                }

                // 3. Track Rows (with multi-disc headers, quality pills, Like, Playlist & Request)
                itemsIndexed(al.tracks, key = { idx, t -> "${t.id ?: "m-$idx"}-${t.discNumber}-${t.trackNumber}" }) { idx, tr ->
                    val prevDisc = if (idx > 0) al.tracks[idx - 1].discNumber else null
                    val thisDisc = tr.discNumber ?: 1
                    val showDisc = showDiscHeaders && (idx == 0 || thisDisc != prevDisc)
                    val owned = tr.isOwned
                    // it isn't in the library and plays anyway, looked for when its turn comes
                    val lookedFor = if (owned) null else queue.firstOrNull { it.first == idx }?.second
                    val plays = owned || lookedFor != null
                    val isPlaying = plays && activeTrackId == (lookedFor?.itemId ?: tr.id.toString())
                    val isHighlighted = highlightTrackId != null && tr.id == highlightTrackId
                    val trackKey = "${tr.id ?: "m-$idx"}"
                    val rStatus = reqState[trackKey]
                    val songRef = if (owned && tr.id != null) {
                        SongRefPayload(
                            title = tr.title,
                            artist = al.primaryArtist?.name ?: "Unknown Artist",
                            album = al.title,
                            durationMs = tr.duration,
                            lib2TrackId = tr.id,
                        )
                    } else null
                    val pItem = if (owned && songRef != null) {
                        ActivePlayable(
                            itemType = "track",
                            itemId = tr.id.toString(),
                            title = tr.title,
                            subtitle = al.primaryArtist?.name ?: al.title,
                            artworkUrl = coverUrl,
                            streamUrl = api.streamUrl("track", tr.id.toString()),
                            parentId = al.id.toString(),
                        )
                    } else null
                    val openContext = LocalMediaContextMenu.current

                    Column(modifier = Modifier.padding(start = sideStart, end = sideEnd)) {
                        if (showDisc) {
                            Text(
                                text = "DISC $thisDisc",
                                color = Color.White.copy(alpha = 0.55f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.2.sp,
                                modifier = Modifier.padding(top = 10.dp, bottom = 6.dp, start = 8.dp),
                            )
                        }
                        // the row itself lights white; one of its buttons focused
                        // only tints it, so the button's own ring shows
                        var rowSelf by remember { mutableStateOf(false) }
                        var rowHasFocus by remember { mutableStateOf(false) }
                        // a song that can't play: its row can't take focus (its Request badge
                        // is the stop), no row-to-button handoff, and never the row's white
                        val tvRow = if (plays) rememberTvTrackRow() else null
                        val paint = trackRowPaint(rowSelf, rowHasFocus, rowFocusable = plays)
                        val rowFocused = paint == TrackRowPaint.Lit
                        CompositionLocalProvider(LocalTvTrackRow provides tvRow) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    when {
                                        paint == TrackRowPaint.Lit -> Color.White
                                        paint == TrackRowPaint.Tint -> Color.White.copy(alpha = 0.16f)
                                        isPlaying || isHighlighted -> Color.White.copy(alpha = 0.14f)
                                        else -> Color.White.copy(alpha = 0.03f)
                                    },
                                )
                                .onFocusChanged { rowSelf = it.isFocused; rowHasFocus = it.hasFocus }
                                .tvTrackRow(tvRow, onMenu = pItem?.let { p -> { openContext(p.toContextItem(songRef)) } })
                                .combinedClickable(interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = if (net.ssync.pairing.ui.LocalIsTv.current) null else androidx.compose.foundation.LocalIndication.current, 
                                    enabled = plays,
                                    onClick = {
                                        val playIdx = queue.indexOfFirst { it.first == idx }
                                        if (playIdx >= 0) {
                                            coordinator.playAudio(playableTracks[playIdx], playableTracks.drop(playIdx + 1))
                                        }
                                    },
                                    // a long press, or holding select on a tv
                                    onLongClick = pItem?.let { p -> { openContext(p.toContextItem(songRef)) } },
                                )
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(modifier = Modifier.width(26.dp), contentAlignment = Alignment.Center) {
                                if (isPlaying) {
                                    Icon(
                                        imageVector = Icons.Default.GraphicEq,
                                        contentDescription = "Playing",
                                        tint = if (rowFocused) SoulSyncColors.Ink else Color.White,
                                        modifier = Modifier.size(18.dp),
                                    )
                                } else {
                                    Text(
                                        text = "${tr.trackNumber ?: (idx + 1)}",
                                        color = if (rowFocused) Color(0xFF475569) else Color.White.copy(alpha = if (plays) 0.56f else 0.30f),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = tr.displayTitle(idx + 1),
                                        color = if (rowFocused) SoulSyncColors.Ink else Color.White.copy(alpha = if (owned) 1f else if (plays) 0.82f else 0.45f),
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (tr.explicit) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(if (rowFocused) Color(0x22000000) else Color.White.copy(alpha = 0.14f))
                                                .padding(horizontal = 4.dp, vertical = 1.dp),
                                        ) {
                                            Text(
                                                text = "E",
                                                color = if (rowFocused) SoulSyncColors.Ink else Color.White.copy(alpha = 0.78f),
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                            )
                                        }
                                    }
                                    tr.file?.format?.uppercase()?.takeIf { showsFormat && it.isNotBlank() }?.let { fmt ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(if (rowFocused) Color(0x18000000) else Color.White.copy(alpha = 0.08f))
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        ) {
                                            Text(
                                                text = fmt,
                                                color = if (rowFocused) Color(0xFF334155) else Color.White.copy(alpha = 0.58f),
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
                                if (lookedFor != null) {
                                    Text(
                                        text = if (clips[lookedFor.itemId] == true) MissingPlays.CLIP else MissingPlays.NOT_HERE,
                                        color = if (rowFocused) Color(0xFF475569) else Color.White.copy(alpha = 0.55f),
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                    )
                                }
                            }
                            if (pItem != null && songRef != null) {
                                TrackRowActionIcons(
                                    song = songRef,
                                    playable = pItem,
                                    likedState = likedState,
                                )
                            }
                            if (!owned && (tr.isRequestable || rStatus != null)) {
                                val badgeLabel = when (rStatus) {
                                    "sending" -> "Requesting…"
                                    "wishlist" -> "In Wishlist"
                                    "requested" -> "Requested"
                                    "owned" -> "Owned"
                                    else -> "Request"
                                }
                                // on the row's white it turns dark, or nobody reads it
                                val badgeInk = if (rowFocused) SoulSyncColors.Ink else Color.White
                                Surface(
                                    shape = CircleShape,
                                    color = badgeInk.copy(alpha = 0.12f),
                                    border = BorderStroke(0.75.dp, badgeInk.copy(alpha = 0.24f)),
                                    modifier = Modifier
                                        .then(tvRowAction(first = plays && pItem == null, last = true))
                                        .clip(CircleShape)
                                        .dpadFocusable(CircleShape)
                                        .clickable { scope.launch { requestTrack(idx, tr, trackKey) } },
                                ) {
                                    Text(
                                        text = badgeLabel,
                                        color = badgeInk,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                            fmtMusicDuration(tr.duration)?.let { dur ->
                                Text(
                                    text = dur,
                                    color = if (rowFocused) Color(0xFF475569) else Color.White.copy(alpha = if (plays) 0.62f else 0.35f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                        }
                    }
                }

                // reviews on this server (an album's stars are the music apps' stars too)
                item(key = "album-server-reviews") {
                    AlbumReviewsItem(api, albumRate, al.title)
                }

                // 4. About This Release Bento Card
                val hasMetaCard = !al.label.isNullOrBlank() || !al.releaseDate.isNullOrBlank() || !al.style.isNullOrBlank() || !al.mood.isNullOrBlank() || audioBadge != null
                if (hasMetaCard) {
                    item(key = "album-about") {
                        Spacer(modifier = Modifier.height(14.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = sideStart, end = sideEnd)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "About This Release",
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            ReleaseFacts(al, audioBadge?.first, isTv)
                        }
                    }
                }

                // 5. More by [Artist] Rail
                if (moreByArtist.isNotEmpty() && !al.primaryArtist?.name.isNullOrBlank()) {
                    item(key = "album-more-by-artist") {
                        Spacer(modifier = Modifier.height(16.dp))
                        CinemaDiscographyRail(
                            title = "More by ${al.primaryArtist?.name}",
                            releases = moreByArtist,
                            api = api,
                            startPad = sideStart,
                            endPad = sideEnd,
                            onAlbumClick = { rel -> onNavigate(PlayerDestination.AlbumDetail(rel.id, seed = rel.toSeed(api))) },
                        )
                    }
                }
                albumMoreRows(albumMore, api, sideStart, sideEnd, onNavigate)
            }
        }

    }
}

/**
 * the album page before the album has loaded: what the card that opened it
 * already knew (art, title, artist, year), with the song list sketched in.
 * a busy server used to mean a blank screen for as long as it took.
 */
@Composable
private fun AlbumSeedSkeleton(seed: AlbumSeed, isTv: Boolean) {
    val ambient = rememberMusicAmbientColor(seed.artUrl)
    val pulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "albumSkeleton").animateFloat(
        initialValue = 0.04f,
        targetValue = 0.10f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(900),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "albumSkeletonPulse",
    )
    val sideStart = if (isTv) 78.dp else 18.dp
    val sideEnd = if (isTv) 32.dp else 18.dp
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(ambient.copy(alpha = 0.55f), Color(0xFF07080D)))),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = sideStart, end = sideEnd, top = if (isTv) 40.dp else 72.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Bottom) {
                SoulSyncArtwork(
                    url = seed.artUrl,
                    contentDescription = seed.title,
                    fallbackIcon = Icons.Default.MusicNote,
                    modifier = Modifier
                        .size(if (isTv) 220.dp else 150.dp)
                        .clip(RoundedCornerShape(14.dp)),
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "ALBUM",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.4.sp,
                    )
                    Text(
                        text = seed.title.ifBlank { net.ssync.player.UNTITLED_ALBUM },
                        color = Color.White,
                        fontSize = if (isTv) 34.sp else 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val line = listOfNotNull(
                        seed.artist?.takeIf { it.isNotBlank() },
                        seed.year?.toString(),
                        seed.trackCount.takeIf { it > 0 }?.let { tracks(it) },
                    ).joinToString(" · ")
                    if (line.isNotBlank()) {
                        Text(text = line, color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp, maxLines = 1)
                    }
                }
            }
            repeat(if (isTv) 7 else 9) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isTv) 46.dp else 52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = pulse)),
                )
            }
        }
    }
}

/** the artist page before it loads: the name and picture the card had */
@Composable
private fun ArtistSeedSkeleton(seed: ArtistSeed, isTv: Boolean) {
    val pulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "artistSkeleton").animateFloat(
        initialValue = 0.04f,
        targetValue = 0.10f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(900),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "artistSkeletonPulse",
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF07080D))
            .padding(start = if (isTv) 78.dp else 18.dp, end = if (isTv) 32.dp else 18.dp, top = if (isTv) 48.dp else 72.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
            SoulSyncArtwork(
                url = seed.imageUrl,
                contentDescription = seed.name,
                fallbackIcon = Icons.Default.Person,
                modifier = Modifier.size(if (isTv) 150.dp else 110.dp).clip(CircleShape),
            )
            Text(
                text = seed.name,
                color = Color.White,
                fontSize = if (isTv) 38.sp else 26.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        repeat(6) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = pulse)),
            )
        }
    }
}
