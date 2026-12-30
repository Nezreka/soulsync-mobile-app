package net.ssync.app.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import net.ssync.player.PlayerApiClient
import net.ssync.player.ServerSides
import net.ssync.player.SidesRead

/**
 * the sides this server turned off for everyone (soulsync #2783): their
 * tabs and chips leave, their polls stop. read at sign-in and each time the
 * app comes back to the front. nothing is hidden until the server says so.
 */
internal object ServerSidesHub {
    val off = mutableStateOf<Set<String>>(emptySet())
    private var server: String? = null

    fun isOff(side: String): Boolean = side in off.value

    /** another server: nothing of the last one's answer stays */
    fun forget() {
        off.value = emptySet()
        server = null
    }

    /** take a read's answer; true when games just came back on */
    fun take(baseUrl: String, read: SidesRead): Boolean {
        if (server != baseUrl) forget()
        server = baseUrl
        val before = off.value
        val now = ServerSides.next(before, read)
        off.value = now
        return ServerSides.GAMES in before && ServerSides.GAMES !in now
    }

    suspend fun refresh(api: PlayerApiClient) {
        val gamesBack = take(api.baseUrl, api.fetchSidesOff())
        // games came back: ask its catalog again so its tab can show
        if (gamesBack) net.ssync.app.games.GameHost.refresh(api)
    }
}

/** the player places hidden: the profile's own choice plus the server's off sides */
internal fun hiddenWithSides(profileHidden: Set<String>, off: Set<String>): Set<String> =
    if (off.isEmpty()) profileHidden else profileHidden + ServerSides.hiddenPlaces(off)

/** the side a player page belongs to, null for shared pages */
internal fun sideOf(dest: PlayerDestination): String? = when (dest) {
    PlayerDestination.Movies, PlayerDestination.Tv, PlayerDestination.YouTube,
    PlayerDestination.Watchlist, PlayerDestination.Calendar, PlayerDestination.VideoPlaylists,
    -> ServerSides.VIDEO
    PlayerDestination.Music, PlayerDestination.Playlists, PlayerDestination.Hear, PlayerDestination.Social -> ServerSides.MUSIC
    PlayerDestination.Podcasts -> ServerSides.PODCASTS
    PlayerDestination.Audiobooks -> ServerSides.AUDIOBOOKS
    PlayerDestination.Games -> ServerSides.GAMES
    else -> null
}

/** a page's way in (a chip, a browse tile) shows while its side is on */
internal fun shownWithSides(dest: PlayerDestination, off: Set<String>): Boolean =
    if (dest == PlayerDestination.Guide) "/player/guide" !in ServerSides.hiddenPlaces(off)
    else sideOf(dest)?.let { it !in off } ?: true

/** music is on for this server. false only once the server said it's off (#3051) */
internal fun musicIsOn(): Boolean = !ServerSidesHub.isOff(ServerSides.MUSIC)

/** reads the off sides now and on every return to the front */
@Composable
internal fun ServerSidesWatcher(api: PlayerApiClient) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(api, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { ServerSidesHub.refresh(api) }
    }
}
