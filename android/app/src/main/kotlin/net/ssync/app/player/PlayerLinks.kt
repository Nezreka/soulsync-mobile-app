package net.ssync.app.player

import net.ssync.player.YoutubeLinks

/** the links the app writes and follows, kept out of the screens so they can be tested */
object PlayerLinks {
    /** the web link saved with progress, what continue watching on every device opens */
    fun progressHref(itemType: String, itemId: String, parentId: String?): String = when (itemType) {
        "movie" -> "/player/movies/$itemId"
        "show" -> "/player/tv/$itemId"
        "episode" -> parentId?.let { "/player/tv/$it" } ?: "/player/tv"
        // its channel, on that video. no channel known, the youtube page
        "youtube" -> YoutubeLinks.videoHref(itemId, parentId) ?: "/player/youtube"
        "home" -> "/player/home-videos"
        "audiobook" -> "/player/audiobooks/$itemId"
        "podcast", "podcast_episode" -> "/player/podcasts"
        else -> "/player/music"
    }

    /** the parent saved with progress: a youtube video's channel. other kinds never sent one */
    fun progressParentId(itemType: String, parentId: String?): String? =
        if (itemType == "youtube") parentId?.takeIf { it.isNotBlank() } else null

    /** "details" on someone's watching card */
    fun watchingDetails(
        itemType: String,
        itemId: String,
        parentId: String?,
        channelTitle: String?,
    ): PlayerDestination? {
        val idInt = itemId.toIntOrNull()
        val parentInt = parentId?.toIntOrNull()
        return when (itemType) {
            "movie" -> idInt?.let { PlayerDestination.MovieDetail(it) }
            "show" -> idInt?.let { PlayerDestination.ShowDetail(it) }
            "episode" -> parentInt?.let { PlayerDestination.ShowDetail(it) }
            // the channel, on that video, like an episode opens its show
            "youtube" -> parentId?.takeIf { it.isNotBlank() }
                ?.let { PlayerDestination.YouTubeChannel(it, channelTitle?.takeIf { t -> t.isNotBlank() } ?: "Channel", itemId) }
                ?: PlayerDestination.YouTube
            "track" -> parentInt?.let { PlayerDestination.AlbumDetail(it) }
            else -> null
        }
    }
}
