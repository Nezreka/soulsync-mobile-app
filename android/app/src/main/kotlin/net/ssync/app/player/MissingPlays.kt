package net.ssync.app.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ssync.player.MissingSong
import net.ssync.player.MissingSongFinder
import net.ssync.player.MissingSongs
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlayerSettings
import net.ssync.player.PlaylistTrackItem

/**
 * the songs of a playlist or mix that aren't in the library, played anyway:
 * the profile wants it, and the server lets this device. an older server says
 * neither, and those songs stay listed and silent as before
 */
internal object MissingPlays {
    var on by mutableStateOf(false)
        private set

    /** read again with the settings: a server that starts letting devices in is noticed */
    suspend fun learn(api: PlayerApiClient, settings: PlayerSettings) {
        MissingSongs.closed = false
        on = settings.playMissingSongs == true &&
            withContext(Dispatchers.IO) { MissingSongFinder.allowed(api.baseUrl, api.pinnedAuthenticatedClient) }
    }

    /** someone else now: off until their settings say so */
    fun forget() {
        on = false
    }

    /** a cast device plays what it's handed: it can't look for a song */
    var casting by mutableStateOf(false)

    /** never in a friend's place, nor from the downloads of a phone that's offline */
    fun here(): Boolean = on && !MissingSongs.closed && !casting && Visiting.place == null && OfflineSync.online.value

    const val NOT_HERE = "Not in your library"
    const val CLIP = "30 s clip"

    /** the song as it's queued: looked for when its turn comes */
    fun playable(song: MissingSong, item: PlaylistTrackItem, api: PlayerApiClient) = ActivePlayable(
        itemType = "track",
        itemId = song.id,
        title = song.title,
        subtitle = "${song.artist} · $NOT_HERE",
        artworkUrl = api.artwork.resolve(item.imageUrl),
        streamUrl = song.uri(api.baseUrl),
        durationMs = song.durationMs,
    )

    /** a song's second line, with what is known of a missing one by now */
    fun line(item: ActivePlayable, clips: Map<String, Boolean> = MissingSongs.clips.value): String =
        if (clips[item.itemId] == true) item.subtitle.replace(NOT_HERE, CLIP) else item.subtitle
}

/** a number in this library: what lyrics, a radio, its info and a download need */
internal val ActivePlayable.inLibrary: Boolean get() = !MissingSong.isId(itemId)
