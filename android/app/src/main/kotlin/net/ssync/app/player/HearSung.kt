package net.ssync.app.player

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.ssync.player.HearResult
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient

/** the lyrics of a found song, in step with the one in the room */
internal object SungNow {
    /** the line sung at [ms], -1 before the first. every line has its time */
    fun line(lines: List<SyncedLyricLine>, ms: Long): Int {
        var low = 0
        var high = lines.size
        while (low < high) {
            val middle = (low + high) / 2
            if ((lines[middle].timeMs ?: Long.MAX_VALUE) <= ms) low = middle + 1 else high = middle
        }
        return low - 1
    }

    fun clock(ms: Long): String = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)
}

/** where the song in the room is, counted on by the second. null: nobody can say any more */
@Composable
internal fun rememberPlaceNow(song: HearResult): Long? {
    var at by remember(song) { mutableLongStateOf(song.placeNow(SystemClock.elapsedRealtime()) ?: -1L) }
    LaunchedEffect(song) {
        while (at >= 0) {
            delay(1_000 - at % 1_000)
            at = song.placeNow(SystemClock.elapsedRealtime()) ?: -1L
        }
    }
    return at.takeIf { it >= 0 }
}

/**
 * the words being sung in the room right now, and the next ones. only for a
 * song of your own with timed lyrics, and only while it's still on.
 */
@Composable
internal fun HearSung(song: HearResult, api: PlayerApiClient) {
    val id = song.trackId ?: return
    var lines by remember(song) { mutableStateOf(emptyList<SyncedLyricLine>()) }
    LaunchedEffect(song, api) {
        if (song.placeNow(SystemClock.elapsedRealtime()) == null) return@LaunchedEffect
        val text = (api.fetchTrackLyrics(id.toString()) as? MusicApiResult.Success)?.data ?: return@LaunchedEffect
        lines = withContext(Dispatchers.Default) { LyricsLrc.parse(text).filter { it.timeMs != null } }
    }
    if (lines.isEmpty()) return
    var at by remember(lines) { mutableIntStateOf(OVER) }
    LaunchedEffect(lines) {
        while (true) {
            val now = song.placeNow(SystemClock.elapsedRealtime())
            at = if (now == null) OVER else SungNow.line(lines, now)
            if (now == null) break
            delay(100)
        }
    }
    if (at == OVER) return
    AnimatedContent(
        targetState = at,
        // the old line is gone before the new one is there: two on top of each other can't be read
        transitionSpec = {
            (slideInVertically(tween(340, delayMillis = 70)) { it / 3 } + fadeIn(tween(260, delayMillis = 90))) togetherWith
                (slideOutVertically(tween(180)) { -it / 4 } + fadeOut(tween(100)))
        },
        label = "sung",
        modifier = Modifier.fillMaxWidth(),
    ) { line ->
        Column(
            Modifier.fillMaxWidth().heightIn(min = 74.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            Text(
                lines.getOrNull(line)?.text?.ifBlank { null } ?: "♪", color = Color.White, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            lines.getOrNull(line + 1)?.text?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Color.White.copy(alpha = 0.46f), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private const val OVER = -2
