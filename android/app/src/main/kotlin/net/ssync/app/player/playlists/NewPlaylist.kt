package net.ssync.app.player.playlists

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.app.player.AdaptiveTvSheet
import net.ssync.app.player.together.Field
import net.ssync.app.player.together.Press
import net.ssync.app.player.together.PressButton
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.SongRefPayload

/** its name, and it's there. [songs] go in it at once */
@Composable
internal fun NewPlaylistSheet(api: PlayerApiClient, songs: List<SongRefPayload> = emptyList(), onDismiss: () -> Unit, onMade: (id: Int, name: String) -> Unit) {
    val scope = rememberCoroutineScope()
    val typing = remember { FocusRequester() }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { runCatching { typing.requestFocus() } }

    fun make() {
        if (busy || name.isBlank()) return
        busy = true
        error = null
        scope.launch {
            val answer = api.playlists.create(name.trim(), songs)
            busy = false
            when (answer) {
                is Reply.Ok -> onMade(answer.data, name.trim())
                is Reply.Refused -> error = answer.error.ifBlank { FAILED }
                Reply.Unreachable -> error = FAILED
            }
        }
    }

    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        Column(Modifier.imePadding().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("New playlist", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Field(name, "Give it a name", 200, Modifier.fillMaxWidth().focusRequester(typing), send = ::make) { name = it }
            error?.let { Text(it, color = Color(0xFFFB7185), fontSize = 14.sp) }
            PressButton(if (busy) "Making it…" else "Create", Press.MAIN, Modifier.fillMaxWidth(), enabled = name.isNotBlank() && !busy, onClick = ::make)
        }
    }
}

private const val FAILED = "It couldn't be made. Try again in a moment."

/** the first tile of your playlists */
@Composable
internal fun NewPlaylistTile(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(modifier.clip(shape).clickable(onClickLabel = "New playlist", onClick = onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(shape)
                .background(Color.White.copy(alpha = 0.05f))
                .border(1.dp, Color.White.copy(alpha = 0.12f), shape),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Default.Add, contentDescription = null, tint = SoulSyncColors.AccentLight, modifier = Modifier.size(34.dp)) }
        Text("New playlist", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(top = 8.dp, start = 2.dp))
    }
}
