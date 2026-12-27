package net.ssync.app.player.year

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import kotlinx.coroutines.delay
import net.ssync.app.player.SoulSyncArtwork
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.year.YearPage
import net.ssync.player.year.YearStory
import net.ssync.player.year.YearWords
import kotlin.math.roundToInt

internal val SOFT = Color.White.copy(alpha = 0.74f)

/** one page: its words and what it shows. under each other standing, side by side lying down */
@Composable
internal fun YearStage.Poster(title: String, kicker: String? = null, size: Int = 40, after: @Composable ColumnScope.() -> Unit = {}, graphic: @Composable BoxScope.() -> Unit) {
    val head: @Composable () -> Unit = {
        if (kicker != null) Words(kicker, 16, Modifier.rise(this, 80).padding(bottom = dp(6)), FontWeight.SemiBold, look.mark)
        Big(title, size, 3, Modifier.fillMaxWidth().rise(this, 160))
    }
    if (wide) {
        Row(Modifier.fillMaxSize().padding(horizontal = dp(26), vertical = dp(20)), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(0.42f), verticalArrangement = Arrangement.Center) {
                head()
                Spacer(Modifier.height(dp(14)))
                after()
            }
            Spacer(Modifier.width(dp(30)))
            Box(Modifier.weight(0.58f).fillMaxHeight(), contentAlignment = Alignment.Center, content = graphic)
        }
    } else {
        Column(Modifier.fillMaxSize().padding(start = dp(24), end = dp(24), top = dp(26), bottom = dp(30))) {
            head()
            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = dp(20)), contentAlignment = Alignment.Center, content = graphic)
            after()
        }
    }
}

@Composable
internal fun YearStage.Cover(url: String?, modifier: Modifier, person: Boolean = false, px: Int = 480) =
    SoulSyncArtwork(url = art(url), contentDescription = null, modifier = modifier, fallbackIcon = if (person) Icons.Default.Person else Icons.Default.MusicNote, maxPx = px)

/** the year's covers, and its number */
@Composable
internal fun YearStage.OpeningPage(p: YearPage.Opening) = Box(Modifier.fillMaxSize()) {
    if (p.covers.isNotEmpty()) {
        CoverWall(
            p.covers,
            if (wide) Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.62f).fades(Brush.horizontalGradient(0f to there(0f), 0.4f to there(0.42f), 1f to there(0.9f)))
            else Modifier.fillMaxSize().fades(Brush.verticalGradient(0f to there(0.62f), 0.40f to there(0.75f), 0.70f to there(0.07f), 1f to there(0f))),
        )
    }
    Column(edged(Modifier.align(if (wide) Alignment.CenterStart else Alignment.BottomStart).fillMaxWidth(if (wide) 0.56f else 1f))) {
        val (word, number) = p.title.split(' ', limit = 2).let { it.first() to it.getOrElse(1) { "" } }
        // sideways a phone is low: a bigger year ran up against the line on top
        Big(word, if (wide) 40 else 46, 1, Modifier.rise(this@OpeningPage, 300))
        Big(number, if (wide) 100 else 132, 1, Modifier.fillMaxWidth().rise(this@OpeningPage, 420, from = 60), color = look.mark)
        Words("in listening", 22, Modifier.rise(this@OpeningPage, 620), FontWeight.Bold)
        if (p.first != null) Words(p.first!!, 16, Modifier.padding(top = dp(14)).rise(this@OpeningPage, 1_100), color = SOFT, lines = 3)
    }
}

@Composable
private fun YearStage.CoverWall(covers: List<String>, modifier: Modifier) = BoxWithConstraints(modifier.graphicsLayer { clip = true }) {
    val across = 3
    val side = maxWidth / across * 1.12f
    val rows = (maxHeight / side).roundToInt() + 2
    Column(Modifier.graphicsLayer { rotationZ = -9f; scaleX = 1.22f; scaleY = 1.22f; translationY = -36 * u * density * (clock.enter / YearClock.ENTER) }) {
        for (r in 0 until rows) Row {
            for (c in 0 until across) {
                val i = r * across + c
                // the same cover never sits beside itself
                Cover(
                    covers[(i + r * (if (covers.size % across == 0) 1 else 0)) % covers.size],
                    Modifier.size(side).padding(dp(4)).graphicsLayer {
                        val k = grown(60 + (i * 83 % 7) * 70, 700)
                        alpha = k
                        scaleX = 0.82f + 0.18f * k
                        scaleY = scaleX
                    }.clip(RoundedCornerShape(dp(10))),
                    px = 360,
                )
            }
        }
    }
}

@Composable
internal fun YearStage.MinutesPage(p: YearPage.Minutes) = Poster(
    p.title, size = 34,
    after = {
        // under two hours, the number says it already
        if (p.minutes >= 120) Words("That's ${p.inOther} of music.", 19, Modifier.rise(this@MinutesPage, 1_300), FontWeight.SemiBold, lines = 2)
        Row(Modifier.fillMaxWidth().padding(top = dp(20)).rise(this@MinutesPage, 1_700), horizontalArrangement = Arrangement.spacedBy(dp(8))) {
            Figure(p.songs, "song")
            Figure(p.artists, "artist")
            Figure(p.days, "day")
        }
    },
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
        val whole = YearWords.count(p.minutes)
        Big(whole, 120, 1, Modifier.fillMaxWidth().rise(this@MinutesPage, 260, from = 40), color = look.mark) { YearWords.count((p.minutes * grown(300, 1_700)).roundToInt()) }
        Words(if (p.minutes == 1) "minute" else "minutes", 30, Modifier.rise(this@MinutesPage, 420), FontWeight.Black)
    }
}

@Composable
private fun YearStage.Figure(n: Int, of: String) = Column(Modifier.width(dp(98))) {
    Words(YearWords.count(n), 26, weight = FontWeight.Black)
    Words(if (n == 1) of else "${of}s", 14, color = SOFT)
}

private fun there(alpha: Float) = Color.White.copy(alpha = alpha)

/** see-through where [there] says so. fading to a color showed where the picture ends: the page behind it moves */
private fun Modifier.fades(brush: Brush) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    drawRect(brush, blendMode = BlendMode.DstIn)
}

/** words on a picture that fills the screen: as far in as on every other page */
@Composable
private fun YearStage.edged(m: Modifier): Modifier =
    if (LocalIsTv.current) m.padding(horizontal = 48.dp + dp(26), vertical = 27.dp) else m.safeDrawingPadding().padding(horizontal = dp(24), vertical = dp(if (wide) 8 else 22))

/** a picture from edge to edge with words on it: the artist, the song */
@Composable
private fun YearStage.Portrait(url: String?, person: Boolean, words: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize()) {
    val g = look.ground
    val fade = if (wide) Brush.horizontalGradient(0f to there(0f), 0.3f to there(0.28f), 0.62f to there(0.85f), 1f to there(1f))
        else Brush.verticalGradient(0f to there(1f), 0.45f to there(1f), 0.74f to there(0.45f), 1f to there(0f))
    Box((if (wide) Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.62f) else Modifier.fillMaxWidth().fillMaxHeight(0.74f)).fades(fade).graphicsLayer { clip = true }) {
        Cover(url, Modifier.fillMaxSize().graphicsLayer {
            // it settles slowly
            val k = 1.12f - 0.12f * grown(0, 4_000)
            scaleX = k
            scaleY = k
            alpha = grown(0, 700)
        }, person, px = 1080)
        // the buttons over it
        Box(Modifier.fillMaxWidth().height(dp(130)).background(Brush.verticalGradient(listOf(g.copy(alpha = 0.7f), g.copy(alpha = 0f)))))
    }
    // a white cover and a long name: the words keep something dark behind them
    val behind = if (wide) Modifier else Modifier.background(Brush.verticalGradient(0f to g.copy(alpha = 0f), 0.22f to g.copy(alpha = 0.6f), 1f to g.copy(alpha = 0.3f)))
    Column(edged(Modifier.align(if (wide) Alignment.CenterStart else Alignment.BottomStart).fillMaxWidth(if (wide) 0.56f else 1f).then(behind)), content = words)
}

@Composable
internal fun YearStage.TopArtistPage(p: YearPage.TopArtist) = Portrait(p.artist.image, person = true) {
    Words(p.title, 17, Modifier.rise(this@TopArtistPage, 500), FontWeight.SemiBold, look.mark)
    Big(p.artist.name, 60, 3, Modifier.fillMaxWidth().padding(vertical = dp(6)).rise(this@TopArtistPage, 640, from = 40))
    Words("${plays(p.artist.plays)}, ${p.share}% of your year", 18, Modifier.rise(this@TopArtistPage, 1_000), FontWeight.SemiBold, lines = 2)
    val months = p.artist.monthsOnTop
    if (months >= 2) Words("Your most played artist in $months months", 16, Modifier.padding(top = dp(4)).rise(this@TopArtistPage, 1_250), color = SOFT, lines = 2)
    else p.artist.song?.takeIf { it.isNotBlank() }?.let { Words("Mostly \u201C$it\u201D", 16, Modifier.padding(top = dp(4)).rise(this@TopArtistPage, 1_250), color = SOFT, lines = 2) }
}

@Composable
internal fun YearStage.TopSongPage(p: YearPage.TopSong) = Portrait(p.song.image, person = false) {
    Words(p.title, 17, Modifier.rise(this@TopSongPage, 300), FontWeight.SemiBold, look.mark)
    Big(p.song.name, 54, 3, Modifier.fillMaxWidth().padding(vertical = dp(6)).rise(this@TopSongPage, 440, from = 40))
    p.song.artist?.let { Words(it, 20, Modifier.rise(this@TopSongPage, 760), FontWeight.SemiBold, lines = 2) }
    Words(plays(p.song.plays) + (p.since?.let { ", the first on $it" } ?: ""), 16, Modifier.padding(top = dp(4)).rise(this@TopSongPage, 1_000), color = SOFT, lines = 2)
}

internal fun plays(n: Int) = if (n == 1) "1 play" else "${YearWords.count(n)} plays"

/** five in a row, the first one bigger */
@Composable
internal fun YearStage.RankPage(title: String, rows: List<YearStory.Entry>, people: Boolean) = Poster(title) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(dp(if (wide) 8 else 12))) {
        rows.forEachIndexed { i, e -> RankRow(i, e, people) }
    }
}

@Composable
private fun YearStage.RankRow(i: Int, e: YearStory.Entry, people: Boolean) = Row(Modifier.fillMaxWidth().rise(this, 420 + i * 130), verticalAlignment = Alignment.CenterVertically) {
    val side = if (wide) (if (i == 0) 76 else 48) else if (i == 0) 104 else 58
    Words("${i + 1}", if (i == 0) 30 else 20, Modifier.width(dp(34)), FontWeight.Black, if (i == 0) look.mark else SOFT)
    Cover(e.image, Modifier.size(dp(side)).clip(if (people) CircleShape else RoundedCornerShape(dp(8))), people, px = 320)
    Column(Modifier.weight(1f).padding(start = dp(14))) {
        Words(e.name, if (i == 0) 24 else 17, weight = FontWeight.Bold, lines = 2)
        // a long name gives way, the count doesn't
        Row {
            e.artist?.takeIf { !people }?.let {
                Words(it, 14, Modifier.weight(1f, fill = false), color = SOFT)
                Words(" \u00B7 ", 14, color = SOFT)
            }
            Words(plays(e.plays), 14, color = SOFT)
        }
    }
}

/** two by two, as big as there's room for */
@Composable
internal fun YearStage.AlbumsPage(p: YearPage.Albums) = Poster(p.title) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val gap = dp(16)
        val words = dp(44)
        val lines = (p.rows.size + 1) / 2
        val side: Dp = min((maxWidth - gap) / 2, (maxHeight - gap * (lines - 1)) / lines - words)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            p.rows.chunked(2).forEachIndexed { r, two ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    two.forEachIndexed { c, e ->
                        val i = r * 2 + c
                        Column(Modifier.width(side).rise(this@AlbumsPage, 380 + i * 170, from = 40)) {
                            Cover(e.image, Modifier.size(side).clip(RoundedCornerShape(dp(10))))
                            Words(e.name, 15, Modifier.padding(top = dp(6)), FontWeight.Bold)
                            Words(plays(e.plays), 13, color = SOFT)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun YearStage.FoundPage(p: YearPage.Found) = Poster(p.title) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(dp(if (wide) 10 else 16))) {
        p.rows.forEachIndexed { i, e ->
            Row(Modifier.fillMaxWidth().rise(this@FoundPage, 420 + i * 160), verticalAlignment = Alignment.CenterVertically) {
                Cover(e.image, Modifier.size(dp(if (wide) 62 else 76)).clip(CircleShape), person = true, px = 320)
                Column(Modifier.weight(1f).padding(start = dp(14))) {
                    Words(e.name, 19, weight = FontWeight.Bold, lines = 2)
                    Words(listOfNotNull(YearWords.day(e.firstPlayed)?.let { "Since $it" }, plays(e.plays)).joinToString(" \u00B7 "), 14, color = SOFT)
                }
            }
        }
    }
}

/** four songs, one right. [onDone] when it's been answered and looked at */
@Composable
internal fun YearStage.GuessPage(p: YearPage.Guess, first: FocusRequester?, goesOn: Boolean, onDone: () -> Unit) {
    var picked by rememberSaveable(p.title) { mutableIntStateOf(-1) }
    LaunchedEffect(picked) {
        if (picked >= 0 && goesOn) {
            delay(3_200L)
            onDone()
        }
    }
    val right = p.options[p.right]
    Poster(p.title, after = {
        val said = when (picked) {
            -1 -> "Pick one."
            p.right -> "You know yourself. ${plays(right.plays)}."
            else -> "It was \u201C${right.name}\u201D, with ${plays(right.plays)}."
        }
        Words(said, 18, Modifier.rise(this@GuessPage, 900), FontWeight.SemiBold, if (picked < 0) SOFT else Color.White, lines = 3)
    }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(dp(if (wide) 8 else 12))) {
            p.options.forEachIndexed { i, e ->
                GuessRow(e, state = if (picked < 0) null else i == p.right, mine = i == picked, modifier = Modifier.rise(this@GuessPage, 420 + i * 120).then(if (i == 0 && first != null) Modifier.focusRequester(first) else Modifier)) {
                    if (picked < 0) picked = i else onDone()
                }
            }
        }
    }
}

@Composable
private fun YearStage.GuessRow(e: YearStory.Entry, state: Boolean?, mine: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(dp(14))
    val edge = if (state == true) look.mark else if (mine) Color.White.copy(alpha = 0.5f) else Color.Transparent
    Row(
        modifier.fillMaxWidth().graphicsLayer { if (state == false) alpha *= if (mine) 0.75f else 0.4f }
            .clip(shape).background(Color.White.copy(alpha = if (state == true) 0.2f else 0.1f)).border(dp(2), edge, shape)
            .dpadFocusable(shape).clickable(role = Role.Button, onClick = onClick).padding(dp(10)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(e.image, Modifier.size(dp(if (wide) 46 else 56)).clip(RoundedCornerShape(dp(7))), px = 240)
        Column(Modifier.weight(1f).padding(horizontal = dp(12))) {
            Words(e.name, 17, weight = FontWeight.Bold, lines = 2)
            e.artist?.let { Words(it, 14, color = SOFT) }
        }
        if (state != null) Words("${e.plays}", 18, weight = FontWeight.Black, color = if (state) look.mark else Color.White)
    }
}
