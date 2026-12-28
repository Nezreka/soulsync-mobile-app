package net.ssync.app.player.skins

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import net.ssync.app.player.formatTimeMs

/**
 * the seek bar, in the skin's shape. while a finger holds it [held] has the
 * place, so the time beside it says where you'd land. moving the finger up and
 * away makes it finer, for a long mix or an audiobook.
 */
@Composable
internal fun SkinSeek(scene: SkinScene, held: Held, modifier: Modifier = Modifier) {
    val at = held.at ?: scene.progress()
    Box(modifier.fillMaxWidth().height(46.dp).scrub(scene, held).spoken(scene, at)) {
        Canvas(Modifier.fillMaxSize()) {
            when (scene.look.skin.seek) {
                "line" -> line(at, scene.look, held.at != null)
                "dots" -> dots(at, scene)
                "ticks" -> ticks(at, scene.look)
                else -> bars(at, scene)
            }
        }
    }
}

internal fun Modifier.spoken(scene: SkinScene, at: Float): Modifier = semantics {
    contentDescription = "Place in the song"
    progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f)
    stateDescription = "${formatTimeMs((at * scene.durationMs).toLong())} of ${formatTimeMs(scene.durationMs)}"
    setProgress { to ->
        scene.onSeek(to.coerceIn(0f, 1f))
        true
    }
}

@Composable
internal fun Modifier.scrub(scene: SkinScene, held: Held): Modifier {
    val now by rememberUpdatedState(scene)
    val feel = rememberFeel()
    // a remote goes ten seconds at a time. the song follows when it rests
    var steps by remember { mutableIntStateOf(0) }
    LaunchedEffect(steps) {
        if (steps == 0) return@LaunchedEffect
        delay(350)
        held.at?.let { now.onSeek(it) }
        held.at = null
    }
    return if (!scene.live) this else remote(grabs = false) { by ->
        if (now.durationMs > 0L) {
            held.at = ((held.at ?: now.progress()) + by * 10_000f / now.durationMs).coerceIn(0f, 1f)
            steps++
        }
    }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (now.durationMs <= 0L) return@awaitEachGesture
            down.consume()
            feel.tick()
            var at = (down.position.x / size.width).coerceIn(0f, 1f)
            var x = down.position.x
            held.at = at
            drag(down.id) { change ->
                change.consume()
                at = SeekFine.move(at, (change.position.x - x) / size.width, -change.position.y / 90.dp.toPx())
                x = change.position.x
                held.at = at
            }
            held.at = null
            now.onSeek(at)
        }
    }
}

/** how much a finger moves the place, by how far above the bar it is */
internal object SeekFine {
    /** [above] in finger-lengths: on the bar 1:1, one up half as fast, three up an eighth */
    fun rate(above: Float): Float = when {
        above < 0.6f -> 1f
        above < 1.6f -> 0.5f
        above < 2.8f -> 0.25f
        else -> 0.125f
    }

    fun move(at: Float, by: Float, above: Float): Float = (at + by * rate(above)).coerceIn(0f, 1f)
}

private fun DrawScope.bars(at: Float, scene: SkinScene) {
    val wave = scene.wave.ifEmpty { List(56) { 0.3f } }
    val slot = size.width / wave.size
    val wide = (slot * 0.58f).coerceAtLeast(1.5f)
    val room = size.height * 0.78f
    val head = at * wave.size
    wave.forEachIndexed { i, v ->
        val h = (v * room).coerceAtLeast(4.dp.toPx())
        // the bar under the needle fills from left to right, so it moves even in a long song
        val part = (head - i).coerceIn(0f, 1f)
        val x = i * slot + (slot - wide) / 2
        val y = (size.height - h) / 2
        val r = CornerRadius(wide / 2)
        drawRoundRect(scene.look.faint, Offset(x, y), Size(wide, h), r)
        if (part > 0f) drawRoundRect(scene.look.accent.copy(alpha = part), Offset(x, y), Size(wide, h), r)
    }
}

private fun DrawScope.line(at: Float, look: SkinLook, held: Boolean) {
    val y = size.height / 2
    val wide = 3.5.dp.toPx()
    drawLine(look.faint, Offset(0f, y), Offset(size.width, y), wide, StrokeCap.Round)
    drawLine(look.accent, Offset(0f, y), Offset(size.width * at, y), wide, StrokeCap.Round)
    drawCircle(look.ink, (if (held) 9 else 6).dp.toPx(), Offset(size.width * at, y))
}

private fun DrawScope.dots(at: Float, scene: SkinScene) {
    val n = 36
    val slot = size.width / n
    val wave = scene.wave
    for (i in 0 until n) {
        val v = if (wave.isEmpty()) 0.4f else wave[(i * wave.size / n).coerceAtMost(wave.size - 1)]
        val r = slot * (0.15f + 0.24f * v)
        val on = (at * n - i).coerceIn(0f, 1f)
        val c = Offset((i + 0.5f) * slot, size.height / 2)
        drawCircle(scene.look.faint, r, c)
        if (on > 0f) drawCircle(scene.look.accent.copy(alpha = on), r, c)
    }
}

/** a ruler with a pointer */
private fun DrawScope.ticks(at: Float, look: SkinLook) {
    val n = 60
    for (i in 0..n) {
        val x = 1f + (size.width - 2f) * i / n
        val h = size.height * if (i % 10 == 0) 0.50f else if (i % 5 == 0) 0.36f else 0.22f
        drawLine(if (i <= at * n) look.accent else look.faint, Offset(x, size.height * 0.80f - h), Offset(x, size.height * 0.80f), 1.6.dp.toPx())
    }
    val x = size.width * at
    drawLine(look.ink, Offset(x, size.height * 0.10f), Offset(x, size.height * 0.92f), 2.4.dp.toPx(), StrokeCap.Round)
}
