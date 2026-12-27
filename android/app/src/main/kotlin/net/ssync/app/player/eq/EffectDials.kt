package net.ssync.app.player.eq

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.app.player.skins.rememberFeel
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.eq.MusicEqualizer
import net.ssync.player.fx.Effect
import net.ssync.player.fx.Effects
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * five dials for what the bands can't do. a finger pulls one sideways, or taps
 * it on and off; a remote takes hold of it with OK, and lets go with OK or back
 */
@Composable
internal fun EffectDials(eq: MusicEqualizer, set: Effects) {
    val tv = LocalIsTv.current
    var last by remember { mutableStateOf<Effect?>(null) }
    var held by remember { mutableStateOf<Effect?>(null) }
    fun turn(e: Effect, to: Int, kept: Boolean) = eq.set(kept) { it.copy(effects = it.effects.with(e, to)) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.05f)).padding(horizontal = 10.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Effects", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (set.any) Pill("All off") { eq.set { it.copy(effects = Effects.NONE) } }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Effect.entries.forEach { e ->
                Dial(
                    e, set[e], held == e, Modifier.weight(1f),
                    onHold = { on -> held = if (on) e else held.takeIf { it != e }; if (on) last = e },
                    onTurn = { to, kept -> last = e; turn(e, to, kept) },
                    onDone = eq::keep,
                )
            }
        }
        // set on the classic player: here you can see it's on, and put it back
        if (set.balance != 0) Row(Modifier.padding(start = 6.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (set.balance < 0) "Balance ${-set.balance}% to the left" else "Balance ${set.balance}% to the right", color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(end = 10.dp))
            Pill("Back to the middle") { eq.set { it.copy(effects = it.effects.copy(balance = 0)) } }
        }
        val hint = if (tv) "OK takes hold of a dial, the arrows turn it." else "Pull a dial sideways, or tap it. For songs only."
        Text(
            if (held != null && tv) "Up and down turn it. OK when it's right." else last?.says ?: hint,
            color = SoulSyncColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp),
        )
    }
}

@Composable
private fun Dial(e: Effect, at: Int, held: Boolean, modifier: Modifier, onHold: (Boolean) -> Unit, onTurn: (Int, Boolean) -> Unit, onDone: () -> Unit) {
    val tv = LocalIsTv.current
    val feel = rememberFeel()
    val now by rememberUpdatedState(at)
    val shape = RoundedCornerShape(14.dp)
    val worked = if (tv) {
        Modifier.onFocusChanged { if (!it.hasFocus) onHold(false) }
            .onPreviewKeyEvent { ev -> held && turned(ev.key, ev.type == KeyEventType.KeyDown, onHold) { by -> onTurn(now + by, true) } }
            .tvArtFocus(shape).clickable { onHold(true) }
    } else {
        Modifier.pointerInput(e) {
            var from = 0f
            detectHorizontalDragGestures(
                onDragStart = { from = now.toFloat(); onHold(true) },
                onDragEnd = { onHold(false); onDone() },
                onDragCancel = { onHold(false); onDone() },
            ) { change, by ->
                change.consume()
                // the whole dial in about half a phone's width
                val before = from.roundToInt()
                from = (from + by / 1.7f / density).coerceIn(0f, 100f)
                val to = from.roundToInt()
                if (to != before) {
                    if (to == 0 || to == 100 || to / 10 != before / 10) feel.tick()
                    onTurn(to, false)
                }
            }
        }.clickable { onTurn(if (now > 0) 0 else 50, true) }
    }
    Column(
        modifier.clip(shape).then(worked).semantics {
            contentDescription = e.label
            progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..100f, 19)
            setProgress { to -> onTurn(to.roundToInt(), true); true }
        }.padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val shown by animateFloatAsState(at / 100f, label = "dial")
        Box(Modifier.fillMaxWidth(0.84f).widthIn(max = 64.dp).aspectRatio(1f), contentAlignment = Alignment.Center) {
            Knob(shown, held)
            Text(if (at == 0) "Off" else "$at", color = Color.White.copy(alpha = if (at == 0) 0.6f else 1f), fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        Text(e.label, color = Color.White.copy(alpha = if (at > 0 || held) 1f else 0.7f), fontSize = 11.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
    }
}

/** from seven o'clock round to five */
@Composable
private fun Knob(at: Float, held: Boolean) {
    val accent = SoulSyncColors.Accent
    val light = SoulSyncColors.AccentLight
    Canvas(Modifier.fillMaxSize()) {
        val line = size.minDimension * 0.085f
        val box = Size(size.width - line, size.height - line)
        val corner = Offset(line / 2, line / 2)
        val r = size.minDimension / 2 - line * 1.9f
        drawArc(Color.White.copy(alpha = 0.13f), FROM, SWEEP, false, corner, box, style = Stroke(line, cap = StrokeCap.Round))
        if (at > 0.004f) drawArc(if (held) light else accent, FROM, SWEEP * at, false, corner, box, style = Stroke(line, cap = StrokeCap.Round))
        drawCircle(Brush.linearGradient(listOf(Color(0xFF343442), Color(0xFF1B1B24)), Offset(0f, 0f), Offset(size.width, size.height)), r)
        val a = ((FROM + SWEEP * at) * PI / 180).toFloat()
        val way = Offset(cos(a), sin(a))
        drawLine(Color.White.copy(alpha = if (at > 0.004f || held) 0.95f else 0.45f), center + way * (r * 0.72f), center + way * (r * 0.94f), line * 0.7f, StrokeCap.Round)
    }
}

private const val FROM = 135f
private const val SWEEP = 270f

/** a dial somebody has hold of with a remote */
private fun turned(key: Key, down: Boolean, onHold: (Boolean) -> Unit, by: (Int) -> Unit): Boolean {
    when (key) {
        Key.DirectionUp, Key.DirectionRight -> if (down) by(5)
        Key.DirectionDown, Key.DirectionLeft -> if (down) by(-5)
        // let go when the key comes up again: the page behind would hear the rest of it
        Key.DirectionCenter, Key.Enter, Key.Back -> if (!down) onHold(false)
        else -> return false
    }
    return true
}
