package net.ssync.app.player

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.AddReaction
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.MomentReaction
import net.ssync.player.Moments
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.ShareItem
import net.ssync.player.SocialHome
import net.ssync.player.SocialPerson
import kotlin.math.abs
import kotlin.math.roundToInt

// ── the reactions: a fixed, curated set (the server's own list) ─────────────

/** one reaction: its id, the Noto animation's codepoint (the bundled asset), the emoji */
data class SocialEmoji(val id: String, val codepoint: String, val char: String, val label: String)

object SocialEmojis {
    /** the same 18, in the same order, as core/player/social.py: works offline */
    val ALL = listOf(
        SocialEmoji("joy", "1f602", "😂", "Funny"),
        SocialEmoji("heart", "2764_fe0f", "❤️", "Love it"),
        SocialEmoji("fire", "1f525", "🔥", "Fire"),
        SocialEmoji("scream", "1f631", "😱", "Scary"),
        SocialEmoji("sob", "1f62d", "😭", "Sad"),
        SocialEmoji("mindblown", "1f92f", "🤯", "Mind blown"),
        SocialEmoji("clap", "1f44f", "👏", "Applause"),
        SocialEmoji("hearteyes", "1f60d", "😍", "Gorgeous"),
        SocialEmoji("skull", "1f480", "💀", "Dead"),
        SocialEmoji("wow", "1f62e", "😮", "Whoa"),
        SocialEmoji("hundred", "1f4af", "💯", "Perfect"),
        SocialEmoji("popcorn", "1f37f", "🍿", "Popcorn"),
        SocialEmoji("thinking", "1f914", "🤔", "Hmm"),
        SocialEmoji("starstruck", "1f929", "🤩", "Amazing"),
        SocialEmoji("party", "1f973", "🥳", "Celebrate"),
        SocialEmoji("yawn", "1f971", "🥱", "Boring"),
        SocialEmoji("heartbreak", "1f494", "💔", "Heartbreak"),
        SocialEmoji("sparkles", "2728", "✨", "Magic"),
    )
    val QUICK = ALL.take(6)
    private val byId = ALL.associateBy { it.id }
    fun of(id: String?): SocialEmoji? = id?.let { byId[it] ?: offered(SocialHub.home?.reactions).firstOrNull { e -> e.id == id } }

    /**
     * the reactions to offer: the server's list when it sent one (it rejects
     * anything else), in its order, with the bundled animation where there is
     * one. one the app doesn't know yet shows as the plain emoji
     */
    fun offered(server: List<net.ssync.player.SocialReaction>?): List<SocialEmoji> {
        val list = server.orEmpty().filter { it.id.isNotBlank() }
        if (list.isEmpty()) return ALL
        return list.mapNotNull { r ->
            byId[r.id] ?: r.emoji.takeIf { it.isNotBlank() }?.let { SocialEmoji(r.id, r.codepoint, it, r.label.ifBlank { r.id }) }
        }.ifEmpty { ALL }
    }
    const val ATTRIBUTION = "Animated emoji: Noto Animated Emoji by Google, CC BY 4.0"
}

/**
 * what this profile may do socially, read once per profile: whether it takes
 * part at all (the guest doesn't), whether it's capped (no free text), whose
 * reactions it sees. cleared on a profile switch.
 */
object SocialHub {
    var home by mutableStateOf<SocialHome?>(null)
        private set
    private var loading = false

    suspend fun ensure(api: PlayerApiClient): SocialHome? {
        home?.let { return it }
        if (loading) return null
        loading = true
        try {
            (api.fetchSocial() as? MusicApiResult.Success)?.data?.let { home = it }
        } finally {
            loading = false
        }
        return home
    }

    suspend fun refresh(api: PlayerApiClient) {
        (api.fetchSocial() as? MusicApiResult.Success)?.data?.let { home = it }
    }

    fun setSee(see: String) {
        home = home?.copy(prefs = home!!.prefs.copy(see = see))
    }

    fun setTellSender(on: Boolean) {
        home = home?.copy(prefs = home!!.prefs.copy(tellSender = on))
    }

    fun setRatePrompt(on: Boolean) {
        home = home?.copy(prefs = home!!.prefs.copy(ratePrompt = on))
    }

    fun forget() {
        home = null
    }

    val enabled: Boolean get() = Visiting.place == null && (home?.enabled == true)
}

/** the system's "remove animations" switch: emoji sit still */
@Composable
internal fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}

/**
 * one animated emoji (Noto Animated Emoji, bundled). [play] runs it once each
 * time it turns true; [loop] keeps it going. the plain emoji shows until the
 * animation is read, and in its place when animations are off.
 */
@Composable
fun AnimatedEmoji(
    id: String,
    size: Dp,
    modifier: Modifier = Modifier,
    play: Boolean = true,
    loop: Boolean = false,
) {
    val emoji = SocialEmojis.of(id)
    val still = rememberReducedMotion()
    if (emoji == null) {
        Box(modifier.size(size))
        return
    }
    val composition by rememberLottieComposition(LottieCompositionSpec.Asset("emoji/${emoji.codepoint}.json"))
    val progress by animateLottieCompositionAsState(
        composition = composition,
        isPlaying = play && !still,
        iterations = if (loop) LottieConstants.IterateForever else 1,
        restartOnPlay = true,
    )
    Box(modifier.size(size).semantics { contentDescription = emoji.label }, contentAlignment = Alignment.Center) {
        if (composition == null) {
            Text(emoji.char, fontSize = (size.value * 0.78f).sp)
        } else {
            LottieAnimation(
                composition = composition,
                progress = { if (still) 0f else progress },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

// ── the reaction tray ──────────────────────────────────────────────────────

/** one emoji you can pick: it lifts under the finger or the remote and plays */
@Composable
private fun ReactionChoice(
    emoji: SocialEmoji,
    size: Dp,
    selected: Boolean = false,
    playKey: Int = 0,
    focusRequester: FocusRequester? = null,
    onPick: (SocialEmoji) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val lift by animateFloatAsState(
        targetValue = when {
            pressed -> 0.9f
            focused -> 1.28f
            selected -> 1.12f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "reactionLift",
    )
    var plays by remember { mutableStateOf(0) }
    LaunchedEffect(playKey, focused) { plays++ }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .size(size + 14.dp)
                .clip(CircleShape)
                .background(
                    when {
                        selected -> SoulSyncColors.Accent.copy(alpha = 0.28f)
                        focused -> Color.White.copy(alpha = 0.16f)
                        else -> Color.Transparent
                    },
                )
                .then(if (selected) Modifier.border(2.dp, SoulSyncColors.AccentLight, CircleShape) else Modifier)
                .clickable(interactionSource = interaction, indication = null) { onPick(emoji) },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedEmoji(
                id = emoji.id,
                size = size,
                play = plays % 2 == 1 || focused,
                loop = focused,
                modifier = Modifier.scale(lift),
            )
        }
        // the name under it while it's focused, a tv's tooltip
        AnimatedVisibility(visible = focused, enter = fadeIn(), exit = fadeOut()) {
            Text(emoji.label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * the reactions, in a glass capsule: the quick six, and the rest one tap more.
 * each plays as it arrives, a beat after the one before.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReactionTray(
    onPick: (SocialEmoji) -> Unit,
    modifier: Modifier = Modifier,
    selected: String? = null,
    emojiSize: Dp = if (LocalIsTv.current) 44.dp else 36.dp,
    onDismiss: (() -> Unit)? = null,
    requestFocus: Boolean = false,
    /** every reaction in the order to show them: yours most used first, then the rest */
    order: List<SocialEmoji> = SocialEmojis.offered(SocialHub.home?.reactions),
) {
    var more by remember { mutableStateOf(false) }
    var wave by remember { mutableStateOf(0) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        wave++
        if (requestFocus) runCatching { first.requestFocus() }
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.verticalGradient(listOf(Color(0xE61C1C26), Color(0xF20E0E14))))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(28.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            order.take(6).forEachIndexed { i, e ->
                var key by remember { mutableStateOf(0) }
                LaunchedEffect(wave) {
                    delay(70L * i)
                    key++
                }
                ReactionChoice(e, emojiSize, selected = selected == e.id, playKey = key,
                    focusRequester = if (i == 0) first else null, onPick = onPick)
            }
            Box(
                modifier = Modifier
                    .padding(start = 4.dp)
                    .size(emojiSize * 0.8f)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = if (more) 0.2f else 0.1f))
                    .dpadFocusable(CircleShape)
                    .clickable { more = !more },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (more) Icons.Default.Close else Icons.Default.Add,
                    contentDescription = if (more) "Fewer reactions" else "More reactions",
                    tint = Color.White,
                    modifier = Modifier.size(emojiSize * 0.45f),
                )
            }
            if (onDismiss != null && LocalIsTv.current.not()) Spacer(Modifier.width(2.dp))
        }
        AnimatedVisibility(visible = more, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            FlowRow(
                modifier = Modifier.padding(top = 4.dp).widthIn(max = (emojiSize + 16.dp) * 6 + 40.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                order.drop(6).forEachIndexed { i, e ->
                    var key by remember { mutableStateOf(0) }
                    LaunchedEffect(more) {
                        if (more) {
                            delay(35L * i)
                            key++
                        }
                    }
                    ReactionChoice(e, emojiSize, selected = selected == e.id, playKey = key, onPick = onPick)
                }
            }
        }
    }
}

// ── bursts: your own reaction, rising from where you tapped ────────────────

@Stable
class ReactionBursts {
    data class Burst(val key: Long, val emoji: String, val mine: Boolean, val name: String? = null, val lane: Float)
    val live = mutableStateListOf<Burst>()
    private var n = 0L

    fun fire(emoji: String, mine: Boolean = true, name: String? = null) {
        // a handful at once at most: a busy moment reads as busy, not as a wall
        if (live.size >= 6) live.removeAt(0)
        val lane = ((n * 37) % 100) / 100f
        live.add(Burst(n++, emoji, mine, name, lane))
    }

    fun done(key: Long) {
        live.removeAll { it.key == key }
    }
}

/**
 * the layer the bursts rise through, over the picture. yours rises big from
 * the bottom centre with a spray of small copies; others' drift up the right
 * edge, small and translucent, with who it was.
 */
@Composable
fun ReactionBurstLayer(bursts: ReactionBursts, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val h = maxHeight
        val w = maxWidth
        for (b in bursts.live) {
            androidx.compose.runtime.key(b.key) {
                if (b.mine) MyBurst(b, h, w) { bursts.done(b.key) } else TheirBurst(b, h, w) { bursts.done(b.key) }
            }
        }
    }
}

@Composable
private fun MyBurst(b: ReactionBursts.Burst, h: Dp, w: Dp, onDone: () -> Unit) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        t.animateTo(1f, tween(1500, easing = FastOutSlowInEasing))
        onDone()
    }
    val p = t.value
    val rise = h * 0.42f * p
    val alpha = if (p < 0.7f) 1f else (1f - (p - 0.7f) / 0.3f).coerceIn(0f, 1f)
    val scale = if (p < 0.18f) 0.5f + p / 0.18f * 0.8f else 1.3f - (p - 0.18f) * 0.35f
    Box(Modifier.fillMaxSize()) {
        // the spray: six small ones fanning out and falling away
        for (i in 0 until 6) {
            val angle = (-70f + i * 28f) * (Math.PI / 180f).toFloat()
            val dist = 110f * p
            AnimatedEmoji(
                b.emoji, 26.dp, play = false,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset {
                        IntOffset(
                            (kotlin.math.sin(angle) * dist * density).roundToInt(),
                            (-(h.toPx() * 0.2f) - kotlin.math.cos(angle) * dist * density + 60f * p * p * density).roundToInt(),
                        )
                    }
                    .graphicsLayer { this.alpha = (1f - p).coerceIn(0f, 1f) * 0.9f },
            )
        }
        AnimatedEmoji(
            b.emoji, 88.dp, play = true,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset { IntOffset(0, -(h * 0.18f + rise).roundToPx()) }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                },
        )
    }
}

@Composable
private fun TheirBurst(b: ReactionBursts.Burst, h: Dp, w: Dp, onDone: () -> Unit) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        t.animateTo(1f, tween(2600, easing = LinearEasing))
        onDone()
    }
    val p = t.value
    val alpha = when {
        p < 0.12f -> p / 0.12f * 0.9f
        p > 0.7f -> (1f - (p - 0.7f) / 0.3f) * 0.9f
        else -> 0.9f
    }.coerceIn(0f, 1f)
    val sway = kotlin.math.sin(p * 6.2f + b.lane * 3f) * 10f
    Row(
        modifier = Modifier
            .offset {
                IntOffset(
                    (w.toPx() - (64.dp + (b.lane * 56).dp).toPx() + sway * density).roundToInt(),
                    (h.toPx() * (0.72f - 0.5f * p)).roundToInt(),
                )
            }
            .graphicsLayer { this.alpha = alpha },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedEmoji(b.emoji, 36.dp, play = true)
        b.name?.takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier
                    .padding(start = 2.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

// ── one title's moments, while it plays ───────────────────────────────────

/**
 * the reactions on what's playing: loaded once its length is known, others'
 * float up as playback passes them, yours are sent and fly at once. a jump
 * (a seek) passes nothing.
 */
@Stable
class SocialPlayback(private val api: PlayerApiClient, val itemType: String, val itemId: String) {
    var moments by mutableStateOf<Moments?>(null)
        private set
    val bursts = ReactionBursts()
    private var lastSec = -1.0
    private val shown = HashSet<Int>()

    val takesPart: Boolean get() = SocialHub.enabled
    val sees: Boolean get() = takesPart && (SocialHub.home?.prefs?.see ?: "everyone") != "off"

    suspend fun load(durationMs: Long) {
        SocialHub.ensure(api)
        if (!SocialHub.enabled) return
        (api.fetchMoments(itemType, itemId, durationMs.takeIf { it > 0 }?.div(1000.0)) as? MusicApiResult.Success)
            ?.data?.let { moments = it }
    }

    /** called as the position moves */
    fun tick(positionMs: Long, playing: Boolean) {
        val sec = positionMs / 1000.0
        val prev = lastSec
        lastSec = sec
        val m = moments ?: return
        if (!playing || prev < 0 || sec < prev || sec - prev > 3.0 || !sees) return
        var shownNow = 0
        for (r in m.reactions) {
            if (r.at <= prev || r.at > sec) continue
            if (r.mine || !shown.add(r.id)) continue
            if (shownNow++ >= 3) break
            bursts.fire(r.emoji, mine = false, name = r.name)
        }
    }

    suspend fun react(emoji: SocialEmoji, positionMs: Long): Boolean {
        bursts.fire(emoji.id, mine = true)
        val at = positionMs / 1000.0
        val res = api.reactAt(itemType, itemId, at, emoji.id)
        val got = (res as? MusicApiResult.Success)?.data ?: return false
        if (!got.merged) {
            val m = moments ?: Moments()
            moments = m.copy(reactions = (m.reactions + MomentReaction(got.id, at, emoji.id, 0, null, null, true)).sortedBy { it.at })
        }
        return true
    }
}

@Composable
fun rememberSocialPlayback(api: PlayerApiClient, itemType: String, itemId: String, durationMs: Long): SocialPlayback? {
    val social = remember(itemType, itemId) {
        if (itemType in SOCIAL_KINDS) SocialPlayback(api, itemType, itemId) else null
    }
    val knowsLength = durationMs > 0
    LaunchedEffect(social, knowsLength) { social?.load(durationMs) }
    return social
}

private val SOCIAL_KINDS = setOf("movie", "episode", "youtube", "track", "audiobook", "podcast_episode")

// ── the heat on the seek bar ──────────────────────────────────────────────

/**
 * where people reacted, as a soft ridge over the seek bar, and the few
 * moments they reacted to most as their emoji: tap one to go there.
 */
@Composable
fun MomentHeatStrip(
    moments: Moments?,
    durationMs: Long,
    modifier: Modifier = Modifier,
    onSeek: ((Long) -> Unit)? = null,
) {
    val heat = moments?.heat.orEmpty()
    if (heat.isEmpty() || heat.all { it <= 0.0 } || durationMs <= 0L) return
    val accent = SoulSyncColors.AccentLight
    BoxWithConstraints(modifier.fillMaxWidth().height(30.dp)) {
        val wPx = constraints.maxWidth.toFloat()
        Canvas(Modifier.fillMaxWidth().height(14.dp).align(Alignment.BottomStart)) {
            val n = heat.size
            val step = size.width / (n - 1).coerceAtLeast(1)
            // a little smoothing so it reads as a ridge, not a bar chart
            val smooth = heat.indices.map { i ->
                val a = heat.getOrElse(i - 1) { heat[i] }
                val c = heat.getOrElse(i + 1) { heat[i] }
                (a + 2 * heat[i] + c) / 4.0
            }
            val top = smooth.maxOrNull()?.takeIf { it > 0 } ?: 1.0
            val path = Path().apply {
                moveTo(0f, size.height)
                smooth.forEachIndexed { i, v ->
                    val x = i * step
                    val y = size.height - (v / top).toFloat() * size.height
                    if (i == 0) lineTo(x, y) else {
                        val px = (i - 1) * step
                        val py = size.height - (smooth[i - 1] / top).toFloat() * size.height
                        cubicTo(px + step / 2, py, x - step / 2, y, x, y)
                    }
                }
                lineTo(size.width, size.height)
                close()
            }
            drawPath(path, Brush.verticalGradient(listOf(accent.copy(alpha = 0.55f), accent.copy(alpha = 0.04f))))
            drawPath(path, accent.copy(alpha = 0.7f), style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round))
        }
        moments?.peaks.orEmpty().forEach { peak ->
            val frac = (peak.at * 1000.0 / durationMs).toFloat().coerceIn(0f, 1f)
            val x = (frac * wPx).roundToInt()
            Box(
                modifier = Modifier
                    .offset { IntOffset(x - 11.dp.roundToPx(), 0) }
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.35f))
                    .then(if (onSeek != null) Modifier.clickable { onSeek((peak.at * 1000).toLong()) } else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedEmoji(peak.emoji, 18.dp, play = false)
            }
        }
    }
}

// ── send to ───────────────────────────────────────────────────────────────

/** an artwork url as the server wants it: its own path, or https */
internal fun shareArtwork(api: PlayerApiClient, url: String?): String? {
    val u = url?.trim().orEmpty()
    if (u.isEmpty()) return null
    val base = api.baseUrl.trimEnd('/')
    if (u.startsWith(base)) return u.removePrefix(base).ifEmpty { null }
    if (u.startsWith("/") && !u.startsWith("//")) return u
    return u.takeIf { it.startsWith("https://") }
}

internal fun formatMoment(seconds: Double): String {
    val s = seconds.toLong().coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

internal fun personColor(hex: String?, fallbackSeed: Int): Color {
    val parsed = hex?.trim()?.removePrefix("#")?.takeIf { it.length == 6 }?.toLongOrNull(16)
    if (parsed != null) return Color(0xFF000000 or parsed)
    val palette = listOf(0xFF8B5CF6, 0xFFEC4899, 0xFF38BDF8, 0xFFF59E0B, 0xFF10B981, 0xFFEF4444, 0xFF6366F1)
    return Color(palette[abs(fallbackSeed) % palette.size])
}

/** someone's face: their picture, or their initial on their colour */
@Composable
internal fun PersonAvatar(name: String?, colorHex: String?, avatarUrl: String?, seed: Int, size: Dp, api: PlayerApiClient? = null) {
    val url = avatarUrl?.let { u -> api?.artwork?.resolve(u) ?: u }
    ProfileAvatarCircle(
        avatarUrl = url,
        name = name ?: "Someone",
        size = size,
        fontSize = (size.value * 0.42f).sp,
        containerColor = personColor(colorHex, seed),
        initialColor = Color.White,
    )
}

/**
 * "send to": pick people, keep the moment or send the whole thing, a note,
 * a reaction. it says who it went to, and who couldn't see it.
 */
@Composable
fun ShareSheet(
    api: PlayerApiClient,
    item: ShareItem,
    atSeconds: Double? = null,
    onDismiss: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var people by remember { mutableStateOf<List<SocialPerson>?>(null) }
    var picked by remember { mutableStateOf(setOf<Int>()) }
    var keepMoment by remember { mutableStateOf(atSeconds != null) }
    var note by remember { mutableStateOf("") }
    var emoji by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var skippedNote by remember { mutableStateOf<String?>(null) }
    val home = SocialHub.home
    LaunchedEffect(Unit) {
        SocialHub.ensure(api)
        people = (api.fetchSharePeople() as? MusicApiResult.Success)?.data.orEmpty()
    }
    // a tv: the remote starts on the first person (Close when there's nobody),
    // never on the dimmed backdrop. the backdrop and the card used to be
    // clickable, so focusable: the first arrow landed on the backdrop, which has
    // nothing beside it, and every arrow after went nowhere (Dec 16)
    val firstPerson = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    var sheetHasFocus by remember { mutableStateOf(false) }
    var closeHasFocus by remember { mutableStateOf(false) }
    val loaded = people != null
    LaunchedEffect(isTv, loaded) {
        if (!isTv || !loaded) return@LaunchedEffect
        val target = if (people.isNullOrEmpty()) closeFocus else firstPerson
        focusWhenAttached(target) { !ShareFocus.shouldTakeFirst(sheetHasFocus, closeHasFocus) }
    }
    LaunchedEffect(done) {
        if (done != null) {
            delay(if (skippedNote != null) 2600 else 1300)
            onDismiss()
        }
    }
    // decorFitsSystemWindows off: the dialog gets the bars' insets, so the Send button
    // clears the navigation bar and the keyboard (navigationBarsPadding, imePadding)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                // a tap outside closes it; the remote never stops here
                .focusProperties { canFocus = false }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() },
            contentAlignment = if (isTv) Alignment.Center else Alignment.BottomCenter,
        ) {
            Column(
                modifier = Modifier
                    .then(if (isTv) Modifier.widthIn(max = 720.dp) else Modifier.fillMaxWidth())
                    .clip(if (isTv) RoundedCornerShape(28.dp) else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF1B1B25), Color(0xFF0E0E14))))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), if (isTv) RoundedCornerShape(28.dp) else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .focusProperties { canFocus = false }
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .onFocusChanged { sheetHasFocus = it.hasFocus }
                    .navigationBarsPadding()
                    .imePadding()
                    .heightIn(max = if (isTv) 640.dp else 760.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 18.dp),
            ) {
                if (!isTv) {
                    Box(Modifier.align(Alignment.CenterHorizontally).size(width = 40.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.25f)))
                    Spacer(Modifier.height(14.dp))
                }
                // what's being sent
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val art = api.artwork.resolve(item.artwork) ?: item.artwork
                    Box(
                        Modifier.size(width = 52.dp, height = 74.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.06f)),
                    ) {
                        if (art != null) {
                            AsyncImage(
                                model = art, imageLoader = LocalSoulSyncImageLoader.current, contentDescription = null,
                                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Send", color = SoulSyncColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
                        Text(item.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        item.subtitle?.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = SoulSyncColors.TextSoft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Box(
                        Modifier.focusRequester(closeFocus).onFocusChanged { closeHasFocus = it.isFocused }
                            .size(if (isTv) 44.dp else 36.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)).dpadFocusable(CircleShape).clickable { onDismiss() },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(18.dp)) }
                }
                if (atSeconds != null) {
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MomentChoice(
                            label = "From ${formatMoment(atSeconds)}",
                            selected = keepMoment,
                            icon = true,
                        ) { keepMoment = true }
                        MomentChoice(label = "From the start", selected = !keepMoment, icon = false) { keepMoment = false }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text("To", color = SoulSyncColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
                Spacer(Modifier.height(10.dp))
                val list = people
                when {
                    list == null -> Box(Modifier.fillMaxWidth().height(84.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = SoulSyncColors.AccentLight, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    }
                    list.isEmpty() -> Text(
                        "There's nobody else on this server yet. Add a profile for someone and you can send them things.",
                        color = SoulSyncColors.TextSoft, fontSize = 14.sp,
                    )
                    else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(list, key = { _, it -> it.id }) { i, p ->
                            PersonChoice(api, p, p.id in picked, if (i == 0) firstPerson else null) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                picked = if (p.id in picked) picked - p.id else picked + p.id
                            }
                        }
                    }
                }
                if (home?.capped != true) {
                    Spacer(Modifier.height(16.dp))
                    NoteField(note, onChange = { note = it.take(280) }, isTv = isTv)
                }
                Spacer(Modifier.height(16.dp))
                Text("Add a reaction", color = SoulSyncColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
                Spacer(Modifier.height(8.dp))
                ReactionTray(
                    onPick = { e -> emoji = if (emoji == e.id) null else e.id },
                    selected = emoji,
                    emojiSize = if (isTv) 38.dp else 32.dp,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
                error?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, color = SoulSyncColors.Danger, fontSize = 13.sp)
                }
                Spacer(Modifier.height(18.dp))
                val names = list?.filter { it.id in picked }?.mapNotNull { it.name }.orEmpty()
                SendButton(
                    label = when {
                        done != null -> done!!
                        names.isEmpty() -> "Pick someone"
                        names.size == 1 -> "Send to ${names[0]}"
                        names.size == 2 -> "Send to ${names[0]} and ${names[1]}"
                        else -> "Send to ${names.size} people"
                    },
                    enabled = picked.isNotEmpty() && !sending && done == null,
                    sending = sending,
                    done = done != null,
                    emoji = emoji,
                ) {
                    sending = true
                    error = null
                    scope.launch {
                        when (val r = api.sendShare(
                            picked.toList(), item,
                            atSeconds = if (keepMoment) atSeconds else null,
                            message = note, emoji = emoji,
                        )) {
                            is MusicApiResult.Success -> {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                val to = r.data.to
                                done = when (to.size) {
                                    0 -> "Sent"
                                    1 -> "Sent to ${to[0]}"
                                    else -> "Sent to ${to.size} people"
                                }
                                if (r.data.skipped.isNotEmpty()) {
                                    skippedNote = "${r.data.skipped.joinToString(" and ")} can't watch this one, so it didn't go to them."
                                }
                            }
                            is MusicApiResult.Error -> error = r.message
                            else -> error = "Couldn't send it."
                        }
                        sending = false
                    }
                }
                skippedNote?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, color = SoulSyncColors.Warning, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun MomentChoice(label: String, selected: Boolean, icon: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (selected) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.12f), RoundedCornerShape(50))
            .dpadFocusable(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon) Icon(Icons.Default.Schedule, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PersonChoice(api: PlayerApiClient, p: SocialPerson, selected: Boolean, focusRequester: FocusRequester?, onClick: () -> Unit) {
    val lift by animateFloatAsState(
        if (selected) 1.06f else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "personLift",
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .width(72.dp)
            .clip(RoundedCornerShape(16.dp))
            .tvArtFocus(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
    ) {
        Box(Modifier.scale(lift), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(62.dp)
                    .clip(CircleShape)
                    .border(2.5.dp, if (selected) SoulSyncColors.AccentLight else Color.Transparent, CircleShape)
                    .padding(4.dp),
            ) {
                PersonAvatar(p.name, p.avatarColor, p.avatarUrl, p.id, 54.dp, api)
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = selected,
                enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)) + fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomEnd),
            ) {
                Box(
                    Modifier.size(22.dp).clip(CircleShape).background(SoulSyncColors.AccentLight).border(2.dp, Color(0xFF15151D), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Default.Check, contentDescription = null, tint = SoulSyncColors.OnAccent, modifier = Modifier.size(13.dp)) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(p.name ?: "Someone", color = if (selected) Color.White else SoulSyncColors.TextSoft, fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * the note. a tv opens the keyboard only on OK: a field that took the focus
 * as the remote passed through brought up the full-screen keyboard and the
 * arrows went to it
 */
@Composable
private fun NoteField(value: String, onChange: (String) -> Unit, isTv: Boolean = false) {
    var editing by remember { mutableStateOf(!isTv) }
    var fieldHadFocus by remember { mutableStateOf(false) }
    val shell = remember { FocusRequester() }
    val field = remember { FocusRequester() }
    LaunchedEffect(editing) {
        if (isTv && editing) focusWhenAttached(field) { fieldHadFocus }
    }
    val endEditing: () -> Unit = {
        if (isTv) {
            // the box takes the focus before the field stops taking it
            runCatching { shell.requestFocus() }
            editing = false
            fieldHadFocus = false
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
            .then(
                if (isTv) {
                    Modifier.focusRequester(shell).dpadFocusable(RoundedCornerShape(16.dp)).clickable { editing = true }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (value.isEmpty()) Text(if (isTv && !editing) "Say why (optional): press OK to type" else "Say why (optional)", color = SoulSyncColors.TextSecondary, fontSize = 15.sp)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
            cursorBrush = SolidColor(SoulSyncColors.AccentLight),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { endEditing() }),
            maxLines = 4,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(field)
                .focusProperties { canFocus = editing }
                .onFocusChanged {
                    if (it.isFocused) {
                        fieldHadFocus = true
                    } else if (isTv && editing && fieldHadFocus) {
                        // the remote moved on (up or down out of it)
                        editing = false
                        fieldHadFocus = false
                    }
                }
                .then(if (isTv) Modifier else Modifier.dpadFocusable(RoundedCornerShape(12.dp))),
        )
        if (value.length > 200) {
            Text("${280 - value.length}", color = SoulSyncColors.TextSecondary, fontSize = 11.sp, modifier = Modifier.align(Alignment.BottomEnd))
        }
    }
}

@Composable
private fun SendButton(label: String, enabled: Boolean, sending: Boolean, done: Boolean, emoji: String?, onClick: () -> Unit) {
    val glow by animateFloatAsState(if (enabled || done) 1f else 0.35f, label = "sendGlow")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(50))
            .background(
                if (done) Brush.horizontalGradient(listOf(SoulSyncColors.Success, SoulSyncColors.AccentLight))
                else Brush.horizontalGradient(listOf(SoulSyncColors.Accent, SoulSyncColors.AccentLight)),
            )
            .graphicsLayer { alpha = glow }
            .dpadFocusable(RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        when {
            sending -> CircularProgressIndicator(color = SoulSyncColors.OnAccent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            done -> {
                if (emoji != null) AnimatedEmoji(emoji, 28.dp, play = true) else Icon(Icons.Default.Check, contentDescription = null, tint = SoulSyncColors.OnAccent)
                Spacer(Modifier.width(8.dp))
                Text(label, color = SoulSyncColors.OnAccent, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            }
            else -> {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = SoulSyncColors.OnAccent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(label, color = SoulSyncColors.OnAccent, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** a reaction chip on a comment: the emoji and its count; yours is lit */
@Composable
fun ReactionCountChip(id: String, count: Int, mine: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (mine) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.07f))
            .border(1.dp, if (mine) SoulSyncColors.AccentLight.copy(alpha = 0.7f) else Color.Transparent, RoundedCornerShape(50))
            .dpadFocusable(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(start = 6.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedEmoji(id, 18.dp, play = mine)
        Spacer(Modifier.width(4.dp))
        Text("$count", color = if (mine) Color.White else SoulSyncColors.TextSoft, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

/** the line on a title page: "3 people reacted", with what they reacted most */
@Composable
fun SocialActivityLine(moments: Moments?, modifier: Modifier = Modifier) {
    val m = moments ?: return
    if (m.line.isBlank()) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        m.activity.top.take(3).forEachIndexed { i, e ->
            AnimatedEmoji(e, 20.dp, play = true, modifier = Modifier.offset(x = (-6 * i).dp))
        }
        Spacer(Modifier.width(if (m.activity.top.isEmpty()) 0.dp else 2.dp))
        Text(m.line, color = SoulSyncColors.TextSoft, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

internal fun ageOf(epochSeconds: Double): String {
    val ago = (System.currentTimeMillis() / 1000.0 - epochSeconds).coerceAtLeast(0.0)
    return when {
        ago < 60 -> "just now"
        ago < 3600 -> "${(ago / 60).toInt()}m ago"
        ago < 86400 -> "${(ago / 3600).toInt()}h ago"
        ago < 86400 * 7 -> "${(ago / 86400).toInt()}d ago"
        else -> java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault()).format(java.util.Date((epochSeconds * 1000).toLong()))
    }
}

@Suppress("unused")
private fun Offset.toInt() = IntOffset(x.roundToInt(), y.roundToInt())


// ── settings: reactions and sharing ─────────────────────────────────────────

/** whose reactions float up while you watch, and whether a sender hears you watched */
@Composable
fun SocialSettingsCard(api: PlayerApiClient, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { SocialHub.refresh(api) }
    val home = SocialHub.home ?: return
    if (!home.enabled) return
    SettingsCard(
        icon = androidx.compose.material.icons.Icons.Outlined.AddReaction,
        title = "Reactions and sharing",
        scopeBadge = "ALL SCREENS",
        subtitle = "What people on this server see of each other.",
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text("Reactions while watching", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Others' reactions float up at the moment they made them, and the busy moments show on the seek bar.",
                color = SoulSyncColors.TextSecondary, fontSize = 13.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("everyone" to "Everyone's", "mine" to "Only mine", "off" to "Off").forEach { (key, label) ->
                    MomentChoicePublic(label, home.prefs.see == key) {
                        SocialHub.setSee(key)
                        scope.launch { if (api.saveSocialPrefs(see = key) is MusicApiResult.Success) onSaved() }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        SettingsDivider()
        SettingsToggleRow(
            label = "Let people know when I've watched what they sent",
            help = "When you play through something someone sent you, they get a note saying so.",
            checked = home.prefs.tellSender,
            onCheckedChange = { on ->
                SocialHub.setTellSender(on)
                scope.launch { if (api.saveSocialPrefs(tellSender = on) is MusicApiResult.Success) onSaved() }
            },
        )
        SettingsDivider()
        SettingsToggleRow(
            label = "Ask me to rate what I finish",
            help = "A small card after a film, an episode, a book or an album. Never in the way.",
            checked = home.prefs.ratePrompt,
            onCheckedChange = { on ->
                SocialHub.setRatePrompt(on)
                scope.launch { if (api.saveSocialPrefs(ratePrompt = on) is MusicApiResult.Success) onSaved() }
            },
        )
        SettingsDivider()
        Text(
            SocialEmojis.ATTRIBUTION,
            color = SoulSyncColors.TextSecondary, fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

@Composable
internal fun MomentChoicePublic(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (selected) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.12f), RoundedCornerShape(50))
            .dpadFocusable(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
