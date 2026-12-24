package net.ssync.app.games

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.pairing.theme.SoulSyncColors

/** something the in-game menu does. [on]: a switch, and whether it's on */
internal class HudAction(
    val label: String,
    val icon: ImageVector,
    val help: String,
    val on: Boolean? = null,
    /** asked twice: it can't be undone */
    val twice: String? = null,
    val run: () -> Unit,
)

/** how the stream runs: its name, what it's set to, and what that means */
internal class HudSetting(val label: String, val value: String, val help: String, val run: () -> Unit)

/** how a number from the stream reads at a glance */
internal enum class HudHealth(val color: Color) { GOOD(Color(0xFF3DDC84)), FAIR(Color(0xFFFFC24B)), POOR(Color(0xFFFF6B6B)) }

internal object HudStats {
    /** [target]: what the game itself runs at, when the host says: a 30 fps game at 30 is fine */
    fun fps(fps: Int, target: Double?): HudHealth {
        val of = fps / (target?.takeIf { it > 1 } ?: 60.0)
        return if (of >= 0.93) HudHealth.GOOD else if (of >= 0.75) HudHealth.FAIR else HudHealth.POOR
    }

    fun delay(ms: Int): HudHealth = if (ms <= 25) HudHealth.GOOD else if (ms <= 60) HudHealth.FAIR else HudHealth.POOR
    fun loss(pct: Double): HudHealth = if (pct < 0.5) HudHealth.GOOD else if (pct < 2) HudHealth.FAIR else HudHealth.POOR

    /** the picture that's coming in, as a TV's own label would say it: "4K HDR" */
    fun picture(size: String?, hdr: Boolean): String? {
        val lines = size?.substringAfter('×', "")?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        return (if (lines >= 2100) "4K" else "${lines}p") + if (hdr) " HDR" else ""
    }
}

private val EDGE = 48.dp

/**
 * the tv's in-game menu: along the bottom, the game still in view above it.
 * what you came for is a row of big buttons; how the stream runs sits under
 * them, and a line says what the one you're on does.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun TvGameMenu(title: String, where: String, art: String?, stats: StreamStats?, actions: List<HudAction>, settings: List<HudSetting>) {
    val first = remember { FocusRequester() }
    var help by remember { mutableStateOf("") }
    // the menu has the remote while it's up: whatever is drawn under it can take
    // the focus as it loads, and OK then pressed a button nobody could see
    var here by remember { mutableStateOf(false) }
    LaunchedEffect(here) {
        while (!here) {
            withFrameNanos { }
            runCatching { first.requestFocus() }
            delay(30)
        }
    }
    Box(
        Modifier.fillMaxSize().onFocusChanged { here = it.hasFocus }.focusGroup().background(
            Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.10f), 0.34f to Color.Black.copy(alpha = 0.34f), 0.62f to Color(0xE60A0C12), 1f to Color(0xFA07080D)),
        ),
    ) {
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = EDGE),
                verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (art != null) GameArt(art, Modifier.height(84.dp).width(64.dp).clip(RoundedCornerShape(8.dp)), 240, ContentScale.Crop, Alignment.Center)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(where.uppercase(), color = SoulSyncColors.AccentLight, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.1.sp, maxLines = 1)
                    Text(
                        title, color = Color.White, fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (stats != null && stats.fps > 0) HudNumbers(stats)
            }
            val scroll = rememberScrollState()
            Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = EDGE - 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                actions.forEachIndexed { i, a ->
                    HudButton(
                        a, states = actions.any { it.on != null },
                        Modifier
                            .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                            .focusProperties {
                                up = FocusRequester.Cancel
                                if (i == 0) left = FocusRequester.Cancel
                                if (i == actions.lastIndex) right = FocusRequester.Cancel
                                if (settings.isEmpty()) down = FocusRequester.Cancel
                            },
                    ) { help = it }
                }
            }
            if (settings.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    settings.forEachIndexed { i, s ->
                        HudPill(
                            s,
                            Modifier.focusProperties {
                                down = FocusRequester.Cancel
                                if (i == 0) left = FocusRequester.Cancel
                                if (i == settings.lastIndex) right = FocusRequester.Cancel
                            },
                        ) { help = it }
                    }
                }
            }
            Text(
                help, color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = EDGE).height(20.dp),
            )
        }
    }
}

@Composable
private fun HudNumbers(stats: StreamStats) {
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HudStats.picture(stats.resolution, stats.hdr)?.let { HudNumber(it, if (stats.channels > 2) "${stats.channels - 1}.1" else "", null) }
            HudNumber("${stats.fps}", "fps", HudStats.fps(stats.fps, stats.host?.targetFps))
            HudNumber("${stats.rttMs}", "ms", HudStats.delay(stats.rttMs))
            HudNumber("${stats.bitrateKbps / 1000}", "Mbps", null)
            if (stats.lossPct >= 0.5) HudNumber("%.1f".format(stats.lossPct), "% lost", HudStats.loss(stats.lossPct))
        }
        stats.inputMs?.let { Text("$it ms from press to picture", color = Color.White.copy(alpha = 0.6f), fontSize = 11.5.sp) }
    }
}

@Composable
private fun HudNumber(value: String, unit: String, health: HudHealth?) {
    Row(
        Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.10f)).padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (health != null) Box(Modifier.size(7.dp).clip(CircleShape).background(health.color))
        Text(value, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        if (unit.isNotEmpty()) Text(unit, color = Color.White.copy(alpha = 0.65f), fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
    }
}

/** a round button with its name under it. a switch that's on stays lit */
@Composable
private fun HudButton(action: HudAction, states: Boolean, modifier: Modifier, onHelp: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    var armed by remember { mutableStateOf(false) }
    val lift by animateFloatAsState(if (focused) 1.12f else 1f, tween(160, easing = FastOutSlowInEasing), label = "hudButton")
    LaunchedEffect(focused, armed) {
        if (!focused) armed = false
        if (focused) onHelp(if (armed) action.twice.orEmpty() else action.help)
        if (armed) {
            delay(5_000)
            armed = false
        }
    }
    val fill = when {
        armed -> Color(0xFFE5484D)
        focused -> Color.White
        action.on == true -> SoulSyncColors.Accent
        else -> Color.White.copy(alpha = 0.12f)
    }
    Column(
        modifier
            .width(96.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = null, indication = null) {
                if (action.twice != null && !armed) armed = true else action.run()
            }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            Modifier.graphicsLayer { scaleX = lift; scaleY = lift }.size(58.dp).clip(CircleShape).background(fill)
                .border(1.dp, Color.White.copy(alpha = if (focused) 0f else 0.10f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(action.icon, contentDescription = null, tint = if (focused && !armed) SoulSyncColors.Ink else Color.White, modifier = Modifier.size(26.dp))
        }
        Text(
            if (armed) "Press again" else action.label, color = if (focused) Color.White else Color.White.copy(alpha = 0.74f),
            fontSize = 12.sp, fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
        )
        // on or off in words too, never by color alone
        if (states) Text(
            action.on?.let { if (it) "On" else "Off" }.orEmpty(),
            color = if (action.on == true) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.6f), fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.offset(y = (-6).dp),
        )
    }
}

@Composable
private fun HudPill(setting: HudSetting, modifier: Modifier, onHelp: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(focused, setting.help) { if (focused) onHelp(setting.help) }
    Row(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(CircleShape)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.08f))
            .clickable(interactionSource = null, indication = null, onClick = setting.run)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(setting.label, color = if (focused) SoulSyncColors.Ink.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.62f), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Text(setting.value, color = if (focused) SoulSyncColors.Ink else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
