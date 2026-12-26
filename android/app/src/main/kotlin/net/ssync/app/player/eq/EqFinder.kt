package net.ssync.app.player.eq

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.app.player.skins.readText
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.Reply
import net.ssync.player.eq.EqClient
import net.ssync.player.eq.EqFile
import net.ssync.player.eq.Headphones
import net.ssync.player.eq.MusicEqualizer

private const val NOT_ONE = "There's no equalizer in that. It should have lines like \u201CFilter 1: ON PK Fc 100 Hz Gain 3 dB Q 1.4\u201D."
private const val MOST_BYTES = 256 * 1024

/** what a file had that can't be played, null when that's nothing */
internal fun EqFile.leftOut(): String? = when (skipped) {
    0 -> null
    1 -> "1 line was left out: a kind of filter that can't be played here."
    else -> "$skipped lines were left out: a kind of filter that can't be played here."
}

/** a curve for the headphones you have: looked up by name, or from a file or a page of your own. [onGot]: its name and what's in it */
@Composable
internal fun EqFinder(server: EqClient, onBack: () -> Unit, onGot: (String, EqFile) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Headphones>?>(null) }
    var said by remember { mutableStateOf<String?>(null) }
    var getting by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val tv = LocalIsTv.current
    val wanted = query.trim()
    LaunchedEffect(wanted) {
        said = null
        if (wanted.length < 2) {
            found = null
            return@LaunchedEffect
        }
        delay(300L)
        when (val got = server.find(wanted)) {
            is Reply.Ok -> found = got.data
            else -> {
                found = null
                said = got.why()
            }
        }
    }
    val take: (String?, String) -> Unit = { text, name -> EqFile.read(text.orEmpty())?.let { onGot(name, it) } ?: run { said = NOT_ONE } }
    val pick: (Headphones) -> Unit = { h ->
        if (getting == null) scope.launch {
            getting = h.id
            said = null
            when (val got = server.file(h.id)) {
                is Reply.Ok -> take(got.data, h.name)
                else -> said = got.why()
            }
            getting = null
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            FinderHead(query, onBack) { query = it }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                item { Notes(said, found, wanted) }
                items(found.orEmpty(), key = { it.id }) { h -> FoundRow(h, getting == h.id) { pick(h) } }
                if (!tv) item { OwnFile(take) }
            }
        }
    }
}

private fun Reply<*>.why(): String = when {
    this is Reply.Refused && code == 404 && error.isEmpty() -> MusicEqualizer.OLD_SERVER
    this is Reply.Refused && error.isNotEmpty() -> error
    else -> "The server can't be reached."
}

@Composable
private fun FinderHead(query: String, onBack: () -> Unit, onQuery: (String) -> Unit) {
    val field = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val tv = LocalIsTv.current
    // a phone's keyboard comes up by itself. on a tv it's a window of its own, open from the start
    var asking by rememberSaveable { mutableStateOf(tv && query.isEmpty()) }
    LaunchedEffect(Unit) {
        delay(80L)
        runCatching { field.requestFocus() }
    }
    Row(Modifier.fillMaxWidth().height(60.dp).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).dpadFocusable(CircleShape).clickable(role = Role.Button, onClick = onBack), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
        }
        Text("Find your headphones", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp))
    }
    if (tv) {
        Pill(query.ifEmpty { HINT }, modifier = Modifier.padding(start = 16.dp).focusRequester(field)) { asking = true }
        if (asking) AskFor("Your headphones", query, hint = HINT, done = "Search", onDismiss = { asking = false }) {
            asking = false
            onQuery(it)
        }
    } else OutlinedTextField(
        value = query, onValueChange = onQuery, singleLine = true, placeholder = { Text(HINT, fontSize = 14.sp, color = SoulSyncColors.TextSecondary) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = SoulSyncColors.TextSecondary) }, shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(field),
    )
}

private const val HINT = "Like HD 650 or AirPods Pro"

@Composable
private fun Notes(said: String?, found: List<Headphones>?, wanted: String) {
    val line = when {
        said != null -> said
        found?.isEmpty() == true -> "No measurement of those. Try only the model, or load a file."
        wanted.length < 2 -> "Thousands of pairs were measured by AutoEq and the people behind it. Picking yours evens out what they do to the music."
        else -> return
    }
    Text(line, color = if (said != null) Color(0xFFFFC46B) else SoulSyncColors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(vertical = 6.dp))
}

@Composable
private fun FoundRow(h: Headphones, getting: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxWidth().clip(shape).dpadFocusable(shape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 10.dp)) {
        Text(h.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(if (getting) "Getting it" else "Measured by ${h.by}", color = if (getting) SoulSyncColors.AccentLight else SoulSyncColors.TextSecondary, fontSize = 12.sp)
    }
}

/** from squig.link, PEQdB, REW, a friend: a file, or what was copied */
@Composable
private fun OwnFile(take: (String?, String) -> Unit) {
    val context = LocalContext.current
    val clip = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { take(readText(context, uri, MOST_BYTES), nameOf(context, uri)) }
    }
    Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Heading("Have a curve already?")
        Text("A parametric EQ file from PEQdB, squig.link, AutoEq or REW, or the lines copied from one.", color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Load a file") { runCatching { open.launch(arrayOf("text/*", "application/octet-stream")) } }
            Pill("Paste it") { take(clip.getText()?.text, "Pasted curve") }
        }
    }
}

private fun nameOf(context: Context, uri: Uri): String {
    val name = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()
    return name.substringAfterLast('/').replace(Regex("\\.[A-Za-z0-9]{1,5}$"), "").replace('_', ' ').trim()
}
