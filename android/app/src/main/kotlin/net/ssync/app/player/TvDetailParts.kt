@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package net.ssync.app.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.DetailPresentation
import net.ssync.player.TitleReview
import net.ssync.player.TitleVideo

/* the tv movie and show pages (TvCinemaDetailScreens.kt) share these: the
   scores under the title, the file chips, the icon buttons that only name
   themselves when focused, the synopsis that opens in full, and the
   Trailers & Extras and Ratings & Reviews rows. */

internal val TvDetailGutter = 78.dp

/** IMDb 8.7 · 🍅 83% · Metacritic 73 · ★ 8.5: whichever the title has */
@Composable
internal fun TvScoresRow(imdb: Double?, rt: Int?, metacritic: Int?, tmdb: Double?) {
    val scores = remember(imdb, rt, metacritic, tmdb) { DetailPresentation.scores(imdb, rt, metacritic, tmdb) }
    if (scores.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        scores.forEach { s -> TvScoreBadge(s) }
    }
}

@Composable
private fun TvScoreBadge(s: DetailPresentation.Score) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        when (s.source) {
            "IMDb" -> Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0xFFF5C518))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) { Text("IMDb", color = Color.Black, fontSize = 9.5.sp, fontWeight = FontWeight.Black) }
            "Rotten Tomatoes" -> Box(
                modifier = Modifier
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(if (s.good) Color(0xFFFA320A) else Color(0xFF7BC043)),
            )
            "Metacritic" -> Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(
                        when {
                            s.value.toIntOrNull()?.let { it >= 61 } == true -> Color(0xFF66CC33)
                            s.value.toIntOrNull()?.let { it >= 40 } == true -> Color(0xFFFFCC33)
                            else -> Color(0xFFFF0000)
                        },
                    )
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) { Text("MC", color = Color.Black, fontSize = 9.5.sp, fontWeight = FontWeight.Black) }
            else -> Icon(Icons.Default.Star, contentDescription = null, tint = Color(0xFFFBBF24), modifier = Modifier.size(14.dp))
        }
        Text(
            text = s.value,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** the file's chips: picture, sound, subtitles (and "2 versions") */
@Composable
internal fun TvMediaChips(chips: List<String>, modifier: Modifier = Modifier) {
    if (chips.isEmpty()) return
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        chips.forEachIndexed { i, label ->
            val icon = when {
                label.endsWith("subtitles") -> Icons.Outlined.ClosedCaption
                i == 1 || label.contains("AAC") || label.contains("Stereo") || label.contains(".1") -> Icons.AutoMirrored.Outlined.VolumeUp
                label.endsWith("versions") -> null
                else -> Icons.Outlined.Videocam
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.42f))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                if (icon != null) Icon(icon, contentDescription = null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(13.dp))
                Text(label, color = Color.White.copy(alpha = 0.9f), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

/**
 * the hero's buttons: a round icon that names itself while focused (the play
 * button keeps its name). one press per button and a short row, where the
 * old labelled pills made a long one.
 */
@Composable
internal fun TvHeroButton(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    active: Boolean = false,
    alwaysLabelled: Boolean = primary,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val bg by animateColorAsState(
        targetValue = when {
            // only the focused button is white: a white play at rest read as focused
            focused -> Color.White
            primary -> SoulSyncColors.Accent
            active -> SoulSyncColors.Accent.copy(alpha = 0.32f)
            else -> Color.White.copy(alpha = 0.12f)
        },
        animationSpec = tween(140),
        label = "heroBtnBg",
    )
    val fg = when {
        focused -> SoulSyncColors.Ink
        primary -> Color.White
        active -> SoulSyncColors.AccentLight
        else -> Color.White
    }
    val scale by animateFloatAsState(if (focused) TV_FOCUS_SCALE else 1f, tween(150, easing = FastOutSlowInEasing), label = "heroBtnScale")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .height(34.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(bg)
            .border(
                if (focused) TV_FOCUS_RING else 1.dp,
                when {
                    focused -> SoulSyncColors.AccentLight
                    primary -> SoulSyncColors.AccentLight.copy(alpha = 0.55f)
                    else -> Color.Transparent
                },
                CircleShape,
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 8.5.dp),
    ) {
        Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(17.dp))
        AnimatedVisibility(
            visible = alwaysLabelled || focused,
            enter = fadeIn(tween(120)) + expandHorizontally(tween(160)),
            exit = fadeOut(tween(90)) + shrinkHorizontally(tween(140)),
        ) {
            Text(
                text = label,
                color = fg,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.padding(start = 5.dp, end = 3.dp),
            )
        }
    }
}

/** the synopsis: three lines, focusable; select opens the whole thing */
@Composable
internal fun TvFocusableSynopsis(
    text: String,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    /** down goes to play: straight down from the text's middle landed on More */
    downTo: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            // the room the light needs round it, or the words stand further in than all the rest
            .offset(x = (-6).dp)
            .focusProperties { if (downTo != null) down = downTo }
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) Color.White.copy(alpha = 0.12f) else Color.Transparent)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onOpen,
            )
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.88f),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** a side panel with a title and long text: the full synopsis, a whole review */
@Composable
internal fun TvTextPanel(title: String, subtitle: String?, body: String, onDismiss: () -> Unit) {
    AdaptiveTvSheet(onDismissRequest = onDismiss, containerColor = SoulSyncColors.Panel2, panelWidth = 520.dp) {
        val focus = remember { FocusRequester() }
        val scroll = rememberScrollState()
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                // the panel holds focus and the remote's up/down scroll a long review
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.DirectionDown -> { scope.launch { scroll.animateScrollBy(220f) }; true }
                        Key.DirectionUp -> { scope.launch { scroll.animateScrollBy(-220f) }; true }
                        else -> false
                    }
                }
                .focusable()
                .verticalScroll(scroll)
                .padding(horizontal = 22.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
            }
            Spacer(Modifier.height(4.dp))
            Text(body, color = Color.White.copy(alpha = 0.9f), fontSize = 15.sp, lineHeight = 23.sp)
        }
    }
}

/** a section's title, at the page's left edge */
@Composable
internal fun TvSectionTitle(title: String, note: String? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(start = TvDetailGutter),
    ) {
        Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (!note.isNullOrBlank()) Text("· $note", color = Color.White.copy(alpha = 0.52f), fontSize = 12.sp)
    }
}

private fun videoTypeLabel(type: String?): String = when (type) {
    "Behind the Scenes" -> "Behind the scenes"
    null, "" -> "Video"
    else -> type
}

/** every trailer, teaser, clip and featurette tmdb lists; select plays it */
@Composable
internal fun TvExtrasShelf(
    videos: List<TitleVideo>,
    rowBringIntoView: BringIntoViewSpec,
    onPlay: (TitleVideo) -> Unit,
) {
    if (videos.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TvSectionTitle("Trailers & Extras")
        CompositionLocalProvider(LocalBringIntoViewSpec provides rowBringIntoView) {
            LazyRow(
                contentPadding = PaddingValues(start = TvDetailGutter, end = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(videos, key = { _, v -> v.key }) { _, v ->
                    var focused by remember { mutableStateOf(false) }
                    val scale by animateFloatAsState(if (focused) 1.05f else 1f, tween(160), label = "extraScale")
                    val shape = RoundedCornerShape(11.dp)
                    Column(
                        modifier = Modifier
                            .width(232.dp)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                            .onFocusChanged { focused = it.isFocused || it.hasFocus }
                            .clickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null,
                            ) { onPlay(v) },
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .clip(shape)
                                .background(SoulSyncColors.Panel2)
                                .border(if (focused) 2.5.dp else 1.dp, if (focused) Color.White else Color.White.copy(alpha = 0.10f), shape),
                        ) {
                            SoulSyncArtwork(
                                url = "https://i.ytimg.com/vi/${v.key}/hqdefault.jpg",
                                contentDescription = v.name,
                                fallbackIcon = Icons.Default.Theaters,
                                maxPx = 480,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (focused) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.6f)),
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp)) }
                            }
                        }
                        Text(
                            text = v.name?.takeIf { it.isNotBlank() } ?: videoTypeLabel(v.type),
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(videoTypeLabel(v.type), color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** the reviews tmdb has: author, date, score, the start of the text; select reads it all */
@Composable
internal fun TvReviewsShelf(
    reviews: List<TitleReview>,
    rowBringIntoView: BringIntoViewSpec,
    onOpen: (TitleReview) -> Unit,
) {
    if (reviews.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TvSectionTitle("Ratings & Reviews")
        CompositionLocalProvider(LocalBringIntoViewSpec provides rowBringIntoView) {
            LazyRow(
                contentPadding = PaddingValues(start = TvDetailGutter, end = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(reviews, key = { i, r -> "$i-${r.author}" }) { _, r ->
                    var focused by remember { mutableStateOf(false) }
                    val shape = RoundedCornerShape(12.dp)
                    Column(
                        modifier = Modifier
                            .width(300.dp)
                            .height(150.dp)
                            .clip(shape)
                            .background(Color.Black.copy(alpha = if (focused) 0.55f else 0.34f))
                            .border(if (focused) 2.5.dp else 1.dp, if (focused) Color.White else Color.White.copy(alpha = 0.10f), shape)
                            .onFocusChanged { focused = it.isFocused || it.hasFocus }
                            .clickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null,
                            ) { onOpen(r) }
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(SoulSyncColors.Accent.copy(alpha = 0.4f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (r.avatar != null) {
                                    SoulSyncArtwork(url = r.avatar, contentDescription = r.author, fallbackIcon = Icons.Default.Person, maxPx = 90, modifier = Modifier.fillMaxSize())
                                } else {
                                    Text(r.author.take(1).uppercase(), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(r.author, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                DetailPresentation.prettyDate(r.created)?.let {
                                    Text(it, color = Color.White.copy(alpha = 0.55f), fontSize = 10.5.sp)
                                }
                            }
                            DetailPresentation.reviewStars(r.rating)?.let { stars ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xFFFBBF24).copy(alpha = 0.16f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Icon(Icons.Default.Star, contentDescription = null, tint = Color(0xFFFBBF24), modifier = Modifier.size(12.dp))
                                    Text(stars, color = Color(0xFFFBBF24), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                        Text(
                            text = r.content.replace(Regex("\\s+"), " ").trim(),
                            color = Color.White.copy(alpha = 0.82f),
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** plays any youtube video by key, the trailer button's way (in-app player, else youtube) */
@Composable
internal fun rememberVideoKeyLauncher(): (String, String?) -> Unit {
    val context = LocalContext.current
    val isTv = LocalIsTv.current
    val inAppPlayer = LocalTrailerPlayer.current
    return remember(context, isTv, inAppPlayer) {
        { key, title ->
            if (inAppPlayer != null) inAppPlayer(key, title) else openTrailer(context, key, isTv)
        }
    }
}

/** the hero's backdrop fades as the page scrolls past it, so the rows below sit on a calm tint */
@Composable
internal fun rememberBackdropAlpha(listState: androidx.compose.foundation.lazy.LazyListState): Float {
    val scrolled by remember(listState) {
        androidx.compose.runtime.derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 140
        }
    }
    val a by animateFloatAsState(if (scrolled) 0.22f else 1f, tween(420, easing = FastOutSlowInEasing), label = "backdropAlpha")
    return a
}

/** the detail pages scroll by section themselves (see [tvSnapOnFocus]); the list does none of its own */
internal val TvNoAutoScroll: BringIntoViewSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

internal enum class TvSnap {
    /** the page's top: the hero */
    PAGE_TOP,

    /** the section's title at the top of the screen */
    SECTION_TOP,

    /** the section's bottom at the screen's bottom, so what is above it stays in view (the episodes under the hero) */
    SECTION_BOTTOM,
}

/**
 * one press, one section: when focus enters this item the page moves so the
 * whole section sits on screen, title first, Plex's way. a row half under the
 * screen's edge was what made the page feel slow, not the frames (measured:
 * 0.6% janky against Plex's 4.5%).
 */
@Composable
internal fun Modifier.tvSnapOnFocus(
    listState: androidx.compose.foundation.lazy.LazyListState,
    index: Int,
    snap: TvSnap = TvSnap.SECTION_TOP,
): Modifier {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val bottomPad = with(LocalDensity.current) { 18.dp.toPx() }
    return this.onFocusChanged { st ->
        if (!st.hasFocus) return@onFocusChanged
        scope.launch {
            when (snap) {
                TvSnap.PAGE_TOP -> if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
                    listState.animateScrollToItem(0)
                }
                TvSnap.SECTION_TOP -> listState.animateScrollToItem(index)
                TvSnap.SECTION_BOTTOM -> {
                    val info = listState.layoutInfo
                    val item = info.visibleItemsInfo.firstOrNull { it.index == index }
                    if (item == null) {
                        listState.animateScrollToItem(index)
                    } else {
                        val end = info.viewportEndOffset - bottomPad
                        var delta = (item.offset + item.size) - end
                        // never past the item's own top
                        if (item.offset - delta < 0) delta = item.offset.toFloat()
                        if (kotlin.math.abs(delta) > 1f) listState.animateScrollBy(delta)
                    }
                }
            }
        }
    }
}

/** left from a page's first button into the sidebar (the shell sets it, a tv only) */
internal object TvSidebarDoor {
    var open: (() -> Unit)? = null
}

/**
 * the page opens on play. a single request at 80ms lost: focus was taken back
 * by whatever restores it after the page lands (it fell on the synopsis).
 * keep asking for the first ~1.2s while play doesn't hold it, and stop for
 * good the moment a key is pressed, so it never pulls focus back from you.
 */
@Composable
internal fun FocusOnOpen(
    key: Any,
    target: FocusRequester,
    holds: () -> Boolean,
    userActed: () -> Boolean,
    /** the video player is up over this page */
    playerOpen: Boolean = false,
) {
    val cards = LocalCardReturn.current
    LaunchedEffect(key) {
        // Back came here: the card you left goes first, the page's own start only when that one is gone
        if (cards?.back != null && cards.focus !== target) repeat(16) {
            kotlinx.coroutines.delay(75L)
            if (cards.isBack || cards.acted || userActed()) return@LaunchedEffect
        }
        repeat(16) {
            kotlinx.coroutines.delay(75L)
            if (userActed()) return@LaunchedEffect
            if (!holds()) runCatching { target.requestFocus() }
        }
    }
    // a title played straight from a row opens this page under the player, so
    // the asks above ran while the player held focus. when the player closes,
    // focus fell on the first thing it found (the synopsis) and OK opened the
    // overview instead of resuming. it goes back to play.
    var wasOpen by remember(key) { mutableStateOf(playerOpen) }
    LaunchedEffect(key, playerOpen) {
        if (playerOpen) {
            wasOpen = true
            return@LaunchedEffect
        }
        if (!wasOpen) return@LaunchedEffect
        wasOpen = false
        repeat(8) {
            kotlinx.coroutines.delay(75L)
            if (holds()) return@LaunchedEffect
            runCatching { target.requestFocus() }
        }
    }
}
