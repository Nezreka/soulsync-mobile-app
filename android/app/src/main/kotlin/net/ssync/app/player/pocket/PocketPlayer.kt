package net.ssync.app.player.pocket

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.app.player.PhonePlayer
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.desktop.DesktopWays
import net.ssync.app.player.skins.PlayKeyAgain
import net.ssync.app.player.skins.SceneArt
import net.ssync.app.player.skins.SkinLook
import net.ssync.app.player.skins.SkinScene
import net.ssync.app.player.skins.playKey
import net.ssync.app.player.skins.rememberFeel
import net.ssync.app.player.skins.rememberLoud
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.AudioSpectrumBus
import net.ssync.player.desktop.OldColours
import net.ssync.player.desktop.OldSound
import net.ssync.player.pocket.Bricks

/** a skin with the mono font has the old glass of two colours */
private val SkinLook.dots get() = skin.font == "mono"

/**
 * the player as a thing of its own: a glass and a wheel. the wheel goes through
 * your whole library, sets the volume and finds a place in the song; every key
 * is a real one. upright and sideways.
 */
@Composable
internal fun PocketPlayer(c: PlaybackCoordinator, p: PhonePlayer, scene: SkinScene, ways: DesktopWays, still: Boolean, modifier: Modifier = Modifier, live: Boolean = true) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feel = rememberFeel()
    val loud = rememberLoud()
    val hands = remember(c.homeApi) { PocketHands(context.applicationContext, scope, c.homeApi, c, loud) }
    val tv = LocalIsTv.current
    val remote = remember(hands) { if (tv) WheelRemote(hands) else null }
    PlayKeyAgain(false, live)
    hands.p = p
    hands.ways = ways
    hands.tick = feel::tick
    var hold by remember { mutableStateOf(false) }
    LaunchedEffect(hands) { hands.look() }
    BackHandler(live && hands.deep) { hands.back() }
    // on a tv the whole thing is one place for the remote
    val held = if (remote == null) Modifier else Modifier.playKey().onFocusChanged { if (!it.isFocused) remote.left() }.onKeyEvent(remote::on).focusable()
    BoxWithConstraints(modifier.then(held).fillMaxSize().padding(10.dp), contentAlignment = Alignment.Center) {
        if (maxHeight >= maxWidth) {
            val wide = minOf(maxWidth, 430.dp, maxHeight * 0.62f)
            val high = minOf(maxHeight, wide * 2.12f)
            val wheel = minOf(wide * 0.78f, high * 0.43f)
            Case(scene.look, Modifier.size(wide, high)) {
                Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Edge(scene.look, p, hold) { hold = !hold; feel.grab() }
                    Window(scene.look, Modifier.weight(1f).fillMaxWidth()) { PocketGlass(hands, c, scene, scene.look.dots, hold, still, it) }
                    Spacer(Modifier.height((high - wheel) * 0.045f))
                    Wheels(scene.look, wheel, hold, hands, c.isPlaying, remote)
                    Spacer(Modifier.height((high - wheel) * 0.05f))
                }
            }
        } else {
            val high = minOf(maxHeight, 430.dp)
            val wide = minOf(maxWidth, high * 2.1f)
            val wheel = minOf(high * 0.86f, wide * 0.42f)
            Case(scene.look, Modifier.size(wide, high)) {
                Row(Modifier.fillMaxSize().padding(start = 16.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Column(Modifier.weight(1f).fillMaxHeight().padding(bottom = 14.dp)) {
                        Edge(scene.look, p, hold) { hold = !hold; feel.grab() }
                        Window(scene.look, Modifier.weight(1f).fillMaxWidth()) { PocketGlass(hands, c, scene, scene.look.dots, hold, still, it) }
                    }
                    Wheels(scene.look, wheel, hold, hands, c.isPlaying, remote)
                }
            }
        }
    }
}

@Composable
private fun Wheels(look: SkinLook, side: Dp, hold: Boolean, hands: PocketHands, playing: Boolean, remote: WheelRemote?) = Box {
    PocketWheel(look, side, hold, hands, playing, remote)
    // it's off in a pocket. a finger on it hears why nothing happens
    if (hold) {
        val context = LocalContext.current
        Box(Modifier.size(side).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Hold is on") { android.widget.Toast.makeText(context, "Hold is on. Slide it back at the top.", android.widget.Toast.LENGTH_SHORT).show() })
    }
}

/** the case it's in */
@Composable
private fun Case(look: SkinLook, modifier: Modifier, content: @Composable () -> Unit) {
    val body = look.part("body", "#F4F5F7")
    val end = look.part("body2", look.skin.parts["body"] ?: "#D9DCE1")
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) { case(body, end, 34.dp.toPx()) }
        content()
    }
}

private fun DrawScope.case(body: Color, end: Color, round: Float) {
    val r = CornerRadius(round, round)
    val d = 1.dp.toPx()
    for (i in 1..6) drawRoundRect(Color.Black.copy(alpha = 0.05f), Offset(-i * d, i * d), Size(size.width + 2 * i * d, size.height + i * d * 0.6f), r)
    drawRoundRect(Brush.linearGradient(listOf(lerp(body, Color.White, 0.18f), body, end), Offset.Zero, Offset(size.width, size.height)), cornerRadius = r)
    drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.05f), Color.Black.copy(alpha = 0.22f))), Offset(d, d), Size(size.width - 2 * d, size.height - 2 * d), r, style = Stroke(1.6f * d))
}

/** the top edge: put it away, its name, and the hold switch */
@Composable
private fun Edge(look: SkinLook, p: PhonePlayer, hold: Boolean, onHold: () -> Unit) {
    val words = look.on(look.part("body", "#F4F5F7"), look.part("signs", "#7C8088"))
    Row(Modifier.fillMaxWidth().height(42.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp, 42.dp).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Put the player away", role = Role.Button, onClick = p.onDismiss), contentAlignment = Alignment.CenterStart) {
            Icon(Icons.Default.KeyboardArrowDown, "Put the player away", Modifier.size(24.dp), words)
        }
        Text("SoulSync", Modifier.weight(1f), color = words, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Row(
            Modifier.size(56.dp, 42.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Switch, onClick = onHold).semantics { contentDescription = "Hold"; stateDescription = if (hold) "On" else "Off" },
            horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("HOLD", color = words, fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Canvas(Modifier.padding(start = 4.dp).size(26.dp, 13.dp)) {
                val r = CornerRadius(size.height / 2, size.height / 2)
                // orange shows when it's on, like they all had it
                drawRoundRect(if (hold) Color(0xFFF07A1E) else lerp(look.part("body", "#F4F5F7"), Color.Black, 0.32f), cornerRadius = r)
                val w = size.width * 0.52f
                val x = if (hold) size.width - w else 0f
                drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFF4F5F6), Color(0xFFB4B8BE))), Offset(x + 1, 1f), Size(w - 2, size.height - 2), r)
                for (i in 0..2) drawRect(Color(0x55000000), Offset(x + w * (0.34f + i * 0.14f), size.height * 0.28f), Size(size.height * 0.07f, size.height * 0.44f))
            }
        }
    }
}

@Composable
private fun Window(look: SkinLook, modifier: Modifier, content: @Composable (Modifier) -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    Box(modifier.clip(shape).background(look.part("frame", "#1B1D21")).padding(5.dp).clip(RoundedCornerShape(5.dp))) { content(Modifier.fillMaxSize()) }
}

// ── bricks ──

@Composable
internal fun Game(hands: PocketHands, scene: SkinScene) {
    val look = LocalPocket.current
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        val coarse = if (look.dots) 1 else 2
        val w = (maxWidth.value / coarse).toInt().coerceAtLeast(48)
        val h = (maxHeight.value / coarse).toInt().coerceAtLeast(40)
        val game = remember(w, h) { Bricks(w, h).also { hands.game = it } }
        val main = scene.look.part("", "\$main+0.15").toArgb()
        val accent = scene.look.part("", "\$accent+0.15").toArgb()
        LaunchedEffect(game, main, accent) { game.colours = intArrayOf(main, accent, lerp(Color(main), Color(accent), 0.5f).toArgb(), lerp(Color(main), Color.White, 0.4f).toArgb(), lerp(Color(accent), Color.White, 0.4f).toArgb()) }
        val glass = remember(w, h) { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }
        val pic = remember(glass) { glass.asImageBitmap() }
        var frame by remember { mutableIntStateOf(0) }
        var state by remember { mutableStateOf(game.state) }
        LaunchedEffect(game) {
            val sound = OldSound(AudioSpectrumBus.BAND_COUNT, AudioSpectrumBus.WAVE_COUNT)
            var last = 0L
            var time = 0f
            var hits = 0
            while (true) {
                val now = withFrameNanos { it }
                val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceIn(0.001f, 0.1f)
                last = now
                time += dt
                sound.step(AudioSpectrumBus.sampleFrame(true, time, dt, sound.bands, sound.wave).isLive, dt)
                game.step(sound, dt)
                if (game.hits != hits) { hits = game.hits; if (hands.clicks) hands.tick() }
                if (look.dots) glass.setPixels(game.px.copyOf().also { OldColours.glass(it, w, look.ends.first, look.ends.second) }, 0, w, 0, 0, w, h) else glass.setPixels(game.px, 0, w, 0, 0, w, h)
                state = game.state
                frame++
            }
        }
        Canvas(Modifier.fillMaxSize()) { if (frame > 0) drawImage(pic, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.None) }
        val says = when (state) {
            Bricks.State.READY -> "Press the middle key"
            Bricks.State.OVER -> if (game.score > hands.best) "New best: ${game.score}" else "${game.score} points"
            else -> null
        }
        if (says != null) Text(
            says, Modifier.offset(y = maxHeight * 0.12f).background(if (look.dots) look.paper else Color.Black.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 2.dp),
            color = if (look.dots) look.ink else Color.White, fontSize = look.text, fontFamily = look.font, maxLines = 1,
        )
    }
}

// ── in the list of skins ──

/** a small drawing of it with the cover on its glass */
@Composable
internal fun PocketStage(scene: SkinScene, modifier: Modifier) = Box(modifier, contentAlignment = Alignment.Center) {
    val look = scene.look
    BoxWithConstraints(Modifier.aspectRatio(0.62f)) {
        val u = maxWidth / 40
        Canvas(Modifier.fillMaxSize()) {
            val d = size.width / 40
            case(look.part("body", "#F4F5F7"), look.part("body2", look.skin.parts["body"] ?: "#D9DCE1"), 4.5f * d)
            drawRoundRect(look.part("frame", "#1B1D21"), Offset(4 * d, 4 * d), Size(32 * d, 25 * d), CornerRadius(1.6f * d, 1.6f * d))
            drawRect(look.part("paper", "#FFFFFF"), Offset(5 * d, 5 * d), Size(30 * d, 23 * d))
            val ink = look.part("ink", "#111317")
            for (i in 0..3) {
                val on = i == 1
                val y = 7f + i * 5
                if (on) drawRect(if (look.dots) ink else look.part("bar", "#2F7FE0"), Offset(5 * d, (y - 1.4f) * d), Size(13.5f * d, 4.6f * d))
                drawRect(if (on) Color.White else ink, Offset(6.5f * d, y * d), Size((6 + (i * 5) % 4) * d, 1.7f * d))
            }
            val c = Offset(20 * d, 46 * d)
            drawCircle(look.part("wheel", "#E9EAEC"), 13.5f * d, c)
            drawCircle(Color.Black.copy(alpha = 0.18f), 13.5f * d, c, style = Stroke(0.4f * d))
            drawCircle(look.part("key", "#D5D7DB"), 5 * d, c)
        }
        SceneArt(scene, Modifier.offset(u * 18.5f, u * 5).size(u * 16.5f, u * 23))
    }
}
