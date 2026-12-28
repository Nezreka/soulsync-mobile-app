package net.ssync.player.classic

import java.text.Normalizer

/** a piece of a sheet */
class Piece(val sheet: Sheet, val x: Int, val y: Int, val w: Int, val h: Int)

/** where a piece goes on the 275 x 116 player, and what's under a finger there */
class Spot(val x: Int, val y: Int, val w: Int, val h: Int) {
    /** a finger is bigger than a mouse: a little around it counts too */
    fun holds(px: Float, py: Float, room: Float = 0f) = px >= x - room && px < x + w + room && py >= y - room && py < y + h + room
    fun away(px: Float, py: Float): Float {
        val dx = maxOf(x - px, px - (x + w), 0f)
        val dy = maxOf(y - py, py - (y + h), 0f)
        return dx * dx + dy * dy
    }
}

/** everything on it that can be pressed */
enum class Key(val spot: Spot, val up: Piece, val down: Piece, val label: String) {
    PREVIOUS(Spot(16, 88, 23, 18), Piece(Sheet.BUTTONS, 0, 0, 23, 18), Piece(Sheet.BUTTONS, 0, 18, 23, 18), "Previous"),
    PLAY(Spot(39, 88, 23, 18), Piece(Sheet.BUTTONS, 23, 0, 23, 18), Piece(Sheet.BUTTONS, 23, 18, 23, 18), "Play"),
    PAUSE(Spot(62, 88, 23, 18), Piece(Sheet.BUTTONS, 46, 0, 23, 18), Piece(Sheet.BUTTONS, 46, 18, 23, 18), "Pause"),
    STOP(Spot(85, 88, 23, 18), Piece(Sheet.BUTTONS, 69, 0, 23, 18), Piece(Sheet.BUTTONS, 69, 18, 23, 18), "Stop"),
    NEXT(Spot(108, 88, 22, 18), Piece(Sheet.BUTTONS, 92, 0, 22, 18), Piece(Sheet.BUTTONS, 92, 18, 22, 18), "Next"),
    OPEN(Spot(136, 89, 22, 16), Piece(Sheet.BUTTONS, 114, 0, 22, 16), Piece(Sheet.BUTTONS, 114, 16, 22, 16), "Pick a skin"),
    MENU(Spot(6, 3, 9, 9), Piece(Sheet.TITLE, 0, 0, 9, 9), Piece(Sheet.TITLE, 0, 9, 9, 9), "More"),
    SMALL(Spot(244, 3, 9, 9), Piece(Sheet.TITLE, 9, 0, 9, 9), Piece(Sheet.TITLE, 9, 9, 9, 9), "Close the player"),
    SHADE(Spot(254, 3, 9, 9), Piece(Sheet.TITLE, 0, 18, 9, 9), Piece(Sheet.TITLE, 9, 18, 9, 9), "The whole screen for the visuals"),
    CLOSE(Spot(264, 3, 9, 9), Piece(Sheet.TITLE, 18, 0, 9, 9), Piece(Sheet.TITLE, 18, 9, 9, 9), "Leave the classic player"),
    ABOUT(Spot(253, 91, 13, 15), Piece(Sheet.MAIN, 253, 91, 13, 15), Piece(Sheet.MAIN, 253, 91, 13, 15), "Pick a skin"),
}

/** a switch: four pictures, off and on, let go and held */
enum class Toggle(val spot: Spot, val off: Piece, val offDown: Piece, val on: Piece, val onDown: Piece, val label: String) {
    SHUFFLE(
        Spot(164, 89, 47, 15), Piece(Sheet.SWITCHES, 28, 0, 47, 15), Piece(Sheet.SWITCHES, 28, 15, 47, 15),
        Piece(Sheet.SWITCHES, 28, 30, 47, 15), Piece(Sheet.SWITCHES, 28, 45, 47, 15), "Shuffle",
    ),
    REPEAT(
        Spot(210, 89, 28, 15), Piece(Sheet.SWITCHES, 0, 0, 28, 15), Piece(Sheet.SWITCHES, 0, 15, 28, 15),
        Piece(Sheet.SWITCHES, 0, 30, 28, 15), Piece(Sheet.SWITCHES, 0, 45, 28, 15), "Repeat",
    ),
    EQUALIZER(
        Spot(219, 58, 23, 12), Piece(Sheet.SWITCHES, 0, 61, 23, 12), Piece(Sheet.SWITCHES, 46, 61, 23, 12),
        Piece(Sheet.SWITCHES, 0, 73, 23, 12), Piece(Sheet.SWITCHES, 46, 73, 23, 12), "Equalizer",
    ),
    QUEUE(
        Spot(242, 58, 23, 12), Piece(Sheet.SWITCHES, 23, 61, 23, 12), Piece(Sheet.SWITCHES, 69, 61, 23, 12),
        Piece(Sheet.SWITCHES, 23, 73, 23, 12), Piece(Sheet.SWITCHES, 69, 73, 23, 12), "Queue",
    ),
}

object ClassicMap {
    const val WIDTH = 275
    const val HEIGHT = 116

    val BODY = Piece(Sheet.MAIN, 0, 0, WIDTH, HEIGHT)
    val TITLE = Piece(Sheet.TITLE, 27, 0, WIDTH, 14)
    val STRIP = Piece(Sheet.TITLE, 304, 0, 8, 43)
    val STRIP_AT = Spot(10, 22, 8, 43)

    val STATE_AT = Spot(26, 28, 9, 9)
    val PLAYING = Piece(Sheet.STATE, 0, 0, 9, 9)
    val PAUSED = Piece(Sheet.STATE, 9, 0, 9, 9)
    val STOPPED = Piece(Sheet.STATE, 18, 0, 9, 9)

    val SCREEN = Spot(24, 43, 76, 16)
    val NAME = Spot(111, 27, 154, 6)
    val KBPS = Spot(111, 43, 15, 6)
    val KHZ = Spot(156, 43, 10, 6)
    val MONO_AT = Spot(212, 41, 27, 12)
    val STEREO_AT = Spot(239, 41, 29, 12)
    fun mono(on: Boolean) = Piece(Sheet.CHANNELS, 29, if (on) 0 else 12, 27, 12)
    fun stereo(on: Boolean) = Piece(Sheet.CHANNELS, 0, if (on) 0 else 12, 29, 12)

    /** the clock: a minus for what's left, two digits for minutes, two for seconds. the newer sheet has a whole minus */
    val MINUS_AT = Spot(38, 32, 5, 1)
    val MINUS = Piece(Sheet.NUMBERS, 20, 6, 5, 1)
    val MINUS_EX_AT = Spot(38, 26, 9, 13)
    val MINUS_EX = Piece(Sheet.NUMBERS, 99, 0, 9, 13)
    val DIGITS = listOf(Spot(48, 26, 9, 13), Spot(60, 26, 9, 13), Spot(78, 26, 9, 13), Spot(90, 26, 9, 13))
    val CLOCK = Spot(36, 26, 63, 13)
    fun digit(n: Int) = Piece(Sheet.NUMBERS, n * 9, 0, 9, 13)

    /** the song's length, and the piece of rail you hold */
    val PLACE = Spot(16, 72, 248, 10)
    const val PLACE_GRIP = 29
    val PLACE_RAIL = Piece(Sheet.PLACE, 0, 0, 248, 10)
    fun placeGrip(held: Boolean) = Piece(Sheet.PLACE, if (held) 278 else 248, 0, PLACE_GRIP, 10)

    val VOLUME = Spot(107, 57, 68, 13)
    val BALANCE = Spot(177, 57, 38, 13)
    const val GRIP = 14

    /** 28 pictures under each other, from quiet to loud */
    fun volumeRail(at: Float) = Piece(Sheet.VOLUME, 0, step(at) * 15, 68, 13)
    fun volumeGrip(held: Boolean) = Piece(Sheet.VOLUME, if (held) 0 else 15, 422, GRIP, 11)

    /** the same for left and right: the middle is the first picture, both ends the last */
    fun balanceRail(at: Float) = Piece(Sheet.BALANCE, 9, step(kotlin.math.abs(at)) * 15, 38, 13)
    fun balanceGrip(held: Boolean) = Piece(Sheet.BALANCE, if (held) 0 else 15, 422, GRIP, 11)

    private fun step(at: Float) = (at.coerceIn(0f, 1f) * 27f + 0.5f).toInt()

    /** how far along a rail a finger is, with the grip's middle under it */
    fun along(rail: Spot, grip: Int, px: Float): Float = ((px - rail.x - grip / 2f) / (rail.w - grip)).coerceIn(0f, 1f)

    /** and the other way: where the grip goes */
    fun gripAt(rail: Spot, grip: Int, at: Float): Int = rail.x + ((rail.w - grip) * at.coerceIn(0f, 1f) + 0.5f).toInt()

    /** what a finger means: the nearest thing it's on or close to */
    fun <T> under(all: List<Pair<T, Spot>>, x: Float, y: Float, room: Float = 5f): T? =
        all.filter { it.second.holds(x, y, room) }.minByOrNull { it.second.away(x, y) }?.first
}

/** the skin's own small letters, 5 x 6 each */
object ClassicText {
    const val W = 5
    const val H = 6
    private val PLACES: Map<Char, Pair<Int, Int>> = buildMap {
        ('a'..'z').forEachIndexed { i, c -> put(c, i to 0) }
        put('"', 26 to 0); put('@', 27 to 0); put(' ', 30 to 0)
        ('0'..'9').forEachIndexed { i, c -> put(c, i to 1) }
        "….:()-'!_+\\/[]^&%,=$#".forEachIndexed { i, c -> put(c, 10 + i to 1) }
        put('å', 0 to 2); put('ö', 1 to 2); put('ä', 2 to 2); put('?', 3 to 2); put('*', 4 to 2)
        // letters that look the same, or close
        put('’', getValue('\'')); put('‘', getValue('\'')); put('`', getValue('\'')); put('“', getValue('"')); put('”', getValue('"'))
        put('·', getValue('-')); put('–', getValue('-')); put('—', getValue('-')); put('{', getValue('[')); put('}', getValue(']'))
        put('<', getValue('[')); put('>', getValue(']')); put(';', getValue(':')); put('|', getValue('/')); put('~', getValue('-'))
    }

    private fun plain(c: Char): Char? {
        val low = c.lowercaseChar()
        if (low in PLACES) return low
        val bare = Normalizer.normalize(low.toString(), Normalizer.Form.NFD)[0]
        return bare.takeIf { it in PLACES }
    }

    /** can these words be written with the skin's letters? a song in russian or japanese can't */
    fun fits(words: String): Boolean = words.all { plain(it) != null }

    /** one piece per letter. what it doesn't have is a gap */
    fun pieces(words: String): List<Piece> = words.map { c ->
        val (x, y) = PLACES.getValue(plain(c) ?: ' ')
        Piece(Sheet.TEXT, x * W, y * H, W, H)
    }
}

/** the 19 bars on its little screen: they jump up, fall back slowly, and each leaves its peak a while */
class ClassicBars(val count: Int = 19) {
    val at = FloatArray(count)
    val peak = FloatArray(count)
    private val fall = FloatArray(count)

    /** [levels] is any number of bands from low to high, 0..1 */
    fun step(levels: FloatArray, dt: Float) {
        for (i in 0 until count) {
            val from = i * levels.size / count
            val to = maxOf(from + 1, (i + 1) * levels.size / count)
            var v = 0f
            for (k in from until minOf(to, levels.size)) v = maxOf(v, levels[k])
            v = v.coerceIn(0f, 1f)
            at[i] = if (v >= at[i]) v else maxOf(v, at[i] - dt * 1.9f)
            if (at[i] >= peak[i]) {
                peak[i] = at[i]
                fall[i] = 0f
            } else {
                fall[i] += dt * 1.1f
                peak[i] = maxOf(at[i], peak[i] - fall[i] * dt)
            }
        }
    }

    val still: Boolean get() = peak.all { it < 0.01f }
}
