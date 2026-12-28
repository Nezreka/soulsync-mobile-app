package net.ssync.app.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import kotlinx.coroutines.delay
import net.ssync.pairing.theme.SoulSyncColors

/** the sidebar rail's width plus a gutter: where every tv page's words start */
private val TV_PAGE_START = 76.dp

/**
 * a tv page built the way Home is: a stage at the top that follows the card
 * focus rests on (its picture, title and the details that matter), and rows
 * of cards under it. OK opens or plays a card, holding OK opens its full menu.
 * one focus stop per card, so the remote never lands on a tiny button.
 */
@Composable
internal fun TvStageBrowse(
    screenKey: String,
    title: String,
    summary: String?,
    shelves: List<TvSpotlightShelf>,
    modifier: Modifier = Modifier,
    /** buttons beside the page title (start a watch party, shuffle, sort...) */
    actions: @Composable RowScope.() -> Unit = {},
    /** shown in place of the stage and rows when there are no cards */
    empty: @Composable () -> Unit = {},
    /** lines under the focused card's details (who is watching, a hint...) */
    stageExtra: @Composable (TvSpotlightCard) -> Unit = {},
) {
    val defaultCard = shelves.firstOrNull()?.items?.firstOrNull()
    var focusedCard by remember(screenKey) { mutableStateOf<TvSpotlightCard?>(null) }
    val settle = rememberSettledFocus<TvSpotlightCard> { focusedCard = it }
    // a refresh replaces the cards: keep the stage on the same one by key
    val activeCard = focusedCard?.let { f -> shelves.firstNotNullOfOrNull { s -> s.items.firstOrNull { it.key == f.key } } }
        ?: defaultCard
    val firstFocus = remember(screenKey) { FocusRequester() }

    Box(modifier = modifier.fillMaxSize().background(SoulSyncColors.Ink)) {
        TvStageBackdrop(activeCard?.backdropUrl ?: activeCard?.posterUrl)
        Column(modifier = Modifier.fillMaxSize()) {
            TvStageHeader(title = title, summary = summary, actions = actions, downTo = if (shelves.isNotEmpty()) firstFocus else null)
            if (shelves.isEmpty() || activeCard == null) {
                Box(Modifier.fillMaxSize().padding(start = TV_PAGE_START, end = 32.dp, top = 24.dp)) { empty() }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.40f)
                        .padding(start = TV_PAGE_START, end = 28.dp, bottom = 8.dp),
                ) {
                    TvStageMeta(activeCard, stageExtra, Modifier.align(Alignment.BottomStart))
                }
                TvStageShelves(
                    screenKey = screenKey,
                    shelves = shelves,
                    firstFocus = firstFocus,
                    onFocused = settle,
                    modifier = Modifier.fillMaxWidth().weight(0.60f),
                )
            }
        }
    }
}

/** the focused card's picture, top right, feathered into the page */
@Composable
private fun TvStageBackdrop(url: String?) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = url,
            transitionSpec = { fadeIn(tween(380, easing = FastOutSlowInEasing)).togetherWith(fadeOut(tween(260))) },
            label = "tvStageBackdrop",
            modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.72f).fillMaxHeight(0.64f),
        ) { u ->
            if (!u.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(u).size(1280, 720)
                        .precision(Precision.INEXACT).crossfade(false).build(),
                    imageLoader = LocalSoulSyncImageLoader.current,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(0.5f to Color.Transparent, 1f to SoulSyncColors.Ink),
                    ),
                )
            }
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0.0f to SoulSyncColors.Ink,
                    0.28f to SoulSyncColors.Ink,
                    0.34f to SoulSyncColors.Ink.copy(alpha = 0.95f),
                    0.56f to SoulSyncColors.Ink.copy(alpha = 0.5f),
                    0.8f to Color.Transparent,
                ),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.0f to Color.Black.copy(alpha = 0.2f),
                    0.34f to Color.Transparent,
                    0.56f to SoulSyncColors.Ink.copy(alpha = 0.86f),
                    0.7f to SoulSyncColors.Ink,
                ),
            ),
        )
    }
}

@Composable
private fun TvStageHeader(title: String, summary: String?, actions: @Composable RowScope.() -> Unit, downTo: FocusRequester?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // "Start a watch party" lay behind the small player, and still took the remote
            .padding(start = TV_PAGE_START, end = if (TvMiniPlayerState.shown) TvMiniReserve else 28.dp, top = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp)
            if (!summary.isNullOrBlank()) {
                Text(summary, color = Color.White.copy(alpha = 0.62f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.onPreviewKeyEvent { e ->
                if (downTo != null && e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown) {
                    runCatching { downTo.requestFocus() }.isSuccess
                } else {
                    false
                }
            },
        ) { actions() }
    }
}

/** title, who or what it is, the facts, two lines about it, and the page's extras */
@Composable
private fun TvStageMeta(card: TvSpotlightCard, extra: @Composable (TvSpotlightCard) -> Unit, modifier: Modifier) {
    AnimatedContent(
        targetState = card,
        contentKey = { it.key },
        transitionSpec = { fadeIn(tween(220)).togetherWith(fadeOut(tween(140))) },
        label = "tvStageMeta",
        modifier = modifier.fillMaxWidth(0.58f),
    ) { c ->
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                c.title, color = Color.White, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.6).sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (!c.subtitle.isNullOrBlank()) {
                Text(c.subtitle, color = Color.White.copy(alpha = 0.92f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (c.metaChips.isNotEmpty()) {
                Text(
                    c.metaChips.joinToString("  ·  "), color = Color.White.copy(alpha = 0.78f), fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (!c.overview.isNullOrBlank()) {
                Text(c.overview, color = Color.White.copy(alpha = 0.82f), fontSize = 13.5.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            extra(c)
            if (c.onLongClick != null) {
                Text("Hold OK for more", color = Color.White.copy(alpha = 0.45f), fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

/** the rows of cards; focus comes back to the card you left from */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvStageShelves(
    screenKey: String,
    shelves: List<TvSpotlightShelf>,
    firstFocus: FocusRequester,
    onFocused: (TvSpotlightCard) -> Unit,
    modifier: Modifier,
) {
    val saved = remember(screenKey) { TvFocusMemory.get(screenKey) }
    val startShelf = saved?.shelfIdx?.takeIf { it in shelves.indices } ?: 0
    val startCard = saved?.cardIdx?.takeIf { saved.shelfIdx == startShelf && it in shelves[startShelf].items.indices } ?: 0
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = startShelf)
    var rowsHaveFocus by remember(screenKey) { mutableStateOf(false) }
    var lastFocusedKey by remember(screenKey) { mutableStateOf<String?>(null) }
    // a refresh can drop the card focus is on (a session ended): focus would
    // fall to the header, so put it back on the rows
    val allKeys = shelves.flatMap { sh -> sh.items.map { it.key } }
    LaunchedEffect(allKeys) {
        val gone = lastFocusedKey?.let { it !in allKeys } ?: false
        if (!gone) return@LaunchedEffect
        repeat(10) {
            delay(80L)
            if (rowsHaveFocus) return@LaunchedEffect
            runCatching { firstFocus.requestFocus() }
        }
    }
    LaunchedEffect(screenKey) {
        // up to ~1.5 s: stop as soon as a card holds focus
        repeat(15) {
            delay(100L)
            if (rowsHaveFocus) return@LaunchedEffect
            runCatching { firstFocus.requestFocus() }
        }
    }
    val density = LocalDensity.current
    val shelfSpec = remember(density) { tvKeepClearSpec(with(density) { 40.dp.toPx() }) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides shelfSpec) {
        LazyColumn(
            state = listState,
            modifier = modifier.onFocusChanged { rowsHaveFocus = it.hasFocus },
            contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            itemsIndexed(shelves, key = { _, s -> s.id }) { shelfIdx, shelf ->
                TvStageShelf(
                    screenKey = screenKey,
                    shelfIdx = shelfIdx,
                    shelf = shelf,
                    startCard = if (shelfIdx == startShelf) startCard else 0,
                    focusFirst = if (shelfIdx == startShelf) firstFocus else null,
                    onFocused = { card ->
                        lastFocusedKey = card.key
                        onFocused(card)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvStageShelf(
    screenKey: String,
    shelfIdx: Int,
    shelf: TvSpotlightShelf,
    startCard: Int,
    focusFirst: FocusRequester?,
    onFocused: (TvSpotlightCard) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = TV_PAGE_START, end = 24.dp),
        ) {
            Text(shelf.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text("${shelf.items.size}", color = Color.White.copy(alpha = 0.4f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            if (!shelf.subtitle.isNullOrBlank()) {
                Text("· ${shelf.subtitle}", color = Color.White.copy(alpha = 0.52f), fontSize = 12.5.sp)
            }
        }
        val rowState = rememberLazyListState(initialFirstVisibleItemIndex = startCard)
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(start = TV_PAGE_START + 2.dp, end = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(shelf.items, key = { _, c -> c.key }) { cardIdx, card ->
                TvCinemaPosterTile(
                    card = card,
                    style = shelf.cardStyle,
                    modifier = Modifier
                        .tvReturnTarget(screenKey, shelfIdx, card.key)
                        .then(if (focusFirst != null && cardIdx == startCard) Modifier.focusRequester(focusFirst) else Modifier)
                        .then(if (cardIdx == shelf.items.lastIndex) Modifier.focusProperties { right = FocusRequester.Cancel } else Modifier),
                    onFocused = {
                        TvFocusMemory.save(screenKey, shelfIdx, cardIdx, card.key)
                        onFocused(card)
                    },
                )
            }
        }
    }
}

/** scrolls a focused row to sit [clearancePx] under the stage, and no further */
@OptIn(ExperimentalFoundationApi::class)
internal fun tvKeepClearSpec(clearancePx: Float): BringIntoViewSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (containerSize <= 0f) return 0f
        return if (kotlin.math.abs(offset - clearancePx) < 8f) 0f else offset - clearancePx
    }
}

/** a tv page's empty state: one line of what goes here, and the way to start */
@Composable
internal fun TvStageEmpty(headline: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth(0.6f).padding(top = 40.dp)) {
        Text(headline, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
        Text(body, color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp, lineHeight = 21.sp)
        Spacer(Modifier.padding(top = 4.dp))
    }
}
