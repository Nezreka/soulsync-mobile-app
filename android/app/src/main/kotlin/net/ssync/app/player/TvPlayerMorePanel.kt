@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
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
import kotlinx.coroutines.launch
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
    /** the title the rows are about: "movie" + its id, or "show" + the show's */
    val kind: String = "movie",
    val selfId: Int = 0,
    val crew: List<net.ssync.player.CrewMember> = emptyList(),
    val studio: String? = null,
    val extras: net.ssync.player.TitleExtras? = null,
    val notes: List<net.ssync.player.PlayerNote> = emptyList(),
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
    /** a page from the panel (a person, a title): the video tucks away and it opens */
    onOpen: (PlayerDestination) -> Unit,
    /** where the video is now, for "add a mark here" */
    positionMs: () -> Long = { 0L },
    /** a mark jumps the video to its moment */
    onSeek: (Long) -> Unit = {},
    /** the video's chapters: a row of them, a press jumps there */
    chapters: List<net.ssync.player.VideoChapter> = emptyList(),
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
    val panelScope = androidx.compose.runtime.rememberCoroutineScope()
    val versions = rememberTitleVersions(api, item.itemType, item.itemId.toIntOrNull() ?: 0)
    // Up from the top row puts the panel away (nothing above it to move to)
    var topHasFocus by remember { mutableStateOf(false) }
    var notes by remember(item.itemType, item.itemId) { mutableStateOf<List<net.ssync.player.PlayerNote>?>(null) }
    var markSaved by remember(item.itemType, item.itemId) { mutableStateOf<String?>(null) }
    val shown by animateFloatAsState(if (data != null || failed) 1f else 0.6f, tween(220), label = "morePanel")

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp && topHasFocus) {
                    onClose()
                    true
                } else {
                    false
                }
            }
            .background(
                Brush.verticalGradient(
                    0.0f to Color.Transparent,
                    0.30f to Color.Black.copy(alpha = 0.70f),
                    0.45f to Color.Black.copy(alpha = 0.93f),
                    1.0f to Color.Black.copy(alpha = 0.97f),
                ),
            ),
    ) {
        val density = LocalDensity.current
        val rowSpec = remember(density) {
            val lead = with(density) { 78.dp.toPx() }
            object : BringIntoViewSpec {
                override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                    val right = containerSize - with(density) { 32.dp.toPx() }
                    return when {
                        offset < lead -> offset - lead
                        offset + size > right -> offset + size - right
                        else -> 0f
                    }
                }
            }
        }
        val columnSpec = remember(density) {
            val lead = with(density) { 44.dp.toPx() }
            object : BringIntoViewSpec {
                override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - lead
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides columnSpec) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.66f)
                .align(Alignment.BottomStart)
                .graphicsLayer { alpha = shown }
                // leaving the panel upward puts it away (the player's buttons are behind it)
                .focusProperties {
                    exit = { dir -> if (dir == FocusDirection.Up) { onClose(); FocusRequester.Cancel } else FocusRequester.Default }
                }
                .focusGroup(),
            contentPadding = PaddingValues(bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            val d = data
            if (d == null) {
                item(key = "state") {
                    Text(
                        if (failed) "Nothing more to show for this one." else "Loading…",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 15.sp,
                        modifier = Modifier.padding(start = 78.dp),
                    )
                }
            } else {
                val season = d.season
                if (season != null && season.episodes.isNotEmpty() && d.showId != null) {
                    item(key = "episodes") {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(start = 78.dp).onFocusChanged { topHasFocus = it.hasFocus },
                        ) {
                            Text(
                                "${d.showTitle ?: ""} · ${season.title ?: "Season ${season.seasonNumber}"}",
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            MorePanelEpisodes(
                                season = season,
                                currentId = d.currentEpisodeId,
                                api = api,
                                firstFocus = firstFocus,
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
                    }
                }
                if (versions.size > 1) {
                    item(key = "versions") {
                        // the one playing: the file picked, else the best (what play takes)
                        val playingFile = item.part?.toIntOrNull() ?: versions.firstOrNull { it.itemId.toString() == item.itemId }?.fileId
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Versions", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 78.dp))
                            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowSpec) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(start = 78.dp, end = 40.dp)) {
                                    itemsIndexed(versions, key = { _, v -> v.fileId }) { _, v ->
                                        val playing = v.fileId == playingFile
                                        MorePanelNote(
                                            head = versionHeadline(v) + if (playing) "  (playing)" else "",
                                            body = versionDetail(v),
                                            accent = playing,
                                            onClick = {
                                                if (!playing) {
                                                    onPlay(
                                                        item.copy(
                                                            itemId = v.itemId.toString(),
                                                            part = v.fileId.toString(),
                                                            streamUrl = api.streamUrl(item.itemType, v.itemId.toString(), v.fileId.toString()),
                                                            resumePositionMs = positionMs(),
                                                        ),
                                                    )
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "about") {
                    // the top row when there's no season above it
                    Box(
                        Modifier
                            .padding(start = 68.dp)
                            .then(if (season == null || season.episodes.isEmpty()) Modifier.onFocusChanged { topHasFocus = it.hasFocus } else Modifier),
                    ) {
                        MorePanelAbout(d, focus = if (season == null) firstFocus else null)
                    }
                }
                if (chapters.isNotEmpty()) {
                    item(key = "chapters") {
                        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowSpec) {
                            MorePanelChapters(chapters, positionMs()) { ms ->
                                onSeek(ms)
                                onClose()
                            }
                        }
                    }
                }
                val allNotes = notes ?: d.notes
                // marks: moments in this video. the first card saves one where it is now
                item(key = "marks") {
                    val marks = allNotes.filter { it.at != null }
                    // a guest sees others' shared marks and adds none
                    val guest = LocalIsGuest.current
                    if (!guest || marks.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Marks", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 78.dp))
                        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowSpec) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(start = 78.dp, end = 40.dp)) {
                                if (!guest) item(key = "add-mark") {
                                    val now = remember(markSaved) { positionMs() }
                                    MorePanelNote(
                                        head = markSaved ?: "Add a mark at ${clockText(now / 1000.0)}",
                                        body = if (markSaved != null) "Only you see it unless you share it" else "Saves this moment, just for you",
                                        accent = true,
                                        onClick = {
                                            val at = positionMs() / 1000.0
                                            panelScope.launch {
                                                if (api.addMark(item.itemType, item.itemId, at) is MusicApiResult.Success) {
                                                    markSaved = "Marked ${clockText(at)}"
                                                    (api.fetchNotes(item.itemType, item.itemId) as? MusicApiResult.Success)?.let { notes = it.data }
                                                }
                                            }
                                        },
                                    )
                                }
                                itemsIndexed(marks, key = { _, n -> n.id }) { _, n ->
                                    MorePanelNote(
                                        head = clockText(n.at ?: 0.0) + (n.profile?.name?.let { "  ·  $it" } ?: ""),
                                        body = n.body.ifBlank { "Jump to this moment" },
                                        onClick = {
                                            onSeek(((n.at ?: 0.0) * 1000).toLong())
                                            onClose()
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                val comments = allNotes.filter { it.at == null }
                if (comments.isNotEmpty()) {
                    item(key = "comments") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Comments", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 78.dp))
                            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowSpec) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(start = 78.dp, end = 40.dp)) {
                                    itemsIndexed(comments.take(30), key = { _, n -> n.id }) { _, n ->
                                        MorePanelNote(head = n.profile?.name ?: "Someone", body = n.body)
                                    }
                                }
                            }
                        }
                    }
                }
                if (d.cast.isNotEmpty()) {
                    item(key = "cast") {
                        TvDetailCastShelf(
                            title = "Cast",
                            cast = d.cast.take(18),
                            api = api,
                            rowBringIntoView = rowSpec,
                            onPersonClick = { p -> p.tmdbId?.let { onOpen(PlayerDestination.PersonDetail(it, p.name)) } },
                        )
                    }
                }
                item(key = "related") {
                    MorePanelRelated(d, api, rowSpec, onOpen)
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
private fun MorePanelAbout(d: MorePanelData, focus: FocusRequester?) {
    var focused by remember { mutableStateOf(false) }
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth(0.62f)
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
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

@Composable
private fun MorePanelEpisodes(
    season: DetailSeason,
    currentId: Int?,
    api: PlayerApiClient,
    firstFocus: FocusRequester,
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
                        .onFocusChanged { focused = it.isFocused || it.hasFocus }
                        // no grey box behind the title, the ring shows focus
                        .clickable(interactionSource = null, indication = null) { onPick(ep) },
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

/** a comment or a mark, as a card */
@Composable
private fun MorePanelNote(head: String, body: String, accent: Boolean = false, onClick: () -> Unit = {}) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .width(280.dp)
            .height(78.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    accent && !focused -> SoulSyncColors.Accent.copy(alpha = 0.22f)
                    focused -> Color.White.copy(alpha = 0.16f)
                    else -> Color.White.copy(alpha = 0.07f)
                },
            )
            .border(if (focused) 2.dp else 0.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(head, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(body, color = Color.White.copy(alpha = 0.82f), fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** what the title's page has around it: more with its people, its franchise, more like it */
@Composable
private fun MorePanelRelated(
    d: MorePanelData,
    api: PlayerApiClient,
    rowSpec: BringIntoViewSpec,
    onOpen: (PlayerDestination) -> Unit,
) {
    val leads = remember(d.crew) { d.crew.filter { it.job == "Director" || it.job == "Creator" } }
    val rails = rememberRelatedDiscoveryRails(
        kind = d.kind,
        selfId = d.selfId,
        cast = d.cast,
        leadCrew = leads,
        studioOrNetwork = d.studio,
        franchiseCollection = d.extras?.collection,
        api = api,
    )
    val owned = rails.mapNotNull { r ->
        val mine = r.items.filter { it.libraryId != null }
        if (mine.size >= 2) r.copy(items = mine) else null
    }
    val similar = remember(d.extras) {
        (d.extras?.recommendations.orEmpty() + d.extras?.similar.orEmpty()).distinctBy { it.tmdbId }.take(18)
    }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        owned.forEach { rail ->
            TvDetailOwnedDiscoveryShelf(
                rail = rail,
                rowBringIntoView = rowSpec,
                onOpenItem = { item ->
                    val libId = item.libraryId ?: return@TvDetailOwnedDiscoveryShelf
                    onOpen(if (item.kind == "movie") PlayerDestination.MovieDetail(libId) else PlayerDestination.ShowDetail(libId))
                },
            )
        }
        if (similar.isNotEmpty()) {
            TvDetailExtraTitlesShelf(
                title = "More Like This",
                subtitle = "Recommended & similar",
                items = similar,
                kind = d.kind,
                api = api,
                rowBringIntoView = rowSpec,
                onOpenOwned = { id -> onOpen(if (d.kind == "show") PlayerDestination.ShowDetail(id) else PlayerDestination.MovieDetail(id)) },
                onRequestUnowned = { x -> onOpen(extraTitleDestination(x)) },
            )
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
                kind = "movie",
                selfId = id,
                crew = m.crew,
                studio = m.studio,
                extras = (api.fetchTitleExtras("movie", id) as? MusicApiResult.Success)?.data,
                notes = (api.fetchNotes("movie", id.toString()) as? MusicApiResult.Success)?.data.orEmpty(),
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
                kind = "show",
                selfId = showId,
                crew = show.crew,
                studio = show.network,
                extras = (api.fetchTitleExtras("show", showId) as? MusicApiResult.Success)?.data,
                notes = (api.fetchNotes("episode", id.toString()) as? MusicApiResult.Success)?.data.orEmpty(),
            )
        }
        else -> null
    }
}

/** 1:02:03 or 12:34 */
private fun clockText(seconds: Double): String {
    val t = seconds.toLong().coerceAtLeast(0)
    val h = t / 3600
    val m = (t % 3600) / 60
    val sec = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** the player's deck behind this panel: a focus group nothing can move into
 *  while [closed] (the focus already in it stays). hidden, it was still there,
 *  and Down in the panel jumped onto a button nobody could see */
internal fun Modifier.closedWhile(closed: Boolean): Modifier =
    focusProperties { enter = { if (closed) FocusRequester.Cancel else FocusRequester.Default } }
        .focusGroup()
