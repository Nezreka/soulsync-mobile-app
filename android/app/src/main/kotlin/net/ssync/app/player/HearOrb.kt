package net.ssync.app.player

import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.HearEar
import net.ssync.player.HearSound
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** the button waits, the microphone is on, or the server is looking */
internal enum class OrbMood { REST, LISTEN, SEARCH }

/**
 * what the microphone hears right now, written by its own thread. nobody is
 * told: whoever draws looks, so twenty readings a second build no page again
 */
internal class HearLive {
    @Volatile var sound: HearSound = HearSound.NOTHING
    /** when the first sound came in, on the phone's clock since it was started. 0: none yet */
    @Volatile var since = 0L

    fun reset() {
        sound = HearSound.NOTHING
        since = 0L
    }

    /** how much of the longest listen is over */
    fun part(now: Long = SystemClock.elapsedRealtime()): Float =
        if (since == 0L) 0f else ((now - since) / (HearRecorder.MAX_SECONDS * 1000f)).coerceIn(0f, 1f)
}

/**
 * the round button of Hear and everything around it. the ring is the music in
 * the room, low notes at the bottom and high ones on top, the thin line round
 * the button how much of the listen is over. while the server looks, two
 * lights go round.
 *
 * one canvas, drawn from numbers that move with the picture's own clock. the
 * page around it isn't touched while it moves.
 */
@Composable
internal fun HearOrb(
    mood: OrbMood,
    live: HearLive?,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 320.dp,
) {
    val still = isReducedMotion(LocalContext.current)
    val motion = remember { OrbMotion() }
    val now by rememberUpdatedState(mood)
    val hears by rememberUpdatedState(live)
    var frame by remember { mutableLongStateOf(0L) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, still) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var before = 0L
            while (true) {
                val at = withFrameMillis { it }
                motion.step(now, hears, if (before == 0L) 0.016f else ((at - before) / 1000f).coerceIn(0f, 0.1f), still)
                before = at
                frame = at
                // waiting, it only breathes: half the pictures are plenty
                if (now == OrbMood.REST && motion.calm) delay(24)
            }
        }
    }
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.94f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "orbPress")
    val main = SoulSyncColors.Accent
    val lit = SoulSyncColors.AccentLight
    val neon = SoulSyncColors.AccentNeon
    val ink = SoulSyncColors.OnAccent
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size).graphicsLayer { scaleX = press; scaleY = press }) {
            if (frame < 0) return@Canvas
            drawOrb(motion, main, lit, neon, ink)
        }
        val icon by animateFloatAsState(if (mood == OrbMood.REST) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "orbMic")
        Box(
            Modifier
                .size(size * (OrbMotion.CORE * 2))
                .dpadFocusable(CircleShape)
                .clip(CircleShape)
                .clickable(interactionSource = touch, indication = null, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.Mic, contentDescription = null, tint = ink,
                modifier = Modifier.size(size * 0.17f).graphicsLayer {
                    alpha = icon
                    scaleX = press * (0.6f + 0.4f * icon)
                    scaleY = scaleX
                },
            )
        }
    }
}

/** everything that moves in the orb, one step after the other */
internal class OrbMotion {
    val bars = FloatArray(HearEar.BANDS)
    var loud = 0f
        private set
    /** seconds, for what goes round and breathes */
    var time = 0f
        private set
    /** how much it's listening, and looking: they melt into each other */
    var listen = 0f
        private set
    var search = 0f
        private set
    var part = 0f
        private set

    /** nothing left of the last listen */
    val calm: Boolean get() = listen < 0.01f && search < 0.01f

    fun step(mood: OrbMood, live: HearLive?, seconds: Float, still: Boolean, now: Long = SystemClock.elapsedRealtime()) {
        if (!still) time += seconds
        val slide = if (still) 1f else 1f - 0.004f.pow(seconds)
        listen += ((if (mood == OrbMood.LISTEN) 1f else 0f) - listen) * slide
        search += ((if (mood == OrbMood.SEARCH) 1f else 0f) - search) * slide
        val sound = live?.sound?.takeIf { mood == OrbMood.LISTEN } ?: HearSound.NOTHING
        for (i in bars.indices) bars[i] = HearEar.ease(bars[i], sound.bands[i], seconds)
        loud = HearEar.ease(loud, sound.loud, seconds)
        part = when (mood) {
            OrbMood.REST -> 0f
            OrbMood.LISTEN -> live?.part(now) ?: 0f
            // stopped early, the line runs full by itself
            OrbMood.SEARCH -> part + (1f - part) * slide
        }
    }

    /** the ring at an angle, 0 on top to 1 at the bottom, the same on both sides */
    fun bar(down: Float): Float {
        val at = (1f - down) * (bars.size - 1)
        val i = at.toInt().coerceIn(0, bars.size - 2)
        return bars[i] + (bars[i + 1] - bars[i]) * (at - i)
    }

    /** the two lights going round while it looks. [turn]: 0..1 clockwise from the top */
    fun light(turn: Float): Float {
        fun behind(head: Float) = ((head - turn) % 1f + 1f) % 1f
        val a = (1f - behind(time * 0.42f) / TAIL).coerceAtLeast(0f)
        val b = (1f - behind(time * 0.42f + 0.5f) / TAIL).coerceAtLeast(0f)
        return max(a, b).let { it * it }
    }

    companion object {
        /** the button's radius, of the whole picture's side */
        const val CORE = 0.245f
        private const val TAIL = 0.34f
    }
}

private const val TICKS = 84

private fun DrawScope.drawOrb(m: OrbMotion, main: Color, lit: Color, neon: Color, ink: Color) {
    val side = min(size.width, size.height)
    val c = Offset(size.width / 2, size.height / 2)
    val breath = sin(m.time * 1.5f)
    val r = side * OrbMotion.CORE * (0.965f + 0.012f * breath * (1 - m.listen) + 0.045f * m.loud * m.listen)

    // the light it throws
    val glow = side * (0.44f + 0.02f * breath + 0.06f * m.loud)
    drawCircle(
        Brush.radialGradient(
            0f to main.copy(alpha = 0.50f + 0.25f * m.loud), 0.56f to main.copy(alpha = 0.17f + 0.14f * m.loud), 1f to Color.Transparent,
            center = c, radius = glow,
        ),
        glow, c,
    )

    // waves run out from it: slowly while it waits, with the music while it listens
    val waves = 0.16f * (1 - m.search) * (1 - m.listen) + m.listen * (0.16f + 0.55f * m.loud)
    for (i in 0..2) {
        val p = (m.time * (0.16f + 0.20f * m.listen) + i / 3f) % 1f
        val fade = (1 - p) * (1 - p) * waves
        if (fade > 0.01f) drawCircle(lit.copy(alpha = fade.coerceAtMost(1f)), r * (1.03f + p * 0.92f), c, style = Stroke((1f + 1.6f * (1 - p)).dp.toPx()))
    }

    // the ring: the music, or the two lights
    val inner = r * 1.17f
    val thick = 3.2.dp.toPx()
    for (k in 0 until TICKS) {
        val turn = k / TICKS.toFloat()
        val angle = turn * 2 * PI.toFloat()
        val down = 1f - abs(1f - 2f * turn)
        val sound = m.bar(down)
        val light = if (m.search > 0.01f) m.light(turn) else 0f
        val long = 0.012f + m.listen * (0.03f + 0.52f * sound) + m.search * (0.03f + 0.17f * light)
        val seen = 0.13f + m.listen * (0.14f + 0.73f * sound) + m.search * (0.04f + 0.83f * light)
        val way = Offset(sin(angle), -cos(angle))
        drawLine(
            lerp(neon, main, down).copy(alpha = seen.coerceIn(0f, 1f)),
            c + way * inner, c + way * (inner + r * long), thick, StrokeCap.Round,
        )
    }

    // the button: lit from the top left
    drawCircle(Brush.linearGradient(listOf(neon, lit, main), c - Offset(r * 0.8f, r), c + Offset(r * 0.7f, r)), r, c)
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.34f), Color.Transparent), c - Offset(r * 0.42f, r * 0.55f), r * 1.1f), r, c)
    drawCircle(Color.White.copy(alpha = 0.22f), r - 0.75.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))

    // how much of the listen is over
    val round = max(m.listen, m.search)
    if (round > 0.01f) {
        val at = r * 1.075f
        drawCircle(Color.White.copy(alpha = 0.10f * round), at, c, style = Stroke(2.5.dp.toPx()))
        drawArc(
            Color.White.copy(alpha = 0.92f * round * (1 - 0.6f * m.search)), -90f, 360f * m.part, false,
            c - Offset(at, at), Size(at * 2, at * 2), style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round),
        )
    }
    drawInside(m, c, r, ink)
}

/** in the button: five bars that go with the music, three dots while it looks */
private fun DrawScope.drawInside(m: OrbMotion, c: Offset, r: Float, ink: Color) {
    if (m.listen > 0.02f) for (i in 0..4) {
        val at = m.bars.size * (2 * i + 1) / 10
        val h = r * (0.13f + 0.62f * max(m.bars[at], m.bars[(at + 1).coerceAtMost(m.bars.size - 1)])) * m.listen
        val x = c.x + (i - 2) * r * 0.21f
        drawLine(ink.copy(alpha = m.listen), Offset(x, c.y - h / 2), Offset(x, c.y + h / 2), r * 0.105f, StrokeCap.Round)
    }
    if (m.search > 0.02f) for (i in 0..2) {
        val up = max(0f, sin(m.time * 5f - i * 0.7f))
        drawCircle(ink.copy(alpha = m.search * (0.55f + 0.45f * up)), r * (0.075f + 0.02f * up), Offset(c.x + (i - 1) * r * 0.30f, c.y - r * 0.12f * up))
    }
}

/** what a hand feels: it listens, it knows, it doesn't */
internal object HearTouch {
    fun begins(view: View) = feel(view, HapticFeedbackConstants.CONTEXT_CLICK)
    fun found(view: View) = feel(view, if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
    fun nothing(view: View) = feel(view, if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.VIRTUAL_KEY)

    private fun feel(view: View, what: Int) {
        view.performHapticFeedback(what)
    }
}
