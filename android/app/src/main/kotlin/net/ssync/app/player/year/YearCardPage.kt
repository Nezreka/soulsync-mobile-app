package net.ssync.app.player.year

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.ssync.player.year.YearPage
import net.ssync.player.year.YearStory
import net.ssync.player.year.YearWords
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** who somebody was this year, with a mark made of their own hours */
@Composable
internal fun YearStage.YouPage(p: YearPage.You, hours: List<Int>) = Poster(p.self.name, kicker = p.title, size = 52, after = {
    Words(p.self.line, 20, Modifier.rise(this@YouPage, 1_100), FontWeight.SemiBold, lines = 3)
    Words(p.self.why, 16, Modifier.padding(top = dp(10)).rise(this@YouPage, 1_500), color = SOFT, lines = 3)
}) { Mark(hours, Modifier.fillMaxSize()) }

/** a round of 96 lines, long where the most was played. nobody else's looks the same */
@Composable
internal fun YearStage.Mark(hours: List<Int>, modifier: Modifier) = Canvas(modifier) {
    val c = Offset(size.width / 2, size.height / 2)
    val out = min(size.width, size.height) / 2
    val most = (hours.maxOrNull() ?: 0).coerceAtLeast(1)
    val turn = grown(200, 3_200) * 0.5f
    for (ring in 0..2) {
        val base = out * (0.30f + ring * 0.17f)
        for (i in 0 until RAYS) {
            val at = (i + ring * 13) % RAYS * 24f / RAYS
            val a = hours.getOrElse(at.toInt()) { 0 }
            val b = hours.getOrElse((at.toInt() + 1) % 24) { 0 }
            val n = (a + (b - a) * (at - at.toInt())) / most
            val angle = (i.toFloat() / RAYS * 2 * PI).toFloat() + (if (ring % 2 == 0) turn else -turn)
            val way = Offset(cos(angle), sin(angle))
            val long = out * (0.02f + 0.30f * n) * grown(250 + ring * 260 + i * 6, 900)
            drawLine(look.mark.copy(alpha = 0.95f - ring * 0.3f), c + way * base, c + way * (base + long), out * 0.012f, StrokeCap.Round)
        }
    }
    drawCircle(Brush.radialGradient(listOf(look.mark.copy(alpha = 0.55f), look.mark.copy(alpha = 0f)), c, out * 0.3f), out * 0.3f, c)
}

private const val RAYS = 96

/** the whole year on one card, to keep or to send. [shot]: what's in the picture */
@Composable
internal fun YearStage.CardPage(p: YearPage.Card, shot: Modifier, buttons: @Composable () -> Unit) {
    if (wide) {
        Row(Modifier.fillMaxSize().padding(horizontal = dp(26), vertical = dp(8)), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(0.7f).rise(this@CardPage, 100, from = 40).then(shot).background(look.ground).padding(dp(8))) { Card(p) }
            Column(Modifier.weight(0.3f).padding(start = dp(20)), verticalArrangement = Arrangement.spacedBy(dp(10))) { buttons() }
        }
    } else {
        Column(Modifier.fillMaxSize().padding(horizontal = dp(10)), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.rise(this@CardPage, 100, from = 40).then(shot).background(look.ground).padding(dp(10))) { Card(p) }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = dp(14), vertical = dp(12)), verticalArrangement = Arrangement.spacedBy(dp(8))) { buttons() }
        }
    }
}

@Composable
private fun YearStage.Card(p: YearPage.Card) {
    val shape = RoundedCornerShape(dp(22))
    val s = p.story
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(look.mark.copy(alpha = 0.42f), Color(0xFF14141D), Color(0xFF14141D))))
            .border(1.dp, Color.White.copy(alpha = 0.16f), shape).padding(dp(if (wide) 16 else 18)),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Words(p.title + " in listening", 15, weight = FontWeight.SemiBold, color = look.mark)
                Big(p.self.name, 32, 2, Modifier.fillMaxWidth().padding(top = dp(2)))
            }
            s.artists.firstOrNull()?.let { Cover(it.image, Modifier.padding(start = dp(12)).size(dp(if (wide) 64 else 78)).clip(CircleShape), person = true) }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = dp(if (wide) 10 else 16)), horizontalArrangement = Arrangement.SpaceBetween) {
            Fact(YearWords.count(s.totals.minutes.roundToInt()), "minutes")
            Fact(YearWords.count(s.totals.plays), "plays")
            Fact(YearWords.count(s.totals.artists), "artists")
            if (s.streak.days >= 3) Fact("${s.streak.days}", "days in a row")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(dp(14))) {
            Five("Top artists", s.artists, Modifier.weight(1f))
            Five("Top songs", s.tracks, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(top = dp(if (wide) 10 else 16)), verticalAlignment = Alignment.CenterVertically) {
            Words(s.genres.firstOrNull()?.genre?.let { "Mostly $it" } ?: YearWords.long(s.totals.minutes), 14, Modifier.weight(1f), FontWeight.SemiBold)
            Words("SoulSync", 14, weight = FontWeight.Black, color = SOFT)
        }
    }
}

@Composable
private fun YearStage.Fact(n: String, of: String) = Column {
    Words(n, 21, weight = FontWeight.Black)
    Words(of, 12, color = SOFT)
}

@Composable
private fun YearStage.Five(title: String, rows: List<YearStory.Entry>, modifier: Modifier) = Column(modifier) {
    Words(title, 13, Modifier.padding(bottom = dp(4)), color = SOFT)
    rows.take(5).forEachIndexed { i, e ->
        Row(Modifier.padding(vertical = dp(if (wide) 2 else 3))) {
            Words("${i + 1}", 15, Modifier.width(dp(18)), FontWeight.Black, look.mark)
            Words(e.name, 15, Modifier.weight(1f), FontWeight.SemiBold)
        }
    }
}
