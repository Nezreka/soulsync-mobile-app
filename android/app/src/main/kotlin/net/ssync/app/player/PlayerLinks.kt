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
}
