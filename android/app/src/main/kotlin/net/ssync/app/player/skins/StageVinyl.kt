package net.ssync.app.player.skins

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import net.ssync.player.skins.VinylDeck
import kotlin.math.PI
import kotlin.math.abs

/** where things are on a deck [side] wide */
private class Deck(val side: Float) {
    val middle = Offset(side * 0.44f, side * 0.55f)
    val r = side * 0.42f
    val pivot = middle + Offset(VinylDeck.PIVOT_X.toFloat() * r, VinylDeck.PIVOT_Y.toFloat() * r)

    /** where the needle would be under a finger, null beside the record */
    fun at(p: Offset): Float? = VinylDeck.at(((p.x - middle.x) / r).toDouble(), ((p.y - middle.y) / r).toDouble())?.toFloat()

    /** is [p] on the arm, give or take a finger */
    fun onArm(p: Offset, angle: Float, finger: Float): Boolean {
        val d = p - pivot
        val along = d.x * kotlin.math.cos(angle) + d.y * kotlin.math.sin(angle)
        val beside = abs(-d.x * kotlin.math.sin(angle) + d.y * kotlin.math.cos(angle))
        return along in -finger..(VinylDeck.ARM.toFloat() * r + finger) && beside < finger
    }
}

private const val OFF = -1f

/**
 * a turntable. the grooves are the song's own loudness, and the needle is over
 * what plays. lift the arm and the music stops, put it down and it goes on there.
 */
@Composable
internal fun VinylStage(scene: SkinScene, clock: SkinClock, modifier: Modifier) {
    val held = remember { Held() }
    val at = held.at ?: if (scene.playing || !scene.live) scene.progress() else OFF
    val angle = animateFloatAsState(
        if (at == OFF) VinylDeck.REST.toFloat() else VinylDeck.angle(at.toDouble()).toFloat(),
        if (held.at != null && held.at != OFF) snap() else tween(720, easing = FastOutSlowInEasing),
        label = "tonearm",
    )
    val lift by animateFloatAsState(if (held.at != null) 1f else 0f, tween(180), label = "tonearmLift")
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .aspectRatio(1f)
                .tap(scene.touch, if (scene.playing) "Pause" else "Play") { scene.onPlay(!scene.playing) }
                .tonearm(scene, held, angle),
        ) {
            Record(scene)
            Label(scene, clock)
            Canvas(Modifier.fillMaxSize()) {
                val deck = Deck(size.width)
                // where the needle runs now
                if (at != OFF) drawCircle(scene.look.accent.copy(alpha = 0.55f), VinylDeck.radius(at.toDouble()).toFloat() * deck.r, deck.middle, style = Stroke(1.2.dp.toPx()))
                arm(deck, angle.value, lift, scene.look.part("arm", "#D9D4CB"))
            }
        }
    }
}

@Composable
private fun Modifier.tonearm(scene: SkinScene, held: Held, angle: State<Float>): Modifier {
    val now by rememberUpdatedState(scene)
    val feel = rememberFeel()
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val deck = Deck(size.width.toFloat())
            // anywhere else it's the page's: a swipe goes to the lyrics
            if (!now.live || !deck.onArm(down.position, angle.value, 30.dp.toPx())) return@awaitEachGesture
            down.consume()
            feel.grab()
            val played = now.playing
            val before = now.progress()
            if (played) now.onPlay(false)
            held.at = if (played) before else OFF
            var moved = false
            drag(down.id) { change ->
                if (!moved && (change.position - down.position).getDistance() < viewConfiguration.touchSlop) return@drag
                moved = true
                change.consume()
                held.at = deck.at(change.position) ?: OFF
            }
            val put = held.at
            held.at = null
            if (!moved) {
                // only touched: a switch
                if (!played) now.onPlay(true)
            } else if (put != null && put != OFF) {
                feel.tick()
                now.onSeek(put)
                now.onPlay(true)
            }
        }
    }
}

@Composable
private fun Record(scene: SkinScene) {
    val wax = scene.look.part("record", "#0C0C0E")
    val plate = scene.look.part("plate", "#3A2616")
    val wave = scene.wave
    Box(
        Modifier.fillMaxSize().drawWithCache {
            val deck = Deck(size.width)
            // a groove is a line of light: white on dark wax, dark on bright
            val shine = if (wax.luminance() > 0.35f) Color.Black else Color.White
            onDrawBehind {
                drawRoundRect(
                    Brush.linearGradient(listOf(plate.lighter(0.10f), plate, plate.darker(0.25f))),
                    cornerRadius = CornerRadius(size.width * 0.05f),
                )
                drawRoundRect(Color.White.copy(alpha = 0.10f), cornerRadius = CornerRadius(size.width * 0.05f), style = Stroke(1.dp.toPx()))
                // on a white deck a deep shadow looks like dirt
                if (scene.look.light) shade(deck.middle, deck.r * 1.02f, 0.34f, reach = 1.05f) else shade(deck.middle, deck.r * 1.03f, 0.55f)
                drawCircle(Color(0xFF1A1A1C), deck.r * 1.03f, deck.middle)
                drawCircle(wax, deck.r, deck.middle)
                grooves(deck, wave, shine)
                sheen(deck, shine)
                drawCircle(shine.copy(alpha = 0.22f), deck.r * 0.995f, deck.middle, style = Stroke(1.2.dp.toPx()))
            }
        },
    )
}

/** a ring per moment of the song, brighter where it's loud. a quiet bridge is a dark band, as on a real record */
private fun DrawScope.grooves(deck: Deck, wave: List<Float>, shine: Color) {
    val rings = 84
    val wide = deck.r * (VinylDeck.OUTER - VinylDeck.INNER).toFloat() / rings
    for (i in 0 until rings) {
        val p = i / (rings - 1f)
        val loud = if (wave.isEmpty()) 0.35f + 0.2f * ((i * 7) % 5) / 5f else wave[(p * (wave.size - 1)).toInt()]
        drawCircle(shine.copy(alpha = 0.03f + 0.17f * loud), VinylDeck.radius(p.toDouble()).toFloat() * deck.r, deck.middle, style = Stroke(wide * 0.6f))
    }
}

/** the light stays where the lamp is while the record turns under it */
private fun DrawScope.sheen(deck: Deck, shine: Color) = rotate(-32f, deck.middle) {
    val none = shine.copy(alpha = 0f)
    val some = shine.copy(alpha = 0.17f)
    drawCircle(
        Brush.sweepGradient(0f to some, 0.07f to none, 0.43f to none, 0.5f to some, 0.57f to none, 0.93f to none, 1f to some, center = deck.middle),
        deck.r * VinylDeck.OUTER.toFloat(),
        deck.middle,
    )
}

@Composable
private fun Label(scene: SkinScene, clock: SkinClock) = androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
    val side = maxWidth
    val wide = side * 0.42f * 2 * 0.36f
    Box(
        Modifier
            .offset(side * 0.44f - wide / 2, side * 0.55f - wide / 2)
            .size(wide)
            .graphicsLayer { rotationZ = (clock.turned * 360.0 * VinylDeck.TURNS_PER_SECOND % 360).toFloat() },
        contentAlignment = Alignment.Center,
    ) {
        SceneArt(scene, Modifier.fillMaxSize().clip(CircleShape), maxPx = 480)
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Color.Black.copy(alpha = 0.35f), size.width / 2, style = Stroke(1.dp.toPx()))
            drawCircle(Color.Black.copy(alpha = 0.55f), size.width * 0.052f)
            drawCircle(Brush.linearGradient(listOf(Color(0xFFF1F1F1), Color(0xFF8E8E92))), size.width * 0.036f)
        }
    }
}

/** the arm, seen from above. lifted, it's nearer to the lamp: its shadow moves away */
private fun DrawScope.arm(deck: Deck, angle: Float, lift: Float, metal: Color) {
    val r = deck.r
    val long = VinylDeck.ARM.toFloat() * r
    val deg = angle * 180f / PI.toFloat()
    val fall = Offset(r * (0.02f + 0.05f * lift), r * (0.03f + 0.08f * lift))
    drawCircle(Color.Black.copy(alpha = 0.35f), r * 0.17f, deck.pivot + Offset(r * 0.02f, r * 0.03f))
    drawCircle(Brush.linearGradient(listOf(metal.darker(0.1f), metal.darker(0.62f)), deck.pivot - Offset(r * 0.16f, r * 0.16f), deck.pivot + Offset(r * 0.16f, r * 0.16f)), r * 0.16f, deck.pivot)
    drawContext.canvas.save()
    drawContext.canvas.translate(fall.x, fall.y)
    rotate(deg, deck.pivot) { armShape(deck.pivot, r, long, Brush.linearGradient(listOf(Color.Black.copy(alpha = 0.30f), Color.Black.copy(alpha = 0.30f))), null) }
    drawContext.canvas.restore()
    rotate(deg, deck.pivot) {
        val tube = Brush.verticalGradient(listOf(metal.lighter(0.4f), metal, metal.darker(0.35f)), deck.pivot.y - r * 0.025f, deck.pivot.y + r * 0.025f)
        armShape(deck.pivot, r, long, tube, metal)
    }
    drawCircle(Brush.linearGradient(listOf(metal.lighter(0.5f), metal.darker(0.3f)), deck.pivot - Offset(r * 0.08f, r * 0.08f), deck.pivot + Offset(r * 0.08f, r * 0.08f)), r * 0.085f, deck.pivot)
}

private fun DrawScope.armShape(pivot: Offset, r: Float, long: Float, tube: Brush, metal: Color?) {
    drawLine(tube, pivot - Offset(r * 0.27f, 0f), pivot + Offset(long * 0.90f, 0f), r * 0.045f, StrokeCap.Round)
    // the weight behind the pivot, the head in front
    drawRoundRect(tube, pivot + Offset(-r * 0.30f, -r * 0.075f), Size(r * 0.16f, r * 0.15f), CornerRadius(r * 0.03f))
    rotate(-14f, pivot + Offset(long * 0.90f, 0f)) {
        drawRoundRect(metal?.let { Brush.verticalGradient(listOf(it.darker(0.55f), it.darker(0.78f)), pivot.y - r * 0.06f, pivot.y + r * 0.06f) } ?: tube, pivot + Offset(long * 0.885f, -r * 0.052f), Size(long * 0.145f, r * 0.104f), CornerRadius(r * 0.02f))
        drawLine(tube, pivot + Offset(long * 0.93f, -r * 0.05f), pivot + Offset(long * 0.95f, -r * 0.13f), r * 0.016f, StrokeCap.Round)
    }
}
