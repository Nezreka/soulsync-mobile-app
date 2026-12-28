package net.ssync.player.pocket

/**
 * the pocket player with a tv's remote. its four arrows sit where the wheel has
 * its four keys, so on the song they are those keys. in a list up and down turn
 * the wheel.
 */
object PocketRemote {
    enum class Arrow { UP, DOWN, LEFT, RIGHT, OK }
    enum class Place { SONG, SEEK, LIST, GAME }

    /** a key of the wheel, or steps it turns */
    data class Does(val key: Wheel.Key? = null, val steps: Int = 0)

    fun does(arrow: Arrow, place: Place): Does = when (place) {
        Place.SONG -> Does(ring(arrow))
        Place.SEEK, Place.GAME -> when (arrow) {
            Arrow.LEFT -> Does(steps = -1)
            Arrow.RIGHT -> Does(steps = 1)
            else -> Does(ring(arrow))
        }
        Place.LIST -> when (arrow) {
            Arrow.UP -> Does(steps = -1)
            Arrow.DOWN -> Does(steps = 1)
            // skipping a song by accident while looking for one would be bad: these go in and out
            Arrow.LEFT -> Does(Wheel.Key.MENU)
            else -> Does(Wheel.Key.PICK)
        }
    }

    /** rows a step is worth: an arrow that's held gets faster in a long list */
    fun gear(times: Int, rows: Int): Int = (if (times < 10) 1 else if (times < 25) 2 else if (times < 50) 4 else 8).coerceAtMost((rows / 25).coerceAtLeast(1))

    private fun ring(arrow: Arrow): Wheel.Key = when (arrow) {
        Arrow.UP -> Wheel.Key.MENU
        Arrow.DOWN -> Wheel.Key.PLAY
        Arrow.LEFT -> Wheel.Key.PREVIOUS
        Arrow.RIGHT -> Wheel.Key.NEXT
        Arrow.OK -> Wheel.Key.PICK
    }
}
