package net.ssync.app.player.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.ssync.app.player.AdaptiveTvSheet
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.social.SocialRules

/** the question whoever shares something for the first time waits on. two at once wait on the same one */
internal object RulesQuestion {
    var open by mutableStateOf<CompletableDeferred<Boolean>?>(null)
        private set

    suspend fun ask(): Boolean = withContext(Dispatchers.Main.immediate) {
        (open ?: CompletableDeferred<Boolean>().also { open = it }).await()
    }

    fun answer(yes: Boolean) {
        val asked = open
        open = null
        asked?.complete(yes)
    }
}

/** lets every page of [api] share something: the rules come up over it when they're wanted */
@Composable
internal fun RulesHost(api: PlayerApiClient) {
    DisposableEffect(api) {
        api.social.askRules = RulesQuestion::ask
        onDispose {
            api.social.askRules = null
            RulesQuestion.answer(false)
        }
    }
    if (RulesQuestion.open != null) RulesSheet(api)
}

/** a few lines, and a yes. closing it is a no, and nothing goes out */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RulesSheet(api: PlayerApiClient) {
    val tv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val browser = LocalUriHandler.current
    var rules by remember { mutableStateOf<SocialRules?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    val yes = remember { FocusRequester() }
    LaunchedEffect(round) {
        when (val r = api.social.rules()) {
            is Reply.Ok -> rules = r.data
            else -> problem = r.why()
        }
    }
    if (tv) LaunchedEffect(rules != null) {
        if (rules == null) return@LaunchedEffect
        // after the panel slid in, so its own first look for something to stand on doesn't win
        delay(300)
        runCatching { yes.requestFocus() }
    }
    AdaptiveTvSheet(onDismissRequest = { RulesQuestion.answer(false) }) {
        SheetPage(rules?.title?.ifBlank { null } ?: "Before you share") {
            rules?.let { r ->
                Told(r.intro)
                // closer together on a tv, where all of it has to fit: nothing up there takes the remote
                Column(verticalArrangement = Arrangement.spacedBy(if (tv) 6.dp else 12.dp)) {
                    r.rules.forEach {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = SoulSyncColors.AccentLight, modifier = Modifier.padding(top = 2.dp).size(18.dp))
                            Text(it, color = Color.White, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                Told(r.outro + if (tv && r.terms.isNotBlank()) " The full terms: ${r.terms.removePrefix("https://").trimEnd('/')}" else "")
            }
            if (rules == null && problem == null) CircularProgressIndicator(color = SoulSyncColors.Accent, modifier = Modifier.size(26.dp))
            problem?.let { Text(it, color = SoulSyncColors.Warning, fontSize = 13.5.sp, lineHeight = 19.sp) }
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rules?.let { r ->
                    SocialButton("I agree", Modifier.focusRequester(yes), main = true) {
                        if (saving) return@SocialButton
                        saving = true
                        scope.launch {
                            val said = api.social.acceptRules(r.version)
                            saving = false
                            if (said is Reply.Ok) RulesQuestion.answer(true) else {
                                problem = said.why()
                                // they changed while this was open: the new ones, then the button again
                                if (said is Reply.Refused) round++
                            }
                        }
                    }
                }
                SocialButton("Not now") { RulesQuestion.answer(false) }
                rules?.terms?.takeIf { !tv && it.isNotBlank() }?.let { SocialButton("Read the full terms") { runCatching { browser.openUri(it) } } }
            }
        }
    }
}
