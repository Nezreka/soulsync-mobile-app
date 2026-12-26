package net.ssync.app.player

import kotlinx.coroutines.delay
import net.ssync.player.LibAlbumDetail
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient

/**
 * an album's songs as they play, each with its place on the page. [missing]: with
 * the ones that aren't in the library, looked for when their turn comes
 */
internal fun LibAlbumDetail.queue(api: PlayerApiClient, missing: Boolean): List<Pair<Int, ActivePlayable>> {
    val cover = albumCoverUrl(api, id, imageUrl)
    return tracks.mapIndexedNotNull { i, t ->
        val plays = if (t.isOwned) {
            ActivePlayable(
                itemType = "track",
                itemId = t.id.toString(),
                title = t.title,
                subtitle = primaryArtist?.name ?: title,
                artworkUrl = cover,
                streamUrl = api.streamUrl("track", t.id.toString()),
                parentId = id.toString(),
            )
        } else {
            lookedFor(t)?.takeIf { missing }?.let { MissingPlays.playable(it, cover, api) }
        }
        plays?.let { i to it }
    }
}

internal fun LibAlbumDetail.playables(api: PlayerApiClient, missing: Boolean = false): List<ActivePlayable> =
    queue(api, missing).map { it.second }

private const val TRACK_LIST_TRIES = 15

/**
 * an album's songs for a Play away from its page. an album nobody has a song of
 * gets its track list when it's first asked for: a moment, a few seconds at most
 */
internal suspend fun PlayerApiClient.albumSongs(albumId: Int, missing: Boolean = MissingPlays.here()): List<ActivePlayable> {
    repeat(TRACK_LIST_TRIES) {
        val album = (fetchAlbumDetail(albumId, resolve = missing) as? MusicApiResult.Success)?.data ?: return emptyList()
        val songs = album.playables(this, missing)
        if (songs.isNotEmpty() || !missing || !album.isTracklistPending) return songs
        delay(1_000L)
    }
    return emptyList()
}
