package net.ssync.app.player.skins

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.app.player.SoulSyncArtwork
import net.ssync.app.player.audioFallbackIcon
import net.ssync.player.PlayerArtwork

/** a tap without the grey flash: these are pictures, not buttons */
@Composable
internal fun Modifier.tap(on: Boolean, label: String, act: () -> Unit): Modifier = if (!on) this else {
    clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = label, onClick = act)
}

@Composable
internal fun SceneArt(scene: SkinScene, modifier: Modifier, maxPx: Int = 1080) = SoulSyncArtwork(
    url = PlayerArtwork.full(scene.artworkUrl),
    contentDescription = if (scene.live) "Cover of ${scene.title}" else null,
    fallbackIcon = audioFallbackIcon(scene.itemType),
    maxPx = maxPx,
    modifier = modifier,
)

/** the cover, breathing with play and pause */
@Composable
internal fun CoverStage(scene: SkinScene, modifier: Modifier) {
    val size by animateFloatAsState(if (scene.playing || !scene.live) 1f else 0.93f, spring(stiffness = Spring.StiffnessLow), label = "skinCover")
    val shape = RoundedCornerShape(scene.look.skin.corner.dp)
    // on one plain dark colour a shadow can only be a grey glow
    val lifted = scene.look.light || scene.look.skin.back.kind != "flat"
    Box(modifier, contentAlignment = Alignment.Center) {
        SceneArt(
            scene,
            Modifier
                .aspectRatio(1f)
                .graphicsLayer {
                    scaleX = size
                    scaleY = size
                }
                .shadow(if (lifted) 26.dp else 0.dp, shape, ambientColor = Color.Black, spotColor = scene.look.accent)
                .clip(shape)
                .border(1.dp, scene.look.hair, shape)
                .tap(scene.touch, "Visuals", scene.onTap),
        )
    }
}

/** the picture is the background's, so this is only where a finger goes */
@Composable
internal fun PosterStage(scene: SkinScene, modifier: Modifier) = Box(modifier.fillMaxSize().tap(scene.touch, "Visuals", scene.onTap))

/** an instant photo that develops when the song starts */
@Composable
internal fun PolaroidStage(scene: SkinScene, modifier: Modifier) {
    val paper = scene.look.part("paper", "#F7F3EA")
    val developed = remember { Animatable(if (scene.live) 0f else 1f) }
    LaunchedEffect(scene.artworkUrl, scene.live) {
        if (!scene.live) return@LaunchedEffect
        developed.snapTo(0f)
        developed.animateTo(1f, tween(4_200, easing = LinearOutSlowInEasing))
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        // 88 by 107 mm, the real one's shape
        val tall = minOf(maxHeight * 0.96f, maxWidth * 0.90f / 0.822f)
        Column(
            Modifier
                .aspectRatio(0.822f)
                .graphicsLayer { rotationZ = -2.4f }
                .shadow(22.dp, RoundedCornerShape(4.dp))
                .clip(RoundedCornerShape(4.dp))
                .background(Brush.verticalGradient(listOf(paper.lighter(0.12f), paper.darker(0.05f))))
                .tap(scene.touch, "Visuals", scene.onTap)
                .padding(start = tall * 0.052f, end = tall * 0.052f, top = tall * 0.06f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                SceneArt(scene, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - developed.value }.background(Color(0xFF241A14)))
                Box(Modifier.fillMaxSize().border(1.dp, Color.Black.copy(alpha = 0.22f)))
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    scene.title,
                    color = scene.look.on(paper, scene.look.part("pen", "#2B2A33")),
                    fontFamily = SkinLook.family("hand"),
                    fontWeight = FontWeight.Bold,
                    fontSize = (tall.value * 0.062f).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
