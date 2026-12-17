package net.ssync.app.player

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.storage.KeystoreServerVault
import kotlin.math.pow

// the tv player's React panel and the focus rules React and Send share. its
// own file: VideoPlayerOverlay sits near the shield's compiler limit

/** the React and Send pills' focus, so closing either one puts the remote back on its pill */
@Stable
internal class SocialPillFocus {
    val react = FocusRequester()
    val send = FocusRequester()

    /** the first of [targets] that's on screen takes the focus */
    fun restore(vararg targets: FocusRequester) {
        for (t in targets) if (runCatching { t.requestFocus() }.isSuccess) return
    }
}

/**
 * asks [target] for the focus once it's attached: a frame first (a requester
 * asked before its node is placed throws or doesn't hold), then a few more
 * tries. stops as soon as [settled] says the focus is where it belongs, so a
 * move the remote made in the meantime is never taken back
 */
internal suspend fun focusWhenAttached(target: FocusRequester, settled: () -> Boolean) {
    repeat(8) {
        withFrameNanos { }
        if (settled()) return
        runCatching { target.requestFocus() }
        delay(60L)
    }
}

/** where the Send sheet's focus starts on a tv */
internal object ShareFocus {
    /**
     * the people arrived: the first person takes the focus, unless the remote
     * already moved somewhere in the sheet other than Close (where it waits
     * while the list loads)
     */
    fun shouldTakeFirst(sheetHasFocus: Boolean, closeHasFocus: Boolean): Boolean = !sheetHasFocus || closeHasFocus
}

/**
 * the reactions this profile uses, most first: how often, fading over a
 * couple of weeks, so this month's favourite beats last year's. the rest
 * follow in the server's order. kept on the device, per profile
 */
internal object ReactionUsage {
    data class Use(val count: Int, val lastMs: Long)

    private const val PREFS = "soulsync_reactions"
    private const val HALF_LIFE_DAYS = 14.0
    private const val DAY_MS = 86_400_000.0

    fun parse(raw: String?): Map<String, Use> = raw.orEmpty().split(';').mapNotNull { part ->
        val bits = part.split(':')
        if (bits.size != 3 || bits[0].isBlank()) return@mapNotNull null
        val n = bits[1].toIntOrNull() ?: return@mapNotNull null
        val t = bits[2].toLongOrNull() ?: return@mapNotNull null
        bits[0] to Use(n, t)
    }.toMap()

    fun format(uses: Map<String, Use>): String = uses.entries.joinToString(";") { "${it.key}:${it.value.count}:${it.value.lastMs}" }

    fun bump(uses: Map<String, Use>, id: String, nowMs: Long): Map<String, Use> {
        val old = uses[id]
        return uses + (id to Use((old?.count ?: 0) + 1, nowMs))
    }

    fun score(use: Use, nowMs: Long): Double {
        val days = ((nowMs - use.lastMs).coerceAtLeast(0L)) / DAY_MS
        return use.count * 0.5.pow(days / HALF_LIFE_DAYS)
    }

    /** [all] reordered: the used ones by score (the latest first on a tie), then the rest as they were */
    fun order(all: List<SocialEmoji>, uses: Map<String, Use>, nowMs: Long): List<SocialEmoji> {
        val used = all.filter { (uses[it.id]?.count ?: 0) > 0 }
            .sortedWith(compareByDescending<SocialEmoji> { score(uses.getValue(it.id), nowMs) }.thenByDescending { uses.getValue(it.id).lastMs })
        return used + all.filter { it !in used }
    }

    private fun key(profile: String) = "uses_" + profile.ifBlank { "device" }

    fun load(context: Context, profile: String): Map<String, Use> =
        parse(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key(profile), null))

    fun save(context: Context, profile: String, uses: Map<String, Use>) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(key(profile), format(uses)).apply()
    }
}

/** this profile's reaction use, read once, written as it picks */
@Stable
internal class ReactionUsageState(private val context: Context) {
    var uses by mutableStateOf<Map<String, ReactionUsage.Use>>(emptyMap())
        private set
    /** true once read: an order made before that is remade */
    var loaded by mutableStateOf(false)
        private set
    private var profile = ""

    suspend fun load() {
        val loaded = withContext(Dispatchers.IO) {
            val p = runCatching { KeystoreServerVault(context.applicationContext).load()?.profileId }.getOrNull().orEmpty()
            p to ReactionUsage.load(context, p)
        }
        profile = loaded.first
        uses = loaded.second + uses
        this.loaded = true
    }

    fun order(): List<SocialEmoji> = ReactionUsage.order(SocialEmojis.offered(SocialHub.home?.reactions), uses, System.currentTimeMillis())

    fun record(id: String) {
        uses = ReactionUsage.bump(uses, id, System.currentTimeMillis())
        ReactionUsage.save(context, profile, uses)
    }
}

@Composable
internal fun rememberReactionUsage(): ReactionUsageState {
    val context = LocalContext.current
    val state = remember { ReactionUsageState(context.applicationContext) }
    LaunchedEffect(state) { state.load() }
    return state
}

/** nine across: two rows hold all eighteen, and the panel clears the controls under it */
internal const val TV_REACTION_COLUMNS = 9

/**
 * the tv's React panel: every reaction in a grid big enough to read from the
 * couch, yours most used first. the remote starts on the first and can't
 * wander out of it (the player behind keeps still); OK sends at the moment
 * playing, and the header says so. Back closes it (the player's BackHandler)
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvReactionPanel(
    order: List<SocialEmoji>,
    positionMs: () -> Long,
    onPick: (SocialEmoji) -> Unit,
    modifier: Modifier = Modifier,
) {
    val first = remember { FocusRequester() }
    var panelHasFocus by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf<SocialEmoji?>(null) }
    var sent by remember { mutableStateOf<SocialEmoji?>(null) }
    var sentKey by remember { mutableIntStateOf(0) }
    var at by remember { mutableStateOf(formatMoment(positionMs() / 1000.0)) }
    LaunchedEffect(Unit) { focusWhenAttached(first) { panelHasFocus } }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500L)
            at = formatMoment(positionMs() / 1000.0)
        }
    }
    LaunchedEffect(sentKey) {
        if (sentKey > 0) {
            delay(1_600L)
            sent = null
        }
    }
    // the first row plays once as the panel opens, a beat apart
    var wave by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { wave++ }
    val shape = RoundedCornerShape(30.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xEB1C1C26), Color(0xF50E0E14))))
            .border(1.dp, Color.White.copy(alpha = 0.14f), shape)
            .onFocusChanged { panelHasFocus = it.hasFocus }
            // the remote stays in the panel: past an edge is nowhere, not the controls behind
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .padding(horizontal = 22.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TvReactionHeader(focused = focused, sent = sent, at = at)
        Spacer(Modifier.height(12.dp))
        order.chunked(TV_REACTION_COLUMNS).forEachIndexed { row, emojis ->
            if (row > 0) Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                emojis.forEachIndexed { col, e ->
                    TvReactionCell(
                        emoji = e,
                        playDelayMs = if (row == 0) 70L * col else -1L,
                        wave = wave,
                        sentKey = if (sent?.id == e.id) sentKey else 0,
                        focusRequester = if (row == 0 && col == 0) first else null,
                        onFocused = { focused = e },
                        onPick = {
                            sent = e
                            sentKey++
                            onPick(e)
                        },
                    )
                }
            }
        }
    }
}

/** the focused reaction's name, "Sent" for a moment after OK, and the moment it lands at */
@Composable
private fun TvReactionHeader(focused: SocialEmoji?, sent: SocialEmoji?, at: String) {
    Row(Modifier.width((TV_REACTION_COLUMNS * 78 - 10).dp), verticalAlignment = Alignment.CenterVertically) {
        AnimatedContent(
            targetState = sent?.let { "sent:" + it.id } ?: ("name:" + (focused?.label ?: "React")),
            transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
            label = "reactHeader",
            modifier = Modifier.weight(1f),
        ) { state ->
            if (state.startsWith("sent:")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(24.dp).clip(RoundedCornerShape(50)).background(SoulSyncColors.Success),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp)) }
                    Spacer(Modifier.width(10.dp))
                    Text("Sent", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                }
            } else {
                Text(state.removePrefix("name:"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            }
        }
        Text("at $at", color = SoulSyncColors.TextSoft, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** one reaction: a big tile, ringed white and lifted while the remote is on it */
@Composable
private fun TvReactionCell(
    emoji: SocialEmoji,
    /** the opening wave's delay, or -1: not in it */
    playDelayMs: Long,
    wave: Int,
    /** changes each time this one is sent: it pops */
    sentKey: Int,
    focusRequester: FocusRequester?,
    onFocused: () -> Unit,
    onPick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val isFocused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val lift by animateFloatAsState(
        targetValue = when {
            pressed -> 0.94f
            isFocused -> 1.16f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "tvReactionLift",
    )
    val pop = remember { Animatable(1f) }
    LaunchedEffect(sentKey) {
        if (sentKey > 0) {
            pop.snapTo(1.25f)
            pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
        }
    }
    var played by remember { mutableIntStateOf(0) }
    LaunchedEffect(wave) {
        if (playDelayMs >= 0 && wave > 0) {
            delay(playDelayMs)
            played++
        }
    }
    LaunchedEffect(isFocused) { if (isFocused) onFocused() }
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .size(68.dp)
            .graphicsLayer {
                scaleX = lift * pop.value
                scaleY = lift * pop.value
            }
            .clip(shape)
            .background(if (isFocused) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f))
            .border(if (isFocused) 3.dp else 1.dp, if (isFocused) Color.White else Color.White.copy(alpha = 0.08f), shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onPick),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedEmoji(
            id = emoji.id,
            size = 46.dp,
            play = isFocused || played % 2 == 1 || sentKey > 0,
            loop = isFocused,
        )
    }
}
