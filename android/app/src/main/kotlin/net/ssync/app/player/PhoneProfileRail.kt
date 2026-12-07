package net.ssync.app.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.DeviceProfileInfo
import net.ssync.player.PlayerApiClient
import kotlin.math.abs

private val BUBBLE = 92.dp
private val GAP = 14.dp

/**
 * the phone's "who's here": one rail of profile bubbles instead of a wall of
 * big tiles. the rail snaps a bubble into the middle, where a slowly turning
 * ring waits for it; the one in the middle is full size and the rest shrink
 * and fade toward the edges. tap the middle one to go in, any other to bring
 * it to the middle.
 *
 * everything that moves is drawn in graphicsLayer from the list's own scroll
 * position, so a fling never recomposes the rail. only the name under it
 * changes when a new bubble settles.
 */
@Composable
internal fun PhoneProfileRail(
    profiles: List<DeviceProfileInfo>,
    api: PlayerApiClient,
    error: String?,
    onChoose: (DeviceProfileInfo) -> Unit,
) {
    val start = remember(profiles) { profiles.indexOfFirst { it.active }.coerceAtLeast(0) }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = start)
    val fling = rememberSnapFlingBehavior(state, SnapPosition.Center)
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val centered by remember(state) { derivedStateOf { centeredIndex(state) ?: start } }
    // a small tick each time a new face settles in the middle, not on the first
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(centered) {
        if (settled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        settled = true
    }

    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val enter by animateFloatAsState(if (shown) 1f else 0f, tween(620), label = "railEnter")

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = enter
                translationY = (1f - enter) * 60f
            },
    ) {
        Text("Who's here?", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp)
        Text(
            "Slide to your profile",
            color = Color.White.copy(alpha = 0.5f),
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 6.dp, bottom = 26.dp),
        )
        BoxWithConstraints(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth().height(150.dp)) {
            CenterHalo()
            val side = ((maxWidth - BUBBLE) / 2).coerceAtLeast(0.dp)
            LazyRow(
                state = state,
                flingBehavior = fling,
                contentPadding = PaddingValues(horizontal = side),
                horizontalArrangement = Arrangement.spacedBy(GAP),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().height(150.dp),
            ) {
                itemsIndexed(profiles, key = { _, p -> p.id }) { i, p ->
                    RailBubble(
                        profile = p,
                        api = api,
                        index = i,
                        state = state,
                        onClick = {
                            if (i == centered) onChoose(p) else scope.launch { state.animateScrollToItem(i) }
                        },
                    )
                }
            }
        }
        val who = profiles.getOrNull(centered)
        AnimatedContent(
            targetState = who,
            transitionSpec = {
                (fadeIn(tween(240)) + slideInVertically(tween(240)) { it / 3 }) togetherWith
                    (fadeOut(tween(160)) + slideOutVertically(tween(160)) { -it / 3 })
            },
            label = "railName",
            modifier = Modifier.padding(top = 18.dp),
        ) { p ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        p?.name.orEmpty(),
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (p != null && (p.needs != null || p.isAdmin)) {
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = if (p.needs == "password") "Password" else "PIN",
                            tint = Color.White.copy(alpha = 0.55f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Text(
                    when {
                        p == null -> " "
                        p.guest -> "Watch and listen"
                        p.active -> "Last here"
                        else -> " "
                    },
                    color = if (p?.active == true) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.5f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        Text(
            "Continue",
            color = SoulSyncColors.OnAccent,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .padding(top = 26.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(SoulSyncColors.Accent)
                .clickable { who?.let(onChoose) }
                .padding(horizontal = 44.dp, vertical = 14.dp),
        )
        Text(
            error ?: " ",
            color = Color(0xFFFCA5A5),
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 14.dp),
        )
    }
}

/** the index of the bubble nearest the middle of the rail, or null before layout */
private fun centeredIndex(state: LazyListState): Int? {
    val info = state.layoutInfo
    val items = info.visibleItemsInfo
    if (items.isEmpty()) return null
    val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2
    return items.minByOrNull { abs(it.offset + it.size / 2 - mid) }?.index
}

/** 0 at the middle, 1 a whole bubble away, from the list's live layout */
private fun distanceFromMiddle(state: LazyListState, index: Int): Float {
    val info = state.layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return 1f
    val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2f
    val step = (item.size + info.mainAxisItemSpacing).coerceAtLeast(1)
    return (abs(item.offset + item.size / 2f - mid) / step).coerceIn(0f, 1.6f)
}

/** a turning gradient ring and a slow soft glow, fixed in the middle */
@Composable
private fun CenterHalo() {
    val spin = rememberInfiniteTransition(label = "railHalo")
    val turn by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(9_000, easing = LinearEasing)), label = "railTurn")
    val breathe by spin.animateFloat(0.35f, 0.6f, infiniteRepeatable(tween(2_400), RepeatMode.Reverse), label = "railGlow")
    Box(
        Modifier
            .size(BUBBLE + 58.dp)
            .graphicsLayer { alpha = breathe }
            .background(
                Brush.radialGradient(listOf(SoulSyncColors.AccentLight.copy(alpha = 0.7f), Color.Transparent)),
                CircleShape,
            ),
    )
    Box(
        Modifier
            .size(BUBBLE + 14.dp)
            .graphicsLayer { rotationZ = turn }
            .border(
                2.5.dp,
                Brush.sweepGradient(
                    listOf(SoulSyncColors.AccentLight, Color.White, Color.Transparent, SoulSyncColors.Accent, SoulSyncColors.AccentLight),
                ),
                CircleShape,
            ),
    )
}

@Composable
private fun RailBubble(
    profile: DeviceProfileInfo,
    api: PlayerApiClient,
    index: Int,
    state: LazyListState,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(BUBBLE)
            // read in the layer: the scroll moves pixels, not the composition
            .graphicsLayer {
                val d = distanceFromMiddle(state, index)
                val near = 1f - (d.coerceAtMost(1f))
                val k = 0.6f + 0.4f * near
                scaleX = k
                scaleY = k
                alpha = 0.4f + 0.6f * near
                // the far ones dip a little, so the rail reads as a gentle arc
                translationY = (d * d) * 10.dp.toPx()
            }
            .semantics { contentDescription = profile.name }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        if (profile.guest && profile.avatarUrl == null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(BUBBLE)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(Color(0xFF3A4152), Color(0xFF1C212C))))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape),
            ) {
                Icon(Icons.Default.Person, contentDescription = null, tint = Color.White.copy(alpha = 0.75f), modifier = Modifier.size(46.dp))
            }
        } else {
            ProfileAvatarCircle(
                avatarUrl = api.artwork.resolve(profile.avatarUrl) ?: api.artwork.profileAvatar(profile.id.toString()),
                name = profile.name,
                size = BUBBLE,
                fontSize = 34.sp,
                // each profile its own colour, as everywhere else people show up
                containerColor = personColor(profile.avatarColor, profile.id),
                initialColor = Color.White,
            )
        }
        if (profile.needs != null || profile.isAdmin) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = (-2).dp, y = (-2).dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color(0xE607080D)),
            ) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(12.dp))
            }
        }
    }
}
