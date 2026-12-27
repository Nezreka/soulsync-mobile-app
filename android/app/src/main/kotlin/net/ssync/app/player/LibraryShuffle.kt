package net.ssync.app.player

import android.content.Context
import android.widget.Toast
import net.ssync.player.LibSong
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.ShuffleBatch
import net.ssync.player.orNull

/**
 * shuffle over every song a view of the library matches, not just the page
 * that was loaded: the server hands them out a batch at a time and the playback
 * service asks for the next (KeepGoing). no song comes twice until all had
 * their turn.
 */
internal object LibraryShuffle {
    /** a batch as it plays. all of it in one batch: a queue like any other */
    fun queue(api: PlayerApiClient, batch: ShuffleBatch): List<ActivePlayable> {
        val spot = batch.spot.takeIf { it.after != null }
        return batch.songs.toPlayables(api).map { it.copy(shuffle = spot) }
    }

    /**
     * [view]: the filters of the songs list (artist, search ...). [loaded] is
     * what's on the page, shuffled instead when the server is too old for this,
     * can't be reached, or is a friend's
     */
    suspend fun start(
        api: PlayerApiClient,
        coordinator: PlaybackCoordinator,
        view: Map<String, String> = emptyMap(),
        loaded: List<ActivePlayable> = emptyList(),
    ): Boolean {
        val batch = if (Visiting.place == null) api.next.startShuffle(view).orNull() else null
        val songs = batch?.let { queue(api, it) }?.takeIf { it.isNotEmpty() } ?: loaded.shuffled()
        if (songs.isEmpty()) return false
        coordinator.playAudio(songs.first(), songs.drop(1))
        return true
    }
}

/** "shuffle my library": songs from all over it (the home screen widget's
 * play with nothing loaded) */
internal suspend fun shuffleLibrary(api: PlayerApiClient, coordinator: PlaybackCoordinator, context: Context) {
    val batch = (api.next.startShuffle() as? Reply.Ok)?.data
    if (batch != null && batch.songs.isNotEmpty()) {
        val queue = LibraryShuffle.queue(api, batch)
        coordinator.playAudio(queue.first(), queue.drop(1))
        return
    }
    // an older server: its short shuffle, or a few pages of the library
    when (val r = api.fetchLibraryShuffle()) {
        is MusicApiResult.Success -> {
            val queue = r.data.toPlayables(api)
            if (queue.isEmpty()) {
                Toast.makeText(context, "No songs in your library yet", Toast.LENGTH_SHORT).show()
            } else {
                coordinator.playAudio(queue.first(), queue.drop(1))
            }
        }
        else -> Toast.makeText(context, "Couldn't reach your library to shuffle it", Toast.LENGTH_SHORT).show()
    }
}

internal fun List<LibSong>.toPlayables(api: PlayerApiClient): List<ActivePlayable> = map { s ->
    ActivePlayable(
        itemType = "track",
        itemId = s.id.toString(),
        title = s.title,
        subtitle = s.artistName ?: "Unknown Artist",
        artworkUrl = api.artwork.albumArtwork(s.albumId),
        streamUrl = api.streamUrl("track", s.id.toString()),
        parentId = s.albumId?.toString(),
    )
}
