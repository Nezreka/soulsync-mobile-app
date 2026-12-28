package net.ssync.app.player.eq

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.SpeakerGroup
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.app.player.FullScreenDialog
import net.ssync.app.player.VolumeControl
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlayerVolumes
import net.ssync.player.direct.DirectSound
import net.ssync.player.direct.DirectWords
import net.ssync.player.direct.UsbDac
import net.ssync.player.eq.AudioOutput
import net.ssync.player.eq.EqSetting
import net.ssync.player.eq.EqSliders
import net.ssync.player.eq.EqWords
import net.ssync.player.eq.MusicEqualizer
import kotlin.math.abs

internal val INK = Color(0xFF0B0C12)

/** "Bass boost", or "Off": what a row that opens the equalizer says */
@Composable
internal fun equalizerNow(): String {
    val eq = MusicEqualizer.of(LocalContext.current)
    val book by eq.book.collectAsState()
    val output by eq.output.collectAsState()
    if (book.straight(output)) return DirectWords.TITLE
    return book.of(output).let { listOfNotNull(it.name().takeIf { _ -> it.on }, "effects".takeIf { _ -> it.effects.any }) }
        .joinToString(" + ").ifEmpty { "Off" }.replaceFirstChar(Char::uppercase)
}

/**
 * the music's equalizer and volume, the whole screen: a preset, a curve of
 * one's own, or the one for the headphones that are on.
 * [api]: the person's own server, which keeps their curves
 */
@Composable
internal fun EqualizerSheet(api: PlayerApiClient, casting: Boolean = false, finding: Boolean = false, onDismiss: () -> Unit) {
    val eq = MusicEqualizer.of(LocalContext.current)
    var find by rememberSaveable { mutableStateOf(finding) }
    var said by remember { mutableStateOf<String?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(eq, api) {
        MusicEqualizer.look()
        eq.follow(api.equalizer) { trouble = it }
    }
    DisposableEffect(eq, api) { onDispose { eq.leave(api.equalizer) } }
    FullScreenDialog({ if (find) find = false else onDismiss() }) {
        val edge = if (LocalIsTv.current) Modifier.padding(horizontal = 48.dp, vertical = 27.dp) else Modifier.safeDrawingPadding()
        Box(Modifier.fillMaxSize().background(INK).then(edge)) {
            if (find) {
                EqFinder(api.equalizer, onBack = { find = false }) { name, file ->
                    eq.add(name, file.preampDb, file.bands)
                    said = file.leftOut()
                    find = false
                }
            } else {
                EqPage(eq, casting, said ?: trouble, onFind = { find = true }, onDismiss = onDismiss)
            }
        }
    }
}

@Composable
private fun EqPage(eq: MusicEqualizer, casting: Boolean, said: String?, onFind: () -> Unit, onDismiss: () -> Unit) {
    val book by eq.book.collectAsState()
    val output by eq.output.collectAsState()
    val setting = book.of(output)
    val hand = remember(setting.curve?.id) { EqHand() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tall = maxHeight
        if (maxWidth > 560.dp && maxWidth > maxHeight) Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1.15f).fillMaxHeight().padding(bottom = 10.dp)) {
                EqHead(eq, setting, output, casting, onDismiss)
                Readout(setting, hand)
                EqGraph(eq, setting, hand, live = !casting, Modifier.fillMaxWidth().weight(1f))
            }
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                EqRest(eq, book, setting, output, hand, said, onFind)
            }
        } else Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                EqHead(eq, setting, output, casting, onDismiss)
                Readout(setting, hand)
                // it stays put while the rest goes by, so a preset is seen as it's picked
                EqGraph(eq, setting, hand, live = !casting, Modifier.fillMaxWidth().height((tall * 0.34f).coerceIn(170.dp, 300.dp)))
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                EqRest(eq, book, setting, output, hand, said, onFind)
            }
        }
    }
}

@Composable
private fun EqHead(eq: MusicEqualizer, setting: EqSetting, output: AudioOutput, casting: Boolean, onDismiss: () -> Unit) {
    val tv = LocalIsTv.current
    Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!tv) Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Close", role = Role.Button, onClick = onDismiss), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(28.dp))
        }
        Column(Modifier.weight(1f).padding(start = if (tv) 2.dp else 6.dp, end = 12.dp)) {
            Text("Equalizer & effects", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(picture(output), contentDescription = null, tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(13.dp))
                Text(if (casting) "Not heard on what you're casting to" else if (eq.book.collectAsState().value.straight(output)) "${output.name}, ${DirectWords.RESTS}" else output.name, color = SoulSyncColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val first = remember { FocusRequester() }
        var focused by remember { mutableStateOf(false) }
        // a dialog's window takes a moment to get the focus: ask until it holds
        if (tv) LaunchedEffect(Unit) {
            repeat(12) {
                if (!focused) runCatching { first.requestFocus() }
                delay(25L)
            }
        }
        Box(
            Modifier.focusRequester(first).onFocusChanged { focused = it.isFocused }.clip(CircleShape).dpadFocusable(CircleShape)
                .toggleable(setting.on, role = Role.Switch) { on -> eq.set { it.copy(on = on) } }
                .semantics { contentDescription = "Equalizer" }.padding(6.dp),
        ) { Toggle(setting.on) }
    }
}

private fun picture(output: AudioOutput): ImageVector = when (output.kind) {
    AudioOutput.Kind.HEADPHONES -> Icons.Default.Headphones
    AudioOutput.Kind.BLUETOOTH -> Icons.Default.Bluetooth
    AudioOutput.Kind.USB -> Icons.Default.Usb
    AudioOutput.Kind.HDMI -> Icons.Default.Tv
    AudioOutput.Kind.SPEAKER -> Icons.Default.Speaker
    AudioOutput.Kind.NETWORK -> Icons.Default.SpeakerGroup
}

/** what's on, and the band you're at */
@Composable
private fun Readout(setting: EqSetting, hand: EqHand) = Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    val band = remember(setting) { setting.bands() }.getOrNull(hand.picked)
    val tv = LocalIsTv.current
    Text(setting.name(), color = Color.White.copy(alpha = if (setting.on) 1f else 0.55f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 12.dp))
    Text(
        when {
            band != null && (hand.moving || !tv) -> "${EqWords.hz(band.freq)}   ${if (band.kind.hasGain) EqWords.db(band.gain) else band.kind.label}"
            tv -> "OK to shape it"
            !setting.on -> "Off"
            else -> "Drag to shape it"
        },
        color = if (band != null && hand.moving) SoulSyncColors.AccentLight else SoulSyncColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
    )
}

/** everything under the picture, or beside it */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.EqRest(eq: MusicEqualizer, book: MusicEqualizer.Book, setting: EqSetting, output: AudioOutput, hand: EqHand, said: String?, onFind: () -> Unit) {
    if (said != null) Text(said, color = Color(0xFFFFC46B), fontSize = 12.5.sp, lineHeight = 17.sp)
    DacLine(eq, book, output)
    setting.curve?.let { EqCurveEditor(eq, it, hand) }
    EffectDials(eq, setting.effects)
    OpenLine("Find your headphones", "Thousands of pairs, measured. Pick yours and the music is set right for them.", Icons.Default.Headphones, onFind)
    Curves(eq, book, setting)
    Presets(eq, setting)
    Column {
        Heading("Volume")
        VolumeControl(PlayerVolumes.music(LocalContext.current))
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val down = remember(setting) { setting.preampDb() }
        SwitchLine(
            "Prevent clipping",
            if (!setting.guard) "A loud song may crackle where the bands turn it up."
            else if (abs(down) < 0.05) "The song is turned down as far as the bands turn it up."
            else "The song is turned down ${EqWords.db(-abs(down)).drop(1)}, as far as the bands turn it up.",
            setting.guard,
        ) { on -> eq.set { it.copy(guard = on) } }
        // a tv box with nothing but its hdmi has nothing to tell apart
        if (output.kind != AudioOutput.Kind.HDMI || book.own.isNotEmpty()) SwitchLine(
            "Only for ${thing(output)}",
            if (output.key in book.own) "It keeps its own equalizer and comes back to it." else "Off: everything the music plays on has this one.",
            output.key in book.own,
        ) { own -> eq.ownForThis(own) }
    }
}

/** only with a dac that takes a song as it is: usb, and android 14 or newer */
@Composable
private fun DacLine(eq: MusicEqualizer, book: MusicEqualizer.Book, output: AudioOutput) {
    val context = LocalContext.current
    val offered = remember(output.key) { output.kind == AudioOutput.Kind.USB && UsbDac(context).offers().isNotEmpty() }
    if (!offered) return
    val now by DirectSound.now.collectAsState()
    val volume by PlayerVolumes.music(context).percent.collectAsState()
    val on = book.straight(output)
    SwitchLine(DirectWords.TITLE, DirectWords.line(on, now, volume), on) { eq.straight(it) }
}

private fun thing(output: AudioOutput) = when (output.kind) {
    AudioOutput.Kind.SPEAKER -> "the built-in speaker"
    AudioOutput.Kind.HEADPHONES -> "wired headphones"
    else -> output.name
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Curves(eq: MusicEqualizer, book: MusicEqualizer.Book, setting: EqSetting) = Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
    Heading("Your curves")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // the one that's on may be out of the list: another person's, on this phone
        val on = setting.curve
        (listOfNotNull(on?.takeIf { c -> book.curves.none { it.id == c.id } }) + book.curves).forEach { c -> Pill(c.name, setting.on && on?.id == c.id) { eq.play(c) } }
        // from what's heard now, band by band
        Pill("+ New curve") { eq.add(if (on == null && setting.preset != "flat") "My ${setting.name().lowercase()}" else "My curve", setting.curve?.preampDb ?: 0.0, setting.bands()) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Presets(eq: MusicEqualizer, setting: EqSetting) = Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
    Heading("Presets")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val none = setting.on && setting.curve == null
        EqSliders.PRESETS.forEach { p -> Pill(p.label, none && setting.preset == p.key) { eq.preset(p.key) } }
        if (setting.preset == EqSetting.CUSTOM || setting.gains != EqSliders.FLAT) Pill("Custom", none && setting.preset == EqSetting.CUSTOM) { eq.preset(EqSetting.CUSTOM) }
    }
}
