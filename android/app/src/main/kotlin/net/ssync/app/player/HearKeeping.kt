package net.ssync.app.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.HearResult
import net.ssync.player.HearWish
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient

/**
 * keep a found song: like it, or wish for it when it isn't here. the same two
 * buttons over the lock screen and on the Hear page.
 *
 * the phone only says which song. the server looks up the rest, and when it
 * isn't sure it says no: its words are the note under the buttons.
 */
internal class HearKeeping(
    private val scope: CoroutineScope,
    private val song: HearResult,
    private val onLike: suspend (HearResult, Boolean) -> MusicApiResult<Boolean>,
    private val onWish: suspend (HearResult) -> MusicApiResult<HearWish>,
    private val onDeviceRevoked: () -> Unit,
    private val onHeart: (Boolean) -> Unit = {},
) {
    constructor(
        scope: CoroutineScope, song: HearResult, api: PlayerApiClient, onDeviceRevoked: () -> Unit, onHeart: (Boolean) -> Unit = {},
    ) : this(scope, song, api.hear::like, api.hear::wish, onDeviceRevoked, onHeart)

    enum class Doing { LIKE, WISH }

    /** null: this server has no such button */
    var liked by mutableStateOf(song.liked)
        private set
    var wanted by mutableStateOf(song.wanted.takeIf { !song.inLibrary })
        private set
    var doing by mutableStateOf<Doing?>(null)
        private set
    var note by mutableStateOf<String?>(null)
        private set

    val any: Boolean get() = liked != null || wanted != null

    /** the song with what was done to it, for the next page that shows it */
    val now: HearResult get() = song.copy(liked = liked, wanted = wanted ?: song.wanted)

    fun like() {
        val on = !(liked ?: return)
        ask(Doing.LIKE, { onLike(song, on) }) {
            liked = it
            onHeart(it)
        }
    }

    fun wish() {
        if (wanted != false) return
        ask(Doing.WISH, { onWish(song) }) {
            wanted = !it.owned
            note = it.says()
        }
    }

    private fun <T> ask(what: Doing, send: suspend () -> MusicApiResult<T>, done: (T) -> Unit) {
        // one at a time: a second tap is impatience, not another wish
        if (doing != null) return
        doing = what
        note = null
        scope.launch {
            val said = send()
            doing = null
            when (said) {
                is MusicApiResult.Success -> done(said.data)
                is MusicApiResult.Error -> note = said.message
                MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HearKeepButtons(kept: HearKeeping, centred: Boolean = false) {
    if (!kept.any) return
    Column(
        horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp, if (centred) Alignment.CenterHorizontally else Alignment.Start),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            kept.liked?.let { on ->
                KeepButton(
                    if (on) Icons.Default.Favorite else Icons.Default.FavoriteBorder, if (on) "Liked" else "Like",
                    on = on, busy = kept.doing == HearKeeping.Doing.LIKE, onClick = kept::like,
                )
            }
            kept.wanted?.let { on ->
                KeepButton(
                    if (on) Icons.Default.Bookmark else Icons.Default.BookmarkBorder, if (on) "On your wishlist" else "Add to wishlist",
                    on = on, busy = kept.doing == HearKeeping.Doing.WISH, onClick = if (on) null else kept::wish,
                )
            }
        }
        kept.note?.let {
            Text(it, color = SoulSyncColors.TextSoft, fontSize = 13.sp, lineHeight = 18.sp, textAlign = if (centred) TextAlign.Center else TextAlign.Start)
        }
    }
}

@Composable
private fun KeepButton(icon: ImageVector, label: String, on: Boolean, busy: Boolean, onClick: (() -> Unit)?) {
    val lit = SoulSyncColors.AccentLight
    Row(
        modifier = Modifier
            .dpadFocusable(CircleShape)
            .clip(CircleShape)
            .background(if (on) lit.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f))
            .border(BorderStroke(1.dp, if (on) lit.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.14f)), CircleShape)
            .clickable(enabled = onClick != null && !busy, role = Role.Button) { onClick?.invoke() }
            .heightIn(min = 48.dp)
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = lit, strokeWidth = 2.dp)
        else Icon(icon, contentDescription = null, tint = if (on) lit else Color.White, modifier = Modifier.size(20.dp))
        Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}
