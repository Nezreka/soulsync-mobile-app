package net.ssync.app.player.rack

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Eject
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import net.ssync.app.player.AUDIO_RESUMABLE
import net.ssync.app.player.AudioQueueEdit
import net.ssync.app.player.PhonePlayer
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.desktop.OldDots
import net.ssync.app.player.desktop.rememberOldFont
import net.ssync.app.player.desktop.sevenBars
import net.ssync.app.player.skins.Held
import net.ssync.app.player.skins.MeterPair
import net.ssync.app.player.skins.SceneArt
import net.ssync.app.player.skins.SkinClock
import net.ssync.app.player.skins.SkinScene
import net.ssync.app.player.skins.playKey
import net.ssync.app.player.skins.rememberFeel
import net.ssync.app.player.skins.rememberLoud
import net.ssync.app.player.skins.remote
import net.ssync.app.player.skins.scrub
import net.ssync.app.player.skins.spoken
import net.ssync.app.player.together.roomHere
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.AudioSpectrumBus
import net.ssync.player.desktop.OldText
import net.ssync.player.eq.EqSetting
import net.ssync.player.eq.EqSliders
import net.ssync.player.eq.MusicEqualizer
import net.ssync.player.fx.Effect

// ── the deck ──

/** the disc behind its window, the display, and the keys */
@Composable
internal fun Deck(c: PlaybackCoordinator, p: PhonePlayer, scene: SkinScene, held: Held, clock: SkinClock, modifier: Modifier, onQueue: () -> Unit) = Plate(modifier) {
    val spoken = p.item.itemType in AUDIO_RESUMABLE
    val room = roomHere() != null
    var says by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            DiscWindow(scene, clock, Modifier.fillMaxHeight().aspectRatio(0.92f, true))
            Display(c, p, scene, held, says, Modifier.weight(1f).fillMaxHeight())
        }
        Row(Modifier.fillMaxWidth().height(38.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            RackKey("Queue", Icons.Default.Eject, Modifier.weight(1f).fillMaxHeight(), onClick = onQueue)
            RackKey("Previous", Icons.Default.SkipPrevious, Modifier.weight(1.2f).fillMaxHeight()) { c.skipPrevious() }
            RackKey(if (c.isPlaying) "Pause" else "Play", if (c.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, Modifier.weight(1.7f).fillMaxHeight().playKey(), on = c.isPlaying) { c.togglePlayPause() }
            RackKey("Next", Icons.Default.SkipNext, Modifier.weight(1.2f).fillMaxHeight()) { c.skipNext() }
            if (spoken) {
                RackKey("Start over", Icons.Default.Replay, Modifier.weight(1f).fillMaxHeight()) { c.startOverAudio() }
                RackKey("Speed", null, Modifier.weight(1f).fillMaxHeight(), print = p.speed) { c.cycleSpeed() }
            } else {
                RackKey("Shuffle", Icons.Default.Shuffle, Modifier.weight(1f).fillMaxHeight(), on = c.shuffleEnabled, faint = room) { c.toggleShuffle() }
                RackKey("Repeat", if (c.repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, Modifier.weight(1f).fillMaxHeight(), on = c.repeatMode != Player.REPEAT_MODE_OFF, faint = room) { c.cycleRepeatMode() }
            }
            RackKey("Display", null, Modifier.weight(1.1f).fillMaxHeight(), print = "DISP") { says = (says + 1) % 4 }
        }
    }
}

/** the cover as the disc, going round behind smoked glass */
@Composable
private fun DiscWindow(scene: SkinScene, clock: SkinClock, modifier: Modifier) = BoxWithConstraints(modifier.well(), contentAlignment = Alignment.Center) {
    val side = minOf(maxWidth, maxHeight) * 0.92f
    Box(Modifier.size(side).graphicsLayer { rotationZ = clock.turned * 80f % 360f }.clip(CircleShape)) { SceneArt(scene, Modifier.fillMaxSize(), maxPx = 480) }
    Canvas(Modifier.size(side)) {
        // light lies on it, and doesn't turn
        rotate(36f) { drawCircle(Brush.sweepGradient(0f to Color.White.copy(alpha = 0.34f), 0.1f to Color.Transparent, 0.5f to Color.White.copy(alpha = 0.26f), 0.6f to Color.Transparent, 0.9f to Color.Transparent, 1f to Color.White.copy(alpha = 0.34f))) }
        drawCircle(Color(0xFFB9BEC6), size.width * 0.15f)
        drawCircle(Color(0xFF1A1C20), size.width * 0.125f)
        drawCircle(Color(0xFF6D727A), size.width * 0.05f)
        drawCircle(Color.White.copy(alpha = 0.35f), size.width / 2 - 1.dp.toPx(), style = Stroke(1.dp.toPx()))
    }
    Canvas(Modifier.fillMaxSize()) { drawRect(Brush.linearGradient(0f to Color.White.copy(alpha = 0.16f), 0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.25f))) }
}

/** black glass let into the plate */
@Composable
private fun Modifier.well(): Modifier {
    val r = LocalRack.current
    return background(Color.Black.copy(alpha = 0.6f), androidx.compose.foundation.shape.RoundedCornerShape(5.dp)).padding(1.5.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp)).background(r.glass)
}

/** the display. which song of how many, how long, and a line that DISP changes */
@Composable
private fun Display(c: PlaybackCoordinator, p: PhonePlayer, scene: SkinScene, held: Held, says: Int, modifier: Modifier) {
    val r = LocalRack.current
    val font = rememberOldFont()
    val at = held.at ?: scene.progress()
    val ms = held.at?.let { (it * p.durationMs).toLong() } ?: p.positionMs
    BoxWithConstraints(modifier.well()) {
        // whole dots of the phone, or a line of letters shimmers as it runs. on
        // a low screen fewer of them, single ones are too small to read
        val low = minOf(constraints.maxWidth, constraints.maxHeight) < 2 * 92
        OldDots(Modifier.fillMaxSize(), dots = if (low) 72 else 92) {
            Column(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 5.dp), verticalArrangement = Arrangement.SpaceBetween) {
                val n = AudioQueueEdit.currentIndex(c.queue, p.item)
                Canvas(Modifier.fillMaxWidth().height(15.dp).semantics { contentDescription = "Track ${n + 1} of ${c.queue.size}, ${OldText.clock(ms)}" }) {
                    val d = 1.dp.toPx()
                    sevenBars("${(n + 1).coerceIn(1, 99)}".padStart(2, ' '), Offset.Zero, d, r.glow)
                    val clock = OldText.clock(ms)
                    val wide = clock.sumOf { if (it == ':') 5.toInt() else 11 } * d
                    sevenBars(clock, Offset(size.width - wide, 0f), d, r.glow)
                }
                val line = when (says) {
                    1 -> p.lyrics.lastOrNull { it.timeMs != null && it.timeMs <= p.positionMs + 250L }?.text?.ifBlank { "~" } ?: "No lyrics for this song"
                    2 -> listOfNotNull(p.facts.quality, p.facts.album, p.facts.year?.toString()).joinToString("   ").ifBlank { "No more is known" }
                    3 -> rememberTime()
                    else -> listOf(scene.title, scene.artist).filter { it.isNotBlank() }.joinToString("  -  ")
                }
                BasicText(
                    line, Modifier.fillMaxWidth().basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1_500, velocity = 26.dp),
                    TextStyle(color = r.glow, fontSize = 16.sp, fontFamily = font, platformStyle = PlatformTextStyle(includeFontPadding = false)), maxLines = 1, softWrap = false,
                )
                Lamps(c, p, font)
                Box(Modifier.fillMaxWidth().height(9.dp).scrub(scene, held).spoken(scene, at), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxWidth().height(5.dp)) {
                        val d = 1.dp.toPx()
                        val cells = (size.width / (4 * d)).toInt()
                        for (i in 0 until cells) drawRect(if (i <= at * (cells - 1)) r.glow else r.glow.copy(alpha = 0.14f), Offset(i * 4 * d, 0f), Size(3 * d, size.height))
                    }
                }
            }
        }
    }
}

/** small words that light up. shorter ones where all three don't fit */
@Composable
private fun Lamps(c: PlaybackCoordinator, p: PhonePlayer, font: FontFamily) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val r = LocalRack.current
    val room = maxWidth >= 122.dp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        for ((word, on) in listOf("LOSSLESS" to p.facts.lossless, (if (room) "LIKED" else "LIKE") to p.liked, (if (room) "SLEEP" else "ZZZ") to (p.sleep != null))) {
            BasicText(
                word, style = TextStyle(color = if (on) r.warn else r.glow.copy(alpha = 0.14f), fontSize = 16.sp, fontFamily = font, platformStyle = PlatformTextStyle(includeFontPadding = false)), maxLines = 1,
                modifier = if (word.startsWith("LIKE") && p.onLike != null) Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = if (on) "Take the like back" else "Like it", onClick = p.onLike) else Modifier,
            )
        }
    }
}

@Composable
private fun rememberTime(): String {
    val context = LocalContext.current
    var now by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { while (true) { now = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date()); delay(5_000) } }
    return now
}

// ── the equalizer ──

/** the app's own ten sliders, with the song's loudness beside each */
@Composable
internal fun Equalizer(p: PhonePlayer, playing: Boolean, modifier: Modifier, onOpen: () -> Unit) = Plate(modifier) {
    val r = LocalRack.current
    val eq = MusicEqualizer.of(LocalContext.current)
    val book by eq.book.collectAsState()
    val output by eq.output.collectAsState()
    val setting = book.of(output)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Sliders(eq, setting, playing, Modifier.weight(1f).fillMaxWidth())
        Row(Modifier.fillMaxWidth().height(28.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            RackKey("Equalizer", null, Modifier.width(58.dp).fillMaxHeight(), on = setting.on, print = "EQ") { eq.set { it.copy(on = !it.on) } }
            // the presets, one after the other
            fun next(by: Int) {
                val all = EqSliders.PRESETS
                val now = all.indexOfFirst { it.key == setting.preset && setting.curve == null }
                eq.preset(all[(now + by + all.size) % all.size].key)
            }
            RackKey("Sound before", Icons.Default.SkipPrevious, Modifier.width(34.dp).fillMaxHeight()) { next(-1) }
            Box(Modifier.weight(1f).fillMaxHeight().well(), contentAlignment = Alignment.Center) {
                Print(if (p.casting) "NOT HEARD WHILE CASTING" else if (setting.on) setting.name().uppercase() else "OFF", size = 10f, color = r.glow)
            }
            RackKey("Next sound", Icons.Default.SkipNext, Modifier.width(34.dp).fillMaxHeight()) { next(1) }
            RackKey("Everything about the sound", null, Modifier.width(50.dp).fillMaxHeight(), print = "MORE", onClick = onOpen)
        }
    }
}

@Composable
private fun Sliders(eq: MusicEqualizer, setting: EqSetting, playing: Boolean, modifier: Modifier) {
    val r = LocalRack.current
    val feel = rememberFeel()
    val now by rememberUpdatedState(setting)
    val levels = remember { FloatArray(10) }
    var frame by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        val bands = FloatArray(AudioSpectrumBus.BAND_COUNT)
        val wave = FloatArray(AudioSpectrumBus.WAVE_COUNT)
        var last = 0L
        var time = 0f
        var rest = 0f
        while (playing || rest < 1.2f) withFrameNanos { t ->
            val dt = if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceIn(0.001f, 0.1f)
            last = t
            time += dt
            if (!playing) rest += dt
            val live = playing && AudioSpectrumBus.sampleFrame(true, time, dt, bands, wave).isLive
            for (i in 0 until 10) {
                val from = i * bands.size / 10
                val to = ((i + 1) * bands.size / 10).coerceAtLeast(from + 1)
                var most = 0f
                if (live) for (k in from until to) most = maxOf(most, bands[k])
                levels[i] = maxOf(most, levels[i] - dt * 1.3f)
            }
            frame = time
        }
    }
    val gains = setting.sliders()
    Box(modifier.semantics { contentDescription = "Equalizer sliders"; stateDescription = if (setting.on) setting.name() else "Off" }) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val i = (down.position.x / size.width * 10).toInt().coerceIn(0, 9)
                    fun db(y: Float): Float {
                        val top = TOP.dp.toPx()
                        val low = size.height - LOW.dp.toPx()
                        val v = EqSliders.half((0.5f - ((y - top) / (low - top)).coerceIn(0f, 1f)) * 2 * EqSliders.MOST_DB)
                        return if (kotlin.math.abs(v) < 0.8f) 0f else v
                    }
                    var was = now.sliders()[i]
                    fun to(y: Float) {
                        val v = db(y)
                        if (v == was) return
                        if (v == 0f || (v / 2).toInt() != (was / 2).toInt()) feel.tick()
                        was = v
                        eq.slide(i, v, kept = false)
                    }
                    to(down.position.y)
                    drag(down.id) { it.consume(); to(it.position.y) }
                    eq.keep()
                }
            },
        ) {
            val wide = size.width / 10
            for (i in 0 until 10) slot(r, i * wide, wide, gains[i], setting.on)
        }
        Canvas(Modifier.fillMaxSize()) {
            frame
            val wide = size.width / 10
            for (i in 0 until 10) lamps(r, i * wide + wide * 0.74f, wide * 0.17f, levels[i])
        }
        // a remote has them one by one
        if (LocalIsTv.current) Row(Modifier.fillMaxSize()) {
            EqSliders.LABELS.forEachIndexed { i, name ->
                Box(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = name }.remote(grabs = true, onHeld = { if (!it) eq.keep() }) { by ->
                    eq.slide(i, EqSliders.half((now.sliders()[i] + by).coerceIn(-EqSliders.MOST_DB.toFloat(), EqSliders.MOST_DB.toFloat())), kept = false)
                })
            }
        }
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
            EqSliders.LABELS.forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Print(it.uppercase(), size = 7.5f) } }
        }
    }
}

private const val TOP = 8
private const val LOW = 20

private fun DrawScope.slot(r: RackLook, x: Float, wide: Float, gain: Float, on: Boolean) {
    val d = 1.dp.toPx()
    val top = TOP * d
    val low = size.height - LOW * d
    val c = x + wide * 0.42f
    for (i in 0..6) { val y = top + (low - top) * i / 6; drawRect(r.ink.copy(alpha = if (i == 3) 0.8f else 0.35f), Offset(c - 8 * d, y), Size(16 * d, d * 0.8f)) }
    drawRoundRect(Color.Black.copy(alpha = 0.85f), Offset(c - 1.8f * d, top - 3 * d), Size(3.6f * d, low - top + 6 * d), CornerRadius(2 * d))
    val y = top + (low - top) * (0.5f - gain / EqSliders.MOST_DB / 2)
    val cap = Size(18 * d, 10 * d)
    drawRoundRect(Color.Black.copy(alpha = 0.4f), Offset(c - cap.width / 2, y - cap.height / 2 + 2 * d), cap, CornerRadius(2 * d))
    drawRoundRect(Brush.verticalGradient(listOf(lerp(r.key, Color.White, 0.6f), r.key, lerp(r.key, Color.Black, 0.3f)), y - cap.height / 2, y + cap.height / 2), Offset(c - cap.width / 2, y - cap.height / 2), cap, CornerRadius(2 * d))
    drawRect(if (on) r.glow else r.ink.copy(alpha = 0.6f), Offset(c - cap.width / 2 + 2 * d, y - d * 0.7f), Size(cap.width - 4 * d, 1.4f * d))
}

private fun DrawScope.lamps(r: RackLook, x: Float, wide: Float, level: Float) {
    val d = 1.dp.toPx()
    val top = (TOP - 3) * d
    val low = size.height - (LOW - 3) * d
    val n = ((low - top) / (5 * d)).toInt().coerceAtLeast(4)
    for (i in 0 until n) {
        val lit = i < level * n
        val c = if (i > n * 0.82f) r.warn else r.glow
        drawRect(if (lit) c else Color.Black.copy(alpha = 0.55f), Offset(x, low - (i + 1) * 5 * d), Size(wide, 3.6f * d))
    }
}

// ── the amplifier ──

@Composable
internal fun Amplifier(p: PhonePlayer, scene: SkinScene, clock: SkinClock, modifier: Modifier, onSkins: () -> Unit, onMore: () -> Unit) = Plate(modifier) {
    val r = LocalRack.current
    val audio = rememberLoud()
    val eq = MusicEqualizer.of(LocalContext.current)
    val book by eq.book.collectAsState()
    val output by eq.output.collectAsState()
    val fx = book.of(output).effects
    var loud by remember { mutableFloatStateOf(audio.now()) }
    var held by remember { mutableStateOf(false) }
    // the keys on the phone's side turn it too
    LaunchedEffect(Unit) { while (true) { if (!held) loud = audio.now(); delay(400) } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val big = minOf(maxHeight * 0.52f, maxWidth * 0.36f, 132.dp)
        val small = minOf((maxWidth - big - 10.dp) / 3 * 0.66f, (big - 34.dp) / 2, 46.dp)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(bottom = 8.dp)) { MeterPair(scene, clock, Modifier.fillMaxSize(), r.face, r.mark, r.needle) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                        for ((name, e) in listOf("Bass" to Effect.BASS, "Punch" to Effect.PUNCH, "Air" to Effect.AIR)) Dial(eq, name, e, fx[e], small)
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                        for ((name, e) in listOf("Width" to Effect.WIDTH, "Room" to Effect.ROOM)) Dial(eq, name, e, fx[e], small)
                        RackKnob("Balance", (fx.balance + 100) / 200f, small, middle = true, says = { b -> ((b * 200).roundToInt() - 100).let { if (it == 0) "MIDDLE" else if (it < 0) "L ${-it}" else "R $it" } }, onDone = { eq.keep() }) { b ->
                            eq.set(false) { it.copy(effects = it.effects.copy(balance = (b * 200).roundToInt() - 100)) }
                        }
                    }
                }
                RackKnob("Volume", loud, big, onDone = { held = false }) { v -> held = true; loud = v; audio.turn(v) }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp).height(28.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RackKey("Put the player away", null, Modifier.weight(1f).fillMaxHeight(), on = true, print = "POWER", onClick = p.onDismiss)
                p.onCast?.let { RackKey("Speakers", null, Modifier.weight(1.2f).fillMaxHeight(), on = p.casting, print = "SPEAKERS", onClick = it) }
                RackKey("Skins", null, Modifier.weight(1f).fillMaxHeight(), print = "SKINS", onClick = onSkins)
                RackKey("More", null, Modifier.weight(1f).fillMaxHeight(), print = "MENU", onClick = onMore)
            }
        }
    }
}

@Composable
private fun Dial(eq: MusicEqualizer, name: String, e: Effect, at: Int, side: androidx.compose.ui.unit.Dp) =
    RackKnob(name, at / 100f, side, says = { if (it < 0.005f) "OFF" else "${(it * 100).roundToInt()}" }, onDone = { eq.keep() }) { v -> eq.set(false) { it.copy(effects = it.effects.with(e, (v * 100).roundToInt())) } }
