package net.ssync.app.player

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.HearResult
import net.ssync.player.HeardSong
import net.ssync.player.HeardSongs
import net.ssync.player.PlayerApiClient

/** what the page says under the button */
internal class HearSays(val title: String, val text: String?)

internal fun HearUi.says(tooQuiet: Boolean): HearSays = when (this) {
    is HearUi.Listening -> when {
        searching && others -> HearSays("Searching...", "Your own library doesn't know it. Your server asks other SoulSync libraries.")
        searching -> HearSays("Searching...", "Your server has the sound. You can put the phone down.")
        others -> HearSays("Listening...", "Your own library doesn't know it yet. Other SoulSync libraries are asked too.")
        tooQuiet -> HearSays("Listening...", "It's very quiet here. Hold the phone closer to the music.")
        else -> HearSays("Listening...", "Hold your phone up to the music.")
    }
    is HearUi.NoMatch -> HearSays("No match", "Nothing that answered knows that one. A rare song, a quiet room or a short listen can do that.")
    HearUi.CouldntHear -> HearSays("Couldn't hear it well enough", "Move closer to the music and keep other noise down, then try again.")
    is HearUi.Failed -> HearSays("That didn't work", why)
    else -> HearSays("Tap to listen", "Hold your phone up to a song and Hear asks your SoulSync what it is.")
}

/** the button with its words. one button from the tap to the answer: over the lock screen and on the Hear page */
@Composable
internal fun HearButton(ui: HearUi, live: HearLive, tooQuiet: Boolean, onTap: () -> Unit) = Column(
    Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    val hearing = ui as? HearUi.Listening
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        HearOrb(
            mood = when {
                hearing == null -> OrbMood.REST
                hearing.searching -> OrbMood.SEARCH
                else -> OrbMood.LISTEN
            },
            live = live,
            label = when {
                hearing == null -> "Listen"
                hearing.searching -> "Stop looking"
                else -> "Stop listening"
            },
            onClick = onTap,
            size = min(maxWidth, 340.dp),
        )
    }
    AnimatedContent(
        targetState = ui.says(tooQuiet),
        contentKey = { it.title + it.text },
        transitionSpec = { fadeIn(tween(280, delayMillis = 90)) togetherWith fadeOut(tween(160)) },
        contentAlignment = Alignment.TopCenter,
        label = "hearWords",
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    ) { HearWords(it.title, it.text) }
}

/** the page while it has no song to show */
@Composable
internal fun HearStage(
    ui: HearUi,
    listening: HearListening,
    heard: HearHeard?,
    api: PlayerApiClient,
    onTap: () -> Unit,
    onSearch: () -> Unit,
    onSong: (HearResult) -> Unit,
) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(20.dp),
) {
    HearTitle(null)
    HearButton(ui, listening.live, listening.tooQuiet, onTap)
    HearHelp(ui, onSearch, onTap)
    if (ui == HearUi.Idle) {
        Text(
            "Up to ${HearRecorder.MAX_SECONDS} seconds, and only after you tap.",
            color = SoulSyncColors.TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center,
        )
        heard?.takeIf { it.songs.isNotEmpty() }?.let { HeardBefore(it, api, onSong) }
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().clip(CARD).background(Color.White.copy(alpha = 0.05f))) { HearOutsideRows() }
    }
}

@Composable
internal fun HearTitle(back: (@Composable () -> Unit)?) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
) {
    back?.invoke()
    Text("Hear", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
}

/** when it came to nothing: what can be done about it */
@Composable
private fun HearHelp(ui: HearUi, onSearch: () -> Unit, onAgain: () -> Unit) {
    val context = LocalContext.current
    val visiting = LocalVisiting.current
    if (ui is HearUi.NoMatch && !ui.askedOthers) Text(
        "Only your own library was asked. To ask other people's too, turn on Ask other servers too in SoulSync under Settings, Connections, MetaSync.",
        color = SoulSyncColors.TextSecondary, fontSize = 13.sp, lineHeight = 19.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 400.dp),
    )
    val help = buildList<Pair<String, () -> Unit>> {
        if (ui !is HearUi.NoMatch && ui != HearUi.CouldntHear && ui !is HearUi.Failed) return@buildList
        add("Try again" to onAgain)
        // search at a friend's place searches their catalogue, not the one this answer came from
        if (ui is HearUi.NoMatch && !visiting) add("Type to search" to onSearch)
        if (ui is HearUi.Failed && ui.settings) add("App settings" to {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            }
            Unit
        })
    }
    if (help.isNotEmpty()) HearPills(help)
}

/** said once, before the very first listen: what happens to the sound */
@Composable
internal fun HearFirstAsk(onYes: () -> Unit, onNo: () -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp),
) {
    HearTitle(null)
    Column(Modifier.widthIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Text("Before the first listen", color = Color.White, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
        Promise(
            Icons.Default.Mic, "Only to your own server",
            "Hear sends a few seconds of sound to your SoulSync, and only after you tap.",
        )
        Promise(
            Icons.Default.Fingerprint, "The sound is thrown away",
            "Your server turns it into fingerprint hashes. Nothing is stored.",
        )
        Promise(
            Icons.Default.Groups, "Others can be asked",
            "When the song isn't in your library, your server can ask other SoulSync libraries. Only the hashes travel, never the sound. " +
                "A library that answers learns that someone is hearing that song right now.",
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MainButton(HearMain(Icons.Default.Mic, "I understand, start listening", run = onYes), full = true, Modifier.fillMaxWidth())
            Text(
                "Not now", color = Color.White.copy(alpha = 0.78f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.dpadFocusable(CircleShape).clip(CircleShape).clickable(role = Role.Button, onClick = onNo).padding(horizontal = 26.dp, vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun Promise(icon: ImageVector, title: String, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(SoulSyncColors.Accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = SoulSyncColors.AccentLight, modifier = Modifier.size(22.dp))
    }
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(text, color = SoulSyncColors.TextSoft, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

private val CARD = RoundedCornerShape(20.dp)
private const val FIRST_FEW = 5

/** the songs found so far. tap one and it's there again, with everything you can do with it */
@Composable
private fun HeardBefore(heard: HearHeard, api: PlayerApiClient, onSong: (HearResult) -> Unit) {
    var all by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    val now = remember(heard.songs) { System.currentTimeMillis() }
    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Heard before", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Kept on this phone only.", color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
            }
            Row(
                Modifier.dpadFocusable(CircleShape).clip(CircleShape).clickable(role = Role.Button) { if (sure) heard.clear() else sure = true }
                    .heightIn(min = 44.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = SoulSyncColors.TextSoft, modifier = Modifier.size(20.dp))
                Text(if (sure) "Clear them all?" else "Clear", color = SoulSyncColors.TextSoft, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Column(Modifier.fillMaxWidth().clip(CARD).background(Color.White.copy(alpha = 0.05f)).padding(vertical = 6.dp)) {
            heard.songs.take(if (all) HeardSongs.MOST else FIRST_FEW).forEach { HeardRow(it, api, now) { onSong(it.song) } }
            if (!all && heard.songs.size > FIRST_FEW) Text(
                "Show all ${heard.songs.size}", color = SoulSyncColors.AccentLight, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().dpadFocusable(CARD).clickable(role = Role.Button) { all = true }.padding(vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun HeardRow(it: HeardSong, api: PlayerApiClient, now: Long, onTap: () -> Unit) {
    val song = it.song.recording ?: return
    Row(
        Modifier.fillMaxWidth().tvArtFocus(CARD).clickable(role = Role.Button, onClick = onTap).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SoulSyncArtwork(
            url = it.song.hearCover(api), contentDescription = null, fallbackIcon = Icons.Default.MusicNote, maxPx = 160,
            modifier = Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(song.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // a long name gives way, when it was stays readable
            Row {
                Text(
                    song.artist, color = SoulSyncColors.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(" · ${HeardSongs.ago(it.at, now)}", color = SoulSyncColors.TextSecondary, fontSize = 13.sp, maxLines = 1)
            }
        }
        if (it.song.liked == true) Icon(Icons.Default.Favorite, contentDescription = "Liked", tint = SoulSyncColors.AccentLight, modifier = Modifier.size(18.dp))
    }
}

/** its cover: your own album's, else the one the answer came with */
internal fun HearResult.hearCover(api: PlayerApiClient): String? =
    openAlbumId?.let { api.artwork.albumArtwork(it) } ?: api.artwork.resolve(recording?.imageUrl)
