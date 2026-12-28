package net.ssync.app.player.skins

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** a cd: the cover printed on it, or a burned one with the title in marker. its colours move when you tilt the phone */
@Composable
internal fun DiscStage(scene: SkinScene, clock: SkinClock, modifier: Modifier) {
    val look = scene.look
    val burned = "pen" in look.skin.parts
    val disc = look.part("disc", "#D7DBE2")
    val shine = look.part("shine", "#FFFFFF")
    val tilt = rememberTilt(scene.live)
    Box(modifier, contentAlignment = Alignment.Center) {
        BoxWithConstraints(
            Modifier
                .aspectRatio(1f)
                .padding(6.dp)
                .tap(scene.touch, if (scene.playing) "Pause" else "Play") { scene.onPlay(!scene.playing) },
            contentAlignment = Alignment.Center,
        ) {
            val wide = maxWidth.value
            Canvas(Modifier.fillMaxSize()) {
                shade(center, size.width / 2, 0.5f)
                drawCircle(Brush.linearGradient(listOf(disc.lighter(0.35f), disc, disc.darker(0.18f))), size.width / 2)
            }
            Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = clock.turned * 150f % 360f }, contentAlignment = Alignment.Center) {
                if (burned) {
                    Marker(scene, wide)
                } else {
                    SceneArt(scene, Modifier.fillMaxSize(0.955f).clip(CircleShape))
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                rainbow(tilt.x * 70f + tilt.y * 30f, if (burned) 0.5f else 0.34f, shine)
                centre(disc, look.ground)
            }
        }
    }
}

@Composable
private fun Marker(scene: SkinScene, wide: Float) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Text(
        scene.title,
        color = scene.look.part("pen", "#16251C"),
        fontFamily = SkinLook.family("hand"),
        fontWeight = FontWeight.Bold,
        fontSize = (wide * 0.060f).sp,
        lineHeight = (wide * 0.068f).sp,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(0.66f).padding(top = (wide * 0.13f).dp),
    )
    Text(
        scene.artist,
        color = scene.look.part("pen", "#16251C").copy(alpha = 0.8f),
        fontFamily = SkinLook.family("hand"),
        fontSize = (wide * 0.045f).sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(0.6f).padding(bottom = (wide * 0.17f).dp),
    )
}

/** the colours light breaks into on the tracks: two fans facing each other */
private fun DrawScope.rainbow(turn: Float, strength: Float, shine: Color) {
    fun c(rgb: Long, a: Float) = Color(rgb).copy(alpha = a * strength)
    val fan = arrayOf(
        0.00f to shine.copy(alpha = strength), 0.03f to c(0xFFFF5C8A, 0.7f), 0.06f to c(0xFFFFD25C, 0.7f), 0.09f to c(0xFF62F0A0, 0.6f), 0.12f to c(0xFF5CB8FF, 0.6f),
        0.17f to c(0xFFA06CFF, 0f), 0.33f to c(0xFFA06CFF, 0f), 0.38f to c(0xFF5CB8FF, 0.6f), 0.41f to c(0xFF62F0A0, 0.6f), 0.44f to c(0xFFFFD25C, 0.7f), 0.47f to c(0xFFFF5C8A, 0.7f),
        0.50f to shine.copy(alpha = strength), 0.53f to c(0xFFFF5C8A, 0.7f), 0.56f to c(0xFFFFD25C, 0.7f), 0.59f to c(0xFF62F0A0, 0.6f), 0.62f to c(0xFF5CB8FF, 0.6f),
        0.67f to c(0xFFA06CFF, 0f), 0.83f to c(0xFFA06CFF, 0f), 0.88f to c(0xFF5CB8FF, 0.6f), 0.91f to c(0xFF62F0A0, 0.6f), 0.94f to c(0xFFFFD25C, 0.7f), 0.97f to c(0xFFFF5C8A, 0.7f),
        1.00f to shine.copy(alpha = strength),
    )
    rotate(turn - 40f) { drawCircle(Brush.sweepGradient(*fan, center = center), size.width * 0.478f) }
}

private fun DrawScope.centre(disc: Color, ground: Color) {
    val r = size.width / 2
    drawCircle(Color.White.copy(alpha = 0.45f), r * 0.995f, style = Stroke(1.2.dp.toPx()))
    drawCircle(disc.copy(alpha = 0.92f), r * 0.30f)
    drawCircle(Color.White.copy(alpha = 0.35f), r * 0.30f, style = Stroke(1.dp.toPx()))
    drawCircle(disc.darker(0.12f), r * 0.21f, style = Stroke(r * 0.02f))
    drawCircle(ground, r * 0.115f)
    drawCircle(Color.Black.copy(alpha = 0.35f), r * 0.115f, style = Stroke(1.2.dp.toPx()), center = center + Offset(0f, 0f))
}
