package net.ssync.app.player.skins

import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.PlayerVolume
import net.ssync.player.PlayerVolumes

// what makes a skin that is the whole player work with a remote. on a phone none of it does anything

/** where the remote starts: the play key */
internal val LocalPlayKey = staticCompositionLocalOf<FocusRequester?> { null }

@Composable
internal fun Modifier.playKey(): Modifier = LocalPlayKey.current?.let { focusRequester(it) } ?: this

internal val OK = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

/**
 * a knob or a slider for a remote. [grabs]: OK takes hold of it, then the arrows
 * turn it, and OK or Back lets go. so the arrows still get past it. without
 * that left and right move it.
 */
@Composable
internal fun Modifier.remote(grabs: Boolean, onHeld: (Boolean) -> Unit = {}, onStep: (Int) -> Unit): Modifier {
    if (!LocalIsTv.current) return this
    val step by rememberUpdatedState(onStep)
    val hold by rememberUpdatedState(onHeld)
    var held by remember { mutableStateOf(false) }
    fun hold(on: Boolean) { if (held != on) { held = on; hold.invoke(on) } }
    return onFocusChanged { if (!it.isFocused) hold(false) }
        .onKeyEvent { ev ->
            val down = ev.type == KeyEventType.KeyDown
            val times = ev.nativeKeyEvent.repeatCount
            val by = if (times > 12) 3 else 1
            when {
                grabs && ev.key in OK -> { if (down && times == 0) hold(!held); true }
                grabs && held && ev.key == Key.Back -> { if (!down) hold(false); true }
                grabs && !held -> false
                ev.key == Key.DirectionRight || grabs && ev.key == Key.DirectionUp -> { if (down) step(by); true }
                ev.key == Key.DirectionLeft || grabs && ev.key == Key.DirectionDown -> { if (down) step(-by); true }
                else -> false
            }
        }
        .focusable()
}

/**
 * something long with nothing in it to stand on, like words without times: up and
 * down turn its pages, and past its ends they go on. put it before a focusable
 */
@Composable
internal fun Modifier.pages(by: ScrollableState): Modifier {
    if (!LocalIsTv.current) return this
    val scope = rememberCoroutineScope()
    var tall by remember { mutableIntStateOf(0) }
    return onSizeChanged { tall = it.height }.onKeyEvent { ev ->
        val way = when (ev.key) {
            Key.DirectionDown -> if (by.canScrollForward) 1 else return@onKeyEvent false
            Key.DirectionUp -> if (by.canScrollBackward) -1 else return@onKeyEvent false
            else -> return@onKeyEvent false
        }
        // a bit of the last page stays, to read on from
        if (ev.type == KeyEventType.KeyDown) scope.launch { by.animateScrollBy(way * tall * 0.7f) }
        true
    }
}

/** the same, and a stop for the remote itself when there's more than fits */
@Composable
internal fun Modifier.pagedStop(by: ScrollableState): Modifier =
    if (!LocalIsTv.current) this
    else pages(by).focusProperties { canFocus = by.canScrollForward || by.canScrollBackward }.focusable()

/** a menu or a window that opens takes the remote, and keeps it until it closes */
@Composable
internal fun Modifier.takesRemote(): Modifier {
    if (!LocalIsTv.current) return this
    val me = remember { FocusRequester() }
    var here by remember { mutableStateOf(false) }
    LaunchedEffect(me) {
        repeat(10) {
            withFrameNanos { }
            if (!here) runCatching { me.requestFocus() }
        }
    }
    return onFocusChanged { here = it.hasFocus }.focusRequester(me).staysIn()
}

/**
 * the arrows look for the next button in here only. without it they find ones on
 * the page behind, and nobody sees where the remote is
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.staysIn(): Modifier =
    if (!LocalIsTv.current) this
    // Enter: somebody asked for the focus by name, that goes through
    else focusProperties { exit = { if (it == FocusDirection.Enter) FocusRequester.Default else FocusRequester.Cancel } }.focusGroup()

/**
 * the remote is never on nothing. what it stood on can go away under it (a line of the
 * last song's words), and then no key did anything any more: it goes back to [home].
 * not while it isn't [mine]: the page is closing, or something else lies over it
 */
@Composable
internal fun Modifier.neverLost(home: FocusRequester, mine: Boolean): Modifier {
    if (!LocalIsTv.current) return this
    var here by remember { mutableStateOf(true) }
    LaunchedEffect(here, mine, home) {
        if (here || !mine) return@LaunchedEffect
        // what opens takes the remote itself, a few frames later
        repeat(10) {
            repeat(20) { withFrameNanos { } }
            runCatching { home.requestFocus() }
        }
    }
    return onFocusChanged { here = it.hasFocus }
}

/** left and right stay in a line of choices: past its end they'd jump to a button somewhere above it */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.ownLine(): Modifier =
    if (!LocalIsTv.current) this
    else focusProperties { exit = { if (it == FocusDirection.Left || it == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default } }.focusGroup()

/** a mark round whatever the remote is on, drawn over all of it */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.marked(mark: DrawScope.(Rect) -> Unit): Modifier {
    if (!LocalIsTv.current) return this
    var whole by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
    var at by remember { mutableStateOf<Rect?>(null) }
    // a menu that closes takes what the remote stood on with it, and no new bounds are told. when
    // it scrolls not even that the remote is gone: its mark stayed, over the small picture on the
    // skins page too. so what it goes round has to be there still
    val stood = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return onFocusChanged { if (!it.hasFocus) at = null }
        .onGloballyPositioned { whole = it; if (stood[0]?.isAttached != true) at = null }
        .onFocusedBoundsChanged { on ->
            stood[0] = on
            at = whole?.takeIf { it.isAttached && on != null && on.isAttached }?.localBoundingBoxOf(on!!)
        }
        .drawWithContent {
            drawContent()
            at?.takeIf { stood[0]?.isAttached == true && it.width > 0f && it.height > 0f }?.let { mark(it) }
        }
}

/**
 * the volume a knob turns: the phone's own. a tv's remote has that one already,
 * and often nobody else can change it, so there it's the player's
 */
internal class Loud(context: Context, tv: Boolean) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val own: PlayerVolume? = if (tv || audio.isVolumeFixed) PlayerVolumes.music(context) else null

    fun now(): Float = own?.let { (it.percent.value / 100f).coerceIn(0f, 1f) }
        ?: (audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1))

    /** a phone that won't have its volume changed (do not disturb) keeps it */
    fun turn(to: Float) {
        if (own != null) { own.set((to * 100).roundToInt()); return }
        val step = (to * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt()
        if (step != audio.getStreamVolume(AudioManager.STREAM_MUSIC)) runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0) }
    }
}

@Composable
internal fun rememberLoud(): Loud {
    val context = LocalContext.current.applicationContext
    val tv = LocalIsTv.current
    return remember(context, tv) { Loud(context, tv) }
}

/** back on the play key, or on [to], when nothing lies on top of the player any more. [again]: also when this changed */
@Composable
internal fun PlayKeyAgain(open: Boolean, live: Boolean, again: Any? = null, to: () -> FocusRequester? = { null }) {
    val play = LocalPlayKey.current ?: return
    LaunchedEffect(open, live, again) {
        if (!live || open) return@LaunchedEffect
        repeat(3) { withFrameNanos { } }
        runCatching { (to() ?: play).requestFocus() }
    }
}

/** a tap here closes what's open, or goes no further. a remote has Back for that, and never stands on it */
@Composable
internal fun Modifier.tapOnly(label: String? = null, onClick: () -> Unit = {}): Modifier =
    if (LocalIsTv.current) this else clickable(remember { MutableInteractionSource() }, null, onClickLabel = label, onClick = onClick)
