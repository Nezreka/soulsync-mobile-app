package net.ssync.player

/**
 * where a youtube video opens in the player: its channel, on that video. same shape
 * as the server's video_href (core/player/youtube.py) so continue watching and
 * notifications land in the same place on every device.
 */
object YoutubeLinks {
    /** null without a channel, there's no page for a video on its own */
    fun videoHref(videoId: String?, channelId: String?): String? {
        if (videoId.isNullOrBlank() || channelId.isNullOrBlank()) return null
        return "/player/youtube/${enc(channelId)}?video=${enc(videoId)}"
    }

    // python's quote(safe=''): spaces are %20, not +
    private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
