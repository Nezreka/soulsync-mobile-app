package net.ssync.app.games

/**
 * A controller's Back, in a game that has a Select.
 *
 * A Shield makes Back of every controller's Select (View, Share, Create) before
 * an app sees it, and NVIDIA's own controller has nothing else. It always opened
 * the menu, so no game there ever got a Select: no coin in an arcade machine, no
 * missiles in Metroid, no View on a PC. Now a press is the game's Select, and
 * holding it opens the menu.
 *
 * The game hears the press as it ends. Until then it can still become the menu,
 * and that shouldn't open a map in the game first. With another button held it's
 * a combination: the game's at once, and for as long as it's held.
 */
internal class SelectKey(
    /** the Select of the controller [device] goes down or up in the game. number: the button's own */
    private val press: (device: Int, number: Int, down: Boolean) -> Unit,
    /** does this controller hold another button? */
    private val busy: (device: Int) -> Boolean,
    private val clock: () -> Long,
    private val later: (ms: Long, act: () -> Unit) -> Unit,
) {
    private enum class Is { Undecided, TheGames, TheMenus }
    private class Hold(val number: Int) { var it = Is.Undecided }

    private val holds = HashMap<Int, Hold>()
    /** when the game has heard the last press to its end, by controller */
    private val done = HashMap<Int, Long>()

    fun down(device: Int, number: Int, menu: () -> Unit) {
        val h = Hold(number)
        holds[device] = h
        if (busy(device)) return give(device, h)
        later(HOLD_MS) {
            if (holds[device] === h && h.it == Is.Undecided) {
                h.it = Is.TheMenus
                menu()
            }
        }
    }

    /** another button of this controller goes down */
    fun with(device: Int) {
        holds[device]?.let { if (it.it == Is.Undecided) give(device, it) }
    }

    private fun give(device: Int, h: Hold) {
        h.it = Is.TheGames
        press(device, h.number, true)
    }

    /** null: it didn't go down here. true: a short press, the game's now */
    fun up(device: Int): Boolean? {
        val h = holds.remove(device) ?: return null
        when (h.it) {
            Is.TheMenus -> return false
            Is.TheGames -> press(device, h.number, false)
            Is.Undecided -> {
                // quick ones queue up: the game sees each of them go down and up
                val wait = ((done[device] ?: 0L) - clock()).coerceAtLeast(0L)
                done[device] = clock() + wait + PRESS_MS + GAP_MS
                if (wait == 0L) press(device, h.number, true) else later(wait) { press(device, h.number, true) }
                // unless it's down again by then, with another button
                later(wait + PRESS_MS) { if (holds[device]?.it != Is.TheGames) press(device, h.number, false) }
                return true
            }
        }
        return false
    }

    companion object {
        const val HOLD_MS = 500L
        /** long enough for a game that looks only every few frames */
        const val PRESS_MS = 100L
        const val GAP_MS = 40L
    }
}
