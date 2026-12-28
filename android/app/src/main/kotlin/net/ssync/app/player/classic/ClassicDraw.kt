package net.ssync.app.player.classic

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import net.ssync.player.classic.ClassicBars
import net.ssync.player.classic.ClassicMap
import net.ssync.player.classic.ClassicText
import net.ssync.player.classic.Key
import net.ssync.player.classic.Piece
import net.ssync.player.classic.Spot
import net.ssync.player.classic.Toggle

/** what the little screen shows. a tap goes round */
internal enum class ClassicScreen { BARS, WAVE, NOTHING }

/** everything the player shows at one moment */
internal class ClassicFrame(
    /** the line of words, as wide as it is */
    val words: String,
    /** how many letters it has moved on */
    val moved: Int = 0,
    /** the same line in the phone's letters, for a title the skin can't write */
    val written: TextLayoutResult? = null,
    val seconds: Long? = null,
    val left: Boolean = false,
    val state: State = State.STOPPED,
    /** the clock is dark every other second while paused */
    val dark: Boolean = false,
    val kbps: Int? = null,
    val khz: Int? = null,
    val channels: Int = 0,
    /** 0..1, null: there's nothing to seek in */
    val place: Float? = null,
    val volume: Float = 0.7f,
    /** -1..1 */
    val balance: Float = 0f,
    val on: Set<Toggle> = emptySet(),
    val held: Any? = null,
    val screen: ClassicScreen = ClassicScreen.BARS,
    val bars: ClassicBars? = null,
    val wave: FloatArray? = null,
) {
    enum class State { PLAYING, PAUSED, STOPPED }
}

/** a slider under a finger */
internal enum class Slider { PLACE, VOLUME, BALANCE }

/** four letters wide between the end of the line and its start */
internal const val GAP = "  ***  "

internal fun DrawScope.drawClassic(look: ClassicLook, f: ClassicFrame) = scale(size.width / ClassicMap.WIDTH, size.height / ClassicMap.HEIGHT, Offset.Zero) {
    fun put(p: Piece, x: Int, y: Int) {
        val sheet = look.sheets[p.sheet] ?: return
        // plenty of skins have a sheet cut short. what isn't there isn't drawn
        val w = minOf(p.w, sheet.width - p.x)
        val h = minOf(p.h, sheet.height - p.y)
        if (w <= 0 || h <= 0) return
        drawImage(sheet, IntOffset(p.x, p.y), IntSize(w, h), IntOffset(x, y), IntSize(w, h), filterQuality = FilterQuality.None)
    }
    fun put(p: Piece, at: Spot) = put(p, at.x, at.y)
    fun words(text: String, at: Spot) = ClassicText.pieces(text).forEachIndexed { i, p -> if ((i + 1) * ClassicText.W <= at.w) put(p, at.x + i * ClassicText.W, at.y) }

    put(ClassicMap.BODY, 0, 0)
    put(ClassicMap.TITLE, 0, 0)
    put(ClassicMap.STRIP, ClassicMap.STRIP_AT)

    put(when (f.state) { ClassicFrame.State.PLAYING -> ClassicMap.PLAYING; ClassicFrame.State.PAUSED -> ClassicMap.PAUSED; else -> ClassicMap.STOPPED }, ClassicMap.STATE_AT)
    val at = f.seconds
    if (at != null && f.state != ClassicFrame.State.STOPPED && !f.dark) {
        if (f.left) if (look.wholeMinus) put(ClassicMap.MINUS_EX, ClassicMap.MINUS_EX_AT) else put(ClassicMap.MINUS, ClassicMap.MINUS_AT)
        clock(at).forEachIndexed { i, n -> put(ClassicMap.digit(n), ClassicMap.DIGITS[i]) }
    }
    screen(look, f)

    if (f.written != null) {
        clipRect(ClassicMap.NAME.x.toFloat(), ClassicMap.NAME.y - 3f, (ClassicMap.NAME.x + ClassicMap.NAME.w).toFloat(), ClassicMap.NAME.y + ClassicMap.NAME.h + 4f) {
            val wide = f.written.size.width
            val y = ClassicMap.NAME.y + ClassicMap.NAME.h / 2f - f.written.size.height / 2f
            val x = ClassicMap.NAME.x - if (wide > ClassicMap.NAME.w) (f.moved * ClassicText.W % (wide + 24)).toFloat() else 0f
            drawText(f.written, look.ink, Offset(x, y))
            if (wide > ClassicMap.NAME.w) drawText(f.written, look.ink, Offset(x + wide + 24, y))
        }
    } else {
        val fit = ClassicMap.NAME.w / ClassicText.W
        val line = if (f.words.length <= fit) f.words.padEnd(fit) else (f.words + GAP).let { l -> l.substring(f.moved % l.length) + l + l }.take(fit)
        words(line, ClassicMap.NAME)
    }
    f.kbps?.let { words(rate(it).padStart(3), ClassicMap.KBPS) }
    f.khz?.let { words(it.toString().padStart(2), ClassicMap.KHZ) }
    put(ClassicMap.mono(f.channels == 1), ClassicMap.MONO_AT)
    put(ClassicMap.stereo(f.channels >= 2), ClassicMap.STEREO_AT)

    put(ClassicMap.volumeRail(f.volume), ClassicMap.VOLUME)
    put(ClassicMap.volumeGrip(f.held == Slider.VOLUME), ClassicMap.gripAt(ClassicMap.VOLUME, ClassicMap.GRIP, f.volume), ClassicMap.VOLUME.y + 1)
    put(ClassicMap.balanceRail(f.balance), ClassicMap.BALANCE)
    put(ClassicMap.balanceGrip(f.held == Slider.BALANCE), ClassicMap.gripAt(ClassicMap.BALANCE, ClassicMap.GRIP, (f.balance + 1f) / 2f), ClassicMap.BALANCE.y + 1)
    put(ClassicMap.PLACE_RAIL, ClassicMap.PLACE)
    if (f.place != null && f.state != ClassicFrame.State.STOPPED) {
        put(ClassicMap.placeGrip(f.held == Slider.PLACE), ClassicMap.gripAt(ClassicMap.PLACE, ClassicMap.PLACE_GRIP, f.place), ClassicMap.PLACE.y)
    }

    Key.entries.forEach { k -> if (k != Key.ABOUT) put(if (f.held == k) k.down else k.up, k.spot) }
    Toggle.entries.forEach { t ->
        val on = t in f.on
        put(if (f.held == t) (if (on) t.onDown else t.offDown) else if (on) t.on else t.off, t.spot)
    }
}

private fun DrawScope.screen(look: ClassicLook, f: ClassicFrame) {
    val s = ClassicMap.SCREEN
    val c = look.colors
    if (c.size < 24 || f.screen == ClassicScreen.NOTHING || f.state == ClassicFrame.State.STOPPED) return
    fun box(x: Int, y: Int, w: Int, h: Int, color: Color) = drawRect(color, Offset((s.x + x).toFloat(), (s.y + y).toFloat()), Size(w.toFloat(), h.toFloat()))
    box(0, 0, s.w, s.h, c[0])
    for (y in 1 until s.h step 2) for (x in 0 until s.w step 2) box(x, y, 1, 1, c[1])
    if (f.screen == ClassicScreen.BARS) f.bars?.let { b ->
        for (i in 0 until b.count) {
            val tall = (b.at[i] * 15f + 0.5f).toInt()
            for (k in 0 until tall) box(i * 4, s.h - 1 - k, 3, 1, c[2 + (15 - k).coerceIn(0, 15)])
            val top = (b.peak[i] * 15f + 0.5f).toInt()
            if (top > 0) box(i * 4, s.h - 1 - top, 3, 1, c[23])
        }
    } else f.wave?.let { w ->
        var was = -1
        for (x in 0 until s.w) {
            val y = (7.5f - w[x * w.size / s.w].coerceIn(-1f, 1f) * 7.5f).toInt().coerceIn(0, 15)
            val from = if (was < 0) y else was
            // the further from the middle, the further down the list of five
            for (k in minOf(from, y)..maxOf(from, y)) box(x, k, 1, 1, c[18 + (kotlin.math.abs(k - 7.5f) / 1.7f).toInt().coerceIn(0, 4)])
            was = y
        }
    }
}

/** four digits: minutes and seconds, and for a book hours and minutes */
internal fun clock(seconds: Long): List<Int> {
    val s = seconds.coerceAtLeast(0L)
    val (a, b) = if (s < 6_000) s / 60 to s % 60 else (s / 3_600).coerceAtMost(99) to s / 60 % 60
    return listOf((a / 10).toInt(), (a % 10).toInt(), (b / 10).toInt(), (b % 10).toInt())
}

/** three letters are all there's room for: 1411 is "14h", as it always was */
internal fun rate(kbps: Int): String = if (kbps < 1_000) kbps.toString() else "${(kbps / 100).coerceAtMost(99)}h"
