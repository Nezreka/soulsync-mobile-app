package net.ssync.player

import android.content.Context
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaConstants
import net.ssync.network.CertPinningOkHttp
import net.ssync.storage.KeystoreServerVault

/**
 * what Android Auto (and any media browser) sees: the music side of the
 * library as folders, search, and a picked song turned into its whole queue.
 *
 * ids: "root", "shuffle" (play), "recent" -> "album:<id>" -> tracks,
 * "playlists" -> "playlist:<id>" -> tracks. a track is "track:<id>", with
 * "@album:<id>" or "@playlist:<id>" when it was picked from one, so playing
 * it queues the rest of that album or playlist from it.
 *
 * the server is reached the way the widgets reach it: the paired, pinned,
 * signed-in client, at the last address that worked, then the others.
 */
internal class CarLibrary(private val context: Context) {

    @Volatile private var api: PlayerApiClient? = null
    @Volatile private var pickedAt = 0L

    /** the address is picked again every couple of minutes: a drive starts on
     * the home wifi and carries on over mobile data */
    private suspend fun client(): PlayerApiClient? {
        api?.takeIf { System.currentTimeMillis() - pickedAt < 120_000L }?.let { return it }
        val record = runCatching { KeystoreServerVault(context).load() }.getOrNull() ?: return null
        val http = CertPinningOkHttp.createPinnedClient(
            expectedCertFingerprintSha256 = record.certFingerprintSha256,
            deviceTokenProvider = { record.deviceToken },
            connectTimeoutSeconds = 5,
            readTimeoutSeconds = 15,
        )
        val bases = (listOf(record.lastWorkingBaseUrl) + record.candidateAddresses.map { it.url })
            .map { it.trimEnd('/') }.filter { it.isNotBlank() }.distinct()
        for (base in bases) {
            val candidate = PlayerApiClient(baseUrl = base, pinnedAuthenticatedClient = http)
            if (candidate.fetchRecentAlbums(limit = 1) is MusicApiResult.Success) {
                api = candidate
                pickedAt = System.currentTimeMillis()
                return candidate
            }
        }
        return null
    }

    fun root(): MediaItem = folder(ROOT, "SoulSync", gridChildren = false)

    suspend fun children(parentId: String): List<MediaItem> {
        val api = client() ?: return listOf(note("Can't reach your SoulSync server"))
        return when {
            parentId == ROOT -> listOf(
                playable(SHUFFLE, "Shuffle my library", "Songs from all over it"),
                folder(RECENT, "Recently added", gridChildren = true),
                folder(PLAYLISTS, "Playlists", gridChildren = false),
            )
            parentId == RECENT ->
                (api.fetchRecentAlbums(limit = 40) as? MusicApiResult.Success)?.data.orEmpty().map { al ->
                    folder("album:${al.id}", al.title, subtitle = al.artistName, gridChildren = false, art = cover(al.id))
                }
            parentId == PLAYLISTS ->
                (api.fetchPlaylists() as? MusicApiResult.Success)?.data.orEmpty()
                    .filter { it.trackCount > 0 }
                    .map { pl ->
                        folder(
                            "playlist:${pl.idString}", pl.name,
                            subtitle = "${pl.trackCount} songs", gridChildren = false,
                        )
                    }
            parentId.startsWith("album:") -> albumTracks(api, parentId.removePrefix("album:").toIntOrNull())
                .map { it.second }
            parentId.startsWith("playlist:") -> playlistTracks(api, parentId.removePrefix("playlist:").toIntOrNull())
                .map { it.second }
            else -> emptyList()
        }
    }

    suspend fun search(query: String): List<MediaItem> {
        val api = client() ?: return emptyList()
        val songs = (api.fetchSongs(search = query, limit = 40) as? MusicApiResult.Success)?.data.orEmpty()
        return songs.map { s ->
            trackItem("track:${s.id}", s.title, s.artistName, s.albumTitle, s.albumId?.let { cover(it) })
        }
    }

    /**
     * a picked item as what to play, and where to start. a song picked from
     * an album or playlist brings the rest of it; "shuffle" is the library
     */
    suspend fun resolve(mediaId: String): Pair<List<MediaItem>, Int>? {
        val api = client() ?: return null
        if (mediaId == SHUFFLE) {
            val songs = (api.fetchLibraryShuffle() as? MusicApiResult.Success)?.data.orEmpty()
            return songs.map { playableTrack(api, it.id, it.title, it.artistName, it.albumId) } to 0
        }
        val (trackPart, from) = mediaId.split("@", limit = 2).let { it[0] to it.getOrNull(1) }
        val trackId = trackPart.removePrefix("track:").toIntOrNull() ?: return null
        val queue: List<Pair<Int, MediaItem>> = when {
            from?.startsWith("album:") == true ->
                albumTracks(api, from.removePrefix("album:").toIntOrNull(), playable = true)
            from?.startsWith("playlist:") == true ->
                playlistTracks(api, from.removePrefix("playlist:").toIntOrNull(), playable = true)
            else -> emptyList()
        }
        if (queue.isNotEmpty()) {
            val start = queue.indexOfFirst { it.first == trackId }.coerceAtLeast(0)
            return queue.map { it.second } to start
        }
        // a search result: the song on its own
        return listOf(playableTrack(api, trackId, title = null, artist = null, albumId = null)) to 0
    }

    // ── the pieces ──

    private suspend fun albumTracks(api: PlayerApiClient, albumId: Int?, playable: Boolean = false): List<Pair<Int, MediaItem>> {
        albumId ?: return emptyList()
        val album = (api.fetchAlbumDetail(albumId) as? MusicApiResult.Success)?.data ?: return emptyList()
        val artist = album.primaryArtist?.name
        return album.tracks.filter { it.id != null && !it.isMissing }.map { t ->
            val id = t.id!!
            id to if (playable) {
                playableTrack(api, id, t.title, artist, albumId)
            } else {
                trackItem("track:$id@album:$albumId", t.title, artist, album.title, cover(albumId))
            }
        }
    }

    private suspend fun playlistTracks(api: PlayerApiClient, playlistId: Int?, playable: Boolean = false): List<Pair<Int, MediaItem>> {
        playlistId ?: return emptyList()
        val pl = (api.fetchPlaylistDetail(playlistId) as? MusicApiResult.Success)?.data ?: return emptyList()
        return pl.tracks.filter { it.trackId != null }.map { t ->
            val id = t.trackId!!
            id to if (playable) {
                playableTrack(api, id, t.title, t.artist, t.albumId, playlistId)
            } else {
                trackItem("track:$id@playlist:$playlistId", t.title, t.artist, t.album, t.albumId?.let { cover(it) })
            }
        }
    }

    /** what the player plays: the same shape the app queues (PlaybackCoordinator) */
    private fun playableTrack(api: PlayerApiClient, id: Int, title: String?, artist: String?, albumId: Int?, playlistId: Int? = null): MediaItem {
        val art = albumId?.let { PlayerArtwork.full(api.artwork.albumArtwork(it)) }
        val meta = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(
                Bundle().apply {
                    putString("itemType", "track")
                    playlistId?.let { putInt("playlistId", it) }
                },
            )
            .apply { art?.let { runCatching { setArtworkUri(android.net.Uri.parse(it)) } } }
            .build()
        return MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(api.streamUrl("track", id.toString()))
            .setCustomCacheKey("track:$id")
            .setMediaMetadata(meta)
            .build()
    }

    /** an album cover the car can read (ArtworkProvider) */
    private fun cover(albumId: Int): android.net.Uri =
        ArtworkProvider.albumUri(context, albumId).also { ArtworkProvider.grantToCar(context, it) }

    private fun trackItem(id: String, title: String?, artist: String?, album: String?, art: android.net.Uri? = null): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setAlbumTitle(album)
                    .setArtworkUri(art)
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build(),
            )
            .build()

    private fun playable(id: String, title: String, subtitle: String?): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                    .build(),
            )
            .build()

    private fun folder(id: String, title: String, subtitle: String? = null, gridChildren: Boolean, art: android.net.Uri? = null): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setArtworkUri(art)
                    .setIsPlayable(false)
                    .setIsBrowsable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .setExtras(
                        Bundle().apply {
                            putInt(
                                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                                if (gridChildren) MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                                else MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                            )
                        },
                    )
                    .build(),
            )
            .build()

    private fun note(text: String): MediaItem =
        MediaItem.Builder()
            .setMediaId("note")
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(text).setIsPlayable(false).setIsBrowsable(false).build(),
            )
            .build()

    companion object {
        const val ROOT = "root"
        const val SHUFFLE = "shuffle"
        const val RECENT = "recent"
        const val PLAYLISTS = "playlists"
    }
}
