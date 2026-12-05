package net.ssync.app.player

import net.ssync.player.ArtistTopTrack
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.TrackRadio

/**
 * a radio from any song, plexamp's track radio: the server's sonic index
 * picks the songs that sound like it (the artist's own songs while the
 * analysis hasn't reached it). from the song playing, the song keeps
 * playing and the radio replaces what was queued after it; from any other
 * song, that song plays first and the radio follows.
 */
internal object TrackRadioStarter {
    /** the radio's queue rows as playables, the way the rest of the music side builds them */
    fun playable(api: PlayerApiClient, t: ArtistTopTrack): ActivePlayable =
        ActivePlayable(
            itemType = "track",
            itemId = t.id.toString(),
            title = t.title,
            subtitle = t.artist,
            artworkUrl = api.artwork.resolve(t.imageUrl) ?: t.albumId?.let { api.artwork.albumArtwork(it) },
            streamUrl = api.streamUrl("track", t.id.toString()),
            durationMs = t.durationMs ?: 0L,
            parentId = t.albumId?.toString(),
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
     * start it. [seed] is the song as the caller knows it (its art, its
     * title), used when the server's answer doesn't carry one. returns the
     * line to show the user
     */
    suspend fun start(
        api: PlayerApiClient,
        coordinator: PlaybackCoordinator,
        trackId: Int,
        seed: ActivePlayable? = null,
    ): String {
        val radio = when (val res = api.fetchTrackRadio(trackId)) {
            is MusicApiResult.Success -> res.data
            else -> return "Couldn't start a radio from this song"
        }
        val seedTitle = radio.seed?.title ?: seed?.title
        if (radio.tracks.isEmpty()) return message(radio.copy(kind = "none"), seedTitle)
        val upcoming = radio.tracks.map { playable(api, it) }
        val cur = coordinator.activeItem
        if (cur != null && cur.itemType == "track" && cur.itemId == trackId.toString()) {
            coordinator.replaceUpNext(upcoming)
        } else {
            val first = seed ?: radio.seed?.let { playable(api, it) }
            if (first != null) coordinator.playAudio(first, upcoming) else coordinator.playAudio(upcoming.first(), upcoming.drop(1))
        }
        return message(radio, seedTitle)
    }
}
