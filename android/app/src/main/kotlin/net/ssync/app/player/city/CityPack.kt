package net.ssync.app.player.city

import org.json.JSONObject

/**
 * soul city's art pack: the still street baked from the web's own renderer
 * into 1080 px tiles (a lap is 36), the cast cut at the size the web draws
 * it, at 1:1 ("fhd") and 2/3 ("hd"), and the city's mood as a wav. the
 * roku draws from the same pack, so the two look the same.
 *
 * where it comes from lives here and nowhere else: the server serves it
 * from [PATH] (city.json indexes it). how the pack reaches a server may
 * change (a pack built in CI, shipped in the image or downloaded with a
 * release); the app only needs this layout under one base url.
 */
data class CityPack(
    /** the pack's version: a hash of what it's made from, so it changes only when the city does */
    val version: String,
    val tile: Int,
    val tiles: Int,
    val seed: Int,
    val plan: CityLogic.Plan,
    /** "world-night-3" / "water-day-12" -> the tile's file and its box in its slot */
    val layers: Map<String, Entry>,
    /** "car-0-fleet-3", "ufo", ... -> the sprite's file, its drawn size, its anchor */
    val sprites: Map<String, Sprite>,
    val herd: Herd?,
    /** the pack's ambient pad, relative to [PATH] */
    val audio: String?,
    val season: String? = null,
    val vents: List<Vent> = emptyList(),
    val visitors: List<Visitor> = emptyList(),
    val accents: List<Accent> = emptyList(),
) {
    /** Sample the web artwork's path without allocating a pose for every frame. */
    class Accent(
        val plane: String, val zone: String, val sprite: String, val night: Boolean,
        val x: Double, val y: Double, val width: Double, val height: Double,
        private val period: Double, private val phase: Double, private val frames: DoubleArray,
    ) {
        fun position(t: Double) = CityLogic.mod(t / period + phase, 1.0) * 24
        fun sample(position: Double, channel: Int): Double {
            val i = CityLogic.fl(position).coerceIn(0, 23)
            val index = i * 3 + channel
            return frames[index] + (position - i) * (frames[index + 3] - frames[index])
        }
    }

    data class Visitor(
        val actor: String, val x: Double, val y: Double, val span: Double,
        val speed: Double, val phase: Double, val facing: Int, val period: Double,
    ) {
        fun position(t: Double) = if (span <= 0) x else x + facing * CityLogic.mod(t * speed + phase, span)
        fun height(t: Double) = y + when (actor) {
            "ghost" -> 42.0
            "balloon", "sleigh" -> 24.0
            else -> 0.0
        } * kotlin.math.sin(t * 2 * kotlin.math.PI / period + phase)
    }

    data class Vent(val x: Double, val y: Double, val scale: Double)
    data class Entry(val file: String, val x: Double, val y: Double, val w: Double, val h: Double)
    data class Sprite(
        val file: String, val w: Double, val h: Double, val ax: Double = 0.0, val ay: Double = 0.0, val top: Double = 0.0,
        val lit: Lit? = null,
    ) {
        /** what to draw of a light mask whose whole box is here: only its lit part, or null when nothing in it is lit */
        fun light(x: Double, y: Double, width: Double, height: Double): Light? {
            val l = lit ?: return Light(file, x, y, width, height)
            if (l.file.isEmpty() || l.w <= 0 || l.h <= 0) return null
            return Light(l.file, x + l.x * width, y + l.y * height, l.w * width, l.h * height)
        }
    }

    /**
     * the part of a light mask with any light in it, in its own file, placed as
     * fractions of the whole mask. a mask covers its whole tile and is nearly
     * all empty: whole ones took 10 MB of a scene's art (a pack from before
     * these were cut has none)
     */
    data class Lit(val file: String, val x: Double, val y: Double, val w: Double, val h: Double)
    data class Light(val file: String, val x: Double, val y: Double, val w: Double, val h: Double)
    data class Herd(val x: Double, val y: Double, val id: Int, val flip: Boolean, val district: Int)

    fun layer(layer: String, variant: String, i: Int): Entry? = layers["$layer-$variant-$i"]

    companion object {
        /** the pack's place on the server */
        const val PATH = "/static/screensaver/roku/"

        fun base(serverUrl: String): String = serverUrl.trimEnd('/') + PATH
        fun indexUrl(serverUrl: String): String = base(serverUrl) + "city.json"

        /**
         * a file of the pack at one scale ("fhd" / "hd"). the urls never change
         * between versions and the art is cached an hour, so the version rides
         * along: a city that changed is never drawn with the last one's tiles
         */
        fun artUrl(serverUrl: String, scale: String, file: String, version: String = ""): String =
            base(serverUrl) + scale + "/" + file + if (version.isBlank()) "" else "?v=" + java.net.URLEncoder.encode(version, "UTF-8")

        /** the pad's own folder in the app's cache (not the http cache) */
        const val PAD_DIR = "soulcity-pad"

        /** where the pad of pack [version] is kept: a folder per version, so a changed city never plays the last one's */
        fun padFile(dir: java.io.File, version: String, audio: String): java.io.File {
            val v = version.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64).ifBlank { "unversioned" }
            return java.io.File(java.io.File(dir, v), audio.substringAfterLast('/').ifBlank { "city-pad.wav" })
        }

        /** lets go of every other version's pad */
        fun prunePads(dir: java.io.File, keep: java.io.File) {
            val keepDir = keep.parentFile ?: return
            dir.listFiles()?.forEach { if (it != keepDir) it.deleteRecursively() }
        }

        /** city.json's layout this app reads (the server's roku_pack.PACK_FORMAT) */
        const val FORMAT = 1
        /** the pad, with the pack's version along for the same reason as [artUrl] */
        fun audioUrl(serverUrl: String, file: String, version: String = ""): String =
            base(serverUrl) + file + if (version.isBlank()) "" else "?v=" + java.net.URLEncoder.encode(version, "UTF-8")

        /** city.json, or null when it isn't a pack this app can draw (another format: the web view draws instead) */
        fun parse(json: String, date: java.util.Calendar = java.util.Calendar.getInstance()): CityPack? = runCatching {
            val o = JSONObject(json)
            // `format` is the layout; a pack from before it was written says version 1
            val format = if (o.has("format")) o.optInt("format", -1) else o.optInt("version", -1)
            if (format != FORMAT) return null
            val version = o.opt("version")?.toString().orEmpty()
            val p = o.getJSONObject("plan")
            val defaults = CityLogic.Plan()
            val lanesJson = p.optJSONArray("lanes")
            val lanes = if (lanesJson == null) defaults.lanes else (0 until lanesJson.length()).map { i ->
                val l = lanesJson.getJSONObject(i)
                CityLogic.Lane(l.getDouble("width"), l.getDouble("groundOffset"), l.getDouble("speed"), l.getDouble("spacing"))
            }
            val rail = p.optJSONObject("railway")?.let {
                CityLogic.Rail(it.getDouble("track"), it.getDouble("speed"), it.getDouble("interval"))
            } ?: defaults.rail
            val routeJson = p.optJSONArray("route")
            val findJson = p.optJSONArray("find")
            val motion = p.optJSONObject("motion")?.let { cfg ->
                val d = defaults.motion
                fun read(name: String, fallback: Double) = cfg.optDouble(name, fallback)
                    .takeIf { it.isFinite() && it > 0 } ?: fallback
                CityMotion(
                    walkMin = read("walkMin", d.walkMin),
                    walkSpread = read("walkSpread", d.walkSpread),
                    pathPace = read("pathPace", d.pathPace),
                    paradeSlow = read("paradeSlow", d.paradeSlow),
                    paradeFast = read("paradeFast", d.paradeFast),
                    gullRadius = read("gullRadius", d.gullRadius),
                    gullRate = read("gullRate", d.gullRate),
                    roomStep = read("roomStep", d.roomStep),
                    roomMin = read("roomMin", d.roomMin),
                    roomMax = maxOf(read("roomMin", d.roomMin), read("roomMax", d.roomMax)),
                )
            } ?: defaults.motion
            val plan = CityLogic.Plan(
                motion = motion,
                route = routeJson?.let { r -> (0 until r.length()).map { r.getString(it) } } ?: defaults.route,
                spacing = p.optDouble("block", defaults.spacing),
                buffer = p.optDouble("buffer", defaults.buffer),
                speed = p.optDouble("speed", defaults.speed),
                lanes = lanes,
                findPeriod = p.optDouble("findPeriod", defaults.findPeriod),
                findStart = p.optDouble("findStart", defaults.findStart),
                findDuration = p.optDouble("findDuration", defaults.findDuration),
                beaconPeriod = p.optDouble("beaconPeriod", defaults.beaconPeriod),
                find = findJson?.let { f -> (0 until f.length()).map { f.getString(it) } } ?: emptyList(),
                rail = rail,
            )
            val layers = HashMap<String, Entry>()
            val la = o.getJSONArray("layers")
            for (i in 0 until la.length()) {
                val e = la.getJSONObject(i)
                layers["${e.getString("layer")}-${e.getString("variant")}-${e.getInt("i")}"] =
                    Entry(e.getString("file"), e.getDouble("x"), e.getDouble("y"), e.getDouble("w"), e.getDouble("h"))
            }
            val sprites = HashMap<String, Sprite>()
            val so = o.getJSONObject("sprites")
            for (key in so.keys()) {
                val s = so.getJSONObject(key)
                sprites[key] = Sprite(
                    s.getString("file"), s.getDouble("w"), s.getDouble("h"),
                    s.optDouble("ax", 0.0), s.optDouble("ay", 0.0), s.optDouble("top", 0.0),
                    s.optJSONObject("lit")?.let {
                        Lit(it.optString("file"), it.optDouble("x", 0.0), it.optDouble("y", 0.0), it.optDouble("w", 0.0), it.optDouble("h", 0.0))
                    },
                )
            }
            val herd = o.optJSONObject("events")?.optJSONObject("herd")?.let {
                Herd(it.getDouble("x"), it.getDouble("y"), it.getInt("id"), it.optBoolean("flip", false), it.getInt("district"))
            }
            val tile = o.getInt("tile")
            val tiles = o.getInt("tiles")
            if (tile <= 0 || tiles <= 0 || plan.route.isEmpty()) return null
            // A season is an optional complete route. Never mix an incomplete
            // edition with the old plan: the rail and cruise would be one stop off.
            val candidate = CityLogic.season(date.get(java.util.Calendar.MONTH) + 1,
                date.get(java.util.Calendar.DAY_OF_MONTH), date.get(java.util.Calendar.DAY_OF_WEEK) - 1)
            val count = plan.spacing.toInt() / tile
            val season = candidate?.takeIf { name ->
                plan.route.size == 6 && count > 0 && tiles == 6 * count &&
                    o.optJSONObject("seasons")?.optInt(name) == tiles + count &&
                    (0 until tiles + count).all { layers.containsKey("world-$name-$it") }
            }
            val raw = o.optJSONObject("chimneys")?.optJSONArray(season ?: "normal")
            val vents = List(raw?.length() ?: 0) { i ->
                val a = raw!!.getJSONArray(i)
                Vent(a.getDouble(0), a.getDouble(1), a.getDouble(2))
            }
            val selected = if (season == null) plan else plan.copy(
                route = plan.route.toMutableList().apply { add(4, "holiday") })
            val entries = if (season == null) layers else buildMap {
                for (i in 0 until tiles + count) {
                    put("world-night-$i", layers.getValue("world-$season-$i"))
                    val original = when {
                        i < 4 * count -> i
                        i < 5 * count -> continue
                        else -> i - count
                    }
                    for (light in listOf("night", "day"))
                        layers["water-$light-$original"]?.let { put("water-$light-$i", it) }
                }
            }
            val guests = season?.let { o.optJSONObject("visitors")?.optJSONArray(it) }
            val visitors = buildList {
                if (guests != null) for (i in 0 until guests.length()) {
                    val v = guests.optJSONObject(i) ?: continue
                    val actor = v.optString("actor")
                    val period = v.optDouble("period",0.0)
                    if (period <= 0 || (0..7).any { "$actor-$it" !in sprites }) continue
                    add(Visitor(actor,v.getDouble("x"),v.getDouble("y"),v.getDouble("span"),
                        v.getDouble("speed"),v.getDouble("phase"),v.getInt("facing"),period))
                }
            }
            val paths = o.optJSONArray("motion")
            val accents = buildList {
                if (paths != null) for (i in 0 until paths.length()) {
                    val path = paths.optJSONObject(i) ?: continue
                    if (path.optBoolean("winter") && season != "christmas") continue
                    val sprite = "emit-motion-" + path.optString("ink")
                    val frames = path.optJSONArray("frames") ?: continue
                    if (sprite !in sprites || frames.length() != 25 || path.optDouble("period",0.0) <= 0) continue
                    add(Accent(path.getString("plane"),path.getString("zone"),sprite,path.optBoolean("night"),
                        path.getDouble("x"),path.getDouble("y"),path.getDouble("width"),path.getDouble("height"),
                        path.getDouble("period"),path.getDouble("phase"),
                        DoubleArray(75) { j -> frames.getJSONArray(j / 3).getDouble(j % 3) }))
                }
            }
            CityPack(version, tile, if (season == null) tiles else tiles + count,
                o.optInt("seed", 7), selected, entries, sprites, herd,
                o.optString("audio").takeIf { it.startsWith("audio/") && !it.contains("..") }, season, vents, visitors, accents)
        }.getOrNull()
    }
}

/**
 * which screensaver draws: soul city natively when it's the scene and the
 * server has the pack, else the server's own page in a web view (the other
 * scenes, an older server). "Any" is the web's first scene, the city.
 */
object SaverPath {
    enum class Path { NATIVE, WEB, WAIT }
    enum class Pack { UNKNOWN, PRESENT, ABSENT }

    /** the saved scene as the server offers it now: Sea and Voyage became
     *  Toybox (the server opens it for them), and a scene it no longer has is Any */
    fun offered(saved: String?, ids: List<String>): String? = when {
        saved in ids -> saved
        (saved == "sea" || saved == "voyage") && "toybox" in ids -> "toybox"
        else -> null
    }

    fun wantsCity(sceneId: String?): Boolean = sceneId == null || sceneId == "city"

    /**
     * what's known of a server's pack: [known] it was asked, [present] it had
     * one, asked [ageMs] ago, to be asked again after [retryMs]
     */
    fun packState(known: Boolean, present: Boolean, ageMs: Long, retryMs: Long): Pack = when {
        !known || ageMs >= retryMs -> Pack.UNKNOWN
        present -> Pack.PRESENT
        else -> Pack.ABSENT
    }

    fun choose(sceneId: String?, pack: Pack): Path = when {
        !wantsCity(sceneId) -> Path.WEB
        pack == Pack.PRESENT -> Path.NATIVE
        pack == Pack.ABSENT -> Path.WEB
        else -> Path.WAIT
    }
}

/**
 * the street's tile scheduler: which baked tiles to hold at a moment. every
 * tile on screen plus one tile of road ahead (it loads ~30 s before it
 * shows), nothing behind: at most [maxHeld] per layer (4 on a 1920 scene).
 */
object TileScheduler {
    /** the most tiles a layer holds for a scene [width] wide */
    fun maxHeld(width: Double, tile: Int): Int = kotlin.math.ceil((width + tile) / tile).toInt() + 1

    data class Want(val road: Int, val key: String, val entry: CityPack.Entry)

    /**
     * which held tiles to let go of: those no longer wanted, but only once
     * every wanted tile is [loaded] (until then the old ones still draw)
     */
    fun toDrop(held: Set<String>, wanted: Set<String>, loaded: (String) -> Boolean): Set<String> {
        if (!wanted.all(loaded)) return emptySet()
        return held - wanted
    }

    /** the tiles of [layer] ("world" or "water") that should be held at [scroll] */
    fun wanted(pack: CityPack, layer: String, variant: String, scroll: Double, width: Double): List<Want> {
        val win = CityLogic.tileWindow(scroll, width, pack.tile, pack.tile.toDouble())
        val out = ArrayList<Want>(win.last - win.first + 1)
        for (k in win.first..win.last) {
            val a = CityLogic.tileAsset(k, pack.tiles)
            val e = pack.layer(layer, variant, a) ?: continue
            out += Want(k, "$layer-$variant-$a", e)
        }
        return out
    }
}

/**
 * art of one pack never drawn in another pack's boxes. the server answers a
 * file asked for with another pack's version 409 {status: stale, version}
 * (an older server 200s whatever it has now); a decoded image whose shape
 * disagrees with its box is the same mistake seen from this side. either
 * way the city reads city.json again and starts over on the new pack
 */
object PackFreshness {
    private val VERSION = Regex(""""version"\s*:\s*"([^"]+)"""")

    /** the server serves another pack than the one asked for */
    fun staleAnswer(code: Int): Boolean = code == 409 || code == 410

    /** the version a stale answer says the server serves, when it says */
    fun servedVersion(body: String?): String? = body?.let { VERSION.find(it)?.groupValues?.get(1) }

    /**
     * a [bw] x [bh] image fits a [w] x [h] box: their shapes agree within 1%,
     * plus the half pixel each side rounds to in a 2/3 ("hd") cut
     */
    fun shapeAgrees(bw: Int, bh: Int, w: Double, h: Double): Boolean {
        if (bw <= 0 || bh <= 0 || w <= 0.0 || h <= 0.0) return true
        val want = w / h
        return kotlin.math.abs(bw.toDouble() / bh - want) <= want * (0.01 + 0.6 / bw + 0.6 / bh)
    }

    /** every file of the pack and its box (a file two entries draw at different shapes is left out) */
    fun boxes(pack: CityPack): Map<String, Pair<Double, Double>> {
        val out = HashMap<String, Pair<Double, Double>>()
        val mixed = HashSet<String>()
        fun put(file: String, w: Double, h: Double) {
            val had = out.putIfAbsent(file, w to h) ?: return
            if (!shapeAgrees(Math.round(had.first).toInt().coerceAtLeast(1), Math.round(had.second).toInt().coerceAtLeast(1), w, h)) mixed += file
        }
        for (e in pack.layers.values) put(e.file, e.w, e.h)
        for (s in pack.sprites.values) {
            put(s.file, s.w, s.h)
            s.light(0.0, 0.0, s.w, s.h)?.takeIf { it.file != s.file }?.let { put(it.file, it.w, it.h) }
        }
        for (f in mixed) out.remove(f)
        return out
    }
}

/** a task for a pool that may have been shut down: false instead of RejectedExecutionException */
object SafeExecutor {
    fun submit(pool: java.util.concurrent.Executor, task: () -> Unit): Boolean = try {
        pool.execute(task)
        true
    } catch (e: java.util.concurrent.RejectedExecutionException) {
        false
    }
}

/**
 * the pad's hold on the speaker. it asks for it as a passing sound that may
 * be ducked: anything else that wants the speaker gets it, the pad ducks or
 * pauses meanwhile, and a lasting loss (music started elsewhere) stops it
 * for the rest of the show
 */
object PadFocus {
    data class State(val held: Boolean = false, val paused: Boolean = false, val ducked: Boolean = false, val lost: Boolean = false)

    fun onChange(s: State, change: Int): State = when (change) {
        android.media.AudioManager.AUDIOFOCUS_GAIN -> s.copy(held = true, paused = false, ducked = false)
        android.media.AudioManager.AUDIOFOCUS_LOSS -> s.copy(lost = true)
        android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> s.copy(paused = true)
        android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> s.copy(ducked = true)
        else -> s
    }

    /** the pad sounds only while the saver is in sight and it holds the speaker */
    fun plays(s: State, visible: Boolean): Boolean = visible && s.held && !s.paused && !s.lost

    fun volume(s: State): Float = if (s.ducked) 0.2f else 1f
}
