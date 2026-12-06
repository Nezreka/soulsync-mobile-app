package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.TitleVersion

/** every copy of a movie or episode (empty until read, or when the server is older) */
@Composable
internal fun rememberTitleVersions(api: PlayerApiClient, kind: String, id: Int): List<TitleVersion> {
    var versions by remember(kind, id) { mutableStateOf<List<TitleVersion>>(emptyList()) }
    LaunchedEffect(kind, id) {
        (api.fetchVersions(kind, id.toString()) as? MusicApiResult.Success)?.let { versions = it.data }
    }
    return versions
}

/** "4K · Dolby Vision · Atmos 7.1" */
internal fun versionHeadline(v: TitleVersion): String = listOfNotNull(
    when {
        (v.height ?: 0) >= 2000 -> "4K"
        v.height != null -> "${v.height}p"
        else -> v.resolution
    },
    v.dynamicRange?.takeIf { it.isNotBlank() && !it.equals("sdr", true) }?.let { prettyRange(it) },
    audioWords(v),
    v.videoCodec?.uppercase(),
).joinToString("  ·  ")

/** "4K Movies · 58.2 GB · Extended Edition" */
internal fun versionDetail(v: TitleVersion): String = listOfNotNull(
    v.library,
    v.sizeBytes?.takeIf { it > 0 }?.let { gb -> "%.1f GB".format(gb / 1_000_000_000.0) },
    v.edition?.takeIf { it.isNotBlank() },
).joinToString("  ·  ").ifBlank { v.fileName.orEmpty() }

private fun prettyRange(r: String): String = when (r.lowercase()) {
    "dv", "dolby vision", "dovi" -> "Dolby Vision"
    "hdr10+", "hdr10plus" -> "HDR10+"
    "hdr", "hdr10" -> "HDR10"
    "hlg" -> "HLG"
    else -> r.uppercase()
}

private fun audioWords(v: TitleVersion): String? {
    val ch = v.audioChannels?.toInt()
    val layout = when (ch) {
        null -> null
        8 -> "7.1"
        6 -> "5.1"
        2 -> "Stereo"
        1 -> "Mono"
        else -> "${ch}ch"
    }
    val codec = v.audioCodec?.uppercase()?.takeIf { it.isNotBlank() }
    return when {
        v.atmos -> listOfNotNull("Atmos", layout).joinToString(" ")
        layout != null && codec != null -> "$codec $layout"
        else -> layout ?: codec
    }
}

/**
 * Play version: every copy, best first. a side panel on a tv (d-pad, Back
 * closes it), a sheet on a phone. [playingFileId] marks the one playing.
 */
@Composable
internal fun PlayVersionSheet(
    title: String,
    versions: List<TitleVersion>,
    playingFileId: Int? = null,
    onPick: (TitleVersion) -> Unit,
    onDismiss: () -> Unit,
) {
    val first = remember { FocusRequester() }
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Play version", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text(title, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            versions.forEachIndexed { i, v ->
                var focused by remember { mutableStateOf(false) }
                val playing = v.fileId == playingFileId
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                        .onFocusChanged { focused = it.isFocused }
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            when {
                                focused -> Color.White
                                playing -> SoulSyncColors.Accent.copy(alpha = 0.25f)
                                else -> Color.White.copy(alpha = 0.06f)
                            },
                        )
                        .border(1.dp, Color.White.copy(alpha = if (focused) 0f else 0.08f), RoundedCornerShape(12.dp))
                        .clickable { onPick(v) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = if (focused) SoulSyncColors.Ink else Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(22.dp),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            versionHeadline(v) + if (playing) "   (playing)" else "",
                            color = if (focused) SoulSyncColors.Ink else Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            versionDetail(v),
                            color = if (focused) SoulSyncColors.Ink.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.6f),
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(versions.size) {
        delay(80L)
        runCatching { first.requestFocus() }
    }
}
