package net.ssync.app.player.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontFamily
import net.ssync.app.player.skins.SceneArt
import net.ssync.app.player.skins.SkinScene

/** the desktop in the skin list: a small drawing of the window with the cover in it */
@Composable
internal fun DesktopStage(scene: SkinScene, modifier: Modifier) = Box(modifier, contentAlignment = Alignment.Center) {
    val o = remember(scene.look) { OldLook(scene.look, FontFamily.Default) }
    BoxWithConstraints(Modifier.aspectRatio(0.86f)) {
        val u = maxWidth / 48
        Canvas(Modifier.fillMaxSize()) { window(o, scene.wave) }
        SceneArt(scene, Modifier.offset(u * 5, u * 11).size(u * 23))
    }
}

/** 48 dots wide, 56 high */
private fun DrawScope.window(o: OldLook, wave: List<Float>) {
    val u = size.width / 48f
    fun box(x: Int, y: Int, w: Int, h: Int, fill: Color, inward: Boolean = false) {
        drawRect(if (inward) o.shade else o.light, Offset(x * u, y * u), Size(w * u, h * u))
        drawRect(if (inward) o.light else o.dark, Offset((x + 1) * u, (y + 1) * u), Size((w - 1) * u, (h - 1) * u))
        drawRect(fill, Offset((x + 1) * u, (y + 1) * u), Size((w - 2) * u, (h - 2) * u))
    }
    box(0, 0, 48, 56, o.face)
    drawRect(Brush.horizontalGradient(listOf(o.title, o.titleEnd), 2 * u, 46 * u), Offset(2 * u, 2 * u), Size(44 * u, 6 * u))
    for (i in 0..2) box(29 + i * 6 - 1, 2, 5, 5, o.face)
    box(4, 10, 25, 25, o.glass, inward = true)
    // the switches beside the picture
    for (i in 0..3) {
        box(32, 12 + i * 6, 4, 4, o.paper, inward = true)
        drawRect(o.soft, Offset(37 * u, (13 + i * 6) * u), Size((6 + i % 2 * 2) * u, 1.6f * u))
    }
    box(4, 37, 40, 9, o.paper, inward = true)
    for (i in 0 until 19) {
        val v = if (wave.isEmpty()) 0.6f else wave[i * wave.size / 19]
        val high = (v * 6).coerceIn(1f, 6f)
        drawRect(if (i < 8) o.played else o.ahead, Offset((5.5f + i * 2) * u, (45 - high) * u), Size(1.5f * u, high * u))
    }
    for (i in 0..3) box(4 + i * 10 + i / 3, 48, 9, 6, o.face)
}
