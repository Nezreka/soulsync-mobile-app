package net.ssync.app.games

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import net.ssync.app.games.GameInput.Companion.RETRO_SELECT
import net.ssync.app.games.GameInput.Companion.RETRO_START
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Where the picture and each touch control go, for the window the game
 * really has (not the device): a phone either way up, a fold's narrow cover
 * screen, its near-square inner one, half open on a table (the picture above
 * the hinge, the pad below it) or held like a book (nothing on the hinge).
 * Sizes come from the window's shorter side, clamped so a button is never
 * under 48 dp and never blown up on a big screen. Pure math in dp: tested
 * for every one of those shapes (PadLayoutTest).
 */

/** a place a finger can be: a circle, or a pill (a circle stretched sideways to [halfWidth]) */
internal sealed interface Region {
    /** a name that stays the same for this control on every window: what a customized layout is saved under */
    val id: String
    val center: Offset
    val radius: Float
    val halfWidth: Float get() = radius
    val bounds: Rect get() = Rect(center.x - halfWidth, center.y - radius, center.x + halfWidth, center.y + radius)
    fun moved(by: Offset): Region
    fun scaled(k: Float): Region

    /** what a button is on the pad, for how it's drawn */
    enum class Kind { Face, Bumper, Trigger, System }

    data class Button(
        val bit: Int,
        val label: String,
        override val center: Offset,
        override val radius: Float,
        val color: Long,
        val pill: Boolean = false,
        val pillHalfWidth: Float = radius,
        val kind: Kind = Kind.Face,
        val shape: FaceShape = FaceShape.Round,
        val ink: Long? = null,
    ) : Region {
        override val id: String get() = buttonId(bit)
        override val halfWidth: Float get() = if (pill) pillHalfWidth else radius
        override fun moved(by: Offset) = copy(center = center + by)
        override fun scaled(k: Float) = copy(center = center * k, radius = radius * k, pillHalfWidth = pillHalfWidth * k)
    }
    data class Dpad(override val center: Offset, override val radius: Float) : Region {
        override val id: String get() = ID_DPAD
        override fun moved(by: Offset) = copy(center = center + by)
        override fun scaled(k: Float) = copy(center = center * k, radius = radius * k)
    }
    data class Stick(
        val right: Boolean,
        override val center: Offset,
        override val radius: Float,
        /** a tap on it presses it down: L3 / R3 */
        val clicks: Boolean = false,
        /** an eight sided gate (N64, GameCube) */
        val octagon: Boolean = false,
        /** GameCube's yellow C stick */
        val yellow: Boolean = false,
    ) : Region {
        override val id: String get() = if (right) ID_RSTICK else ID_LSTICK
        override fun moved(by: Offset) = copy(center = center + by)
        override fun scaled(k: Float) = copy(center = center * k, radius = radius * k)
    }
    data class CButton(val label: String, val axis: Int, val value: Int, override val center: Offset, override val radius: Float) : Region {
        override val id: String get() = cButtonId(axis, value)
        override fun moved(by: Offset) = copy(center = center + by)
        override fun scaled(k: Float) = copy(center = center * k, radius = radius * k)
    }
}

/** how far [p] is outside the region's shape (negative inside) */
internal fun Region.edgeDistance(p: Offset): Float {
    val reach = halfWidth - radius
    val cx = p.x.coerceIn(center.x - reach, center.x + reach)
    return hypot(p.x - cx, p.y - center.y) - radius
}

/** how far past its edge a touch still counts: a stick is forgiving, a button a little */
internal fun Region.slack(): Float = radius * (if (this is Region.Stick) 0.5f else 0.25f)

/** the region a finger at [p] is on: the nearest edge wins where two reach */
internal fun hitRegion(regions: List<Region>, p: Offset): Region? =
    regions.filter { it.edgeDistance(p) <= it.slack() }.minByOrNull { it.edgeDistance(p) }

/** the space between two shapes (negative when they overlap) */
internal fun gapBetween(a: Region, b: Region): Float {
    val dx = max(0f, abs(a.center.x - b.center.x) - (a.halfWidth - a.radius) - (b.halfWidth - b.radius))
    val dy = abs(a.center.y - b.center.y)
    return hypot(dx, dy) - a.radius - b.radius
}

internal data class PadInsets(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f)

/** a fold's hinge, in the window's dp */
internal data class PadHinge(val bounds: Rect, val horizontal: Boolean, val halfOpened: Boolean)

/** the window the game has, in dp: its size, what the system keeps (cutout, home gesture), the hinge */
internal data class PadSpace(
    val width: Float,
    val height: Float,
    val insets: PadInsets = PadInsets(),
    val hinge: PadHinge? = null,
    /** the picture's width over height, 0 until the first frame */
    val frameAspect: Float = 0f,
    /** the player's size choice: small, medium, large */
    val scale: Float = 1f,
)

internal enum class PadMode { Portrait, Landscape, Tabletop }

internal data class PadPlan(
    val mode: PadMode,
    /** the space the picture may use, and the picture in it at its own shape */
    val videoArea: Rect,
    val video: Rect,
    /** the menu button */
    val menu: Rect,
    val regions: List<Region>,
    val unit: Float,
    /** inside the cutout and the home gesture */
    val safe: Rect,
    /** the hinge and a margin either side: no control goes here */
    val hingeBand: Rect?,
    /** how the console's buttons look, and its home button's name (the menu button wears it) */
    val style: PadStyle = PadStyle.Generic,
    val home: String? = null,
)

internal object PadSizes {
    const val MARGIN = 12f
    const val GAP = 8f
    const val HINGE_GAP = 16f
    const val MIN_TARGET = 48f
    const val MENU = 48f
    val SCALES = mapOf("s" to 0.86f, "m" to 1f, "l" to 1.16f)
}

/** the size every control is drawn from: the window's shorter side, never tiny, never huge */
internal fun padUnit(shortSide: Float, scale: Float): Float =
    ((shortSide * 0.115f).coerceIn(44f, 62f) * scale).coerceIn(38f, 72f)

/** the largest box of [aspect] in [area], centred: bars, never a crop */
internal fun fitAspect(aspect: Float, area: Rect): Rect {
    if (aspect <= 0f || area.width <= 0f || area.height <= 0f) return area
    val w = min(area.width, area.height * aspect)
    val h = w / aspect
    val c = area.center
    return Rect(c.x - w / 2f, c.y - h / 2f, c.x + w / 2f, c.y + h / 2f)
}

private fun List<Region>.box(): Rect =
    if (isEmpty()) Rect.Zero else drop(1).fold(first().bounds) { acc, r -> acc.union(r.bounds) }

private fun Rect.union(o: Rect) = Rect(min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom))

/** moves a group so its box's top-left lands at ([x], [y]) */
private fun List<Region>.placeAt(x: Float, y: Float): List<Region> {
    val b = box()
    val by = Offset(x - b.left, y - b.top)
    return map { it.moved(by) }
}

/** the controls of one layout at one size, each group at its own origin */
private class PadGroups(layout: PadLayout, u: Float, rightStickBeside: Boolean = false) {
    val left: List<Region>
    val right: List<Region>
    val shoulderLeft: List<Region>
    val shoulderRight: List<Region>
    val sysR = max(0.34f * u, 20f)
    val sysHalf = sysR * 1.75f
    val select: Region.Button?
    val start: Region.Button?

    init {
        // the left thumb: a dpad, a stick, or both on a diagonal as on the real pad
        // (playstation: the dpad above, the stick below and in; xbox / dreamcast the other way)
        val dpadR = if (layout.smallDpad) max(1.1f * u, 52f) else max(1.4f * u, 58f)
        val stickR = max(1.25f * u, 52f)
        fun stick(right: Boolean, at: Offset, r: Float = stickR) =
            Region.Stick(right, at, r, clicks = layout.stickClick, octagon = layout.octagonGate, yellow = right && layout.style == PadStyle.GameCube)
        left = when {
            layout.dpad && layout.leftStick -> {
                val s = dpadR + stickR + 10f
                val low = Offset(0.5f * s, 0.866f * s)
                if (layout.stickAbove) {
                    listOf(stick(false, Offset.Zero), Region.Dpad(low, dpadR))
                } else {
                    listOf(Region.Dpad(Offset.Zero, dpadR), stick(false, low))
                }
            }
            layout.leftStick -> listOf(stick(false, Offset.Zero))
            else -> listOf(Region.Dpad(Offset.Zero, dpadR))
        }

        // the right thumb: the face buttons where the console has them, spread so none touch
        val radii = layout.faces.map { if (it.big) max(0.72f * u, 32f) else max(0.56f * u, 26f) }
        var step = 1.25f * u
        for (i in layout.faces.indices) for (j in i + 1 until layout.faces.size) {
            val a = layout.faces[i]
            val b = layout.faces[j]
            val d = hypot(a.dx - b.dx, a.dy - b.dy)
            if (d > 0.01f) step = max(step, (radii[i] + radii[j] + 6f) / d)
        }
        val faces = layout.faces.mapIndexed { i, b ->
            Region.Button(b.bit, b.label, Offset(b.dx * step, b.dy * step), radii[i], b.color, shape = b.shape, ink = b.ink)
        }
        right = if (layout.cButtons) {
            // N64's yellow C buttons, above and to the right of A and B: each moves the right stick all the way
            val cR = max(0.42f * u, 24f)
            val d = max(0.66f * u, (2f * cR + 6f) / 1.4142f)
            val fb = faces.box()
            val reach = d + cR
            val c = Offset(fb.right - reach * 0.5f, fb.top - PadSizes.GAP - reach)
            faces + listOf(
                Region.CButton("C▲", 3, -32767, Offset(c.x, c.y - d), cR),
                Region.CButton("C▼", 3, 32767, Offset(c.x, c.y + d), cR),
                Region.CButton("C◀", 2, -32767, Offset(c.x - d, c.y), cR),
                Region.CButton("C▶", 2, 32767, Offset(c.x + d, c.y), cR),
            )
        } else if (layout.rightStick) {
            // the right stick below the face buttons and in, as the left one sits by the dpad
            // (GameCube's small yellow C stick under A)
            val r = if (layout.style == PadStyle.GameCube) max(1.0f * u, 48f) else stickR
            val fb = faces.box()
            // below the buttons and a little in, as on the pad; on a short window beside
            // them, low and in. either way slid until it clears every one of them
            val step = if (rightStickBeside) Offset(-1f, 0f) else Offset(0f, 1f)
            var c = if (rightStickBeside) {
                Offset(fb.left - r * 0.2f, fb.bottom - r)
            } else {
                Offset(fb.center.x - 0.2f * fb.width / 2f, fb.center.y + 0.35f * fb.height)
            }
            var st = stick(true, c, r)
            var guard = 0
            while (faces.any { gapBetween(it, st) < PadSizes.GAP } && guard++ < 600) {
                c += step
                st = stick(true, c, r)
            }
            faces + st
        } else {
            faces
        }

        // shoulders: a row of pills, the first one outermost
        val shR = max(0.4f * u, 22f)
        val shHalf = shR * 1.55f
        fun row(list: List<PadShoulder>, mirror: Boolean) = list.mapIndexed { i, sh ->
            val x = i * (2f * shHalf + PadSizes.GAP)
            Region.Button(
                sh.bit, sh.label, Offset(if (mirror) -x else x, 0f), shR, 0xFFDADAE2, pill = true, pillHalfWidth = shHalf,
                kind = if (sh.trigger) Region.Kind.Trigger else Region.Kind.Bumper,
            )
        }
        shoulderLeft = row(layout.shoulderLeft, mirror = false)
        shoulderRight = row(layout.shoulderRight, mirror = true)

        select = layout.select?.let { Region.Button(RETRO_SELECT, it, Offset.Zero, sysR, 0xFFB8B8C4, pill = true, pillHalfWidth = sysHalf, kind = Region.Kind.System) }
        start = layout.start?.let { Region.Button(RETRO_START, it, Offset.Zero, sysR, 0xFFB8B8C4, pill = true, pillHalfWidth = sysHalf, kind = Region.Kind.System) }
    }
}

/** the plan for [space]: the picture, the menu, and (with a [layout]) every control */
internal fun planPad(space: PadSpace, layout: PadLayout?): PadPlan =
    fitPad(space, layout).copy(style = layout?.style ?: PadStyle.Generic, home = layout?.home)

private fun fitPad(space: PadSpace, layout: PadLayout?): PadPlan {
    val hinge = space.hinge
    val tabletopOnly = hinge != null && hinge.horizontal && hinge.halfOpened
    val base = if (space.width >= space.height) PadMode.Landscape else PadMode.Portrait
    val modes = when {
        tabletopOnly -> listOf(PadMode.Tabletop)
        // a flat fold with the hinge across: the usual layout if it keeps off the hinge, else split at it
        hinge != null && hinge.horizontal -> listOf(base, PadMode.Tabletop)
        else -> listOf(base)
    }
    val safe = Rect(space.insets.left, space.insets.top, space.width - space.insets.right, space.height - space.insets.bottom)
    val short = min(safe.width, safe.height)
    val u0 = padUnit(short, space.scale)
    if (layout == null) return buildPlan(space, modes.first(), u0, null, safe)
    var best: PadPlan? = null
    var bestCount = Int.MAX_VALUE
    // the biggest controls that fit; upright, the picture at its full width first,
    // then a little smaller, then whatever the pad leaves
    // a right stick tries its place below the buttons first, then beside them
    val beside = if (layout.rightStick) listOf(false, true) else listOf(false)
    for (mode in modes) for (keep in if (mode == PadMode.Portrait) listOf(1f, 0.9f, 0f) else listOf(0f)) {
        var u = u0
        while (true) {
            for (b in beside) {
                val p = buildPlan(space, mode, u, layout, safe, keep, b)
                val n = padProblems(p, space).size
                if (n == 0) return p
                if (n < bestCount) {
                    best = p
                    bestCount = n
                }
            }
            if (u <= 36f) break
            u -= 2f
        }
    }
    return best!!
}

/** [keepVideo]: upright, the least share of its full height the picture keeps */
private fun buildPlan(
    space: PadSpace,
    mode: PadMode,
    u: Float,
    layout: PadLayout?,
    safe: Rect,
    keepVideo: Float = 0f,
    rightStickBeside: Boolean = false,
): PadPlan {
    val w = space.width
    val h = space.height
    val hinge = space.hinge
    val band = hinge?.let {
        if (it.horizontal) {
            Rect(0f, it.bounds.top - PadSizes.HINGE_GAP, w, it.bounds.bottom + PadSizes.HINGE_GAP)
        } else {
            Rect(it.bounds.left - PadSizes.HINGE_GAP, 0f, it.bounds.right + PadSizes.HINGE_GAP, h)
        }
    }
    val s = Rect(safe.left + PadSizes.MARGIN, safe.top + PadSizes.MARGIN, safe.right - PadSizes.MARGIN, safe.bottom - PadSizes.MARGIN)
    val aspect = if (space.frameAspect > 0f) space.frameAspect else 4f / 3f

    // the menu: top centre sideways, the picture's top corner upright (clear of its middle), off the hinge
    var menuX = if (mode == PadMode.Landscape) w / 2f - PadSizes.MENU / 2f else s.right - PadSizes.MENU
    if (hinge != null && band != null && !hinge.horizontal && menuX + PadSizes.MENU > band.left && menuX < band.right) {
        menuX = band.left - PadSizes.GAP - PadSizes.MENU
    }
    val menu = Rect(menuX, safe.top + 6f, menuX + PadSizes.MENU, safe.top + 6f + PadSizes.MENU)

    val topHalf = if (mode == PadMode.Tabletop && hinge != null) Rect(0f, safe.top, w, hinge.bounds.top - PadSizes.GAP) else null
    if (layout == null) {
        val area = topHalf ?: Rect(0f, 0f, w, h)
        return PadPlan(mode, area, fitAspect(space.frameAspect, area), menu, emptyList(), u, safe, band)
    }
    val g = PadGroups(layout, u, rightStickBeside)
    val lBox = g.left.box()
    val rBox = g.right.box()
    val shH = max(g.shoulderLeft.box().height, g.shoulderRight.box().height)
    val out = mutableListOf<Region>()

    if (mode == PadMode.Landscape) {
        val area = Rect(0f, 0f, w, h)
        val video = fitAspect(space.frameAspect, area)
        // shoulders in the top corners, the thumbs' clusters low on each side, a little up on a tall window
        out += g.shoulderLeft.placeAt(s.left, s.top)
        out += g.shoulderRight.placeAt(s.right - g.shoulderRight.box().width, s.top)
        val liftL = ((s.height - lBox.height - shH - PadSizes.GAP) * 0.18f).coerceAtLeast(0f)
        val liftR = ((s.height - rBox.height - shH - PadSizes.GAP) * 0.18f).coerceAtLeast(0f)
        out += g.left.placeAt(s.left, s.bottom - liftL - lBox.height)
        out += g.right.placeAt(s.right - rBox.width, s.bottom - liftR - rBox.height)
        out += systemPair(g, w / 2f, s.bottom - g.sysR, band, hinge)
        return PadPlan(mode, area, video, menu, out, u, safe, band)
    }

    // portrait and tabletop: the picture above, the pad below it
    val centerGap = s.width - lBox.width - rBox.width
    val pairW = 4f * g.sysHalf + 1.5f * PadSizes.GAP
    val pair = g.select != null && g.start != null
    val sysW = if (pair) pairW else 2f * g.sysHalf
    // Select and Start: side by side between the thumbs, stacked there, or a row underneath
    val sysPlace = when {
        g.select == null && g.start == null -> 0
        centerGap >= sysW + 2f * PadSizes.GAP -> 1
        pair && centerGap >= 2f * g.sysHalf + 2f * PadSizes.GAP -> 2
        else -> 3
    }
    val clusterH = max(lBox.height, rBox.height)
    val sysRowH = if (sysPlace == 3) 2f * g.sysR + PadSizes.GAP else 0f
    val groupH = (if (shH > 0f) shH + PadSizes.GAP else 0f) + clusterH + sysRowH

    val videoArea: Rect
    val padTop: Float
    if (topHalf != null) {
        videoArea = topHalf
        padTop = hinge!!.bounds.bottom + PadSizes.HINGE_GAP
    } else {
        val natural = w / aspect
        val room = s.bottom - groupH - PadSizes.MARGIN - safe.top
        videoArea = Rect(0f, safe.top, w, safe.top + min(natural, maxOf(room, natural * keepVideo, h * 0.3f)))
        padTop = videoArea.bottom + PadSizes.GAP
    }
    val padH = s.bottom - padTop
    val lift = ((padH - groupH) * 0.3f).coerceAtLeast(0f)
    val groupTop = s.bottom - lift - groupH
    out += g.shoulderLeft.placeAt(s.left, groupTop)
    out += g.shoulderRight.placeAt(s.right - g.shoulderRight.box().width, groupTop)
    val clusterBottom = s.bottom - lift - sysRowH
    out += g.left.placeAt(s.left, clusterBottom - lBox.height)
    out += g.right.placeAt(s.right - rBox.width, clusterBottom - rBox.height)
    val gapMid = s.left + lBox.width + centerGap / 2f
    when (sysPlace) {
        1 -> out += systemPair(g, gapMid, clusterBottom - g.sysR, band, hinge)
        2 -> {
            out += g.start!!.moved(Offset(gapMid, clusterBottom - g.sysR))
            out += g.select!!.moved(Offset(gapMid, clusterBottom - 3f * g.sysR - PadSizes.GAP))
        }
        3 -> out += systemPair(g, w / 2f, s.bottom - lift - g.sysR, band, hinge)
    }
    return PadPlan(mode, videoArea, fitAspect(space.frameAspect, videoArea), menu, out, u, safe, band)
}

/** Select and Start side by side around [cx], split either side of an upright hinge */
private fun systemPair(g: PadGroups, cx: Float, cy: Float, band: Rect?, hinge: PadHinge?): List<Region> {
    val sel = g.select
    val st = g.start
    val half = g.sysHalf
    val gap = 1.5f * PadSizes.GAP
    val upright = band != null && hinge != null && !hinge.horizontal
    if (sel != null && st != null) {
        if (upright && cx + half + gap / 2f > band!!.left && cx - half - gap / 2f < band.right) {
            return listOf(
                sel.moved(Offset(band.left - PadSizes.GAP - half, cy)),
                st.moved(Offset(band.right + PadSizes.GAP + half, cy)),
            )
        }
        return listOf(sel.moved(Offset(cx - gap / 2f - half, cy)), st.moved(Offset(cx + gap / 2f + half, cy)))
    }
    val one = sel ?: st ?: return emptyList()
    if (upright && cx + half > band!!.left && cx - half < band.right) return listOf(one.moved(Offset(band.right + PadSizes.GAP + half, cy)))
    return listOf(one.moved(Offset(cx, cy)))
}

/** what's wrong with a plan: empty when every control fits, none overlap, none on the hinge or over the picture's middle */
internal fun padProblems(plan: PadPlan, space: PadSpace): List<String> {
    val out = mutableListOf<String>()
    val menu = Region.Button(-1, "menu", plan.menu.center, PadSizes.MENU / 2f, 0)
    val all = plan.regions + menu
    val e = 0.5f
    for (r in all) {
        val b = r.bounds
        if (b.left < plan.safe.left - e || b.top < plan.safe.top - e || b.right > plan.safe.right + e || b.bottom > plan.safe.bottom + e) {
            out += "${r.name()} is outside the screen's safe area"
        }
        if (plan.hingeBand != null && b.overlaps(plan.hingeBand.deflate(PadSizes.HINGE_GAP / 2f))) out += "${r.name()} is on the hinge"
        val target = when (r) {
            // a dpad's arm and a stick's throw: each at least a finger wide
            is Region.Dpad, is Region.Stick -> r.radius
            is Region.Button -> if (r.pill) 2f * (r.radius + r.slack()) else 2f * r.radius
            is Region.CButton -> 2f * r.radius
        }
        if (target < PadSizes.MIN_TARGET - e) out += "${r.name()} is under ${PadSizes.MIN_TARGET.toInt()} dp"
    }
    for (i in all.indices) for (j in i + 1 until all.size) {
        if (gapBetween(all[i], all[j]) < 2f) out += "${all[i].name()} touches ${all[j].name()}"
    }
    val hinge = space.hinge
    if (plan.mode == PadMode.Tabletop && hinge != null) {
        if (plan.video.bottom > hinge.bounds.top + e) out += "the picture crosses the hinge"
        for (r in plan.regions) if (r.bounds.top < hinge.bounds.bottom - e) out += "${r.name()} is above the hinge"
    }
    // upright and half open the pad is below the picture, never on it
    if (plan.mode != PadMode.Landscape) {
        for (r in plan.regions) if (r.bounds.overlaps(plan.video)) out += "${r.name()} is over the picture"
    }
    // the middle of the picture is the game: nothing on it
    val v = plan.video
    val middle = Rect(v.left + v.width / 4f, v.top + v.height / 4f, v.right - v.width / 4f, v.bottom - v.height / 4f)
    if (middle.width > 0f && middle.height > 0f) {
        for (r in all) if (r.bounds.overlaps(middle)) out += "${r.name()} covers the picture's middle"
    }
    return out
}

private fun Region.name(): String = when (this) {
    is Region.Button -> label
    is Region.Dpad -> "dpad"
    is Region.Stick -> "stick"
    is Region.CButton -> label
}
