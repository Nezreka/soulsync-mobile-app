package net.ssync.player.desktop

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/**
 * a walk through a brick maze that never ends, with the covers of your queue
 * on its walls. it walks faster with the bass, and the light jumps on a beat.
 */
class Maze(w: Int, h: Int, private val seed: Int = 11) : OldScreen(w, h) {
    private val r = Random(seed)

    /** true: a wall. odd places are the paths' */
    internal val walls = Array(SIDE) { BooleanArray(SIDE) { true } }.also(::dig)

    internal var cx = 1
    internal var cy = 1
    private var dir = (0..3).first { free(1 + DX[it], 1 + DY[it]) }
    private var angle = dir * QUARTER
    private var turnTo = angle
    private var gone = 0f
    private var lit = CALM

    internal val x: Float get() = cx + 0.5f + DX[dir] * gone
    internal val y: Float get() = cy + 0.5f + DY[dir] * gone

    private fun free(x: Int, y: Int) = x in 0 until SIDE && y in 0 until SIDE && !walls[y][x]

    private fun dig(m: Array<BooleanArray>) {
        val way = ArrayDeque<Pair<Int, Int>>()
        way.add(1 to 1)
        m[1][1] = false
        while (way.isNotEmpty()) {
            val (x, y) = way.last()
            val next = (0..3).filter { x + 2 * DX[it] in 1 until SIDE - 1 && y + 2 * DY[it] in 1 until SIDE - 1 && m[y + 2 * DY[it]][x + 2 * DX[it]] }
            if (next.isEmpty()) {
                way.removeLast()
                continue
            }
            val d = next[r.nextInt(next.size)]
            m[y + DY[d]][x + DX[d]] = false
            m[y + 2 * DY[d]][x + 2 * DX[d]] = false
            way.add(x + 2 * DX[d] to y + 2 * DY[d])
        }
        // a few holes more, or it walks back out of every dead end
        repeat(SIDE * 2) {
            val x = 1 + r.nextInt(SIDE - 2)
            val y = 1 + r.nextInt(SIDE - 2)
            if ((x + y) % 2 == 1) m[y][x] = false
        }
    }

    override fun step(sound: OldSound, dt: Float): Boolean {
        if (sound.beat) lit = 1.35f
        lit += (CALM - lit) * (dt * 5f).coerceAtMost(1f)
        val pace = 1.15f + sound.bass * 2.2f
        if (abs(turnTo - angle) > 0.001f) {
            val by = dt * pace * 2.1f
            angle = if (turnTo > angle) minOf(turnTo, angle + by) else maxOf(turnTo, angle - by)
        } else {
            gone += dt * pace
            if (gone >= 1f) {
                gone -= 1f
                cx += DX[dir]
                cy += DY[dir]
                choose()
            }
        }
        draw()
        return true
    }

    private fun choose() {
        val back = (dir + 2) % 4
        val ways = (0..3).filter { it != back && free(cx + DX[it], cy + DY[it]) }
        val next = if (ways.isEmpty()) back else ways[r.nextInt(ways.size)]
        if (next == dir) return
        gone = 0f
        val quarters = when ((next - dir + 4) % 4) { 1 -> 1; 3 -> -1; else -> 2 }
        dir = next
        turnTo = (Math.round(turnTo / QUARTER) + quarters) * QUARTER
    }

    private fun draw() {
        val dx = cos(angle)
        val dy = sin(angle)
        val planeX = -dy * WIDE
        val planeY = dx * WIDE
        val tall = w / (2f * WIDE)   // a cell is as high as it's wide
        val half = h / 2f
        val px0 = x
        val py0 = y
        for (sy in 0 until h) {
            val below = sy + 0.5f - half
            if (abs(below) < 0.5f) continue
            val dist = tall * 0.5f / abs(below)
            val shade = fog(dist)
            val floor = below > 0
            var fx = px0 + dist * (dx - planeX)
            var fy = py0 + dist * (dy - planeY)
            val sx = dist * 2 * planeX / w
            val sy2 = dist * 2 * planeY / w
            val row = sy * w
            for (sxx in 0 until w) {
                val u = ((fx - floor(fx)) * TEX).toInt() and (TEX - 1)
                val v = ((fy - floor(fy)) * TEX).toInt() and (TEX - 1)
                px[row + sxx] = dim(if (floor) WOOD[v * TEX + u] else CEILING[v * TEX + u], shade)
                fx += sx
                fy += sy2
            }
        }
        for (sx in 0 until w) {
            val cam = 2f * (sx + 0.5f) / w - 1f
            val rx = dx + planeX * cam
            val ry = dy + planeY * cam
            var mx = floor(px0).toInt()
            var my = floor(py0).toInt()
            val ddx = if (rx == 0f) 1e9f else abs(1f / rx)
            val ddy = if (ry == 0f) 1e9f else abs(1f / ry)
            val stepX = if (rx < 0) -1 else 1
            val stepY = if (ry < 0) -1 else 1
            var sideX = if (rx < 0) (px0 - mx) * ddx else (mx + 1f - px0) * ddx
            var sideY = if (ry < 0) (py0 - my) * ddy else (my + 1f - py0) * ddy
            var sideways = false
            var n = 0
            while (n++ < 64) {
                if (sideX < sideY) { sideX += ddx; mx += stepX; sideways = false } else { sideY += ddy; my += stepY; sideways = true }
                if (!free(mx, my)) break
            }
            val dist = (if (sideways) sideY - ddy else sideX - ddx).coerceAtLeast(0.05f)
            val hit = if (sideways) px0 + dist * rx else py0 + dist * ry
            val u = hit - floor(hit)
            val high = tall / dist
            val top = half - high / 2
            val picture = pictureOn(mx, my, if (sideways) (if (stepY < 0) 0 else 2) else (if (stepX < 0) 1 else 3))
            val shade = fog(dist) * if (sideways) 0.8f else 1f
            // read the right way round from every side
            val across = if ((sideways && ry < 0) || (!sideways && rx > 0)) u else 1f - u
            for (sy in top.toInt().coerceAtLeast(0) until minOf(h, (top + high).toInt() + 1)) {
                val v = (sy + 0.5f - top) / high
                if (v < 0f || v >= 1f) continue
                px[sy * w + sx] = dim(picture?.let { framed(it, across, v) } ?: BRICK[(v * TEX).toInt() * TEX + (across * TEX).toInt().coerceIn(0, TEX - 1)], shade)
            }
        }
    }

    private fun fog(dist: Float) = (lit / (1f + dist * dist * 0.055f)).coerceAtMost(1.15f)

    private fun pictureOn(x: Int, y: Int, side: Int): OldPicture? {
        if (pictures.isEmpty()) return null
        val n = (x * 7349 + y * 9151 + side * 3571 + seed) and 0x7fffffff
        return if (n % 3 != 0) null else pictures[n / 3 % pictures.size]
    }

    /** null: beside the picture, so the bricks show */
    private fun framed(p: OldPicture, u: Float, v: Float): Int? {
        val a = (u - 0.2f) / 0.6f
        val b = (v - 0.18f) / 0.6f
        if (a < -0.06f || b < -0.06f || a >= 1.06f || b >= 1.06f) return null
        if (a < 0f || b < 0f || a >= 1f || b >= 1f) return if (a < -0.03f || b < -0.03f) 0xFFE8C060.toInt() else 0xFF9A6E22.toInt()
        return p.px[(b * p.h).toInt() * p.w + (a * p.w).toInt()]
    }

    internal companion object {
        const val SIDE = 21
        const val TEX = 32
        private const val CALM = 0.88f
        private const val WIDE = 0.72f
        private const val QUARTER = (PI / 2).toFloat()
        private val DX = intArrayOf(1, 0, -1, 0)
        private val DY = intArrayOf(0, 1, 0, -1)

        private fun texture(by: (Int, Int, Random) -> Int) = Random(3).let { r -> IntArray(TEX * TEX) { by(it % TEX, it / TEX, r) } }

        private fun near(c: Int, r: Random, by: Int): Int {
            val n = r.nextInt(-by, by + 1)
            fun one(s: Int) = ((c shr s and 255) + n).coerceIn(0, 255) shl s
            return 0xFF000000.toInt() or one(16) or one(8) or one(0)
        }

        private val BRICK = texture { x, y, r ->
            val row = y / 8
            val at = (x + if (row % 2 == 0) 0 else 8) % 16
            if (y % 8 == 0 || at == 0) near(0xB8B0A4, r, 8)
            else near(if ((row * 5 + (x + if (row % 2 == 0) 0 else 8) / 16 % 2 * 3) % 4 == 0) 0x9C2A1C else 0xB43824, r, 12) }
        private val WOOD = texture { x, y, r -> if (x % 8 == 0) 0xFF3E2410.toInt() else if ((y + x / 8 * 13) % TEX == 0) 0xFF4A2C14.toInt() else near(if (x / 8 % 2 == 0) 0x8A5A2C else 0x7A4C22, r, 9) }
        private val CEILING = texture { x, y, r -> if (x % 16 == 0 || y % 16 == 0) 0xFF8E9298.toInt() else near(0xC4C8CC, r, 16) }
    }
}
