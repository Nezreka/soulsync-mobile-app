package net.ssync.app.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.player.LyricTranslationLine
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.app.player.skins.LocalLit
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable

/**
 * the extras on a song's lyrics (the server's lyrics wave): word-by-word
 * light-up, a duet's second voice on the other side, backing vocals under the
 * line, translate (an ai on the server) and romanise, and a timing nudge for
 * this screen. saving the nudge to the song waits for the server to take it
 * from a paired device (its offset route has no device access yet).
 *
 * kept apart from SyncedLyricsView so that list stays cheap: only the line
 * being sung reads the frame clock, and it only recomposes when a new word lights.
 */
internal object LyricsRules {
    /** the nudge steps, in ms. positive shows the lyrics sooner (the lrc [offset:] rule) */
    val NUDGES = listOf(-500, -100, 100, 500)

    /** a nudge has a limit: past ten seconds it's the wrong lyrics, not late ones */
    const val MAX_OFFSET_MS = 10_000

    fun nudge(current: Int, step: Int): Int = (current + step).coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)

    /** "+0.1s" / "-0.5s" */
    fun stepLabel(step: Int): String = (if (step > 0) "+" else "-") + formatSeconds(kotlin.math.abs(step))

    /** what the nudge does now, in words */
    fun offsetLabel(offsetMs: Int): String = when {
        offsetMs == 0 -> "Timing as the file has it"
        offsetMs > 0 -> "Lyrics ${formatSeconds(offsetMs)} sooner"
        else -> "Lyrics ${formatSeconds(-offsetMs)} later"
    }

    private fun formatSeconds(ms: Int): String {
        val tenths = Math.round(ms / 100.0)
        return "${tenths / 10}.${tenths % 10}s"
    }

    /** any letters outside latin (kana, hangul, cyrillic, ...): romanising helps */
    fun needsRomanising(lines: List<SyncedLyricLine>): Boolean = lines.any { line ->
        var i = 0
        val t = line.text
        var found = false
        while (i < t.length && !found) {
            val cp = t.codePointAt(i)
            if (Character.isLetter(cp)) {
                val script = Character.UnicodeScript.of(cp)
                if (script != Character.UnicodeScript.LATIN &&
                    script != Character.UnicodeScript.COMMON &&
                    script != Character.UnicodeScript.INHERITED
                ) {
                    found = true
                }
            }
            i += Character.charCount(cp)
        }
        found
    }

    /**
     * hangul, kana or cyrillic: the server romanises these itself, no ai
     * needed (core/lyrics_translate.py romanise_line)
     */
    fun romanisesOffline(lines: List<SyncedLyricLine>): Boolean = lines.any { line ->
        line.text.any { c ->
            c in '\uAC00'..'\uD7A3' || c in '\u3040'..'\u30FF' ||
                Character.UnicodeScript.of(c.code) == Character.UnicodeScript.CYRILLIC
        }
    }

    /** the server's answer laid on the lines by index; an index off the end is dropped */
    fun byIndex(rows: List<LyricTranslationLine>, count: Int, pick: (LyricTranslationLine) -> String?): Map<Int, String> =
        rows.mapNotNull { r ->
            val text = pick(r)?.trim()
            if (r.index in 0 until count && !text.isNullOrEmpty()) r.index to text else null
        }.toMap()
}

/** whether this server can translate: asked once per server per app run */
internal object LyricsAi {
    /** an answer holds this long: an ai set up (or taken away) shows within a few minutes */
    const val TTL_MS = 5 * 60_000L
    private val known = HashMap<String, Pair<Boolean, Long>>()

    /** the cached answer while fresh, else null (ask the server) */
    @Synchronized
    fun cached(baseUrl: String, now: Long): Boolean? =
        known[baseUrl]?.takeIf { now - it.second < TTL_MS }?.first

    @Synchronized
    fun store(baseUrl: String, configured: Boolean, now: Long) {
        known[baseUrl] = configured to now
    }

    suspend fun configured(api: PlayerApiClient): Boolean =
        configured(api.baseUrl, { android.os.SystemClock.elapsedRealtime() }) {
            (api.fetchLyricsAi() as? MusicApiResult.Success)?.data?.configured == true
        }

    /** [ask] is the server's answer; an older server (404) or an error is a no, and a no is kept too */
    suspend fun configured(baseUrl: String, now: () -> Long, ask: suspend () -> Boolean): Boolean {
        cached(baseUrl, now())?.let { return it }
        val ok = ask()
        store(baseUrl, ok, now())
        return ok
    }
}

/** one song's extras: what the ai answered and the timing nudge, kept while the song shows */
internal class LyricsTrackExtras {
    var translations by mutableStateOf<Map<Int, String>>(emptyMap())
    var romanisations by mutableStateOf<Map<Int, String>>(emptyMap())
    var showTranslation by mutableStateOf(false)
    var showRomanisation by mutableStateOf(false)
    var busy by mutableStateOf<String?>(null)
    var note by mutableStateOf<String?>(null)
    var offsetMs by mutableStateOf(0)
    var showTiming by mutableStateOf(false)
}

/**
 * the song's clock between position ticks: the player reports the position a
 * few times a second, so words would light in steps. while playing, it runs on
 * from the last report by the frame clock; a seek or pause snaps it back.
 */
@Composable
internal fun rememberLyricClock(positionMs: Long, playing: Boolean, active: Boolean): State<Long> {
    val clock = remember { mutableLongStateOf(positionMs) }
    LaunchedEffect(positionMs, playing, active) {
        clock.longValue = positionMs
        if (!playing || !active) return@LaunchedEffect
        val start = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            // never run more than 2s past a report: a stalled player stops the words too
            clock.longValue = positionMs + (now - start).coerceAtMost(2_000L)
        }
    }
    return clock
}

/** the line being sung, word by word: sung words lit, the rest soft */
@Composable
internal fun SungLyricLine(
    line: SyncedLyricLine,
    clock: State<Long>,
    offsetMs: Int,
    fontSizeSp: Int,
    lineHeightSp: Int,
    align: TextAlign,
) {
    val lit by remember(line, offsetMs) { derivedStateOf { LyricsLrc.activeWord(line, clock.value + offsetMs) } }
    val bgLit by remember(line, offsetMs) {
        derivedStateOf { line.bgWords.indexOfLast { it.timeMs <= clock.value + offsetMs } }
    }
    if (line.text.isNotEmpty()) {
        Text(
            text = litText(line.words, lit, line.text),
            fontSize = fontSizeSp.sp,
            lineHeight = lineHeightSp.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = align,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    line.bg?.let { bg ->
        Text(
            text = litText(line.bgWords, bgLit, bg, soft = true),
            fontSize = (fontSizeSp * 0.72f).toInt().sp,
            lineHeight = (lineHeightSp * 0.72f).toInt().sp,
            fontStyle = FontStyle.Italic,
            fontWeight = FontWeight.SemiBold,
            textAlign = align,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun litText(words: List<LyricWord>, lit: Int, plain: String, soft: Boolean = false) = buildAnnotatedString {
    val on = if (soft) Color.White.copy(alpha = 0.82f) else Color.White
    val off = Color.White.copy(alpha = if (soft) 0.30f else 0.40f)
    if (words.isEmpty()) {
        withStyle(SpanStyle(color = on)) { append(plain) }
        return@buildAnnotatedString
    }
    words.forEachIndexed { i, w ->
        withStyle(SpanStyle(color = if (i <= lit) on else off)) { append(w.text) }
    }
}

/** a line that isn't being sung: its words, plus backing vocals softer under it */
@Composable
internal fun RestingLyricLine(
    line: SyncedLyricLine,
    color: Color,
    fontSizeSp: Int,
    lineHeightSp: Int,
    align: TextAlign,
    /** the current line of line-synced lyrics stays ExtraBold, as it always was */
    weight: FontWeight = FontWeight.SemiBold,
) {
    if (line.text.isNotEmpty()) {
        Text(
            text = line.text,
            color = color,
            fontSize = fontSizeSp.sp,
            lineHeight = lineHeightSp.sp,
            fontWeight = weight,
            textAlign = align,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    line.bg?.let { bg ->
        Text(
            text = bg,
            color = color.copy(alpha = color.alpha * 0.75f),
            fontSize = (fontSizeSp * 0.72f).toInt().sp,
            lineHeight = (lineHeightSp * 0.72f).toInt().sp,
            fontStyle = FontStyle.Italic,
            textAlign = align,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * under the lyrics: Translate / Romanise (when the server has an ai) and
 * Timing. tv: each is one stop with words; the timing steps open in a row of
 * their own under it.
 */
@Composable
internal fun LyricsToolsRow(
    lines: List<SyncedLyricLine>,
    trackId: String?,
    api: PlayerApiClient?,
    extras: LyricsTrackExtras,
    firstFocus: FocusRequester? = null,
) = Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
    LyricsPills(lines, trackId, api, extras, Modifier.fillMaxWidth(), firstFocus)
    LyricsTiming(extras)
}

/** the buttons alone: the tv's player has them beside its tabs */
@Composable
internal fun LyricsPills(
    lines: List<SyncedLyricLine>,
    trackId: String?,
    api: PlayerApiClient?,
    extras: LyricsTrackExtras,
    modifier: Modifier,
    /** the first pill: Up from the top lyric line on screen lands here (tv) */
    firstFocus: FocusRequester? = null,
) {
    val synced = remember(lines) { lines.any { it.timeMs != null } }
    val fileTranslation = fileTranslation(lines)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var aiReady by remember(api?.baseUrl, trackId) { mutableStateOf(false) }
    LaunchedEffect(api?.baseUrl, trackId) {
        if (api != null && trackId != null) aiReady = LyricsAi.configured(api)
    }
    // romanising hangul, kana and cyrillic needs no ai; other scripts (kanji, ...) do
    val romanisable = remember(lines, aiReady) {
        LyricsRules.romanisesOffline(lines) || (aiReady && LyricsRules.needsRomanising(lines))
    }

    fun ask(mode: String) {
        if (api == null || trackId == null || extras.busy != null) return
        extras.busy = mode
        extras.note = null
        scope.launch {
            val res = api.translateLyrics(trackId, mode, lines.map { it.text })
            extras.busy = null
            when (res) {
                is MusicApiResult.Success -> {
                    if (mode == "translate") {
                        extras.translations = LyricsRules.byIndex(res.data, lines.size) { it.translation }
                        extras.showTranslation = extras.translations.isNotEmpty()
                        if (extras.translations.isEmpty()) extras.note = "No translation came back"
                    } else {
                        extras.romanisations = LyricsRules.byIndex(res.data, lines.size) { it.romanisation }
                        extras.showRomanisation = extras.romanisations.isNotEmpty()
                        if (extras.romanisations.isEmpty()) extras.note = "No romanisation came back"
                    }
                }
                else -> extras.note = "Couldn't ${if (mode == "translate") "translate" else "romanise"} these lyrics"
            }
        }
    }

    // the pills, in order: the first one is the tv's way in
    val pills = buildList<Triple<String, Boolean, () -> Unit>> {
        if (aiReady && trackId != null) {
            add(
                Triple(
                    when {
                        extras.busy == "translate" -> "Translating..."
                        extras.translations.isEmpty() -> "Translate"
                        extras.showTranslation -> "Hide translation"
                        else -> "Show translation"
                    },
                    extras.showTranslation,
                ) { if (extras.translations.isEmpty()) ask("translate") else extras.showTranslation = !extras.showTranslation },
            )
        }
        if (romanisable && trackId != null) {
            add(
                Triple(
                    when {
                        extras.busy == "romanise" -> "Romanising..."
                        extras.romanisations.isEmpty() -> "Romanise"
                        extras.showRomanisation -> "Hide romanisation"
                        else -> "Show romanisation"
                    },
                    extras.showRomanisation,
                ) { if (extras.romanisations.isEmpty()) ask("romanise") else extras.showRomanisation = !extras.showRomanisation },
            )
        }
        if (synced) {
            add(
                Triple(
                    if (extras.offsetMs == 0) "Timing" else LyricsRules.offsetLabel(extras.offsetMs),
                    extras.showTiming,
                ) { extras.showTiming = !extras.showTiming },
            )
        }
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), modifier = modifier) {
        items(pills.size) { i ->
            val (label, on, run) = pills[i]
            Box(if (i == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier) {
                LyricsPill(label = label, on = on, onClick = run)
            }
        }
        if (fileTranslation != null) {
            item("file") {
                Box(if (pills.isEmpty() && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier) {
                    fileTranslation()
                }
            }
        }
    }
}

/** what the Timing button opens, and what came of the last ask */
@Composable
internal fun LyricsTiming(extras: LyricsTrackExtras) {
    if (extras.showTiming) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) {
            items(LyricsRules.NUDGES.size) { i ->
                val step = LyricsRules.NUDGES[i]
                LyricsPill(label = LyricsRules.stepLabel(step), on = false) {
                    extras.offsetMs = LyricsRules.nudge(extras.offsetMs, step)
                }
            }
            item("reset") { LyricsPill(label = "Reset", on = false) { extras.offsetMs = 0 } }
        }
    }
    extras.note?.let {
        Text(
            it,
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 12.sp,
            textAlign = TextAlign.End,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
    }
}

/** a file with both languages in it: its translation on or off, on this device */
@Composable
private fun fileTranslation(lines: List<SyncedLyricLine>): (@Composable () -> Unit)? {
    if (!remember(lines) { LyricsLrc.hasSubLines(lines) }) return null
    val prefs by PlayerDevicePrefs.state.collectAsState()
    return {
        LyricTranslationSwitch(
            hidden = prefs.hideLyricTranslation,
            onToggle = { PlayerDevicePrefs.update { it.copy(hideLyricTranslation = !it.hideLyricTranslation) } },
        )
    }
}

/** one pill with words: the tv's one stop, the phone's tap */
@Composable
internal fun LyricsPill(label: String, on: Boolean, onClick: () -> Unit) {
    val lit = LocalLit.current ?: SoulSyncColors.Accent
    val rest = if (on) lit.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f)
    Surface(
        shape = CircleShape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, if (on) lit.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.10f)),
        modifier = Modifier
            .dpadFocusable(CircleShape)
            .tvFocusFill(CircleShape, rest, rest)
            .semantics { stateDescription = if (on) "On" else "Off" }
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            color = if (on) Color.White else Color.White.copy(alpha = 0.78f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

/** the ai's lines under a lyric line */
@Composable
internal fun LyricAiLines(index: Int, extras: LyricsTrackExtras, color: Color, isTv: Boolean, align: TextAlign) {
    val rom = if (extras.showRomanisation) extras.romanisations[index] else null
    val tr = if (extras.showTranslation) extras.translations[index] else null
    for (t in listOfNotNull(rom, tr)) {
        Text(
            text = t,
            color = color,
            fontSize = if (isTv) 15.sp else 14.sp,
            lineHeight = if (isTv) 21.sp else 19.sp,
            fontWeight = FontWeight.Medium,
            textAlign = align,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

