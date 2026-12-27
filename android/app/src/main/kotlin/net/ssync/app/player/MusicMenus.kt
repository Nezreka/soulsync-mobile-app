package net.ssync.app.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.LibAlbum
import net.ssync.player.LibArtist

/** a row or card that opens on a press and has its menu on a long one */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.pressOrMenu(menu: MediaContextItem?, onClick: () -> Unit): Modifier {
    val openMenu = LocalMediaContextMenu.current
    val haptic = LocalHapticFeedback.current
    return this.combinedClickable(
        // a tv shows focus by its ring: the default highlight painted a grey box behind the words
        interactionSource = remember { MutableInteractionSource() },
        indication = if (LocalIsTv.current) null else LocalIndication.current,
        onClick = onClick,
        onLongClick = menu?.let {
            {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                openMenu(it)
            }
        },
    )
}

/** an artist's menu in a list: a radio from them, their songs on this phone */
internal fun LibArtist.menu(artworkUrl: String?) = MediaContextItem(
    itemType = "artist",
    itemId = id.toString(),
    title = name,
    artworkUrl = artworkUrl,
)

internal fun tracks(n: Int): String = if (n == 1) "1 track" else "$n tracks"

internal fun LibAlbum.menu(artworkUrl: String?) = MediaContextItem(
    itemType = "album",
    itemId = id.toString(),
    title = title,
    subtitle = artistName.orEmpty(),
    artworkUrl = artworkUrl,
)
