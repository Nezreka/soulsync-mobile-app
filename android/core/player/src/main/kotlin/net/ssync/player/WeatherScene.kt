package net.ssync.player

import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * the sidebar's weather scene. it paints the sky as it actually is: how
 * cloudy, day or night, where the sun sits, which way the wind blows and
 * how hard it gusts, how heavy the rain or snow falls.
 *
 * pure drawing: no ui toolkit, no timers. the caller owns the canvas and the
 * animation loop and calls frame(dt, t).
 *
 * layers, back to front: sky light (sun glow, rays, moon, stars), clouds,
 * fog, rain or snow, wind streamlines and leaves, lightning.
 *
 * everything stays faint. it sits behind the nav, so it's a mood, never
 * the subject.
 */

enum class SkyKind { CLEAR, PARTLY, CLOUDY, OVERCAST, FOG }
enum class PrecipKind { NONE, RAIN, SNOW }
enum class Season { SPRING, SUMMER, AUTUMN, WINTER }

data class SceneConditions(
    val sky: SkyKind,
    val precip: PrecipKind,
    /** how hard it falls, 0..1 */
    val intensity: Double,
    val thunder: Boolean,
    val isDay: Boolean,
    /** 0..1 */
    val cloudCover: Double,
    val windMph: Double,
    val gustMph: Double,
    /** meteorological, the direction the wind comes FROM. null when unknown */
    val windFromDeg: Double?,
    /** 0 at sunrise, 1 at sunset. null when unknown */
    val dayPhase: Double?,
    /** 1 right at sunrise or sunset, 0 an hour or more away */
    val twilight: Double,
    val season: Season,
)

/** the parts of the weather snapshot the scene reads */
data class SceneWeatherCurrent(
    val weatherCode: Int? = null,
    val windSpeed: Double? = null,
    val windGusts: Double? = null,
    val windDirection: Double? = null,
    val isDay: Boolean? = null,
    val cloudCover: Double? = null,
    val precipitation: Double? = null,
)

data class SceneWeatherDaily(
    val sunrise: String? = null,
    val sunset: String? = null,
)

data class SceneWeatherInput(
    val utcOffsetSeconds: Int = 0,
    val current: SceneWeatherCurrent = SceneWeatherCurrent(),
    val daily: List<SceneWeatherDaily> = emptyList(),
)

/* ------------------------------------------------------------------ */
/* reading the weather                                                 */
/* ------------------------------------------------------------------ */

private val RAIN_INTENSITY: Map<Int, Double> = mapOf(
    51 to 0.2,
    53 to 0.3,
    55 to 0.42,
    56 to 0.25,
    57 to 0.42,
    61 to 0.4,
    63 to 0.65,
    65 to 0.95,
    66 to 0.45,
    67 to 0.8,
    80 to 0.45,
    81 to 0.72,
    82 to 1.0,
    95 to 0.75,
    96 to 0.85,
    99 to 1.0,
)

private val SNOW_INTENSITY: Map<Int, Double> = mapOf(
    71 to 0.3,
    73 to 0.58,
    75 to 0.92,
    77 to 0.25,
    85 to 0.5,
    86 to 0.9,
)

private val THUNDER_CODES = setOf(95, 96, 99)

private val LOCAL_TIME_RE = Regex("T(\\d{2}):(\\d{2})")

/** 0-based month (0 = jan .. 11 = dec) to season, flipped in the southern hemisphere */
fun seasonForMonth(month0: Int, southern: Boolean = false): Season {
    val m = if (southern) (month0 + 6) % 12 else month0
    if (m in 2..4) return Season.SPRING
    if (m in 5..7) return Season.SUMMER
    if (m in 8..10) return Season.AUTUMN
    return Season.WINTER
}

/** "2026-10-06T07:14" (location-local, no offset) -> minutes since midnight */
private fun parseLocalMinutes(iso: String?): Int? {
    val m = LOCAL_TIME_RE.find(iso ?: "") ?: return null
    return m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
}

/**
 * the snapshot -> what to paint. older cached snapshots don't carry the
 * scene fields, every one of them has a sane fallback.
 */
fun conditionsFromWeather(
    w: SceneWeatherInput,
    nowMs: Long = System.currentTimeMillis(),
    latitude: Double = 0.0,
): SceneConditions {
    val cur = w.current
    val code = cur.weatherCode ?: 0
    val local = Instant.ofEpochMilli(nowMs + w.utcOffsetSeconds * 1000L).atZone(ZoneOffset.UTC)
    val nowMin = local.hour * 60 + local.minute

    var precip = PrecipKind.NONE
    var intensity = 0.0
    val rainInt = RAIN_INTENSITY[code]
    val snowInt = SNOW_INTENSITY[code]
    if (rainInt != null) {
        precip = PrecipKind.RAIN
        intensity = rainInt
    } else if (snowInt != null) {
        precip = PrecipKind.SNOW
        intensity = snowInt
    }
    // the measured amount sharpens the code's guess (mm in the last 15 min)
    if (precip != PrecipKind.NONE && cur.precipitation != null && cur.precipitation > 0.0) {
        intensity = clamp(lerp(intensity, cur.precipitation / 4.0, 0.4), 0.15, 1.0)
    }

    var sky = when {
        code == 45 || code == 48 -> SkyKind.FOG
        precip != PrecipKind.NONE || code == 3 -> SkyKind.OVERCAST
        code == 2 -> SkyKind.PARTLY
        code == 1 -> SkyKind.CLEAR
        else -> SkyKind.CLEAR
    }

    val coverFallback = when (sky) {
        SkyKind.CLEAR -> if (code == 1) 0.18 else 0.04
        SkyKind.PARTLY -> 0.5
        SkyKind.CLOUDY -> 0.7
        SkyKind.OVERCAST -> 0.92
        SkyKind.FOG -> 0.7
    }
    var cloudCover = if (cur.cloudCover != null) {
        clamp(cur.cloudCover / 100.0, 0.0, 1.0)
    } else {
        coverFallback
    }
    if (sky == SkyKind.PARTLY && cloudCover > 0.75) sky = SkyKind.CLOUDY

    val day0 = w.daily.firstOrNull()
    val sunrise = parseLocalMinutes(day0?.sunrise)
    val sunset = parseLocalMinutes(day0?.sunset)
    val isDay = cur.isDay ?: if (sunrise != null && sunset != null) {
        nowMin >= sunrise && nowMin < sunset
    } else {
        nowMin >= 6 * 60 && nowMin < 19 * 60
    }

    var dayPhase: Double? = null
    var twilight = 0.0
    if (sunrise != null && sunset != null && sunset > sunrise) {
        dayPhase = clamp((nowMin - sunrise).toDouble() / (sunset - sunrise), 0.0, 1.0)
        val nearest = min(abs(nowMin - sunrise), abs(nowMin - sunset))
        twilight = 1.0 - smoothstep(0.0, 60.0, nearest.toDouble())
    }
    if (precip == PrecipKind.RAIN || precip == PrecipKind.SNOW) {
        cloudCover = max(cloudCover, 0.8)
    }

    return SceneConditions(
        sky = sky,
        precip = precip,
        intensity = intensity,
        thunder = code in THUNDER_CODES,
        isDay = isDay,
        cloudCover = cloudCover,
        windMph = max(0.0, cur.windSpeed ?: 0.0),
        gustMph = max(cur.windGusts ?: 0.0, cur.windSpeed ?: 0.0),
        windFromDeg = cur.windDirection,
        dayPhase = dayPhase,
        twilight = twilight,
        season = seasonForMonth(local.monthValue - 1, latitude < 0.0),
    )
}

/**
 * the sidebar is a side view: rain falls down, so only the wind's east-west
 * part moves things across. +1 blows left to right. a north or south wind
 * still drifts (never a dead-still sideways 0), it just leans one way less.
 */
fun windSide(fromDeg: Double?): Double {
    if (fromDeg == null) return 1.0
    val toward = ((fromDeg + 180.0) * PI) / 180.0
    val east = sin(toward)
    val s = if (east < 0.0) -1.0 else 1.0
    return s * lerp(0.45, 1.0, abs(east))
}

/** 0..1, how much the wind should show. calm under ~8 mph */
fun windStrength(windMph: Double, gustMph: Double): Double =
    clamp((max(windMph, gustMph * 0.7) - 8.0) / 28.0, 0.0, 1.0)

fun windStrength(c: SceneConditions): Double = windStrength(c.windMph, c.gustMph)

/**
 * gusts: slow swells between the steady wind and the gust speed, with calm
 * stretches between. 0..1, smooth, never periodic to the eye (two
 * incommensurate waves).
 */
fun gustEnvelope(t: Double): Double {
    val raw = 0.5 + 0.5 * (0.62 * sin(t * 0.37) + 0.38 * sin(t * 0.83 + 1.3))
    return smoothstep(0.38, 1.0, raw).pow(1.3)
}

/** converts a parsed SidebarWeather into the scene engine's input */
fun SidebarWeather.toSceneWeatherInput(): SceneWeatherInput = SceneWeatherInput(
    utcOffsetSeconds = utcOffsetSeconds,
    current = SceneWeatherCurrent(
        weatherCode = weatherCode,
        windSpeed = windSpeed,
        windGusts = windGusts,
        windDirection = windDirection,
        isDay = isDayProvided,
        cloudCover = cloudCover?.toDouble(),
        precipitation = precipitation,
    ),
    daily = if (sunrise != null || sunset != null) {
        listOf(SceneWeatherDaily(sunrise = sunrise, sunset = sunset))
    } else {
        emptyList()
    },
)

/** what the scene paints for a SidebarWeather, including christmas day snow */
fun SidebarWeather.sceneConditions(nowMs: Long = System.currentTimeMillis()): SceneConditions {
    val sky = conditionsFromWeather(toSceneWeatherInput(), nowMs, latitude)
    // christmas day snows, it's christmas. real snow keeps its own weight
    if (holidayMoment(nowMs)?.snow == true && sky.precip != PrecipKind.SNOW) {
        return sky.copy(
            precip = PrecipKind.SNOW,
            intensity = 0.38,
            sky = if (sky.sky == SkyKind.FOG) SkyKind.FOG else SkyKind.OVERCAST,
            cloudCover = max(sky.cloudCover, 0.75),
            thunder = false,
        )
    }
    return sky
}

/** what the holiday adds to the scene canvas (fireworks and colours) */
fun SidebarWeather.sceneExtras(
    nowMs: Long = System.currentTimeMillis(),
    layer: SceneLayer? = null,
    light: Boolean = false,
): SceneExtras {
    val h = holidayMoment(nowMs)
    return SceneExtras(
        fireworks = h?.fireworks ?: 0.0,
        fireworkColors = if (h?.id == HolidayId.LUNAR_NEW_YEAR) Holidays.LUNAR_FIREWORKS else null,
        layer = layer,
        light = light,
    )
}

/* ------------------------------------------------------------------ */
/* the engine                                                          */
/* ------------------------------------------------------------------ */

interface WeatherSceneEngine {
    /** `top`: where the sky starts showing, under the opaque header */
    fun resize(w: Double, h: Double, dpr: Double, top: Double = 0.0)

    /** dt and t in seconds */
    fun frame(dt: Double, t: Double)

    /** particle counts, for tests and diagnostics */
    fun stats(): Map<String, Double>
}

/** something painted along with the weather: a holiday's sky */
interface SceneLayer {
    fun resize(w: Double, h: Double, top: Double, dpr: Double)
    fun update(dt: Double, t: Double)

    /** under the clouds: light, a moon */
    fun back(t: Double)

    /** over the weather */
    fun front(t: Double)

    fun stats(): Map<String, Double>
}

data class SceneExtras(
    /** new year's fireworks, 0 none .. 1 the midnight show. night only */
    val fireworks: Double = 0.0,
    /** the fireworks' colours, when not new year's own */
    val fireworkColors: List<String>? = null,
    /** a holiday's sky, painted with the weather (HolidayScene.kt) */
    val layer: SceneLayer? = null,
    /** light theme surface: deeper cool-blue rain, snow, clouds, and stars */
    val light: Boolean = false,
)

/** a reference sidebar is 260 x 900; smaller ones get fewer particles */
private fun areaScale(w: Double, h: Double): Double =
    clamp(sqrt((w * h) / (260.0 * 900.0)), 0.4, 1.25)

private fun cloudSprite(canvas: SceneCanvas, rgb: SceneRgb, rng: () -> Double, stratus: Boolean): SceneSprite? =
    if (stratus) puffSprite(canvas, rgb, rng, 420, 120, 26, 0.45, 10.0)
    else puffSprite(canvas, rgb, rng, 360, 150, 22, 1.0, 8.0)

/** a long low fog bank */
private fun fogSprite(canvas: SceneCanvas, rgb: SceneRgb, rng: () -> Double): SceneSprite? =
    puffSprite(canvas, rgb, rng, 520, 110, 30, 0.3, 12.0)

/** a rain streak: transparent tail fading into a bright head at the bottom */
private fun streakSprite(canvas: SceneCanvas, rgb: SceneRgb): SceneSprite? =
    canvas.bake(4, 64) { g ->
        val grad = g.createLinearGradient(
            0.0, 0.0, 0.0, 64.0,
            listOf(
                ColorStop(0.0, rgb.alpha(0.0)),
                ColorStop(0.7, rgb.alpha(0.55)),
                ColorStop(1.0, rgb.alpha(1.0)),
            ),
        )
        g.fillRect(1.0, 0.0, 2.0, 64.0, grad)
    }

private val LEAF_COLORS: Map<Season, List<Pair<SceneColor, SceneColor>>> = mapOf(
    Season.AUTUMN to listOf(
        SceneColor.rgb(205, 128, 62) to SceneColor.rgba(120, 60, 20, 0.7),
        SceneColor.rgb(214, 164, 72) to SceneColor.rgba(130, 90, 30, 0.7),
        SceneColor.rgb(176, 84, 52) to SceneColor.rgba(100, 40, 20, 0.7),
    ),
    Season.SPRING to listOf(
        SceneColor.rgb(150, 186, 112) to SceneColor.rgba(70, 100, 50, 0.7),
        // a petal now and then
        SceneColor.rgb(232, 196, 206) to SceneColor.rgba(150, 110, 120, 0.6),
    ),
    Season.SUMMER to listOf(
        SceneColor.rgb(126, 164, 98) to SceneColor.rgba(60, 90, 45, 0.7),
        SceneColor.rgb(156, 178, 104) to SceneColor.rgba(80, 100, 50, 0.7),
    ),
    Season.WINTER to listOf(
        SceneColor.rgb(150, 128, 104) to SceneColor.rgba(90, 70, 50, 0.7),
    ),
)

private class Drop(
    var x: Double,
    var y: Double,
    var vx: Double,
    var vy: Double,
    var len: Double,
    var a: Double,
    var near: Boolean,
    var ph: Double,
)

private const val TRAIL = 72

/** a trail point every 1/60 s, whatever the display's refresh rate */
private const val TRAIL_STEP = 1.0 / 60.0
private val STREAM_RGB = SceneRgb(214, 226, 244)

private class Stream(
    var x: Double,
    var y: Double,
    /** heading, radians. eases toward the flow instead of snapping to it */
    var heading: Double,
    var age: Double,
    var life: Double,
    var speed: Double,
    /** radians left to turn in a curl, 0 when riding straight */
    var curlLeft: Double,
    var curlRate: Double,
    /** ring of the last TRAIL positions, x0,y0,x1,y1,... */
    val trail: FloatArray = FloatArray(TRAIL * 2),
    var head: Int = 0,
    var count: Int = 0,
    /** seconds since the last trail point, so trails don't depend on fps */
    var since: Double = 0.0,
)

private class Leaf(
    var x: Double,
    var y: Double,
    var vx: Double,
    var vy: Double,
    var size: Double,
    var spin: Double,
    var rot: Double,
    var flip: Double,
    var flipRate: Double,
    var sprite: Int,
)

private class Cloud(
    var x: Double,
    var y: Double,
    var scale: Double,
    var a: Double,
    var speed: Double,
    var sprite: Int,
)

private class Star(
    val x: Double,
    val y: Double,
    val r: Double,
    val a: Double,
    val rate: Double,
    val ph: Double,
)

private class ShootingStar(
    var x: Double,
    var y: Double,
    val vx: Double,
    val vy: Double,
    var age: Double,
)

private class Planet(
    val x: Double,
    val y: Double,
    val sprite: SceneSprite?,
)

private class Satellite(
    var x: Double,
    var y: Double,
    val vx: Double,
    val vy: Double,
    var age: Double,
    /** seconds between glints */
    val period: Double,
    val ph: Double,
    var glint: Double = 0.0,
)

private class Rocket(
    var x: Double,
    var y: Double,
    var vy: Double,
    val burstAt: Double,
    val rgb: SceneRgb,
)

private class Spark(
    var x: Double,
    var y: Double,
    var vx: Double,
    var vy: Double,
    var age: Double,
    val life: Double,
    val rgb: SceneRgb,
)

private class Burst(
    val x: Double,
    val y: Double,
    var age: Double,
    val rgb: SceneRgb,
)

/** the bright ones you can pick out without a telescope */
private val PLANETS: List<Pair<String, SceneRgb>> = listOf(
    "venus" to SceneRgb(255, 244, 214),
    "jupiter" to SceneRgb(246, 232, 204),
    "mars" to SceneRgb(255, 178, 140),
)

/** a rocket keeps this much of its speed each second */
private const val ROCKET_DRAG = 0.6
private val ROCKET_K = -ln(ROCKET_DRAG)

private val FIREWORK_RGB: List<SceneRgb> = listOf(
    SceneRgb(255, 214, 140),
    SceneRgb(255, 150, 176),
    SceneRgb(150, 222, 255),
    SceneRgb(196, 168, 255),
    SceneRgb(255, 240, 214),
    SceneRgb(170, 255, 196),
)

fun createWeatherScene(
    ctx: SceneCanvas,
    cond: SceneConditions,
    random: Random = Random.Default,
    extras: SceneExtras = SceneExtras(),
): WeatherSceneEngine = createWeatherScene(ctx, cond, { random.nextDouble() }, extras)

fun createWeatherScene(
    ctx: SceneCanvas,
    cond: SceneConditions,
    rng: () -> Double,
    extras: SceneExtras = SceneExtras(),
): WeatherSceneEngine {
    var w = 260.0
    var h = 900.0
    var dpr = 1.0
    /** where the sky starts showing, under the opaque header */
    var skyTop = 0.0

    fun rand(a: Double, b: Double): Double = a + rng() * (b - a)
    val side = windSide(cond.windFromDeg)
    val strength = windStrength(cond)
    val gustRatio = clamp(cond.gustMph / max(cond.windMph, 1.0), 1.0, 2.4)
    val night = !cond.isDay
    val storm = cond.thunder
    val light = extras.light

    // sprites, baked once per scene
    val cloudRgb = when {
        light && storm -> SceneRgb(52, 62, 84)
        light && night -> SceneRgb(72, 86, 118)
        light && cond.precip != PrecipKind.NONE -> SceneRgb(82, 98, 124)
        light -> SceneRgb(108, 130, 162)
        storm -> SceneRgb(96, 104, 124)
        night -> SceneRgb(118, 130, 158)
        cond.precip != PrecipKind.NONE -> SceneRgb(150, 160, 178)
        else -> SceneRgb(214, 222, 236)
    }
    val stratus = cond.sky == SkyKind.OVERCAST || cond.sky == SkyKind.FOG || cond.precip != PrecipKind.NONE
    val clouds: List<SceneSprite?> = List(3) { cloudSprite(ctx, cloudRgb, rng, stratus) }
    val cloudW = if (stratus) 420.0 else 360.0
    val cloudH = if (stratus) 120.0 else 150.0
    val fog: SceneSprite? = if (cond.sky == SkyKind.FOG) {
        val fogRgb = when {
            light -> SceneRgb(110, 126, 152)
            night -> SceneRgb(150, 160, 180)
            else -> SceneRgb(205, 210, 220)
        }
        fogSprite(ctx, fogRgb, rng)
    } else null
    val streakFar: SceneSprite? = if (cond.precip == PrecipKind.RAIN) {
        streakSprite(ctx, if (light) SceneRgb(52, 112, 188) else SceneRgb(150, 184, 224))
    } else null
    val streakNear: SceneSprite? = if (cond.precip == PrecipKind.RAIN) {
        streakSprite(ctx, if (light) SceneRgb(28, 88, 168) else SceneRgb(186, 212, 242))
    } else null
    val flake: SceneSprite? = if (cond.precip == PrecipKind.SNOW) {
        softDot(ctx, if (light) SceneRgb(68, 128, 198) else SceneRgb(238, 244, 252))
    } else null
    val starDot: SceneSprite? = if (night) {
        softDot(ctx, if (light) SceneRgb(74, 98, 156) else SceneRgb(226, 234, 255))
    } else null
    val leafPalette = LEAF_COLORS[cond.season] ?: emptyList()
    val leaves: List<SceneSprite?> = if (strength > 0.0) {
        leafPalette.map { (f, r) -> leafSprite(ctx, f, r) }
    } else emptyList()

    val cloudList = ArrayList<Cloud>()
    val fogBanks = ArrayList<Cloud>()
    val drops = ArrayList<Drop>()
    val streams = ArrayList<Stream>()
    val leafList = ArrayList<Leaf>()
    val stars = ArrayList<Star>()
    var shooting: ShootingStar? = null
    var nextShooting = rand(8.0, 20.0)
    // a clear night's two quiet wanderers: a planet that holds still and
    // doesn't twinkle (that's how you tell it from a star), and a satellite
    // gliding over, glinting as it tumbles
    var planet: Planet? = null
    var satellite: Satellite? = null
    var nextSatellite = rand(2.0, 6.0)
    var satelliteGlow = 0.0
    var flash = 0.0 // lightning, 0..1
    var flashX = 0.5
    var nextFlash = rand(4.0, 9.0)
    val flashSeq = ArrayDeque<Double>()
    var built = false
    var gustNow = 1.0
    /** summed sideways travel of the wind ribbons, for tests and diagnostics */
    var driftX = 0.0
    // light that never changes within a scene: built once per size, not per frame
    var lightGlow: SceneBrush? = null
    /** one sun ray's fade along +x, built with the glow: each ray rotates it into place */
    var rayBrush: SceneBrush? = null
    var ceiling: SceneBrush? = null
    var mist: SceneBrush? = null
    var sunX = 0.0
    var sunY = 0.0
    var sunRgb = SceneRgb(255, 208, 150)

    fun newStream(anywhere: Boolean): Stream = Stream(
        x = if (anywhere) rand(0.0, w) else if (side > 0.0) rand(-30.0, -5.0) else rand(w + 5.0, w + 30.0),
        y = rand(0.02, 0.98) * h,
        heading = if (side > 0.0) 0.0 else PI,
        age = if (anywhere) rand(0.0, 2.5) else 0.0,
        life = rand(3.2, 6.0),
        speed = rand(0.8, 1.2),
        curlLeft = 0.0,
        curlRate = 0.0,
    )

    fun newLeaf(anywhere: Boolean): Leaf = Leaf(
        x = if (anywhere) rand(0.0, w) else if (side > 0.0) -16.0 else w + 16.0,
        y = rand(0.05, 0.95) * h,
        vx = 0.0,
        vy = 0.0,
        size = rand(10.0, 15.0),
        spin = rand(-1.4, 1.4),
        rot = rand(0.0, PI * 2.0),
        flip = rand(0.0, PI * 2.0),
        flipRate = rand(2.2, 5.0),
        sprite = (rng() * leaves.size).toInt().coerceIn(0, max(0, leaves.size - 1)),
    )

    /* ---------------- build ---------------- */

    fun build() {
        val k = areaScale(w, h)
        val cover = cond.cloudCover

        // clouds: count and weight follow the real cover. two depths: far ones
        // smaller, dimmer and slower, so the sky has room in it
        val nClouds = if (cover < 0.08) 0 else (lerp(1.0, 8.0, cover) * sqrt(k)).roundToInt()
        cloudList.clear()
        for (i in 0 until nClouds) {
            val far = i % 2 == 1
            cloudList.add(
                Cloud(
                    x = rand(-0.4, 1.1) * w,
                    y = rand(-0.06, if (far) 0.32 else 0.55) * h,
                    scale = if (far) rand(0.45, 0.7) else rand(0.75, 1.15),
                    a = (if (far) rand(0.08, 0.12) else rand(0.12, 0.19)) *
                        lerp(0.75, 1.15, cover) *
                        (if (light) 1.85 else 1.0),
                    speed = (if (far) 0.55 else 1.0) * (3.0 + cond.windMph * 0.55),
                    sprite = i % 3,
                ),
            )
        }

        fogBanks.clear()
        if (fog != null) {
            for (i in 0 until 6) {
                fogBanks.add(
                    Cloud(
                        x = rand(-0.6, 0.6) * w,
                        y = lerp(0.08, 0.98, i / 5.0 + rand(-0.04, 0.04)) * h,
                        scale = rand(0.8, 1.3),
                        a = rand(0.14, 0.22),
                        speed = rand(3.0, 7.0) * (if (i % 2 != 0) 1.0 else 0.6),
                        sprite = 0,
                    ),
                )
            }
        }

        drops.clear()
        if (cond.precip == PrecipKind.RAIN) {
            val n = (lerp(24.0, 120.0, cond.intensity) * k).roundToInt()
            val lean = side * min(cond.windMph * 6.0, 240.0)
            for (i in 0 until n) {
                val near = rng() < 0.4
                val fall = (if (near) rand(600.0, 780.0) else rand(420.0, 540.0)) * (0.85 + 0.3 * cond.intensity)
                drops.add(
                    Drop(
                        x = rand(-60.0, w + 60.0),
                        y = rand(-h * 0.1, h),
                        vx = lean * (if (near) 1.0 else 0.8) * rand(0.9, 1.1),
                        vy = fall,
                        len = if (near) rand(20.0, 34.0) + cond.intensity * 16.0 else rand(10.0, 18.0) + cond.intensity * 8.0,
                        a = if (near) rand(0.16, 0.28) else rand(0.08, 0.16),
                        near = near,
                        ph = 0.0,
                    ),
                )
            }
        } else if (cond.precip == PrecipKind.SNOW) {
            val n = (lerp(26.0, 104.0, cond.intensity) * k).roundToInt()
            val drift = side * min(cond.windMph * 1.8, 80.0)
            for (i in 0 until n) {
                val near = rng() < 0.32
                drops.add(
                    Drop(
                        x = rand(0.0, w),
                        y = rand(0.0, h),
                        vx = drift * (if (near) 1.0 else 0.6) + rand(-6.0, 6.0),
                        vy = if (near) rand(26.0, 50.0) else rand(12.0, 26.0),
                        len = if (near) rand(1.8, 3.4) else rand(0.7, 1.4), // radius
                        a = if (near) rand(0.3, 0.55) else rand(0.16, 0.32),
                        near = near,
                        ph = rand(0.0, PI * 2.0),
                    ),
                )
            }
        }

        // wind: a handful of long ribbons in a breeze, more when it really
        // blows. dry weather only: under rain or snow the slant and the drift
        // already say which way and how hard, and ribbons across streaks clash
        streams.clear()
        if (strength > 0.0 && cond.precip == PrecipKind.NONE) {
            val n = (lerp(6.0, 18.0, strength) * k).roundToInt()
            for (i in 0 until n) streams.add(newStream(true))
        }

        leafList.clear()
        if (strength > 0.38 && leaves.isNotEmpty() && cond.precip == PrecipKind.NONE) {
            val n = (lerp(1.0, 5.0, smoothstep(0.38, 1.0, strength)) * sqrt(k)).roundToInt()
            for (i in 0 until n) leafList.add(newLeaf(true))
        }

        stars.clear()
        planet = null
        if (night && cond.cloudCover < 0.6) {
            val (_, rgb) = PLANETS[(rng() * PLANETS.size).toInt().coerceIn(0, PLANETS.size - 1)]
            planet = Planet(rand(0.18, 0.82) * w, rand(0.07, 0.3) * h, softDot(ctx, rgb))
        }
        if (night) {
            val clearness = 1.0 - smoothstep(0.2, 0.95, cond.cloudCover)
            val n = (72.0 * k * clearness).roundToInt()
            for (i in 0 until n) {
                val bright = rng() < 0.16
                stars.add(
                    Star(
                        x = rand(0.0, w),
                        y = rng().pow(1.5) * h * 0.82, // thicker toward the top
                        r = if (bright) rand(1.8, 2.8) else rand(0.7, 1.4),
                        a = if (bright) rand(0.6, 0.95) else rand(0.3, 0.6),
                        rate = rand(0.4, 1.4),
                        ph = rand(0.0, PI * 2.0),
                    ),
                )
            }
        }
    }

    /* ---------------- the wind field ---------------- */

    /** flow angle at a point: along the wind, with long slow swells that
     * flatten out the harder it blows */
    fun flowAngle(x: Double, y: Double, t: Double): Double {
        val base = if (side > 0.0) 0.0 else PI
        val wander = lerp(0.62, 0.3, strength)
        val n = 0.55 * sin(y * 0.0062 + x * 0.0105 - t * 0.42) +
            0.3 * sin(x * 0.0043 - y * 0.0089 + t * 0.23 + 2.1) +
            0.15 * sin((x + y) * 0.017 + t * 0.61)
        return base + n * wander
    }

    /** shortest signed turn from a to b */
    fun turn(a: Double, b: Double): Double {
        var d = (b - a) % (PI * 2.0)
        if (d > PI) d -= PI * 2.0
        if (d < -PI) d += PI * 2.0
        return d
    }

    /* ---------------- fireworks (new year's) ---------------- */

    val fireworks = if (night) clamp(extras.fireworks, 0.0, 1.0) else 0.0
    val layer = extras.layer
    val rockets = ArrayList<Rocket>()
    val sparks = ArrayList<Spark>()
    val bursts = ArrayList<Burst>()
    val palette: List<SceneRgb> = extras.fireworkColors?.takeIf { it.isNotEmpty() }?.map { SceneRgb.parse(it) }
        ?: FIREWORK_RGB
    var nextRocket = if (fireworks > 0.0) rand(0.4, 1.6) else Double.POSITIVE_INFINITY

    fun burst(x: Double, y: Double, rgb: SceneRgb) {
        val n = rand(56.0, 80.0).roundToInt()
        val maxSpeed = rand(120.0, 170.0)
        // now and then a second colour through the bloom
        val second = if (rng() < 0.4) palette[(rng() * palette.size).toInt().coerceIn(0, palette.size - 1)] else rgb
        var i = 0
        while (i < n && sparks.size < 520) {
            val a = rng() * PI * 2.0
            // a range of speeds fills the bloom like a real peony; one speed
            // for all draws a thin mechanical ring
            val v = maxSpeed * (0.35 + 0.65 * sqrt(rng()))
            sparks.add(
                Spark(
                    x = x,
                    y = y,
                    vx = cos(a) * v,
                    vy = sin(a) * v,
                    age = 0.0,
                    life = rand(1.4, 2.4),
                    rgb = if (rng() < 0.3) second else rgb,
                ),
            )
            i++
        }
        bursts.add(Burst(x, y, 0.0, rgb))
    }

    fun updateFireworks(dt: Double) {
        if (fireworks <= 0.0) return
        nextRocket -= dt
        if (nextRocket <= 0.0) {
            // the midnight show fires every second or two; the rest of the night
            // a firework now and then, far off
            nextRocket = lerp(rand(4.0, 9.0), rand(0.7, 1.8), fireworks)
            // burst where it can be seen: under the header, never behind it
            val burstAt = skyTop + rand(0.08, 0.45) * (h - skyTop)
            // it slows by ROCKET_DRAG a second, so it can only ever climb v0/k.
            // launch fast enough to get there with speed to spare, however tall
            // the sidebar: a fixed speed stalled short and hung in the air
            val climb = h + 10.0 - burstAt
            rockets.add(
                Rocket(
                    x = rand(0.18, 0.82) * w,
                    y = h + 10.0,
                    vy = -climb * ROCKET_K * rand(1.35, 1.6),
                    burstAt = burstAt,
                    rgb = palette[(rng() * palette.size).toInt().coerceIn(0, palette.size - 1)],
                ),
            )
        }
        for (i in rockets.size - 1 downTo 0) {
            val r = rockets[i]
            r.y += r.vy * dt
            r.vy *= ROCKET_DRAG.pow(dt) // slows as it climbs
            // and if it ever runs out of climb, it bursts at the top of its arc
            if (r.y <= r.burstAt || r.vy > -40.0) {
                rockets.removeAt(i)
                burst(r.x, r.y, r.rgb)
            }
        }
        // gravity pulls, the air holds them back
        val drag = 0.35.pow(dt)
        for (i in sparks.size - 1 downTo 0) {
            val p = sparks[i]
            p.age += dt
            if (p.age >= p.life) {
                sparks.removeAt(i)
                continue
            }
            p.vx *= drag
            p.vy = p.vy * drag + 34.0 * dt
            p.x += p.vx * dt
            p.y += p.vy * dt
        }
        for (i in bursts.size - 1 downTo 0) {
            bursts[i].age += dt
            if (bursts[i].age > 0.5) bursts.removeAt(i)
        }
    }

    /* ---------------- update ---------------- */

    fun update(dt: Double, t: Double) {
        val gust = gustEnvelope(t)
        val gustSpeed = 1.0 + (gustRatio - 1.0) * gust
        gustNow = gustSpeed

        for (i in 0 until cloudList.size) {
            val c = cloudList[i]
            c.x += side * c.speed * gustSpeed * dt
            val span = cloudW * c.scale
            if (side > 0.0 && c.x > w + span * 0.2) c.x = -span
            if (side < 0.0 && c.x < -span) c.x = w + span * 0.2
        }
        for (i in 0 until fogBanks.size) {
            val f = fogBanks[i]
            f.x += side * f.speed * dt
            val span = 520.0 * f.scale
            if (f.x > w + 40.0) f.x = -span + 40.0
            if (f.x < -span - 40.0) f.x = w - 40.0
        }

        if (cond.precip == PrecipKind.RAIN) {
            for (i in 0 until drops.size) {
                val d = drops[i]
                d.x += d.vx * gustSpeed * dt
                d.y += d.vy * dt
                if (d.y - d.len > h) {
                    d.y = rand(-60.0, -10.0)
                    d.x = rand(-60.0, w + 60.0) - d.vx * 0.4
                }
            }
        } else if (cond.precip == PrecipKind.SNOW) {
            for (i in 0 until drops.size) {
                val d = drops[i]
                val sway = sin(t * (if (d.near) 0.9 else 0.6) + d.ph) * (if (d.near) 12.0 else 6.0)
                d.x += (d.vx * gustSpeed + sway) * dt
                d.y += d.vy * dt
                if (d.y > h + 6.0) {
                    d.y = -6.0
                    d.x = rand(-20.0, w + 20.0)
                }
                if (d.x > w + 10.0) d.x = -10.0
                if (d.x < -10.0) d.x = w + 10.0
            }
        }

        // the sidebar is narrow: slow ribbons read as air, fast ones as noise.
        // length, not speed, is what says how hard it blows
        val base = (28.0 + cond.windMph * 3.1) * gustSpeed
        for (i in 0 until streams.size) {
            val s = streams[i]
            s.age += dt
            if (s.curlLeft > 0.0) {
                // a gust curls a ribbon into one loop, the classic wind stroke
                val step = abs(s.curlRate) * dt
                s.heading += sign(s.curlRate) * min(step, s.curlLeft)
                s.curlLeft = max(0.0, s.curlLeft - step)
            } else {
                s.heading += turn(s.heading, flowAngle(s.x, s.y, t)) * min(1.0, dt * 2.4)
                if (gust > 0.55 &&
                    s.age > 0.8 &&
                    s.age < s.life - 2.0 &&
                    rng() < dt * 0.05 * (0.5 + strength)
                ) {
                    s.curlLeft = PI * 2.0
                    // curl up and over, against the direction of travel
                    s.curlRate = (if (side > 0.0) -1.0 else 1.0) * rand(2.6, 3.4)
                }
            }
            val v = base * s.speed
            val dx = cos(s.heading) * v * dt
            driftX += dx
            s.x += dx
            s.y += sin(s.heading) * v * dt
            s.since += dt
            if (s.since >= TRAIL_STEP || s.count == 0) {
                s.since = min(s.since - TRAIL_STEP, TRAIL_STEP)
                s.trail[s.head * 2] = s.x.toFloat()
                s.trail[s.head * 2 + 1] = s.y.toFloat()
                s.head = (s.head + 1) % TRAIL
                s.count = min(TRAIL, s.count + 1)
            }
            val gone = if (side > 0.0) s.x > w + 60.0 else s.x < -60.0
            if (s.age > s.life || gone || s.y < -60.0 || s.y > h + 60.0) {
                streams[i] = newStream(false)
            }
        }

        for (i in 0 until leafList.size) {
            val l = leafList[i]
            val ang = flowAngle(l.x, l.y, t)
            val v = base * 0.8
            // leaves lag the air and bob, they don't ride it like a rail
            l.vx += (cos(ang) * v - l.vx) * min(1.0, dt * 1.6)
            l.vy += (sin(ang) * v * 0.6 + sin(t * 1.7 + l.flip) * 18.0 - l.vy) * min(1.0, dt * 1.2)
            l.x += l.vx * dt
            l.y += l.vy * dt
            l.rot += l.spin * gustSpeed * dt
            l.flip += l.flipRate * gustSpeed * dt
            val gone = if (side > 0.0) l.x > w + 20.0 else l.x < -20.0
            if (gone || l.y > h + 20.0 || l.y < -20.0) {
                leafList[i] = newLeaf(false)
            }
        }

        if (night && stars.isNotEmpty() && cond.cloudCover < 0.5) {
            nextShooting -= dt
            if (shooting == null && nextShooting <= 0.0) {
                val dir = if (rng() < 0.5) -1.0 else 1.0
                shooting = ShootingStar(
                    x = rand(0.2, 0.8) * w,
                    y = rand(0.02, 0.3) * h,
                    vx = dir * rand(260.0, 340.0),
                    vy = rand(110.0, 160.0),
                    age = 0.0,
                )
                nextShooting = rand(22.0, 55.0)
            }
            shooting?.let { sh ->
                sh.age += dt
                sh.x += sh.vx * dt
                sh.y += sh.vy * dt
                if (sh.age > 0.95) shooting = null
            }

            nextSatellite -= dt
            if (satellite == null && nextSatellite <= 0.0) {
                val dir = if (rng() < 0.5) -1.0 else 1.0
                val speed = (w + 40.0) / rand(22.0, 34.0) // a slow, steady crossing
                satellite = Satellite(
                    x = if (dir > 0.0) -10.0 else w + 10.0,
                    y = rand(0.05, 0.55) * h,
                    vx = dir * speed,
                    vy = speed * rand(-0.14, 0.14),
                    age = 0.0,
                    period = rand(1.6, 3.0),
                    ph = rand(0.0, 3.0),
                )
            }
            satelliteGlow = 0.0
            satellite?.let { sat ->
                sat.age += dt
                sat.x += sat.vx * dt
                sat.y += sat.vy * dt
                if (sat.x < -20.0 || sat.x > w + 20.0 || sat.y < -20.0 || sat.y > h + 20.0) {
                    satellite = null
                    nextSatellite = rand(18.0, 40.0)
                } else {
                    // a glint every period: a quick swell and back, like sunlight
                    // catching a tumbling panel
                    val p = (sat.age + sat.ph) % sat.period
                    val near = min(p, sat.period - p)
                    val glint = exp(-(near / 0.1).pow(2.0))
                    val edge = min(sat.x + 10.0, w + 10.0 - sat.x) / 30.0
                    satelliteGlow = (0.4 + 0.6 * glint) * clamp(edge, 0.0, 1.0) * smoothstep(0.0, 1.2, sat.age)
                    sat.glint = glint
                }
            }
        }

        updateFireworks(dt)

        if (storm) {
            nextFlash -= dt
            if (nextFlash <= 0.0 && flashSeq.isEmpty()) {
                // a flicker, a dip, then the main flash. soft, never a strobe
                flashSeq.addLast(0.55)
                flashSeq.addLast(0.12)
                flashSeq.addLast(1.0)
                flashX = rand(0.15, 0.85)
                nextFlash = rand(7.0, 18.0)
            }
            if (flashSeq.isNotEmpty() && flash < 0.04) {
                flash = flashSeq.removeFirst()
            }
            flash *= exp(-dt * (if (flashSeq.isNotEmpty()) 14.0 else 4.5))
        }
    }

    /* ---------------- draw ---------------- */

    fun drawSprite(s: SceneSprite?, x: Double, y: Double, sw: Double, sh: Double) {
        if (s != null) ctx.drawSprite(s, x, y, sw, sh)
    }

    /** the light that holds still: sun or moon glow, a heavy sky's ceiling,
     * the mist under a downpour. built once per size */
    fun buildLight() {
        val cover = cond.cloudCover
        if (!night) {
            // the sun's light: warm glow at the top, sliding with the day.
            // gold at noon, rose near sunrise and sunset, muted under cloud
            val warm = cond.twilight
            sunX = lerp(0.12, 0.88, cond.dayPhase ?: 0.5) * w
            sunY = -0.04 * h
            sunRgb = SceneRgb(
                255,
                lerp(208.0, 150.0, warm).roundToInt(),
                lerp(150.0, 122.0, warm).roundToInt(),
            )
            // the rays' fade, full strength: a ray's pulse is its globalAlpha, so
            // no gradient is made per ray per frame (the shield collects every one)
            rayBrush = ctx.createLinearGradient(
                0.0, 0.0, h * 0.75, 0.0,
                listOf(ColorStop(0.0, sunRgb.alpha(1.0)), ColorStop(1.0, sunRgb.alpha(0.0))),
            )
            val glow = lerp(0.16, 0.035, smoothstep(0.1, 0.95, cover)) * (1.0 + warm * 0.5)
            val r = max(w, h * 0.45) * 1.2
            lightGlow = ctx.createRadialGradient(
                sunX, sunY, 0.0, sunX, sunY, r,
                listOf(
                    ColorStop(0.0, sunRgb.alpha(glow)),
                    ColorStop(0.45, sunRgb.alpha(glow * 0.35)),
                    ColorStop(1.0, sunRgb.alpha(0.0)),
                ),
            )
        } else {
            // moonlight, a cool soft glow up top
            val mx = 0.24 * w
            val my = 0.06 * h
            val a = lerp(0.085, 0.03, cover)
            val moonRgb = SceneRgb(176, 196, 240)
            lightGlow = ctx.createRadialGradient(
                mx, my, 0.0, mx, my, w * 0.95,
                listOf(
                    ColorStop(0.0, moonRgb.alpha(a)),
                    ColorStop(1.0, moonRgb.alpha(0.0)),
                ),
            )
        }
        // a heavy sky presses down from the top
        ceiling = if (cover > 0.55) {
            val a = (cover - 0.55) * (if (storm) 0.5 else 0.3)
            val rgb = when {
                storm -> SceneRgb(28, 32, 44)
                night -> SceneRgb(34, 40, 56)
                else -> SceneRgb(70, 80, 98)
            }
            ctx.createLinearGradient(
                0.0, 0.0, 0.0, h * 0.6,
                listOf(
                    ColorStop(0.0, rgb.alpha(a)),
                    ColorStop(1.0, rgb.alpha(0.0)),
                ),
            )
        } else null
        // heavy rain mists up near the bottom
        mist = if (cond.precip == PrecipKind.RAIN && cond.intensity > 0.5) {
            val a = (cond.intensity - 0.5) * 0.12
            val mistRgb = SceneRgb(170, 190, 215)
            ctx.createLinearGradient(
                0.0, h * 0.6, 0.0, h,
                listOf(
                    ColorStop(0.0, mistRgb.alpha(0.0)),
                    ColorStop(1.0, mistRgb.alpha(a)),
                ),
            )
        } else null
    }

    fun drawSky(t: Double) {
        val cover = cond.cloudCover
        if (!night) {
            // the sun's light: warm glow at the top, sliding with the day.
            // gold at noon, rose near sunrise and sunset, muted under cloud
            val warm = cond.twilight
            lightGlow?.let { ctx.fillRect(0.0, 0.0, w, h, it) }

            // rays, only when the sun actually gets through
            val rays = 1.0 - smoothstep(0.25, 0.6, cover)
            val rayFade = rayBrush
            if (rays > 0.01 && rayFade != null) {
                ctx.save()
                ctx.translate(sunX, sunY)
                ctx.blendMode = SceneBlendMode.LIGHTER
                val len = h * 0.75
                for (i in 0 until 7) {
                    val ang = PI / 2.0 + (i - 3) * 0.2 + sin(t * 0.05 + i * 1.7) * 0.06
                    val spread = 0.035 + (i % 3) * 0.012
                    val pulse = 0.6 + 0.4 * sin(t * 0.21 + i * 2.3)
                    // the same ray as the ts draws: its fade turned to the ray's angle
                    ctx.save()
                    ctx.rotate(ang)
                    ctx.globalAlpha = 0.022 * rays * pulse * (1.0 + warm * 0.4)
                    ctx.beginPath()
                    ctx.moveTo(0.0, 0.0)
                    ctx.lineTo(cos(-spread) * len, sin(-spread) * len)
                    ctx.lineTo(cos(spread) * len, sin(spread) * len)
                    ctx.closePath()
                    ctx.fill(rayFade)
                    ctx.restore()
                }
                ctx.restore()
                ctx.globalAlpha = 1.0
            }
        } else {
            lightGlow?.let { ctx.fillRect(0.0, 0.0, w, h, it) }

            if (starDot != null && stars.isNotEmpty()) {
                ctx.save()
                ctx.blendMode = SceneBlendMode.LIGHTER
                for (i in 0 until stars.size) {
                    val s = stars[i]
                    val tw = 0.62 + 0.38 * sin(t * s.rate + s.ph)
                    ctx.globalAlpha = s.a * tw
                    val d = s.r * 2.4
                    drawSprite(starDot, s.x - d / 2.0, s.y - d / 2.0, d, d)
                }
                planet?.let { pl ->
                    if (pl.sprite != null) {
                        // steady: a planet's light doesn't twinkle, only breathes a touch
                        val clear = 1.0 - smoothstep(0.2, 0.6, cond.cloudCover)
                        val breath = 0.95 + 0.05 * sin(t * 0.3)
                        ctx.globalAlpha = 0.34 * clear * breath
                        drawSprite(pl.sprite, pl.x - 12.0, pl.y - 12.0, 24.0, 24.0)
                        ctx.globalAlpha = clear * breath
                        drawSprite(pl.sprite, pl.x - 3.2, pl.y - 3.2, 6.4, 6.4)
                    }
                }
                satellite?.let { sat ->
                    if (satelliteGlow > 0.01) {
                        val g = sat.glint
                        // between glints a faint steady point; at a glint it flares
                        // brighter than any star, with a brief halo
                        if (g > 0.05) {
                            val halo = 6.0 + 12.0 * g
                            ctx.globalAlpha = satelliteGlow * 0.45 * g
                            drawSprite(starDot, sat.x - halo / 2.0, sat.y - halo / 2.0, halo, halo)
                        }
                        val d = 2.2 + 3.4 * g
                        ctx.globalAlpha = min(1.0, satelliteGlow * (1.0 + 0.4 * g))
                        drawSprite(starDot, sat.x - d / 2.0, sat.y - d / 2.0, d, d)
                    }
                }
                shooting?.let { sh ->
                    val life = sh.age / 0.95
                    val a = sin(PI * life) * 0.55
                    val m = hypot(sh.vx, sh.vy)
                    val tx = sh.x - (sh.vx / m) * 80.0
                    val ty = sh.y - (sh.vy / m) * 80.0
                    val shRgb = SceneRgb(236, 242, 255)
                    val lg = ctx.createLinearGradient(
                        sh.x, sh.y, tx, ty,
                        listOf(
                            ColorStop(0.0, shRgb.alpha(a)),
                            ColorStop(1.0, shRgb.alpha(0.0)),
                        ),
                    )
                    ctx.globalAlpha = 1.0
                    ctx.lineWidth = 1.1
                    ctx.lineCap = SceneCap.ROUND
                    ctx.beginPath()
                    ctx.moveTo(sh.x, sh.y)
                    ctx.lineTo(tx, ty)
                    ctx.stroke(lg)
                }
                ctx.restore()
                ctx.globalAlpha = 1.0
            }
        }

        ceiling?.let { ctx.fillRect(0.0, 0.0, w, h, it) }
    }

    fun drawClouds() {
        for (i in 0 until cloudList.size) {
            val c = cloudList[i]
            val s = clouds[c.sprite] ?: continue
            ctx.globalAlpha = c.a
            drawSprite(s, c.x, c.y, cloudW * c.scale, cloudH * c.scale)
        }
        ctx.globalAlpha = 1.0
    }

    fun drawFog(t: Double) {
        if (fog == null) return
        val wash = if (night) SceneColor.rgba(150, 160, 180, 0.045) else SceneColor.rgba(205, 210, 220, 0.055)
        ctx.fillRect(0.0, 0.0, w, h, wash)
        for (i in 0 until fogBanks.size) {
            val f = fogBanks[i]
            ctx.globalAlpha = f.a * (0.75 + 0.25 * sin(t * 0.13 + f.y))
            drawSprite(fog, f.x, f.y - 55.0 * f.scale, 520.0 * f.scale, 110.0 * f.scale)
        }
        ctx.globalAlpha = 1.0
    }

    fun drawRain() {
        if (cond.precip != PrecipKind.RAIN) return
        for (i in 0 until drops.size) {
            val d = drops[i]
            val sprite = (if (d.near) streakNear else streakFar) ?: continue
            val vx = d.vx * gustNow
            val m = hypot(vx, d.vy).let { if (it == 0.0) 1.0 else it }
            val ux = vx / m
            val uy = d.vy / m
            val lw = if (d.near) 1.3 else 0.9
            ctx.globalAlpha = d.a
            // the sprite's +y runs tail to head; turn it to the drop's heading
            ctx.setTransform(uy, -ux, ux, uy, d.x, d.y)
            ctx.drawSprite(sprite, -lw, -d.len, lw * 2.0, d.len)
        }
        ctx.resetTransform()
        ctx.globalAlpha = 1.0
        mist?.let { ctx.fillRect(0.0, h * 0.6, w, h * 0.4, it) }
    }

    fun drawSnow() {
        if (cond.precip != PrecipKind.SNOW || flake == null) return
        for (i in 0 until drops.size) {
            val d = drops[i]
            ctx.globalAlpha = d.a
            val dd = d.len * 2.6
            drawSprite(flake, d.x - dd / 2.0, d.y - dd / 2.0, dd, dd)
        }
        ctx.globalAlpha = 1.0
    }

    fun drawWind(t: Double) {
        if (streams.isEmpty() && leafList.isEmpty()) return
        val gust = gustEnvelope(t)
        val base = lerp(0.13, 0.27, strength) * (0.75 + 0.45 * gust)
        val maxW = lerp(1.1, 1.7, strength)
        ctx.lineCap = SceneCap.ROUND
        ctx.lineJoin = SceneJoin.ROUND
        // each ribbon is a brushstroke: hairline at the tail, fullest just
        // behind the head, drawing back to a point at the tip. drawn in chunks
        // old to new; the life fade keeps it from popping in or out
        val chunks = 10
        val per = ceil(TRAIL.toDouble() / chunks).toInt()
        for (si in 0 until streams.size) {
            val s = streams[si]
            if (s.count < 3) continue
            val life = smoothstep(0.0, 0.8, s.age) * (1.0 - smoothstep(s.life - 1.1, s.life, s.age))
            if (life <= 0.01) continue
            val start = (s.head - s.count + TRAIL) % TRAIL
            for (c in 0 until chunks) {
                val from = c * per
                val to = min(s.count - 1, from + per)
                if (to <= from) continue
                val k = (c + 1).toDouble() / chunks
                val body = sin(PI * k.pow(0.62) * 0.94)
                val color = STREAM_RGB.alpha(base * life * k.pow(1.15))
                ctx.lineWidth = 0.2 + maxW * body
                ctx.beginPath()
                for (i in from..to) {
                    val idx = ((start + i) % TRAIL) * 2
                    val px = s.trail[idx].toDouble()
                    val py = s.trail[idx + 1].toDouble()
                    if (i == from) ctx.moveTo(px, py) else ctx.lineTo(px, py)
                }
                // the head rides the live position, smooth between samples
                if (to == s.count - 1) ctx.lineTo(s.x, s.y)
                ctx.stroke(color)
            }
        }

        for (i in 0 until leafList.size) {
            val l = leafList[i]
            val s = leaves.getOrNull(l.sprite) ?: continue
            val face = cos(l.flip)
            // edge-on it thins to a sliver and darkens, face-on it catches light
            ctx.globalAlpha = 0.42 + 0.3 * abs(face)
            val c = cos(l.rot)
            val sn = sin(l.rot)
            val sy = max(0.08, abs(face))
            ctx.setTransform(c, sn, -sn * sy, c * sy, l.x, l.y)
            val lw = l.size * 1.75
            ctx.drawSprite(s, -lw / 2.0, -l.size / 2.0, lw, l.size)
        }
        ctx.resetTransform()
        ctx.globalAlpha = 1.0
    }

    fun drawLightning() {
        if (!storm || flash < 0.01) return
        ctx.save()
        ctx.blendMode = SceneBlendMode.LIGHTER
        val x = flashX * w
        val g = ctx.createRadialGradient(
            x, h * 0.05, 0.0, x, h * 0.05, h * 0.9,
            listOf(
                ColorStop(0.0, SceneColor.rgba(196, 210, 255, 0.2 * flash)),
                ColorStop(0.5, SceneColor.rgba(170, 186, 240, 0.07 * flash)),
                ColorStop(1.0, SceneColor.rgba(170, 186, 240, 0.0)),
            ),
        )
        ctx.fillRect(0.0, 0.0, w, h, g)
        ctx.restore()
    }

    fun drawFireworks() {
        if (fireworks <= 0.0 || (rockets.isEmpty() && sparks.isEmpty() && bursts.isEmpty())) return
        ctx.save()
        ctx.blendMode = SceneBlendMode.LIGHTER
        ctx.lineCap = SceneCap.ROUND
        // the bloom's flash: a soft glow that's gone in half a second
        for (i in 0 until bursts.size) {
            val b = bursts[i]
            val a = 0.16 * (1.0 - b.age / 0.5)
            val g = ctx.createRadialGradient(
                b.x, b.y, 0.0, b.x, b.y, 70.0,
                listOf(
                    ColorStop(0.0, b.rgb.alpha(a)),
                    ColorStop(1.0, b.rgb.alpha(0.0)),
                ),
            )
            ctx.fillRect(b.x - 70.0, b.y - 70.0, 140.0, 140.0, g)
        }
        // rockets: a glowing head with a short fading tail, wobbling as it climbs
        for (i in 0 until rockets.size) {
            val r = rockets[i]
            val tail = ctx.createLinearGradient(
                r.x, r.y, r.x, r.y + 26.0,
                listOf(
                    ColorStop(0.0, r.rgb.alpha(0.55)),
                    ColorStop(1.0, r.rgb.alpha(0.0)),
                ),
            )
            ctx.lineWidth = 1.2
            ctx.beginPath()
            ctx.moveTo(r.x, r.y)
            ctx.lineTo(r.x + sin(r.y * 0.05) * 1.5, r.y + 26.0)
            ctx.stroke(tail)
            ctx.beginPath()
            ctx.arc(r.x, r.y, 1.3, 0.0, PI * 2.0)
            ctx.fill(r.rgb.alpha(0.9))
        }
        // sparks: a streak along the motion, brightest young, crackling as they die
        for (i in 0 until sparks.size) {
            val p = sparks[i]
            val k = 1.0 - p.age / p.life
            var a = k.pow(1.2) * 0.95
            if (k < 0.3) a *= 0.45 + 0.55 * abs(sin(p.age * 38.0 + p.x))
            // born together at one point, they'd add up to a white blot: ease in
            a *= smoothstep(0.0, 0.12, p.age)
            val len = 0.07
            ctx.lineWidth = 1.1 + 0.9 * k
            ctx.beginPath()
            ctx.moveTo(p.x - p.vx * len, p.y - p.vy * len)
            ctx.lineTo(p.x, p.y)
            ctx.stroke(p.rgb.alpha(a))
        }
        ctx.restore()
    }

    /* ---------------- api ---------------- */

    return object : WeatherSceneEngine {
        override fun resize(wNew: Double, hNew: Double, dprNew: Double, top: Double) {
            val rebuild = !built || abs(wNew - w) > 2.0 || abs(hNew - h) > 2.0
            w = max(1.0, wNew)
            h = max(1.0, hNew)
            dpr = dprNew
            skyTop = clamp(top, 0.0, h * 0.8)
            ctx.resetTransform()
            if (rebuild) {
                build()
                built = true
            }
            buildLight()
            layer?.resize(w, h, top, dpr)
        }

        override fun frame(dt: Double, t: Double) {
            update(dt, t)
            layer?.update(dt, t)
            ctx.resetTransform()
            ctx.clearRect(0.0, 0.0, w, h)
            drawSky(t)
            layer?.back(t)
            drawClouds()
            drawFog(t)
            drawRain()
            drawSnow()
            drawWind(t)
            layer?.front(t)
            drawFireworks()
            drawLightning()
        }

        override fun stats(): Map<String, Double> {
            val out = LinkedHashMap<String, Double>()
            out["clouds"] = cloudList.size.toDouble()
            out["fog"] = fogBanks.size.toDouble()
            out["drops"] = drops.size.toDouble()
            out["streams"] = streams.size.toDouble()
            out["leaves"] = leafList.size.toDouble()
            out["stars"] = stars.size.toDouble()
            out["planet"] = if (planet != null) 1.0 else 0.0
            out["sparks"] = sparks.size.toDouble()
            out["rockets"] = rockets.size.toDouble()
            out["satellite"] = satelliteGlow
            out["flash"] = flash
            out["driftX"] = driftX
            layer?.stats()?.let { out.putAll(it) }
            return out
        }
    }
}

/* ------------------------------------------------------------------ */
/* presets: every sky, for previews and tests                          */
/* ------------------------------------------------------------------ */

data class ScenePreset(
    val label: String,
    /** what the weather line says it is */
    val condition: String,
    /** a WMO code for the line's glyph */
    val code: Int,
    /** the line shows the wind glyph */
    val windy: Boolean = false,
    val build: (SceneConditions) -> SceneConditions,
)

private val PRESET_BASE = SceneConditions(
    sky = SkyKind.CLEAR,
    precip = PrecipKind.NONE,
    intensity = 0.0,
    thunder = false,
    isDay = true,
    cloudCover = 0.04,
    windMph = 4.0,
    gustMph = 6.0,
    windFromDeg = 250.0,
    dayPhase = 0.5,
    twilight = 0.0,
    season = Season.AUTUMN,
)

val SCENE_PRESETS: Map<String, ScenePreset> = linkedMapOf(
    "clear-noon" to ScenePreset("Clear noon", "Clear sky", 0) { it },
    "golden-hour" to ScenePreset("Golden hour", "Clear sky", 0) {
        it.copy(cloudCover = 0.1, windMph = 6.0, gustMph = 9.0, dayPhase = 0.97, twilight = 0.9)
    },
    "clear-night" to ScenePreset("Clear night", "Clear sky", 0) {
        it.copy(isDay = false, windMph = 3.0, gustMph = 5.0)
    },
    "partly-cloudy" to ScenePreset("Partly cloudy", "Partly cloudy", 2) {
        it.copy(sky = SkyKind.PARTLY, cloudCover = 0.5, windMph = 8.0, gustMph = 12.0, dayPhase = 0.4)
    },
    "overcast" to ScenePreset("Overcast", "Overcast", 3) {
        it.copy(sky = SkyKind.OVERCAST, cloudCover = 0.95, windMph = 7.0, gustMph = 11.0)
    },
    "fog" to ScenePreset("Fog", "Fog", 45) {
        it.copy(sky = SkyKind.FOG, cloudCover = 0.7, windMph = 2.0, gustMph = 4.0, dayPhase = 0.15)
    },
    "drizzle" to ScenePreset("Drizzle", "Light drizzle", 51) {
        it.copy(
            sky = SkyKind.OVERCAST,
            precip = PrecipKind.RAIN,
            intensity = 0.22,
            cloudCover = 0.9,
            windMph = 6.0,
            gustMph = 9.0,
        )
    },
    "downpour" to ScenePreset("Downpour", "Heavy rain", 65) {
        it.copy(
            sky = SkyKind.OVERCAST,
            precip = PrecipKind.RAIN,
            intensity = 0.95,
            cloudCover = 1.0,
            windMph = 22.0,
            gustMph = 36.0,
        )
    },
    "thunderstorm" to ScenePreset("Thunderstorm", "Thunderstorm", 95) {
        it.copy(
            sky = SkyKind.OVERCAST,
            precip = PrecipKind.RAIN,
            intensity = 0.8,
            thunder = true,
            isDay = false,
            cloudCover = 1.0,
            windMph = 18.0,
            gustMph = 32.0,
        )
    },
    "snowfall" to ScenePreset("Snowfall", "Moderate snow", 73) {
        it.copy(
            sky = SkyKind.OVERCAST,
            precip = PrecipKind.SNOW,
            intensity = 0.4,
            cloudCover = 0.9,
            windMph = 5.0,
            gustMph = 8.0,
        )
    },
    "blizzard" to ScenePreset("Blizzard", "Heavy snow", 75) {
        it.copy(
            sky = SkyKind.OVERCAST,
            precip = PrecipKind.SNOW,
            intensity = 0.95,
            cloudCover = 1.0,
            windMph = 30.0,
            gustMph = 46.0,
        )
    },
    "breezy" to ScenePreset("Breezy", "Breezy", 1, windy = true) {
        it.copy(cloudCover = 0.12, windMph = 17.0, gustMph = 26.0, dayPhase = 0.6)
    },
    "gale" to ScenePreset("Gale", "Gale", 2, windy = true) {
        it.copy(sky = SkyKind.PARTLY, cloudCover = 0.35, windMph = 34.0, gustMph = 52.0, dayPhase = 0.45)
    },
    "windy-night" to ScenePreset("Windy night", "Windy", 0, windy = true) {
        it.copy(cloudCover = 0.08, windMph = 28.0, gustMph = 40.0, isDay = false, windFromDeg = 80.0)
    },
)

/**
 * a preset's full conditions. `nowMs` pretends it's another day: the season
 * follows it.
 */
fun presetConditions(
    key: String,
    nowMs: Long = System.currentTimeMillis(),
    latitude: Double = 0.0,
): SceneConditions? {
    val p = SCENE_PRESETS[key] ?: return null
    val month0 = Instant.ofEpochMilli(nowMs).atZone(ZoneOffset.UTC).monthValue - 1
    return p.build(PRESET_BASE.copy(season = seasonForMonth(month0, latitude < 0.0)))
}
