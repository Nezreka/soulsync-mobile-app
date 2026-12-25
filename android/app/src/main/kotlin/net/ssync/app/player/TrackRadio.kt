package net.ssync.app.player

import net.ssync.player.ArtistTopTrack
import net.ssync.player.LibAlbumDetail
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlaylistTrackItem
import net.ssync.player.QueueMarks
import net.ssync.player.RadioSet
import net.ssync.player.Reply
import net.ssync.player.TrackRadio
import net.ssync.player.orNull

/**
 * a radio from any song, album, artist or playlist: the server's sonic index
 * picks the songs that sound like it (the artist's own songs while the
 * analysis hasn't reached it). from the song playing, the song keeps
 * playing and the radio replaces what was queued after it; from anything
 * else, its first song plays and the radio follows. it never ends: the
 * playback service asks for more as it runs low (KeepGoing).
 */
internal object TrackRadioStarter {
    /** a row of a radio or an adventure as a playable, the way the rest of the music side builds them */
    fun playable(api: PlayerApiClient, t: ArtistTopTrack, added: String? = null): ActivePlayable =
        ActivePlayable(
            itemType = "track",
            itemId = t.id.toString(),
            title = t.title,
            subtitle = t.artist,
            artworkUrl = api.artwork.resolve(t.imageUrl) ?: t.albumId?.let { api.artwork.albumArtwork(it) },
            streamUrl = api.streamUrl("track", t.id.toString()),
            durationMs = t.durationMs ?: 0L,
            parentId = t.albumId?.toString(),
            added = added,
        )

    /** what the toast says once the radio is queued */
    fun message(radio: TrackRadio, seedTitle: String?): String {
        val name = seedTitle?.takeIf { it.isNotBlank() }?.let { "“$it”" } ?: "this song"
        return when (radio.kind) {
            // sonic: the songs that sound like it. artist: the sound analysis
            // hasn't reached this song yet, so its artist's songs for now
            "sonic" -> "Sonic radio from $name"
            "artist" -> "Artist radio from $name"
            else -> "No songs to make a radio from $name"
        }
    }

    /**
     * start it from a song. [seed] is the song as the caller knows it (its art,
     * its title), used when the server's answer doesn't carry one. returns the
     * line to show the user
     */
    suspend fun start(
        api: PlayerApiClient,
        coordinator: PlaybackCoordinator,
        trackId: Int,
        seed: ActivePlayable? = null,
    ): String {
        val radio = api.next.radio(trackId).orNull() ?: return "Couldn't start a radio from this song"
        val seedTitle = radio.seed?.title ?: seed?.title
        if (radio.tracks.isEmpty()) return message(radio.copy(kind = "none"), seedTitle)
        val upcoming = radio.tracks.map { playable(api, it, QueueMarks.RADIO) }
        val cur = coordinator.activeItem
        if (cur != null && cur.itemType == "track" && cur.itemId == trackId.toString()) {
            if (!coordinator.replaceUpNext(upcoming)) return QueueText.onCast(coordinator.castMusicOn)
        } else {
            val first = seed ?: radio.seed?.let { playable(api, it) }
            if (first != null) coordinator.playAudio(first, upcoming) else coordinator.playAudio(upcoming.first(), upcoming.drop(1))
        }
        return message(radio, seedTitle)
    }

    /**
     * start it from an album, an artist or a playlist. [older] is what a server
     * that only knows a radio from a song does: it starts from one of its songs
     */
    suspend fun start(
        api: PlayerApiClient,
        coordinator: PlaybackCoordinator,
        set: RadioSet,
        id: Int,
        name: String,
        older: (suspend () -> String)? = null,
    ): String {
        val radio = when (val r = api.next.radio(set, id)) {
            is Reply.Ok -> r.data
            is Reply.Refused -> return when {
                r.code != 404 -> "Couldn't start a radio from $name"
                older != null -> older()
                else -> fromOneOf(api, coordinator, songsOf(api, set, id), name)
            }
            Reply.Unreachable -> return "Couldn't start a radio from $name"
        }
        val queue = listOfNotNull(radio.seed) + radio.tracks
        if (queue.isEmpty()) return "No radio from $name yet"
        val items = queue.map { playable(api, it, QueueMarks.RADIO) }
        coordinator.playAudio(items.first(), items.drop(1))
        return "Radio from $name"
    }

    private suspend fun fromOneOf(api: PlayerApiClient, coordinator: PlaybackCoordinator, songs: List<ActivePlayable>, name: String): String {
        val song = songs.randomOrNull() ?: return "Couldn't start a radio from $name"
        return start(api, coordinator, song.itemId.toInt(), song)
    }

    private suspend fun songsOf(api: PlayerApiClient, set: RadioSet, id: Int): List<ActivePlayable> = when (set) {
        RadioSet.ALBUM -> (api.fetchAlbumDetail(id) as? MusicApiResult.Success)?.data?.let { it.playables(api) }.orEmpty()
        RadioSet.ARTIST -> (api.fetchArtistTopTracks(id) as? MusicApiResult.Success)?.data.orEmpty().map { playable(api, it) }
        RadioSet.PLAYLIST -> (api.fetchPlaylistDetail(id) as? MusicApiResult.Success)?.data?.tracks.orEmpty().mapNotNull { it.playable(api) }
    }
}

/** an album's songs in the library, in its order */
internal fun LibAlbumDetail.playables(api: PlayerApiClient): List<ActivePlayable> {
    val cover = albumCoverUrl(api, id, imageUrl)
    return tracks.filter { it.isOwned }.map { t ->
        ActivePlayable(
            itemType = "track",
            itemId = t.id.toString(),
            title = t.title,
            subtitle = primaryArtist?.name ?: title,
            artworkUrl = cover,
            streamUrl = api.streamUrl("track", t.id.toString()),
            parentId = id.toString(),
        )
    }
}

/** a playlist's song as it plays, when it's in the library */
internal fun PlaylistTrackItem.playable(api: PlayerApiClient): ActivePlayable? = trackId?.let { n ->
    ActivePlayable(
        itemType = "track",
        itemId = n.toString(),
        title = title,
        subtitle = artist,
        artworkUrl = api.artwork.albumArtwork(albumId),
        streamUrl = api.streamUrl("track", n.toString()),
        parentId = albumId?.toString(),
    )
}
