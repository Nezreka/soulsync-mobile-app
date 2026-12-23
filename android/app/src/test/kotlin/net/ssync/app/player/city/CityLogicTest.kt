package net.ssync.app.player.city

import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * soul city's rules (the roku's citylogic.brs, held to the roku harness's
 * own checks, tests/test_city.brs), the tile scheduler over two laps, the
 * pack index the server serves, and which renderer a saver gets.
 */
class CityLogicTest {
    @Test fun atmosphereUsesFractionalFramesAndKeepsPhaseOnSeek() {
        val path = CityPack.Accent("sky","sky","glint",true,0.0,0.0,36.0,36.0,
            12.0,.25,DoubleArray(75) { it.toDouble() })
        assertEquals(6.0,path.position(120.0),1e-8)
        assertEquals(21.5,path.sample(path.position(.25),2),1e-8)
        assertEquals(0.0,path.position(9.0),1e-8)
    }

    @Test fun visitorsLeaveBeforeTheNextLightChange() {
        val motion = CityMotion()
        for (t in listOf(0.0,46.0,92.0)) {
            assertEquals(0.0,motion.guestProgress(t,0),1e-6)
            assertEquals(0.5,motion.guestProgress(t+1.95,0),1e-6)
            assertEquals(1.0,motion.guestProgress(t+3.9,0),1e-6)
        }
    }

    @Test fun villageActorsKeepTheirLocalPath() {
        val elf = CityPack.Visitor("elf",6360.0,924.0,8400.0,46.0,0.0,-1,.5)
        assertEquals(6314.0,elf.position(1.0),1e-6)
        assertEquals(924.0,elf.height(1.0),1e-6)
        assertEquals(6360.0,elf.copy(span=0.0).position(700.0),1e-6)
    }

    @Test fun christmasSnowContinuesAcrossBothApproaches() {
        val m = CityMotion()
        assertEquals(.43,m.winterSnow(-12000.0,1920.0),1e-6)
        assertEquals(1.0,m.winterSnow(0.0,1920.0),1e-6)
        val middle = m.winterSnow(4100.0,1920.0)
        assertTrue(middle > .43 && middle < 1.0)
        assertEquals(middle,m.winterSnow(-4100.0,1920.0),1e-6)
    }

    @Test fun pedestriansFaceTheirScreenTravel() {
        val m = plan.motion
        for (extent in listOf(112.0,210.0,415.0)) for (pace in listOf(plan.speed+8,plan.speed+18)) {
            for (phase in listOf(extent/2,extent*1.5)) {
                val a = m.sidewalk(0.0,phase,extent,pace)
                val b = m.sidewalk(.1,phase,extent,pace)
                assertEquals(a.facing, kotlin.math.sign(b.offset-a.offset-plan.speed*.1).toInt())
            }
        }
        for (i in 0..8) {
            val a = m.parade(1.0,plan.speed,i)
            val b = m.parade(1.1,plan.speed,i)
            assertEquals(a.facing, kotlin.math.sign(b.offset-a.offset-plan.speed*.1).toInt())
        }
        for (k in 0..200) {
            val speed = m.streetPace(plan.speed,k,7)
            assertTrue(speed >= 44 && speed < 54)
        }
        assertEquals(-1,m.sidewalk(0.0,112.0,112.0,44.0).facing)
    }

    @Test fun gullsTurnWhenOvertakenByCamera() {
        for (n in 0 until 64) {
            val angle = n * Math.PI / 32
            fun x(t: Double) = 490 * kotlin.math.sin(angle + t * .14) - t * plan.speed
            assertEquals(kotlin.math.sign(x(.01)-x(-.01)).toInt(),plan.motion.gullFacing(angle,plan.speed))
        }
    }

    @Test fun roomSwitchesStaySpacedAcrossTheLoop() {
        var last = 0
        var count = 0
        for (tick in 1..460) {
            val frame = plan.motion.roomFrame(tick / 10.0)
            if (frame != plan.motion.roomFrame((tick-1) / 10.0)) {
                assertTrue(tick-last in 40..100)
                assertEquals(++count % 8,frame)
                last = tick
            }
        }
        assertEquals(8,count)
    }

    private val plan = CityLogic.Plan()
    private val pack: CityPack by lazy {
        val json = javaClass.classLoader!!.getResource("city/city.json")!!.readText()
        CityPack.parse(json)!!
    }

    private fun near(a: Double, b: Double, eps: Double) = abs(a - b) <= eps

    // ------------------------------------------------------------ the route and the tiles

    @Test
    fun theRouteIsSixDistricts() {
        assertEquals(38880.0, plan.lap, 0.0)
        assertEquals(4320.0, plan.block, 0.0)
        assertEquals("downtown", CityLogic.district(plan, 0))
        assertEquals("cruise", CityLogic.district(plan, -1))
        assertEquals("downtown", CityLogic.district(plan, 6))
    }

    @Test
    fun theTileWindowIsTheScreenAndOneAhead() {
        assertEquals(CityLogic.Window(0, 2), CityLogic.tileWindow(0.0, 1920.0, 1080, 1080.0))
        assertEquals(CityLogic.Window(1, 3), CityLogic.tileWindow(1100.0, 1920.0, 1080, 1080.0))
        assertEquals(0, CityLogic.tileAsset(36, 36))
        assertEquals(1, CityLogic.tileAsset(37, 36))
        assertEquals(35, CityLogic.tileAsset(-1, 36))
        val d = CityLogic.windowDiff(setOf(0, 1, 2), 1, 3)
        assertEquals(listOf(3), d.add)
        assertEquals(listOf(0), d.drop)
        assertEquals(CityLogic.Diff(emptyList(), emptyList()), CityLogic.windowDiff(setOf(0, 1, 2), 0, 2))
    }

    /** drive the scheduler along two laps as the driver does (twice a second) and hold it to its promises */
    private fun driveScheduler(width: Double) {
        val tile = pack.tile
        val held = HashSet<Int>()
        val addedAt = HashMap<Int, Double>()
        var maxHeld = 0
        var missing = 0
        var lateDrop = false
        var loads = 0
        var t = 0.0
        while (t * plan.speed < plan.lap * 2) {
            val scroll = t * plan.speed
            val want = TileScheduler.wanted(pack, "world", "night", scroll, width).map { it.road }.toSet()
            for (k in held.filter { it !in want }) {
                // a tile let go of is wholly behind the screen
                if ((k + 1) * tile > scroll) lateDrop = true
                held.remove(k)
            }
            for (k in want.filter { it !in held }) {
                held += k
                addedAt[k] = t
                loads++
            }
            maxHeld = maxOf(maxHeld, held.size)
            // every tile with a pixel on screen is held
            for (k in CityLogic.fl(scroll / tile)..CityLogic.fl((scroll + width - 0.001) / tile)) {
                if (k !in held) missing++
            }
            t += 0.5
        }
        assertEquals("never misses a tile on screen at width $width", 0, missing)
        assertTrue("holds at most ${TileScheduler.maxHeld(width, tile)} (held $maxHeld)", maxHeld <= TileScheduler.maxHeld(width, tile))
        assertFalse("drops only tiles fully behind", lateDrop)
        // each tile is asked for well before it shows; the first screen's load at the start
        for ((k, at) in addedAt) {
            val showsAt = (k * tile - width) / plan.speed
            assertTrue("tile $k asked for 25 s ahead", at == 0.0 || at <= showsAt - 25)
        }
        assertEquals("each tile loads once per pass", (plan.lap * 2 / tile).toInt() + CityLogic.fl((width + tile) / tile) + 1, loads)
    }

    @Test
    fun theSchedulerHoldsATvScreenInFourTiles() {
        assertEquals(4, TileScheduler.maxHeld(1920.0, 1080))
        driveScheduler(1920.0)
    }

    @Test
    fun theSchedulerNeverDropsATileAWidePhoneShows() {
        driveScheduler(2340.0)
        driveScheduler(486.0)
    }

    @Test
    fun waterTilesAreHeldOnlyAtTheBays() {
        assertTrue(TileScheduler.wanted(pack, "water", "night", 0.0, 1920.0).isEmpty())
        // tile 11 of the lap is the beacon bay's water
        val atBay = TileScheduler.wanted(pack, "water", "day", 11 * 1080.0, 1920.0)
        assertTrue(atBay.isNotEmpty() && atBay.all { it.key.startsWith("water-day-") })
    }

    // ------------------------------------------------------------ the pack

    @Test
    fun thePackIndexReads() {
        assertEquals(1080, pack.tile)
        assertEquals(36, pack.tiles)
        assertEquals(7, pack.seed)
        assertEquals(6480.0, pack.plan.spacing, 0.0)
        assertEquals(4320.0, pack.plan.block, 0.0)
        assertEquals(12, pack.plan.find.size)
        assertEquals("tiles/world-night-00.png", pack.layer("world", "night", 0)?.file)
        assertNotNull(pack.herd)
        assertEquals("audio/city-pad.wav", pack.audio)
        assertEquals(97.0, pack.plan.rail.speed, 0.0)
    }

    @Test
    fun aBrokenOrNewerPackIsNoPack() {
        assertNull(CityPack.parse("not json"))
        assertNull(CityPack.parse("{}"))
        val json = javaClass.classLoader!!.getResource("city/city.json")!!.readText()
        // a pack from before `format` was written says version 1
        assertNotNull(CityPack.parse(json))
        assertNull(CityPack.parse(json.replaceFirst("\"version\":1", "\"version\": 2")))
        // today's: format 1 and the version a hash of what it's made from
        val today = json.replaceFirst("\"version\":1", "\"format\": 1, \"version\": \"3f9a1c\"")
        assertEquals("3f9a1c", CityPack.parse(today)!!.version)
        // a newer layout isn't drawn (the web view draws instead)
        assertNull(CityPack.parse(json.replaceFirst("\"version\":1", "\"format\": 2, \"version\": \"3f9a1c\"")))
    }

    @Test
    fun theArtUrlCarriesThePacksVersion() {
        assertEquals("https://s.example/static/screensaver/roku/fhd/sprites/ufo.png?v=3f9a1c", CityPack.artUrl("https://s.example", "fhd", "sprites/ufo.png", "3f9a1c"))
    }

    @Test
    fun thePackLivesUnderOneBase() {
        assertEquals("https://s.example/static/screensaver/roku/city.json", CityPack.indexUrl("https://s.example/"))
        assertEquals("https://s.example/static/screensaver/roku/hd/tiles/world-night-03.png", CityPack.artUrl("https://s.example", "hd", "tiles/world-night-03.png"))
        assertEquals("https://s.example/static/screensaver/roku/audio/city-pad.wav", CityPack.audioUrl("https://s.example", "audio/city-pad.wav"))
    }

    @Test
    fun everySpriteTheSceneAsksForIsInThePack() {
        for (li in pack.plan.lanes.indices) {
            val dir = if (pack.plan.lanes[li].speed < 0) -1 else 1
            for (slot in -500..3000) {
                val key = CityLogic.vehicle(slot, dir, pack.seed, li)
                assertTrue("vehicle $key", key in pack.sprites)
            }
        }
        for (i in 0..3) assertTrue(pack.sprites.containsKey("sky-$i"))
        for (i in pack.plan.find.indices) assertTrue(pack.sprites.containsKey("find-$i"))
        val herd = pack.herd!!
        assertTrue(pack.sprites.containsKey("cow-${herd.id}${if (herd.flip) "-m" else ""}"))
        for (k in listOf("ufo", "engine", "coach", "castle", "cove", "light", "harbor", "towers", "ridge", "ridge-m", "cirrus", "cirrus-m", "biplane", "cameo-car", "cameo-balloon")) {
            assertTrue(k, pack.sprites.containsKey(k))
        }
    }

    @Test
    fun theEffectsTheSceneDrawsShipWithTheApp() {
        val dir = File("src/main/assets/city")
        for (n in CityArt.EFFECTS) assertTrue("assets/city/$n.png", File(dir, "$n.png").isFile)
        assertTrue(File(dir, "effects.json").isFile)
    }

    // ------------------------------------------------------------ which renderer

    @Test
    fun soulCityGoesNativeOnlyWithThePack() {
        assertEquals(SaverPath.Path.NATIVE, SaverPath.choose("city", SaverPath.Pack.PRESENT))
        // "Any" is the web's first scene: the city
        assertEquals(SaverPath.Path.NATIVE, SaverPath.choose(null, SaverPath.Pack.PRESENT))
        // a server without the pack keeps the web view
        assertEquals(SaverPath.Path.WEB, SaverPath.choose("city", SaverPath.Pack.ABSENT))
        assertEquals(SaverPath.Path.WEB, SaverPath.choose(null, SaverPath.Pack.ABSENT))
        assertEquals(SaverPath.Path.WAIT, SaverPath.choose("city", SaverPath.Pack.UNKNOWN))
        // the other scenes stay the server's page
        for (p in SaverPath.Pack.values()) {
            assertEquals(SaverPath.Path.WEB, SaverPath.choose("toybox", p))
            // a choice saved before Toybox: the server's page opens Toybox for it
            assertEquals(SaverPath.Path.WEB, SaverPath.choose("voyage", p))
        }
    }

    @Test
    fun aRetiredSceneShowsAsToyboxInSettings() {
        val now = listOf("city", "toybox")
        assertEquals("toybox", SaverPath.offered("sea", now))
        assertEquals("toybox", SaverPath.offered("voyage", now))
        assertEquals("city", SaverPath.offered("city", now))
        assertNull(SaverPath.offered(null, now))
        assertNull(SaverPath.offered("gone", now))
        // a server that still has them keeps the choice
        assertEquals("voyage", SaverPath.offered("voyage", listOf("city", "sea", "voyage")))
        assertNull(SaverPath.offered("voyage", listOf("city")))
    }

    @Test
    fun aPackIsAskedForAgainOnItsOwnClock() {
        // never asked
        assertEquals(SaverPath.Pack.UNKNOWN, SaverPath.packState(false, false, 0, CityPacks.ABSENT_MS))
        assertEquals(SaverPath.Pack.PRESENT, SaverPath.packState(true, true, 1000, CityPacks.REFRESH_MS))
        // a pack is asked for again after an hour
        assertEquals(SaverPath.Pack.UNKNOWN, SaverPath.packState(true, true, CityPacks.REFRESH_MS, CityPacks.REFRESH_MS))
        // no pack: an older server is asked again in 15 minutes, one fetching its pack in a minute
        assertEquals(SaverPath.Pack.ABSENT, SaverPath.packState(true, false, 59_000, CityPacks.COMING_MS))
        assertEquals(SaverPath.Pack.UNKNOWN, SaverPath.packState(true, false, 60_000, CityPacks.COMING_MS))
        assertEquals(SaverPath.Pack.ABSENT, SaverPath.packState(true, false, 14 * 60_000, CityPacks.ABSENT_MS))
        assertTrue(CityPacks.COMING_MS < CityPacks.ABSENT_MS)
    }

    @Test
    fun aTvGetsFullArtAndASmallScreenTheTwoThirds() {
        assertEquals("fhd", CityLogic.artScale(1080, false))
        assertEquals("hd", CityLogic.artScale(720, false))
        assertEquals("hd", CityLogic.artScale(1080, true))
    }

    // ------------------------------------------------------------ the sky

    @Test
    fun theSkyFollowsTheHour() {
        val noon = CityLogic.sky(12.0, 1920.0)
        assertTrue(noon.day && noon.dayWash > 0.99)
        assertEquals(1 - 0.28 * 0.55, noon.daylight, 0.01)
        assertTrue(near(noon.sunX, 960.0, 1.0) && near(noon.sunY, 145.0, 1.0))
        assertEquals("day", noon.variant)
        val night = CityLogic.sky(21.0, 1920.0)
        assertTrue(!night.day && night.daylight == 0.0)
        assertEquals("night", night.variant)
        assertEquals(0x6d5ba6, CityLogic.skyAt(6.25).second)
        assertEquals(0x0d0621, CityLogic.skyAt(0.0).first)
        assertEquals(0x808080, CityLogic.mixRgb(0x000000, 0xffffff, 0.5))
    }

    // ------------------------------------------------------------ the cast's timing (the web's)

    @Test
    fun lampsFlickerOneInFiveOnA47SecondLoop() {
        val l = CityLogic.streetLamp(plan, 0)!!
        assertEquals(0, l.kind)
        assertEquals(22.0, l.bulb, 0.01)
        assertNull(CityLogic.streetLamp(plan, 13))
        assertEquals(2, CityLogic.streetLamp(plan, (4 * 6480 / 360))!!.kind)
        assertTrue(CityLogic.lampFlickers(3, 7) && !CityLogic.lampFlickers(4, 7))
        // a steady pole never dips; a flickering one dips below half once a cycle, and repeats every 47 s
        assertTrue((0 until 470).all { CityLogic.lampPower(it * 0.1, 4, 7) == 1.0 })
        val dips = (0 until 2350).map { CityLogic.lampPower(it * 0.02, 3, 7) }
        assertTrue(dips.any { it < 0.5 })
        // under a second of the 47 dark
        assertTrue(dips.count { it < 0.999 } < 50)
        for (s in listOf(1.0, 17.3, 40.2)) assertEquals(CityLogic.lampPower(s, 3, 7), CityLogic.lampPower(s + 47, 3, 7), 1e-6)
    }

    @Test
    fun trafficKeepsItsClearanceAndItsLanes() {
        val lane = plan.lanes[0]
        val xs = CityLogic.trafficGroup(5, lane, 7)
        for (i in 1..3) assertTrue(xs[i] - xs[i - 1] >= lane.width * 1.9 - 0.01)
        assertTrue(xs[0] >= 5 * 4 * lane.spacing)
        assertTrue((0..400).none { CityLogic.vehicle(it, -1, 7, 0).contains("visitors") })
        assertTrue(CityLogic.vehicle(3, 1, 7, 1).startsWith("car-1-"))
        val g = CityLogic.trafficGroups(lane, 100.0, 1920.0)
        assertTrue(g.first <= g.last)
    }

    @Test
    fun skyPassesBannersAndGeeseKeepTheWebsTimetable() {
        // a sky pass every half district (90 s), 5 s into its slot, in the web's order
        val interval = plan.spacing / plan.speed / 2
        val ids = (0 until 12).map { CityLogic.skyPass(it * interval + 6, plan).id }
        assertEquals(listOf(0, 2, 1, 0, 2, 1, 0, 2, 3, 1, 0, 2), ids)
        val sp = CityLogic.skyPass(interval * 3 + 5, plan)
        assertEquals(0.0, sp.progress, 1e-9)
        assertEquals(29.0, sp.duration, 0.0)
        // it crosses right to left, off screen at both ends
        assertTrue(CityLogic.skyAt(0, 0.0, 0.0, 1920.0).first > 1920)
        assertTrue(CityLogic.skyAt(0, 1.0, 0.0, 1920.0).first < 0)
        // the geese: 73 s cycles, flying 33 s from 8 s in, alternating direction
        val f = CityLogic.flock(73.0 * 4 + 10, 7)
        assertEquals(73.0 * 4 + 8, f.start, 0.0)
        assertEquals(33.0, f.duration, 0.0)
        assertTrue(f.count in 6..11)
        assertEquals(-f.dir, CityLogic.flock(73.0 * 5 + 10, 7).dir)
        assertEquals(1920.0 + 320, CityLogic.flockX(f, f.start, 1920.0), 1e-6)
        assertEquals(-320.0, CityLogic.flockX(f, f.start + f.duration, 1920.0), 1e-6)
        // something crosses high up once per district (180 s)
        val period = plan.spacing / plan.speed
        for (n in 0 until 8) {
            val b = CityLogic.bannerPass(n * period + 100, 7, plan)
            assertEquals(n, b.n)
            assertTrue(b.start >= n * period + 55 && b.start <= n * period + 69)
            assertEquals(when (b.kind) { "plane" -> 40.0; "car" -> 13.0; else -> 59.0 }, b.duration, 0.0)
        }
    }

    @Test
    fun theLighthouseSweepsOnceEvery12Seconds() {
        val a = CityLogic.beam(300.0, plan)
        val b = CityLogic.beam(312.0, plan)
        assertEquals(a.angle, b.angle, 1e-9)
        assertEquals(a.length, b.length, 1e-9)
        // and turns smoothly between
        var prev = CityLogic.beam(300.0, plan)
        for (i in 1..120) {
            val cur = CityLogic.beam(300.0 + i * 0.1, plan)
            var d = abs(cur.angle - prev.angle)
            if (d > Math.PI) d = 2 * Math.PI - d
            assertTrue("beam jumps at step $i", d < 0.5)
            prev = cur
        }
        assertTrue((0 until 120).all { val bm = CityLogic.beam(300.0 + it * 0.1, plan); bm.alpha in 0.7..1.0 })
    }

    @Test
    fun theExpressRunsItsTimetable() {
        val xw = 4 * 6480.0
        val ex = CityLogic.express(0.0, xw, plan)
        assertTrue(ex.head <= xw + plan.block)
        assertTrue(ex.coaches == 3 || ex.coaches == 5)
        // 97 px/s along the line, a new one every 71 s, alternating 5 and 3 coaches
        val t = 800.0
        val e1 = CityLogic.express(t, xw, plan)
        val e2 = CityLogic.express(t + 1, xw, plan)
        if (e2.phase > e1.phase) assertEquals(-97.0, e2.head - e1.head, 1e-6)
        assertEquals(e1.head, CityLogic.express(t + 2 * 71, xw, plan).head, 1e-6)
        assertTrue(CityLogic.express(t, xw, plan).coaches != CityLogic.express(t + 71, xw, plan).coaches)
    }

    @Test
    fun theSaucerLiftsTheCowAtTheVisitsMiddle() {
        val xw = 3 * 6480.0 + 2470
        assertEquals(0.0, CityLogic.herdAge((xw - 960) / plan.speed + 70, xw, plan, 1920.0), 0.01)
        val p = CityLogic.herdPose(0.0, 0.0)
        assertEquals(1.0, p.lift, 0.001)
        assertEquals(-184.0, p.cowDy, 0.01)
        assertTrue(near(p.beam, 1.0, 0.001) && p.shown)
        val q = CityLogic.herdPose(-14.5, 0.0)
        assertTrue(!q.shown && q.lift == 0.0)
        assertEquals(0.0, CityLogic.herdPose(10.0, 0.0).lift, 0.0)
        // the saucer is off the top of the screen before and after
        assertTrue(CityLogic.herdPose(-13.9, 0.0).ufoDy < -1000)
    }

    @Test
    fun aFindHoldsStillAndFades() {
        val fplan = CityLogic.Plan(find = listOf("the ginger cat", "the fox"))
        val f = CityLogic.find(13.0 + 53 * 4, 7, fplan, 1920.0)!!
        assertTrue(f.name == "the ginger cat" || f.name == "the fox")
        assertTrue(f.xw > 13 * 36)
        val other = CityLogic.find(13.0 + 53 * 4, 7, fplan, 1920.0, true)!!
        assertTrue(other.id != f.id && other.xw - f.xw > 100)
        assertEquals(0.5, CityLogic.findAlpha(1.0, 25.0), 0.0)
        assertEquals(1.0, CityLogic.findAlpha(12.0, 25.0), 0.0)
        assertNull(CityLogic.find(100.0, 7, plan, 1920.0))
        // born 13 s into each 53 s turn, shown while the street carries it across
        assertEquals(53.0 * 4 + 13, f.born, 0.0)
        assertTrue(f.duration > 20 && f.duration <= 25)
    }

    @Test
    fun theHashIsStableAndInRange() {
        for (i in -200..2000) {
            val h = CityLogic.hash(i.toDouble())
            assertTrue(h >= 0 && h < 1)
            assertEquals(h, CityLogic.hash(i.toDouble()), 0.0)
        }
    }

    @Test fun holidayRouteRequiresEveryTileAndShiftsCruiseWater() {
        val json = org.json.JSONObject(javaClass.classLoader!!.getResource("city/city.json")!!.readText())
        val date = java.util.Calendar.getInstance().apply { set(2026, 11, 24) }
        json.put("seasons", org.json.JSONObject().put("christmas", 42))
        val layers = json.getJSONArray("layers")
        val base = CityPack.parse(json.toString(), date)!!
        assertNull(base.season)
        for (i in 0 until 42) {
            layers.put(org.json.JSONObject(layers.getJSONObject(0).toString())
                .put("layer", "world").put("variant", "christmas").put("i", i))
        }
        val holiday = CityPack.parse(json.toString(), date)!!
        assertEquals("christmas", holiday.season)
        assertEquals(42, holiday.tiles)
        assertEquals("holiday", holiday.plan.route[4])
        assertNull(holiday.layer("water", "night", 24))
        assertEquals(base.layer("water", "night", 30), holiday.layer("water", "night", 36))
        // 2026: thanksgiving is thursday nov 26 (nov 1 a sunday)
        assertEquals("thanksgiving", CityLogic.season(11, 26, 4))
        assertEquals("thanksgiving", CityLogic.season(11, 19, 4))
        assertEquals("thanksgiving", CityLogic.season(12, 3, 4))
        assertNull(CityLogic.season(11, 18, 3))
        assertNull(CityLogic.season(12, 4, 5))
        assertEquals("halloween", CityLogic.season(11, 7, 6))
        assertEquals("christmas", CityLogic.season(12, 28, 1))
        assertEquals("fireworks", CityLogic.season(12, 29, 2))
        assertEquals("fireworks", CityLogic.season(1, 4, 1))
        assertNull(CityLogic.season(1, 5, 2))
        assertEquals("fireworks", CityLogic.season(6, 27, 6))
        assertNull(CityLogic.season(7, 12, 0))
    }

    @Test fun serpentAppearsOnWaterOnlyDuringTheNearSweep() {
        val plan = CityLogic.Plan()
        val encounters = (0..720).mapNotNull {
            val t = 240.0 + it * .05
            val beam = CityLogic.beam(t, plan)
            CityLogic.serpent(t, plan, 7, beam)?.also { assertTrue(beam.depth > 0) }
        }
        assertTrue(encounters.any { it.opacity > .9 })
        assertEquals(1, encounters.map { it.x }.distinct().size)
    }

    @Test fun weatherDimsSkyAndNullMusicDoesNotRequestAFile() {
        val clear = CityLogic.sky(12.0,1920.0,0.0)
        val clouds = CityLogic.sky(12.0,1920.0,1.0)
        assertTrue(clear.sunAlpha > clouds.sunAlpha)
        val json = org.json.JSONObject(javaClass.classLoader!!.getResource("city/city.json")!!.readText())
        assertNull(CityPack.parse(json.put("audio",org.json.JSONObject.NULL).toString())!!.audio)
        assertEquals("audio/city-pad.wav",CityPack.parse(json.put("audio","audio/city-pad.wav").toString())!!.audio)
    }
}
