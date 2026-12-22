package net.ssync.app.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.ReviewPowers
import net.ssync.player.ReviewsPage
import net.ssync.player.ServerScore
import net.ssync.player.StarMath

/*
 * Reviews on your server: the score (average, how many, how the stars fall),
 * one button to write or change yours, yours on top, then everyone else's
 * you may read, newest, most helpful or friends first. spoilers stay hidden
 * until opened. one quiet section under the rest of the page.
 */

private val SORTS = listOf("newest" to "Newest", "helpful" to "Most helpful", "friends" to "Friends first")

/**
 * a tv page doesn't scroll itself to what's focused (TvNoAutoScroll), so a
 * tall section does it here: whatever is focused inside stays on screen
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.tvKeepFocusedInView(listState: LazyListState?): Modifier {
    if (listState == null || !LocalIsTv.current) return this
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val screenH = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    val top = with(density) { 96.dp.toPx() }
    val bottom = screenH - with(density) { 64.dp.toPx() }
    return this.onFocusedBoundsChanged { c ->
        if (c == null || !c.isAttached) return@onFocusedBoundsChanged
        val y = c.positionInRoot().y
        val h = c.size.height
        val delta = when {
            y + h > bottom -> minOf(y + h - bottom, y - top)
            y < top -> y - top
            else -> 0f
        }
        if (kotlin.math.abs(delta) > 1f) scope.launch { listState.animateScrollBy(delta) }
    }
}

/**
 * the whole section. [title] names the title in the button ("Rate and
 * review Heat"); on a tv page pass its [listState] so focus inside stays seen
 */
@Composable
internal fun ServerReviewsSection(
    api: PlayerApiClient,
    t: RateTarget,
    title: String,
    modifier: Modifier = Modifier,
    listState: LazyListState? = null,
) {
    if (LocalVisiting.current) return
    val isTv = LocalIsTv.current
    var sort by remember(t.key) { mutableStateOf("newest") }
    var page by remember(t.key) { mutableStateOf<ReviewsPage?>(null) }
    var composing by remember(t.key) { mutableStateOf(false) }
    val version = RatingsHub.version
    val anchor = remember { FocusRequester() }
    LaunchedEffect(Unit) { SocialHub.ensure(api) }
    // a review link for one this page hasn't got yet (a new one, the page already open): read again
    val jump = ReviewJump.reviewId
    val missing = jump != null && page?.let { p -> p.mine?.id != jump && p.reviews.none { it.id == jump } } == true
    LaunchedEffect(t.key, sort, version, missing) {
        (api.ratings.fetchReviews(t.kind, t.id, sort) as? MusicApiResult.Success)?.data?.let { page = it }
    }
    val p = page ?: return
    if (!ReviewPowers.showSection(p)) return
    val powers = ReviewPowers.from(p.can)
    val social = SocialHub.enabled
    val count = p.total + if (p.mine != null) 1 else 0
    val reload: () -> Unit = { RatingsHub.changed(api, t) }

    Column(
        modifier
            .fillMaxWidth()
            .tvKeepFocusedInView(listState)
            .padding(horizontal = if (isTv) 0.dp else 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionTitle(count)
        ReviewsSummary(p.server)
        if (powers.canWrite) {
            WriteReviewButton(
                label = when {
                    p.mine != null -> "Edit your review"
                    p.rating != null -> "Review $title"
                    else -> "Rate and review $title"
                },
                focus = anchor,
                onClick = { composing = true },
            )
        }
        p.mine?.let { mine ->
            ReviewCard(
                api = api, t = t, review = mine, powers = powers, social = social,
                anchor = anchor, onChanged = reload,
            )
        }
        if (p.reviews.size > 1) {
            SortChips(sort, social) { sort = it }
        }
        p.reviews.forEach { rv ->
            ReviewCard(
                api = api, t = t, review = rv, powers = powers, social = social,
                anchor = anchor, onChanged = reload,
            )
        }
        if (p.reviews.isEmpty() && p.mine == null) {
            Text(
                if (p.server.count > 0) "Rated here, not reviewed yet." else "Nobody here has reviewed this yet.",
                color = SoulSyncColors.TextSecondary,
                fontSize = 13.sp,
            )
        }
    }
    if (composing) {
        ReviewComposerSheet(
            api = api,
            t = t,
            title = title,
            page = p,
            onDone = { composing = false },
        )
    }
}

@Composable
private fun SectionTitle(count: Int) {
    val isTv = LocalIsTv.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Reviews on your server",
            color = Color.White,
            fontSize = if (isTv) 20.sp else 18.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        if (count > 0) {
            Spacer(Modifier.width(8.dp))
            Text("$count", color = SoulSyncColors.TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** 4.3 ★★★★½ 4 ratings, and how the stars fall */
@Composable
internal fun ReviewsSummary(server: ServerScore) {
    val avg = StarMath.average(server)
    if (avg.isEmpty()) return
    val isTv = LocalIsTv.current
    Row(
        Modifier
            .then(if (isTv) Modifier.width(620.dp) else Modifier.fillMaxWidth())
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(96.dp)) {
            Text(avg, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
            StarsDisplay(StarMath.snap(server.average), size = 13.dp)
            Spacer(Modifier.height(3.dp))
            Text(StarMath.ratingsCount(server.count), color = SoulSyncColors.TextSecondary, fontSize = 11.5.sp)
        }
        Spacer(Modifier.width(12.dp))
        Distribution(server, Modifier.weight(1f))
    }
}

/**
 * ten bars from ½★ to 5★, letterboxd style, each against the biggest. tap
 * one to read it; on a tv the focused chart takes left and right
 */
@Composable
internal fun Distribution(server: ServerScore, modifier: Modifier = Modifier) {
    val isTv = LocalIsTv.current
    var picked by remember { mutableStateOf<Int?>(null) }
    var focused by remember { mutableStateOf(false) }
    val heights = remember(server.distribution) { StarMath.barHeights(server.distribution) }
    val counts = remember(server.distribution) { StarMath.counts(server.distribution) }
    val caption = StarMath.caption(server.distribution, picked)
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (isTv) {
                    Modifier
                        .onFocusChanged {
                            focused = it.isFocused
                            picked = if (it.isFocused) counts.indexOf(counts.max()) else null
                        }
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            val at = picked ?: 0
                            when (e.key) {
                                Key.DirectionRight -> { picked = (at + 1).coerceAtMost(9); true }
                                // the first bar lets left go on (the sidebar)
                                Key.DirectionLeft -> if (at > 0) { picked = at - 1; true } else false
                                else -> false
                            }
                        }
                        .dpadFocusable(RoundedCornerShape(10.dp))
                        .focusable()
                } else Modifier,
            )
            .semantics { contentDescription = "How people here rated it. $caption" }
            .padding(4.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height(if (isTv) 56.dp else 52.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            heights.forEachIndexed { i, h ->
                DistributionBar(
                    height = h,
                    lit = picked == i,
                    dim = picked != null && picked != i,
                    modifier = Modifier.weight(1f),
                    onTap = if (isTv) null else ({ picked = if (picked == i) null else i }),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 3.dp)) {
            Text("½★", color = SoulSyncColors.TextSecondary, fontSize = 10.sp)
            Spacer(Modifier.weight(1f))
            Text("5★", color = SoulSyncColors.TextSecondary, fontSize = 10.sp)
        }
        Text(
            caption,
            color = if (picked != null) Color.White else SoulSyncColors.TextSoft,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun DistributionBar(height: Int, lit: Boolean, dim: Boolean, modifier: Modifier, onTap: (() -> Unit)?) {
    Box(
        modifier
            .fillMaxHeight()
            .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val color = when {
            lit -> StarGold
            height == 0 -> Color.White.copy(alpha = 0.12f)
            dim -> StarGold.copy(alpha = 0.35f)
            else -> StarGold.copy(alpha = 0.70f)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight((height.coerceAtLeast(4)) / 100f)
                .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                .background(color),
        )
    }
}

@Composable
private fun WriteReviewButton(label: String, focus: FocusRequester, onClick: () -> Unit) {
    Row(
        Modifier
            .focusRequester(focus)
            .clip(RoundedCornerShape(50))
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
            .dpadFocusable(RoundedCornerShape(50))
            .tvFocusFill(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SortChips(sort: String, social: Boolean, onPick: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SORTS.filter { it.first != "friends" || social }.forEach { (key, label) ->
            MomentChoicePublic(label, sort == key) { onPick(key) }
        }
    }
}
