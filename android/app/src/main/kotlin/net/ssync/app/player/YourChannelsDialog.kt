package net.ssync.app.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.SavedGuideChannel

/** the guide's button to the channels you made */
@Composable
internal fun YourChannelsPill(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, SoulSyncColors.Line, CircleShape)
            .dpadFocusable(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
    ) {
        Text("Your Channels", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * every channel you made, to change (its name, what's on it, how it airs) or
 * delete. one with nothing to air right now isn't in the guide, so this is
 * the way to it (the web guide's Your channels)
 */
@Composable
internal fun YourChannelsDialog(
    channels: List<SavedGuideChannel>,
    showTitle: (Int) -> String?,
    api: PlayerApiClient,
    onEdit: (SavedGuideChannel) -> Unit,
    onMake: () -> Unit,
    onDeleted: (id: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    // delete asks twice: the button says so before it does anything
    var asking by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val topFocus = remember { FocusRequester() }
    // the row deleted took the focus with it: back to the top, not nowhere
    LaunchedEffect(channels.size) {
        delay(60)
        runCatching { topFocus.requestFocus() }
    }
    fun delete(ch: SavedGuideChannel) {
        if (deleting != null) return
        if (asking != ch.id) {
            asking = ch.id
            return
        }
        deleting = ch.id
        problem = null
        scope.launch {
            val r = api.deleteSavedGuideChannel(ch.id)
            deleting = null
            asking = null
            when (r) {
                is MusicApiResult.Success -> onDeleted(ch.id)
                is MusicApiResult.Error -> problem = r.message
                MusicApiResult.DeviceRevoked -> Unit
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = SoulSyncColors.BgPrimary),
            border = BorderStroke(1.dp, SoulSyncColors.Line),
            modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 14.dp, vertical = 20.dp),
        ) {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item("head") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Your channels",
                            color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onDismiss, modifier = Modifier.focusRequester(topFocus).dpadFocusable(CircleShape)) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                        }
                    }
                }
                if (channels.isEmpty()) {
                    item("none") {
                        Text("Channels you make show up here, to change or delete.", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
                    }
                }
                items(channels, key = { "c-${it.id}" }) { ch ->
                    YourChannelRow(
                        name = ch.spec.name.ifBlank { "Channel" },
                        about = listOfNotNull(
                            if (ch.scope == "server") "For everyone" else null,
                            buildSpecBlurb(ch.spec, ch.spec.show?.let(showTitle)).ifBlank { null },
                        ).joinToString(" \u00b7 "),
                        deleteLabel = when {
                            deleting == ch.id -> "Deleting\u2026"
                            asking == ch.id -> "Press again to delete"
                            else -> "Delete"
                        },
                        asking = asking == ch.id,
                        onEdit = { asking = null; onEdit(ch) },
                        onDelete = { delete(ch) },
                    )
                }
                problem?.let { p -> item("problem") { Text(p, color = Color(0xFFFBBF24), fontSize = 12.sp) } }
                item("make") {
                    TvAwareButton(
                        onClick = onMake,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = SoulSyncColors.Accent, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(44.dp).dpadFocusable(CircleShape),
                    ) { Text("Make a channel", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

@Composable
private fun YourChannelRow(
    name: String,
    about: String,
    deleteLabel: String,
    asking: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (about.isNotBlank()) {
                Text(about, color = SoulSyncColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        RowPill("Edit", danger = false, onClick = onEdit)
        RowPill(deleteLabel, danger = asking, onClick = onDelete)
    }
}

@Composable
private fun RowPill(label: String, danger: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (danger) Color(0xFFB91C1C) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, SoulSyncColors.Line, CircleShape)
            .dpadFocusable(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
