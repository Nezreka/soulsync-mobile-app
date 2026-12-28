package net.ssync.app.player

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.ShareLinkAsk
import net.ssync.player.ShareLinkMade
import net.ssync.player.ShareLinks

/** whether this profile may make one-time links, asked once and forgotten with the profile */
object ShareLinksHub {
    var allowed by mutableStateOf<Boolean?>(null)
        private set
    private var asking = false

    suspend fun ensure(api: PlayerApiClient) {
        if (allowed != null || asking) return
        asking = true
        try {
            allowed = ShareLinks.allowed(api.fetchShareLinks())
        } finally {
            asking = false
        }
    }

    fun forget() {
        allowed = null
    }
}

private val RULES = listOf(
    "It works once. Whoever presses Play first has it.",
    "They have 24 hours to press Play, then 24 hours to watch as often as they like.",
    "Closing the tab ends it, and so can you.",
)

internal const val NOTHING_SENDS = "Nothing on this phone can send it. Copy it instead."

/** the phone's own "share with" page. false: it has none */
internal fun sendLink(context: Context, made: ShareLinkMade): Boolean {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, made.link.title)
        .putExtra(Intent.EXTRA_TEXT, made.url)
    return runCatching { context.startActivity(Intent.createChooser(send, null)) }.isSuccess
}

/** a new link's address, and what to know before it's sent. [once]: pressing play uses it up */
@Composable
internal fun ColumnScope.LinkReady(made: ShareLinkMade, once: Boolean = true) {
    SelectionContainer {
        Text(
            made.url,
            color = SoulSyncColors.AccentLight, fontSize = 13.sp,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .border(1.dp, SoulSyncColors.Line, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
        )
    }
    ShareLinks.warnings(made, once).forEach { (heading, rest) ->
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x1FFFB454))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(heading, color = Color(0xFFFFC77D), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Text(rest, color = SoulSyncColors.TextSoft, fontSize = 12.5.sp)
        }
    }
}

/** make a one-time link to a title and hand it to someone, the phone's own way */
@Composable
fun ShareLinkSheet(
    api: PlayerApiClient,
    ask: ShareLinkAsk,
    title: String,
    subtitle: String?,
    artwork: String?,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var made by remember { mutableStateOf<ShareLinkMade?>(null) }
    var busy by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AdaptiveTvSheet(onDismissRequest = onDismiss, containerColor = SoulSyncColors.Panel2, contentColor = Color.White) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Share a one-time link", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(
                    "For someone with no account here. It opens in a browser and plays only this.",
                    color = SoulSyncColors.TextSecondary, fontSize = 13.sp,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.06f))) {
                    SoulSyncArtwork(url = artwork, contentDescription = null, modifier = Modifier.fillMaxSize())
                }
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!subtitle.isNullOrBlank()) {
                        Text(subtitle, color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            val ready = made
            if (ready != null) {
                LinkReady(ready)
            }

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                RULES.forEach {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("\u2022", color = SoulSyncColors.TextSoft, fontSize = 13.sp)
                        Text(it, color = SoulSyncColors.TextSoft, fontSize = 13.sp)
                    }
                }
            }
            error?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 13.sp) }

            fun run(work: suspend () -> Unit) {
                if (busy) return
                busy = true
                error = null
                scope.launch {
                    try {
                        work()
                    } finally {
                        busy = false
                    }
                }
            }
            val wide = Modifier.fillMaxWidth().height(50.dp)
            val main = ButtonDefaults.buttonColors(containerColor = SoulSyncColors.Accent, contentColor = SoulSyncColors.OnAccent)
            if (ready == null) {
                Button(
                    onClick = {
                        run {
                            when (val r = api.createShareLink(ask)) {
                                is MusicApiResult.Success -> made = r.data
                                is MusicApiResult.Error -> error = r.message
                                MusicApiResult.DeviceRevoked -> onDismiss()
                            }
                        }
                    },
                    enabled = !busy, modifier = wide, colors = main,
                ) { Text(if (busy) "Making it\u2026" else "Make the link", fontWeight = FontWeight.SemiBold) }
            } else {
                Button(
                    onClick = { if (!sendLink(context, ready)) error = NOTHING_SENDS },
                    modifier = wide, colors = main,
                ) { Text("Send it\u2026", fontWeight = FontWeight.SemiBold) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(
                        onClick = {
                            run {
                                when (val r = api.endShareLink(ready.link.id)) {
                                    is MusicApiResult.Error -> error = r.message
                                    else -> onDismiss()
                                }
                            }
                        },
                        enabled = !busy,
                    ) { Text("End this link", color = Color(0xFFFF8A80)) }
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(ready.url))
                        copied = true
                    }) { Text(if (copied) "Copied" else "Copy it", color = SoulSyncColors.AccentLight) }
                }
            }
        }
    }
}
