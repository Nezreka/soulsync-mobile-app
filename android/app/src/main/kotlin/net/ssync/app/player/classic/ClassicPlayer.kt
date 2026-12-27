package net.ssync.app.player.classic

import android.content.Context
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.formatTimeMs
import net.ssync.app.player.skins.rememberFeel
import net.ssync.player.AudioSpectrumBus
import net.ssync.player.classic.ClassicBars
import net.ssync.player.classic.ClassicMap
import net.ssync.player.classic.ClassicText
import net.ssync.player.classic.Key
import net.ssync.player.classic.Spot
import net.ssync.player.classic.Toggle
import net.ssync.player.eq.MusicEqualizer

/** what the classic player is told about the song, and where its keys lead */
internal class ClassicSong(
    val title: String,
    val artist: String,
    val positionMs: Long,
    val durationMs: Long,
    val kbps: Int?,
    val khz: Int?,
    /** a book or a podcast: nothing to shuffle or repeat */
    val spoken: Boolean,
    val onMore: () -> Unit,
    val onEqualizer: () -> Unit,
    val onVisuals: () -> Unit,
    /** back to the player the phone has upright */
    val onLeave: () -> Unit,
    val onClose: () -> Unit,
)

/** beside it, over its right half */
private enum class Beside { QUEUE, SKINS }

/**
 * the player of 1998 on a phone that lies on its side: 275 x 116, one picture
 * after another out of a skin, every key where it was. a skin made for winamp 2
 * goes on it as it is.
 */
@Composable
internal fun ClassicPlayer(coordinator: PlaybackCoordinator, song: ClassicSong, skin: String, still: Boolean, queue: @Composable () -> Unit) {
    val context = LocalContext.current
    val look by produceState<ClassicLook?>(null, skin, ClassicShelf.changed) { value = ClassicShelf.look(context, skin) }
    var beside by remember { mutableStateOf<Beside?>(null) }
    BackHandler(beside != null) { beside = null }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))) {
        look?.let { Deck(it, coordinator, song, still, queueOpen = beside == Beside.QUEUE) { beside = if (beside == it) null else it } }
        beside?.let { open ->
            Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume(); beside = null } })
            Box(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.5f).widthIn(max = 460.dp).background(Color(0xF7101118))
                    .pointerInput(Unit) { awaitEachGesture { awaitFirstDown() } }.displayCutoutPadding(),
            ) { if (open == Beside.QUEUE) queue() else ClassicSkins(skin) { beside = null } }
        }
    }
}

@Composable
private fun Deck(look: ClassicLook, c: PlaybackCoordinator, song: ClassicSong, still: Boolean, queueOpen: Boolean, open: (Beside) -> Unit) {
    val context = LocalContext.current
    val feel = rememberFeel()
    val eq = remember { MusicEqualizer.of(context) }
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var held by remember { mutableStateOf<Any?>(null) }
    var at by remember { mutableFloatStateOf(0f) }
    var stopped by remember { mutableStateOf(false) }
    var left by remember { mutableStateOf(false) }
    var screen by remember { mutableStateOf(ClassicScreen.BARS) }
    var says by remember { mutableStateOf<String?>(null) }
    if (c.isPlaying) stopped = false

    // the phone's own volume keys turn the slider too
    var volume by remember { mutableFloatStateOf(loud(audio)) }
    LaunchedEffect(Unit) { while (true) { if (held != Slider.VOLUME) volume = loud(audio); delay(400) } }
    LaunchedEffect(says, held) { if (says != null && held == null) { delay(1_400); says = null } }

    val seen = remember { Seen() }
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(c.isPlaying, screen) {
        var last = 0L
        while (screen != ClassicScreen.NOTHING) {
            // thirty a second is plenty for bars of fifteen steps, a phone may offer 120
            withFrameNanos { now ->
                if (now - last < 30_000_000L) return@withFrameNanos
                seen.step(c.isPlaying, now, if (last == 0L) 0.016f else (now - last) / 1e9f)
                last = now
                frame++
            }
            if (!c.isPlaying && seen.bars.still) break
        }
    }

    val line = says ?: listOf(song.artist, song.title).filter { it.isNotBlank() }.joinToString(" - ") + if (song.durationMs > 0L) " (${formatTimeMs(song.durationMs)})" else ""
    val fonts = LocalFontFamilyResolver.current
    val written = remember(line, fonts) {
        if (ClassicText.fits(line)) null else TextMeasurer(fonts, Density(1f), LayoutDirection.Ltr).measure(line, TextStyle(fontSize = 9.sp, fontWeight = FontWeight.Medium, textMotion = TextMotion.Animated), softWrap = false, maxLines = 1)
    }
    var moved by remember(line) { mutableIntStateOf(0) }
    val long = written?.let { it.size.width > ClassicMap.NAME.w } ?: (line.length * ClassicText.W > ClassicMap.NAME.w)
    LaunchedEffect(line, long, still) {
        if (!long || still) return@LaunchedEffect
        delay(2_000)
        while (true) { moved++; delay(220) }
    }
    var dark by remember { mutableStateOf(false) }
    val paused = !c.isPlaying && !stopped
    LaunchedEffect(paused, still) {
        dark = false
        while (paused && !still) { delay(1_000); dark = !dark }
    }

    val book by eq.book.collectAsState()
    val output by eq.output.collectAsState()
    val set = book.of(output)
    val balance = if (held == Slider.BALANCE) at * 2 - 1 else set.effects.balance / 100f
    val place = if (song.durationMs <= 0L) null else if (held == Slider.PLACE) at else (song.positionMs.toFloat() / song.durationMs).coerceIn(0f, 1f)

    fun press(k: Key) = when (k) {
        Key.PREVIOUS -> c.skipPrevious()
        // already playing: from the top, as it always did
        Key.PLAY -> if (c.isPlaying) c.seekTo(0L) else { stopped = false; c.togglePlayPause() }
        Key.PAUSE -> if (!stopped) c.togglePlayPause() else Unit
        Key.STOP -> { if (c.isPlaying) c.togglePlayPause(); c.seekTo(0L); stopped = true }
        Key.NEXT -> c.skipNext()
        Key.OPEN, Key.ABOUT -> open(Beside.SKINS)
        Key.MENU -> song.onMore()
        Key.SMALL -> song.onClose()
        Key.SHADE -> song.onVisuals()
        Key.CLOSE -> song.onLeave()
    }
    fun flip(t: Toggle) = when (t) {
        Toggle.SHUFFLE -> if (!song.spoken) { c.toggleShuffle(); says = if (c.shuffleEnabled) "Shuffle on" else "Shuffle off" } else says = "Not for this one"
        Toggle.REPEAT -> if (!song.spoken) {
            c.cycleRepeatMode()
            says = when (c.repeatMode) { Player.REPEAT_MODE_ONE -> "Repeat this song"; Player.REPEAT_MODE_ALL -> "Repeat all"; else -> "Repeat off" }
        } else says = "Not for this one"
        Toggle.EQUALIZER -> song.onEqualizer()
        Toggle.QUEUE -> open(Beside.QUEUE)
    }
    fun slide(s: Slider, to: Float, done: Boolean) {
        // the middle is easy to hit
        at = if (s == Slider.BALANCE && kotlin.math.abs(to - 0.5f) < 0.07f) 0.5f else to
        when (s) {
            Slider.PLACE -> {
                val ms = (at * song.durationMs).toLong()
                says = "Seek to: ${formatTimeMs(ms)}/${formatTimeMs(song.durationMs)} (${(at * 100).roundToInt()}%)"
                if (done && song.durationMs > 0L) { stopped = false; c.seekTo(ms) }
            }
            Slider.VOLUME -> {
                volume = at
                turn(audio, at)
                says = "Volume: ${(at * 100).roundToInt()}%"
            }
            Slider.BALANCE -> {
                val side = (at * 200 - 100).roundToInt()
                eq.set(kept = done) { it.copy(effects = it.effects.copy(balance = side)) }
                says = if (side == 0) "Balance: center" else "Balance: ${kotlin.math.abs(side)}% ${if (side < 0) "left" else "right"}"
            }
        }
    }

    val on = buildSet {
        if (c.shuffleEnabled && !song.spoken) add(Toggle.SHUFFLE)
        if (c.repeatMode != Player.REPEAT_MODE_OFF && !song.spoken) add(Toggle.REPEAT)
        if (set.on || set.effects.any) add(Toggle.EQUALIZER)
        if (queueOpen) add(Toggle.QUEUE)
    }
    val doing by rememberUpdatedState(Doing(::press, ::flip, ::slide, { left = !left }, { screen = ClassicScreen.entries[(screen.ordinal + 1) % ClassicScreen.entries.size] }, song.durationMs > 0L))

    BoxWithConstraints(Modifier.fillMaxSize().displayCutoutPadding(), contentAlignment = Alignment.Center) {
        val one = min(maxWidth / ClassicMap.WIDTH, maxHeight / ClassicMap.HEIGHT)
        Box(Modifier.size(one * ClassicMap.WIDTH, one * ClassicMap.HEIGHT)) {
            Canvas(
                Modifier.fillMaxSize().pointerInput(Unit) { touch({ doing }, { held }, { held = it; if (it != null) feel.tick() }) },
            ) {
                @Suppress("UNUSED_EXPRESSION") frame   // read here, so only the picture is made again
                drawClassic(
                    look,
                    ClassicFrame(
                        words = line, moved = moved, written = written,
                        seconds = (if (left && song.durationMs > 0L) song.durationMs - song.positionMs else song.positionMs) / 1000,
                        left = left && song.durationMs > 0L,
                        state = if (c.isPlaying) ClassicFrame.State.PLAYING else if (stopped) ClassicFrame.State.STOPPED else ClassicFrame.State.PAUSED,
                        dark = dark, kbps = song.kbps, khz = song.khz, channels = if (stopped) 0 else AudioSpectrumBus.channels,
                        place = place, volume = volume, balance = balance, on = on, held = held, screen = screen, bars = seen.bars, wave = seen.wave,
                    ),
                )
            }
            // for a screen reader, which can't see a picture: a thing for every key
            Key.entries.forEach { k -> if (k != Key.ABOUT) Named(k.spot, one, Modifier.semantics { contentDescription = k.label; role = Role.Button; onClick { press(k); true } }) }
            Toggle.entries.forEach { t -> Named(t.spot, one, Modifier.semantics { contentDescription = t.label; role = Role.Switch; selected = t in on; onClick { flip(t); true } }) }
            Rail(ClassicMap.PLACE, one, "Place in the song", place ?: 0f) { slide(Slider.PLACE, it, true) }
            Rail(ClassicMap.VOLUME, one, "Volume", volume) { slide(Slider.VOLUME, it, true) }
            Rail(ClassicMap.BALANCE, one, "Balance", (balance + 1) / 2) { slide(Slider.BALANCE, it, true) }
        }
    }
}

/** what the last frame said a finger does: the touch below outlives a frame */
private class Doing(
    val press: (Key) -> Unit, val flip: (Toggle) -> Unit, val slide: (Slider, Float, Boolean) -> Unit,
    val clock: () -> Unit, val screen: () -> Unit, val seeks: Boolean,
)

private val SPOTS: List<Pair<Any, Spot>> = Key.entries.map { it to it.spot } + Toggle.entries.map { it to it.spot } +
    listOf(Slider.PLACE to ClassicMap.PLACE, Slider.VOLUME to ClassicMap.VOLUME, Slider.BALANCE to ClassicMap.BALANCE, CLOCK to ClassicMap.CLOCK, SCREEN to ClassicMap.SCREEN)
private const val CLOCK = "clock"
private const val SCREEN = "screen"

/** a key does its thing when it's let go, and not if the finger has left it. a slider goes along */
private suspend fun PointerInputScope.touch(now: () -> Doing, held: () -> Any?, hold: (Any?) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    val one = size.width.toFloat() / ClassicMap.WIDTH
    val on = ClassicMap.under(SPOTS, down.position.x / one, down.position.y / one) ?: return@awaitEachGesture
    if (on == Slider.PLACE && !now().seeks) return@awaitEachGesture
    down.consume()
    val rail = when (on) { Slider.PLACE -> ClassicMap.PLACE to ClassicMap.PLACE_GRIP; Slider.VOLUME -> ClassicMap.VOLUME to ClassicMap.GRIP; Slider.BALANCE -> ClassicMap.BALANCE to ClassicMap.GRIP; else -> null }
    val spot = SPOTS.first { it.first == on }.second
    hold(on)
    var last = down.position
    if (rail != null) now().slide(on as Slider, ClassicMap.along(rail.first, rail.second, last.x / one), false)
    try {
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            last = change.position
            if (!change.pressed) {
                change.consume()
                break
            }
            change.consume()
            if (rail != null) now().slide(on as Slider, ClassicMap.along(rail.first, rail.second, last.x / one), false)
            else on.takeIf { spot.holds(last.x / one, last.y / one, 9f) }.let { if (it != held()) hold(it) }
        }
        if (rail != null) now().slide(on as Slider, ClassicMap.along(rail.first, rail.second, last.x / one), true)
        else if (spot.holds(last.x / one, last.y / one, 9f)) when (on) {
            is Key -> now().press(on)
            is Toggle -> now().flip(on)
            CLOCK -> now().clock()
            SCREEN -> now().screen()
        }
    } finally {
        hold(null)
    }
}

@Composable
private fun Named(spot: Spot, one: androidx.compose.ui.unit.Dp, modifier: Modifier) = Box(Modifier.offset(one * spot.x, one * spot.y).size(one * spot.w, one * spot.h).then(modifier))

@Composable
private fun Rail(spot: Spot, one: androidx.compose.ui.unit.Dp, name: String, at: Float, to: (Float) -> Unit) = Named(
    spot, one,
    Modifier.semantics { contentDescription = name; progressBarRangeInfo = ProgressBarRangeInfo(at.coerceIn(0f, 1f), 0f..1f); setProgress { to(it.coerceIn(0f, 1f)); true } },
)

/** the bars and the wave, from the sound that's playing now. silence is empty, nothing is made up */
private class Seen {
    val bars = ClassicBars()
    val wave = FloatArray(AudioSpectrumBus.WAVE_COUNT)
    private val bands = FloatArray(AudioSpectrumBus.BAND_COUNT)
    private var time = 0f

    fun step(playing: Boolean, now: Long, dt: Float) {
        time += dt
        val live = playing && AudioSpectrumBus.sampleFrame(true, time, dt, bands, wave).isLive
        if (!live) {
            bands.fill(0f)
            wave.fill(0f)
        }
        bars.step(bands, dt.coerceIn(0.001f, 0.1f))
    }
}

internal fun loud(audio: AudioManager): Float = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

/** a phone that won't have its volume changed (do not disturb) keeps it */
internal fun turn(audio: AudioManager, to: Float) {
    val step = (to * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt()
    if (step != audio.getStreamVolume(AudioManager.STREAM_MUSIC)) runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0) }
}
