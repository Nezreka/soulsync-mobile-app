package net.ssync.app.player.speakers

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.SpeakerGroup
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.speakers.OnSpeaker
import net.ssync.player.speakers.Speaker
import net.ssync.player.speakers.Speakers

/** the speaker the music is on, for whatever says so. null: it's on this device */
val LocalSpeaker = compositionLocalOf<OnSpeaker?> { null }

/** what the list of speakers shows and does */
class SpeakerPanel(
    val found: List<Speaker>,
    val looking: Boolean,
    val on: OnSpeaker?,
    /** the last thing that didn't work, with its reason */
    val trouble: String? = null,
    /** three notes are on their way to this one */
    val testing: String? = null,
    val connect: (Speaker) -> Unit = {},
    val leave: () -> Unit = {},
    val test: (Speaker) -> Unit = {},
    val volume: (Int) -> Unit = {},
    val mute: (Boolean) -> Unit = {},
)

/** asks around as long as it's looked at */
@Composable
fun rememberSpeakerPanel(): SpeakerPanel {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val found by Speakers.found.collectAsState()
    val looking by Speakers.looking.collectAsState()
    val on by Speakers.now.collectAsState()
    var trouble by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            Speakers.look(context)
            delay(6000)
        }
    }
    return SpeakerPanel(
        found, looking, on, trouble, testing,
        connect = { speaker ->
            trouble = null
            scope.launch { trouble = Speakers.connect(context, speaker) }
        },
        leave = { trouble = null; Speakers.leave() },
        test = { speaker ->
            if (testing == null) scope.launch {
                trouble = null
                testing = speaker.id
                try {
                    trouble = Speakers.test(speaker)
                } finally {
                    testing = null
                }
            }
        },
        volume = Speakers::volume,
        mute = Speakers::mute,
    )
}

private val CARD = RoundedCornerShape(14.dp)

/** the speakers at home. [closed]: why none of them can be picked now */
@Composable
fun SpeakersSection(p: SpeakerPanel, closed: String? = null) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Speakers", color = SoulSyncColors.TextSoft, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        if (p.looking && p.found.isEmpty()) CircularProgressIndicator(Modifier.size(11.dp), color = SoulSyncColors.TextSoft, strokeWidth = 1.5.dp)
    }
    val on = p.on?.takeIf { it.ready }
    if (on != null) Playing(on, p)
    p.trouble?.let {
        Text(it, color = SoulSyncColors.Danger, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
    val others = p.found.filter { it.id != on?.speaker?.id }
    when {
        closed != null -> Small(closed)
        others.isNotEmpty() -> others.forEach { Offered(it, p) }
        on == null -> Small(if (p.looking) "Asking around…" else "No speaker answered. Sonos, and receivers or speakers with DLNA, show up here when they're on the same Wi-Fi.")
    }
}

@Composable
private fun Small(text: String) = Text(text, color = SoulSyncColors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)

@Composable
private fun Badge(icon: ImageVector) = Box(Modifier.size(36.dp).clip(CircleShape).background(SoulSyncColors.Accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
    Icon(icon, null, tint = SoulSyncColors.AccentLight, modifier = Modifier.size(20.dp))
}

/** "Sonos One · with Bath and Den" */
internal fun aboutLine(s: Speaker): String {
    val with = s.with.takeIf { it.isNotEmpty() }?.let { "with " + if (it.size == 1) it[0] else it.dropLast(1).joinToString(", ") + " and " + it.last() }
    return listOfNotNull(s.about.takeIf { it.isNotBlank() && it != s.name }, with).joinToString(" · ")
}

@Composable
private fun Names(s: Speaker, modifier: Modifier, line: String = aboutLine(s)) = Column(modifier) {
    Text(s.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (line.isNotEmpty()) Text(line, color = SoulSyncColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Offered(s: Speaker, p: SpeakerPanel) {
    val asking = p.on?.let { !it.ready && it.speaker.id == s.id } == true
    val free = p.testing == null && p.on?.ready != false
    Row(
        Modifier.fillMaxWidth().tvArtFocus(CARD).clip(CARD).background(Color.White.copy(alpha = 0.06f)).border(1.dp, Color.White.copy(alpha = 0.10f), CARD)
            .clickable(enabled = !asking, onClickLabel = "Play on ${s.title}", role = Role.Button) { p.connect(s) }
            .heightIn(min = 60.dp).padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Badge(if (s.with.isEmpty()) Icons.Default.Speaker else Icons.Default.SpeakerGroup)
        Names(s, Modifier.weight(1f).padding(vertical = 10.dp), if (asking) "Getting it ready…" else aboutLine(s))
        if (asking || p.testing == s.id) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(18.dp), color = SoulSyncColors.AccentLight, strokeWidth = 2.dp)
        } else Box(
            Modifier.heightIn(min = 48.dp).clip(CircleShape).dpadFocusable(CircleShape)
                .clickable(enabled = free, onClickLabel = "Play three notes on ${s.title}", role = Role.Button) { p.test(s) }.padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) { Text("Test", color = if (free) SoulSyncColors.AccentLight else SoulSyncColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun Playing(on: OnSpeaker, p: SpeakerPanel) = Column(
    Modifier.fillMaxWidth().clip(CARD).background(SoulSyncColors.Accent.copy(alpha = 0.12f)).border(1.dp, SoulSyncColors.Accent.copy(alpha = 0.55f), CARD)
        .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 6.dp),
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Badge(if (on.speaker.with.isEmpty()) Icons.Default.Speaker else Icons.Default.SpeakerGroup)
        Names(on.speaker, Modifier.weight(1f))
        Row(
            Modifier.heightIn(min = 48.dp).clip(CircleShape).dpadFocusable(CircleShape).clickable(onClickLabel = "Play on this phone again", role = Role.Button) { p.leave() }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Default.PhoneAndroid, null, tint = SoulSyncColors.AccentLight, modifier = Modifier.size(16.dp))
            Text("Play here", color = SoulSyncColors.AccentLight, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    val volume = on.volume
    if (volume == null) {
        Text("This one keeps its volume to itself.", color = SoulSyncColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp, top = 2.dp))
        return@Column
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { p.mute(!on.muted) }, modifier = Modifier.size(48.dp).dpadFocusable(CircleShape)) {
            Icon(
                if (on.muted || volume == 0) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                if (on.muted) "Unmute ${on.speaker.title}" else "Mute ${on.speaker.title}", tint = if (on.muted) SoulSyncColors.TextSecondary else Color.White, modifier = Modifier.size(20.dp),
            )
        }
        Slider(
            value = if (on.muted) 0f else volume / 100f,
            onValueChange = { p.volume(Math.round(it * 100)) },
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = SoulSyncColors.AccentLight, inactiveTrackColor = Color.White.copy(alpha = 0.18f)),
            modifier = Modifier.weight(1f).semantics { contentDescription = "Volume of ${on.speaker.title}" },
        )
        Text(
            if (on.muted) "0" else "$volume", color = SoulSyncColors.TextSoft, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End,
            modifier = Modifier.width(34.dp).padding(end = 8.dp),
        )
    }
}

/** tells everything in [content] which speaker is on, and says so when one leaves by itself */
@Composable
fun SpeakerHost(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val on by Speakers.now.collectAsState()
    LaunchedEffect(Unit) {
        Speakers.said.collect { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show() }
    }
    CompositionLocalProvider(LocalSpeaker provides on, content = content)
}
