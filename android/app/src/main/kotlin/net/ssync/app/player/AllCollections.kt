package net.ssync.app.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.StudioCollection
import net.ssync.player.VideoCatalog

private const val FOCUS_KEY = "all-collections"

/** the last card on the tv home's collections row: opens every one */
internal fun allCollectionsCard(onNavigate: (PlayerDestination) -> Unit) = TvSpotlightCard(
    key = "col-all",
    title = "All collections",
    subtitle = "Every collection, by kind",
    posterUrl = null,
    backdropUrl = null,
    fallbackIcon = Icons.Default.GridView,
    onClick = { onNavigate(PlayerDestination.AllCollections) },
)

/** home's see all: every collection this profile can see, in sections by kind */
@Composable
fun AllCollectionsScreen(
    api: PlayerApiClient,
    onNavigate: (PlayerDestination) -> Unit,
    onDeviceRevoked: () -> Unit,
) {
    val warm = HomeWarmCache.baseUrl == api.baseUrl && HomeWarmCache.studioCollections.isNotEmpty()
    var cols by remember(api.baseUrl) { mutableStateOf(if (warm) HomeWarmCache.studioCollections else emptyList()) }
    var catalog by remember(api.baseUrl) { mutableStateOf(if (warm) HomeWarmCache.catalog else VideoCatalog()) }
    var loading by remember(api.baseUrl) { mutableStateOf(!warm) }

    LaunchedEffect(api) {
        // fresh enough: don't swap the cards under the focus a moment after it lands
        if (HomeWarmCache.isCatalogFresh(api.baseUrl) && warm) return@LaunchedEffect
        coroutineScope {
            val catDef = async { api.fetchVideoCatalog() }
            val colDef = async { api.fetchCollections() }
            when (val res = catDef.await()) {
                is MusicApiResult.Success -> {
                    catalog = res.data
                    HomeWarmCache.baseUrl = api.baseUrl
                    HomeWarmCache.catalog = res.data
                    HomeWarmCache.catalogFetchedAtMs = System.currentTimeMillis()
                }
                MusicApiResult.DeviceRevoked -> onDeviceRevoked()
                is MusicApiResult.Error -> Unit
            }
            (colDef.await() as? MusicApiResult.Success)?.let {
                cols = it.data
                HomeWarmCache.studioCollections = it.data
            }
        }
        loading = false
    }

    val sections = remember(cols, catalog) {
        val movieIds = catalog.movies.mapTo(HashSet()) { it.id }
        val showIds = catalog.shows.mapTo(HashSet()) { it.id }
        CollectionShelves.sections(CollectionShelves.visible(cols, movieIds, showIds))
    }
    when {
        sections.isEmpty() && loading -> LoadingBox()
        sections.isEmpty() -> EmptyBox("Collections you build in SoulSync's Collection Studio show up here.")
        else -> CollectionSectionsList(sections, api, onNavigate)
    }
}

@Composable
private fun CollectionSectionsList(
    sections: List<CollectionSection>,
    api: PlayerApiClient,
    onNavigate: (PlayerDestination) -> Unit,
) {
    val isTv = LocalIsTv.current
    // back from a collection: the card you opened, not the top of the page
    val saved = remember { TvFocusMemory.get(FOCUS_KEY) }
    val targetSection = saved?.shelfIdx?.takeIf { it in sections.indices } ?: 0
    val targetCard = saved?.takeIf { it.shelfIdx == targetSection }?.cardIdx
        ?.takeIf { it in sections[targetSection].items.indices } ?: 0
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (isTv) {
            delay(90L)
            runCatching { firstFocus.requestFocus() }
        }
    }
    val total = remember(sections) { sections.sumOf { it.items.size } }
    // header is item 0, so section n is item n + 1
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = if (targetSection > 0) targetSection + 1 else 0)
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = 36.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "head") { CollectionsPageHead(total) }
        itemsIndexed(sections, key = { _, s -> s.id }) { sIdx, section ->
            CollectionSectionRail(
                section = section,
                sectionIdx = sIdx,
                focusCardIdx = if (sIdx == targetSection) targetCard else -1,
                focusRequester = firstFocus,
                api = api,
                onNavigate = onNavigate,
            )
        }
    }
}

@Composable
private fun CollectionsPageHead(total: Int) {
    val isTv = LocalIsTv.current
    Column(modifier = Modifier.padding(start = if (isTv) 24.dp else 18.dp, end = 18.dp, top = 12.dp, bottom = 6.dp)) {
        Text(
            text = "COLLECTION STUDIO",
            color = SoulSyncColors.AccentLight,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.4.sp,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Collections",
            color = SoulSyncColors.TextPrimary,
            fontSize = if (isTv) 28.sp else 26.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.4).sp,
        )
        Text(
            text = "$total ${if (total == 1) "collection" else "collections"}",
            color = SoulSyncColors.TextSecondary,
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun CollectionSectionHead(title: String, count: Int) {
    val isTv = LocalIsTv.current
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (isTv) 24.dp else 18.dp, vertical = 6.dp),
    ) {
        Text(
            text = title,
            color = SoulSyncColors.TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = if (isTv) 17.sp else 18.sp,
            letterSpacing = (-0.2).sp,
        )
        Text(
            text = count.toString(),
            color = SoulSyncColors.TextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun CollectionSectionRail(
    section: CollectionSection,
    sectionIdx: Int,
    focusCardIdx: Int,
    focusRequester: FocusRequester,
    api: PlayerApiClient,
    onNavigate: (PlayerDestination) -> Unit,
) {
    val isTv = LocalIsTv.current
    val rowState = rememberLazyListState(initialFirstVisibleItemIndex = focusCardIdx.coerceAtLeast(0))
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = if (isTv) 10.dp else 8.dp)) {
        CollectionSectionHead(section.title, section.items.size)
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(
                horizontal = if (isTv) 24.dp else 18.dp,
                vertical = if (isTv) 10.dp else 0.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 12.dp),
        ) {
            itemsIndexed(section.items, key = { _, v -> "col-${v.collection.id}" }) { cIdx, v ->
                CollectionCard(
                    item = v,
                    // the section already says pinned
                    showPinned = section.id != "pinned",
                    api = api,
                    modifier = Modifier
                        .tvReturnTarget(FOCUS_KEY, sectionIdx, "col-${v.collection.id}")
                        .then(if (cIdx == focusCardIdx) Modifier.focusRequester(focusRequester) else Modifier),
                    onFocused = { if (isTv) TvFocusMemory.save(FOCUS_KEY, sectionIdx, cIdx, "col-${v.collection.id}") },
                    onClick = { onNavigate(PlayerDestination.CollectionDetail(v.collection)) },
                )
            }
        }
    }
}

@Composable
private fun CollectionCard(
    item: VisibleCollection,
    showPinned: Boolean,
    api: PlayerApiClient,
    modifier: Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val n = item.members.size
    Box(modifier = modifier.onFocusChanged { if (it.hasFocus) onFocused() }) {
        PosterCard(
            title = item.collection.name,
            subtitle = "$n ${if (n == 1) "title" else "titles"}",
            artworkUrl = collectionArt(item.collection, item.members, api),
            badge = if (showPinned && item.collection.pinned) "Pinned" else null,
            inLibrary = true,
            width = if (isTv) 136.dp else 112.dp,
            onClick = onClick,
        )
    }
}

/** its own poster, else a member's */
private fun collectionArt(c: StudioCollection, members: List<Int>, api: PlayerApiClient): String? {
    val safePoster = c.poster?.takeIf { !it.startsWith("/api/video/collections/") }
    return api.artwork.resolve(safePoster ?: c.memberPosters.firstOrNull())
        ?: api.artwork.forItem(if (c.mediaType == "movie") "movie" else "show", members.first().toString(), preferBackdrop = false)
}
