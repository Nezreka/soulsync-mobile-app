package net.ssync.app.player.skins

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import net.ssync.app.player.SoulSyncArtwork
import net.ssync.player.PlayerArtwork
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/** what's behind everything, edge to edge */
@Composable
internal fun SkinBackdrop(look: SkinLook, artworkUrl: String?, clock: SkinClock?, modifier: Modifier = Modifier) {
    val back = look.skin.back
    Box(modifier.fillMaxSize().background(look.ground)) {
        when (back.kind) {
            "blur" -> {
                CoverBehind(artworkUrl, Modifier.graphicsLayer { scaleX = 1.5f; scaleY = 1.5f }.blur(64.dp), maxPx = 180)
                Veil(look.back.first(), back.dim)
            }
            "cover" -> {
                CoverBehind(artworkUrl, Modifier, maxPx = 1080)
                Veil(look.back.first(), back.dim)
            }
            "fade" -> Box(Modifier.fillMaxSize().background(Brush.verticalGradient(look.back.ifOne { it to it })))
            "glow" -> Glow(look, clock)
        }
        if (look.skin.stage == "poster") PosterPicture(look, artworkUrl)
        if (back.grain) Grain()
    }
}

private inline fun List<Color>.ifOne(two: (Color) -> Pair<Color, Color>): List<Color> = if (size > 1) this else two(first()).toList()

@Composable
private fun CoverBehind(url: String?, modifier: Modifier, maxPx: Int) =
    SoulSyncArtwork(url = PlayerArtwork.full(url), contentDescription = null, maxPx = maxPx, modifier = Modifier.fillMaxSize().then(modifier))

/** lighter over the middle, nearly solid under the buttons, so the words hold on any cover */
@Composable
private fun Veil(color: Color, dim: Float) = Box(
    Modifier.fillMaxSize().background(
        Brush.verticalGradient(
            0f to color.copy(alpha = dim),
            0.45f to color.copy(alpha = (dim + 0.16f).coerceAtMost(1f)),
            1f to color.copy(alpha = max(dim, 0.97f)),
        ),
    ),
)

/** slow lights in the skin's colours */
@Composable
private fun Glow(look: SkinLook, clock: SkinClock?) {
    val lights = look.back.drop(1).ifEmpty { listOf(look.back.first()) }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(look.back.first())
        val t = (clock?.turned ?: 0f) * 0.06f
        lights.forEachIndexed { i, c ->
            val a = t * (1f + i * 0.35f) + i * 2.4f
            val at = Offset(size.width * (0.5f + 0.42f * cos(a)), size.height * (0.30f + 0.22f * i + 0.10f * sin(a * 1.3f)))
            val r = size.maxDimension * (0.50f - i * 0.06f)
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = c.alpha * 0.62f), c.copy(alpha = 0f)), at, r), r, at)
        }
        // the buttons keep a calm ground
        drawRect(Brush.verticalGradient(0.55f to look.back.first().copy(alpha = 0f), 1f to look.back.first().copy(alpha = 0.72f)))
    }
}

/** the cover from edge to edge at the top, running out into the ground */
@Composable
private fun PosterPicture(look: SkinLook, url: String?) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    SoulSyncArtwork(
        url = PlayerArtwork.full(url),
        contentDescription = null,
        maxPx = 1440,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.84f, matchHeightConstraintsFirst = false)
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
            .fadeOut(),
    )
    // the clock and the buttons are on it, and the cover can be as bright or as dark as they are
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to look.ground.copy(alpha = 0.86f), 0.09f to look.ground.copy(alpha = 0.66f), 0.20f to look.ground.copy(alpha = 0f)),
        ),
    )
}

private fun Modifier.fadeOut(): Modifier = this.then(
    Modifier.drawWithContentThen { drawRect(Brush.verticalGradient(0.52f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn) },
)

/** film grain: one small tile of noise, repeated */
@Composable
private fun Grain() {
    val brush = remember { ShaderBrush(ImageShader(noise(), TileMode.Repeated, TileMode.Repeated)) }
    Box(Modifier.fillMaxSize().drawBehind { drawRect(brush, alpha = 0.05f) })
}

private fun noise() = Random(7).let { r ->
    val n = 128
    Bitmap.createBitmap(IntArray(n * n) { r.nextInt(256).let { v -> (0xFF shl 24) or (v shl 16) or (v shl 8) or v } }, n, n, Bitmap.Config.ARGB_8888).asImageBitmap()
}
