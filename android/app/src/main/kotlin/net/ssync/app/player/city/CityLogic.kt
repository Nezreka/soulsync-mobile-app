package net.ssync.app.player.city

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * soul city's rules, the app's copy of the roku's (soulsync-roku
 * source/player/citylogic.brs), which follows the web's screensaver
 * (journey.ts, city-life.ts, engine.ts). pure functions: no views, no
 * bitmaps, so the jvm tests run every one.
 *
 * the still street comes baked (the roku pack the server serves from
 * /static/screensaver/roku/); these say which tiles a moment needs, where
 * the things that move on their own are, and how lit the sky is. the roku
 * keys its animations from these; here a frame asks them straight.
 *
 * names follow the web's: t is the journey clock in seconds, scroll is
 * t * speed, a district is one 6480 px stretch of the route, w the scene
 * width (1920 on a tv, the screen's own shape on a phone).
 */
object CityLogic {

    // ------------------------------------------------------------ the web's helpers

    /** the web's and the roku's mod: always 0 <= x < n */
    fun mod(x: Double, n: Double): Double = x - n * floor(x / n)

    /** brightscript Int(): floor */
    fun fl(x: Double): Int = floor(x).toInt()

    /**
     * journey.ts hash(): a stable 0..1 per integer. worked in single
     * precision as the roku does (its sin() is single precision), so the
     * two draw the same cars, clouds and finds
     */
    fun hash(i: Double): Double {
        val a = (i.toFloat() * 73.41f + 97f)
        val s = sin(a.toDouble()).toFloat() * 19373f
        return (s - floor(s)).toDouble()
    }

    /** city-life.ts noise() */
    fun noise(i: Double): Double {
        val a = i.toFloat() * 91.172f
        val s = sin(a.toDouble()).toFloat() * 9283f
        return (s - floor(s)).toDouble()
    }

    /** journey.ts ease() / city-life.ts ramp(): smoothstep */
    fun ease(v: Double): Double {
        val x = v.coerceIn(0.0, 1.0)
        return x * x * (3 - 2 * x)
    }

    fun wave(x: Double): Double = 0.5 + 0.5 * sin(x)

    // ------------------------------------------------------------ the route

    data class Lane(val width: Double, val groundOffset: Double, val speed: Double, val spacing: Double)
    data class Rail(val track: Double, val speed: Double, val interval: Double)

    data class Plan(
        val motion: CityMotion = CityMotion(),
        val route: List<String> = listOf("downtown", "neighborhood", "beacon", "valley", "highway", "cruise"),
        /** one district's stretch, street to street (city.json plan.block) */
        val spacing: Double = 6480.0,
        val buffer: Double = 2160.0,
        val speed: Double = 36.0,
        val lanes: List<Lane> = listOf(Lane(142.0, 68.0, -130.0, 535.0), Lane(163.0, 10.0, 164.0, 628.0)),
        val findPeriod: Double = 53.0,
        val findStart: Double = 13.0,
        val findDuration: Double = 25.0,
        val beaconPeriod: Double = 12.0,
        val find: List<String> = emptyList(),
        val rail: Rail = Rail(736.0, 97.0, 71.0),
    ) {
        /** the built part of a district (spacing less the open stretch) */
        val block: Double get() = spacing - buffer
        val lap: Double get() = spacing * route.size
    }

    fun district(plan: Plan, i: Int): String = plan.route[mod(i.toDouble(), plan.route.size.toDouble()).toInt()]

    // ------------------------------------------------------------ tiles: load ahead, drop behind

    data class Window(val first: Int, val last: Int)

    /**
     * the baked tiles a moment needs: every tile on screen plus [ahead] px of
     * road still to come (it loads while it's off screen), nothing behind.
     * tiles are numbered along the endless road; road tile k shows the pack's
     * tile k mod tiles
     */
    fun tileWindow(scroll: Double, width: Double, tile: Int, ahead: Double): Window =
        Window(fl(scroll / tile), fl((scroll + width + ahead) / tile))

    fun tileAsset(k: Int, tiles: Int): Int = mod(k.toDouble(), tiles.toDouble()).toInt()

    data class Diff(val add: List<Int>, val drop: List<Int>)

    /** what to load and what to let go of, given the road tiles held now */
    fun windowDiff(have: Set<Int>, first: Int, last: Int): Diff =
        Diff((first..last).filter { it !in have }, have.filter { it < first || it > last }.sorted())

    // ------------------------------------------------------------ the sky (city(), engine skyAt())

    data class Sky(
        val day: Boolean,
        val progress: Double,
        val dayWash: Double,
        val daylight: Double,
        val cloudWash: Double,
        val sunAlpha: Double,
        val sunX: Double,
        val sunY: Double,
        val skyFrom: Int,
        val skyTo: Int,
    ) {
        /** the bays' water tiles: day once the light is up */
        val variant: String get() = if (daylight > 0.4) "day" else "night"
    }

    /** the hour's light; clouds is the web's no-weather 0.28 */
    fun sky(hour: Double, w: Double, clouds: Double = 0.28): Sky {
        val day = hour >= 6 && hour < 18
        val progress = mod(hour - 6, 12.0) / 12.0
        val arc = ease(sin(progress * PI) * 3)
        val (from, to) = skyAt(hour)
        return Sky(
            day = day,
            progress = progress,
            dayWash = if (day) arc else 0.0,
            daylight = if (day) arc * (1 - clouds * 0.55) else 0.0,
            cloudWash = clouds * 0.58,
            sunAlpha = ease(min(progress, 1 - progress) * 25) * (1 - clouds * 0.78),
            sunX = w * (0.11 + 0.78 * progress),
            sunY = 465 - 320 * sin(progress * PI),
            skyFrom = from,
            skyTo = to,
        )
    }

    private val SKY_BASE = 0x0d0621 to 0x43257e
    private val SKY_DAWN = 0x120b31 to 0x6d5ba6
    private val SKY_DUSK = 0x170a38 to 0x8a4470

    /** engine.ts skyAt() for the city (manifest: sky, skyDawn, skyDusk), rgb ints (from, to) */
    fun skyAt(hour: Double): Pair<Int, Int> {
        val keys = listOf(
            0.0 to SKY_BASE, 4.75 to SKY_BASE, 6.25 to SKY_DAWN, 7.75 to SKY_BASE,
            16.5 to SKY_BASE, 18.25 to SKY_DUSK, 19.75 to SKY_BASE, 24.0 to SKY_BASE,
        )
        val h = mod(hour, 24.0)
        for (i in 1 until keys.size) {
            if (h <= keys[i].first) {
                val (h0, p0) = keys[i - 1]
                val (h1, p1) = keys[i]
                if (p0 == p1) return p0
                val f = (h - h0) / (h1 - h0)
                return mixRgb(p0.first, p1.first, f) to mixRgb(p0.second, p1.second, f)
            }
        }
        return SKY_BASE
    }

    /** engine.ts mixHex() on rgb ints */
    fun mixRgb(a: Int, b: Int, t: Double): Int {
        val f = t.coerceIn(0.0, 1.0)
        var out = 0
        for (shift in intArrayOf(16, 8, 0)) {
            val ca = (a shr shift) and 0xff
            val cb = (b shr shift) and 0xff
            val v = floor(ca + (cb - ca) * f + 0.5).toInt()
            out = out or (v shl shift)
        }
        return out
    }

    // ------------------------------------------------------------ far planes

    data class Placed(val x: Double, val y: Double, val w: Double, val h: Double, val flip: Boolean, val alpha: Double)

    fun cirrusGap(j: Int): Double = if (j == 1) 970.0 else 690.0

    /** city(): the cirrus rows. row j's cloud i sits at i * gap on its plane */
    fun cirrus(i: Int, j: Int): Placed {
        val gap = cirrusGap(j)
        val width = gap * (0.44 + hash((i + 37 * j).toDouble()) * 0.54)
        val alpha = if (j == 1) 0.36 + 0.28 * 0.52 else 0.12 + 0.28 * 0.52
        return Placed(
            x = i * gap,
            y = 78.0 + j * 130 + hash(i.toDouble()) * 140,
            w = width,
            h = width * 724 / 2172 * (0.78 + 0.42 * hash((i + 93).toDouble())),
            flip = hash((i + 71 * j).toDouble()) > 0.5,
            alpha = min(1.0, alpha),
        )
    }

    fun cirrusSpeed(j: Int): Double = if (j == 1) 6.2 else 1.65

    /** city(): the ridge rows, mirror-tiled. tile n of row j on its plane */
    fun ridge(n: Int, j: Int): Placed {
        val span = if (j == 1) 1860.0 else 2340.0
        val alpha = 1.0
        val h = span * 724 / 2108
        return Placed(n * span, 953 - h, span + 1, h, n % 2 != 0, alpha)
    }

    fun ridgeSpeed(j: Int): Double = if (j == 1) 8.0 else 4.0

    val HILL_SPEEDS = doubleArrayOf(3.0, 7.0, 11.0)
    const val HILL_PERIOD = 1596.0

    data class Tower(val key: String, val x: Double, val w: Double, val bottom: Double, val alpha: Double)

    /** downtown's two far towers, on a plane sliding at 0.56 of the street */
    fun towers(plan: Plan, i: Int): List<Tower> {
        if (district(plan, i) != "downtown") return emptyList()
        val base = i * plan.spacing * 0.56
        return listOf(Tower("${i}a", base - 120, 2470.0, 899.0, 1.0), Tower("${i}b", base + 2290, 1810.0, 901.0, 1.0))
    }

    // ------------------------------------------------------------ street lamps (journey.ts streetLamp, lampPower)

    data class Lamp(val kind: Int, val scale: Double, val bulb: Double)

    fun streetLamp(plan: Plan, k: Int): Lamp? {
        val offset = mod(k * 360.0, plan.spacing)
        val zone = district(plan, fl(k * 360.0 / plan.spacing))
        if (offset >= plan.block && mod(offset, 720.0) != 0.0) return null
        if (zone == "valley" && offset < plan.block && mod(offset, 1080.0) != 0.0) return null
        val kind = when {
            zone == "highway" && offset < plan.block -> 2
            zone == "neighborhood" || zone == "valley" -> 1
            else -> 0
        }
        val scale = doubleArrayOf(0.209, 0.255, 0.48)[kind]
        return Lamp(kind, scale, k * 360.0 + 22 + doubleArrayOf(0.0, 195.0, 245.0)[kind] * scale)
    }

    /** one pole in five flickers */
    fun lampFlickers(k: Int, seed: Int): Boolean = mod((k + seed).toDouble(), 5.0) == 0.0

    /** lampPower's dip within its 47 s cycle, at [elapsed] */
    fun lampDip(elapsed: Double): Double =
        1 - 0.68 * ease(min(elapsed / 0.13, (0.48 - elapsed) / 0.26)) -
            0.24 * ease(min((elapsed - 0.55) / 0.1, (0.87 - elapsed) / 0.22))

    /** a lamp's light at time t: 1 steady, dipping once per 47 s for the one in five that flickers */
    fun lampPower(t: Double, k: Int, seed: Int): Double {
        if (!lampFlickers(k, seed)) return 1.0
        return lampDip(mod(t + 47 * hash((k + seed).toDouble()), 47.0))
    }

    // ------------------------------------------------------------ traffic (journey.ts vehicle, trafficGroup)

    /** Local calendar, Sunday = 0, matching the web holiday windows
     *  (holidays.ts): about two weeks with the day in the middle.
     *  christmas dec 18-28, new year dec 29-jan 4, halloween oct 24-nov 7,
     *  the fourth jun 27-jul 11, thanksgiving a week either side of the
     *  fourth thursday of november */
    fun season(month: Int, day: Int, weekday: Int): String? {
        if (month == 11 || month == 12) {
            val ofNov = if (month == 11) day else 30 + day
            val nov1 = Math.floorMod(weekday - (ofNov - 1), 7)
            val thursday = 1 + Math.floorMod(4 - nov1, 7) + 21
            if (kotlin.math.abs(ofNov - thursday) <= 7) return "thanksgiving"
        }
        val md = month * 100 + day
        return when {
            md in 1218..1228 -> "christmas"
            md in 1024..1107 -> "halloween"
            md >= 1229 || md <= 104 -> "fireworks"
            md in 627..711 -> "fireworks"
            else -> null
        }
    }

    // Choose the district at the slot's centre crossing, once for its whole pass.
    fun localCar(plan: Plan, slot: Int, li: Int, seed: Int, holiday: String?): String? {
        val lane = plan.lanes[li]
        val batch = fl(slot / 3.0)
        val dir = if (lane.speed > 0) 1 else -1
        if (slot - batch * 3 != 1 + fl(hash((seed + dir * 103 + batch).toDouble()) * 2)) return null
        val at = 960 + (960 - (slot + .5) * lane.spacing) * plan.speed / lane.speed
        val mix = ease((mod(at, plan.spacing) - plan.block) / plan.buffer)
        val zone = district(plan, fl(at / plan.spacing) + if (hash((slot * 17 + seed + dir * 83).toDouble()) < mix) 1 else 0)
        val local = zone != "holiday"
        val row = if (local) Plan().route.indexOf(zone)
            else listOf("christmas", "halloween", "thanksgiving", "fireworks").indexOf(holiday)
        if (row < 0) return null
        val index = 2 * row + ((batch + seed + li) and 1)
        return "car-$li-" + (if (local) "locals-" else "parade-") + index
    }

    /** the vehicle dealt to lane slot [slot]: its sprite's key in city.json */
    fun vehicle(slot: Int, dir: Int, seed: Int, laneIdx: Int): String {
        var i = slot + mod(seed.toDouble(), 541.0).toInt()
        if (dir <= 0) i += 73
        val visitor = dir > 0 && mod(i.toDouble(), 15.0) == 0.0
        val service = !visitor && mod(i.toDouble(), 6.0) == 1.0
        val batch = fl(i / 16.0)
        val mult = if (hash(batch.toDouble()) > 0.5) 5 else 11
        val ordinary = mod((i * mult + fl(hash((batch + 37).toDouble()) * 16)).toDouble(), 16.0).toInt()
        val (sheet, index) = when {
            visitor -> "visitors" to mod((fl(i / 15.0) * 3).toDouble(), 8.0).toInt()
            service -> "workday" to mod((fl(i / 6.0) * 5).toDouble(), 8.0).toInt()
            ordinary < 8 -> "fleet" to ordinary % 8
            else -> "commuters" to ordinary % 8
        }
        return "car-$laneIdx-$sheet-$index"
    }

    /** a lane's four cars of group g, as places on the lane's own plane */
    fun trafficGroup(g: Int, lane: Lane, seed: Int): DoubleArray {
        val sign = if (lane.speed < 0) -1 else 1
        val key = g * 4 + seed + sign * 103
        val clearance = lane.width * 2.62
        val slack = 4 * (lane.spacing - clearance)
        val offs = DoubleArray(4) { hash((key + it).toDouble()) * slack }
        offs.sort()
        return DoubleArray(4) { g * 4 * lane.spacing + it * clearance + offs[it] }
    }

    /** the lane groups that can show a car on screen at time t */
    fun trafficGroups(lane: Lane, t: Double, w: Double): Window {
        val travel = t * lane.speed
        val span = 4 * lane.spacing
        return Window(fl((-travel - 320 - span) / span), fl((w + 320 - travel) / span))
    }

    // ------------------------------------------------------------ things that pass (skyPass, migration, banner)

    data class SkyPass(val id: Int, val turn: Int, val start: Double, val duration: Double, val progress: Double)

    private val SKY_ORDER = intArrayOf(0, 2, 1, 0, 2, 1, 0, 2, 3, 1, 0, 2)

    fun skyPass(t: Double, plan: Plan): SkyPass {
        val interval = plan.spacing / plan.speed / 2
        val turn = fl(t / interval)
        val id = SKY_ORDER[mod(turn.toDouble(), 12.0).toInt()]
        val duration = doubleArrayOf(29.0, 24.0, 51.0, 45.0)[id]
        val start = turn * interval + 5
        return SkyPass(id, turn, start, duration, (t - start) / duration)
    }

    /** where sky pass [id] is at progress p, screen px (its centre) */
    fun skyAt(id: Int, p: Double, t: Double, w: Double): Pair<Double, Double> {
        var y = doubleArrayOf(191.0, 114.0, 228.0, 246.0)[id] + doubleArrayOf(62.0, -108.0, 26.0, 88.0)[id] * (p - 0.5)
        if (id == 3) y += 33 * sin(t * 0.48)
        if (id == 2) y += 7 * sin(t * 0.32)
        return (w + 310 - p * (w + 620)) to y
    }

    data class Flock(val turn: Int, val start: Double, val duration: Double, val dir: Int, val count: Int, val y: Double)

    /** migration(): the geese's 73 s cycle (flying 8..41 s of it) */
    fun flock(t: Double, seed: Int): Flock {
        val turn = fl(t / 73)
        return Flock(
            turn = turn, start = turn * 73.0 + 8, duration = 33.0,
            dir = if (turn % 2 != 0) 1 else -1,
            count = 6 + fl(hash(turn.toDouble()) * 6),
            y = 185 + hash((turn + seed).toDouble()) * 140,
        )
    }

    /** the flock's x at time t (its lead goose) */
    fun flockX(f: Flock, t: Double, w: Double): Double {
        val p = (t - f.start) / f.duration
        val a = -320 + p * (w + 640)
        return if (f.dir < 0) w - a else a
    }

    data class Banner(val kind: String, val n: Int, val start: Double, val duration: Double)

    /** city-life banner(): every lap of a district something crosses high up */
    fun bannerPass(t: Double, seed: Int, plan: Plan): Banner {
        val period = plan.spacing / plan.speed
        val n = fl(t / period)
        val begin = n * period + 55 + 14 * noise((n * 43 + seed + 7).toDouble())
        if (mod((n + seed).toDouble(), 2.0).toInt() == 1) {
            return if (mod((n + seed).toDouble(), 4.0).toInt() == 1) Banner("car", n, begin, 13.0)
            else Banner("balloon", n, begin, 59.0)
        }
        return Banner("plane", n, begin, 40.0)
    }

    /** the banner group's place at time tt */
    fun bannerAt(b: Banner, tt: Double, w: Double): Pair<Double, Double> {
        val a = (tt - b.start) / b.duration
        return when (b.kind) {
            "plane" -> (w + 110 - (w + 640) * a) to (151 + 19 * sin(tt * 0.38))
            "car" -> (w + 140 - (w + 280) * a) to (324 - a * 177)
            else -> (w + 140 - (w + 280) * a) to (238 + 17 * sin(tt * 0.41))
        }
    }

    // ------------------------------------------------------------ landmarks that hold their place

    /** the lighthouse and the liner (bay()): screen x of their anchor while their district (screen x = x) passes */
    fun bayAnchor(x: Double, w: Double): Double = x + 2160 + 1160 * kotlin.math.tanh((w / 2 - x - 2160) / 2000)

    /** the castle hill (railway()) */
    fun castleHill(x: Double, speed: Double): Double = x + 2460 + 620 * kotlin.math.tanh((-x / speed - 42) / 44)

    /** the cove cabin (railway()) */
    fun coveCabin(x: Double, speed: Double): Double = x + 1640 + ((-x / speed - 42) * 6).coerceIn(-200.0, 200.0)

    /** when a district at world x is on screen, in journey time (t0, t1) */
    fun onScreen(xw: Double, width: Double, margin: Double, plan: Plan, w: Double): Pair<Double, Double> =
        (xw - w - margin) / plan.speed to (xw + width + margin) / plan.speed

    // ------------------------------------------------------------ the lighthouse beam (beaconSweep)

    data class Beam(val depth: Double, val dx: Double, val y: Double, val angle: Double, val length: Double, val spread: Double, val alpha: Double)

    /**
     * the beam at time t, pivoting at the lamp 545 up the screen: its
     * direction (radians, clockwise from +x as a canvas turns), its length,
     * its spread (the sprite's vertical scale) and its strength
     */
    data class Encounter(val x: Double, val y: Double, val opacity: Double)

    fun serpent(t: Double, plan: Plan, seed: Int, beam: Beam): Encounter? {
        val pass = fl((t - 240) / plan.beaconPeriod)
        if (beam.depth <= 0 || Math.floorMod(pass, 3) != fl(hash(seed + floor(pass / 3.0)) * 3)) return null
        val bearing = (hash(pass + seed + 91.0) - .5) * 1.3
        val x = 540 * sin(bearing)
        val y = 655 + 199 * cos(bearing)
        return Encounter(x, y, ease(1 - kotlin.math.hypot(beam.dx - x, beam.y - y) / 166))
    }

    fun beam(t: Double, plan: Plan): Beam {
        val turns = (t - 240) / plan.beaconPeriod
        val angle = (mod(turns, 1.0) - 0.5) * 2 * PI
        val depth = cos(angle)
        val dx = 540 * sin(angle)
        val dy = 655 + 199 * depth - 545
        return Beam(
            depth = depth, dx = dx, y = dy + 545,
            angle = atan2(dy, dx),
            length = sqrt(dx * dx + dy * dy),
            spread = (68 + depth * 31) / 80,
            alpha = 0.71 + 0.29 * wave(depth * 1.5),
        )
    }

    // ------------------------------------------------------------ the express (expressAt)

    data class Express(val head: Double, val phase: Double, val coaches: Int)

    /** the train's head on the street for the highway district at world x [xw] */
    fun express(t: Double, xw: Double, plan: Plan): Express {
        val seconds = t - xw / plan.speed
        val phase = mod(seconds + 1, plan.rail.interval)
        val coaches = if (mod(fl((seconds + 1) / plan.rail.interval).toDouble(), 2.0) != 0.0) 3 else 5
        return Express(xw + plan.block - phase * plan.rail.speed, phase, coaches)
    }

    // ------------------------------------------------------------ the saucer and its cow (city-life herd)

    /** the visit's age at time t for the valley at world x [xw] (0 its middle) */
    fun herdAge(t: Double, xw: Double, plan: Plan, w: Double): Double {
        val x = xw - t * plan.speed
        return (min(960.0, w * 0.5) - x) / plan.speed - 70
    }

    data class HerdPose(
        val lift: Double, val cowDy: Double, val cowRot: Double,
        val ufoDy: Double, val ufoDx: Double, val beam: Double, val shown: Boolean,
    )

    /** the visit at age a (and the clock t for the hover) */
    fun herdPose(a: Double, t: Double): HerdPose {
        val lift = ease((a + 6) / 5) * ease((6 - a) / 4)
        val beam = ease((a + 9) / 2) * ease((9 - a) / 2)
        val absA = kotlin.math.abs(a)
        return HerdPose(
            lift = lift,
            cowDy = -lift * 184,
            cowRot = lift * 0.14 * sin(t * 2),
            ufoDy = -315 - 695 * ease((absA - 8) / 6) + 7 * sin(t * 2),
            ufoDx = 10 * sin(t * 0.7),
            beam = beam,
            shown = absA < 14,
        )
    }

    // ------------------------------------------------------------ the street find (streetFind)

    data class Find(val turn: Int, val id: Int, val xw: Double, val y: Double, val born: Double, val duration: Double, val name: String)

    fun find(t: Double, seed: Int, plan: Plan, w: Double, second: Boolean = false): Find? {
        val count = plan.find.size
        if (count == 0 || (second && count < 2)) return null
        val turn = fl(t / plan.findPeriod)
        val half = (count / 2).coerceAtLeast(1)
        val slot = if (second) half + (turn + turn / half) % half else turn % half
        val id = mod((slot + seed).toDouble(), count.toDouble()).toInt()
        val travel = min(plan.findDuration * plan.speed, (w - 120) * .68).coerceAtLeast(0.0)
        val room = (w - 120 - travel).coerceAtLeast(0.0)
        val start = 60 + travel + ((if (second) .64 else 0.0) + .36 * hash((turn + seed + if (second) 71 else 0).toDouble())) * room
        val born = turn * plan.findPeriod + plan.findStart
        val xw = start + born * plan.speed
        val location = mod(xw, plan.spacing)
        val zone = district(plan, fl(xw / plan.spacing))
        var y = 959.0
        if (zone == "valley" && id != 1 && location > 200 && location < plan.block - 200) y = 891.0
        if (location < plan.block && (zone == "beacon" || zone == "cruise") && (id == 0 || id == 2)) y = 912.0
        return Find(turn, id, xw, y, born, travel / plan.speed, plan.find[id])
    }

    /** the find's fade: 2 s in, 2 s out */
    fun findAlpha(phase: Double, duration: Double): Double = min(phase / 2, (duration - phase) / 2).coerceIn(0.0, 1.0)

    /** the corner clock: "9:05 PM", or "21:05" when the device keeps 24 hour time */
    fun clockText(hour: Int, minute: Int, h24: Boolean): String {
        if (h24) return "%02d:%02d".format(hour, minute)
        val h = (hour % 12).let { if (it == 0) 12 else it }
        return "%d:%02d %s".format(h, minute, if (hour >= 12) "PM" else "AM")
    }

    // ------------------------------------------------------------ which art

    /**
     * the pack's scale: 1:1 ("fhd") where the screen draws 1080 lines or more
     * and the device isn't short of memory, 2/3 ("hd") otherwise (the scene
     * is laid out at 1080 either way; 2/3 art takes less than half the memory)
     */
    fun artScale(screenHeightPx: Int, lowRam: Boolean): String = if (screenHeightPx >= 1000 && !lowRam) "fhd" else "hd"
}
