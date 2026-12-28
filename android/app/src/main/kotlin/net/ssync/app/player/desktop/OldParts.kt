package net.ssync.app.player.desktop

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.app.player.TvPanelScrolls
import net.ssync.app.player.skins.SkinLook
import net.ssync.app.player.skins.ownLine
import net.ssync.app.player.skins.tapOnly
import net.ssync.pairing.ui.LocalIsTv

/** the colours of a desktop: what the skin says, and the light and the dark edges that follow from them */
@Immutable
internal class OldLook(look: SkinLook, val font: FontFamily) {
    val face = look.part("face", "#C4C7CB")
    val title = look.part("title", "#1B2A86")
    val titleEnd = look.part("title2", look.skin.parts["title"] ?: "#1B2A86")
    val titleWords = look.on(lerp(title, titleEnd, 0.4f), Color.White)
    val paper = look.part("paper", "#FFFFFF")
    val ink = look.on(face, look.part("ink", "#0E0E12"))
    val paperInk = look.on(paper, look.part("ink", "#0E0E12"))
    val soft = lerp(ink, face, 0.42f)
    val glass = look.part("glass", "#040A05")
    val lamp = look.part("lamp", "#22E83C")
    val played = look.part("played", "#1414C8")
    val ahead = look.part("ahead", "#2CC9D2")
    val light = lerp(face, Color.White, 0.82f)
    val near = lerp(face, Color.White, 0.3f)
    val shade = lerp(face, Color.Black, 0.36f)
    val dark = lerp(face, Color.Black, 0.86f)
}

internal val LocalOld = staticCompositionLocalOf<OldLook> { error("no desktop here") }

/** letters made of dots. they have no cyrillic: the phone's own fill in for what's missing */
@Composable
internal fun rememberOldFont(): FontFamily {
    val assets = LocalContext.current.assets
    return remember(assets) { FontFamily(Font("fonts/pixel.ttf", assets, FontWeight.Normal), Font("fonts/pixel-bold.ttf", assets, FontWeight.Bold)) }
}

/**
 * a dot of the old screen is a whole number of the phone's, so every edge is
 * sharp: inside, a dp is one such dot, and the short side is about [dots] of
 * them. [lying]: of a phone on its side
 */
@Composable
internal fun OldDots(modifier: Modifier = Modifier, dots: Int = 336, lying: Int = dots, content: @Composable BoxScope.() -> Unit) = BoxWithConstraints(modifier) {
    val one = (minOf(constraints.maxWidth, constraints.maxHeight) / if (constraints.maxWidth > constraints.maxHeight) lying else dots).coerceAtLeast(1)
    val real = LocalViewConfiguration.current
    // a finger is as wide as ever. in big dots its 48 would cover every row beside it
    val finger = 48.dp * (LocalDensity.current.density / one)
    val touch = remember(real, finger) { object : ViewConfiguration by real { override val minimumTouchTargetSize = DpSize(finger, finger) } }
    CompositionLocalProvider(LocalDensity provides Density(one.toFloat(), 1f), LocalViewConfiguration provides touch) { Box(Modifier, content = content) }
}

internal class OldIcon(private vararg val rows: String) {
    val w = rows[0].length
    val h = rows.size
    val image: ImageBitmap by lazy {
        val px = IntArray(w * h) { COLOURS[rows[it / w][it % w]] ?: 0 }
        Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    /** nothing but black: it takes the colour of the words beside it */
    val plain = rows.all { r -> r.all { it == '.' || it == 'K' } }

    private companion object {
        val COLOURS = mapOf(
            'K' to 0xFF000000, 'W' to 0xFFFFFFFF, 'G' to 0xFF808080, 'L' to 0xFFC0C0C0, 'Y' to 0xFFFFFF00, 'O' to 0xFF808000, 'B' to 0xFF0000FF, 'N' to 0xFF000080,
            'C' to 0xFF00FFFF, 'T' to 0xFF008080, 'R' to 0xFFFF0000, 'D' to 0xFF800000, 'E' to 0xFF00FF00, 'F' to 0xFF008000, 'M' to 0xFFFF00FF, 'P' to 0xFF800080,
            'S' to 0xFFFFCC99, 'A' to 0xFFFF9933,
        ).mapValues { it.value.toInt() }
    }
}

internal fun DrawScope.old(icon: OldIcon, at: Offset, dot: Float, alpha: Float = 1f, tint: Color? = null) = drawImage(
    icon.image, dstOffset = IntOffset(at.x.toInt(), at.y.toInt()), dstSize = IntSize((icon.w * dot).toInt(), (icon.h * dot).toInt()),
    alpha = alpha, colorFilter = tint?.let { ColorFilter.tint(it) }, filterQuality = FilterQuality.None,
)

@Composable
internal fun OldImage(icon: OldIcon, modifier: Modifier = Modifier, faint: Boolean = false) {
    val old = LocalOld.current
    Canvas(modifier.size(icon.w.dp, icon.h.dp)) { old(icon, Offset.Zero, 1.dp.toPx(), if (faint) 0.35f else 1f, old.ink.takeIf { icon.plain }) }
}

@Composable
internal fun Words(text: String, modifier: Modifier = Modifier, bold: Boolean = false, color: Color = LocalOld.current.ink, align: TextAlign = TextAlign.Start, lines: Int = 1) = BasicText(
    text, modifier,
    TextStyle(
        color = color, fontSize = 16.sp, lineHeight = 17.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        fontFamily = LocalOld.current.font, textAlign = align, platformStyle = PlatformTextStyle(includeFontPadding = false),
    ),
    overflow = TextOverflow.Ellipsis, softWrap = lines > 1, maxLines = lines,
)

/** edges */

private fun DrawScope.edge(outer: Color, outerEnd: Color, inner: Color, innerEnd: Color) {
    val d = 1.dp.toPx()
    val w = size.width
    val h = size.height
    fun frame(x: Float, from: Color, to: Color) {
        drawRect(from, Offset(x, x), Size(w - 2 * x, d))
        drawRect(from, Offset(x, x), Size(d, h - 2 * x))
        drawRect(to, Offset(x, h - x - d), Size(w - 2 * x, d))
        drawRect(to, Offset(w - x - d, x), Size(d, h - 2 * x))
    }
    frame(0f, outer, outerEnd)
    frame(d, inner, innerEnd)
}

@Composable
internal fun Modifier.raised(fill: Color = LocalOld.current.face): Modifier {
    val o = LocalOld.current
    return drawBehind { drawRect(fill); edge(o.light, o.dark, o.near, o.shade) }
}

@Composable
internal fun Modifier.sunken(fill: Color = LocalOld.current.paper): Modifier {
    val o = LocalOld.current
    return drawBehind { drawRect(fill); edge(o.shade, o.light, o.dark, o.near) }
}

/** a line pressed into the window */
@Composable
internal fun Groove(modifier: Modifier = Modifier) {
    val o = LocalOld.current
    Canvas(modifier.fillMaxWidth().height(2.dp)) {
        val d = 1.dp.toPx()
        drawRect(o.shade, size = Size(size.width, d))
        drawRect(o.light, Offset(0f, d), Size(size.width, d))
    }
}

/** a key goes in while a finger is on it, and stays in when it's [on] */
@Composable
internal fun OldKey(label: String, modifier: Modifier = Modifier, on: Boolean? = null, faint: Boolean = false, onClick: () -> Unit, content: @Composable () -> Unit) {
    val o = LocalOld.current
    val touch = remember { MutableInteractionSource() }
    val held by touch.collectIsPressedAsState()
    val down = held || on == true
    Box(
        modifier
            .drawBehind {
                drawRect(o.face)
                if (on == true && !held) checks(o.light)
                if (down) edge(o.dark, o.light, o.shade, o.near) else edge(o.light, o.dark, o.near, o.shade)
            }
            .semantics {
                contentDescription = label
                if (on != null) stateDescription = if (on) "On" else "Off"
            }
            .clickable(touch, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.offset { if (down) IntOffset(1.dp.roundToPx(), 1.dp.roundToPx()) else IntOffset.Zero }.alpha(if (faint) 0.4f else 1f)) { content() } }
}

/** every other dot */
private fun DrawScope.checks(c: Color) {
    val d = 1.dp.toPx()
    var y = 2 * d
    var row = 0
    while (y < size.height - 2 * d) {
        var x = 2 * d + if (row % 2 == 0) 0f else d
        while (x < size.width - 2 * d) {
            drawRect(c, Offset(x, y), Size(d, d))
            x += 2 * d
        }
        y += d
        row++
    }
}

/** a frame with its name in the top edge */
@Composable
internal fun OldGroup(name: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val o = LocalOld.current
    Box(modifier) {
        Canvas(Modifier.matchParentSize().padding(top = 8.dp)) {
            val d = 1.dp.toPx()
            for ((c, by) in listOf(o.light to d, o.shade to 0f)) {
                val s = Size(size.width - d, size.height - d)
                drawRect(c, Offset(by, by), Size(s.width, d))
                drawRect(c, Offset(by, by), Size(d, s.height))
                drawRect(c, Offset(by, by + s.height - d), Size(s.width, d))
                drawRect(c, Offset(by + s.width - d, by), Size(d, s.height))
            }
        }
        Words(name, Modifier.padding(start = 7.dp).background(o.face).padding(horizontal = 2.dp))
        Column(Modifier.padding(start = 7.dp, end = 4.dp, top = 19.dp, bottom = 5.dp), content = content)
    }
}

@Composable
internal fun OldRadio(label: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val o = LocalOld.current
    Row(
        modifier.fillMaxWidth().heightIn(min = 23.dp).semantics { selected = on }.clickable(remember { MutableInteractionSource() }, null, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Canvas(Modifier.size(12.dp)) {
            val d = 1.dp.toPx()
            for (y in 0 until 12) for (x in 0 until 12) {
                val c = when (RING[y][x]) { 's' -> o.shade; 'k' -> o.dark; 'l' -> o.light; 'n' -> o.near; 'p' -> o.paper; 'x' -> if (on) o.paperInk else o.paper; else -> continue }
                drawRect(c, Offset(x * d, y * d), Size(d, d))
            }
        }
        Words(label)
    }
}

private val RING = listOf(
    "....ssss....", "..sskkkkss..", ".skkppppkkl.", ".skppppppnl.", "skpppxxpppnl", "skppxxxxppnl",
    "skppxxxxppnl", "skpppxxpppnl", ".skppppppnl.", ".snnppppnnl.", "..llnnnnll..", "....llll....",
)

@Composable
internal fun OldCheck(label: String, on: Boolean, modifier: Modifier = Modifier, onClick: (() -> Unit)?) {
    val o = LocalOld.current
    Row(
        modifier.heightIn(min = 23.dp).semantics { stateDescription = if (on) "On" else "Off" }
            .then(if (onClick == null) Modifier else Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Checkbox, onClick = onClick)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(13.dp).sunken()) {
            if (on) Canvas(Modifier.size(13.dp)) {
                val d = 1.dp.toPx()
                for ((x, y) in TICK) drawRect(o.paperInk, Offset(x * d, y * d), Size(d, 3 * d))
            }
        }
        Words(label)
    }
}

private val TICK = listOf(3 to 5, 4 to 6, 5 to 7, 6 to 6, 7 to 5, 8 to 4, 9 to 3)

/** folders in a drawer: the one that's open stands a little higher */
@Composable
internal fun OldTabs(tabs: List<Pair<OldIcon, String>>, at: Int, icons: Boolean, onPick: (Int) -> Unit) = Row(Modifier.height(26.dp), verticalAlignment = Alignment.Bottom) {
    val o = LocalOld.current
    tabs.forEachIndexed { i, (icon, name) ->
        val on = i == at
        Row(
            Modifier.height(if (on) 26.dp else 23.dp)
                .drawBehind {
                    val d = 1.dp.toPx()
                    val h = size.height
                    drawRect(o.face, Offset(d, d), Size(size.width - 2 * d, h - d))
                    drawRect(o.light, Offset(0f, 2 * d), Size(d, h - 2 * d))
                    drawRect(o.light, Offset(d, d), Size(d, d))
                    drawRect(o.light, Offset(2 * d, 0f), Size(size.width - 4 * d, d))
                    drawRect(o.dark, Offset(size.width - 2 * d, d), Size(d, d))
                    drawRect(o.dark, Offset(size.width - d, 2 * d), Size(d, h - 2 * d))
                    drawRect(o.shade, Offset(size.width - 2 * d, 2 * d), Size(d, h - 2 * d))
                }
                .semantics { selected = on }
                .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { onPick(i) }
                .padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icons || on) OldImage(icon)
            Words(name)
        }
    }
}

/** the page under the tabs: raised, with a gap in its edge below the one that's open */
@Composable
internal fun OldPage(modifier: Modifier, content: @Composable BoxScope.() -> Unit) = Box(modifier.raised().padding(8.dp), content = content)

/** a line of a menu */
internal class OldChoice(val label: String, val detail: String? = null, val on: Boolean = false, val keepOpen: Boolean = false, val line: Boolean = false, val onClick: () -> Unit)

@Composable
internal fun OldMenu(choices: List<OldChoice>, modifier: Modifier, onDone: () -> Unit) {
    val o = LocalOld.current
    val at = rememberScrollState()
    // too long for the window: an arrow at both ends, grey when there's nothing more that way
    val long = at.maxValue in 1 until Int.MAX_VALUE
    Column(modifier.raised().padding(3.dp)) {
        if (long) OldMore(at, up = true)
        TvPanelScrolls {
            Column(Modifier.weight(1f, fill = false).verticalScroll(at)) {
                for (c in choices) {
                    if (c.line) Groove(Modifier.padding(vertical = 3.dp))
                    val touch = remember(c.label) { MutableInteractionSource() }
                    val pressed by touch.collectIsPressedAsState()
                    val stood by touch.collectIsFocusedAsState()
                    val held = pressed || stood && LocalIsTv.current
                    Row(
                        Modifier.fillMaxWidth().height(27.dp).background(if (held) o.title else Color.Transparent)
                            .clickable(touch, null, role = Role.Button) { if (!c.keepOpen) onDone(); c.onClick() }.padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Canvas(Modifier.size(20.dp, 13.dp)) {
                            val d = 1.dp.toPx()
                            if (c.on) for ((x, y) in TICK) drawRect(if (held) o.titleWords else o.ink, Offset((x + 2) * d, y * d), Size(d, 3 * d))
                        }
                        Words(c.label, Modifier.weight(1f, fill = c.detail != null), color = if (held) o.titleWords else o.ink)
                        if (c.detail != null) Words(c.detail, Modifier.padding(start = 14.dp), color = if (held) o.titleWords else o.soft)
                    }
                }
            }
        }
        if (long) OldMore(at, up = false)
    }
}

/** the little arrow at the end of a long menu. a remote walks past it, a finger can press it */
@Composable
private fun OldMore(at: ScrollState, up: Boolean) {
    val o = LocalOld.current
    val scope = rememberCoroutineScope()
    Canvas(
        Modifier.fillMaxWidth().height(12.dp).tapOnly(if (up) "Up" else "Down") {
            scope.launch { at.animateScrollBy(at.viewportSize * if (up) -0.8f else 0.8f) }
        },
    ) {
        val d = 1.dp.toPx()
        val ink = if (if (up) at.canScrollBackward else at.canScrollForward) o.ink else o.shade
        val x = (size.width / 2 / d).toInt() - 4
        for (i in 0 until 4) drawRect(ink, Offset((x + i) * d, (if (up) 7 - i else 4 + i) * d), Size((7 - 2 * i) * d, d))
    }
}

/** a bar with a name, and what stands at its end */
@Composable
internal fun OldTitle(text: String, icon: OldIcon?, modifier: Modifier = Modifier, end: @Composable RowScope.() -> Unit) {
    val o = LocalOld.current
    Row(
        modifier.fillMaxWidth().height(25.dp).background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(o.title, o.titleEnd))).padding(start = 4.dp, end = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) OldImage(icon)
        Words(text, Modifier.weight(1f), bold = true, color = o.titleWords)
        Row(Modifier.ownLine(), horizontalArrangement = Arrangement.spacedBy(2.dp), content = end)
    }
}

/** the little keys of a title bar, drawn out of dots */
@Composable
internal fun OldTitleKey(what: Char, label: String, onClick: () -> Unit) {
    val ink = LocalOld.current.ink
    OldKey(label, Modifier.size(21.dp, 19.dp), onClick = onClick) {
        Canvas(Modifier.size(9.dp)) {
            val d = 1.dp.toPx()
            fun r(x: Int, y: Int, w: Int, h: Int) = drawRect(ink, Offset(x * d, y * d), Size(w * d, h * d))
            when (what) {
                '_' -> r(0, 7, 7, 2)
                '#' -> { r(0, 0, 9, 2); r(0, 0, 1, 9); r(8, 0, 1, 9); r(0, 8, 9, 1) }
                else -> for (i in 0 until 8) { r(i, i, 2, 1); r(7 - i, i, 2, 1) }
            }
        }
    }
}
