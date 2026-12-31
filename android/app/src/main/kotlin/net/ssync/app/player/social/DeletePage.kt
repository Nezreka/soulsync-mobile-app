package net.ssync.app.player.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.app.player.AdaptiveTvSheet
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.Reply

/** how to do it without this app. google play's page about the app names it too */
internal const val DELETE_ADDRESS = "https://ssync.net/delete/"

/** a server up to 3.8.0 only lets a browser do it */
internal val Reply<*>.wantsABrowser: Boolean get() = this is Reply.Refused && code == 403

/** says what goes and what stays, then does it. nothing is gone before the second press */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeletePageSheet(handle: String, people: SocialPeople, onGone: () -> Unit, onDismiss: () -> Unit) {
    val tv = LocalIsTv.current
    val browser = LocalUriHandler.current
    var said by remember { mutableStateOf<Reply<Unit>?>(null) }
    val elsewhere = said?.wantsABrowser == true
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        SheetPage(if (elsewhere) "Your server is older" else "Delete your page?") {
            if (elsewhere) {
                Told("It can't do this from an app yet. In a browser it works: open SoulSync's player, then Social, then Your profile. Delete your profile is at the bottom.")
                if (tv) Told("The steps are on ${DELETE_ADDRESS.removePrefix("https://").trimEnd('/')} too.")
            } else {
                Told("Your name, bio, picture, friend code and friends are gone for good, here and on MetaSync. So are your messages on your server. Your friends keep their own copy.")
                Told((if (handle.isBlank()) "" else "Nobody else gets @$handle for 90 days. ") + "Playlists you published stay in the catalog until you take them out in the web player.")
                said?.let { if (it !is Reply.Ok) Text(it.why(), color = SoulSyncColors.Warning, fontSize = 13.5.sp, lineHeight = 19.sp) }
            }
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // first, so it's what a remote stands on
                SocialButton(if (elsewhere) "Close" else "Keep it", main = true, onClick = onDismiss)
                if (!elsewhere) SocialButton(if (people.busy == SocialPeople.DELETING) "Deleting…" else "Delete my page") {
                    people.deletePage { r ->
                        said = r
                        if (r is Reply.Ok) onGone()
                    }
                } else if (!tv) SocialButton("Show me how") { runCatching { browser.openUri(DELETE_ADDRESS) } }
            }
        }
    }
}
