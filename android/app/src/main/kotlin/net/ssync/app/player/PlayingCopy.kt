package net.ssync.app.player

import net.ssync.player.PlayableDecision

/**
 * the copy of a video that plays: which file, and whose. auto quality can pick
 * another file than the one the page opens with, or the copy in a library of
 * its own, and that one has its own languages, subtitles, chapters and markers
 */
data class PlayingCopy(val itemId: String, val part: String?) {
    companion object {
        /** [answer] is null when the server didn't say: then it's what was asked for */
        fun of(itemId: String, part: String?, answer: PlayableDecision?): PlayingCopy = PlayingCopy(
            answer?.auto?.itemId ?: itemId,
            answer?.fileId ?: answer?.auto?.fileId ?: part,
        )
    }
}
