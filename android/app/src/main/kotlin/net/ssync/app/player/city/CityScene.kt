package net.ssync.app.player.city

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.max

/**
 * one frame of soul city, drawn from the journey clock: the roku's planes
 * (components/city/SoulCity.brs) in its order, far to near, each sliding at
 * its own speed, with everything that moves on its own placed by
 * [CityLogic] at this very moment. the scene is laid out 1080 tall; [w] is
 * its width in those units (1920 on a tv).
 */
class CityScene(
    private val pack: CityPack,
    private val art: CityArt,
) {
    @Volatile var w = 1920.0
        private set
    /** the title lit on the cinema's marquee (what's playing), or blank */
    @Volatile var marquee: String = ""

    private val plan = pack.plan
    private val seed = pack.seed
    // the effects' sizes (assets/city/effects.json), handed over by the art thread
    @Volatile private var fx: JSONObject = JSONObject()

    /** the clock in 24 hour time (the device's setting) */
    @Volatile var h24 = false

    fun effects(json: String) {
        fx = runCatching { JSONObject(json) }.getOrDefault(JSONObject())
    }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint()
    private val dst = RectF()
    private val tinted = HashMap<Int, LightingColorFilter>()

    private val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL); textSize = 44f; color = Color.WHITE
        alpha = (0.55f * 255).toInt(); textAlign = Paint.Align.RIGHT
    }
    private val findPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL); textSize = 31f; color = 0xFFFFF7ED.toInt()
    }
    private val marqueePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.BOLD); textSize = 23f; color = 0xFF100D29.toInt()
        textAlign = Paint.Align.CENTER
    }
    private val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.BOLD); textSize = 30f; color = 0xFF782434.toInt()
        textAlign = Paint.Align.CENTER
    }

    @Volatile var report: net.ssync.player.SidebarWeather? = null
    @Volatile var boards: List<Pair<String, Bitmap>> = emptyList()
    private val signPaint = android.text.TextPaint(marqueePaint)

    private val beacons = listOf(47 to 133,319 to 11,522 to 89,534 to 118,616 to 114,633 to 137)
    private val masts = intArrayOf(465,1530,2730,3840)

    private fun signal(canvas: Canvas,x: Double,y: Double,t: Double,id: Int) {
        if (x < -40 || x > w+40) return
        val power = CityLogic.ease((CityLogic.wave(t*1.47+id*1.37)-.42)/.35)
        fill.color = 0xFF382235.toInt()
        canvas.drawCircle(x.toFloat(),y.toFloat(),3f,fill)
        put(canvas,art.effect("glow"),x-33,y-33,66.0,66.0,power,0xFF2316)
        fill.color = 0xFFFF3425.toInt()
        fill.alpha = (power*255).toInt()
        canvas.drawCircle(x.toFloat(),y.toFloat(),3f,fill)
    }

    // Keep the last decoded pose while the next texture is in flight. A
    // missing manifest entry is an intentionally transparent panel.
    private val poses = mutableMapOf<String, Int>()
    private fun animated(prefix: String, frame: Int): Pair<CityPack.Sprite, Bitmap>? {
        val key = prefix + frame
        if (key !in pack.sprites) return null
        val current = sprite(key)
        if (current != null) poses[prefix] = frame
        return current ?: poses[prefix]?.let { sprite(prefix + it) }
    }

    // Glass is packed at half scene scale. Share the clock across tile seams.
    private val glassPrefix = pack.season?.let { "$it-" }.orEmpty()
    private val glassKinds = if (pack.season == null) listOf("rooms","shops") else listOf("rooms")

    private fun glass(canvas: Canvas,t: Double,scroll: Double) {
        if ("rooms-0-0" !in pack.sprites) return
        val first = CityLogic.fl(scroll / plan.spacing)
        for (i in first..first+1) {
            if (CityLogic.district(plan,i) != "valley") continue
            for ((j,position) in masts.withIndex()) {
                signal(canvas,i*plan.spacing-scroll+position,742-(300+CityLogic.hash(j.toDouble())*195)*.98,t,j*3)
            }
        }
        for (k in CityLogic.fl(scroll/pack.tile)..CityLogic.fl((scroll+w)/pack.tile)) {
            val tile = Math.floorMod(k,pack.tiles)
            for (kind in glassKinds) {
                val clock = if (kind == "rooms") motion.roomFrame(t).toDouble() else t / .44
                val frame = CityLogic.fl(clock)
                // Blending transparent copies briefly relights every dark pane.
                val blend = if (kind == "rooms") 0.0 else CityLogic.ease((clock-frame-.76)/.24)
                for (step in 0..1) {
                    if (step == 1 && blend == 0.0) break
                    val prefix = "$glassPrefix$kind-$tile-"
                    val (sp,b) = animated(prefix, (frame+step)%8) ?: continue
                    if (kind == "rooms") sprite(prefix + ((frame+1)%8))
                    val alpha = if (step==0) 1-blend else blend
                    put(canvas,b,k*pack.tile-scroll-2*sp.ax,-2*sp.ay,sp.w*2,sp.h*2,alpha)
                    // A missing frame can fall back to the previous panel while loading.
                    // Never draw the new occupant over that older, still dark room.
                    if (kind == "rooms" && frame % 2 == 0 && sp == pack.sprites[prefix + frame]) {
                        sprite("${glassPrefix}guests-$tile-$frame")?.let { (guest, silhouette) ->
                            val progress = motion.guestProgress(t, frame)
                            val dx = 4 * progress - 2
                            val opacity = minOf(1.0, 5 * progress, 5 * (1 - progress))
                            put(canvas, silhouette, k * pack.tile - scroll - 2 * guest.ax + dx,
                                -2 * guest.ay, guest.w * 2, guest.h * 2, opacity)
                        }
                    }
                }
            }
        }
    }

    private fun signs(canvas: Canvas, scroll: Double, foreground: Boolean) {
        val cards = boards
        val forecast = report
        fun line(label: String, x: Double, y: Double, size: Float, maxWidth: Float, color: Int) {
            signPaint.textSize = size
            signPaint.color = color
            val clipped = android.text.TextUtils.ellipsize(label,signPaint,maxWidth,android.text.TextUtils.TruncateAt.END)
            text(canvas,clipped.toString(),x,y,size*1.3,signPaint)
        }
        val first = CityLogic.fl(scroll / plan.spacing)
        for (i in first..CityLogic.fl((scroll + w + 200) / plan.spacing)) {
            val zone = CityLogic.district(plan,i)
            val x = i * plan.spacing - scroll
            fun poster(u: Double, y: Double, slot: Int) {
                if (u < -180 || u > w+180 || cards.isEmpty() || (slot == 2 && cards.size == 1 && w > 1960)) return
                val card = cards[Math.floorMod(CityLogic.fl(i.toDouble()/plan.route.size)*(if (cards.size == 3) 4 else 3) + slot,cards.size)]
                if (slot == 0) {
                    for (dx in intArrayOf(-103,103)) rect(canvas,u+dx,y,8.0,650-y,0x312838)
                    rect(canvas,u-171,y-195,342.0,198.0,0x372741)
                    rect(canvas,u-166,y-190,332.0,188.0,0xE4AA68)
                }
                rect(canvas,u-163,y-187,326.0,182.0,0x17152D)
                val image = card.second
                val scale = minOf(326.0/image.width,182.0/image.height)
                put(canvas,image,u-image.width*scale/2,y-96-image.height*scale/2,image.width*scale,image.height*scale)
                rect(canvas,u-163,y-73,326.0,68.0,0x101029,.86)
                line("CONTINUE WATCHING",u,y-69,13f,305f,0xFFFFC170.toInt())
                line(card.first,u,y-48,22f,305f,Color.WHITE)
            }
            if (!foreground && zone == "downtown") poster(x+1250,365.0,0)
            if (foreground && zone == "highway") {
                poster(x+570,524.0,1)
                poster(x+2890,530.0,2)
            }
            if (foreground) continue
            val temp = forecast?.tempLabel ?: continue
            val u = x + when(zone) {
                "downtown" -> 3225
                "neighborhood" -> 1390
                "highway" -> 1180
                else -> continue
            }
            if (u < -140 || u > w+140) continue
            val y = when(zone) { "downtown" -> 229.0; "neighborhood" -> 491.0; else -> 455.0 }
            rect(canvas,u-5,y,10.0,947-y,0x352C40)
            rect(canvas,u-125,y-47,250.0,94.0,0xDFB774)
            rect(canvas,u-122,y-44,244.0,88.0,0x19223B)
            line("L O C A L   W E A T H E R",u,y-36,13f,230f,0xFFFFC170.toInt())
            line(temp + (if (forecast.units == "fahrenheit") "F" else "C") + "  " + forecast.condition.orEmpty(),u,y-8,22f,227f,Color.WHITE)
        }
    }

    private fun precipitation(canvas: Canvas,t: Double) {
        val mode = report?.scene ?: return
        if (mode !in listOf("rain","snow","wind")) return
        val rain = mode == "rain"
        val wind = mode == "wind"
        fill.strokeWidth = if (rain) 1.4f else 3f
        for (i in 0 until (if (wind) 30 else 190)) {
            val z = .4 + CityLogic.hash(i+41.0)*.6
            val x = CityLogic.mod(w*CityLogic.hash(i+3.0)-t*z*(if (wind) 240 else 68)+12*kotlin.math.sin(t+i),w)
            val y = CityLogic.mod(1120*CityLogic.hash(i+83.0)+t*z*(if (rain) 540 else 62),1120.0)-20
            fill.color = if (wind) 0x99DAA55C.toInt() else 0x80E4F3FF.toInt()
            if (mode=="snow") canvas.drawCircle(x.toFloat(),y.toFloat(),(z*3).toFloat(),fill)
            else canvas.drawLine(x.toFloat(),y.toFloat(),(x-if(wind) 7 else 2).toFloat(),(y+if(wind) 3.0 else 17*z).toFloat(),fill)
        }
    }

    @Volatile var continueTitle = ""
    private var sky = CityLogic.sky(12.0, w)
    @Volatile private var skyAt = -99.0
    private var clockText = ""
    private var clockSecond = -1L

    fun resize(sceneWidth: Double) {
        w = sceneWidth
        skyAt = -99.0
    }

    // ------------------------------------------------------------ what to hold

    /** the street tiles this moment wants (their files): every one on screen and one ahead */
    fun wantedTiles(t: Double): List<String> {
        val scroll = t * plan.speed
        if (t - skyAt >= 5) updateSky(t)
        val out = ArrayList<String>(8)
        TileScheduler.wanted(pack, "world", "night", scroll, w).mapTo(out) { it.entry.file }
        TileScheduler.wanted(pack, "water", sky.variant, scroll, w).mapTo(out) { it.entry.file }
        return out
    }

    private fun updateSky(t: Double) {
        skyAt = t
        val offset = report?.utcOffsetSeconds
        val c = if (offset == null) Calendar.getInstance()
            else Calendar.getInstance(java.util.SimpleTimeZone(offset*1000,"local"))
        val hour = c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60.0 + c.get(Calendar.SECOND) / 3600.0
        sky = CityLogic.sky(hour, w, report?.cloudCover?.coerceIn(0,100)?.div(100.0) ?: .28)
    }

    // ------------------------------------------------------------ the frame

    fun draw(canvas: Canvas, t: Double) {
        val scroll = t * plan.speed
        if (t - skyAt >= 5) updateSky(t)
        drawSky(canvas)
        accents(canvas, "sky", t, scroll)
        hills(canvas, t)
        cirrus(canvas, t)
        ridges(canvas, t)
        skyPass(canvas, t)
        flock(canvas, t)
        banner(canvas, t)
        towers(canvas, scroll, t)
        tiles(canvas, scroll, "water", sky.variant, t)
        waterLife(canvas, t, scroll)
        accents(canvas, "water", t, scroll)
        landmarks(canvas, t, scroll)
        signs(canvas, scroll, false)
        tiles(canvas, scroll, "world", "night", t)
        // city()'s road in daylight: a grey wash over the street
        if (sky.daylight > 0) rect(canvas, 0.0, 947.0, w, 133.0, 0xB0B6BF, sky.daylight * 0.27)
        accents(canvas, "street", t, scroll)
        glass(canvas,t,scroll)
        signs(canvas, scroll, true)
        lamps(canvas, t, scroll)
        train(canvas, t, scroll)
        herd(canvas, t, scroll)
        find(canvas, t, scroll)
        marquee(canvas, scroll)
        streetLife(canvas, t, scroll)
        traffic(canvas, t)
        precipitation(canvas,t)
        hud(canvas)
    }

    // ------------------------------------------------------------ helpers

    private fun put(canvas: Canvas, b: Bitmap?, x: Double, y: Double, bw: Double, bh: Double, alpha: Double = 1.0, tint: Int = 0) {
        if (b == null || alpha <= 0.003) return
        if (x > w || x + bw < 0) return
        dst.set(x.toFloat(), y.toFloat(), (x + bw).toFloat(), (y + bh).toFloat())
        paint.alpha = (alpha.coerceIn(0.0, 1.0) * 255 + 0.5).toInt()
        paint.colorFilter = if (tint != 0) tinted.getOrPut(tint) { LightingColorFilter(tint, 0) } else null
        canvas.drawBitmap(b, null, dst, paint)
    }

    private fun rect(canvas: Canvas, x: Double, y: Double, rw: Double, rh: Double, rgb: Int, alpha: Double = 1.0) {
        fill.color = rgb or 0xFF000000.toInt()
        fill.alpha = (alpha.coerceIn(0.0, 1.0) * 255 + 0.5).toInt()
        canvas.drawRect(x.toFloat(), y.toFloat(), (x + rw).toFloat(), (y + rh).toFloat(), fill)
    }

    private fun landmark(name: String): String {
        if (pack.season == "christmas" && "winter-$name" in pack.sprites) return "winter-$name"
        return name
    }

    private fun sprite(key: String): Pair<CityPack.Sprite, Bitmap>? {
        val s = pack.sprites[key] ?: return null
        val b = art.sprite(s.file) ?: return null
        return s to b
    }

    private fun fxNum(name: String, field: String, def: Double): Double = fx.optJSONObject(name)?.optDouble(field, def) ?: def

    // ------------------------------------------------------------ the sky

    private val paths = pack.accents.groupBy { it.plane }

    private fun accents(canvas: Canvas, plane: String, t: Double, scroll: Double) {
        val tracks = paths[plane] ?: return
        val fixed = plane == "sky"
        val from = if (fixed) 0 else CityLogic.fl(scroll / plan.spacing) - 1
        val last = if (fixed) 0 else CityLogic.fl((scroll + w) / plan.spacing)
        val clouds = report?.cloudCover?.coerceIn(0, 100)?.div(100.0) ?: .28
        val night = if (sky.day) 0.0 else 1 - clouds * .85
        for (i in from..last) {
            val zone = if (fixed) "sky" else CityLogic.district(plan, i)
            for (track in tracks) {
                if (track.zone != "all" && track.zone != zone || track.night && night == 0.0) continue
                val x = if (fixed) track.x * w / 1920 else i * plan.spacing - scroll + track.x
                if (x < -track.width - 240 || x > w + track.width + 240) continue
                val time = track.position(t)
                val alpha = track.sample(time, 2) * (if (track.night) night else 1.0)
                if (alpha < .003) continue
                val bitmap = art.sprite(pack.sprites.getValue(track.sprite).file) ?: continue
                put(canvas, bitmap, x + track.sample(time, 0) - track.width / 2,
                    track.y + track.sample(time, 1) - track.height / 2, track.width, track.height, alpha)
            }
        }
    }

    private fun drawSky(canvas: Canvas) {
        // the engine's two-colour gradient: the bottom colour under a white fade tinted with the top one
        rect(canvas, 0.0, 0.0, w, 1080.0, sky.skyTo)
        put(canvas, art.effect("fade"), 0.0, 0.0, w, 1080.0, 1.0, sky.skyFrom)
        val stars = art.effect("stars")
        var sx = 0.0
        while (sx < w) {
            put(canvas, stars, sx, 0.0, 480.0, 336.0)
            put(canvas, stars, sx, 336.0, 480.0, 336.0)
            sx += 480
        }
        put(canvas, art.effect("wash-base"), 0.0, 0.0, w, 965.0)
        put(canvas, art.effect("wash-day"), 0.0, 0.0, w, 965.0, sky.dayWash)
        put(canvas, art.effect("wash-cloud"), 0.0, 0.0, w, 965.0, sky.cloudWash)
        val body = art.effect(if (sky.day) "sun" else "moon")
        put(canvas, body, sky.sunX - 194, sky.sunY - 194, 388.0, 388.0, sky.sunAlpha)
    }

    // ------------------------------------------------------------ far planes

    private fun hills(canvas: Canvas, t: Double) {
        for (j in 0..2) {
            val name = "hill-$j"
            val b = art.effect(name) ?: continue
            val top = fxNum(name, "top", 0.0)
            val h = fxNum(name, "h", 0.0)
            val off = CityLogic.HILL_SPEEDS[j] * t
            for (n in CityLogic.fl(off / CityLogic.HILL_PERIOD)..CityLogic.fl((off + w) / CityLogic.HILL_PERIOD)) {
                put(canvas, b, n * CityLogic.HILL_PERIOD - off, top, CityLogic.HILL_PERIOD + 1, h)
            }
        }
    }

    private fun cirrus(canvas: Canvas, t: Double) {
        for (j in 0..1) {
            val gap = CityLogic.cirrusGap(j)
            val off = CityLogic.cirrusSpeed(j) * t
            for (i in CityLogic.fl(off / gap) - 1..CityLogic.fl((off + w) / gap)) {
                val c = CityLogic.cirrus(i, j)
                val (_, b) = sprite(if (c.flip) "cirrus-m" else "cirrus") ?: continue
                put(canvas, b, c.x - off, c.y, c.w, c.h, c.alpha)
            }
        }
    }

    private fun ridges(canvas: Canvas, t: Double) {
        for (j in 0..1) {
            val span = CityLogic.ridge(0, j).w - 1
            val off = CityLogic.ridgeSpeed(j) * t
            for (n in CityLogic.fl(off / span)..CityLogic.fl((off + w) / span)) {
                val r = CityLogic.ridge(n, j)
                val (_, b) = sprite(if (r.flip) "ridge-m" else "ridge") ?: continue
                put(canvas, b, r.x - off, r.y, r.w, r.h, r.alpha)
            }
        }
    }

    private fun towers(canvas: Canvas, scroll: Double, t: Double) {
        val (sp, b) = sprite("towers") ?: return
        val off = scroll * 0.56
        val di = CityLogic.fl(scroll / plan.spacing)
        for (i in di - 1..di + 2) {
            for (s in CityLogic.towers(plan, i)) {
                val h = s.w * sp.h / sp.w
                put(canvas, b, s.x - off, s.bottom - h, s.w, h, s.alpha)
                illuminate(canvas,"towers",t,s.x-off,s.bottom-h,s.w,h,i)
                for ((u,v) in beacons) {
                    signal(canvas,s.x-off+s.w*u/880,s.bottom-h+s.w*v/880,t,u)
                }
            }
        }
    }

    // ------------------------------------------------------------ the street

    // Masks are placed by their parent's full bounds; only the lit part is drawn.
    // Keep the phase independent of scroll so a light never resets mid-pass.
    private fun illuminate(canvas: Canvas, name: String, t: Double, x: Double, y: Double,
                           width: Double, height: Double, seed: Int = 0) {
        if (x > w || x + width < 0) return
        for (i in 0..4) {
            val light = pack.sprites["emit-$name-$i"]?.light(x, y, width, height) ?: continue
            if (light.x > w + 6 || light.x + light.w < -6) continue
            val mask = art.sprite(light.file) ?: continue
            val phase = t + seed * 3.13 + i * 19
            if (i >= 3) {
                val pulse = CityLogic.wave(t * (if (i == 3) 1.65 else 2.19) + i)
                put(canvas,mask,light.x,light.y,light.w,light.h,.12+.76*pulse*pulse)
            } else if (i == 2) {
                val drift = kotlin.math.sin(phase * 1.13)
                put(canvas, mask, light.x + 6 * drift, light.y, light.w, light.h, .51 + .35 * kotlin.math.cos(phase * 2.26))
            } else {
                val power = .065 + .035 * CityLogic.wave(phase*1.43)
                put(canvas,mask,light.x,light.y,light.w,light.h,power*(1-sky.daylight*.7))
            }
        }
    }

    private fun plume(canvas:Canvas,t:Double,x:Double,y:Double,size:Double,seed:Double) {
        if (x < -170 || x > w+170) return
        for (i in 0 until 14) {
            val a = CityLogic.mod(t * .163 + i / 14.0 + seed * .07, 1.0)
            val wind = (if (report?.scene == "wind") 108 else 39) + 17 * kotlin.math.sin(t - a*6 + seed)
            val r = (7 + 30 * a) * size
            put(canvas, art.effect("glow"), x + wind*a*size-r, y-117*a*size-r,
                2*r, 2*r, .42*(1-a)*(1-a), 0xEAE4F6)
        }
    }

    private fun tiles(canvas: Canvas, scroll: Double, layer: String, variant: String, t: Double) {
        for (want in TileScheduler.wanted(pack, layer, variant, scroll, w)) {
            val e = want.entry
            val x = want.road.toDouble() * pack.tile + e.x - scroll
            if (x > w) continue
            // the bays' day / night swap: the other light's tile draws until this one is in
            val b = art.tile(e.file) ?: if (layer == "water") {
                pack.layer(layer, if (variant == "day") "night" else "day", CityLogic.tileAsset(want.road, pack.tiles))
                    ?.let { o -> art.tile(o.file) }
            } else null
            put(canvas, b, x, e.y, e.w, e.h)
            if (b != null) {
                val stem = e.file.substringAfterLast('/').substringBeforeLast('.')
                val index = stem.substringAfterLast('-').toIntOrNull() ?: continue
                val name = stem.substringBeforeLast('-') + "-" + index
                illuminate(canvas,name,t,x-e.x,0.0,pack.tile.toDouble(),1080.0,index)
            }
        }
    }

    /** street lamps' light: one in five flickers on its own 47 s loop; dark by day */
    private fun lamps(canvas: Canvas, t: Double, scroll: Double) {
        val night = 1 - sky.daylight
        if (night <= 0.003) return
        for (k in CityLogic.fl((scroll - 300) / 360)..CityLogic.fl((scroll + w + 300) / 360)) {
            val lamp = CityLogic.streetLamp(plan, k) ?: continue
            val shift = if (pack.season == null && "jet" in pack.sprites && CityLogic.mod(k*360.0,plan.lap) == 1080.0) 100 else 0
            val name = "lamp-${lamp.kind}"
            val lw = fxNum(name, "w", 0.0)
            put(
                canvas, art.effect(name), lamp.bulb + shift - lw / 2 - scroll, fxNum(name, "top", 0.0), lw, fxNum(name, "h", 0.0),
                night * CityLogic.lampPower(t, k, seed),
            )
        }
    }

    // ------------------------------------------------------------ landmarks that hold their place

    /** the lighthouse with its beam, the liner, the castle hill and the cove cabin */
    private fun landmarks(canvas: Canvas, t: Double, scroll: Double) {
        val di = CityLogic.fl(scroll / plan.spacing)
        for (i in di - 1..di + 1) {
            val d = CityLogic.district(plan, i)
            val xw = i * plan.spacing
            val (t0, t1) = CityLogic.onScreen(xw, plan.block, 0.0, plan, w)
            if (t < t0 - 1 || t >= t1) continue
            val x = xw - scroll
            when (d) {
                "beacon" -> lighthouse(canvas, t, CityLogic.bayAnchor(x, w))
                "cruise" -> sprite(landmark("harbor"))?.let { (sp, b) ->
                    val gx = CityLogic.bayAnchor(x, w)
                    val bob = 2*kotlin.math.sin(t*.53)
                    val winter = landmark("harbor") != "harbor"
                    val line = (if (winter) 726 else 738) + bob
                    put(canvas,b,gx-398,line-sp.h,sp.w,sp.h)
                    // Reflect narrow bands of the hull in the moving water.
                    for (n in 0 until 24) {
                        val shift = (3+n*.4)*kotlin.math.sin(t*1.37+n*2.8)
                        canvas.save()
                        canvas.clipRect((gx-398).toFloat(),(line+n*3).toFloat(),(gx+398).toFloat(),(line+n*3+3).toFloat())
                        canvas.translate(0f,(2*line).toFloat())
                        canvas.scale(1f,-1f)
                        put(canvas,b,gx-398+shift,line-sp.h,sp.w,sp.h,.36*(1-n/24.0))
                        canvas.restore()
                    }
                    illuminate(canvas,landmark("harbor"),t,gx-398,line-sp.h,sp.w,sp.h)
                    if (!winter) plume(canvas,t,gx-198,521+bob,.64,73.0)
                }
                "highway" -> {
                    sprite(landmark("castle"))?.let { (sp, b) ->
                        val gx = CityLogic.castleHill(x, plan.speed)
                        put(canvas, b, gx - sp.w / 2, sp.top, sp.w, sp.h)
                        illuminate(canvas,landmark("castle"),t,gx-695,sp.top,1390.0,1390.0*341/1738)
                    }
                    val gx = CityLogic.coveCabin(x, plan.speed)
                    val track = plan.rail.track
                    sprite(landmark("cove"))?.let { (sp, b) ->
                        put(canvas, b, gx - 192, track + 6 - sp.h, sp.w, sp.h)
                        illuminate(canvas,landmark("cove"),t,gx-192,track+6-sp.h,sp.w,sp.h)
                        plume(canvas,t,gx-39,track-203.0,.78,12.0)
                    }
                    put(canvas, art.effect("glow"), gx - 31, track - 194 - 31, 62.0, 62.0, 0.33, 0xFFB661)
                }
            }
        }
    }

    private fun waterLife(canvas: Canvas, t: Double, scroll: Double) {
        val first = CityLogic.fl(scroll / plan.spacing)
        for (i in first-1..first+1) {
            val zone = CityLogic.district(plan, i)
            val start = i*plan.spacing - scroll
            if (zone != "beacon" && zone != "cruise") continue
            if (start > w || start + plan.block < 0) continue
            for (k in 0..290) {
                val depth = CityLogic.hash(k+63.0)
                val u = start + 65 + CityLogic.mod(CityLogic.hash(k+17.0)*plan.block - t*(7+depth*17), plan.block-130)
                if (u < -80 || u > w+80) continue
                val phase = t*(.6 + depth) + k
                val y = 647 + depth*284 + 2*kotlin.math.sin(phase)
                val length = (10+depth*46)*(.6+.4*kotlin.math.cos(phase))
                rect(canvas,u,y,length,1+depth,0xFDEDC7,.15+.12*kotlin.math.sin(phase))
            }
        }
    }

    private fun lighthouse(canvas: Canvas, t: Double, gx: Double) {
        val bm = CityLogic.beam(t, plan)
        fun tower() {
            sprite(landmark("light"))?.let { (sp, b) ->
                val left = gx - (if (landmark("light") == "light") 134.0 else 96.5)
                put(canvas, b, left, 712 - sp.h, sp.w, sp.h)
                illuminate(canvas,landmark("light"),t,left,712-sp.h,sp.w,sp.h)
            }
        }
        if (bm.depth >= 0) tower()
        art.effect("beam")?.let { b ->
            canvas.save()
            canvas.translate(gx.toFloat(), 545f)
            canvas.rotate((bm.angle * 180 / PI).toFloat())
            canvas.scale((bm.length / 512).toFloat(), bm.spread.toFloat())
            dst.set(0f, -80f, 512f, 80f)
            paint.alpha = (bm.alpha.coerceIn(0.0, 1.0) * 255).toInt()
            paint.colorFilter = null
            canvas.drawBitmap(b, null, dst, paint)
            canvas.restore()
        }
        if (bm.depth < 0) tower()
        if (bm.depth > 0) {
            val alpha = minOf(1.0,bm.depth*3)
            put(canvas,art.effect("glow"),gx+bm.dx-134,bm.y-24,268.0,48.0,alpha*.75,0xFFE9AE)
            CityLogic.serpent(t,plan,seed,bm)?.let { event ->
                if (event.opacity > 0) sprite("serpent")?.let { (sp,b) ->
                    put(canvas,b,gx+event.x-sp.w/2,event.y+4+2*kotlin.math.sin(t*2)-sp.h,sp.w,sp.h,event.opacity)
                }
            }
        }
        put(canvas, art.effect("glow"), gx - 56, 545.0 - 56, 112.0, 112.0, 0.8, 0xFFEAB6)
    }

    /** the express on the arches, cut at its tunnels' bores */
    private fun train(canvas: Canvas, t: Double, scroll: Double) {
        val di = CityLogic.fl(scroll / plan.spacing)
        for (i in di - 1..di + 1) {
            if (CityLogic.district(plan, i) != "highway") continue
            val xw = i * plan.spacing
            val (t0, t1) = CityLogic.onScreen(xw, plan.block, 0.0, plan, w)
            if (t < t0 - 1 || t >= t1) continue
            val ex = CityLogic.express(t, xw, plan)
            val track = plan.rail.track
            val gx = ex.head - scroll
            canvas.save()
            canvas.clipRect((xw - scroll + 464).toFloat(), 0f, (xw - scroll + plan.block - 464).toFloat(), 949f)
            val drift = if (report?.scene == "wind") 43 else 12
            for (n in 22 downTo 0) {
                val birth = CityLogic.fl(t*4)-n
                val age = t-birth/4.0
                val emitted = ex.head+55+plan.rail.speed*age-xw
                if (emitted < 445 || emitted > plan.block-445) continue
                val u = gx+55+(plan.rail.speed+drift)*age
                val v = track-73-68*kotlin.math.ln1p(age*1.55)-age*6
                val r = 13+age*(12+CityLogic.hash(birth.toDouble())*7)
                put(canvas,art.effect("glow"),u-r,v-r,2*r,2*r,.68*(1-age/6),0xE1DEEB)
            }
            rect(canvas, gx + 320, track - 14, ex.coaches * 384.0, 5.0, 0x100D29)
            sprite(landmark("coach"))?.let { (sp, b) ->
                for (c in 0 until ex.coaches) {
                    put(canvas,b,gx+361+c*384,track-sp.h,sp.w,sp.h)
                    illuminate(canvas,landmark("coach"),t,gx+361+c*384,track-sp.h,sp.w,sp.h,c)
                }
            }
            sprite(landmark("engine"))?.let { (sp, b) ->
                put(canvas,b,gx,track-sp.h,sp.w,sp.h)
                illuminate(canvas,landmark("engine"),t,gx,track-sp.h,sp.w,sp.h)
            }
            put(canvas, art.effect("glow"), gx + 34 - 44, track - 59 - 44, 88.0, 88.0, 0.6, 0xFFCE70)
            canvas.restore()
        }
    }

    // ------------------------------------------------------------ the saucer and its cow

    private fun herd(canvas: Canvas, t: Double, scroll: Double) {
        val ev = pack.herd ?: return
        val n = plan.route.size
        val di = CityLogic.fl(scroll / plan.spacing)
        for (i in di - 1..di + 1) {
            if (CityLogic.mod(i.toDouble(), n.toDouble()).toInt() != ev.district) continue
            val xw = i * plan.spacing
            val u = xw + (ev.x - ev.district * plan.spacing) - scroll
            if (u <= -260 || u >= w + 260) continue
            val cow = sprite("cow-${ev.id}${if (ev.flip) "-m" else ""}")
            val a = CityLogic.herdAge(t, xw, plan, w)
            val pose = CityLogic.herdPose(a.coerceIn(-14.0, 14.0), t)
            // the roku's order: the cow, the tractor beam over it, the saucer, its glow
            cow?.let { (sp, bmp) ->
                canvas.save()
                canvas.rotate((-pose.cowRot * 180 / PI).toFloat(), u.toFloat(), (ev.y - sp.h / 2 + pose.cowDy).toFloat())
                put(canvas, bmp, u - sp.w / 2, ev.y - sp.h + pose.cowDy, sp.w, sp.h)
                canvas.restore()
            }
            if (!pose.shown) continue
            val b = u + pose.ufoDx
            val v = ev.y + pose.ufoDy
            put(canvas, art.effect("tractor"), b - 84, v, 168.0, 320 * max(0.01, (ev.y - v) / 320), pose.beam * 0.9)
            sprite("ufo")?.let { (sp, bmp) -> put(canvas, bmp, b - sp.w / 2, v + 8 - sp.h, sp.w, sp.h) }
            put(canvas, art.effect("glow"), b - 45, v - 45, 90.0, 90.0, 0.65, 0x77FFF0)
        }
    }

    // ------------------------------------------------------------ the street find, the marquee

    private var findLine = ""
    private var findLineAlpha = 0.0

    private fun find(canvas: Canvas, t: Double, scroll: Double) {
        findLineAlpha = 0.0
        val f = CityLogic.find(t, seed, plan, w) ?: return
        if (t < f.born || t >= f.born + f.duration) return
        val (sp, b) = sprite("find-${f.id}") ?: return
        val alpha = CityLogic.findAlpha(t - f.born, f.duration)
        put(canvas, b, f.xw - sp.w / 2 - scroll, f.y - sp.h, sp.w, sp.h, alpha)
        findLine = "Find: " + f.name
        findLineAlpha = alpha
        val other = CityLogic.find(t, seed, plan, w, second = true) ?: return
        val (piece, image) = sprite("find-" + other.id) ?: return
        put(canvas, image, other.xw - piece.w / 2 - scroll, other.y - piece.h, piece.w, piece.h, alpha)
        findLine += "  &  " + other.name
    }

    private fun marquee(canvas: Canvas, scroll: Double) {
        val title = marquee.ifBlank { continueTitle }
        if (title.isBlank()) return
        val di = CityLogic.fl(scroll / plan.spacing)
        for (i in di - 1..di + 1) {
            if (CityLogic.district(plan, i) != "downtown") continue
            val x = i * plan.spacing - scroll
            if (x + 1137 < 0 || x + 777 > w) continue
            val center = when(pack.season) {
                "christmas" -> 954.0
                "halloween" -> 965.0
                "thanksgiving", "fireworks" -> 959.0
                else -> 951.0
            }
            val top = when(pack.season) {
                "christmas" -> 771.0
                "halloween" -> 779.0
                "thanksgiving" -> 776.0
                "fireworks" -> 781.0
                else -> 768.0
            }
            if (pack.season == null && "letterboard" in pack.sprites) {
                val board = sprite("letterboard") ?: continue
                put(canvas, board.second,x+841,777.0,217.0,26.0)
                val label = android.text.TextUtils.ellipsize(title.uppercase(),android.text.TextPaint(marqueePaint),209f,android.text.TextUtils.TruncateAt.END)
                text(canvas,label.toString(),x+949,777.0,26.0,marqueePaint)
                continue
            }
            rect(canvas,x+center-112,top,224.0,30.0,0xFFF0C8)
            canvas.save()
            canvas.clipRect((x+center-112).toFloat(),top.toFloat(),(x+center+112).toFloat(),(top+30).toFloat())
            text(canvas,android.text.TextUtils.ellipsize(title,android.text.TextPaint(marqueePaint),216f,android.text.TextUtils.TruncateAt.END).toString(),x+center,top,30.0,marqueePaint)
            canvas.restore()
        }
    }

    /** a line centred vertically in a box at [y], [h] tall (the roku's vertAlign center) */
    private fun text(canvas: Canvas, s: String, x: Double, y: Double, h: Double, p: Paint) {
        val fm = p.fontMetrics
        val baseline = y + h / 2 - (fm.ascent + fm.descent) / 2
        canvas.drawText(s, x.toFloat(), baseline.toFloat(), p)
    }

    // ------------------------------------------------------------ things that pass overhead

    private fun skyPass(canvas: Canvas, t: Double) {
        val sp = CityLogic.skyPass(t, plan)
        if (sp.progress < 0 || sp.progress > 1) return
        if (sp.id == 0 && "jet" in pack.sprites) {
            val (jet,b) = sprite("jet") ?: return
            val (x,y) = CityLogic.skyAt(sp.id, sp.progress, t, w)
            canvas.save()
            canvas.rotate(-2f,x.toFloat(),y.toFloat())
            put(canvas,b,x-jet.ax,y+34-jet.ay,jet.w,jet.h,.86)
            canvas.restore()
            return
        }
        val (s, b) = sprite("sky-${sp.id}") ?: return
        val (x, y) = CityLogic.skyAt(sp.id, sp.progress, t, w)
        // the roku turns a sprite counter-clockwise; a canvas turns clockwise
        val rot = when (sp.id) {
            0 -> -0.035
            1 -> t * 0.08
            else -> 0.0
        }
        canvas.save()
        if (rot != 0.0) canvas.rotate((rot * 180 / PI).toFloat(), x.toFloat(), y.toFloat())
        put(canvas, b, x - s.w / 2, y - s.h / 2, s.w, s.h, 0.74)
        canvas.restore()
    }

    /** the geese, a V crossing high up */
    private fun flock(canvas: Canvas, t: Double) {
        val f = CityLogic.flock(t, seed)
        if (t < f.start || t > f.start + f.duration) return
        val bird = art.effect("bird") ?: return
        val gx = CityLogic.flockX(f, t, w)
        for (j in 0 until f.count) {
            val rank = (j + 1) / 2
            val dy = if (j % 2 == 1) 18 else -18
            val u = -rank * 38.0 * f.dir
            val wing = sprite("goose-" + (CityLogic.fl(t*8+j*.72) % 8))
            canvas.save()
            canvas.scale(f.dir.toFloat(), 1f, (gx + u).toFloat(), 0f)
            if (wing == null) put(canvas, bird, gx + u - 11, f.y + rank * dy - 4, 22.0, 8.0, 0.69)
            else put(canvas,wing.second,gx+u-wing.first.ax,f.y+rank*dy+34-wing.first.ay,wing.first.w,wing.first.h,.84)
            canvas.restore()
        }
    }

    /** the biplane towing SOUL CITY, or a flying car, or a balloon */
    private fun banner(canvas: Canvas, t: Double) {
        val bn = CityLogic.bannerPass(t, seed, plan)
        if (t < bn.start || t > bn.start + bn.duration) return
        val (gx, gy) = CityLogic.bannerAt(bn, t, w)
        canvas.save()
        canvas.translate(gx.toFloat(), gy.toFloat())
        if (bn.kind == "plane") {
            if ("aviator" in pack.sprites) {
                sprite("aviator")?.let { (sp,b) -> put(canvas,b,-sp.ax,48-sp.ay,sp.w,sp.h) }
            } else sprite("biplane")?.let { (sp, b) -> put(canvas, b, -sp.w / 2, 48 - sp.h, sp.w, sp.h) }
            // the streamer is drawn in group units: let it out past the scene's right edge check
            fill.color = 0xFFB53331.toInt(); canvas.drawRect(122f, -23f, 365f, 23f, fill)
            fill.color = 0xFFFFEDBF.toInt(); canvas.drawRect(122f, -19f, 365f, 19f, fill)
            val word = "SOUL CITY"
            for (k in word.indices) {
                if (word[k] == ' ') continue
                text(canvas, word[k].toString(), 122.0 + 19 + 25 * k, -21.0, 40.0, bannerPaint)
            }
        } else {
            val name = if (bn.kind == "car") "cameo-car" else "cameo-balloon"
            if (bn.kind == "car") canvas.rotate((0.09 * 180 / PI).toFloat())
            pack.sprites[name]?.let { sp ->
                art.sprite(sp.file)?.let { b ->
                    dst.set((-sp.w / 2).toFloat(), (-sp.h).toFloat(), (sp.w / 2).toFloat(), 0f)
                    paint.alpha = 255; paint.colorFilter = null
                    canvas.drawBitmap(b, null, dst, paint)
                }
            }
        }
        canvas.restore()
    }

    // ------------------------------------------------------------ traffic

    /** each lane's cars dealt to its slots exactly as the web deals them */
    private val vehicles = mutableMapOf<Long, String>()
    private val visible = mutableSetOf<Long>()
    private val reserved = mutableSetOf<String>()

    private val motion = plan.motion
    private val styles = when {
        "walk-47-0" in pack.sprites -> 48
        "walk-15-0" in pack.sprites -> 16
        else -> 6
    }

    private fun walker(canvas: Canvas, t: Double, x: Double, y: Double, id: Int, travel: CityMotion.Travel) {
        if (x < -40 || x > w + 40) return
        val style = Math.floorMod(id, styles)
        val frame = motion.pose(t, travel.pace, style)
        val prefix = "walk-$style-"
        val pose = animated(prefix, frame)
        for (i in 0..7) pack.sprites[prefix + i]?.let { art.sprite(it.file) }
        val (sp, b) = pose ?: return
        canvas.save()
        canvas.translate(x.toFloat(), y.toFloat())
        canvas.scale(travel.facing.toFloat(), 1f)
        put(canvas, b, -sp.ax, -sp.ay, sp.w, sp.h)
        canvas.restore()
    }

    private fun visitors(canvas: Canvas, t: Double, left: Double) {
        for ((index, guest) in pack.visitors.withIndex()) {
            val x = left + guest.position(t)
            if (x < -330 || x > w + 330) continue
            val prefix = guest.actor + "-"
            val frame = CityLogic.fl(t * 8 / guest.period + index) % 8
            val pose = animated(prefix,frame)
            for (i in 0..7) pack.sprites[prefix + i]?.let { art.sprite(it.file) }
            val (sp,b) = pose ?: continue
            canvas.save()
            canvas.translate(x.toFloat(),guest.height(t).toFloat())
            canvas.scale(guest.facing.toFloat(),1f)
            put(canvas,b,-sp.ax,-sp.ay,sp.w,sp.h)
            canvas.restore()
        }
    }

    private fun pedestrians(canvas: Canvas, t: Double, scroll: Double) {
        for (k in CityLogic.fl((scroll-360)/360)..CityLogic.fl((scroll+w+80)/360)) {
            val at = k * 360.0
            val zone = CityLogic.district(plan, CityLogic.fl(at / plan.spacing))
            if ((zone != "downtown" && zone != "neighborhood") || CityLogic.mod(at, plan.spacing) >= plan.block) continue
            val travel = motion.street(t, plan.speed, k, seed)
            val x = at - scroll + 61 + travel.offset
            walker(canvas,t,x,962.0,k+seed,travel)
            // Mirror each sprite about its own feet. Companions never swap world positions.
            if (k % 3 != 1) walker(canvas,t,x-27,965.0,k+seed+97,travel)
            if (zone == "downtown" && k % 2 == 0) walker(canvas,t,x+45,959.0,k+seed+173,travel)
        }
        for (section in CityLogic.fl(scroll/plan.spacing)-1..CityLogic.fl((scroll+w+2400)/plan.spacing)) {
            val left = section * plan.spacing - scroll
            val zone = CityLogic.district(plan, section)
            if (zone == "holiday") visitors(canvas,t,left)
            if (zone == "holiday" && pack.season == "fireworks") {
                for (i in 0..8) {
                    val p = motion.parade(t, plan.speed, i)
                    walker(canvas,t,left+p.offset,924.0+i%3*10,i,p)
                }
            }
            val path = when (zone) {
                "downtown" -> 117
                "valley" -> if (pack.season == null) 228 else continue
                "cruise" -> 1490
                else -> continue
            }
            val start = left + plan.block + path
            if (start < -460 || start > w + 70) continue
            val slot = if (pack.season == null) section else section - Math.floorDiv(section+2,7)
            val p = motion.sidewalk(t, slot*8.0,415.0,plan.speed+motion.pathPace)
            walker(canvas,t,start+p.offset,958.0,slot,p)
            walker(canvas,t,start+p.offset-23,957.0,slot+4,p)
        }
    }

    private fun streetLife(canvas: Canvas, t: Double, scroll: Double) {
        val bikeX = CityLogic.mod(t*83,5400.0)-100
        if (bikeX < w+80) sprite("bike-" + (CityLogic.fl(t*5.5)%8))?.let { (sp,b) ->
            put(canvas,b,bikeX-sp.ax,969-sp.ay,sp.w,sp.h)
        }
        val district = CityLogic.fl(scroll / plan.spacing)
        for (i in district-1..district+1) {
            val zone = CityLogic.district(plan,i)
            val x = i*plan.spacing-scroll
            if (zone == "downtown" && pack.season == null && x < w && x > -1800) {
                for (n in 0..22) {
                    val r = 8+4*kotlin.math.sin(t*3-n*.94)
                    put(canvas,art.effect("glow"),x+736+n*19.4-r,815-r,r*2,r*2,.62,0xFFAC47)
                }
                put(canvas,art.effect("glow"),x+1460,730.0,240.0,92.0,.32+.12*kotlin.math.sin(t*3),0xFF4AF6)
            }
            if (zone == "neighborhood" && pack.season == null && x > -650 && x < w) {
                for (door in listOf(true,false)) {
                    val phase = if (door) CityLogic.mod(t,23.0)-11 else CityLogic.mod(t,37.0)-18
                    val open = CityLogic.ease(if (door) (4-kotlin.math.abs(phase))/1.25 else (9-kotlin.math.abs(phase))/4)
                    if (open == 0.0) continue
                    val key = (if (door) "door-" else "garage-") + CityLogic.fl(open*7+.5)
                    sprite(key)?.let { (sp,b) ->
                        put(canvas,b,x+(if (door) 530 else 227),951-sp.h,sp.w,sp.h)
                    }
                }
            }
            if (zone != "highway") continue
            for (n in 0..2) {
                val a = t*motion.gullRate+n*.43
                val u = x+plan.block+1190+motion.gullRadius*kotlin.math.sin(a)
                if (u < -60 || u > w+60) continue
                sprite("gull-" + (CityLogic.fl(t*9+n*1.2)%8))?.let { (sp,b) ->
                    canvas.save()
                    canvas.scale(motion.gullFacing(a, plan.speed).toFloat(), 1f, u.toFloat(), 0f)
                    put(canvas,b,u-sp.ax,516+48*kotlin.math.cos(2*a)+n*24-sp.ay,sp.w,sp.h)
                    canvas.restore()
                }
            }
        }
        val start = CityLogic.fl((scroll - 300) / plan.lap)
        for (lap in start..CityLogic.fl((scroll + w + 300) / plan.lap)) {
            for (vent in pack.vents) {
                val x = lap * plan.lap + vent.x - scroll
                plume(canvas,t,x,vent.y,vent.scale,vent.x)
            }
        }
        if (!pack.sprites.containsKey("walk-0-0")) return
        pedestrians(canvas, t, scroll)
        if (pack.season == "christmas" && report?.scene != "snow" && report?.scene != "rain") {
            val center = 4 * plan.spacing + plan.block / 2
            val delta = CityLogic.mod(scroll + w/2 - center + plan.lap/2,plan.lap)-plan.lap/2
            val fade = motion.winterSnow(delta,w)
            if (fade > 0) for (i in 0 until 225) {
                val z = .28 + .72 * CityLogic.hash(i+102.0)
                val u = CityLogic.mod(CityLogic.hash(i+501.0)*w - t*31*z + 17*kotlin.math.sin(t*.65+i), w)
                val v = CityLogic.mod(CityLogic.hash(i+941.0)*1100+t*(24+71*z),1100.0)-10
                fill.color = Color.WHITE
                fill.alpha = (fade * (62 + 145*z)).toInt()
                canvas.drawCircle(u.toFloat(),v.toFloat(),(3.3*z).toFloat(),fill)
            }
        }
    }

    private fun traffic(canvas: Canvas, t: Double) {
        visible.clear()
        reserved.clear()
        reserved.addAll(vehicles.values)
        for ((li, lane) in plan.lanes.withIndex()) {
            val dir = if (lane.speed < 0) -1 else 1
            val travel = t * lane.speed
            val groundY = 1080 - lane.groundOffset
            val g = CityLogic.trafficGroups(lane, t, w)
            for (gi in g.first..g.last) {
                val xs = CityLogic.trafficGroup(gi, lane, seed)
                for (s in 0..3) {
                    val sx = xs[s] + travel
                    if (sx <= -340 || sx >= w + 340) continue
                    val slot = gi * 4 + s
                    val key = slot.toLong() * 2 + li
                    visible.add(key)
                    val model = vehicles.getOrPut(key) {
                        val regular = CityLogic.vehicle(slot, dir, seed, li)
                        val local = CityLogic.localCar(plan,slot,li,seed,pack.season)
                        var chosen = if (local != null && local in pack.sprites && !regular.contains("visitors")) local else regular
                        for (attempt in 1..64) {
                            if (chosen.substringAfter("car-$li-") !in reserved) break
                            chosen = CityLogic.vehicle(slot+attempt,dir,seed,li)
                        }
                        chosen.substringAfter("car-$li-").also { reserved.add(it) }
                    }
                    val base = "car-$li-$model"
                    val name = if (pack.season == "christmas" && "winter-$base" in pack.sprites) "winter-$base" else base
                    val (sp, b) = sprite(name) ?: continue
                    val bump = kotlin.math.sin((sx+t*plan.speed)*.048)
                    put(canvas, b, sx - sp.ax, groundY - sp.ay - .7*bump, sp.w, sp.h)
                    val nose = if (dir > 0) sx + sp.w - sp.ax else sx - sp.ax
                    val power = (.25+.08*bump)*(1-.84*sky.daylight)
                    put(canvas,art.effect("glow"),nose-dir*38-48,groundY-10,96.0,17.0,power,0xFFE5B1)
                }
            }
        }
        vehicles.keys.retainAll(visible)
    }

    // ------------------------------------------------------------ the hud

    private fun hud(canvas: Canvas) {
        if (findLineAlpha > 0.003) {
            findPaint.alpha = (findLineAlpha * 255).toInt()
            text(canvas, findLine, 48.0, 44.0, 44.0, findPaint)
        }
        // the time is read once a second, not every frame
        val sec = System.currentTimeMillis() / 1000
        if (sec != clockSecond) {
            clockSecond = sec
            val c = Calendar.getInstance()
            clockText = CityLogic.clockText(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), h24)
        }
        text(canvas, clockText, w - 48, 36.0, 56.0, clockPaint)
    }
}
