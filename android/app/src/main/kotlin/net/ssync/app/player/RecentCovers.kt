package net.ssync.app.player

import net.ssync.player.StatsRecentTrack

/**
 * the recent songs come twice, in whichever order they land: on their own with
 * covers, and inside the listening stats, where a cached copy can be without.
 * the ones with covers stay.
 */
internal fun recentWithCovers(held: List<StatsRecentTrack>, landed: List<StatsRecentTrack>): List<StatsRecentTrack> {
    fun List<StatsRecentTrack>.covered() = any { !it.imageUrl.isNullOrBlank() }
    return if (landed.isEmpty() || (held.covered() && !landed.covered())) held else landed
}
