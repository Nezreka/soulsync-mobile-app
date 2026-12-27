package net.ssync.player.fx

import kotlinx.serialization.Serializable

/** one of the dials, and what it says it does */
enum class Effect(val label: String, val says: String) {
    BASS("Deep bass", "Fuller at the bottom. Small speakers hear bass they can't play."),
    PUNCH("Punch", "Drums and plucks hit harder."),
    AIR("Air", "Brings back the shine at the top that small files lose."),
    WIDTH("Width", "Spreads the song out. The bass stays in the middle."),
    ROOM("Room", "Puts the song in a room around you."),
}

/** how far each dial is turned, 0 to 100. [balance] goes from -100 (only left) to 100 (only right) */
@Serializable
data class Effects(val bass: Int = 0, val punch: Int = 0, val air: Int = 0, val width: Int = 0, val room: Int = 0, val balance: Int = 0) {
    val any: Boolean get() = bass > 0 || punch > 0 || air > 0 || width > 0 || room > 0 || balance != 0

    operator fun get(e: Effect): Int = when (e) {
        Effect.BASS -> bass
        Effect.PUNCH -> punch
        Effect.AIR -> air
        Effect.WIDTH -> width
        Effect.ROOM -> room
    }

    fun with(e: Effect, to: Int): Effects = to.coerceIn(0, 100).let {
        when (e) {
            Effect.BASS -> copy(bass = it)
            Effect.PUNCH -> copy(punch = it)
            Effect.AIR -> copy(air = it)
            Effect.WIDTH -> copy(width = it)
            Effect.ROOM -> copy(room = it)
        }
    }

    companion object { val NONE = Effects() }
}
