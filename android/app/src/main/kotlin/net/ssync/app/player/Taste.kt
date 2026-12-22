package net.ssync.app.player

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import net.ssync.player.LeftOut
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.TasteThing

/**
 * what this profile's recommendations aren't learned from. asked for the first
 * time a menu or page could offer it; a server or profile without it says no
 * and nothing is offered
 */
internal object TasteHub {
    var out by mutableStateOf<List<LeftOut>?>(null)
        private set
    private var asked = false

    suspend fun ensure(api: PlayerApiClient) {
        if (asked) return
        asked = true
        when (val r = api.taste.list()) {
            is Reply.Ok -> out = r.data
            is Reply.Refused -> out = null
            Reply.Unreachable -> asked = false
        }
    }

    fun forget() {
        out = null
        asked = false
    }

    fun isOut(what: TasteThing): Boolean = out.orEmpty().any { it.thing.isSame(what) }

    /** the other way round, and the line to show */
    suspend fun toggle(api: PlayerApiClient, what: TasteThing): String {
        val was = out.orEmpty().firstOrNull { it.thing.isSame(what) }
        if (was != null) {
            // gone already (from another screen) is what was asked for
            val r = api.taste.letIn(was.id)
            if (r !is Reply.Ok && (r as? Reply.Refused)?.code != 404) return FAILED
            out = out.orEmpty() - was
            return "${what.name} shapes your recommendations again"
        }
        val r = api.taste.keepOut(what) as? Reply.Ok ?: return FAILED
        out = listOf(LeftOut(r.data.id, what)) + out.orEmpty()
        val plays = r.data.plays
        val stay = if (plays == 1) "Its 1 play stays" else "Its $plays plays stay"
        return "${what.name} won't shape your recommendations" + if (plays > 0) ". $stay in your history" else ""
    }

    const val KEEP_OUT = "Don't learn my taste from this"
    const val LET_IN = "Learn my taste from this again"
    private const val FAILED = "Couldn't save that. Try again in a moment."
}

/** a menu's thing as the server keeps it; null for what a taste isn't learned from */
internal fun MediaContextItem.tasteThing(): TasteThing? = when (itemType) {
    "track" -> TasteThing("track", songRef?.title ?: title, artist = songRef?.artist ?: subtitle.substringBefore(" · "))
        .takeIf { !it.artist.isNullOrBlank() }
    "artist" -> TasteThing("artist", title)
    "playlist" -> TasteThing("playlist", title, key = itemId)
    "mix" -> TasteThing("mix", title, key = itemId)
    else -> null
}?.takeIf { it.name.isNotBlank() }

/** what a page or a menu shows of it, one control that flips its words */
internal class TasteSwitch(val label: String, val out: Boolean, val toggle: () -> Unit)

/** null: nothing to offer here (an older server, a guest, a friend's things) */
@Composable
internal fun rememberTasteSwitch(what: TasteThing?, api: PlayerApiClient): TasteSwitch? {
    if (what == null || LocalIsGuest.current || LocalVisiting.current) return null
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    var busy by remember(what) { mutableStateOf(false) }
    LaunchedEffect(api) { TasteHub.ensure(api) }
    if (TasteHub.out == null) return null
    val out = TasteHub.isOut(what)
    return TasteSwitch(if (out) TasteHub.LET_IN else TasteHub.KEEP_OUT, out) {
        if (!busy) {
            busy = true
            scope.launch {
                Toast.makeText(context, TasteHub.toggle(api, what), Toast.LENGTH_SHORT).show()
                busy = false
            }
        }
    }
}

@Composable
internal fun TasteMenuRow(item: MediaContextItem, api: PlayerApiClient) {
    val taste = rememberTasteSwitch(remember(item) { item.tasteThing() }.takeIf { item.owned }, api) ?: return
    ContextMenuRow(icon = tasteIcon(taste), label = taste.label, onClick = taste.toggle)
}

internal fun tasteIcon(taste: TasteSwitch) = if (taste.out) Icons.Default.ThumbUp else Icons.Default.ThumbDown

/** an artist's page: a pill of its own */
@Composable
internal fun TastePill(what: TasteThing, api: PlayerApiClient) {
    val taste = rememberTasteSwitch(what, api) ?: return
    CinemaMusicActionPill(label = taste.label, icon = tasteIcon(taste), onClick = taste.toggle)
}
