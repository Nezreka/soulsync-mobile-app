package net.ssync.app.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.LinkAsk
import net.ssync.player.LinkClient
import net.ssync.player.LinkStanding
import net.ssync.player.Reply

private const val OLD_SERVER = "Your SoulSync has to be updated first before a phone can do this. Until then: open the player in a browser, then Settings, Link a device."
private const val NO_ANSWER = "Your server didn't answer. Try again in a moment."

/** what's said when a phone may not, or null when it may */
internal fun whyNot(said: LinkStanding): String? = when {
    !said.available || !said.allowed -> said.words?.takeIf(String::isNotBlank)
        ?: if (said.allowed) "Linking with a code isn't available right now." else "An admin of your server has to do this."
    said.proof == "browser" -> "You sign in through another page, so do this in the web player: Settings, Link a device."
    else -> null
}

/** a tv shows ABC-123: typed here, somebody looks who's asking and lets it in */
@Composable
internal fun LinkDevicePage(link: LinkClient, onKeyboardDone: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var tries by remember { mutableIntStateOf(0) }
    var said by remember { mutableStateOf<Reply<LinkStanding>?>(null) }
    var code by rememberSaveable { mutableStateOf("") }
    var ask by remember { mutableStateOf<LinkAsk?>(null) }
    var done by remember { mutableStateOf<LinkAsk?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(link, tries) {
        said = null
        said = link.standing()
    }

    val standing = when (val s = said) {
        null -> return Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) { CircularProgressIndicator(color = SoulSyncColors.AccentLight) }
        is Reply.Unreachable -> return RetryBox(NO_ANSWER) { tries++ }
        is Reply.Refused -> return Says(if (s.code == 403 || s.code == 404) OLD_SERVER else s.error.ifBlank { NO_ANSWER })
        is Reply.Ok -> s.data
    }
    whyNot(standing)?.let { return Says(it) }

    fun refused(r: Reply<*>) = when (r) {
        is Reply.Refused -> r.error.ifBlank { NO_ANSWER }
        else -> NO_ANSWER
    }

    fun find() {
        if (busy || code.length < LinkClient.LETTERS) return
        busy = true
        trouble = null
        scope.launch {
            when (val r = link.find(code)) {
                is Reply.Ok -> {
                    ask = r.data
                    onKeyboardDone()
                }
                else -> trouble = refused(r)
            }
            busy = false
        }
    }

    fun letIn(tv: LinkAsk, proof: String) {
        if (busy) return
        busy = true
        trouble = null
        scope.launch {
            val r = link.letIn(tv.id, standing.proof, proof)
            if (r is Reply.Ok) {
                done = tv
                code = ""
                onKeyboardDone()
            } else {
                trouble = refused(r)
            }
            // a wrong pin: the tv still waits. a request that ran out starts over with a new code
            if (r is Reply.Ok || r is Reply.Refused && !LinkClient.stillWaits(r.code)) ask = null
            busy = false
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        val tv = ask
        val linked = done
        when {
            tv != null -> WhoAsks(
                tv, standing, busy, trouble,
                onYes = { letIn(tv, it) },
                onNo = {
                    ask = null
                    code = ""
                    trouble = null
                    scope.launch { link.turnAway(tv.id) }
                },
            )
            linked != null -> Linked(linked, standing) { done = null }
            else -> {
                Text(
                    "On the TV or phone you want to add, open SoulSync and pick \"Sign in with a code\". Then type the code it shows.",
                    color = SoulSyncColors.TextSoft, fontSize = 16.sp, lineHeight = 23.sp, modifier = Modifier.padding(horizontal = 4.dp),
                )
                OverKeyboard(code.length == LinkClient.LETTERS, trouble) {
                    CodeField(code, onChange = {
                        code = it
                        trouble = null
                    }, onGo = ::find)
                    Trouble(trouble)
                    BigButton("Continue", busy = busy, enabled = code.length == LinkClient.LETTERS, onClick = ::find)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WhoAsks(tv: LinkAsk, standing: LinkStanding, busy: Boolean, trouble: String?, onYes: (String) -> Unit, onNo: () -> Unit) {
    var proof by remember(tv.id) { mutableStateOf("") }
    val pin = standing.proof == "pin"
    // the page had moved up for the keyboard: who's asking comes first
    val top = remember { BringIntoViewRequester() }
    LaunchedEffect(tv.id) { top.bringIntoView() }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.055f)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.bringIntoViewRequester(top), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            SettingsTile(Icons.Default.Tv, 48, 14)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("${tv.name.ifBlank { "A device" }} wants to join", color = Color.White, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold)
                SmallPrint("${tv.app} ${tv.version}".trim())
            }
        }
        SmallPrint(
            (if (tv.joinsAsYou) "It signs in as ${standing.profile ?: "you"}." else "It picks its profile on its own screen.") + " Only let in a device you're looking at.",
        )
        OverKeyboard(proof.isNotEmpty(), trouble) {
            if (standing.proof != null) SecretField(
                value = proof,
                hint = "${standing.profile?.let { "$it's" } ?: "Your"} ${if (pin) "PIN" else "password"}",
                digits = pin,
                onChange = { proof = it },
                onGo = { if (proof.isNotEmpty()) onYes(proof) },
            )
            Trouble(trouble)
            BigButton("Let it in", busy = busy, enabled = standing.proof == null || proof.isNotEmpty()) { onYes(proof) }
        }
        BigButton("Not mine", main = false, enabled = !busy, onClick = onNo)
    }
}

@Composable
private fun Linked(tv: LinkAsk, standing: LinkStanding, onMore: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.055f)).padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = SoulSyncColors.AccentLight, modifier = Modifier.size(52.dp))
        Text(
            "${tv.name.ifBlank { "It" }} is linked", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        SmallPrint(if (tv.joinsAsYou) "It signs in by itself now." else "Now pick a profile on its screen.")
        if (standing.print.isNotEmpty()) {
            SmallPrint("If it asks whether this is your server, the fingerprint should be")
            Text(standing.print, color = SoulSyncColors.AccentLight, fontFamily = FontFamily.Monospace, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
    BigButton("Link another", main = false, onClick = onMore)
}

/** a field with its button: on a small phone the keyboard lay over the button. [on] or [words] new: the page moves up to it */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OverKeyboard(on: Boolean, words: String?, content: @Composable () -> Unit) {
    val seen = remember { BringIntoViewRequester() }
    LaunchedEffect(on, words) { if (on || words != null) seen.bringIntoView() }
    Column(Modifier.bringIntoViewRequester(seen).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
}

/** six boxes with a dash between, one field behind them */
@Composable
private fun CodeField(code: String, onChange: (String) -> Unit, onGo: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    BasicTextField(
        value = code,
        onValueChange = { onChange(LinkClient.letters(it)) },
        singleLine = true,
        // a password keyboard has the numbers in reach and doesn't correct "words"
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { onGo() }),
        cursorBrush = SolidColor(Color.Transparent),
        modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "The code on its screen" },
        decorationBox = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                repeat(LinkClient.LETTERS) { i ->
                    if (i == 3) Text("–", color = SoulSyncColors.TextSecondary, fontSize = 22.sp)
                    val next = i == code.length
                    val shape = RoundedCornerShape(12.dp)
                    Box(
                        Modifier.weight(1f).height(60.dp).clip(shape)
                            .background(Color.White.copy(alpha = if (i < code.length) 0.10f else 0.05f))
                            .border(if (next) 2.dp else 1.dp, if (next) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.14f), shape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(code.getOrNull(i)?.toString().orEmpty(), color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        },
    )
}

@Composable
private fun SecretField(value: String, hint: String, digits: Boolean, onChange: (String) -> Unit, onGo: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.fillMaxWidth().clip(shape).background(Color.White.copy(alpha = 0.07f)).border(1.dp, Color.White.copy(alpha = 0.14f), shape)
            .padding(horizontal = 16.dp, vertical = 15.dp),
    ) {
        if (value.isEmpty()) Text(hint, color = SoulSyncColors.TextSecondary, fontSize = 17.sp, maxLines = 1)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 17.sp),
            cursorBrush = SolidColor(SoulSyncColors.AccentLight),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = if (digits) KeyboardType.NumberPassword else KeyboardType.Password, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onGo() }),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
        )
    }
}

@Composable
private fun Trouble(words: String?) {
    if (words != null) Text(
        words, color = Color(0xFFFDA4AF), fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun Says(words: String) = Text(
    words, color = SoulSyncColors.TextSoft, fontSize = 16.sp, lineHeight = 23.sp,
    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.055f)).padding(18.dp),
)

@Composable
private fun BigButton(label: String, main: Boolean = true, busy: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val on = enabled && !busy
    Box(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(CircleShape)
            .background(if (main && (on || busy)) SoulSyncColors.Accent else Color.White.copy(alpha = 0.09f))
            .clickable(enabled = on, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) CircularProgressIndicator(color = SoulSyncColors.OnAccent, strokeWidth = 2.5.dp, modifier = Modifier.size(22.dp))
        else Text(label, color = if (!on) Color.White.copy(alpha = 0.5f) else if (main) SoulSyncColors.OnAccent else Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}
