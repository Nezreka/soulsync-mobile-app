package net.ssync.player.desktop

import kotlin.math.sqrt
import kotlin.random.Random

/**
 * pipes that grow through a dark room, a turn on every beat. with the bass they
 * grow fast. when it's full it melts away and starts over.
 */
class Pipes(w: Int, h: Int, seed: Int = 5) : OldScreen(w, h) {
    private val r = Random(seed)
    private val deep = FloatArray(w * h)
    private val taken = HashSet<Int>()

    // a wide glass gets a wide room, a tall one a tall room
    private val across = (UP * w / h).coerceIn(3, 9)
    private val up = (UP * h / w).coerceIn(UP, 9)
    private val full = 26 * maxOf(across, up) + 60
    private val heads = ArrayList<Head>()
    private var made = 0
    private var hue = 0
    private var melting = 0f

    private class Head(var x: Int, var y: Int, var z: Int, var d: Int, val colour: Int) {
        var gone = 0f
        var drawn = 0f
    }

    init {
        empty()
    }

    private fun empty() {
        px.fill(BLACK)
        deep.fill(Float.MAX_VALUE)
        taken.clear()
        heads.clear()
        made = 0
        melting = 0f
    }

    private fun key(x: Int, y: Int, z: Int) = (x + 50) * 10_000 + (y + 50) * 100 + z

    private fun open(x: Int, y: Int, z: Int) = x in -across..across && y in -up..up && z in 0..DEEP && key(x, y, z) !in taken

    override fun step(sound: OldSound, dt: Float): Boolean {
        if (melting > 0f) {
            // a handful of dots more goes dark every frame
            melting -= dt
            repeat((w * h * dt * 3.2f).toInt()) { px[r.nextInt(px.size)] = BLACK }
            if (melting <= 0f) empty()
            return true
        }
        while (heads.size < 3) start() ?: break
        if (heads.isEmpty() || made > full) {
            melting = 1.5f
            return true
        }
        val by = dt * (2.2f + sound.bass * 11f + sound.loud * 3f)
        for (head in heads.toList()) grow(head, by, sound.beat)
        return true
    }

    private fun start(): Head? {
        repeat(40) {
            val x = r.nextInt(-across, across + 1)
            val y = r.nextInt(-up, up + 1)
            val z = r.nextInt(0, DEEP + 1)
            val d = r.nextInt(6)
            if (open(x, y, z) && open(x + DX[d], y + DY[d], z + DZ[d])) {
                taken += key(x, y, z)
                taken += key(x + DX[d], y + DY[d], z + DZ[d])
                val head = Head(x, y, z, d, colours[hue++ % colours.size])
                ball(x.toFloat(), y.toFloat(), z.toFloat(), JOINT, head.colour)
                heads += head
                return head
            }
        }
        return null
    }

    private fun grow(head: Head, by: Float, turn: Boolean) {
        head.gone += by
        while (head.drawn < minOf(head.gone, 1f)) {
            val t = head.drawn
            ball(head.x + DX[head.d] * t, head.y + DY[head.d] * t, head.z + DZ[head.d] * t, THICK, head.colour)
            head.drawn += THICK / 6f
        }
        if (head.gone < 1f) return
        head.gone = (head.gone - 1f).coerceAtMost(0.5f)
        head.drawn = 0f
        head.x += DX[head.d]
        head.y += DY[head.d]
        head.z += DZ[head.d]
        made++
        val ways = (0 until 6).filter { open(head.x + DX[it], head.y + DY[it], head.z + DZ[it]) }
        if (ways.isEmpty()) {
            ball(head.x.toFloat(), head.y.toFloat(), head.z.toFloat(), JOINT, head.colour)
            heads -= head
            return
        }
        val straight = head.d in ways && !turn && r.nextInt(4) != 0
        val next = if (straight) head.d else ways.filter { it != head.d }.ifEmpty { ways }.let { it[r.nextInt(it.size)] }
        if (next != head.d) ball(head.x.toFloat(), head.y.toFloat(), head.z.toFloat(), JOINT, head.colour)
        head.d = next
        taken += key(head.x + DX[next], head.y + DY[next], head.z + DZ[next])
    }

    /** a pipe is balls, one close behind the other: what's nearer covers what's behind it by itself */
    private fun ball(x: Float, y: Float, z: Float, size: Float, colour: Int) {
        val far = z + AWAY
        val f = minOf(w / (2f * (across + 0.4f)), h / (2f * (up + 0.4f))) * AWAY
        val cx = w / 2f + x * f / far
        val cy = h / 2f + y * f / far
        val rad = size * f / far
        for (sy in (cy - rad).toInt()..(cy + rad).toInt()) for (sx in (cx - rad).toInt()..(cx + rad).toInt()) {
            if (sx !in 0 until w || sy !in 0 until h) continue
            val nx = (sx + 0.5f - cx) / rad
            val ny = (sy + 0.5f - cy) / rad
            val rest = 1f - nx * nx - ny * ny
            if (rest <= 0f) continue
            val nz = sqrt(rest)
            val d = far - nz * size
            val i = sy * w + sx
            if (d >= deep[i]) continue
            deep[i] = d
            val light = (-nx * 0.45f - ny * 0.6f + nz * 0.66f).coerceAtLeast(0f)
            val shine = light * light * light * light * light * light * light * light
            val fog = 1f - z / DEEP * 0.45f
            val k = (0.2f + light * 0.8f) * fog
            fun one(s: Int) = ((colour shr s and 255) * k + 190 * shine * fog).toInt().coerceIn(0, 255) shl s
            px[i] = BLACK or one(16) or one(8) or one(0)
        }
    }

    private companion object {
        const val UP = 4
        const val DEEP = 7
        const val AWAY = 9f
        const val THICK = 0.2f
        const val JOINT = 0.32f
        val DX = intArrayOf(1, -1, 0, 0, 0, 0)
        val DY = intArrayOf(0, 0, 1, -1, 0, 0)
        val DZ = intArrayOf(0, 0, 0, 0, 1, -1)
    }
}

/** the covers of the queue, flying out of the dark and past you */
class FlyingCovers(w: Int, h: Int, seed: Int = 3) : OldScreen(w, h) {
    private val r = Random(seed)
    private class One(var x: Float, var y: Float, var z: Float, var what: Int)

    private var count = 0
    private val all = List(22) { One(0f, 0f, 0f, 0).also { o -> put(o, (it + 1) / 22f) } }
    private var speed = 0.1f

    private fun put(o: One, z: Float) {
        // not straight at you: one that fills the glass hides the rest
        do {
            o.x = r.nextFloat() * 2 - 1
            o.y = r.nextFloat() * 2 - 1
        } while (o.x * o.x + o.y * o.y < 0.2f)
        // as wide and as high as the glass, or half of them pass over it
        o.x *= 0.75f * w / maxOf(w, h)
        o.y *= 0.75f * h / maxOf(w, h)
        o.z = z
        o.what = count++
    }

    override fun step(sound: OldSound, dt: Float): Boolean {
        val to = 0.1f + sound.bass * 0.5f + sound.loud * 0.2f
        speed += (to - speed) * (dt * if (to > speed) 8f else 2f).coerceIn(0f, 1f)
        if (sound.beat) speed += 0.18f
        px.fill(BLACK)
        val half = maxOf(w, h) / 2f
        for (o in all) {
            o.z -= dt * speed
            if (o.z < 0.09f) put(o, 1f)
        }
        for (o in all.sortedByDescending { it.z }) {
            val cx = w / 2f + o.x / o.z * half * 0.9f
            val cy = h / 2f + o.y / o.z * half * 0.9f
            val size = (half * 0.17f / o.z).toInt()
            if (size < 2 || cx + size < 0 || cy + size < 0 || cx - size >= w || cy - size >= h) continue
            val k = ((1.05f - o.z) * 2.4f).coerceIn(0f, 1f)
            val p = pictures.takeIf { it.isNotEmpty() }?.let { it[o.what % it.size] }
            val side = size * 2
            for (yy in 0 until side) for (xx in 0 until side) {
                val edge = xx == 0 || yy == 0 || xx == side - 1 || yy == side - 1
                val c = if (edge) 0xFFE8E8E8.toInt() else p?.let { it.px[yy * it.h / side * it.w + xx * it.w / side] } ?: colours[o.what % colours.size]
                dot(cx.toInt() - size + xx, cy.toInt() - size + yy, dim(c, k))
            }
        }
        return true
    }
}
