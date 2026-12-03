package net.ssync.player

/**
 * the end of a video, the same rules as the web player's end screen: the up
 * next card comes up in the last 25 seconds, counting down while autoplay is
 * on, and at the end the next one plays. with autoplay off (Settings >
 * Playback) the video stops and the card stays to offer the next one. the
 * guide is a channel, it always plays on and never shows a card.
 */
object VideoUpNext {
    /** seconds before the end the card shows (web: UP_NEXT_S) */
    const val LEAD_SECONDS = 25L

    /** [secondsLeft] counts down to the next one, null when it waits for a press */
    data class Card(val secondsLeft: Long?)

    /** what one video played on its own asks the server to follow it with */
    private val FOLLOWS = setOf("episode", "movie", "youtube")

    fun card(
        positionMs: Long,
        durationMs: Long,
        ended: Boolean,
        hasNext: Boolean,
        autoplay: Boolean,
        live: Boolean,
    ): Card? {
        if (!hasNext || live) return null
        if (ended) return if (autoplay) null else Card(null)
        if (durationMs <= 0L) return null
        val left = durationMs - positionMs
        if (left <= 0L || left > LEAD_SECONDS * 1000L) return null
        return Card(if (autoplay) (left + 999L) / 1000L else null)
    }

    /**
     * "are you still watching?": after this many videos played on by
     * themselves with nobody touching anything, the next one waits to be
     * asked (Settings > Playback, 0 never asks). web: the engine's autoRun.
     */
    fun asksStillWatching(autoRun: Int, after: Int): Boolean = after > 0 && autoRun >= after

    /** a video played to its end goes on to the next one, or stops and offers it */
    fun playsOn(autoplay: Boolean, live: Boolean, hasNext: Boolean): Boolean = live || autoplay || !hasNext

    /**
     * should a video starting now ask /api/player/up-next for what follows:
     * one episode, movie or youtube video played on its own. a queue someone
     * picked, or the guide, already says what's next (web: upNextFor).
     */
    fun follows(itemType: String, live: Boolean, upcoming: Int): Boolean =
        !live && upcoming == 0 && itemType in FOLLOWS
}
