package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.ShowSeasons

/** the words of each choice, the same as on the web */
internal fun seasonWords(s: ShowSeasons): Pair<String, String> = when (s) {
    ShowSeasons.ALL -> "All seasons" to "Everything that has aired"
    ShowSeasons.FIRST -> "First season" to "Try it out before committing"
    ShowSeasons.LATEST -> "Latest season" to "Catch up on the newest one"
    ShowSeasons.NEW -> "Only new episodes" to "Nothing old, just what airs from now"
}

/**
 * which seasons of a show to get or ask for (#3082). [mayFollow]: the server
 * can leave new episodes out; an older one always brings them, so there's no
 * switch for it there. [onAsk]'s second word is null when nobody was asked.
 */
@Composable
internal fun AskShowSheet(
    title: String,
    gets: Boolean,
    mayFollow: Boolean,
    onDismiss: () -> Unit,
    onAsk: (ShowSeasons, Boolean?) -> Unit,
) {
    var seasons by remember { mutableStateOf(ShowSeasons.ALL) }
    // null until somebody sets it: it goes along with the seasons till then
    var follow by remember { mutableStateOf<Boolean?>(null) }
    // a tv shows all of it at once: a button below the edge is one nobody knows of
    val tv = LocalIsTv.current
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = if (tv) 0.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(if (tv) 6.dp else 8.dp),
        ) {
            Text("Which seasons?", color = Color.White, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
            Text(title, color = SoulSyncColors.TextSoft, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 6.dp))
            ShowSeasons.entries.forEach { s -> SeasonChoice(s, s == seasons) { seasons = s } }
            // only new episodes without new episodes would be nothing
            if (mayFollow && seasons != ShowSeasons.NEW) {
                NewEpisodesRow(follow ?: seasons.withNewEpisodes) { follow = it }
            }
            TvAwareButton(
                onClick = {
                    onAsk(seasons, if (mayFollow && seasons != ShowSeasons.NEW) follow ?: seasons.withNewEpisodes else null)
                },
                modifier = Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 46.dp).dpadFocusable(),
                colors = ButtonDefaults.buttonColors(containerColor = SoulSyncColors.Accent, contentColor = SoulSyncColors.OnAccent),
            ) {
                Text(if (gets) "Get show" else "Request show", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SeasonChoice(s: ShowSeasons, on: Boolean, onPick: () -> Unit) {
    val (name, hint) = seasonWords(s)
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.04f))
            .border(1.dp, if (on) SoulSyncColors.Accent.copy(alpha = 0.55f) else SoulSyncColors.Line, shape)
            .dpadFocusable(shape)
            .selectable(selected = on, role = Role.RadioButton, onClick = onPick)
            .padding(horizontal = 14.dp, vertical = if (LocalIsTv.current) 8.dp else 11.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(name, color = Color.White, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold)
        Text(hint, color = SoulSyncColors.TextSoft, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

/** the whole row is the switch: one stop for a remote */
@Composable
private fun NewEpisodesRow(on: Boolean, onChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .padding(top = 4.dp)
            .fillMaxWidth()
            .clip(shape)
            .dpadFocusable(shape)
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("New episodes too", color = Color.White, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
            Text("As they come out, later seasons included", color = SoulSyncColors.TextSoft, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Switch(
            checked = on,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = SoulSyncColors.Accent,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                uncheckedBorderColor = Color.White.copy(alpha = 0.18f),
            ),
        )
    }
}
