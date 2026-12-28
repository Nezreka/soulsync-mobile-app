package net.ssync.app.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import net.ssync.player.PlayerApiClient
import net.ssync.player.ProgressRow

/**
 * hold OK on a Continue Watching card on a tv: the menu the phone has there,
 * with "Remove from Continue Watching" and "Mark watched". home keeps its rows
 * between visits, so their cards ask through TvHomeKept.
 */
@Composable
internal fun TvContinueHold(
    api: PlayerApiClient,
    shelves: List<TvSpotlightShelf>,
    onDrop: (ProgressRow, Boolean) -> Unit,
) {
    val open = LocalMediaContextMenu.current
    val scope = rememberCoroutineScope()
    val rows by rememberUpdatedState(shelves)
    val dropNow by rememberUpdatedState(onDrop)
    val drop: (ProgressRow, Boolean) -> Unit = { item, watched ->
        scope.launch {
            // a focused card that just goes takes the remote with it: the one beside it gets it first
            tvBeside(rows, TvFocusMemory.get("home"))?.let { (row, key) ->
                for (turn in 1..10) {
                    withFrameNanos { }
                    if (TvReturnFocus.focus("home", row, key)) break
                }
            }
            withFrameNanos { }
            dropNow(item, watched)
        }
    }
    SideEffect { TvHomeKept.hold = { item, card -> open(tvContinueMenu(api, item, card, drop)) } }
}

private fun tvContinueMenu(
    api: PlayerApiClient,
    item: ProgressRow,
    card: TvSpotlightCard,
    drop: (ProgressRow, Boolean) -> Unit,
) = MediaContextItem(
    itemType = item.itemType,
    itemId = item.itemId,
    title = card.title,
    subtitle = card.subtitle.orEmpty(),
    artworkUrl = card.posterUrl,
    streamUrl = api.streamUrl(item.itemType, item.itemId),
    isVideo = item.itemType in CONTINUE_MARKABLE,
    parentId = item.meta?.parentId ?: card.detailId?.takeIf { card.detailKind == "show" }?.toString(),
    extraActions = continueRowActions { drop(item, false) },
    watched = false.takeIf { item.itemType in CONTINUE_MARKABLE },
    onSetWatched = { drop(item, true) },
    onOpenDetails = card.onClick,
)

/** (row, card) to stand on when the card you're on goes: the next one, the one
 *  before the last, else the row under it or above it */
internal fun tvBeside(shelves: List<TvSpotlightShelf>, at: TvFocusAnchor?): Pair<Int, String>? {
    val cards = shelves.getOrNull(at?.shelfIdx ?: return null)?.items.orEmpty()
    val i = cards.indexOfFirst { it.key == at.cardKey }
    if (i < 0) return null
    (cards.getOrNull(i + 1) ?: cards.getOrNull(i - 1))?.let { return at.shelfIdx to it.key }
    return listOf(at.shelfIdx + 1, at.shelfIdx - 1).firstNotNullOfOrNull { row ->
        shelves.getOrNull(row)?.items?.firstOrNull()?.let { row to it.key }
    }
}
