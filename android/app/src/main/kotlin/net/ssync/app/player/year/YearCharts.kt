package net.ssync.app.player.year

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import net.ssync.player.year.YearPage
import net.ssync.player.year.YearWords
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val REST = Color.White.copy(alpha = 0.34f)
private val HAIR = Color.White.copy(alpha = 0.16f)

/** one column of a chart: round at the top, square where it stands */
private fun DrawScope.column(x: Float, top: Float, width: Float, bottom: Float, color: Color, round: Float) {
    if (bottom - top < 0.5f) return
    val r = CornerRadius(min(round, bottom - top))
    drawPath(Path().apply { addRoundRect(RoundRect(Rect(x, top, x + width, bottom), topLeft = r, topRight = r)) }, color)
}

private fun DrawScope.said(ruler: TextMeasurer, text: String, style: TextStyle, center: Float, top: Float, alpha: Float = 1f) {
    val m = ruler.measure(text, style)
    drawText(m, topLeft = Offset((center - m.size.width / 2f).coerceIn(0f, (size.width - m.size.width).coerceAtLeast(0f)), top), alpha = alpha)
}

/** columns with a word under each: the tallest is the one the page is about, and carries its number */
@Composable
private fun YearStage.Columns(values: List<Int>, under: List<String>, best: Int, label: (Int) -> String, every: Boolean, spoken: String) {
    val ruler = rememberTextMeasurer()
    val name = TextStyle(color = SOFT, fontSize = sp(14), fontWeight = FontWeight.SemiBold)
    val number = TextStyle(color = Color.White, fontSize = sp(if (every) 15 else 18), fontWeight = FontWeight.Black)
    Canvas(Modifier.fillMaxWidth().fillMaxHeight(if (wide) 0.86f else 0.8f).semantics { contentDescription = spoken }) {
        val slot = size.width / values.size
        val width = min(slot * 0.62f, 24f * u * density * (if (values.size < 9) 1.5f else 1f))
        val floor = size.height - ruler.measure("M", name).size.height - 8f * u * density
        val head = ruler.measure("0", number).size.height + 6f * u * density
        val most = values.max().coerceAtLeast(1)
        values.forEachIndexed { i, v ->
            val k = grown(420 + i * 70, 800)
            val tall = (floor - head) * v / most * k
            val x = slot * i + slot / 2
            column(x - width / 2, floor - tall, width, floor, if (i == best) look.mark else REST, 4f * u * density)
            if ((every || i == best) && v > 0) said(ruler, label(v), number, x, floor - tall - head, grown(900 + i * 70))
            said(ruler, under[i], name, x, floor + 8f * u * density)
        }
        drawLine(HAIR, Offset(0f, floor), Offset(size.width, floor), density)
    }
}

@Composable
internal fun YearStage.MonthsPage(p: YearPage.Months) = Poster(p.title, after = {
    val best = p.months[p.best]
    Words("${plays(best.plays)}" + (best.artist?.let { ", mostly $it" } ?: "") + ".", 18, Modifier.rise(this@MonthsPage, 1_500), FontWeight.SemiBold, lines = 2)
}) {
    Columns(
        p.months.map { it.plays }, p.months.map { YearWords.month(it.month).take(1) }, p.best, { YearWords.count(it) }, every = false,
        spoken = p.months.joinToString { "${YearWords.month(it.month)} ${it.plays}" },
    )
}

@Composable
internal fun YearStage.DecadesPage(p: YearPage.Decades) {
    val best = p.rows.indices.maxBy { p.rows[it].plays }
    Poster("${p.title} the ${short(p.rows[best].decade)}", after = {
        p.average?.let { Words("On average, your music came out in $it.", 18, Modifier.rise(this@DecadesPage, 1_400), FontWeight.SemiBold, lines = 2) }
    }) {
        // a very old library has more of them than fit
        val rows = p.rows.sortedByDescending { it.plays }.take(8).sortedBy { it.decade }
        Columns(
            rows.map { it.plays }, rows.map { short(it.decade) }, rows.indexOf(p.rows[best]), { v -> share(rows.first { it.plays == v }.share) }, every = true,
            spoken = rows.joinToString { "${it.decade}s ${share(it.share)}" },
        )
    }
}

private fun short(decade: Int) = if (decade in 1920..1999) "${decade % 100}s" else "${decade}s"

private fun share(of: Double) = (of * 100).let { if (it > 0 && it < 1) "<1%" else "${it.roundToInt()}%" }

/** a bar for each, the longest one first */
@Composable
internal fun YearStage.GenresPage(p: YearPage.Genres) = Poster(p.title, kicker = "Mostly ${p.rows.first().genre}") {
    val most = p.rows.maxOf { it.share }.coerceAtLeast(0.01)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(dp(if (wide) 14 else 22))) {
        p.rows.forEachIndexed { i, g ->
            Column(Modifier.fillMaxWidth().rise(this@GenresPage, 380 + i * 110)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Words(g.genre.replaceFirstChar(Char::uppercase), if (i == 0) 24 else 18, Modifier.weight(1f), FontWeight.Bold)
                    Words(share(g.share), if (i == 0) 24 else 18, weight = FontWeight.Black)
                }
                Canvas(Modifier.padding(top = dp(6)).fillMaxWidth().height(dp(if (i == 0) 16 else 10))) {
                    val w = (size.width * (g.share / most).toFloat() * grown(500 + i * 110, 900))
                    val r = CornerRadius(min(4f * u * density, size.height / 2))
                    drawPath(Path().apply { addRoundRect(RoundRect(Rect(0f, 0f, w, size.height), topRight = r, bottomRight = r)) }, if (i == 0) look.mark else REST)
                }
            }
        }
    }
}

/** checked for color blindness on this page's ground. each belongs to its artist, wherever they come in */
private val LANES = listOf(Color(0xFF338CED), Color(0xFFE76624), Color(0xFF00A888), Color(0xFFD28E05))

/** who was ahead, month by month */
@Composable
internal fun YearStage.RacePage(p: YearPage.Race) = Poster(p.title, after = {
    p.names.forEachIndexed { i, n ->
        Row(Modifier.fillMaxWidth().padding(vertical = dp(4)).rise(this@RacePage, 500 + i * 120), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(dp(12)).clip(CircleShape).background(LANES[i]))
            Words(n, 17, Modifier.weight(1f).padding(horizontal = dp(10)), FontWeight.Bold)
            Words(YearWords.count(p.months.last().second[i]), 17, weight = FontWeight.Black)
        }
    }
}) {
    val ruler = rememberTextMeasurer()
    val name = TextStyle(color = SOFT, fontSize = sp(13), fontWeight = FontWeight.SemiBold)
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = p.names.mapIndexed { i, n -> "$n ${p.months.last().second[i]}" }.joinToString() }) {
        val floor = size.height - ruler.measure("M", name).size.height - 8f * u * density
        val dot = 6f * u * density
        val most = p.months.last().second.max().coerceAtLeast(1)
        val last = p.months.size - 1
        fun x(m: Float) = dot + (size.width - dot * 2) * m / last
        fun y(v: Float) = floor - (floor - dot * 2) * v / most
        for (q in 0..3) drawLine(HAIR, Offset(0f, floor - (floor - dot * 2) * q / 3f), Offset(size.width, floor - (floor - dot * 2) * q / 3f), density)
        val now = last * grown(500, 3_600)
        p.months.forEachIndexed { m, (label, _) -> said(ruler, label.take(1), name, x(m.toFloat()), floor + 8f * u * density, if (m <= now + 0.5f) 1f else 0.35f) }
        // the one in front is drawn last
        for (lane in p.names.indices.reversed()) {
            fun at(m: Int) = p.months[m].second[lane].toFloat()
            val path = Path().apply { moveTo(x(0f), y(at(0))) }
            val whole = now.toInt()
            for (m in 1..whole) path.lineTo(x(m.toFloat()), y(at(m)))
            val end = if (whole < last) at(whole) + (at(whole + 1) - at(whole)) * (now - whole) else at(last)
            path.lineTo(x(now), y(end))
            drawPath(path, LANES[lane], style = Stroke(3f * u * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val head = Offset(x(now), y(end))
            drawCircle(look.ground, dot + 2f * u * density, head)
            drawCircle(LANES[lane], dot, head)
        }
    }
}

/** every day of the year, a square each: the brighter, the more was played */
@Composable
internal fun YearStage.CalendarPage(p: YearPage.Calendar) = Poster(p.title, after = {
    if (p.peak != null) Words(p.peak!!, 17, Modifier.rise(this@CalendarPage, 1_800), FontWeight.SemiBold, lines = 3)
    Row(Modifier.padding(top = dp(12)).rise(this@CalendarPage, 2_000), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dp(4))) {
        Words("Less", 13, Modifier.padding(end = dp(4)), color = SOFT)
        for (step in 0..4) Box(Modifier.size(dp(12)).clip(RoundedCornerShape(dp(2))).background(shade(step)))
        Words("More", 13, Modifier.padding(start = dp(4)), color = SOFT)
    }
}) {
    val ruler = rememberTextMeasurer()
    val name = TextStyle(color = SOFT, fontSize = sp(13), fontWeight = FontWeight.SemiBold)
    val months = remember(p) { generateSequence(YearMonth.from(p.from)) { it.plusMonths(1) }.takeWhile { it <= YearMonth.from(p.to) }.toList().takeLast(12) }
    // a day far above the rest would leave the others all alike: the top step starts at the busiest tenth
    val steps = remember(p) { p.days.values.sorted().let { v -> listOf(0.35, 0.65, 0.9).map { v[((v.size - 1) * it).roundToInt()] } } }
    val across = if (wide) 4 else 3
    val down = (months.size + across - 1) / across
    val spoken = "${p.days.size} days with music, the longest run ${p.streak} days"
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = spoken }) {
        val word = ruler.measure("Jan", name).size.height + 4f * u * density
        val gap = 14f * u * density
        val cell = min((size.width - gap * (across - 1)) / across / 7f, ((size.height - gap * (down - 1)) / down - word) / 6f)
        val left = (size.width - cell * 7 * across - gap * (across - 1)) / 2
        val top = (size.height - (cell * 6 + word) * down - gap * (down - 1)) / 2
        months.forEachIndexed { i, month ->
            val x = left + (i % across) * (cell * 7 + gap)
            val y = top + (i / across) * (cell * 6 + word + gap)
            drawText(ruler.measure(YearWords.month(month.toString()).take(3), name), topLeft = Offset(x, y), alpha = grown(300 + i * 90))
            month(this@CalendarPage, p, month, steps, Offset(x, y + word), cell, 380 + i * 90)
        }
    }
}

/** a month's days, monday first, coming in one after the other */
private fun DrawScope.month(s: YearStage, p: YearPage.Calendar, month: YearMonth, steps: List<Int>, at: Offset, cell: Float, opens: Int) {
    val before = month.atDay(1).dayOfWeek.value - 1
    val side = cell - 2f * s.u * density
    val round = CornerRadius(side * 0.2f)
    for (d in 1..month.lengthOfMonth()) {
        val day: LocalDate = month.atDay(d)
        if (day > p.to) return
        val n = p.days[day] ?: 0
        val step = if (n == 0) 0 else 1 + steps.count { n > it }
        val spot = before + d - 1
        drawRoundRect(s.shade(step), Offset(at.x + (spot % 7) * cell, at.y + (spot / 7) * cell), Size(side, side), round, alpha = s.grown(opens + d * 12, 400))
    }
}

private fun YearStage.shade(step: Int): Color = if (step == 0) Color.White.copy(alpha = 0.10f) else lerp(look.ground, look.mark, 0.28f + 0.24f * (step - 1))

/** the day around: midnight at the top, a ray for each hour */
@Composable
internal fun YearStage.ClockPage(p: YearPage.Clock) = Poster(p.title, after = {
    if (p.weekday != null) Words("And ${p.weekday} was your day.", 19, Modifier.rise(this@ClockPage, 1_600), FontWeight.SemiBold)
}) {
    val ruler = rememberTextMeasurer()
    val small = TextStyle(color = SOFT, fontSize = sp(13), fontWeight = FontWeight.SemiBold)
    val big = TextStyle(color = Color.White, fontSize = sp(40), fontWeight = FontWeight.Black)
    val share = (p.hours[p.peakHour] * 100.0 / p.hours.sum().coerceAtLeast(1)).roundToInt()
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = p.hours.mapIndexed { h, n -> "${YearWords.hour(h)} $n" }.joinToString() }) {
        val c = Offset(size.width / 2, size.height / 2)
        val out = min(size.width, size.height) / 2 - ruler.measure("M", small).size.height * 1.3f
        val from = out * 0.44f
        val most = p.hours.max().coerceAtLeast(1)
        p.hours.forEachIndexed { h, n ->
            val a = (h / 24f * 2 * PI - PI / 2).toFloat()
            val way = Offset(cos(a), sin(a))
            val long = (out - from) * (0.04f + 0.96f * n / most) * grown(350 + h * 45, 800)
            drawLine(if (h == p.peakHour) look.mark else REST, c + way * from, c + way * (from + long), out * 0.075f, StrokeCap.Round)
        }
        for ((h, word) in listOf(0 to "Midnight", 6 to "6 am", 12 to "Noon", 18 to "6 pm")) {
            val m = ruler.measure(word, small)
            val a = (h / 24f * 2 * PI - PI / 2).toFloat()
            // beside the ring at the sides, above and under it at the top and the bottom
            val reach = out + m.size.height * 0.75f
            val at = Offset(c.x + cos(a) * (reach + (m.size.width - m.size.height) / 2f) - m.size.width / 2f, c.y + sin(a) * reach - m.size.height / 2f)
            drawText(m, topLeft = Offset(at.x.coerceIn(0f, size.width - m.size.width), at.y))
        }
        val n = ruler.measure("$share%", big)
        val of = ruler.measure("of your plays", small)
        drawText(n, topLeft = Offset(c.x - n.size.width / 2f, c.y - n.size.height * 0.68f), alpha = grown(1_000))
        drawText(of, topLeft = Offset(c.x - of.size.width / 2f, c.y + n.size.height * 0.26f), alpha = grown(1_150))
    }
}
