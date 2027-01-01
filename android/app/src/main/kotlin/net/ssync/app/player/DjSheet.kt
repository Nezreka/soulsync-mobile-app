package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AllInclusive
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LooksTwo
import androidx.compose.material.icons.filled.Mood
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.network.VisitPaths
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.DjMode
import net.ssync.player.DjState
import net.ssync.player.MusicQueue

/** what the DJ says about itself. it lives in the playback service (MusicDj), this only shows it */
internal object DjText {
    const val WHAT = "Picks what plays next from your library, by how the songs sound. Your own queue stays."

    /** it only plays songs of this library, in a queue that's yours */
    fun fits(item: ActivePlayable?): Boolean = item != null && item.itemType == "track" && !item.isLiveGuide &&
        item.partyId.isNullOrBlank() && VisitPaths.friendId(item.streamUrl) == null

    /** beside "DJ" in a list */
    fun now(state: DjState): String = state.mode?.name ?: "Off"

    /** the line under the heading */
    fun line(state: DjState, elsewhere: String?): String = when {
        elsewhere != null -> elsewhere
        state.line != null -> state.line.orEmpty()
        state.mode == null -> WHAT
        state.busy -> "Looking for songs\u2026"
        state.ahead == 0 -> "Nothing of its is next. It looks again with every song."
        state.ahead == 1 -> "One of its songs is coming up, marked with headphones in your queue."
        else -> "${state.ahead} of its songs are coming up, marked with headphones in your queue."
    }

    /** the way a song of its was picked. null: it's not one of its */
    fun of(item: ActivePlayable, modes: List<DjMode>?): String? {
        val way = item.djWay ?: return null
        return modes?.firstOrNull { it.id == way }?.name ?: "DJ"
    }
}

private fun iconOf(mode: String): ImageVector = when (mode) {
    "bridge" -> Icons.AutoMirrored.Filled.CompareArrows
    "twin" -> Icons.Default.AllInclusive
    "double" -> Icons.Default.LooksTwo
    "mood" -> Icons.Default.Mood
    "artist" -> Icons.Default.Person
    "era" -> Icons.Default.DateRange
    "surprise" -> Icons.Default.AutoAwesome
    else -> Icons.Default.Headphones
}

/** the DJ: off, or one of the server's ways to pick what plays next */
@Composable
internal fun DjSheet(coordinator: PlaybackCoordinator, onDismiss: () -> Unit, onMix: (() -> Unit)? = null) = AdaptiveTvSheet(onDismissRequest = onDismiss) {
    val state by MusicQueue.dj.collectAsState()
    LaunchedEffect(Unit) { MusicQueue.desk?.offer() }
    val elsewhere = if (coordinator.queueEditable) null else coordinator.queueElsewhere
    DjHead(state, elsewhere)
    val modes = state.modes ?: listOfNotNull(state.mode)
    val at = modes.indexOfFirst { it.id == state.mode?.id }
    // it opens where the one that's on can be seen, and a remote starts there
    val list = rememberLazyListState(if (at > 3) at - 2 else 0)
    val chosen = remember { FocusRequester() }
    if (LocalIsTv.current && at >= 0) LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(140L)
        runCatching { chosen.requestFocus() }
    }
    LazyColumn(Modifier.weight(1f, fill = false).padding(horizontal = 12.dp), state = list, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (elsewhere == null) {
            // there from the start: the ways come later and go in under it. a
            // list keeps its place by the row at the top, and it opened on the
            // row below them
            item(key = "off") {
                DjRow(Icons.Default.PowerSettingsNew, "Off", "Only what you queue.", on = state.mode == null) { MusicQueue.desk?.choose(null) }
            }
            items(modes, key = { it.id }) { mode ->
                val on = state.mode?.id == mode.id
                DjRow(iconOf(mode.id), mode.name, mode.about, on, if (on) Modifier.focusRequester(chosen) else Modifier) { MusicQueue.desk?.choose(mode) }
            }
            if (state.mode != null) item(key = "others") {
                ContextMenuRow(Icons.Default.Refresh, "Pick other songs", detail = "None of the ones waiting now") { MusicQueue.desk?.others() }
            }
        }
        if (onMix != null) item(key = "mix") {
            ContextMenuRow(Icons.Default.Tune, "Crossfade and AutoMix", detail = "How one song goes into the next", onClick = onMix)
        }
        item(key = "end") { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun DjHead(state: DjState, elsewhere: String?) = Row(
    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    val on = state.mode != null
    Box(
        Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(if (on) SoulSyncColors.Accent else Color.White.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center,
    ) {
        if (state.busy) CircularProgressIndicator(Modifier.size(24.dp), color = SoulSyncColors.OnAccent, strokeWidth = 2.5.dp)
        else Icon(Icons.Default.Headphones, null, tint = if (on) SoulSyncColors.OnAccent else Color.White, modifier = Modifier.size(24.dp))
    }
    Column(Modifier.weight(1f)) {
        Text(state.mode?.let { "DJ \u00B7 ${it.name}" } ?: "DJ", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // always room for two lines, or the list under it jumps when it's looking for songs
        Text(
            DjText.line(state, elsewhere), color = SoulSyncColors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, minLines = 2, maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@Composable
private fun DjRow(icon: ImageVector, name: String, about: String, on: Boolean, modifier: Modifier = Modifier, onPick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.18f) else Color.Transparent)
            .dpadFocusable(shape)
            .tvFocusFill(shape)
            .selectable(on, role = Role.RadioButton, onClick = onPick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(Color.White.copy(alpha = if (on) 0.16f else 0.07f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (about.isNotEmpty()) Text(about, color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (on) Icon(Icons.Default.Check, null, tint = SoulSyncColors.AccentLight, modifier = Modifier.size(22.dp))
    }
}
