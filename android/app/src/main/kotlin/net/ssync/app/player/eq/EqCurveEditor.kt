package net.ssync.app.player.eq

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.eq.EqBand
import net.ssync.player.eq.EqCurve
import net.ssync.player.eq.EqFile
import net.ssync.player.eq.EqKind
import net.ssync.player.eq.EqWords
import net.ssync.player.eq.MusicEqualizer
import kotlin.math.log10
import kotlin.math.pow

/** the curve that's on: the band you're at with its numbers, and what's done with the whole of it */
@Composable
internal fun EqCurveEditor(eq: MusicEqualizer, curve: EqCurve, hand: EqHand) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.05f)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BandPicker(eq, curve, hand)
        curve.filters.getOrNull(hand.picked)?.let { BandNumbers(eq, it, hand) }
        WholeCurve(eq, curve)
    }
}

@Composable
private fun BandPicker(eq: MusicEqualizer, curve: EqCurve, hand: EqHand) {
    val add = {
        eq.edit { it.copy(filters = it.filters + EqBand(freq = 1000.0, q = 1.41)) }
        hand.picked = curve.filters.size
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Bands", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 4.dp))
        curve.filters.forEachIndexed { i, b -> Pill(if (b.on) "${i + 1}" else "${i + 1} off", hand.picked == i) { hand.picked = if (hand.picked == i) -1 else i } }
        if (curve.filters.size < EqBand.MOST) Pill("+ Add", onClick = add)
    }
}

@Composable
private fun BandNumbers(eq: MusicEqualizer, band: EqBand, hand: EqHand) {
    val i = hand.picked
    // what a slider or a remote did is written down once it's let go
    fun change(kept: Boolean, next: (EqBand) -> EqBand) = eq.editBand(i, kept, next)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        EqKind.entries.forEach { k -> Pill(k.label, band.kind == k) { change(true) { it.copy(kind = k) } } }
    }
    NumberLine(
        "Frequency", EqWords.hz(band.freq), (log10(band.freq.coerceIn(20.0, 20_000.0) / 20) / 3).toFloat(),
        onSlide = { at -> change(false) { it.copy(freq = threeDigits(20 * 1000.0.pow(at.toDouble()))) } }, onDone = eq::keep,
        onStep = { up -> change(false) { it.copy(freq = threeDigits(it.freq * if (up) 1.0595 else 1 / 1.0595).coerceIn(20.0, 20_000.0)) } },
        onType = { text -> EqWords.read(text)?.let { hz -> change(true) { it.copy(freq = hz) } } },
    )
    if (band.kind.hasGain) NumberLine(
        "Gain", EqWords.db(band.gain), ((band.gain + RANGE) / (2 * RANGE)).toFloat().coerceIn(0f, 1f),
        onSlide = { at -> change(false) { it.copy(gain = Math.round((at * 2 * RANGE - RANGE) * 5) / 5.0) } }, onDone = eq::keep,
        onStep = { up -> change(false) { it.copy(gain = it.gain + if (up) 0.5 else -0.5) } },
        onType = { text -> EqWords.read(text)?.let { db -> change(true) { it.copy(gain = db) } } },
    )
    NumberLine(
        "Width", "Q ${EqWords.number(band.q, 2)}", (log10(band.q / EqBand.WIDEST) / WIDTHS).toFloat().coerceIn(0f, 1f),
        onSlide = { at -> change(false) { it.copy(q = threeDigits(EqBand.WIDEST * 10.0.pow(at * WIDTHS))) } }, onDone = eq::keep,
        onStep = { up -> change(false) { it.copy(q = threeDigits(it.q * if (up) 1.1 else 1 / 1.1)) } },
        onType = { text -> EqWords.read(text.trim().removePrefix("Q").removePrefix("q"))?.let { q -> change(true) { it.copy(q = q) } } },
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(if (band.on) "Turn this band off" else "Turn this band on") { change(true) { it.copy(on = !it.on) } }
        Pill("Remove it") {
            hand.picked = -1
            eq.edit { it.copy(filters = it.filters.filterIndexed { n, _ -> n != i }) }
        }
    }
}

/** a slider's db either way. a file's band that goes further is typed or dragged */
private const val RANGE = 15.0
private val WIDTHS = log10(EqBand.NARROWEST / EqBand.WIDEST)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WholeCurve(eq: MusicEqualizer, curve: EqCurve) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var naming by remember { mutableStateOf(false) }
    var sure by remember(curve.id) { mutableStateOf(false) }
    val text = { EqFile.write(curve.preampDb, curve.filters) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill("Rename") { naming = true }
        // a tv has nowhere to share or save to
        if (!LocalIsTv.current) {
            val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
                if (uri != null) scope.launch(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text().toByteArray()) } } }
            }
            Pill("Share") { share(context, curve.name, text()) }
            Pill("Save as a file") { runCatching { save.launch(curve.name.replace(Regex("[\\\\/:*?\"<>|]+"), " ").trim().ifEmpty { "equalizer" } + ".txt") } }
        }
        Pill(if (sure) "Delete it for good?" else "Delete") { if (sure) eq.drop(curve.id) else sure = true }
    }
    if (naming) AskFor("Name of this curve", curve.name, onDismiss = { naming = false }) { name ->
        naming = false
        eq.edit { it.copy(name = name) }
    }
}

private fun share(context: Context, name: String, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, name).putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, "Share $name")) }
}
