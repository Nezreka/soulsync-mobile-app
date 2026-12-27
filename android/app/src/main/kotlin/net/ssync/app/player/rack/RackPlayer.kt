package net.ssync.app.player.rack

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import net.ssync.app.player.PhonePlayer
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.desktop.DesktopWays
import net.ssync.app.player.skins.Held
import net.ssync.app.player.skins.PlayKeyAgain
import net.ssync.app.player.skins.SceneArt
import net.ssync.app.player.skins.SkinClock
import net.ssync.app.player.skins.SkinScene
import net.ssync.app.player.skins.marked
import net.ssync.app.player.skins.takesRemote
import net.ssync.app.player.skins.tapOnly
import net.ssync.pairing.ui.LocalIsTv

/**
 * the player as a stack of hi-fi: a disc deck, an equalizer and an amplifier.
 * nothing on it is painted on: the sliders are the app's own ten, the knobs its
 * effects and the volume, the needles the song's left and right.
 */
@Composable
internal fun RackPlayer(c: PlaybackCoordinator, p: PhonePlayer, scene: SkinScene, held: Held, clock: SkinClock, ways: DesktopWays, onMore: () -> Unit, modifier: Modifier = Modifier, live: Boolean = true, queue: @Composable () -> Unit) {
    val look = remember(scene.look) { RackLook(scene.look) }
    var open by remember { mutableStateOf(false) }
    BackHandler(live && open) { open = false }
    PlayKeyAgain(open, live)
    val equalizer = { p.more.firstOrNull { it.icon == Icons.Default.Equalizer }?.onClick?.invoke(); Unit }
    CompositionLocalProvider(LocalRack provides look) {
        BoxWithConstraints(modifier.fillMaxSize().marked { lamp(it, look.glow) }, contentAlignment = Alignment.Center) {
            if (maxHeight >= maxWidth) {
                val high = minOf(maxHeight, maxWidth * 2.2f)
                Row(Modifier.width(minOf(maxWidth, 520.dp)).height(high)) {
                    Wood(Modifier.width(9.dp).fillMaxHeight())
                    Column(Modifier.weight(1f).fillMaxHeight().background(Color.Black), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Deck(c, p, scene, held, clock, Modifier.weight(0.27f).fillMaxWidth()) { open = true }
                        Equalizer(p, c.isPlaying, Modifier.weight(0.31f).fillMaxWidth(), equalizer)
                        Amplifier(p, scene, clock, Modifier.weight(0.42f).fillMaxWidth(), ways.onSkins, onMore)
                    }
                    Wood(Modifier.width(9.dp).fillMaxHeight())
                }
            } else {
                Row(Modifier.fillMaxWidth().height(minOf(maxHeight, 480.dp))) {
                    Wood(Modifier.width(9.dp).fillMaxHeight())
                    Column(Modifier.weight(1f).fillMaxHeight().background(Color.Black), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Deck(c, p, scene, held, clock, Modifier.weight(0.5f).fillMaxWidth()) { open = true }
                        Equalizer(p, c.isPlaying, Modifier.weight(0.5f).fillMaxWidth(), equalizer)
                    }
                    Box(Modifier.width(3.dp).fillMaxHeight().background(Color.Black))
                    Amplifier(p, scene, clock, Modifier.weight(1f).fillMaxHeight(), ways.onSkins, onMore)
                    Wood(Modifier.width(9.dp).fillMaxHeight())
                }
            }
            // the tray comes out: what's next lies in it
            if (open) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).tapOnly("Close") { open = false }, contentAlignment = Alignment.BottomCenter) {
                Plate(Modifier.fillMaxWidth().fillMaxHeight(0.92f).tapOnly().takesRemote()) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(32.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Print("QUEUE", size = 12f)
                            if (!LocalIsTv.current) RackKey("Close the queue", null, Modifier.width(74.dp).fillMaxHeight(), print = "CLOSE") { open = false }
                        }
                        Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF0B0C12))) { queue() }
                    }
                }
            }
        }
    }
}

/** what the remote is on: a line of light round it, as if a lamp behind it was on */
private fun DrawScope.lamp(at: Rect, light: Color) {
    val d = 1.dp.toPx()
    for (i in 3 downTo 0) drawRoundRect(light.copy(alpha = if (i == 0) 1f else 0.22f), Offset(at.left - 3 * d, at.top - 3 * d), Size(at.width + 6 * d, at.height + 6 * d), CornerRadius(6 * d, 6 * d), Stroke((2 + i * 2.5f) * d))
}

/** the sides of the shelf */
@Composable
private fun Wood(modifier: Modifier) {
    val wood = LocalRack.current.wood
    Box(modifier.drawWithCache {
        val r = java.util.Random(4)
        val grain = List(26) { Triple(r.nextFloat(), r.nextFloat(), 0.05f + r.nextFloat() * 0.13f) }
        onDrawBehind {
            drawRect(Brush.horizontalGradient(listOf(lerp(wood, Color.White, 0.16f), wood, lerp(wood, Color.Black, 0.4f))))
            for ((x, w, a) in grain) drawRect(Color.Black.copy(alpha = a), Offset(x * size.width, 0f), Size((0.4f + w) * density, size.height))
        }
    })
}

/** in the list of skins: the stack, small, with the cover as its disc */
@Composable
internal fun RackStage(scene: SkinScene, modifier: Modifier) = Box(modifier, contentAlignment = Alignment.Center) {
    val r = remember(scene.look) { RackLook(scene.look) }
    BoxWithConstraints(Modifier.aspectRatio(0.72f)) {
        val u = maxWidth / 48
        Canvas(Modifier.fillMaxSize()) { stack(r) }
        Box(Modifier.offset(u * 5.5f, u * 3).size(u * 13).clip(CircleShape)) { SceneArt(scene, Modifier.fillMaxSize()) }
    }
}

private fun DrawScope.stack(r: RackLook) {
    val u = size.width / 48
    drawRect(r.wood)
    fun plate(y: Float, h: Float) = drawRect(Brush.verticalGradient(listOf(lerp(r.metal, Color.White, 0.25f), r.metal, lerp(r.metal, Color.Black, 0.18f)), y * u, (y + h) * u), Offset(2 * u, y * u), Size(44 * u, h * u))
    plate(0f, 22f); plate(22.6f, 19f); plate(42.2f, 24.4f)
    drawRect(r.glass, Offset(21 * u, 3 * u), Size(22 * u, 13 * u))
    for (i in 0..4) drawRect(r.glow, Offset((23 + i * 3.4f) * u, 5 * u), Size(2.2f * u, 4 * u))
    drawRect(r.glow.copy(alpha = 0.7f), Offset(23 * u, 11.5f * u), Size(17 * u, 1.6f * u))
    for (i in 0..7) {
        val x = (6 + i * 5f) * u
        val y = listOf(29, 28, 30, 33, 34, 32, 29, 27)[i]
        drawRect(Color.Black, Offset(x, 25 * u), Size(1 * u, 14 * u))
        drawRect(r.key, Offset(x - 1.2f * u, y * u), Size(3.4f * u, 2.2f * u))
    }
    drawRect(r.face, Offset(4.5f * u, 45 * u), Size(18.5f * u, 9 * u)); drawRect(r.face, Offset(25 * u, 45 * u), Size(18.5f * u, 9 * u))
    drawLine(r.needle, Offset(14 * u, 54 * u), Offset(10 * u, 47 * u), 0.5f * u); drawLine(r.needle, Offset(34 * u, 54 * u), Offset(32 * u, 46.5f * u), 0.5f * u)
    for (i in 0..2) drawCircle(r.key, 2 * u, Offset((8 + i * 6.5f) * u, 60.5f * u))
    drawCircle(r.key, 5 * u, Offset(36 * u, 60 * u)); drawLine(r.needle, Offset(36 * u, 60 * u), Offset(33 * u, 56.5f * u), 0.8f * u)
}
