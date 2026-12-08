package net.ssync.app.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.VideoMarker
import net.ssync.player.VideoSkips
import net.ssync.player.VideoUpNext

/**
 * the card's place over the picture: bottom right, where the skip button
 * sits, and never while a skip button is up. one call from the overlay so
 * its hud lambda stays small (the shield's register limit).
 */
@Composable
internal fun UpNextLayer(
    next: ActivePlayable?,
    itemType: String,
    rootFocused: Boolean,
    positionMs: Long,
    durationMs: Long,
    ended: Boolean,
    autoplay: Boolean,
    live: Boolean,
    skipMarkers: List<VideoMarker>,
    hudVisible: Boolean,
    onPlayNow: () -> Unit,
    onReleaseFocus: () -> Unit,
    target: PopupFocusTarget? = null,
) {
    val isTv = LocalIsTv.current
    val skipUp = skipMarkers.isNotEmpty() &&
        VideoSkips.at(skipMarkers, positionMs / 1000.0, durationMs / 1000.0) != null
    val card = VideoUpNext.card(positionMs, durationMs, ended, next != null, autoplay, live)
        ?.takeIf { !skipUp }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
        UpNextCard(
            next = next,
            card = card,
            hudVisible = hudVisible,
            mayTakeFocus = rootFocused,
            onPlayNow = onPlayNow,
            onReleaseFocus = onReleaseFocus,
            target = target,
            modifier = Modifier
                .navigationBarsPadding()
                .padding(
                    end = if (isTv) 56.dp else 20.dp,
                    bottom = UpNextPlacement.bottomDp(isTv, hudVisible, itemType).dp,
                ),
        )
    }
}

/**
 * where the card sits. a movie or an episode can have the "how was it?"
 * strip at the bottom at the credits and the end (RateAtEnd.kt, centred,
 * up to 460dp wide, 560 on a tv): the card goes above its lane so the two
 * never cover each other. youtube and the rest never get the strip and keep
 * the low corner.
 */
internal object UpNextPlacement {
    /** what gets the rating strip (core EndRating.KINDS) */
    val RATED = setOf("movie", "episode")

    /** the strip's bottom padding, the same numbers as RateAtEndLayer */
    fun ratingStripBottomDp(isTv: Boolean, hudVisible: Boolean): Int =
        if (hudVisible) (if (isTv) 236 else 196) else (if (isTv) 56 else 32)

    /** room for the strip itself and a gap */
    fun ratingStripRoomDp(isTv: Boolean): Int = if (isTv) 76 else 64

    fun bottomDp(isTv: Boolean, hudVisible: Boolean, itemType: String): Int {
        val low = if (hudVisible) (if (isTv) 230 else 190) else (if (isTv) 72 else 40)
        if (itemType !in RATED) return low
        return maxOf(low, ratingStripBottomDp(isTv, hudVisible) + ratingStripRoomDp(isTv))
    }

    /** on a tv, with the controls hidden, and only off the picture itself */
    fun takesFocus(isTv: Boolean, shown: Boolean, hudVisible: Boolean, pictureFocused: Boolean): Boolean =
        isTv && shown && !hudVisible && pictureFocused
}

/**
 * "Up next" in the corner over the picture, the web player's card: the last
 * 25 seconds count down to the next one (an episode, the rest of a
 * collection, a channel's next video), a press plays it now. autoplay off,
 * it waits at the end for the press. on a tv it takes the focus while the
 * controls are hidden, like the skip button, and gives it back before it
 * goes ([onReleaseFocus]).
 */
@Composable
internal fun UpNextCard(
    next: ActivePlayable?,
    card: VideoUpNext.Card?,
    hudVisible: Boolean,
    /** the picture holds the focus: the card never takes it from the rating stars or anything else */
    mayTakeFocus: Boolean,
    onPlayNow: () -> Unit,
    onReleaseFocus: () -> Unit,
    modifier: Modifier = Modifier,
    target: PopupFocusTarget? = null,
) {
    val isTv = LocalIsTv.current
    val shown = next != null && card != null
    val focus = target?.focus ?: remember { FocusRequester() }
    androidx.compose.runtime.SideEffect { target?.shown = shown }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(shown, hudVisible, mayTakeFocus) {
        if (UpNextPlacement.takesFocus(isTv, shown, hudVisible, mayTakeFocus)) {
            delay(60L)
            runCatching { focus.requestFocus() }
        }
    }
    // leaving while it holds the focus: give it back first
    LaunchedEffect(shown) {
        if (!shown && focused) onReleaseFocus()
    }
    Box(modifier) {
        AnimatedVisibility(
            visible = shown,
            enter = slideInHorizontally { it / 3 } + fadeIn(),
            exit = slideOutHorizontally { it / 3 } + fadeOut(),
        ) {
            val item = next ?: return@AnimatedVisibility
            UpNextCardBody(
                item = item,
                secondsLeft = card?.secondsLeft,
                focused = focused,
                isTv = isTv,
                modifier = Modifier
                    .focusRequester(focus)
                    .clickable(interactionSource = interaction, indication = null) {
                        if (focused) onReleaseFocus()
                        onPlayNow()
                    },
            )
        }
    }
}

@Composable
private fun UpNextCardBody(
    item: ActivePlayable,
    secondsLeft: Long?,
    focused: Boolean,
    isTv: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .width(if (isTv) 440.dp else 320.dp)
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.78f))
            .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color.White.copy(alpha = 0.22f), shape)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        UpNextThumb(item.artworkUrl, Modifier.width(if (isTv) 150.dp else 112.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (secondsLeft != null) "UP NEXT IN $secondsLeft" else "UP NEXT",
                color = SoulSyncColors.AccentLight,
                fontSize = if (isTv) 12.sp else 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
            )
            Text(
                item.title,
                color = Color.White,
                fontSize = if (isTv) 17.sp else 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.subtitle.isNotBlank()) {
                Text(
                    item.subtitle,
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = if (isTv) 13.sp else 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            UpNextPlayPill(focused, isTv)
        }
    }
}

@Composable
private fun UpNextThumb(url: String?, modifier: Modifier) {
    Box(
        modifier
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF0E1018)),
    ) {
        if (url != null) {
            AsyncImage(
                model = url,
                imageLoader = LocalSoulSyncImageLoader.current,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun UpNextPlayPill(focused: Boolean, isTv: Boolean) {
    Row(
        modifier = Modifier
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Default.PlayArrow,
            contentDescription = null,
            tint = if (focused) Color.Black else Color.White,
            modifier = Modifier.size(if (isTv) 18.dp else 16.dp),
        )
        Text(
            "Play now",
            color = if (focused) Color.Black else Color.White,
            fontSize = if (isTv) 13.sp else 12.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
