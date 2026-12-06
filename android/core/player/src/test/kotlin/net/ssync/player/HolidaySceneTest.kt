package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.random.Random

/**
 * a holiday's sky on the scene canvas. drawing runs against a fake canvas
 * so these pin behaviour, not pixels.
 */
class HolidaySceneTest {

    private class FakeSprite(override val width: Int, override val height: Int) : SceneSprite
    private object FakeBrush : SceneBrush

    private class FakeCanvas(
        val drawn: MutableList<Pair<Double, Double>>? = null,
    ) : SceneCanvas {
        override var globalAlpha: Double = 1.0
        override var blendMode: SceneBlendMode = SceneBlendMode.SOURCE_OVER
        override var lineWidth: Double = 1.0
        override var lineCap: SceneCap = SceneCap.BUTT
        override var lineJoin: SceneJoin = SceneJoin.MITER

        override fun save() {}
        override fun restore() {}
        override fun translate(x: Double, y: Double) {}
        override fun rotate(radians: Double) {}
        override fun scale(sx: Double, sy: Double) {}
        override fun setTransform(a: Double, b: Double, c: Double, d: Double, e: Double, f: Double) {}
        override fun resetTransform() {}

        override fun clearRect(x: Double, y: Double, w: Double, h: Double) {}
        override fun fillRect(x: Double, y: Double, w: Double, h: Double, color: SceneColor) {}
        override fun fillRect(x: Double, y: Double, w: Double, h: Double, brush: SceneBrush) {}
        override fun drawSprite(sprite: SceneSprite, x: Double, y: Double, w: Double, h: Double) {
            drawn?.add((x + w / 2.0) to (y + h / 2.0))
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
        ): SceneBrush = FakeBrush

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
        override fun stroke(color: SceneColor) {}
        override fun stroke(brush: SceneBrush) {}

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

    private val clear = SceneConditions(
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
    private val night = clear.copy(isDay = false)
    private val top = 240.0

    private data class SimResult(val most: Map<String, Double>, val now: Map<String, Double>)

    /** run a holiday sky for `seconds`, tracking the most of each thing seen at once */
    private fun run(sky: HolidaySky, cond: SceneConditions, seconds: Int = 60): SimResult {
        val layer = createHolidaySky(FakeCanvas(), cond, Random(7), sky)
        layer.resize(240.0, 1000.0, top, 1.0)
        val most = HashMap<String, Double>()
        var t = 0.0
        for (i in 0 until seconds * 30) {
            t += 1.0 / 30.0
            layer.update(1.0 / 30.0, t)
            layer.back(t)
            layer.front(t)
            for ((k, v) in layer.stats()) {
                most[k] = max(most[k] ?: Double.NEGATIVE_INFINITY, v)
            }
        }
        return SimResult(most, layer.stats())
    }

    @Test
    fun `halloween night has moon, wisps, bats, and witch only on the night itself`() {
        val week = run(HolidaySky(HolidayId.HALLOWEEN, 0.0), night, 90)
        assertEquals(1.0, week.now.getValue("moon"), 0.0)
        assertEquals(4.0, week.now.getValue("fogBanks"), 0.0)
        assertTrue(week.now.getValue("risers") > 0.0)
        assertTrue(week.most.getValue("bats") > 0.0)
        assertTrue(week.most.getValue("bats") <= 2.0)
        assertEquals(0.0, week.most.getValue("witch"), 0.0)

        val bigNight = run(HolidaySky(HolidayId.HALLOWEEN, 1.0), night, 90)
        assertTrue(bigNight.most.getValue("bats") > 2.0)
        assertEquals(1.0, bigNight.most.getValue("witch"), 0.0)
        assertEquals(6.0, bigNight.now.getValue("fogBanks"), 0.0)
    }

    @Test
    fun `halloween by day has no bats or wisps, a few leaves, and fog stays`() {
        val day = run(HolidaySky(HolidayId.HALLOWEEN, 1.0), clear, 60)
        assertEquals(0.0, day.most.getValue("bats"), 0.0)
        assertEquals(0.0, day.most.getValue("risers"), 0.0)
        assertTrue(day.now.getValue("drifters") > 0.0)
        assertTrue(day.now.getValue("fogBanks") > 0.0)
    }

    @Test
    fun `thanksgiving geese fly by day, never at night`() {
        assertTrue(run(HolidaySky(HolidayId.THANKSGIVING, 0.0), clear, 90).most.getValue("flock") > 0.0)
        assertEquals(0.0, run(HolidaySky(HolidayId.THANKSGIVING, 0.0), night, 90).most.getValue("flock"), 0.0)
    }

    @Test
    fun `christmas flurries fall only when the sky is dry`() {
        assertTrue(run(HolidaySky(HolidayId.CHRISTMAS, 0.0), night, 1).now.getValue("drifters") > 0.0)
        val rain = night.copy(precip = PrecipKind.RAIN, intensity = 0.5)
        assertEquals(0.0, run(HolidaySky(HolidayId.CHRISTMAS, 0.0), rain, 1).now.getValue("drifters"), 0.0)
        val snow = night.copy(precip = PrecipKind.SNOW, intensity = 0.5)
        assertEquals(0.0, run(HolidaySky(HolidayId.CHRISTMAS, 0.0), snow, 1).now.getValue("drifters"), 0.0)
    }

    @Test
    fun `lunar new year sky lanterns rise at night, petals fall by day`() {
        val n = run(HolidaySky(HolidayId.LUNAR_NEW_YEAR, 0.0), night, 1).now
        assertTrue(n.getValue("risers") > 0.0)
        assertEquals(0.0, n.getValue("drifters"), 0.0)
        val d = run(HolidaySky(HolidayId.LUNAR_NEW_YEAR, 0.0), clear, 1).now
        assertEquals(0.0, d.getValue("risers"), 0.0)
        assertTrue(d.getValue("drifters") > 0.0)
    }

    @Test
    fun `the moment means more of it`() {
        val week = run(HolidaySky(HolidayId.NEW_YEAR, 0.0), night, 1).now.getValue("drifters")
        val eve = run(HolidaySky(HolidayId.NEW_YEAR, 1.0), night, 1).now.getValue("drifters")
        assertTrue(eve > week)
    }

    @Test
    fun `nothing falls from behind the header, flakes start at its bottom edge`() {
        val drawn = ArrayList<Pair<Double, Double>>()
        val layer = createHolidaySky(FakeCanvas(drawn), night, Random(7), HolidaySky(HolidayId.CHRISTMAS, 1.0))
        layer.resize(240.0, 1000.0, top, 1.0)
        var t = 0.0
        for (i in 0 until 30 * 40) {
            t += 1.0 / 30.0
            layer.update(1.0 / 30.0, t)
        }
        drawn.clear()
        layer.front(t)
        assertTrue(drawn.isNotEmpty())
        assertTrue(drawn.minOf { it.second } > top - 45.0)
    }

    @Test
    fun `the weather engine carries the layer, sized with the header line and counts in stats`() {
        val seen = ArrayList<Double>()
        val inner = createHolidaySky(FakeCanvas(), night, Random(7), HolidaySky(HolidayId.HALLOWEEN, 0.0))
        val spy = object : SceneLayer by inner {
            override fun resize(w: Double, h: Double, top: Double, dpr: Double) {
                seen.add(top)
                inner.resize(w, h, top, dpr)
            }
        }
        val engine = createWeatherScene(FakeCanvas(), night, Random(7), SceneExtras(layer = spy))
        engine.resize(240.0, 1000.0, 1.0, top = top)
        engine.frame(1.0 / 30.0, 1.0 / 30.0)
        assertEquals(listOf(top), seen)
        assertEquals(1.0, engine.stats().getValue("moon"), 0.0)
    }
}
