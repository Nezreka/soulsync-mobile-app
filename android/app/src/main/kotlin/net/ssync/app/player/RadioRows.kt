package net.ssync.app.player

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Radio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import net.ssync.player.PlayerApiClient
import net.ssync.player.RadioSet

/** what a radio can start from in a menu: its set, or null for a song; [NONE] for the rest */
internal object RadioMenu {
    val SETS = mapOf("album" to RadioSet.ALBUM, "artist" to RadioSet.ARTIST, "playlist" to RadioSet.PLAYLIST)

    /** a library's own things only: a friend's server makes no radios for a visitor */
    fun offered(itemType: String, itemId: String, owned: Boolean, visiting: Boolean): Boolean =
        owned && !visiting && itemId.toIntOrNull() != null && (itemType == "track" || itemType in SETS)
}

/** start one and say what came of it: "Radio from Punisher", or that it couldn't */
@Composable
internal fun rememberRadioStarter(): (after: () -> Unit, start: suspend () -> String) -> Unit {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    return remember(scope, context) {
        { after, start ->
            scope.launch {
                val line = start()
                android.widget.Toast.makeText(context, line, android.widget.Toast.LENGTH_SHORT).show()
                after()
            }
        }
    }
}

/** "Start radio" in the long-press menu of a song, an album, an artist or a playlist */
@Composable
internal fun StartRadioMenuRow(
    item: MediaContextItem,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onDone: () -> Unit,
) {
    if (item.actionsOnly || !RadioMenu.offered(item.itemType, item.itemId, item.owned, LocalVisiting.current)) return
    val start = rememberRadioStarter()
    var busy by remember { mutableStateOf(false) }
    ContextMenuRow(
        icon = Icons.Default.Radio,
        label = "Start radio",
        detail = if (busy) "Finding songs…" else null,
        onClick = {
            if (!busy) {
                busy = true
                start(onDone) {
                    val set = RadioMenu.SETS[item.itemType]
                    val id = item.itemId.toInt()
                    if (set != null) TrackRadioStarter.start(api, coordinator, set, id, item.title)
                    else TrackRadioStarter.start(api, coordinator, id, item.toPlayable())
                }
            }
        },
    )
}

/** a menu's song as it plays; null without a stream to play */
internal fun MediaContextItem.toPlayable(): ActivePlayable? = streamUrl?.takeIf { it.isNotBlank() }?.let { url ->
    ActivePlayable(
        itemType = itemType,
        itemId = itemId,
        title = title,
        subtitle = subtitle,
        artworkUrl = artworkUrl,
        streamUrl = url,
        parentId = parentId,
    )
}

/** Radio beside Play and Shuffle on an album's or an artist's page */
@Composable
internal fun RadioPill(
    set: RadioSet,
    id: Int,
    name: String,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    label: String = "Radio",
    older: (suspend () -> String)? = null,
) {
    if (LocalVisiting.current) return
    val start = rememberRadioStarter()
    var busy by remember(id) { mutableStateOf(false) }
    CinemaMusicActionPill(
        label = if (busy) "Starting…" else label,
        icon = Icons.Default.Radio,
        onClick = {
            if (!busy) {
                busy = true
                start({ busy = false }) { TrackRadioStarter.start(api, coordinator, set, id, name, older) }
            }
        },
    )
}
