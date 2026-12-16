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
 */
class CityArt(
    private val client: OkHttpClient,
    private val serverUrl: String,
    val scale: String,
    private val version: String,
    private val assets: AssetManager,
) {
    private val pool = Executors.newFixedThreadPool(2) { r -> Thread(r, "city-art").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val closed = AtomicBoolean(false)

    private val tiles = ConcurrentHashMap<String, Bitmap>()
    private val tilesWanted = ConcurrentHashMap.newKeySet<String>()
    private val loading = ConcurrentHashMap.newKeySet<String>()
    private val failed = ConcurrentHashMap<String, Long>()

    // the cast, by last use
    private val sprites = object : LinkedHashMap<String, Bitmap>(64, 0.75f, true) {}
    private var spriteBytes = 0L
    private val spriteBudget = if (scale == "fhd") 24L shl 20 else 12L shl 20

    private val effects = HashMap<String, Bitmap>()

    /** the app's own effects (assets/city), loaded once at the start */
    fun loadEffects(names: List<String>) {
        for (n in names) {
            runCatching {
                assets.open("city/$n.png").use { decode(it.readBytes()) }
            }.getOrNull()?.let { effects[n] = it }
        }
    }

    fun effect(name: String): Bitmap? = effects[name]

    // ------------------------------------------------------------ the street's tiles

    /** hold exactly these tiles (file -> loaded or loading); drop the rest */
    fun holdTiles(files: Collection<String>) {
        tilesWanted.retainAll(files.toSet())
        tilesWanted.addAll(files)
        val drop = tiles.keys.filter { it !in tilesWanted }
        for (k in drop) tiles.remove(k)
        for (f in files) if (!tiles.containsKey(f)) request(f, tile = true)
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
        if (closed.get() || failedRecently(file) || !loading.add(file)) return
        pool.execute {
            try {
                if (closed.get() || (tile && file !in tilesWanted)) return@execute
                val bmp = fetch(file)
                if (bmp == null) {
                    failed[file] = System.nanoTime()
                    return@execute
                }
                if (closed.get()) return@execute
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
    }

    private fun fetch(file: String): Bitmap? {
        val req = Request.Builder().url(CityPack.artUrl(serverUrl, scale, file, version)).get().build()
        return client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return null
            decode(res.body?.bytes() ?: return null)
        }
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
