package net.ssync.app.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.ui.layout.ContentScale
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import net.ssync.app.afterHeldOk
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadCardFocusable
import net.ssync.pairing.ui.dpadFocusable

@Composable
fun SectionHeader(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    /** on a page that already pads its content: no indent of its own, so it lines up */
    flush: Boolean = false,
) {
    val isTv = LocalIsTv.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (flush) 0.dp else if (isTv) 24.dp else 18.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = SoulSyncColors.TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = if (isTv) 17.sp else 18.sp,
            letterSpacing = (-0.2).sp,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            TvAwareTextButton(onClick = onAction, modifier = Modifier.dpadFocusable()) {
                Text(
                    text = actionLabel,
                    color = SoulSyncColors.AccentLight,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
fun MediaRail(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    val isTv = LocalIsTv.current
    if (!isTv) StaysAtItsStart(state)
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = if (isTv) 10.dp else 8.dp)) {
        SectionHeader(title = title, actionLabel = actionLabel, onAction = onAction)
        LazyRow(
            state = state,
            contentPadding = PaddingValues(
                horizontal = if (isTv) 24.dp else 18.dp,
                vertical = if (isTv) 10.dp else 0.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 12.dp),
            content = content,
        )
    }
}

/**
 * As tall as it was on a phone held upright. Held sideways (a handheld is about 430 dp high)
 * it ran off the bottom with Play and Details on it: now they're there, and the row under them.
 */
internal fun heroHeight(isTv: Boolean, screenHeightDp: Int): Dp =
    if (isTv) 272.dp else (screenHeightDp - 112).coerceIn(296, 430).dp

/**
 * Full-bleed cinematic Hero matching SoulSync `/player`'s premier hero banner:
 * bleeds edge-to-edge underneath the floating translucent header with multi-stop
 * ink vignettes, frosted metadata pills, and high-contrast pill CTAs.
 */
@Composable
fun HeroSpotlight(
    title: String,
    subtitle: String,
    backdropUrl: String?,
    eyebrow: String? = null,
    logoUrl: String? = null,
    inWatchlist: Boolean = false,
    onPlay: () -> Unit,
    onDetails: (() -> Unit)? = null,
    onToggleWatchlist: (() -> Unit)? = null,
    backgroundVideo: (@Composable () -> Unit)? = null,
    playButtonModifier: Modifier = Modifier,
    // shown only when the title has a trailer: plays it whole, with sound, in youtube
    onTrailer: (() -> Unit)? = null,
    /** "Resume 42:10" when the title is partway through */
    playLabel: String = "Play",
    /** set when partway through: a quiet Start over beside Resume */
    onStartOver: (() -> Unit)? = null,
) {
    val isTv = LocalIsTv.current
    val chips = subtitle.split("•").map { it.trim() }.filter { it.isNotEmpty() }
    val imageLoader = LocalSoulSyncImageLoader.current
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(heroHeight(isTv, LocalConfiguration.current.screenHeightDp))
            .background(SoulSyncColors.BgPrimary),
    ) {
        SoulSyncArtwork(
            url = backdropUrl,
            contentDescription = title,
            maxPx = 1920,
            modifier = Modifier.fillMaxSize(),
        )
        backgroundVideo?.invoke()
        // Top vignette for transparent header legibility + bottom ink fade into canvas
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to SoulSyncColors.BgPrimary.copy(alpha = 0.86f),
                        0.26f to SoulSyncColors.BgPrimary.copy(alpha = 0.16f),
                        0.52f to SoulSyncColors.BgPrimary.copy(alpha = 0.35f),
                        0.82f to SoulSyncColors.BgPrimary.copy(alpha = 0.92f),
                        1.0f to SoulSyncColors.BgPrimary,
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(
                    start = if (isTv) 24.dp else 18.dp,
                    end = if (isTv) 24.dp else 18.dp,
                    top = if (isTv) 14.dp else 20.dp,
                    bottom = if (isTv) 16.dp else 20.dp,
                ),
        ) {
            if (!eyebrow.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .background(SoulSyncColors.Accent.copy(alpha = 0.18f), RoundedCornerShape(999.dp))
                        .border(1.dp, SoulSyncColors.Accent.copy(alpha = 0.5f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = eyebrow.uppercase(),
                        color = SoulSyncColors.AccentLight,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp,
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
            }

            if (!logoUrl.isNullOrBlank()) {
                SubcomposeAsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(logoUrl)
                        .size(1080)
                        .precision(coil.size.Precision.INEXACT)
                        .crossfade(true)
                        .build(),
                    imageLoader = imageLoader,
                    contentDescription = title,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomStart,
                    modifier = Modifier
                        .fillMaxWidth(0.74f)
                        .height(68.dp),
                    error = {
                        Text(
                            text = title,
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 30.sp,
                            lineHeight = 34.sp,
                            letterSpacing = (-0.5).sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            } else {
                Text(
                    text = title,
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 30.sp,
                    lineHeight = 34.sp,
                    letterSpacing = (-0.5).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (chips.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    chips.take(4).forEach { chip ->
                        Box(
                            modifier = Modifier
                                .background(SoulSyncColors.PanelGlass, RoundedCornerShape(999.dp))
                                .border(1.dp, SoulSyncColors.LineStrong, RoundedCornerShape(999.dp))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = chip,
                                color = SoulSyncColors.TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                var playFocused by remember { mutableStateOf(false) }
                // a tv: white means focused, so play rests in the accent; a phone keeps its look
                val heroTv = LocalIsTv.current
                val playScale by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (playFocused) 1.05f else 1f,
                    animationSpec = androidx.compose.animation.core.tween(180),
                    label = "heroPlayScale",
                )
                val playBg by androidx.compose.animation.animateColorAsState(
                    targetValue = when {
                        heroTv && playFocused -> Color.White
                        heroTv -> SoulSyncColors.Accent
                        playFocused -> SoulSyncColors.Accent
                        else -> Color.White
                    },
                    animationSpec = androidx.compose.animation.core.tween(160),
                    label = "heroPlayBg",
                )
                val playFg by androidx.compose.animation.animateColorAsState(
                    targetValue = when {
                        heroTv && playFocused -> SoulSyncColors.Ink
                        heroTv -> Color.White
                        playFocused -> Color.White
                        else -> Color.Black
                    },
                    animationSpec = androidx.compose.animation.core.tween(160),
                    label = "heroPlayFg",
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = playButtonModifier
                        .height(40.dp)
                        .graphicsLayer {
                            scaleX = playScale
                            scaleY = playScale
                        }
                        .clip(RoundedCornerShape(999.dp))
                        .background(playBg)
                        .onFocusChanged { playFocused = it.isFocused }
                        .clickable(onClick = onPlay)
                        .padding(horizontal = 20.dp),
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = playFg,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(playLabel, color = playFg, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                if (onStartOver != null) {
                    HeroPillButton(label = "Start over", icon = Icons.Default.Replay, onClick = onStartOver)
                }
                if (onTrailer != null) {
                    HeroPillButton(label = "Trailer", icon = Icons.Default.Theaters, onClick = onTrailer)
                }
                if (onDetails != null) {
                    HeroPillButton(label = "Details", icon = Icons.Default.Info, onClick = onDetails)
                }
                // a guest keeps no watchlist
                if (onToggleWatchlist != null && !LocalIsGuest.current) {
                    var watchlistFocused by remember { mutableStateOf(false) }
                    val watchlistScale by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (watchlistFocused) 1.07f else 1f,
                        animationSpec = androidx.compose.animation.core.tween(180),
                        label = "heroWatchlistScale",
                    )
                    val watchlistBg by androidx.compose.animation.animateColorAsState(
                        targetValue = when {
                            watchlistFocused && inWatchlist && !heroTv -> SoulSyncColors.Accent
                            watchlistFocused -> Color.White
                            inWatchlist -> SoulSyncColors.Accent.copy(alpha = 0.22f)
                            else -> SoulSyncColors.PanelGlass
                        },
                        animationSpec = androidx.compose.animation.core.tween(160),
                        label = "heroWatchlistBg",
                    )
                    val watchlistFg by androidx.compose.animation.animateColorAsState(
                        targetValue = when {
                            watchlistFocused && inWatchlist && !heroTv -> Color.White
                            watchlistFocused -> Color.Black
                            inWatchlist -> SoulSyncColors.AccentLight
                            else -> Color.White
                        },
                        animationSpec = androidx.compose.animation.core.tween(160),
                        label = "heroWatchlistFg",
                    )
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .graphicsLayer {
                                scaleX = watchlistScale
                                scaleY = watchlistScale
                            }
                            .clip(CircleShape)
                            .background(watchlistBg)
                            .then(
                                if (watchlistFocused) Modifier
                                else Modifier.border(
                                    1.dp,
                                    if (inWatchlist) SoulSyncColors.AccentLight else SoulSyncColors.LineStrong,
                                    CircleShape,
                                ),
                            )
                            .onFocusChanged { watchlistFocused = it.isFocused }
                            .clickable(onClick = onToggleWatchlist),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (inWatchlist) Icons.Default.BookmarkAdded else Icons.Default.BookmarkAdd,
                            contentDescription = if (inWatchlist) "In Watchlist" else "Add to Watchlist",
                            tint = watchlistFg,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

/** a glass pill beside the hero's Play button (Trailer, Details), d-pad focusable */
@Composable
private fun HeroPillButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = androidx.compose.animation.core.tween(180),
        label = "heroPillScale",
    )
    val bg by androidx.compose.animation.animateColorAsState(
        targetValue = if (focused) Color.White else SoulSyncColors.PanelGlass,
        animationSpec = androidx.compose.animation.core.tween(160),
        label = "heroPillBg",
    )
    val fg by androidx.compose.animation.animateColorAsState(
        targetValue = if (focused) Color.Black else SoulSyncColors.TextPrimary,
        animationSpec = androidx.compose.animation.core.tween(160),
        label = "heroPillFg",
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .height(40.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .then(
                if (focused) Modifier
                else Modifier.border(1.dp, SoulSyncColors.LineStrong, RoundedCornerShape(999.dp)),
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(5.dp))
        Text(label, color = fg, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}

val LocalPlayerSettings = androidx.compose.runtime.staticCompositionLocalOf {
    net.ssync.player.PlayerSettings()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    title: String,
    subtitle: String? = null,
    artworkUrl: String?,
    badge: String? = null,
    progress: Float? = null,
    inLibrary: Boolean? = true,
    width: Dp = 122.dp,
    contextItem: MediaContextItem? = null,
    /** a small label top left, like "4K" when another copy is 4K */
    chip: String? = null,
    /** this profile has watched it: a small check top right (the home rows) */
    watched: Boolean = false,
    /** words over the picture (CardCaption): a youtube video's channel and title */
    captionShow: String? = null,
    captionTitle: String? = null,
    onClick: () -> Unit,
) {
    val showCaption = captionShow != null && captionTitle != null && youtubeTitlesOn()
    val openContext = LocalMediaContextMenu.current
    val haptic = LocalHapticFeedback.current
    var cardFocused by remember { mutableStateOf(false) }
    val tvRim = LocalIsTv.current && cardFocused
    val cardPrefs = LocalPlayerSettings.current
    val effectiveBadge = androidx.compose.runtime.remember(badge, cardPrefs) {
        val raw = badge?.trim().orEmpty()
        when {
            raw.isEmpty() -> null
            raw.matches(CardBadgeRegex.RATING) && !cardPrefs.showMovieRatings -> null
            raw.matches(CardBadgeRegex.EPS) && !cardPrefs.showTvEpisodeCount -> null
            else -> raw
        }
    }
    val effectiveSubtitle = androidx.compose.runtime.remember(subtitle, cardPrefs) {
        val raw = subtitle?.trim().orEmpty()
        when {
            raw.isEmpty() -> null
            !cardPrefs.showTvEpisodeCount && raw.matches(CardBadgeRegex.EPISODES) -> null
            !cardPrefs.showYearOnCards && raw.matches(CardBadgeRegex.YEAR) -> null
            else -> raw
        }
    }

    Column(
        modifier = Modifier
            .width(width)
            // the rim goes round the picture (below), not the title: drawn round
            // the whole card it ran over the first letter of the text
            .dpadFocusable(RoundedCornerShape(10.dp), scaleOnFocus = true, drawRim = false)
            .onFocusChanged { cardFocused = it.isFocused || it.hasFocus }
            .combinedClickable(
                // tv: no default highlight, it filled the whole card grey behind the
                // title (the rim on the picture shows focus). phones keep the ripple
                interactionSource = remember { MutableInteractionSource() },
                indication = if (LocalIsTv.current) null else LocalIndication.current,
                onClick = onClick,
                onLongClick = contextItem?.let { ci ->
                    {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        openContext(ci)
                    }
                },
            ),
    ) {
        Card(
            shape = RoundedCornerShape(10.dp),
            colors = CardDefaults.cardColors(containerColor = SoulSyncColors.PanelSolid),
            border = if (tvRim) BorderStroke(2.dp, Color.White.copy(alpha = 0.92f)) else BorderStroke(1.dp, SoulSyncColors.Line),
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f),
        ) {
            Box(Modifier.fillMaxSize()) {
                SoulSyncArtwork(
                    url = artworkUrl,
                    contentDescription = title,
                    fallbackIcon = Icons.Default.Movie,
                    modifier = Modifier.fillMaxSize(),
                )
                if (!chip.isNullOrBlank()) {
                    TitleChip(chip, Modifier.align(Alignment.TopStart).padding(6.dp))
                }
                if (watched) {
                    WatchedCornerCheck(Modifier.align(Alignment.TopEnd).padding(6.dp))
                } else if (inLibrary != null) {
                    LibraryCornerBadge(
                        inLibrary = inLibrary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp),
                    )
                }
                if (!effectiveBadge.isNullOrBlank()) {
                    val isRating = effectiveBadge.matches(CardBadgeRegex.RATING)
                    Box(
                        modifier = Modifier
                            // with a caption along the bottom, the badge moves to the top corner
                            .align(if (showCaption) Alignment.TopEnd else Alignment.BottomEnd)
                            .padding(
                                end = 6.dp,
                                top = 6.dp,
                                bottom = if (progress != null && progress > 0f) 8.dp else 6.dp,
                            )
                            .background(SoulSyncColors.BgPrimary.copy(alpha = 0.84f), RoundedCornerShape(6.dp))
                            .border(1.dp, SoulSyncColors.Line, RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (isRating && !effectiveBadge.startsWith("★")) "★ $effectiveBadge" else effectiveBadge,
                            color = if (isRating) SoulSyncColors.Warning else SoulSyncColors.AccentLight,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                if (showCaption) {
                    CardCaption(captionShow!!, captionTitle!!, overProgress = progress != null && progress > 0f, compact = true)
                }
                if (progress != null && progress > 0f) {
                    LinearProgressIndicator(
                        progress = { progress },
                        color = SoulSyncColors.AccentLight,
                        trackColor = Color.Black.copy(alpha = 0.7f),
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = title,
            color = SoulSyncColors.TextPrimary,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!effectiveSubtitle.isNullOrBlank()) {
            Text(
                text = effectiveSubtitle,
                color = SoulSyncColors.TextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SquareMediaCard(
    title: String,
    subtitle: String? = null,
    artworkUrl: String?,
    fallbackIcon: ImageVector = Icons.Default.MusicNote,
    width: Dp = 132.dp,
    modifier: Modifier = Modifier,
    contextItem: MediaContextItem? = null,
    /** a count on the corner (a channel's unwatched videos) */
    badge: String? = null,
    /** all of it watched: the check, like a show's card */
    watched: Boolean = false,
    onClick: () -> Unit,
) {
    val openContext = LocalMediaContextMenu.current
    val haptic = LocalHapticFeedback.current
    var cardFocused by remember { mutableStateOf(false) }
    val tvRim = LocalIsTv.current && cardFocused
    Column(
        modifier = modifier
            .width(width)
            // the rim goes round the picture (below), not the title: drawn round
            // the whole card it ran over the first letter of the text
            .dpadFocusable(RoundedCornerShape(10.dp), scaleOnFocus = true, drawRim = false)
            .onFocusChanged { cardFocused = it.isFocused || it.hasFocus }
            .combinedClickable(
                // tv: no default highlight, it filled the whole card grey behind the
                // title (the rim on the picture shows focus). phones keep the ripple
                interactionSource = remember { MutableInteractionSource() },
                indication = if (LocalIsTv.current) null else LocalIndication.current,
                onClick = onClick,
                onLongClick = contextItem?.let { ci ->
                    {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        openContext(ci)
                    }
                },
            ),
    ) {
        Card(
            shape = RoundedCornerShape(10.dp),
            colors = CardDefaults.cardColors(containerColor = SoulSyncColors.PanelSolid),
            border = if (tvRim) BorderStroke(2.dp, Color.White.copy(alpha = 0.92f)) else BorderStroke(1.dp, SoulSyncColors.Line),
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
        ) {
            Box(Modifier.fillMaxSize()) {
                SoulSyncArtwork(
                    url = artworkUrl,
                    contentDescription = title,
                    fallbackIcon = fallbackIcon,
                    modifier = Modifier.fillMaxSize(),
                )
                CardCorner(badge, watched, Modifier.align(Alignment.TopEnd).padding(6.dp))
            }
        }
        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = title,
            color = SoulSyncColors.TextPrimary,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                color = SoulSyncColors.TextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** a card's top corner: its count, else the check once it's all watched */
@Composable
private fun CardCorner(badge: String?, watched: Boolean, modifier: Modifier) {
    when {
        !badge.isNullOrBlank() -> TitleChip(badge, modifier)
        watched -> WatchedCornerCheck(modifier)
    }
}

/** the watched bar along a card's bottom edge; nothing when not started */
@Composable
fun CardProgressBar(progress: Float?, modifier: Modifier = Modifier) {
    if (progress == null || progress <= 0f) return
    LinearProgressIndicator(
        progress = { progress },
        color = SoulSyncColors.AccentLight,
        trackColor = Color.Black.copy(alpha = 0.7f),
        modifier = modifier.fillMaxWidth().height(3.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WideMediaCard(
    title: String,
    subtitle: String? = null,
    artworkUrl: String?,
    fallbackArtworkUrl: String? = null,
    secondaryFallbackArtworkUrl: String? = null,
    progress: Float? = null,
    width: Dp = 228.dp,
    contextItem: MediaContextItem? = null,
    chip: String? = null,
    /** this profile finished it: the check top right (a part watched one has its bar) */
    watched: Boolean = false,
    /** words over the picture (CardCaption): a youtube video's channel and title */
    captionShow: String? = null,
    captionTitle: String? = null,
    /** the picture is a poster: shown whole over a blur of itself, not cut (#2819) */
    wholeArtwork: Boolean = false,
    onClick: () -> Unit,
) {
    val showCaption = captionShow != null && captionTitle != null && youtubeTitlesOn()
    val openContext = LocalMediaContextMenu.current
    val haptic = LocalHapticFeedback.current
    var cardFocused by remember { mutableStateOf(false) }
    val tvRim = LocalIsTv.current && cardFocused
    Column(
        modifier = Modifier
            .width(width)
            // the rim goes round the picture (below), not the title: drawn round
            // the whole card it ran over the first letter of the text
            .dpadFocusable(RoundedCornerShape(10.dp), scaleOnFocus = true, drawRim = false)
            .onFocusChanged { cardFocused = it.isFocused || it.hasFocus }
            .combinedClickable(
                // tv: no default highlight, it filled the whole card grey behind the
                // title (the rim on the picture shows focus). phones keep the ripple
                interactionSource = remember { MutableInteractionSource() },
                indication = if (LocalIsTv.current) null else LocalIndication.current,
                onClick = onClick,
                onLongClick = contextItem?.let { ci ->
                    {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        openContext(ci)
                    }
                },
            ),
    ) {
        Card(
            shape = RoundedCornerShape(10.dp),
            colors = CardDefaults.cardColors(containerColor = SoulSyncColors.PanelSolid),
            border = if (tvRim) BorderStroke(2.dp, Color.White.copy(alpha = 0.92f)) else BorderStroke(1.dp, SoulSyncColors.Line),
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
        ) {
            Box(Modifier.fillMaxSize()) {
                if (wholeArtwork) {
                    WholeArtwork(url = artworkUrl, contentDescription = title, modifier = Modifier.fillMaxSize())
                } else {
                    SoulSyncArtwork(
                        url = artworkUrl,
                        fallbackUrl = fallbackArtworkUrl,
                        secondaryFallbackUrl = secondaryFallbackArtworkUrl,
                        contentDescription = title,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.5f to Color.Transparent,
                                1.0f to SoulSyncColors.BgPrimary.copy(alpha = 0.7f),
                            ),
                        ),
                )
                if (!chip.isNullOrBlank()) {
                    TitleChip(chip, Modifier.align(Alignment.TopStart).padding(6.dp))
                }
                if (watched) WatchedCornerCheck(Modifier.align(Alignment.TopEnd).padding(6.dp))
                if (showCaption) {
                    CardCaption(captionShow!!, captionTitle!!, overProgress = progress != null && progress > 0f)
                }
                if (progress != null && progress > 0f) {
                    LinearProgressIndicator(
                        progress = { progress },
                        color = SoulSyncColors.AccentLight,
                        trackColor = Color.Black.copy(alpha = 0.7f),
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = title,
            color = SoulSyncColors.TextPrimary,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                color = SoulSyncColors.TextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** a small label on a card's picture: "4K" */
@Composable
fun TitleChip(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Color.White,
        fontSize = 9.5.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 0.4.sp,
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(4.dp))
            .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

@Composable
fun LibraryCornerBadge(
    inLibrary: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(21.dp)
            .clip(CircleShape)
            .background(if (inLibrary) Color(0xFF22C55E) else Color(0xFFF59E0B))
            .border(1.5.dp, Color.Black.copy(alpha = 0.45f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (inLibrary) Icons.Default.Check else Icons.Default.Add,
            contentDescription = if (inLibrary) "In your library" else "Not in library",
            tint = if (inLibrary) Color.White else Color(0xFF14110A),
            modifier = Modifier.size(if (inLibrary) 13.dp else 14.dp),
        )
    }
}

/** watched: a small white check on a dark circle (Plex's corner mark) */
@Composable
fun WatchedCornerCheck(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(19.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.66f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.Check, contentDescription = "Watched", tint = Color.White, modifier = Modifier.size(12.dp))
    }
}

@Composable
fun RankedPosterCard(
    rank: Int,
    title: String,
    artworkUrl: String?,
    contextItem: MediaContextItem? = null,
    chip: String? = null,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text = rank.toString(),
            color = SoulSyncColors.TextPrimary.copy(alpha = 0.22f),
            fontSize = 68.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (-4).sp,
            modifier = Modifier.padding(end = 2.dp),
        )
        PosterCard(
            title = title,
            artworkUrl = artworkUrl,
            width = 116.dp,
            contextItem = contextItem,
            chip = chip,
            onClick = onClick,
        )
    }
}

@Composable
fun LoadingBox() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = SoulSyncColors.Accent)
    }
}

/**
 * a page with nothing on it yet: its title where the title always is, then
 * what's missing and how to fill it. a lone line in the middle of the screen
 * read like a page that hadn't loaded
 */
@Composable
fun EmptyPage(title: String, headline: String, hint: String) {
    val isTv = LocalIsTv.current
    Column(
        Modifier
            .fillMaxSize()
            .then(if (isTv) Modifier else Modifier.statusBarsPadding())
            .padding(start = if (isTv) TvPageEdge else 16.dp, end = if (isTv) 48.dp else 16.dp, top = if (isTv) 32.dp else 76.dp),
    ) {
        Text(title, color = SoulSyncColors.TextPrimary, fontSize = if (isTv) 34.sp else 28.sp, fontWeight = FontWeight.ExtraBold)
        Text(
            headline,
            color = SoulSyncColors.TextPrimary,
            fontSize = if (isTv) 19.sp else 17.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = if (isTv) 40.dp else 28.dp),
        )
        Text(hint, color = SoulSyncColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

/**
 * a page that couldn't load, with the way out: try again, focused on a tv so
 * one press does it. a bare line left the remote with only back
 */
@Composable
fun RetryBox(message: String, onRetry: () -> Unit) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(message, color = SoulSyncColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            "Check that SoulSync is running, then try again.",
            color = SoulSyncColors.TextSecondary,
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 6.dp, bottom = 18.dp),
        )
        TvAwareButton(
            onClick = onRetry,
            modifier = Modifier.focusRequester(focus),
            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = SoulSyncColors.Accent),
        ) { Text("Try again", fontWeight = FontWeight.Bold) }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
fun EmptyBox(message: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text = message, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Adaptive modal surface:
 * - On Android TV (`LocalIsTv.current == true`): renders an Apple TV / Plex-style right-docked
 *   frosted-glass cinema side panel that glides in smoothly with Back dismissal (never a stretched
 *   mobile bottom sheet with a touch drag handle).
 * - On Phone / Tablet: renders the standard Material3 `ModalBottomSheet`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdaptiveTvSheet(
    onDismissRequest: () -> Unit,
    containerColor: Color = SoulSyncColors.Surface,
    contentColor: Color = Color.White,
    panelWidth: Dp = 440.dp,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val isTv = LocalIsTv.current
    if (isTv) {
        // starts sliding in on the first frame, content and all (a flag set
        // from an effect cost a frame before anything showed)
        val visible = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
        // the panel opens with its first row focused (Plex's way); a panel that
        // focuses something itself keeps its choice
        val panelFocus = remember { androidx.compose.ui.focus.FocusRequester() }
        var panelHasFocus by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(260L)
            if (!panelHasFocus) runCatching { panelFocus.requestFocus() }
        }
        Dialog(
            onDismissRequest = onDismissRequest,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                modifier = Modifier
                    .afterHeldOk()
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.56f)),
                contentAlignment = Alignment.CenterEnd,
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visibleState = visible,
                    enter = androidx.compose.animation.fadeIn(
                        androidx.compose.animation.core.tween(200),
                    ) + androidx.compose.animation.slideInHorizontally(
                        animationSpec = androidx.compose.animation.core.tween(240),
                        initialOffsetX = { it / 2 },
                    ),
                    exit = androidx.compose.animation.fadeOut(
                        androidx.compose.animation.core.tween(160),
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .focusRequester(panelFocus)
                            .onFocusChanged { panelHasFocus = it.hasFocus }
                            .focusGroup()
                            .width(panelWidth)
                            .fillMaxSize()
                            .clip(RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        containerColor.copy(alpha = 0.97f),
                                        Color(0xFA0B0F1A),
                                    ),
                                ),
                            )
                            .border(
                                1.dp,
                                Color.White.copy(alpha = 0.14f),
                                RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
                            )
                            .padding(vertical = 22.dp, horizontal = 8.dp),
                    ) {
                        TvPanelScrolls { content() }
                    }
                }
            }
        }
    } else {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            modifier = sheet.growsWithItsPage(),
            sheetState = sheet,
            containerColor = containerColor,
            contentColor = contentColor,
            content = {
                LightBars()
                content()
            },
        )
    }
}

/** a card's badge and subtitle rules, compiled once (a card re-matched them on every focus change) */
private object CardBadgeRegex {
    val RATING = Regex("^★?\\s*\\d+(\\.\\d+)?$")
    val EPS = Regex("^\\d+\\s*eps?$", RegexOption.IGNORE_CASE)
    val EPISODES = Regex("^\\d+\\s*episodes?$", RegexOption.IGNORE_CASE)
    val YEAR = Regex("^\\d{4}$")
}
