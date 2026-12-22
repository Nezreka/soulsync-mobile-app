package net.ssync.app.player

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.CopyingHere
import net.ssync.player.CopyOutcome
import net.ssync.player.FriendPlace
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient

/** one thing on a friend's page to copy home. a [season] is one of a show's */
internal data class CopyAsk(val kind: String, val id: String, val title: String, val season: Int? = null) {
    val key get() = "$kind:$id" + (season?.let { ":$it" } ?: "")
}

/**
 * "Copy to our server" at a friend's place, for this server's admins, while
 * the friend lets them (soulsync api/friend_copies.py). the asking is done by
 * your own server: the copy lands there, not on this phone.
 */
internal class CopyHome(val place: FriendPlace, val here: CopyingHere, private val send: (CopyAsk) -> Unit) {
    val words = mutableStateMapOf<String, String>()
    var confirming by mutableStateOf<CopyAsk?>(null)
    var busy by mutableStateOf<String?>(null)

    fun offers(kind: String): Boolean = here.offers(kind)

    fun ask(what: CopyAsk) {
        if (busy != null || words[what.key] != null) return
        // a whole show is a lot to ask for by a stray press
        if (what.kind == "show" && what.season == null) confirming = what else send(what)
    }

    fun confirm() {
        confirming?.let(send)
        confirming = null
    }

    companion object {
        /** what the button reads after, and what is said about it */
        fun said(r: CopyOutcome, title: String, friend: String): Pair<String?, String> = when {
            r.started > 0 -> "Copying" to "Copying $title from $friend. It arrives about as fast as it plays."
            r.asked > 0 -> "Asked" to "Asked $friend for $title. It starts when they say yes."
            r.refused > 0 -> null to "$friend said no to $title."
            else -> "On your server" to "$title is on your server already."
        }
    }
}

/** null at home, for anyone but an admin, and while the friend allows no copies */
internal val LocalCopyHome = compositionLocalOf<CopyHome?> { null }

/** asks your own server what this friend lets it copy. an older server doesn't know, and nothing shows */
@Composable
internal fun rememberCopyHome(home: PlayerApiClient, place: FriendPlace?): CopyHome? {
    var here by remember(place?.id, home) { mutableStateOf<CopyingHere?>(null) }
    LaunchedEffect(place?.id, home) {
        if (place != null) here = (home.fetchCopying(place.id) as? MusicApiResult.Success)?.data
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    val allowed = here?.takeIf { it.on } ?: return null
    if (place == null) return null
    return remember(place.id, allowed, home) {
        lateinit var copy: CopyHome
        copy = CopyHome(place, allowed) { what ->
            copy.busy = what.key
            scope.launch {
                val line = when (val r = home.copyFromFriend(place.id, what.kind, what.id, what.season)) {
                    is MusicApiResult.Success -> {
                        val (word, said) = CopyHome.said(r.data, what.title, place.name)
                        word?.let { copy.words[what.key] = it }
                        said
                    }
                    is MusicApiResult.Error -> r.message
                    MusicApiResult.DeviceRevoked -> "This device isn't paired any more."
                }
                copy.busy = null
                Toast.makeText(context, line, Toast.LENGTH_LONG).show()
            }
        }
        copy
    }
}

@Composable
internal fun CopyHomeHost(copy: CopyHome?) {
    val what = copy?.confirming ?: return
    ConfirmSheet(
        title = "Copy all of ${what.title}?",
        body = "Every episode ${copy.place.name} has and you don't. It comes in one episode at a time, about as fast as it plays.",
        confirm = "Copy every episode",
        danger = false,
        onCancel = { copy.confirming = null },
        onConfirm = copy::confirm,
    )
}

/** the pill on a phone's title page, a season and an album */
@Composable
internal fun CopyHomeButton(what: CopyAsk, label: String = "Copy to our server", modifier: Modifier = Modifier) {
    val copy = LocalCopyHome.current?.takeIf { it.offers(what.kind) } ?: return
    val word = copy.words[what.key]
    val rest = if (word != null) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f)
    Surface(
        shape = CircleShape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, if (word != null) SoulSyncColors.Accent else SoulSyncColors.Line),
        modifier = modifier.height(34.dp).dpadFocusable(CircleShape).tvFocusFill(CircleShape, Color.Transparent, rest)
            .clip(CircleShape).clickable { copy.ask(what) },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 12.dp),
        ) {
            Icon(copyIcon(word), contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            Text(word ?: label, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** the same on a tv's title page. it stays put after a press: the focus is on it */
@Composable
internal fun TvCopyHomeButton(what: CopyAsk) {
    val copy = LocalCopyHome.current?.takeIf { it.offers(what.kind) } ?: return
    val word = copy.words[what.key]
    TvHeroButton(label = word ?: "Copy to our server", icon = copyIcon(word), active = word != null, onClick = { copy.ask(what) })
}

private fun copyIcon(word: String?) = if (word != null) Icons.Default.Check else Icons.Default.Download
