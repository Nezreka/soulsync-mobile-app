package net.ssync.app.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.EndRating
import net.ssync.player.PromptLife
import net.ssync.player.PromptLives
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.RateLinks
import net.ssync.player.ReviewsPage
import net.ssync.player.StarMath
import net.ssync.player.VideoMarker

/*
 * "how was it?" in the player: small stars at the bottom when the credits
 * start (by the marker) or when it ends, never over the last scene. one
 * tap saves; a next episode plays on as it always does. rated already, it
 * says "You gave it ★ 4" and that changes it. the server decides whether
 * to ask (core EndRating, the same rules as the web player's end screen).
 *
 * on a tv nothing takes the focus: Up from the picture (or the skip
 * button) goes to the stars, left and right set half stars, Down or Back
 * hands the focus back. it lives 30 seconds unless someone's using it
 * (PromptLife), and running out is "not now" for that title. its own file, called once from the overlay: the
 * overlay's big lambdas are at the shield's register limit.
 */

/** the overlay's side of the strip: what it needs to know, and the remote's Up */
class RateAtEndFocus {
    val stars = FocusRequester()
    /** the strip is up and can take the focus */
    var ready by mutableStateOf(false)
        internal set
    var focused by mutableStateOf(false)
        internal set

    /** Up from the picture or the skip button: true when the stars took it */
    fun up(): Boolean = ready && runCatching { stars.requestFocus() }.isSuccess

    /**
     * the overlay's remote keys, asked first: the strip's own arrows go to it
     * (not a seek), and Up with the controls hidden goes to the stars. null:
     * not the strip's business
     */
    fun keys(code: Int, hudVisible: Boolean): Boolean? {
        if (focused && code in ARROWS) return false
        if (code == android.view.KeyEvent.KEYCODE_DPAD_UP && !hudVisible && up()) return true
        return null
    }

    private companion object {
        val ARROWS = setOf(
            android.view.KeyEvent.KEYCODE_DPAD_UP,
            android.view.KeyEvent.KEYCODE_DPAD_DOWN,
            android.view.KeyEvent.KEYCODE_DPAD_LEFT,
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
            android.view.KeyEvent.KEYCODE_DPAD_CENTER,
            android.view.KeyEvent.KEYCODE_ENTER,
        )
    }
}

/** the strip at the bottom of the overlay, above the controls when they're up */
@Composable
internal fun RateAtEndLayer(
    api: PlayerApiClient,
    item: ActivePlayable,
    markers: List<VideoMarker>,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    hudVisible: Boolean,
    focus: RateAtEndFocus,
    onReleaseFocus: () -> Unit,
    onWriteReview: () -> Unit,
) {
    val isTv = LocalIsTv.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        RateAtEndStrip(
            api = api,
            item = item,
            markers = markers,
            positionMs = positionMs,
            durationMs = durationMs,
            isPlaying = isPlaying,
            hudVisible = hudVisible,
            focus = focus,
            onReleaseFocus = onReleaseFocus,
            onWriteReview = onWriteReview,
            modifier = Modifier
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = if (hudVisible) (if (isTv) 236.dp else 196.dp) else (if (isTv) 56.dp else 32.dp)),
        )
    }
}

@Composable
internal fun RateAtEndStrip(
    api: PlayerApiClient,
    item: ActivePlayable,
    markers: List<VideoMarker>,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    hudVisible: Boolean,
    focus: RateAtEndFocus,
    onReleaseFocus: () -> Unit,
    onWriteReview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ended = durationMs > 0L && positionMs >= durationMs - 1_500L && !isPlaying
    val now = EndRating.moment(item.itemType, item.isLiveGuide, markers, positionMs / 1000.0, ended)
    val target = remember(item.itemType, item.itemId) {
        RateTarget(item.itemType, item.itemId, RateLinks.meta(item.itemType, item.itemId, item.title, item.subtitle, item.artworkUrl, item.parentId))
    }
    var reached by remember(item.itemId) { mutableStateOf(false) }
    LaunchedEffect(now) {
        if (now && !reached) {
            reached = true
            // the rate-it card stays out of this one once the player closes
            EndRating.noteAsked(item.itemType, item.itemId)
        }
    }
    LaunchedEffect(reached) {
        if (!reached) return@LaunchedEffect
        SocialHub.ensure(api)
        RatingsHub.load(api, target)
    }
    val home = SocialHub.home
    val social = home?.enabled == true
    val ratePrompt = home?.prefs?.ratePrompt != false
    val inParty = !item.partyId.isNullOrBlank()
    val rating = RatingsHub.get(target)
    // a no at the credits (not watched enough yet) is asked again at the end; a yes is kept
    var serverAsks by remember(item.itemId) { mutableStateOf<Boolean?>(null) }
    val askServer = reached && serverAsks != true && EndRating.shouldAskServer(social, ratePrompt, inParty, rating)
    LaunchedEffect(askServer, ended) {
        if (askServer) serverAsks = api.ratings.prompt(target.kind, target.id, target.meta, atEnd = true).ask
    }
    val show = EndRating.show(social, ratePrompt, inParty, rating, serverAsks)
    // started by asking: the stars stay the stars after a rating (a tv's focused row isn't swapped out)
    var asking by remember(item.itemId) { mutableStateOf(false) }
    LaunchedEffect(show) { if (show == EndRating.Show.Ask) asking = true }
    // 30 seconds nobody using it and it fades: "not now" for this title
    var expired by remember(item.itemId) { mutableStateOf(EndRating.hasTimedOut(item.itemType, item.itemId)) }
    val life = remember(item.itemType, item.itemId) { PromptLives.of("${item.itemType}:${item.itemId}") }
    val visible = now && show != EndRating.Show.Nothing && !expired
    SideEffect { focus.ready = visible }
    LaunchedEffect(visible) {
        if (!visible) {
            life.hold("hidden")
            return@LaunchedEffect
        }
        life.release("hidden")
        life.start()
        while (!life.expired()) delay(250L)
        EndRating.timedOut(item.itemType, item.itemId)
        expired = true
    }

    // leaving while it holds the focus: hand it back first, then go
    LaunchedEffect(visible, focus.focused) {
        if (!visible && focus.focused) onReleaseFocus()
    }
    val shownAlpha by animateFloatAsState(if (visible) 1f else 0f, tween(400), label = "rateAtEnd")
    if (!visible && !focus.focused && shownAlpha == 0f) return
    Box(modifier.alpha(shownAlpha)) {
        EndStripCard(
            api = api,
            item = item,
            target = target,
            stars = rating?.rating,
            asking = asking,
            canReview = rating?.can?.review == true,
            hudVisible = hudVisible,
            focus = focus,
            life = life,
            onReleaseFocus = onReleaseFocus,
            onWriteReview = onWriteReview,
        )
    }
}

@Composable
private fun EndStripCard(
    api: PlayerApiClient,
    item: ActivePlayable,
    target: RateTarget,
    stars: Double?,
    asking: Boolean,
    canReview: Boolean,
    hudVisible: Boolean,
    focus: RateAtEndFocus,
    life: PromptLife,
    onReleaseFocus: () -> Unit,
    onWriteReview: () -> Unit,
) {
    val isTv = LocalIsTv.current
    var changing by remember(item.itemId) { mutableStateOf(false) }
    var justRated by remember(item.itemId) { mutableStateOf(false) }
    var reviewPage by remember { mutableStateOf<ReviewsPage?>(null) }
    val scope = rememberCoroutineScope()
    val release by rememberUpdatedState(onReleaseFocus)
    val rate: (Double?) -> Unit = { v ->
        if (v != null) {
            justRated = true
            RatingsHub.rate(api, target, v, waitMs = if (isTv) 900L else 250L)
        }
    }
    val openReview: () -> Unit = {
        onWriteReview()
        scope.launch {
            when (val got = api.ratings.fetchReviews(target.kind, target.id)) {
                is MusicApiResult.Success -> reviewPage = got.data
                is MusicApiResult.Error -> RatingsHub.say(got.message.ifBlank { "Couldn't open the review." })
                else -> Unit
            }
        }
    }
    // Down or Back from the strip: back where the focus was. never a trap
    val keys = Modifier.onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        if (e.key == Key.DirectionDown || e.key == Key.Back) {
            release()
            true
        } else {
            e.key == Key.DirectionUp // nothing above: stay put
        }
    }
    Row(
        Modifier
            .widthIn(max = if (isTv) 560.dp else 460.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = if (hudVisible) 0.55f else 0.62f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
            .onFocusChanged {
                focus.focused = it.hasFocus
                // focus on the stars holds its clock: it never goes from under the remote
                if (it.hasFocus) life.hold("focus") else life.release("focus")
            }
            .holdWhileTouched(life)
            .then(keys)
            .padding(horizontal = 14.dp, vertical = if (isTv) 8.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val gaveChip = !asking && !changing && stars != null
        if (gaveChip) {
            GaveChip(stars!!, item.title, focus.stars, onChange = rate, onTap = { if (!isTv) changing = true })
        } else {
            Text(
                if (stars != null) "You gave it ★ ${StarMath.text(stars)}" else "How was ${item.title}?",
                color = Color.White,
                fontSize = if (isTv) 15.sp else 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = if (isTv) 260.dp else 200.dp),
            )
            StarPicker(
                value = stars,
                onChange = rate,
                size = if (isTv) 22.dp else 20.dp,
                gap = 4.dp,
                label = "Rate ${item.title}",
                modifier = Modifier.focusRequester(focus.stars),
            )
        }
        if (canReview && (asking || justRated)) EndLink("Write a review", openReview)
    }
    // the review sheet opened from it holds it too
    LaunchedEffect(reviewPage != null) {
        if (reviewPage != null) life.hold("sheet") else life.release("sheet")
    }
    reviewPage?.let { page ->
        ReviewComposerSheet(api = api, t = target, title = item.title, page = page, onDone = { reviewPage = null })
    }
}

/** a finger on it holds a prompt's clock; lifted, it carries on */
internal fun Modifier.holdWhileTouched(life: PromptLife): Modifier = pointerInput(life) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            if (e.changes.any { it.pressed }) life.hold("touch") else life.release("touch")
        }
    }
}

/** "You gave it ★ 4": a tap opens the stars; on a tv left and right change it right here */
@Composable
private fun GaveChip(stars: Double, title: String, requester: FocusRequester, onChange: (Double?) -> Unit, onTap: () -> Unit) {
    val current by rememberUpdatedState(stars)
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .then(if (focused) Modifier.background(Color.White.copy(alpha = 0.10f)).border(2.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(50)) else Modifier)
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val right = when (e.key) {
                    Key.DirectionRight -> true
                    Key.DirectionLeft -> false
                    else -> return@onPreviewKeyEvent false
                }
                // never down to nothing from here: the lowest is half a star
                val r = StarMath.key(current, right)
                if (r.consumed && r.value != null) onChange(r.value)
                r.consumed
            }
            .focusable()
            .clickable(onClick = onTap)
            .semantics { contentDescription = "You gave $title ${StarMath.text(stars)} stars. Change it" }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("You gave it ", color = SoulSyncColors.TextSecondary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
        Text("★", color = StarGold, fontSize = 14.sp)
        Text(" ${StarMath.text(stars)}", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun EndLink(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = SoulSyncColors.TextSoft,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .dpadFocusable(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}
