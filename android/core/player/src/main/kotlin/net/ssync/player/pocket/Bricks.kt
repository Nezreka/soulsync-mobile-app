package net.ssync.player.pocket

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random
import net.ssync.player.desktop.OldScreen
import net.ssync.player.desktop.OldSound

/** the game these players came with: the wheel moves the bat, and the bricks light up on the beat */
class Bricks(w: Int, h: Int, seed: Int = 9) : OldScreen(w, h) {
    enum class State { READY, PLAYING, OVER }

    var state = State.READY; private set
    var score = 0; private set
    var lives = LIVES; private set
    var level = 1; private set

    /** what the ball touched since it was asked last: a tick for the thumb */
    var hits = 0

    private val r = Random(seed)
    private val rows = 5
    private val across = 8
    private val wall = BooleanArray(rows * across) { true }
    private val brickW = w.toFloat() / across
    private val brickH = (h * 0.34f / rows).coerceAtLeast(3f)
    private val top = h * 0.1f
    private val batW = w * 0.2f
    private val batY = h - 6f
    private val size = (w / 60f).coerceIn(1.5f, 4f)
    internal var bat = w / 2f
    internal var x = 0f
    internal var y = 0f
    private var dx = 0f
    private var dy = 0f
    private var glow = 0f

    init {
        serve()
    }

    private fun serve() {
        state = State.READY
        dx = 0f
        dy = 0f
    }

    fun turn(steps: Int) {
        bat = (bat + steps * w * 0.045f).coerceIn(batW / 2, w - batW / 2)
    }

    /** serves the ball, and starts over once it's all gone */
    fun press() {
        if (state == State.PLAYING) return
        if (state == State.OVER) {
            score = 0
            lives = LIVES
            level = 1
            wall.fill(true)
            serve()
            return
        }
        val pace = h * (0.62f + 0.07f * (level - 1).coerceAtMost(8))
        dx = pace * (0.35f + r.nextFloat() * 0.3f) * if (r.nextBoolean()) 1 else -1
        dy = -pace
        state = State.PLAYING
    }

    override fun step(sound: OldSound, dt: Float): Boolean {
        glow = if (sound.beat) 1f else (glow - dt * 3.5f).coerceAtLeast(0f)
        if (state == State.PLAYING) {
            // small steps, or it goes through a brick
            var left = dt.coerceAtMost(0.1f)
            val one = size * 0.8f / hypot(dx, dy)
            while (left > 0f && state == State.PLAYING) {
                go(minOf(left, one))
                left -= one
            }
        } else {
            x = bat
            y = batY - size - 2
        }
        draw()
        return true
    }

    private fun go(dt: Float) {
        x += dx * dt
        y += dy * dt
        if (x < size && dx < 0 || x > w - size && dx > 0) { dx = -dx; hits++ }
        if (y < size && dy < 0) { dy = -dy; hits++ }
        if (dy > 0 && y + size >= batY && y < batY + 4 && abs(x - bat) <= batW / 2 + size) {
            // where it lands on the bat is where it goes, nearly: the same way twice and the last brick never falls
            val pace = hypot(dx, dy)
            val to = ((x - bat) / (batW / 2) + (r.nextFloat() - 0.5f) * 0.3f).coerceIn(-1f, 1f) * 0.8f
            dx = pace * to
            dy = -kotlin.math.sqrt(pace * pace - dx * dx)
            hits++
        }
        if (y > h + size * 2) {
            lives--
            if (lives <= 0) state = State.OVER else serve()
            return
        }
        val row = ((y - top) / brickH).toInt()
        val col = (x / brickW).toInt()
        if (y < top || row !in 0 until rows || col !in 0 until across || !wall[row * across + col]) return
        wall[row * across + col] = false
        score += (rows - row) * 10
        hits++
        // from the side or from above and below: whichever edge is nearer
        val inX = minOf(x - col * brickW, (col + 1) * brickW - x)
        val inY = minOf(y - top - row * brickH, top + (row + 1) * brickH - y)
        if (inX < inY) dx = -dx else dy = -dy
        if (wall.none { it }) {
            level++
            wall.fill(true)
            serve()
        }
    }

    private fun draw() {
        px.fill(BLACK)
        for (row in 0 until rows) for (col in 0 until across) if (wall[row * across + col]) {
            val c = dim(colours[row % colours.size], 0.72f + glow * 0.28f)
            val x0 = (col * brickW).toInt() + 1
            val y0 = (top + row * brickH).toInt()
            box(x0, y0, ((col + 1) * brickW).toInt() - x0 - 1, brickH.toInt() - 1, c)
        }
        box((bat - batW / 2).toInt(), batY.toInt(), batW.toInt(), 3, WHITE)
        if (state != State.OVER) box((x - size).toInt(), (y - size).toInt(), (size * 2).toInt(), (size * 2).toInt(), WHITE)
    }

    private companion object {
        const val LIVES = 3
        const val WHITE = -1
    }
}
