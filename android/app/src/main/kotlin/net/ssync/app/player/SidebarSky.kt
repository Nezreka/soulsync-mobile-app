package net.ssync.app.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.player.Holiday
import net.ssync.player.HolidayId
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.SidebarWeather
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * the sky over the sidebar's header, the app's take on the manager's sidebar
 * weather (webui/src/shell/sidebar-weather.ts): the server's scene for this
 * profile, day or night, and the holiday when decorations are on. one clock
 * drives a few dozen particles, drawn behind the name and faint enough that
 * it never fights the words.
 */
internal object SidebarSkyState {
    val weather = mutableStateOf<SidebarWeather?>(null)
}

/** keeps [SidebarSkyState] fresh: now, then every 15 minutes (the server caches the provider) */
@Composable
internal fun SidebarSkyUpdater(api: PlayerApiClient) {
    LaunchedEffect(api.baseUrl) {
        while (true) {
            when (val r = api.fetchSidebarWeather()) {
                is MusicApiResult.Success -> SidebarSkyState.weather.value = r.data
                else -> Unit // an older server or weather off: no sky, the plain header
            }
            delay(15 * 60_000L)
        }
    }
}

/** the scene behind [content]; just [content] when there's no weather */
@Composable
internal fun SidebarSky(
    modifier: Modifier = Modifier,
    /** off for the collapsed rail: no room, and nothing to see */
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val weather = SidebarSkyState.weather.value?.takeIf { enabled }
    Box(modifier) {
        if (weather != null) {
            val holiday = remember(weather) { weather.holiday() }
            SkyCanvas(weather, holiday, Modifier.matchParentSizeCompat())
            content()
            val label = listOfNotNull(weather.tempLabel, holiday?.label ?: weather.condition).joinToString(" · ")
            if (label.isNotBlank()) {
                Text(
                    text = label,
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 6.dp),
                )
            }
        } else {
            content()
        }
    }
}

private fun Modifier.matchParentSizeCompat(): Modifier = this.then(Modifier.fillMaxSize())

private data class Mote(val x: Float, val y: Float, val speed: Float, val size: Float, val phase: Float)

@Composable
private fun SkyCanvas(weather: SidebarWeather, holiday: Holiday?, modifier: Modifier) {
    val clock = rememberInfiniteTransition(label = "sidebarSky")
    // one 12s loop; every particle reads its place off it
    val t by clock.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(12_000, easing = LinearEasing), RepeatMode.Restart),
        label = "sidebarSkyT",
    )
    val motes = remember(weather.scene) {
        val r = java.util.Random(weather.scene.hashCode().toLong())
        List(if (weather.scene == "clear") 18 else 34) {
            Mote(r.nextFloat(), r.nextFloat(), 0.6f + r.nextFloat() * 0.9f, 0.6f + r.nextFloat() * 0.8f, r.nextFloat())
        }
    }
    val christmasSnow = holiday?.id == HolidayId.CHRISTMAS && holiday.isDay
    Canvas(modifier.alpha(0.9f)) {
        // the sky: a faint wash, day blue or night navy, so the name stays the loudest thing
        val top = if (weather.isDay) Color(0xFF3B82F6) else Color(0xFF1E1B4B)
        drawRect(Brush.verticalGradient(listOf(top.copy(alpha = 0.22f), Color.Transparent)))
        when {
            weather.scene == "snow" || christmasSnow -> snow(motes, t)
            weather.scene == "rain" -> rain(motes, t)
            weather.scene == "wind" -> wind(motes, t)
            weather.isDay -> sun(t)
            else -> stars(motes, t)
        }
        when (holiday?.id) {
            HolidayId.CHRISTMAS -> lights(t, holiday.isDay)
            HolidayId.HALLOWEEN -> bats(t)
            HolidayId.THANKSGIVING -> leaves(motes, t)
            HolidayId.NEW_YEAR -> fireworks(t, listOf(Color(0xFFFDE68A), Color(0xFF93C5FD), Color(0xFFF9A8D4)))
            HolidayId.LUNAR_NEW_YEAR -> {
                lanterns(t)
                fireworks(t, listOf(Color(0xFFFF5C48), Color(0xFFFFC860), Color(0xFFFFE8AA)))
            }
            null -> Unit
        }
    }
}

private fun DrawScope.snow(motes: List<Mote>, t: Float) {
    motes.forEach { m ->
        val y = ((m.y + t * m.speed * 0.5f) % 1f) * size.height
        val x = (m.x * size.width + sin((t * 2 * PI * m.speed + m.phase * 6).toFloat()) * 6f)
        drawCircle(Color.White.copy(alpha = 0.55f), radius = 1.6f * m.size * density, center = Offset(x, y))
    }
}

private fun DrawScope.rain(motes: List<Mote>, t: Float) {
    motes.forEach { m ->
        val y = ((m.y + t * m.speed * 3f) % 1f) * size.height
        val x = m.x * size.width
        drawLine(
            Color(0xFFBFDBFE).copy(alpha = 0.45f),
            Offset(x, y), Offset(x - 2f * density, y + 7f * density * m.size),
            strokeWidth = 1.1f * density, cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.wind(motes: List<Mote>, t: Float) {
    motes.take(14).forEach { m ->
        val x = ((m.x + t * m.speed * 1.4f) % 1f) * size.width
        val y = m.y * size.height
        drawLine(
            Color.White.copy(alpha = 0.22f),
            Offset(x, y), Offset(x + 18f * density * m.size, y),
            strokeWidth = 1f * density, cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.sun(t: Float) {
    val pulse = 1f + 0.06f * sin((t * 2 * PI).toFloat())
    val c = Offset(size.width * 0.9f, size.height * 0.08f)
    drawCircle(
        Brush.radialGradient(listOf(Color(0xFFFDE68A).copy(alpha = 0.35f), Color.Transparent), center = c, radius = size.height * 0.9f * pulse),
        radius = size.height * 0.9f * pulse, center = c,
    )
}

private fun DrawScope.stars(motes: List<Mote>, t: Float) {
    motes.forEach { m ->
        val twinkle = 0.25f + 0.45f * ((sin((t * 2 * PI * m.speed + m.phase * 6).toFloat()) + 1f) / 2f)
        drawCircle(Color.White.copy(alpha = twinkle), radius = 0.9f * m.size * density, center = Offset(m.x * size.width, m.y * size.height * 0.8f))
    }
}

private val BULBS = listOf(Color(0xFFEF4444), Color(0xFF22C55E), Color(0xFFFACC15), Color(0xFF3B82F6))

private fun DrawScope.lights(t: Float, big: Boolean) {
    // a sagging string of bulbs along the top, each blinking in turn
    val n = if (big) 14 else 10
    for (i in 0 until n) {
        val fx = (i + 0.5f) / n
        val sag = sin((fx * PI).toFloat()) * 5f * density
        val c = Offset(fx * size.width, 3f * density + sag)
        val on = ((t * n * 2).toInt() + i) % 3 != 0
        val color = BULBS[i % BULBS.size]
        if (on) drawCircle(color.copy(alpha = 0.35f), radius = 5f * density, center = c)
        drawCircle(color.copy(alpha = if (on) 0.95f else 0.4f), radius = 2.2f * density, center = c)
    }
}

private fun DrawScope.bats(t: Float) {
    // two bats crossing, wings beating
    listOf(0f, 0.5f).forEachIndexed { i, off ->
        val p = (t + off) % 1f
        val x = p * size.width
        val y = size.height * (0.25f + 0.2f * i) + sin((p * 4 * PI).toFloat()) * 4f * density
        val flap = sin((t * 60 * PI).toFloat()) * 3f * density
        val c = Color(0xFFFB923C).copy(alpha = 0.7f)
        drawLine(c, Offset(x - 6f * density, y - flap), Offset(x, y), strokeWidth = 1.6f * density, cap = StrokeCap.Round)
        drawLine(c, Offset(x + 6f * density, y - flap), Offset(x, y), strokeWidth = 1.6f * density, cap = StrokeCap.Round)
    }
}

private val LEAVES = listOf(Color(0xFFF97316), Color(0xFFDC2626), Color(0xFFEAB308))

private fun DrawScope.leaves(motes: List<Mote>, t: Float) {
    motes.take(10).forEachIndexed { i, m ->
        val y = ((m.y + t * m.speed * 0.6f) % 1f) * size.height
        val x = m.x * size.width + sin((t * 2 * PI * m.speed + m.phase * 6).toFloat()) * 10f
        drawOval(LEAVES[i % LEAVES.size].copy(alpha = 0.7f), topLeft = Offset(x, y), size = androidx.compose.ui.geometry.Size(5f * density, 3f * density))
    }
}

private fun DrawScope.fireworks(t: Float, colors: List<Color>) {
    // three bursts on their own beat: grow, then fade
    listOf(0.2f to 0f, 0.55f to 0.33f, 0.85f to 0.66f).forEachIndexed { i, (fx, off) ->
        val p = (t * 3f + off) % 1f
        val c = Offset(size.width * fx, size.height * (0.3f + 0.15f * (i % 2)))
        val r = p * 14f * density
        val a = (1f - p).coerceIn(0f, 1f) * 0.8f
        val color = colors[i % colors.size]
        for (k in 0 until 8) {
            val ang = k * PI / 4
            drawCircle(color.copy(alpha = a), radius = 1.3f * density, center = Offset(c.x + (cos(ang) * r).toFloat(), c.y + (sin(ang) * r).toFloat()))
        }
    }
}

private fun DrawScope.lanterns(t: Float) {
    listOf(0.15f, 0.5f, 0.85f).forEachIndexed { i, fx ->
        val swing = sin((t * 2 * PI + i).toFloat()) * 2f * density
        val c = Offset(size.width * fx + swing, 9f * density)
        drawCircle(Color(0xFFFF5C48).copy(alpha = 0.3f), radius = 7f * density, center = c)
        drawOval(Color(0xFFEF4444).copy(alpha = 0.85f), topLeft = Offset(c.x - 4f * density, c.y - 3f * density), size = androidx.compose.ui.geometry.Size(8f * density, 6f * density))
    }
}
