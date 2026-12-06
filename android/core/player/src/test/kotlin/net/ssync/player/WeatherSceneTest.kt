package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random

/**
 * the scene engine: reading the weather into conditions, and the engine
 * painting them. drawing runs against a recording fake canvas so these pin
 * behaviour, not pixels.
 */
class WeatherSceneTest {

    private class FakeSprite(override val width: Int, override val height: Int) : SceneSprite
    private object FakeBrush : SceneBrush

    private class FakeCanvas(
        val onRadial: ((Double, Double, Double, Double, Double, Double) -> Unit)? = null,
    ) : SceneCanvas {
        override var globalAlpha: Double = 1.0
        override var blendMode: SceneBlendMode = SceneBlendMode.SOURCE_OVER
        override var lineWidth: Double = 1.0
        override var lineCap: SceneCap = SceneCap.BUTT
        override var lineJoin: SceneJoin = SceneJoin.MITER

        var strokeCalls = 0
        var spriteCalls = 0
        var fillRectCalls = 0

        fun resetCounts() {
            strokeCalls = 0
            spriteCalls = 0
            fillRectCalls = 0
        }

        override fun save() {}
        override fun restore() {}
        override fun translate(x: Double, y: Double) {}
        override fun rotate(radians: Double) {}
        override fun scale(sx: Double, sy: Double) {}
        override fun setTransform(a: Double, b: Double, c: Double, d: Double, e: Double, f: Double) {}
        override fun resetTransform() {}

        override fun clearRect(x: Double, y: Double, w: Double, h: Double) {}
        override fun fillRect(x: Double, y: Double, w: Double, h: Double, color: SceneColor) {
            fillRectCalls++
        }

        override fun fillRect(x: Double, y: Double, w: Double, h: Double, brush: SceneBrush) {
            fillRectCalls++
        }

        override fun drawSprite(sprite: SceneSprite, x: Double, y: Double, w: Double, h: Double) {
            spriteCalls++
        }

        override fun createLinearGradient(
            x0: Double,
            y0: Double,
            x1: Double,
            y1: Double,
            stops: List<ColorStop>,
        ): SceneBrush = FakeBrush

        override fun createRadialGradient(
            x0: Double,
            y0: Double,
            r0: Double,
            x1: Double,
            y1: Double,
            r1: Double,
            stops: List<ColorStop>,
        ): SceneBrush {
            onRadial?.invoke(x0, y0, r0, x1, y1, r1)
            return FakeBrush
        }

        override fun beginPath() {}
        override fun closePath() {}
        override fun moveTo(x: Double, y: Double) {}
        override fun lineTo(x: Double, y: Double) {}
        override fun quadraticCurveTo(cpx: Double, cpy: Double, x: Double, y: Double) {}
        override fun arc(x: Double, y: Double, radius: Double, startAngle: Double, endAngle: Double) {}
        override fun ellipse(
            x: Double,
            y: Double,
            rx: Double,
            ry: Double,
            rotation: Double,
            startAngle: Double,
            endAngle: Double,
        ) {}

        override fun fill(color: SceneColor) {}
        override fun fill(brush: SceneBrush) {}
        override fun stroke(color: SceneColor) {
            strokeCalls++
        }

        override fun stroke(brush: SceneBrush) {
            strokeCalls++
        }

        override fun bake(
            width: Int,
            height: Int,
            blurRadius: Double,
            paint: (SceneCanvas) -> Unit,
        ): SceneSprite {
            paint(FakeCanvas())
            return FakeSprite(width, height)
        }
    }

    private val calm = SceneConditions(
        sky = SkyKind.CLEAR,
        precip = PrecipKind.NONE,
        intensity = 0.0,
        thunder = false,
        isDay = true,
        cloudCover = 0.04,
        windMph = 3.0,
        gustMph = 5.0,
        windFromDeg = 270.0,
        dayPhase = 0.5,
        twilight = 0.0,
        season = Season.AUTUMN,
    )

    private data class RunResult(
        val ctx: FakeCanvas,
        val eng: WeatherSceneEngine,
        val stats: Map<String, Double>,
        val peakFlash: Double,
    )

    private fun run(
        cond: SceneConditions = calm,
        seconds: Int = 6,
    ): RunResult {
        val ctx = FakeCanvas()
        val eng = createWeatherScene(ctx, cond, Random(7))
        eng.resize(260.0, 900.0, 2.0)
        var t = 0.0
        var peakFlash = 0.0
        for (i in 0 until seconds * 60) {
            t += 1.0 / 60.0
            eng.frame(1.0 / 60.0, t)
            peakFlash = max(peakFlash, eng.stats()["flash"] ?: 0.0)
        }
        return RunResult(ctx, eng, eng.stats(), peakFlash)
    }

    private fun snap(
        current: SceneWeatherCurrent = SceneWeatherCurrent(weatherCode = 0),
        daily: List<SceneWeatherDaily> = emptyList(),
    ) = SceneWeatherInput(utcOffsetSeconds = 0, current = current, daily = daily)

    // 2026-10-06 12:00 utc; offset 0 keeps local == utc
    private val noon = Instant.parse("2026-10-06T12:00:00Z").toEpochMilli()

    /* ---------------- reading the weather ---------------- */

    @Test
    fun `maps WMO codes to what falls and how hard`() {
        fun c(code: Int) = conditionsFromWeather(snap(SceneWeatherCurrent(weatherCode = code)), noon)
        assertEquals(PrecipKind.RAIN to 0.2, c(51).precip to c(51).intensity)
        assertEquals(PrecipKind.RAIN to 0.95, c(65).precip to c(65).intensity)
        assertEquals(PrecipKind.SNOW to 0.92, c(75).precip to c(75).intensity)
        assertTrue(c(95).thunder)
        assertFalse(c(63).thunder)
        assertEquals(PrecipKind.NONE, c(0).precip)
    }

    @Test
    fun `reads the sky from the code, the cover from the data`() {
        fun c(code: Int, cover: Double? = null) =
            conditionsFromWeather(snap(SceneWeatherCurrent(weatherCode = code, cloudCover = cover)), noon)
        assertEquals(SkyKind.CLEAR, c(0).sky)
        assertEquals(SkyKind.PARTLY, c(2).sky)
        assertEquals(SkyKind.OVERCAST, c(3).sky)
        assertEquals(SkyKind.FOG, c(45).sky)
        assertEquals(SkyKind.OVERCAST, c(61).sky)
        assertEquals(SkyKind.CLOUDY, c(2, 90.0).sky) // "partly" with 90% cover is cloudy
        assertEquals(0.3, c(0, 30.0).cloudCover, 1e-6)
        assertTrue(c(0).cloudCover < 0.1) // no data: a clear sky is clear
        assertTrue(c(61, 10.0).cloudCover >= 0.8) // rain needs cloud
    }

    @Test
    fun `the measured amount sharpens the code`() {
        val light = conditionsFromWeather(snap(SceneWeatherCurrent(weatherCode = 61)), noon).intensity
        val measured = conditionsFromWeather(
            snap(SceneWeatherCurrent(weatherCode = 61, precipitation = 3.6)),
            noon,
        ).intensity
        assertTrue(measured > light)
    }

    @Test
    fun `day or night, is_day wins, then sunrise sunset, then the clock`() {
        val sun = listOf(SceneWeatherDaily(sunrise = "2026-10-06T07:00", sunset = "2026-10-06T19:00"))
        assertFalse(conditionsFromWeather(snap(SceneWeatherCurrent(weatherCode = 0, isDay = false), sun), noon).isDay)
        assertTrue(conditionsFromWeather(snap(SceneWeatherCurrent(weatherCode = 0), sun), noon).isDay)
        assertFalse(
            conditionsFromWeather(
                snap(SceneWeatherCurrent(weatherCode = 0), sun),
                Instant.parse("2026-10-06T21:00:00Z").toEpochMilli(),
            ).isDay,
        )
        assertFalse(
            conditionsFromWeather(
                snap(SceneWeatherCurrent(weatherCode = 0)),
                Instant.parse("2026-10-06T03:00:00Z").toEpochMilli(),
            ).isDay,
        )
    }

    @Test
    fun `places the sun through the day and warms it near sunrise and sunset`() {
        val sun = listOf(SceneWeatherDaily(sunrise = "2026-10-06T07:00", sunset = "2026-10-06T19:00"))
        fun at(h: Int, m: Int = 0) = conditionsFromWeather(
            snap(SceneWeatherCurrent(weatherCode = 0), sun),
            Instant.parse("2026-10-06T%02d:%02d:00Z".format(h, m)).toEpochMilli(),
        )
        assertEquals(0.5, at(13).dayPhase!!, 1e-6)
        assertEquals(0.0, at(13).twilight, 1e-6)
        assertTrue(at(18, 50).twilight > 0.9)
        assertTrue(at(7, 30).twilight > 0.4)
    }

    @Test
    fun `carries the wind as reported, gusts never under the steady speed`() {
        val c = conditionsFromWeather(
            snap(SceneWeatherCurrent(weatherCode = 0, windSpeed = 20.0, windGusts = 12.0, windDirection = 250.0)),
            noon,
        )
        assertEquals(20.0, c.windMph, 1e-6)
        assertEquals(20.0, c.gustMph, 1e-6)
        assertEquals(250.0, c.windFromDeg!!, 1e-6)
    }

    @Test
    fun `an old cached snapshot with none of the scene fields still paints`() {
        val c = conditionsFromWeather(snap(SceneWeatherCurrent(weatherCode = 3)), noon)
        assertNull(c.windFromDeg)
        assertNull(c.dayPhase)
        run(c)
    }

    @Test
    fun `seasons flip in the southern hemisphere`() {
        assertEquals(Season.AUTUMN, seasonForMonth(9))
        assertEquals(Season.SPRING, seasonForMonth(9, southern = true))
        assertEquals(Season.WINTER, seasonForMonth(0))
        val south = conditionsFromWeather(snap(), noon, latitude = -33.9)
        assertEquals(Season.SPRING, south.season)
    }

    /* ---------------- the wind ---------------- */

    @Test
    fun `blows with the real direction, west goes right, east goes left`() {
        assertEquals(1.0, windSide(270.0), 1e-6)
        assertEquals(-1.0, windSide(90.0), 1e-6)
        // a north wind has no sideways part but still drifts, gently
        assertEquals(0.45, abs(windSide(0.0)), 1e-6)
        assertEquals(1.0, windSide(null), 1e-6)
    }

    @Test
    fun `shows from a breeze up, at full strength in a gale`() {
        assertEquals(0.0, windStrength(5.0, 8.0), 1e-6)
        assertTrue(windStrength(20.0, 26.0) > 0.3)
        assertEquals(1.0, windStrength(40.0, 55.0), 1e-6)
    }

    @Test
    fun `gusts swell and settle with calm stretches and real peaks`() {
        val samples = DoubleArray(2000) { i -> gustEnvelope(i * 0.05) }
        assertTrue(samples.min() >= 0.0)
        assertTrue(samples.max() <= 1.0)
        assertTrue(samples.count { it < 0.05 } > 200)
        assertTrue(samples.max() > 0.8)
    }

    @Test
    fun `ribbons travel downwind`() {
        val west = run(calm.copy(windMph = 25.0, gustMph = 35.0, windFromDeg = 270.0))
        val east = run(calm.copy(windMph = 25.0, gustMph = 35.0, windFromDeg = 90.0))
        assertTrue(west.stats.getValue("driftX") > 0.0)
        assertTrue(east.stats.getValue("driftX") < 0.0)
    }

    @Test
    fun `calm air has no ribbons, more wind means more ribbons`() {
        assertEquals(0.0, run(calm.copy(windMph = 4.0, gustMph = 6.0)).stats.getValue("streams"), 0.0)
        val breezy = run(calm.copy(windMph = 16.0, gustMph = 22.0)).stats.getValue("streams")
        val gale = run(calm.copy(windMph = 38.0, gustMph = 52.0)).stats.getValue("streams")
        assertTrue(breezy > 0.0)
        assertTrue(gale > breezy)
    }

    @Test
    fun `leaves only fly in a real wind, and never in rain or snow`() {
        assertEquals(0.0, run(calm.copy(windMph = 14.0, gustMph = 18.0)).stats.getValue("leaves"), 0.0)
        assertTrue(run(calm.copy(windMph = 34.0, gustMph = 48.0)).stats.getValue("leaves") > 0.0)
        assertEquals(
            0.0,
            run(calm.copy(windMph = 34.0, gustMph = 48.0, precip = PrecipKind.RAIN, intensity = 0.6))
                .stats.getValue("leaves"),
            0.0,
        )
    }

    @Test
    fun `under rain or snow the slant shows the wind, not ribbons across the streaks`() {
        assertEquals(
            0.0,
            run(calm.copy(windMph = 30.0, gustMph = 40.0, precip = PrecipKind.RAIN, intensity = 0.7))
                .stats.getValue("streams"),
            0.0,
        )
        assertEquals(
            0.0,
            run(calm.copy(windMph = 30.0, gustMph = 40.0, precip = PrecipKind.SNOW, intensity = 0.7))
                .stats.getValue("streams"),
            0.0,
        )
    }

    /* ---------------- the sky ---------------- */

    @Test
    fun `stars only at night, and clouds hide them`() {
        assertEquals(0.0, run(calm.copy(isDay = true)).stats.getValue("stars"), 0.0)
        val clear = run(calm.copy(isDay = false)).stats.getValue("stars")
        val hazy = run(calm.copy(isDay = false, cloudCover = 0.6)).stats.getValue("stars")
        assertTrue(clear > 30.0)
        assertTrue(hazy < clear)
        assertEquals(0.0, run(calm.copy(isDay = false, cloudCover = 1.0)).stats.getValue("stars"), 0.0)
    }

    @Test
    fun `cloud count follows the real cover`() {
        assertEquals(0.0, run(calm.copy(cloudCover = 0.03)).stats.getValue("clouds"), 0.0)
        val some = run(calm.copy(sky = SkyKind.PARTLY, cloudCover = 0.45)).stats.getValue("clouds")
        val lots = run(calm.copy(sky = SkyKind.OVERCAST, cloudCover = 0.95)).stats.getValue("clouds")
        assertTrue(some > 0.0)
        assertTrue(lots > some)
    }

    @Test
    fun `fog banks only in fog`() {
        assertTrue(run(calm.copy(sky = SkyKind.FOG, cloudCover = 0.7)).stats.getValue("fog") > 0.0)
        assertEquals(0.0, run(calm.copy(sky = SkyKind.OVERCAST, cloudCover = 0.9)).stats.getValue("fog"), 0.0)
    }

    @Test
    fun `lightning only in a thunderstorm`() {
        val storm = run(
            calm.copy(sky = SkyKind.OVERCAST, precip = PrecipKind.RAIN, intensity = 0.8, thunder = true, cloudCover = 1.0),
            seconds = 40,
        )
        val rain = run(
            calm.copy(sky = SkyKind.OVERCAST, precip = PrecipKind.RAIN, intensity = 0.8, cloudCover = 1.0),
            seconds = 40,
        )
        assertTrue(storm.peakFlash > 0.5)
        assertEquals(0.0, rain.peakFlash, 0.0)
    }

    /* ---------------- rain and snow ---------------- */

    @Test
    fun `heavier weather, more of it`() {
        val drizzle = run(calm.copy(precip = PrecipKind.RAIN, intensity = 0.2)).stats.getValue("drops")
        val pour = run(calm.copy(precip = PrecipKind.RAIN, intensity = 0.95)).stats.getValue("drops")
        assertTrue(pour > drizzle * 2.0)
        val flurries = run(calm.copy(precip = PrecipKind.SNOW, intensity = 0.25)).stats.getValue("drops")
        val blizzard = run(calm.copy(precip = PrecipKind.SNOW, intensity = 0.9)).stats.getValue("drops")
        assertTrue(blizzard > flurries * 2.0)
    }

    @Test
    fun `a narrow, short sidebar gets fewer particles`() {
        val ctx = FakeCanvas()
        val eng = createWeatherScene(ctx, calm.copy(precip = PrecipKind.RAIN, intensity = 0.9), Random(7))
        eng.resize(200.0, 500.0, 1.0)
        val small = eng.stats().getValue("drops")
        assertTrue(small < run(calm.copy(precip = PrecipKind.RAIN, intensity = 0.9)).stats.getValue("drops"))
    }

    /* ---------------- cost ---------------- */

    @Test
    fun `stays cheap per frame even in the busiest scenes`() {
        val busy = listOf(
            calm.copy(windMph = 40.0, gustMph = 58.0),
            calm.copy(precip = PrecipKind.RAIN, intensity = 1.0, thunder = true, sky = SkyKind.OVERCAST, cloudCover = 1.0),
            calm.copy(precip = PrecipKind.SNOW, intensity = 1.0, sky = SkyKind.OVERCAST, cloudCover = 1.0),
            calm.copy(isDay = false, windMph = 30.0, gustMph = 45.0),
        )
        for (cond in busy) {
            val res = run(cond, seconds = 2)
            res.ctx.resetCounts()
            res.eng.frame(1.0 / 60.0, 3.0)
            val calls = res.ctx.strokeCalls + res.ctx.spriteCalls + res.ctx.fillRectCalls
            assertTrue("expected < 320 calls, got $calls", calls < 320)
        }
    }

    @Test
    fun `resizing by a pixel or two does not reshuffle the scene`() {
        val ctx = FakeCanvas()
        val r = Random(7)
        var calls = 0
        val eng = createWeatherScene(ctx, calm.copy(precip = PrecipKind.RAIN, intensity = 0.5), {
            calls++
            r.nextDouble()
        })
        eng.resize(260.0, 900.0, 2.0)
        val before = calls
        eng.resize(261.0, 900.0, 2.0)
        assertEquals(before, calls)
    }

    /* ---------------- presets ---------------- */

    @Test
    fun `every preset builds full conditions and paints`() {
        for (key in SCENE_PRESETS.keys) {
            val c = presetConditions(key)
            assertNotNull(key, c)
            run(c!!, seconds = 1)
        }
        assertNull(presetConditions("nope"))
    }

    @Test
    fun `the presets cover every kind of sky`() {
        val all = SCENE_PRESETS.keys.map { presetConditions(it)!! }
        assertEquals(setOf(SkyKind.CLEAR, SkyKind.PARTLY, SkyKind.OVERCAST, SkyKind.FOG), all.map { it.sky }.toSet())
        assertEquals(setOf(PrecipKind.NONE, PrecipKind.RAIN, PrecipKind.SNOW), all.map { it.precip }.toSet())
        assertTrue(all.any { it.thunder })
        assertTrue(all.any { !it.isDay })
        assertTrue(all.any { windStrength(it) > 0.6 })
    }

    @Test
    fun `a pretend date sets the season, flipped south of the equator`() {
        val xmas = Instant.parse("2026-12-24T12:00:00Z").toEpochMilli()
        assertEquals(Season.WINTER, presetConditions("snowfall", xmas)!!.season)
        assertEquals(Season.SUMMER, presetConditions("snowfall", xmas, latitude = -33.9)!!.season)
        val halloween = Instant.parse("2026-10-31T12:00:00Z").toEpochMilli()
        assertEquals(Season.AUTUMN, presetConditions("breezy", halloween)!!.season)
    }

    /* ---------------- a clear night ---------------- */

    private fun watchSatellite(cond: SceneConditions, seconds: Int): List<Double> {
        val eng = createWeatherScene(FakeCanvas(), cond, Random(7))
        eng.resize(260.0, 900.0, 2.0)
        val glow = ArrayList<Double>(seconds * 60)
        var t = 0.0
        for (i in 0 until seconds * 60) {
            t += 1.0 / 60.0
            eng.frame(1.0 / 60.0, t)
            glow.add(eng.stats().getValue("satellite"))
        }
        return glow
    }

    @Test
    fun `has a planet, but only at night and only when the sky is clear enough`() {
        assertEquals(1.0, run(calm.copy(isDay = false)).stats.getValue("planet"), 0.0)
        assertEquals(0.0, run(calm.copy(isDay = true)).stats.getValue("planet"), 0.0)
        assertEquals(0.0, run(calm.copy(isDay = false, cloudCover = 0.9)).stats.getValue("planet"), 0.0)
    }

    @Test
    fun `a satellite crosses and glints, faint between glints and bright at them`() {
        val glow = watchSatellite(calm.copy(isDay = false), 40)
        val visible = glow.filter { it > 0.01 }
        assertTrue(visible.size > 60 * 10) // it takes its time crossing
        assertTrue(visible.max() > 0.85)
        // between glints it rests near its faint steady level
        assertTrue(visible.count { it < 0.5 } > visible.size / 2)
    }

    @Test
    fun `no satellite by day or under cloud`() {
        assertEquals(0.0, watchSatellite(calm.copy(isDay = true), 40).max(), 0.0)
        assertEquals(0.0, watchSatellite(calm.copy(isDay = false, cloudCover = 0.8), 40).max(), 0.0)
    }

    /* ---------------- new year's fireworks ---------------- */

    private fun watchFireworks(cond: SceneConditions, fireworks: Double, seconds: Int = 20): Double {
        val eng = createWeatherScene(
            FakeCanvas(),
            cond,
            Random(7),
            SceneExtras(fireworks = fireworks),
        )
        eng.resize(260.0, 900.0, 2.0)
        var t = 0.0
        var peak = 0.0
        for (i in 0 until seconds * 60) {
            t += 1.0 / 60.0
            eng.frame(1.0 / 60.0, t)
            peak = max(peak, eng.stats().getValue("sparks"))
        }
        return peak
    }

    @Test
    fun `fireworks bloom at night, a fuller show at midnight`() {
        val evening = watchFireworks(calm.copy(isDay = false), 0.35)
        val midnight = watchFireworks(calm.copy(isDay = false), 1.0)
        assertTrue(evening > 30.0)
        assertTrue(midnight > evening)
    }

    @Test
    fun `fireworks never by day, never without the holiday, and capped`() {
        assertEquals(0.0, watchFireworks(calm.copy(isDay = true), 1.0), 0.0)
        assertEquals(0.0, watchFireworks(calm.copy(isDay = false), 0.0), 0.0)
        assertTrue(watchFireworks(calm.copy(isDay = false), 1.0, seconds = 60) <= 520.0)
    }

    @Test
    fun `every rocket bursts, under the header, however tall the sidebar`() {
        // a tall sidebar is where a fixed launch speed stalled short and hung
        for (h in listOf(700.0, 1100.0, 1600.0)) {
            val blooms = ArrayList<Double>()
            val ctx = FakeCanvas(onRadial = { _, y, _, _, _, r1 ->
                if (r1 == 70.0) blooms.add(y) // a burst's flash
            })
            val eng = createWeatherScene(
                ctx,
                calm.copy(isDay = false),
                Random(7),
                SceneExtras(fireworks = 1.0),
            )
            eng.resize(260.0, h, 1.0, top = 240.0)
            var t = 0.0
            var mostRockets = 0.0
            for (i in 0 until 40 * 60) {
                t += 1.0 / 60.0
                eng.frame(1.0 / 60.0, t)
                mostRockets = max(mostRockets, eng.stats().getValue("rockets"))
            }
            // nothing piles up hanging in the air: each one goes off in a few seconds
            assertTrue("mostRockets=$mostRockets at h=$h", mostRockets <= 4.0)
            assertTrue("blooms=${blooms.size} at h=$h", blooms.size > 10)
            assertTrue("minBloom=${blooms.min()} at h=$h", blooms.min() >= 240.0)
        }
    }

    @Test
    fun `christmas day always snows unless it is already snowing`() {
        val xmasDay = Instant.parse("2026-12-25T15:00:00Z").toEpochMilli()
        val clear = SidebarWeather("clear", 48.0, "Clear", true, "fahrenheit", true, 0, "US", weatherCode = 0, cloudCover = 10)
        val cond = clear.sceneConditions(xmasDay)
        assertEquals(PrecipKind.SNOW, cond.precip)
        assertEquals(0.38, cond.intensity, 1e-6)
        assertFalse(cond.thunder)
        assertTrue(cond.cloudCover >= 0.75)

        // real snow keeps its own weight
        val blizzard = clear.copy(scene = "snow", weatherCode = 75, cloudCover = 100)
        assertEquals(0.92, blizzard.sceneConditions(xmasDay).intensity, 1e-6)
    }
}
