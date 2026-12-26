package net.ssync.app.player.year

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import net.ssync.player.year.YearPage
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** a page's colors: the ground, two lights over it, and the one for what matters most */
internal class YearLook(val ground: Color, val one: Color, val two: Color, val mark: Color)

private fun look(ground: Long, one: Long, two: Long, mark: Long) = YearLook(Color(ground), Color(one), Color(two), Color(mark))

internal fun lookOf(page: YearPage): YearLook = when (page) {
    is YearPage.Opening -> look(0xFF170A2B, 0xFF7C3AED, 0xFFE4572E, 0xFFFFB86B)
    is YearPage.Minutes -> look(0xFF04201C, 0xFF10B981, 0xFF0E7490, 0xFF6EE7B7)
    is YearPage.Months -> look(0xFF1A1033, 0xFF6366F1, 0xFFDB2777, 0xFFF9A8D4)
    is YearPage.TopArtist -> look(0xFF0C0A12, 0xFF3B2A5C, 0xFF1E293B, 0xFFFDE68A)
    is YearPage.Artists -> look(0xFF260B12, 0xFFE11D48, 0xFFC2410C, 0xFFFDA4AF)
    // the four lines are read by their color: a plain ground, no lights
    is YearPage.Race -> look(0xFF12101C, 0xFF12101C, 0xFF12101C, 0xFFFFFFFF)
    is YearPage.Albums -> look(0xFF08182F, 0xFF2563EB, 0xFF0891B2, 0xFF93C5FD)
    is YearPage.Guess -> look(0xFF271304, 0xFFD97706, 0xFFB91C1C, 0xFFFCD34D)
    is YearPage.TopSong -> look(0xFF0C0A12, 0xFF4C1D95, 0xFF7F1D1D, 0xFFFDE68A)
    is YearPage.Songs -> look(0xFF1E0A26, 0xFFA21CAF, 0xFF6D28D9, 0xFFF0ABFC)
    is YearPage.Genres -> look(0xFF041F1A, 0xFF0D9488, 0xFF3F6212, 0xFF5EEAD4)
    is YearPage.Decades -> look(0xFF261507, 0xFFB45309, 0xFF7C2D12, 0xFFFDBA74)
    is YearPage.Found -> look(0xFF051E29, 0xFF0891B2, 0xFF4338CA, 0xFF67E8F9)
    is YearPage.Calendar -> look(0xFF0A1410, 0xFF14532D, 0xFF134E4A, 0xFF4ADE80)
    is YearPage.Clock -> look(0xFF0B0F2A, 0xFF3730A3, 0xFF9A3412, 0xFFFDBA74)
    is YearPage.You -> page.self.color.let { YearLook(Color(0xFF0B0B12), Color(it).copy(alpha = 0.8f), Color(it).copy(alpha = 0.4f), Color(it)) }
    is YearPage.Card -> page.self.color.let { YearLook(Color(0xFF0B0B12), Color(it).copy(alpha = 0.6f), Color(it).copy(alpha = 0.3f), Color(it)) }
}

/** how long a page stays by itself. nothing: it waits */
internal fun YearPage.lasts(): Int? = when (this) {
    is YearPage.Guess, is YearPage.Card -> null
    is YearPage.Race -> 8_500
    is YearPage.Calendar, is YearPage.Artists, is YearPage.Songs, is YearPage.You -> 7_500
    else -> 6_500
}

/** where a page is: what has come in so far, and how much of its time is gone */
@Stable
internal class YearClock(private val still: Boolean) {
    /** ms, up to [ENTER]: after that nothing on the page moves in any more */
    var enter by mutableFloatStateOf(if (still) ENTER else 0f)
        private set
    var gone by mutableFloatStateOf(if (still) 1f else 0f)
        private set

    suspend fun run(lasts: Int?, onEnd: () -> Unit) {
        if (still) return
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            // a frame that took long isn't time somebody saw
            val d = ((now - last) / 1_000_000f).coerceAtMost(100f)
            last = now
            if (enter < ENTER) enter = min(ENTER, enter + d)
            if (lasts == null) {
                gone = 1f
                if (enter >= ENTER) return
            } else {
                gone = min(1f, gone + d / lasts)
                if (gone >= 1f) return onEnd()
            }
        }
    }

    companion object { const val ENTER = 5_000f }
}

/**
 * what a page is drawn with. [u] is its own unit: it's laid out 360 by 640
 * standing and 720 by 380 lying down, and looks the same on every screen
 */
@Stable
internal class YearStage(val u: Float, val wide: Boolean, val look: YearLook, val clock: YearClock, val art: (String?) -> String?) {
    fun dp(v: Int): Dp = (v * u).dp
    fun dp(v: Float): Dp = (v * u).dp

    /** 0 to 1 from [at] ms on, quick at first */
    fun grown(at: Int, over: Int = 640): Float {
        val k = 1f - ((clock.enter - at) / over).coerceIn(0f, 1f)
        return 1f - k * k * k
    }
}

/** comes up into its place, [at] ms after the page opened */
internal fun Modifier.rise(s: YearStage, at: Int, from: Int = 22): Modifier = graphicsLayer {
    val k = s.grown(at)
    alpha = k
    translationY = (1f - k) * from * s.u * density
}

/** the page's size, whatever size the phone's letters are. small print still grows a little */
@Composable
internal fun YearStage.sp(v: Int): TextUnit = with(LocalDensity.current) { (dp(v) * (if (v <= 18) fontScale.coerceIn(1f, 1.2f) else 1f)).toSp() }

/** words of one size */
@Composable
internal fun YearStage.Words(text: String, size: Int, modifier: Modifier = Modifier, weight: FontWeight = FontWeight.Medium, color: Color = Color.White, align: TextAlign? = null, lines: Int = 1) =
    Text(text, color = color, fontSize = sp(size), lineHeight = 1.25.em, fontWeight = weight, textAlign = align, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = modifier)

/** big words, as big as [size] and smaller until they fit in [lines] without breaking a word */
@Composable
internal fun YearStage.Big(text: String, size: Int, lines: Int, modifier: Modifier = Modifier, least: Int = 20, align: TextAlign = TextAlign.Start, color: Color = Color.White, shown: () -> String = { text }) = BoxWithConstraints(modifier) {
    val ruler = rememberTextMeasurer()
    val density = LocalDensity.current
    val room = constraints.maxWidth
    val style = remember(text, room, size, u, density) {
        val word = text.split(' ', '\n').maxByOrNull { it.length }.orEmpty()
        fun at(v: Float) = with(density) { TextStyle(fontSize = dp(v).toSp(), lineHeight = 1.02.em, letterSpacing = (-0.03).em, fontWeight = FontWeight.Black, textAlign = align, fontFeatureSettings = "tnum") }
        var v = size.toFloat()
        while (v > least) {
            val one = ruler.measure(word, at(v), softWrap = false, maxLines = 1).size.width <= room
            if (one && !ruler.measure(text, at(v), maxLines = lines, constraints = Constraints(maxWidth = room)).hasVisualOverflow) break
            v *= 0.93f
        }
        at(v)
    }
    Text(shown(), style = style, color = color, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

/** slow lights behind the page */
@Composable
internal fun YearLights(look: YearLook, seconds: () -> Float) = Canvas(Modifier.fillMaxSize()) {
    drawRect(look.ground)
    if (look.one == look.ground) return@Canvas
    val t = seconds() * 0.22f
    val r = size.maxDimension * 0.62f
    val a = Offset(size.width * (0.18f + 0.16f * cos(t)), size.height * (0.16f + 0.08f * sin(t * 1.3f)))
    val b = Offset(size.width * (0.88f + 0.12f * sin(t * 0.8f)), size.height * (0.84f + 0.08f * cos(t * 1.1f)))
    drawCircle(Brush.radialGradient(listOf(look.one.copy(alpha = look.one.alpha * 0.62f), look.one.copy(alpha = 0f)), a, r), r, a)
    drawCircle(Brush.radialGradient(listOf(look.two.copy(alpha = look.two.alpha * 0.55f), look.two.copy(alpha = 0f)), b, r), r, b)
}
