package net.ssync.app.player

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.PlayerApiClient
import net.ssync.player.YtChannel
import net.ssync.player.YtMarkWords
import net.ssync.player.YtVideo
import net.ssync.player.ytMarkWords

/*
 * youtube gets the watched tools a show has: a channel says how many videos
 * are left, marks all of them (or a year) after asking, and its page can
 * show just what's left. small pieces so the big screens stay small (the
 * shield's verifier chokes on giant compose lambdas).
 */

/** "12 unwatched · 3 downloaded" under a channel card; the old line from an older server */
internal fun ytChannelLine(unwatched: Int?, rest: String): String =
    if (unwatched != null && unwatched > 0) "$unwatched unwatched · $rest" else rest

/** a channel card's long press: open it, or mark the whole channel (null [left]: no mark, a guest or an older server) */
internal fun ytChannelContext(
    api: PlayerApiClient,
    ch: YtChannel,
    left: Int?,
    onOpen: () -> Unit,
    onMark: (YtChannel) -> Unit,
): MediaContextItem {
    val total = maxOf(ch.videoCount, ch.downloadedCount, left ?: 0)
    val words = left?.let { ytMarkWords("channel", it, total) }
    return MediaContextItem(
        itemType = "youtube_channel",
        itemId = ch.id,
        title = ch.title,
        subtitle = "YouTube channel",
        artworkUrl = api.artwork.resolve(ch.avatar),
        actionsOnly = true,
        onOpenDetails = onOpen,
        extraActions = if (words == null) emptyList() else listOf(
            ContextExtraAction(
                icon = if (words.markWatched) Icons.Default.CheckCircle else Icons.Default.Visibility,
                label = words.label,
                onClick = { onMark(ch) },
            ),
        ),
    )
}

/** the videos the "Unwatched" filter keeps, frozen when it was turned on: a video marked
 *  watched after that stays put (on a tv, taking away the focused card drops focus) */
internal fun ytUnwatchedIds(videos: List<YtVideo>, watched: (YtVideo) -> Boolean): Set<String> =
    videos.filterNot(watched).map { it.id }.toSet()

/** asks before marking a whole channel */
@Composable
internal fun YtChannelMarkAsk(
    channel: YtChannel,
    onDismiss: () -> Unit,
    onConfirm: (watched: Boolean) -> Unit,
) {
    val left = channel.unwatchedCount ?: 0
    val words = ytMarkWords("channel", left, maxOf(channel.videoCount, channel.downloadedCount, left))
    YtMarkAsk(words, channel.title, onDismiss, onConfirm)
}

/** the yes/no before a bulk mark: the confirm button takes focus so a remote lands on it */
@Composable
internal fun YtMarkAsk(
    words: YtMarkWords,
    name: String,
    onDismiss: () -> Unit,
    onConfirm: (watched: Boolean) -> Unit,
) {
    val confirmFocus = remember { FocusRequester() }
    LaunchedEffect(words) {
        delay(60L)
        runCatching { confirmFocus.requestFocus() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SoulSyncColors.Panel2,
        title = { Text(words.title, color = Color.White, fontWeight = FontWeight.Bold) },
        text = { Text("$name: ${words.body}", color = Color.White.copy(alpha = 0.72f)) },
        confirmButton = {
            TvAwareTextButton(
                onClick = { onConfirm(words.markWatched) },
                modifier = Modifier.focusRequester(confirmFocus).dpadFocusable(RoundedCornerShape(999.dp)),
            ) { Text(words.label, color = SoulSyncColors.AccentLight, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TvAwareTextButton(
                onClick = onDismiss,
                modifier = Modifier.dpadFocusable(RoundedCornerShape(999.dp)),
            ) { Text("Cancel", color = Color.White) }
        },
    )
}

/** what a continue watching card can be marked watched from (a song or a book isn't "watched") */
internal val CONTINUE_MARKABLE = setOf("movie", "episode", "youtube", "home")

/** a continue watching card's own row: take it off, the way the web player's row does */
internal fun continueRowActions(onRemove: () -> Unit): List<ContextExtraAction> =
    listOf(ContextExtraAction(icon = Icons.Default.DeleteOutline, label = "Remove from Continue Watching", onClick = onRemove))

/** into the credits (92%): watched, mid-play, the same mark the web player uses. a youtube
 *  video too, so its check shows before the player closes; a live guide episode never */
internal fun marksWatchedMidPlay(itemType: String, isLiveGuide: Boolean, positionMs: Long, durationMs: Long): Boolean =
    durationMs > 0L && positionMs >= (durationMs * 0.92).toLong() &&
        (itemType == "movie" || itemType == "home" || itemType == "youtube" || (!isLiveGuide && itemType == "episode"))
