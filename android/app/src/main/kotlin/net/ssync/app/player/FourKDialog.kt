package net.ssync.app.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient

/**
 * "Convert this 4K video?": the server asks before converting a 4K file for
 * a screen that can't play it (auto quality). convert, play the original
 * when the device might manage it, or ask for a smaller copy in another
 * library; remember for this device keeps the answer.
 */
@Composable
fun FourKDialogHost(api: PlayerApiClient) {
    val open by FourKAsk.open.collectAsState()
    val (q, _) = open ?: return
    var remember by remember(q) { mutableStateOf(false) }
    var copy by remember(q) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { FourKAsk.answer(null, false) },
        title = { Text(if (q.never) "This server doesn't convert 4K" else "Convert this 4K video?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(q.message)
                if ("get_copy" in q.options && q.copyLibraryId != null && q.itemId != null) {
                    if (copy == null) {
                        OutlinedButton(onClick = {
                            copy = "Asking…"
                            scope.launch {
                                val res = api.requestCopy(q.itemId!!, q.copyLibraryId!!)
                                copy = if (res is MusicApiResult.Success) {
                                    "Asked for a copy in ${q.copyLibrary}. Next time it plays without converting."
                                } else {
                                    "Couldn't ask for it."
                                }
                            }
                        }) { Text("Get a copy in ${q.copyLibrary}") }
                    } else {
                        Text(copy!!)
                    }
                }
                if ("original" in q.options) {
                    OutlinedButton(onClick = { FourKAsk.answer("original", remember) }) {
                        Text("Play the original")
                    }
                }
                if ("convert" in q.options || "original" in q.options) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = remember, onCheckedChange = { remember = it })
                        Text("Remember for this device")
                    }
                }
            }
        },
        confirmButton = {
            if ("convert" in q.options) {
                TextButton(onClick = { FourKAsk.answer("convert", remember) }) {
                    Text("Convert to ${q.quality}")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { FourKAsk.answer(null, false) }) { Text("Not now") }
        },
    )
}
