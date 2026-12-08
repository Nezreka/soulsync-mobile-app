package net.ssync.app.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.VideoChapter
import net.ssync.player.VideoMarker
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * the tv video player's timeline. the part already watched is a wave that
 * moves while the video plays and lies flat when it's paused; chapters are
 * gaps in the track, intros and credits are tinted, and what's buffered
 * shows ahead of the head.
 *
 * Left and Right move a preview head (ten seconds, then thirty, then a minute
 * while a key is held) with the frame and the time above it. the seek is
 * made once, when the presses stop (or OK, or Down), so a converted stream
 * starts over once rather than once a press. Back drops the preview.
 * Down always goes to play/pause ([onDown]); Up is the stars above, if any.
 */
@Composable
internal fun TvWavyTimeline(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    isPlaying: Boolean,
    chapters: List<VideoChapter>,
    markers: List<VideoMarker>,
    focusRequester: FocusRequester,
    onSeek: (Long) -> Unit,
    onTogglePlay: () -> Unit,
    onDown: () -> Unit,
    onUp: () -> Boolean,
    onActivity: () -> Unit,
    /** the frame at a time, drawn above the preview head; null: none to show */
    thumbnail: (@Composable (Long) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    var previewMs by remember { mutableStateOf<Long?>(null) }
    var pressNonce by remember { mutableIntStateOf(0) }
    val seekNow by rememberUpdatedState(onSeek)

    fun commit() {
        val at = previewMs ?: return
        previewMs = null
        seekNow(at)
    }

    // the presses stopped: seek once
    LaunchedEffect(pressNonce) {
        if (previewMs == null) return@LaunchedEffect
        delay(SCRUB_SETTLE_MS)
        commit()
    }
    // the timeline lost the focus mid-preview: keep what was picked
    LaunchedEffect(focused) {
        if (!focused) commit()
    }

    val shownMs = previewMs ?: positionMs
    val chapter = remember(chapters, shownMs / 1000L) { TimelineMath.chapterAt(chapters, shownMs) }

    Column(modifier = modifier.fillMaxWidth()) {
        // the preview's frame and time, riding above the head
        // no height of its own: the bubble is drawn above the track, so the
        // controls never jump when a preview starts or ends
        BoxWithConstraints(Modifier.fillMaxWidth().height(0.dp)) {
            val at = previewMs
            if (at != null && durationMs > 0L) {
                val widthPx = constraints.maxWidth
                var bubblePx by remember { mutableIntStateOf(0) }
                val headPx = (TimelineMath.fraction(at, durationMs) * widthPx).roundToInt()
                val x = (headPx - bubblePx / 2).coerceIn(0, (widthPx - bubblePx).coerceAtLeast(0))
                Box(
                    Modifier
                        .layout { measurable, c ->
                            val p = measurable.measure(c.copy(minWidth = 0, minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
                            bubblePx = p.width
                            layout(0, 0) { p.place(x, -p.height) }
                        }
                        .padding(bottom = 8.dp),
                ) {
                    if (thumbnail != null) {
                        thumbnail(at)
                    } else {
                        TimeChip(at, chapter?.title)
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .focusRequester(focusRequester)
                .onFocusChanged { focused = it.isFocused || it.hasFocus }
                .focusable()
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val native = ev.nativeKeyEvent
                    when (native.keyCode) {
                        android.view.KeyEvent.KEYCODE_DPAD_LEFT,
                        android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (durationMs <= 0L) return@onPreviewKeyEvent true
                            val dir = if (native.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                            val step = TimelineMath.step(native.repeatCount, durationMs)
                            previewMs = ((previewMs ?: positionMs) + dir * step).coerceIn(0L, durationMs)
                            pressNonce++
                            onActivity()
                            true
                        }
                        android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                        android.view.KeyEvent.KEYCODE_ENTER -> {
                            if (native.repeatCount > 0) return@onPreviewKeyEvent true
                            if (previewMs != null) commit() else onTogglePlay()
                            onActivity()
                            true
                        }
                        android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {
                            commit()
                            onDown()
                            onActivity()
                            true
                        }
                        android.view.KeyEvent.KEYCODE_DPAD_UP -> {
                            commit()
                            onActivity()
                            onUp()
                        }
                        android.view.KeyEvent.KEYCODE_BACK -> {
                            // a preview going: Back drops it, the player stays
                            if (previewMs != null) {
                                previewMs = null
                                onActivity()
                                true
                            } else {
                                false
                            }
                        }
                        else -> false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            WaveTrack(
                positionMs = positionMs,
                previewMs = previewMs,
                durationMs = durationMs,
                bufferedMs = bufferedMs,
                waving = isPlaying && previewMs == null,
                focused = focused,
                chapters = chapters,
                markers = markers,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatClock(shownMs),
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = when {
                    chapter != null -> chapter.title
                    focused && previewMs == null -> "◀ ▶ to skip  ·  hold to go faster  ·  OK to pause"
                    else -> ""
                },
                color = if (chapter != null) Color.White.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.55f),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Text(
                text = if (durationMs > 0L) "-" + formatClock((durationMs - shownMs).coerceAtLeast(0L)) else "--:--",
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

/** the track itself: chapters as gaps, the watched part a moving wave */
@Composable
private fun WaveTrack(
    positionMs: Long,
    previewMs: Long?,
    durationMs: Long,
    bufferedMs: Long,
    waving: Boolean,
    focused: Boolean,
    chapters: List<VideoChapter>,
    markers: List<VideoMarker>,
) {
    val density = LocalDensity.current
    val amp by animateFloatAsState(
        targetValue = if (waving) (if (focused) 4.2f else 3.2f) else 0f,
        animationSpec = tween(420),
        label = "waveAmp",
    )
    val thick by animateFloatAsState(if (focused) 6f else 4f, tween(160), label = "trackThick")
    val headR by animateFloatAsState(if (focused) 9f else 6f, tween(160), label = "headR")
    // the wave only runs while it can be seen moving
    val phase = if (amp > 0.05f) {
        val t = rememberInfiniteTransition(label = "wave")
        t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "phase").value
    } else {
        0f
    }
    val gaps = remember(chapters, durationMs) { TimelineMath.chapterCuts(chapters, durationMs) }
    val spans = remember(markers, durationMs) { TimelineMath.markerSpans(markers, durationMs) }
    val accent = SoulSyncColors.AccentLight

    Canvas(Modifier.fillMaxWidth().height(40.dp)) {
        val w = size.width
        val cy = size.height / 2f
        val px = with(density) { 1.dp.toPx() }
        val stroke = thick * px
        val head = TimelineMath.fraction(positionMs, durationMs) * w
        val buffered = (TimelineMath.fraction(bufferedMs, durationMs) * w).coerceAtLeast(head)
        val gapPx = 3f * px

        // the track ahead, broken at each chapter
        drawSegments(0f, w, gaps, w, gapPx, Color.White.copy(alpha = 0.20f), cy, stroke)
        if (buffered > head) drawSegments(head, buffered, gaps, w, gapPx, Color.White.copy(alpha = 0.36f), cy, stroke)
        // intros, recaps and credits, tinted along the track
        for ((a, b) in spans) {
            val x0 = (a * w).coerceAtLeast(head)
            val x1 = b * w
            if (x1 > x0) drawLine(accent.copy(alpha = 0.55f), Offset(x0, cy), Offset(x1, cy), stroke, StrokeCap.Round)
        }

        // what's been watched: a wave while it plays, a line when it's still
        if (head > 0f) {
            val brush = Brush.horizontalGradient(listOf(accent, Color.White), startX = 0f, endX = head.coerceAtLeast(1f))
            if (amp > 0.05f) {
                val a = amp * px
                val wavelength = 34f * px
                val path = Path()
                var x = 0f
                path.moveTo(0f, cy + a * sin(phase))
                while (x < head) {
                    x = (x + 2f * px).coerceAtMost(head)
                    // eases into the head, so the wave meets it on the line
                    val ease = ((head - x) / (wavelength * 0.75f)).coerceIn(0f, 1f)
                    path.lineTo(x, cy + a * ease * sin(phase + x / wavelength * 2f * PI.toFloat()))
                }
                drawPath(path, brush, style = Stroke(width = stroke, cap = StrokeCap.Round))
            } else {
                drawLine(brush, Offset(0f, cy), Offset(head, cy), stroke, StrokeCap.Round)
            }
        }

        // where a preview would go: the stretch to it, and a ring
        if (previewMs != null) {
            val p = TimelineMath.fraction(previewMs, durationMs) * w
            drawLine(Color.White.copy(alpha = 0.55f), Offset(minOf(head, p), cy), Offset(maxOf(head, p), cy), stroke, StrokeCap.Round)
            drawCircle(Color.White.copy(alpha = 0.22f), radius = 16f * px, center = Offset(p, cy))
            drawCircle(Color.White, radius = 9f * px, center = Offset(p, cy), style = Stroke(width = 3f * px))
        }

        // the head, with a soft glow when the timeline has the focus
        if (focused) drawCircle(Color.White.copy(alpha = 0.22f), radius = headR * px * 2.1f, center = Offset(head, cy))
        drawCircle(Color.White, radius = headR * px, center = Offset(head, cy))
    }
}

private fun DrawScope.drawSegments(
    from: Float,
    to: Float,
    cuts: List<Float>,
    width: Float,
    gap: Float,
    color: Color,
    cy: Float,
    stroke: Float,
) {
    var start = from
    for (c in cuts) {
        val x = c * width
        if (x <= start || x >= to) continue
        val end = x - gap / 2f
        if (end > start) drawLine(color, Offset(start, cy), Offset(end, cy), stroke, StrokeCap.Round)
        start = x + gap / 2f
    }
    if (to > start) drawLine(color, Offset(start, cy), Offset(to, cy), stroke, StrokeCap.Round)
}

@Composable
private fun TimeChip(ms: Long, chapter: String?) {
    Column(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.78f))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(formatClock(ms), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        if (!chapter.isNullOrBlank()) {
            Spacer(Modifier.height(1.dp))
            Text(chapter, color = Color.White.copy(alpha = 0.75f), fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun formatClock(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

private const val SCRUB_SETTLE_MS = 750L

/** the timeline's arithmetic, apart so it can be tested */
internal object TimelineMath {
    fun fraction(ms: Long, durationMs: Long): Float =
        if (durationMs > 0L) (ms.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    /** a press's step: ten seconds, thirty once held, a minute (or a hundredth of a long film) held longer */
    fun step(repeatCount: Int, durationMs: Long): Long = when {
        repeatCount < 4 -> 10_000L
        repeatCount < 14 -> 30_000L
        else -> maxOf(60_000L, durationMs / 100L)
    }

    /** the chapter playing at [ms] (the last one started), null without chapters */
    fun chapterAt(chapters: List<VideoChapter>, ms: Long): VideoChapter? =
        chapters.lastOrNull { it.startMs <= ms }?.takeIf { it.title.isNotBlank() }

    /** where chapters begin, as fractions, past the very start */
    fun chapterCuts(chapters: List<VideoChapter>, durationMs: Long): List<Float> =
        if (durationMs <= 0L) emptyList()
        else chapters.map { fraction(it.startMs, durationMs) }.filter { it > 0.005f && it < 0.995f }.sorted()

    /** intros, recaps and credits, as fraction pairs */
    fun markerSpans(markers: List<VideoMarker>, durationMs: Long): List<Pair<Float, Float>> {
        if (durationMs <= 0L) return emptyList()
        val total = durationMs / 1000.0
        return markers.filter { it.end > it.start }.map {
            (it.start / total).toFloat().coerceIn(0f, 1f) to (it.end / total).toFloat().coerceIn(0f, 1f)
        }
    }
}
