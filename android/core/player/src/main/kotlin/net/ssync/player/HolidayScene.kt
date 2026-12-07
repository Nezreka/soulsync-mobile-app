package net.ssync.player

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * a holiday's sky: what each holiday paints on the scene canvas, with the
 * weather. the decorations are the props; this is the air they sit in.
 *
 * - halloween: a harvest moon, bats, ground fog, will-o'-wisps; on the
 *   night itself a witch crosses the moon
 * - thanksgiving: leaves coming down, geese heading south, a hearth glow
 * - christmas: flurries all week, a bright star, lit windows below
 * - new year's: confetti and glints (the fireworks live in WeatherScene)
 * - lunar new year: sky lanterns rising at night, plum petals by day
 *
 * pure drawing like WeatherScene.kt: no ui toolkit, no timers. `top` is
 * where the sky starts showing (the header is opaque), so nothing hides
 * behind it. the moment (0..1) is the big day: more of everything.
 */

/** something drifting down: a leaf, a petal, a flake, a bit of confetti */
private class Drifter(
    var x: Double,
    var y: Double,
    var vy: Double,
    var sway: Double,
    var ph: Double,
    var size: Double,
    var rot: Double,
    var spin: Double,
    var flip: Double,
    var flipRate: Double,
    var a: Double,
    var kind: Int,
)

/** something rising: a wisp, a sky lantern */
private class Riser(
    var x: Double,
    var y: Double,
    var vy: Double,
    var ph: Double,
    var size: Double,
    var age: Double,
    var life: Double,
)

private class Bat(
    var x: Double,
    var y: Double,
    val vx: Double,
    val baseY: Double,
    val ph: Double,
    val flapRate: Double,
    val size: Double,
    val bob: Double,
)

private class Goose(
    val dx: Double,
    val dy: Double,
    val ph: Double,
)

private class Flock(
    var x: Double,
    val y: Double,
    val vx: Double,
    val birds: List<Goose>,
)

private class Witch(
    var x: Double,
    var y: Double,
    val vx: Double,
    var age: Double,
)

private class Glint(
    val x: Double,
    val y: Double,
    var age: Double,
    val life: Double,
    val size: Double,
)

private class HolidayFogBank(
    var x: Double,
    val y: Double,
    val scale: Double,
    val a: Double,
    val speed: Double,
)

/** what the holiday's light looks like: a wash from the top by day, a glow from below by night */
private class HolidayLook(
    val dayTopRgb: SceneRgb,
    val dayTopA: Double,
    val dayBottomRgb: SceneRgb,
    val dayBottomA: Double,
    val nightRgb: SceneRgb,
    val nightA: Double,
)

private val LOOKS: Map<HolidayId, HolidayLook> = mapOf(
    HolidayId.HALLOWEEN to HolidayLook(
        SceneRgb(150, 96, 220), 0.05,
        SceneRgb(255, 138, 48), 0.075,
        SceneRgb(255, 128, 40), 0.075,
    ),
    HolidayId.THANKSGIVING to HolidayLook(
        SceneRgb(255, 190, 110), 0.06,
        SceneRgb(196, 98, 52), 0.08,
        SceneRgb(236, 150, 70), 0.07,
    ),
    HolidayId.CHRISTMAS to HolidayLook(
        SceneRgb(206, 224, 255), 0.05,
        SceneRgb(255, 206, 140), 0.05,
        SceneRgb(255, 200, 120), 0.06,
    ),
    HolidayId.NEW_YEAR to HolidayLook(
        SceneRgb(246, 218, 160), 0.05,
        SceneRgb(246, 218, 160), 0.06,
        SceneRgb(246, 214, 150), 0.06,
    ),
    HolidayId.LUNAR_NEW_YEAR to HolidayLook(
        SceneRgb(236, 64, 52), 0.045,
        SceneRgb(255, 170, 80), 0.07,
        SceneRgb(236, 80, 52), 0.08,
    ),
)

private val CONFETTI_RGB: List<SceneRgb> = listOf(
    SceneRgb(246, 214, 150),
    SceneRgb(255, 240, 206),
    SceneRgb(214, 222, 240),
    SceneRgb(244, 176, 170),
    SceneRgb(255, 200, 110),
)

private val AUTUMN_LEAVES: List<Pair<SceneColor, SceneColor>> = listOf(
    SceneColor.rgb(205, 128, 62) to SceneColor.rgba(120, 60, 20, 0.7),
    SceneColor.rgb(214, 164, 72) to SceneColor.rgba(130, 90, 30, 0.7),
    SceneColor.rgb(176, 84, 52) to SceneColor.rgba(100, 40, 20, 0.7),
    SceneColor.rgb(150, 70, 44) to SceneColor.rgba(80, 32, 16, 0.7),
)

private val MOON_SEAS: List<DoubleArray> = listOf(
    doubleArrayOf(-0.28, -0.18, 0.34, 0.2),
    doubleArrayOf(0.18, -0.3, 0.22, 0.16),
    doubleArrayOf(0.06, 0.12, 0.3, 0.18),
    doubleArrayOf(-0.34, 0.3, 0.2, 0.13),
    doubleArrayOf(0.36, 0.22, 0.16, 0.12),
)

private val STAR_SPIKES: List<DoubleArray> = listOf(
    doubleArrayOf(22.0, 0.0, 0.5),
    doubleArrayOf(22.0, PI / 2.0, 0.5),
    doubleArrayOf(9.0, PI / 4.0, 0.3),
    doubleArrayOf(9.0, -PI / 4.0, 0.3),
)

/** the harvest moon, baked once: warm, a little mottled, darker at the limb */
private fun moonSprite(canvas: SceneCanvas, r: Double): SceneSprite? {
    val d = ceil(r * 2.0 + 4.0).toInt()
    return canvas.bake(d * 2, d * 2) { g ->
        g.scale(2.0, 2.0)
        val m = d / 2.0
        val face = g.createRadialGradient(
            m - r * 0.32, m - r * 0.34, r * 0.1, m, m, r,
            listOf(
                ColorStop(0.0, SceneColor.rgba(255, 238, 206, 1.0)),
                ColorStop(0.6, SceneColor.rgba(250, 206, 140, 1.0)),
                ColorStop(1.0, SceneColor.rgba(230, 148, 78, 1.0)),
            ),
        )
        g.beginPath()
        g.arc(m, m, r, 0.0, PI * 2.0)
        g.fill(face)
        g.save()
        // paint only on the disc already drawn
        g.blendMode = SceneBlendMode.SOURCE_ATOP
        // the seas: soft darker patches, the man in the moon if you look for him
        for (sea in MOON_SEAS) {
            val sx = sea[0]
            val sy = sea[1]
            val ss = sea[2]
            val sa = sea[3]
            val sg = g.createRadialGradient(
                m + sx * r, m + sy * r, 0.0, m + sx * r, m + sy * r, ss * r,
                listOf(
                    ColorStop(0.0, SceneColor.rgba(160, 80, 36, sa)),
                    ColorStop(1.0, SceneColor.rgba(160, 80, 36, 0.0)),
                ),
            )
            g.fillRect(0.0, 0.0, d.toDouble(), d.toDouble(), sg)
        }
        val limb = g.createRadialGradient(
            m, m, r * 0.62, m, m, r,
            listOf(
                ColorStop(0.0, SceneColor.rgba(110, 40, 16, 0.0)),
                ColorStop(1.0, SceneColor.rgba(110, 40, 16, 0.32)),
            ),
        )
        g.fillRect(0.0, 0.0, d.toDouble(), d.toDouble(), limb)
        g.restore()
    }
}

fun createHolidaySky(
    ctx: SceneCanvas,
    cond: SceneConditions,
    random: Random,
    sky: HolidaySky,
): SceneLayer = createHolidaySky(ctx, cond, { random.nextDouble() }, sky)

fun createHolidaySky(
    ctx: SceneCanvas,
    cond: SceneConditions,
    rng: () -> Double,
    sky: HolidaySky,
): SceneLayer {
    val id = sky.id
    val moment = clamp(sky.moment, 0.0, 1.0)
    val night = !cond.isDay
    val look = LOOKS.getValue(id)
    fun rand(a: Double, b: Double): Double = a + rng() * (b - a)

    var w = 260.0
    var h = 900.0
    var top = 0.0
    var dpr = 1.0
    var built = false

    // sprites, baked once per scene
    val glow = softDot(ctx, SceneRgb(255, 255, 255))
    val ember = softDot(ctx, SceneRgb(255, 156, 64))
    // a sky lantern's paper, top to bottom on a unit box: each lantern scales it
    // to its size, so none is made per lantern per frame
    val lanternPaper = ctx.createLinearGradient(
        0.0, -0.5, 0.0, 0.5,
        listOf(
            ColorStop(0.0, SceneColor.rgba(255, 150, 80, 1.0)),
            ColorStop(0.7, SceneColor.rgba(255, 214, 140, 1.0)),
            ColorStop(1.0, SceneColor.rgba(255, 240, 190, 1.0)),
        ),
    )
    val warmDot = softDot(ctx, SceneRgb(255, 176, 96))
    val flake = softDot(ctx, SceneRgb(240, 246, 255))
    val fogPuff = if (id == HolidayId.HALLOWEEN) {
        puffSprite(
            ctx,
            if (night) SceneRgb(118, 100, 150) else SceneRgb(150, 140, 170),
            rng, 520, 110, 30, 0.3, 12.0,
        )
    } else null
    val leafArt: List<SceneSprite?> = when (id) {
        HolidayId.THANKSGIVING, HolidayId.HALLOWEEN -> AUTUMN_LEAVES.map { (f, r) -> leafSprite(ctx, f, r) }
        HolidayId.LUNAR_NEW_YEAR -> listOf(
            leafSprite(ctx, SceneColor.rgb(246, 190, 204), SceneColor.rgba(200, 120, 140, 0.35)),
            leafSprite(ctx, SceneColor.rgb(255, 222, 230), SceneColor.rgba(210, 150, 160, 0.3)),
        )
        else -> emptyList()
    }
    val moonR = 26.0
    // by day it hangs pale in the sky, the way a real moon does
    val moon = if (id == HolidayId.HALLOWEEN) moonSprite(ctx, moonR) else null

    // a moon (or christmas's star) needs a sky to show in
    val clear = 1.0 - 0.55 * smoothstep(0.35, 1.0, cond.cloudCover)

    var wash: SceneBrush? = null
    var moonX = 0.0
    var moonY = 0.0
    val drifters = ArrayList<Drifter>()
    val risers = ArrayList<Riser>()
    val fog = ArrayList<HolidayFogBank>()
    val bats = ArrayList<Bat>()
    var nextBat = rand(1.0, 4.0)
    var flock: Flock? = null
    var nextFlock = rand(4.0, 12.0)
    var witch: Witch? = null
    var nextWitch = rand(6.0, 14.0)
    val glints = ArrayList<Glint>()
    var nextGlint = rand(0.5, 2.0)

    fun skyH(): Double = max(1.0, h - top)
    fun scale(): Double = clamp(sqrt((w * skyH()) / (240.0 * 650.0)), 0.5, 1.3)

    /* ---------------- build ---------------- */

    fun newDrifter(anywhere: Boolean): Drifter {
        val x = rand(-10.0, w + 10.0)
        val y = if (anywhere) rand(top, h) else top - rand(8.0, 40.0)
        val ph = rand(0.0, PI * 2.0)
        val rot = rand(0.0, PI * 2.0)
        val spin = rand(-1.2, 1.2)
        val flip = rand(0.0, PI * 2.0)
        val flipRate = rand(1.6, 3.6)

        if (id == HolidayId.CHRISTMAS) {
            val near = rng() < 0.35
            return Drifter(
                x = x,
                y = y,
                vy = if (near) rand(18.0, 28.0) else rand(9.0, 16.0),
                sway = if (near) 14.0 else 7.0,
                ph = ph,
                size = if (near) rand(1.8, 2.8) else rand(0.8, 1.5),
                rot = rot,
                spin = spin,
                flip = flip,
                flipRate = flipRate,
                a = if (near) rand(0.45, 0.7) else rand(0.22, 0.4),
                kind = 0,
            )
        }
        if (id == HolidayId.NEW_YEAR) {
            return Drifter(
                x = x,
                y = y,
                vy = rand(14.0, 26.0),
                sway = rand(8.0, 16.0),
                ph = ph,
                size = rand(2.4, 3.6),
                rot = rot,
                spin = spin,
                flip = flip,
                flipRate = rand(3.0, 6.0),
                a = rand(0.5, 0.8),
                kind = (rng() * CONFETTI_RGB.size).toInt().coerceIn(0, CONFETTI_RGB.size - 1),
            )
        }
        // leaves and petals
        val petal = id == HolidayId.LUNAR_NEW_YEAR
        val artCount = max(1, leafArt.size)
        return Drifter(
            x = x,
            y = y,
            vy = if (petal) rand(10.0, 18.0) else rand(16.0, 28.0),
            sway = if (petal) rand(12.0, 22.0) else rand(16.0, 30.0),
            ph = ph,
            size = if (petal) rand(6.0, 8.5) else rand(9.0, 13.0),
            rot = rot,
            spin = spin,
            flip = flip,
            flipRate = flipRate,
            a = if (petal) rand(0.5, 0.75) else rand(0.5, 0.72),
            kind = (rng() * artCount).toInt().coerceIn(0, artCount - 1),
        )
    }

    fun newRiser(anywhere: Boolean): Riser {
        if (id == HolidayId.LUNAR_NEW_YEAR) {
            return Riser(
                x = rand(0.1, 0.9) * w,
                y = if (anywhere) rand(top + skyH() * 0.2, h) else h + rand(10.0, 40.0),
                vy = -rand(9.0, 15.0),
                ph = rand(0.0, 6.0),
                size = rand(0.8, 1.15),
                age = if (anywhere) rand(0.0, 30.0) else 0.0,
                life = Double.POSITIVE_INFINITY,
            )
        }
        // a will-o'-wisp: up out of the fog, flickering, gone again
        return Riser(
            x = rand(0.06, 0.94) * w,
            y = h - rand(10.0, skyH() * 0.18),
            vy = -rand(6.0, 12.0),
            ph = rand(0.0, 6.0),
            size = rand(0.8, 1.2),
            age = if (anywhere) rand(0.0, 6.0) else 0.0,
            life = rand(6.0, 10.0),
        )
    }

    fun build() {
        val k = scale()
        val more = 1.0 + moment * 0.7
        // rising behind the sidebar's right edge, in the gap under the first
        // nav row: the section chevrons and badges stay clear of it
        moonX = w - 6.0
        moonY = top + min(70.0, skyH() * 0.11)

        drifters.clear()
        var n = 0
        if (id == HolidayId.THANKSGIVING && cond.precip != PrecipKind.SNOW) n = 6
        if (id == HolidayId.HALLOWEEN && !night && cond.precip == PrecipKind.NONE) n = 3
        if (id == HolidayId.LUNAR_NEW_YEAR && !night && cond.precip == PrecipKind.NONE) n = 7
        if (id == HolidayId.CHRISTMAS && cond.precip == PrecipKind.NONE) n = 24
        if (id == HolidayId.NEW_YEAR && cond.precip == PrecipKind.NONE) n = 15
        n = (n * more * k).roundToInt()
        for (i in 0 until n) drifters.add(newDrifter(true))

        risers.clear()
        var r = 0
        if (id == HolidayId.HALLOWEEN && night) r = 4
        if (id == HolidayId.LUNAR_NEW_YEAR && night) r = 5
        r = (r * (1.0 + moment * 0.8) * sqrt(k)).roundToInt()
        for (i in 0 until r) risers.add(newRiser(true))

        fog.clear()
        if (fogPuff != null) {
            val banks = if (moment > 0.5) 6 else 4
            for (i in 0 until banks) {
                val high = i >= 4 // the big night: a second bank, higher up
                fog.add(
                    HolidayFogBank(
                        x = rand(-0.7, 0.4) * w,
                        y = if (high) lerp(top, h, rand(0.5, 0.65)) else h - rand(0.0, skyH() * 0.14),
                        scale = rand(0.85, 1.3),
                        a = (if (high) rand(0.08, 0.12) else rand(0.16, 0.26)) * (if (night) 1.0 else 0.75),
                        speed = rand(2.5, 6.0) * (if (i % 2 != 0) 1.0 else -0.7),
                    ),
                )
            }
        }

        bats.clear()
        glints.clear()

        wash = if (night) {
            // warm light from below: porch lights, a hearth, lanterns in the street
            ctx.createLinearGradient(
                0.0, h - skyH() * 0.45, 0.0, h,
                listOf(
                    ColorStop(0.0, look.nightRgb.alpha(0.0)),
                    ColorStop(1.0, look.nightRgb.alpha(look.nightA)),
                ),
            )
        } else {
            ctx.createLinearGradient(
                0.0, top, 0.0, h,
                listOf(
                    ColorStop(0.0, look.dayTopRgb.alpha(look.dayTopA)),
                    ColorStop(0.55, look.dayTopRgb.alpha(0.0)),
                    ColorStop(1.0, look.dayBottomRgb.alpha(look.dayBottomA)),
                ),
            )
        }
    }

    /* ---------------- update ---------------- */

    fun spawnBat() {
        val dir = if (rng() < 0.5) -1.0 else 1.0
        // some cross the moon, where you can see them best
        val byMoon = moon != null && rng() < 0.55
        val y = if (byMoon) moonY + rand(-14.0, 14.0) else top + rand(0.04, 0.5) * skyH()
        bats.add(
            Bat(
                x = if (dir > 0.0) -16.0 else w + 16.0,
                y = y,
                vx = dir * rand(36.0, 58.0),
                baseY = y,
                ph = rand(0.0, 6.0),
                flapRate = rand(13.0, 17.0),
                size = rand(8.0, 11.0),
                bob = rand(5.0, 11.0),
            ),
        )
    }

    fun updateLayer(dt: Double, t: Double) {
        for (i in 0 until drifters.size) {
            val d = drifters[i]
            d.y += d.vy * dt
            d.x += sin(t * 0.8 + d.ph) * d.sway * dt
            d.rot += d.spin * dt
            d.flip += d.flipRate * dt
            if (d.y > h + 14.0) drifters[i] = newDrifter(false)
            val cur = drifters[i]
            if (cur.x < -20.0) cur.x = w + 16.0
            if (cur.x > w + 20.0) cur.x = -16.0
        }

        for (i in 0 until risers.size) {
            val r = risers[i]
            r.age += dt
            r.y += r.vy * dt
            r.x += sin(t * 0.5 + r.ph) * 5.0 * dt
            if (r.age > r.life || r.y < top - 30.0) risers[i] = newRiser(false)
        }

        for (i in 0 until fog.size) {
            val f = fog[i]
            f.x += f.speed * dt
            val span = 520.0 * f.scale
            if (f.x > w + 40.0) f.x = -span + 40.0
            if (f.x < -span - 40.0) f.x = w - 40.0
        }

        if (id == HolidayId.HALLOWEEN && night) {
            nextBat -= dt
            val most = lerp(2.0, 6.0, moment).roundToInt()
            if (nextBat <= 0.0 && bats.size < most) {
                spawnBat()
                // on the night itself they come in twos and threes
                if (moment > 0.5 && rng() < 0.6) spawnBat()
                nextBat = lerp(rand(5.0, 14.0), rand(1.5, 5.0), moment)
            }
            for (i in bats.size - 1 downTo 0) {
                val b = bats[i]
                b.x += b.vx * dt
                // a bat never flies straight: it bobs and darts
                b.y = b.baseY + sin(t * 2.3 + b.ph) * b.bob + sin(t * 5.1 + b.ph * 2.0) * 2.5
                if (b.x < -30.0 || b.x > w + 30.0) bats.removeAt(i)
            }

            if (moment > 0.5) {
                nextWitch -= dt
                if (witch == null && nextWitch <= 0.0) {
                    witch = Witch(w + 30.0, moonY + 4.0, -rand(30.0, 38.0), 0.0)
                }
                witch?.let { wt ->
                    wt.age += dt
                    wt.x += wt.vx * dt
                    wt.y = moonY + 4.0 + sin(wt.age * 1.1) * 5.0
                    if (wt.x < -40.0) {
                        witch = null
                        nextWitch = rand(30.0, 50.0)
                    }
                }
            }
        }

        // geese heading south, by day
        if (id == HolidayId.THANKSGIVING && !night && cond.precip == PrecipKind.NONE) {
            nextFlock -= dt
            if (flock == null && nextFlock <= 0.0) {
                val dir = if (rng() < 0.5) -1.0 else 1.0
                val size = 5 + (rng() * 4.0).toInt()
                val birds = ArrayList<Goose>(size)
                birds.add(Goose(0.0, 0.0, rand(0.0, 6.0)))
                for (i in 1 until size) {
                    val arm = if (i % 2 != 0) 1.0 else -1.0
                    val rank = ceil(i / 2.0)
                    birds.add(Goose(-rank * 9.0 * dir, arm * rank * 5.5, rand(0.0, 6.0)))
                }
                flock = Flock(
                    x = if (dir > 0.0) -50.0 else w + 50.0,
                    y = top + rand(0.06, 0.3) * skyH(),
                    vx = dir * rand(22.0, 30.0),
                    birds = birds,
                )
            }
            flock?.let { fl ->
                fl.x += fl.vx * dt
                if (fl.x < -90.0 || fl.x > w + 90.0) {
                    flock = null
                    nextFlock = lerp(rand(30.0, 55.0), rand(14.0, 26.0), moment)
                }
            }
        }

        // new year's: glints, a sparkle here and there in the air
        if (id == HolidayId.NEW_YEAR) {
            nextGlint -= dt
            if (nextGlint <= 0.0) {
                glints.add(
                    Glint(
                        x = rand(0.08, 0.92) * w,
                        y = top + rand(0.05, 0.9) * skyH(),
                        age = 0.0,
                        life = rand(0.9, 1.6),
                        size = rand(5.0, 9.0),
                    ),
                )
                nextGlint = lerp(rand(0.8, 2.0), rand(0.3, 0.9), moment)
            }
            for (i in glints.size - 1 downTo 0) {
                glints[i].age += dt
                if (glints[i].age > glints[i].life) glints.removeAt(i)
            }
        }
    }

    /* ---------------- draw ---------------- */

    fun drawMoon(t: Double) {
        if (moon == null || glow == null) return
        val d = moonR * 2.0 + 4.0
        if (!night) {
            // washed out by daylight: added as light, never a dark disc
            ctx.save()
            ctx.blendMode = SceneBlendMode.LIGHTER
            ctx.globalAlpha = 0.12 * clear
            ctx.drawSprite(moon, moonX - d / 2.0, moonY - d / 2.0, d, d)
            ctx.restore()
            return
        }
        ctx.save()
        ctx.blendMode = SceneBlendMode.LIGHTER
        // the halo: wide and warm, breathing a touch
        val breath = 0.94 + 0.06 * sin(t * 0.35)
        val haloSprite = warmDot ?: glow
        ctx.globalAlpha = 0.24 * clear * breath
        ctx.drawSprite(haloSprite, moonX - moonR * 5.0, moonY - moonR * 5.0, moonR * 10.0, moonR * 10.0)
        ctx.globalAlpha = 0.18 * clear
        ctx.drawSprite(haloSprite, moonX - moonR * 2.2, moonY - moonR * 2.2, moonR * 4.4, moonR * 4.4)
        ctx.restore()
        ctx.globalAlpha = 0.86 * clear
        ctx.drawSprite(moon, moonX - d / 2.0, moonY - d / 2.0, d, d)
        ctx.globalAlpha = 1.0
    }

    /** christmas: one bright star, a slow four-point glint */
    fun drawStar(t: Double) {
        if (id != HolidayId.CHRISTMAS || !night || glow == null) return
        val x = w - 44.0
        val y = top + min(70.0, skyH() * 0.11)
        val pulse = 0.82 + 0.18 * sin(t * 0.9)
        ctx.save()
        ctx.blendMode = SceneBlendMode.LIGHTER
        ctx.globalAlpha = 0.35 * clear * pulse
        ctx.drawSprite(warmDot ?: glow, x - 26.0, y - 26.0, 52.0, 52.0)
        ctx.globalAlpha = clear
        ctx.drawSprite(glow, x - 3.5, y - 3.5, 7.0, 7.0)
        val starRgb = SceneRgb(255, 240, 200)
        for (spike in STAR_SPIKES) {
            val len = spike[0] * pulse
            val ang = spike[1]
            val a = spike[2]
            val dx = cos(ang) * len
            val dy = sin(ang) * len
            val g = ctx.createLinearGradient(
                x - dx, y - dy, x + dx, y + dy,
                listOf(
                    ColorStop(0.0, starRgb.alpha(0.0)),
                    ColorStop(0.5, starRgb.alpha(a * clear)),
                    ColorStop(1.0, starRgb.alpha(0.0)),
                ),
            )
            ctx.lineWidth = 1.0
            ctx.beginPath()
            ctx.moveTo(x - dx, y - dy)
            ctx.lineTo(x + dx, y + dy)
            ctx.stroke(g)
        }
        ctx.restore()
    }

    fun drawFog(t: Double) {
        if (fogPuff == null) return
        for (i in 0 until fog.size) {
            val f = fog[i]
            ctx.globalAlpha = f.a * (0.8 + 0.2 * sin(t * 0.17 + f.y))
            ctx.drawSprite(fogPuff, f.x, f.y - 55.0 * f.scale, 520.0 * f.scale, 110.0 * f.scale)
        }
        ctx.globalAlpha = 1.0
    }

    /** a bat: wings out to the tips, scalloped trailing edge, little ears */
    fun batPath(x: Double, y: Double, s: Double, flap: Double) {
        val lift = flap * s * 0.55
        ctx.beginPath()
        for (dir in -1..1 step 2) {
            val side = dir.toDouble()
            ctx.moveTo(x, y - s * 0.12)
            ctx.quadraticCurveTo(x + side * s * 0.5, y - lift - s * 0.32, x + side * s, y - lift)
            ctx.quadraticCurveTo(
                x + side * s * 0.82,
                y - lift * 0.5 + s * 0.18,
                x + side * s * 0.66,
                y - lift * 0.35 + s * 0.12,
            )
            ctx.quadraticCurveTo(
                x + side * s * 0.54,
                y - lift * 0.2 + s * 0.26,
                x + side * s * 0.36,
                y + s * 0.14,
            )
            ctx.quadraticCurveTo(x + side * s * 0.2, y + s * 0.04, x, y + s * 0.2)
            ctx.closePath()
        }
        ctx.moveTo(x + s * 0.13, y)
        ctx.ellipse(x, y, s * 0.13, s * 0.26, 0.0, 0.0, PI * 2.0)
        ctx.moveTo(x - s * 0.1, y - s * 0.2)
        ctx.lineTo(x - s * 0.07, y - s * 0.4)
        ctx.lineTo(x - s * 0.01, y - s * 0.22)
        ctx.moveTo(x + s * 0.1, y - s * 0.2)
        ctx.lineTo(x + s * 0.07, y - s * 0.4)
        ctx.lineTo(x + s * 0.01, y - s * 0.22)
    }

    /** dark shapes on a dark sky need a rim of light, or they vanish */
    fun silhouette(rim: SceneColor) {
        ctx.lineWidth = 1.1
        ctx.lineJoin = SceneJoin.ROUND
        ctx.stroke(rim)
        ctx.fill(SceneColor.rgba(12, 8, 18, 0.94))
    }

    fun drawBats(t: Double) {
        for (i in 0 until bats.size) {
            val b = bats[i]
            val flap = sin(t * b.flapRate + b.ph)
            // against the moon a bat is pure black; out in the dark, lit at the edge
            val nearMoon = if (moon != null) {
                1.0 - smoothstep(moonR * 0.8, moonR * 3.0, hypot(b.x - moonX, b.y - moonY))
            } else 0.0
            val edge = min(b.x + 16.0, w + 16.0 - b.x) / 24.0
            ctx.globalAlpha = clamp(edge, 0.0, 1.0)
            batPath(b.x, b.y, b.size, flap)
            silhouette(SceneColor.rgba(255, 176, 120, 0.32 - 0.2 * nearMoon))
        }
        ctx.globalAlpha = 1.0
    }

    /** the witch on her broom, flying right to left across the moon */
    fun drawWitch() {
        val wt = witch ?: return
        val s = 11.0
        val x = wt.x
        val y = wt.y
        val cape = sin(wt.age * 6.0) * s * 0.08
        ctx.save()
        ctx.translate(x, y)
        ctx.rotate(0.06)
        ctx.beginPath()
        // the broom: handle out front (left, she flies left), bristles behind
        ctx.moveTo(-s * 1.35, -s * 0.02)
        ctx.lineTo(s * 0.9, s * 0.08)
        ctx.lineTo(s * 0.9, s * 0.18)
        ctx.lineTo(-s * 1.35, s * 0.06)
        ctx.closePath()
        ctx.moveTo(s * 0.82, s * 0.02)
        ctx.lineTo(s * 1.55, -s * 0.22)
        ctx.quadraticCurveTo(s * 1.72, s * 0.14, s * 1.55, s * 0.5)
        ctx.lineTo(s * 0.82, s * 0.24)
        ctx.closePath()
        // her cloak, sitting on the broom, leaning into the flight
        ctx.moveTo(s * 0.42, s * 0.12)
        ctx.quadraticCurveTo(s * 0.5, -s * 0.5, s * 0.02, -s * 0.86)
        ctx.lineTo(-s * 0.22, -s * 0.78)
        ctx.quadraticCurveTo(-s * 0.3, -s * 0.3, -s * 0.36, s * 0.1)
        ctx.closePath()
        // cape streaming back
        ctx.moveTo(s * 0.05, -s * 0.8)
        ctx.quadraticCurveTo(s * 0.75, -s * 0.78, s * 1.15, -s * 0.36 + cape)
        ctx.quadraticCurveTo(s * 0.7, -s * 0.28, s * 0.36, -s * 0.12)
        ctx.closePath()
        // head and the hat, its point bent back in the wind
        ctx.moveTo(-s * 0.02 + s * 0.17, -s * 0.98)
        ctx.arc(-s * 0.02, -s * 0.98, s * 0.17, 0.0, PI * 2.0)
        ctx.moveTo(-s * 0.4, -s * 1.08)
        ctx.lineTo(s * 0.36, -s * 1.12)
        ctx.lineTo(s * 0.3, -s * 1.02)
        ctx.lineTo(-s * 0.4, -s * 1.0)
        ctx.closePath()
        ctx.moveTo(-s * 0.2, -s * 1.08)
        ctx.quadraticCurveTo(-s * 0.05, -s * 1.55, s * 0.45, -s * 1.8)
        ctx.quadraticCurveTo(s * 0.2, -s * 1.45, s * 0.2, -s * 1.1)
        ctx.closePath()
        // a pointed boot, forward
        ctx.moveTo(-s * 0.2, s * 0.08)
        ctx.lineTo(-s * 0.62, s * 0.36)
        ctx.lineTo(-s * 0.48, s * 0.42)
        ctx.lineTo(-s * 0.06, s * 0.18)
        ctx.closePath()
        val edge = clamp(min(x + 30.0, w + 30.0 - x) / 30.0, 0.0, 1.0)
        ctx.globalAlpha = edge
        silhouette(SceneColor.rgba(255, 176, 120, 0.16))
        ctx.restore()
        ctx.globalAlpha = 1.0
    }

    fun drawFlock(t: Double) {
        val fl = flock ?: return
        val dir = sign(fl.vx)
        val stroke = SceneColor.rgba(238, 224, 206, 0.42)
        ctx.lineWidth = 1.1
        ctx.lineCap = SceneCap.ROUND
        ctx.lineJoin = SceneJoin.ROUND
        val edge = clamp(min(fl.x + 60.0, w + 60.0 - fl.x) / 50.0, 0.0, 1.0)
        ctx.globalAlpha = edge
        for (i in 0 until fl.birds.size) {
            val bird = fl.birds[i]
            val x = fl.x + bird.dx
            val y = fl.y + bird.dy
            val s = 4.2
            val flap = sin(t * 5.5 + bird.ph)
            ctx.beginPath()
            ctx.moveTo(x - s, y - flap * s * 0.5)
            ctx.quadraticCurveTo(x - s * 0.4, y - s * 0.3 - flap * s * 0.1, x + dir * s * 0.15, y)
            ctx.quadraticCurveTo(x + s * 0.4, y - s * 0.3 - flap * s * 0.1, x + s, y - flap * s * 0.5)
            ctx.stroke(stroke)
        }
        ctx.globalAlpha = 1.0
    }

    fun drawDrifters() {
        if (drifters.isEmpty()) return
        for (i in 0 until drifters.size) {
            val d = drifters[i]
            if (id == HolidayId.CHRISTMAS) {
                if (flake == null) continue
                ctx.globalAlpha = d.a
                val dd = d.size * 2.6
                ctx.drawSprite(flake, d.x - dd / 2.0, d.y - dd / 2.0, dd, dd)
                continue
            }
            val face = cos(d.flip)
            val c = cos(d.rot)
            val sn = sin(d.rot)
            val sy = max(0.1, abs(face))
            ctx.setTransform(c, sn, -sn * sy, c * sy, d.x, d.y)
            if (id == HolidayId.NEW_YEAR) {
                // a scrap of foil: it flashes when it turns to the light
                ctx.globalAlpha = d.a * (0.45 + 0.55 * abs(face))
                ctx.fillRect(-d.size * 0.5, -d.size, d.size, d.size * 2.0, CONFETTI_RGB[d.kind].alpha(1.0))
            } else {
                val s = leafArt.getOrNull(d.kind) ?: continue
                ctx.globalAlpha = d.a * (0.6 + 0.4 * abs(face))
                val lw = d.size * 1.75
                ctx.drawSprite(s, -lw / 2.0, -d.size / 2.0, lw, d.size)
            }
        }
        ctx.resetTransform()
        ctx.globalAlpha = 1.0
    }

    fun drawRisers(t: Double) {
        if (risers.isEmpty()) return
        ctx.save()
        for (i in 0 until risers.size) {
            val r = risers[i]
            if (id == HolidayId.LUNAR_NEW_YEAR) {
                // a paper sky lantern: glowing from inside, smaller as it climbs away
                val far = 1.0 - smoothstep(top, h, r.y)
                val s = r.size * lerp(1.0, 0.55, far)
                val fade = smoothstep(top - 20.0, top + skyH() * 0.25, r.y)
                val flick = 0.88 + 0.12 * sin(t * 7.0 + r.ph) * sin(t * 3.1 + r.ph)
                ctx.blendMode = SceneBlendMode.LIGHTER
                ctx.globalAlpha = 0.38 * fade * flick
                if (ember != null) ctx.drawSprite(ember, r.x - 18.0 * s, r.y - 18.0 * s, 36.0 * s, 36.0 * s)
                ctx.blendMode = SceneBlendMode.SOURCE_OVER
                ctx.globalAlpha = 0.9 * fade
                val lw = 7.0 * s
                val lh = 9.0 * s
                ctx.save()
                ctx.translate(r.x, r.y)
                ctx.scale(lw, lh)
                ctx.beginPath()
                ctx.moveTo(-0.5, -0.5)
                ctx.lineTo(0.5, -0.5)
                ctx.lineTo(0.36, 0.5)
                ctx.lineTo(-0.36, 0.5)
                ctx.closePath()
                ctx.fill(lanternPaper)
                ctx.restore()
            } else {
                // a will-o'-wisp: a mote of cold fire that wanders up and goes out
                val life = r.age / r.life
                val a = sin(PI * clamp(life, 0.0, 1.0)) *
                    (0.6 + 0.4 * sin(t * 9.0 + r.ph) * sin(t * 4.3 + r.ph))
                ctx.blendMode = SceneBlendMode.LIGHTER
                ctx.globalAlpha = 0.55 * a
                if (ember != null) {
                    ctx.drawSprite(ember, r.x - 7.0 * r.size, r.y - 7.0 * r.size, 14.0 * r.size, 14.0 * r.size)
                }
                ctx.globalAlpha = 0.9 * a
                if (glow != null) ctx.drawSprite(glow, r.x - 1.4, r.y - 1.4, 2.8, 2.8)
            }
        }
        ctx.restore()
    }

    fun drawGlints() {
        if (glints.isEmpty() || glow == null) return
        ctx.save()
        ctx.blendMode = SceneBlendMode.LIGHTER
        val glintColor = SceneColor.rgba(255, 236, 190, 0.8)
        ctx.lineWidth = 0.8
        for (i in 0 until glints.size) {
            val g = glints[i]
            val k = sin(PI * (g.age / g.life))
            val s = g.size * k
            ctx.globalAlpha = 0.7 * k
            ctx.drawSprite(glow, g.x - 2.0, g.y - 2.0, 4.0, 4.0)
            ctx.beginPath()
            ctx.moveTo(g.x - s, g.y)
            ctx.lineTo(g.x + s, g.y)
            ctx.moveTo(g.x, g.y - s)
            ctx.lineTo(g.x, g.y + s)
            ctx.stroke(glintColor)
        }
        ctx.restore()
    }

    return object : SceneLayer {
        override fun resize(nw: Double, nh: Double, ntop: Double, ndpr: Double) {
            val rebuild = !built || abs(nw - w) > 2.0 || abs(nh - h) > 2.0 || abs(ntop - top) > 2.0
            w = max(1.0, nw)
            h = max(1.0, nh)
            top = clamp(ntop, 0.0, h * 0.8)
            dpr = ndpr
            if (rebuild) {
                build()
                built = true
            }
        }

        override fun update(dt: Double, t: Double) = updateLayer(dt, t)

        override fun back(t: Double) {
            wash?.let { ctx.fillRect(0.0, top, w, h - top, it) }
            drawMoon(t)
            drawStar(t)
        }

        override fun front(t: Double) {
            drawFog(t)
            drawFlock(t)
            drawDrifters()
            drawRisers(t)
            drawBats(t)
            drawWitch()
            drawGlints()
        }

        override fun stats(): Map<String, Double> = mapOf(
            "drifters" to drifters.size.toDouble(),
            "risers" to risers.size.toDouble(),
            "fogBanks" to fog.size.toDouble(),
            "bats" to bats.size.toDouble(),
            "witch" to if (witch != null) 1.0 else 0.0,
            "witchX" to (witch?.x ?: -1.0),
            "flock" to (flock?.birds?.size?.toDouble() ?: 0.0),
            "moon" to if (moon != null) 1.0 else 0.0,
        )
    }
}
