package net.ssync.app.player.city

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * soul city's bitmaps. the street's tiles are held exactly as the scheduler
 * says (loaded ahead, let go of behind); the cast is kept by last use under
 * a byte budget; the effects (sky washes, glows, hills, lamps) come with
 * the app, as on the roku. pack files go through the app's pinned client
 * (its disk cache keeps them, so the next start draws at once) and are
 * decoded off the drawing thread straight into the gpu's own memory
 * (hardware bitmaps): a frame never waits on a decode or an upload.
 *
 * every file is asked for with the pack's [version]. when the server serves
 * another pack now (409), or a file's shape disagrees with its box in
 * [boxes], the art is of a pack this city wasn't laid out from: nothing of
 * it is drawn, [onStale] hears the version the server serves (null when it
 * didn't say) and the city starts over on the new pack
 */
class CityArt(
    private val client: OkHttpClient,
    private val serverUrl: String,
    val scale: String,
    private val version: String,
    private val assets: AssetManager,
    private val boxes: Map<String, Pair<Double, Double>> = emptyMap(),
    private val onStale: (String?) -> Unit = {},
) {
    private val pool = Executors.newFixedThreadPool(2) { r -> Thread(r, "city-art").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val closed = AtomicBoolean(false)
    /** the server serves another pack: nothing more is asked for */
    private val stale = AtomicBoolean(false)

    private val tiles = ConcurrentHashMap<String, Bitmap>()
    private val tilesWanted = ConcurrentHashMap.newKeySet<String>()
    private val loading = ConcurrentHashMap.newKeySet<String>()
    private val failed = ConcurrentHashMap<String, Long>()

    // the cast, by last use
    private val sprites = object : LinkedHashMap<String, Bitmap>(64, 0.75f, true) {}
    private var spriteBytes = 0L
    private val spriteBudget = if (scale == "fhd") 24L shl 20 else 12L shl 20

    // written by the art thread, read by the drawing thread
    private val effects = ConcurrentHashMap<String, Bitmap>()
    @Volatile var effectsReady = false
        private set

    /**
     * the app's own effects (assets/city) and their sizes (effects.json),
     * decoded on the art thread, never the main one; [then] gets effects.json
     */
    fun loadEffects(names: List<String>, then: (String) -> Unit) {
        val queued = SafeExecutor.submit(pool) {
            for (n in names) {
                if (closed.get()) return@submit
                runCatching {
                    assets.open("city/$n.png").use { decode(it.readBytes()) }
                }.getOrNull()?.let { effects[n] = it }
            }
            val json = runCatching { assets.open("city/effects.json").bufferedReader().use { it.readText() } }.getOrDefault("{}")
            then(json)
            effectsReady = true
        }
        if (!queued) effectsReady = true
    }

    fun effect(name: String): Bitmap? = effects[name]

    // ------------------------------------------------------------ the street's tiles

    /**
     * hold these tiles (loaded or loading). the ones no longer wanted are let
     * go of only once every wanted one is in, so the street never shows a
     * hole while its next tile (or the bays' day / night swap) loads
     */
    fun holdTiles(files: Collection<String>) {
        val want = files.toSet()
        tilesWanted.addAll(want)
        for (f in files) if (!tiles.containsKey(f)) request(f, tile = true)
        val drop = TileScheduler.toDrop(tiles.keys.toSet(), want) { tiles.containsKey(it) || failedRecently(it) }
        if (drop.isEmpty() && tilesWanted.size == want.size) return
        tilesWanted.retainAll(want + tiles.keys.filter { it !in drop })
        for (k in drop) tiles.remove(k)
    }

    fun tile(file: String): Bitmap? = tiles[file]

    /** every tile asked for is in (the first screen fades in on a whole street) */
    fun tilesReady(files: Collection<String>): Boolean = files.all { tiles.containsKey(it) || failedRecently(it) }

    // ------------------------------------------------------------ the cast

    /** a sprite, or null while it loads (asked for here) */
    fun sprite(file: String): Bitmap? {
        synchronized(sprites) { sprites[file] }?.let { return it }
        request(file, tile = false)
        return null
    }

    private fun failedRecently(file: String): Boolean {
        val at = failed[file] ?: return false
        return System.nanoTime() - at < 30_000_000_000L
    }

    private fun request(file: String, tile: Boolean) {
        if (closed.get() || stale.get() || failedRecently(file) || !loading.add(file)) return
        // the pool may be shut down between that check and this (close() on
        // the main thread): never let that throw on the drawing thread
        val queued = SafeExecutor.submit(pool) {
            try {
                if (closed.get() || (tile && file !in tilesWanted)) return@submit
                val bmp = fetch(file)
                if (bmp == null) {
                    failed[file] = System.nanoTime()
                    return@submit
                }
                if (closed.get()) return@submit
                if (tile) {
                    if (file in tilesWanted) tiles[file] = bmp
                } else {
                    synchronized(sprites) {
                        sprites[file] = bmp
                        spriteBytes += bytesOf(bmp)
                        val it = sprites.entries.iterator()
                        while (spriteBytes > spriteBudget && sprites.size > 1 && it.hasNext()) {
                            val e = it.next()
                            if (e.key == file) continue
                            spriteBytes -= bytesOf(e.value)
                            it.remove()
                        }
                    }
                }
            } catch (e: Exception) {
                failed[file] = System.nanoTime()
                Log.w(TAG, "couldn't load $file: ${e.message}")
            } finally {
                loading.remove(file)
            }
        }
        if (!queued) loading.remove(file)
    }

    private fun fetch(file: String): Bitmap? {
        val req = Request.Builder().url(CityPack.artUrl(serverUrl, scale, file, version)).get().build()
        val bmp = client.newCall(req).execute().use { res ->
            if (PackFreshness.staleAnswer(res.code)) {
                staleNow(file, PackFreshness.servedVersion(runCatching { res.body?.string() }.getOrNull()))
                return null
            }
            if (!res.isSuccessful) return null
            decode(res.body?.bytes() ?: return null)
        } ?: return null
        val box = boxes[file] ?: return bmp
        if (PackFreshness.shapeAgrees(bmp.width, bmp.height, box.first, box.second)) return bmp
        // another pack's image (an older server, a cache): never drawn in this box
        bmp.recycle()
        staleNow(file, null)
        return null
    }

    private fun staleNow(file: String, served: String?) {
        Log.i(TAG, "$file isn't pack $version's (the server has ${served ?: "another"}): reading city.json again")
        if (served != null) stale.set(true)
        onStale(served)
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) inPreferredConfig = Bitmap.Config.HARDWARE
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            ?: BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    /** what it holds now, for the log: (tiles, tile bytes, sprites, sprite bytes) */
    fun held(): String {
        val tb = tiles.values.sumOf { bytesOf(it) }
        val (sn, sb) = synchronized(sprites) { sprites.size to spriteBytes }
        val eb = effects.values.sumOf { bytesOf(it) }
        return "tiles ${tiles.size} ${tb shr 20} MB, cast $sn ${sb shr 20} MB, effects ${eb shr 20} MB"
    }

    fun close() {
        closed.set(true)
        pool.shutdownNow()
        tiles.clear()
        tilesWanted.clear()
        synchronized(sprites) { sprites.clear(); spriteBytes = 0 }
        effects.clear()
    }

    companion object {
        const val TAG = "SoulCity"

        /** the effects that ship in assets/city (from soulsync-roku images/city) */
        val EFFECTS = listOf(
            "fade", "stars", "wash-base", "wash-day", "wash-cloud", "sun", "moon", "glow",
            "hill-0", "hill-1", "hill-2", "lamp-0", "lamp-1", "lamp-2", "beam", "tractor", "bird",
        )

        private fun bytesOf(b: Bitmap): Long = b.width.toLong() * b.height * 4
    }
}
