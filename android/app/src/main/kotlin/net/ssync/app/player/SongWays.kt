package net.ssync.app.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import net.ssync.network.VisitPaths
import net.ssync.player.MusicApiResult
import net.ssync.player.OfflineTrackMeta
import net.ssync.player.PlayerApiClient
import net.ssync.player.RateLinks

/** where the song playing leads: its album, its artist, its stars. null when there's no such page */
internal class SongWays(val album: (() -> Unit)? = null, val artist: (() -> Unit)? = null, val rate: (() -> Unit)? = null)

/** the album a song is on: it carries the id, and if not its cover's address has it */
internal fun albumOf(item: ActivePlayable): Int? =
    if (item.itemType != "track" || !item.inLibrary) null
    else item.parentId?.toIntOrNull() ?: OfflineTrackMeta.albumIdFromArt(item.artworkUrl)?.toIntOrNull()

/** the artist's page, asked of the song's album */
internal suspend fun PlayerApiClient.artistOfAlbum(album: Int): PlayerDestination.ArtistDetail? =
    (fetchAlbumDetail(album) as? MusicApiResult.Success)?.data?.primaryArtist?.id?.let { PlayerDestination.ArtistDetail(it) }

@Composable
internal fun rememberSongWays(item: ActivePlayable, api: PlayerApiClient, onOpenPage: (PlayerDestination) -> Unit): SongWays {
    val scope = rememberCoroutineScope()
    var rating by remember { mutableStateOf<ActivePlayable?>(null) }
    rating?.let { song ->
        RateSheet(
            api = api,
            t = RateTarget(song.itemType, song.itemId, RateLinks.meta(song.itemType, song.itemId, song.title, song.subtitle, shareArtwork(api, song.artworkUrl), song.parentId)),
            title = song.title,
            subtitle = song.subtitle.ifBlank { null },
            artwork = song.artworkUrl,
        ) { rating = null }
    }
    // a friend's song has its pages on their server: only while you're there
    val friend = VisitPaths.friendId(item.streamUrl)
    val album = albumOf(item)?.takeIf { friend == Visiting.place?.id }
    val rates = !LocalIsGuest.current && RatingsHub.serverHasRatings
    return SongWays(
        album = album?.let { { onOpenPage(PlayerDestination.AlbumDetail(it, highlightTrackId = item.itemId.toIntOrNull())) } },
        artist = album?.let { { scope.launch { api.artistOfAlbum(it)?.let(onOpenPage) } } },
        rate = if (rates && item.itemType == "track" && item.inLibrary && friend == null) ({ rating = item }) else null,
    )
}
