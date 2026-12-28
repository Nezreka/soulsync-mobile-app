package net.ssync.app.player.skins

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.ssync.app.player.PlayerDevicePrefs
import net.ssync.app.player.eq.AskFor
import net.ssync.player.skins.Skin
import net.ssync.player.skins.SkinBack
import net.ssync.player.skins.SkinShelf
import net.ssync.player.skins.SkinStore

/**
 * the skins, under the player they change: a tap puts one on, and the real
 * player above shows it with the song you're hearing. nothing to confirm.
 */
@Composable
internal fun SkinPicker(look: SkinLook, scene: SkinScene, on: Skin, own: List<Skin>, gallery: SkinGallery, modifier: Modifier = Modifier, low: Boolean = false, onDone: () -> Unit) {
    var changing by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(SHEET)
            .navigationBarsPadding().padding(top = if (low) 6.dp else 14.dp, bottom = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (changing) "Change ${on.name}" else "Skins", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Word(if (changing) "All skins" else "Change this one") {
                gallery.keep()
                changing = !changing
            }
            Word("Done", strong = true, onClick = onDone)
        }
        if (changing) SkinEditor(on, own, low) else SkinRow(look, scene, on, own, gallery, low)
    }
}

private val SHEET = Color(0xF214161D)

internal fun put(skin: Skin) = PlayerDevicePrefs.update { it.copy(skin = skin.id) }

private fun keep(own: List<Skin>, on: Skin) = PlayerDevicePrefs.update { it.copy(ownSkins = SkinStore.write(own), skin = on.id) }

@Composable
private fun SkinRow(look: SkinLook, scene: SkinScene, on: Skin, own: List<Skin>, gallery: SkinGallery, low: Boolean) {
    val others = gallery.offered(own)
    val all = own + others.map { it.skin } + SkinShelf.ALL
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (all.indexOfFirst { it.id == on.id } - 1).coerceAtLeast(0))
    val feel = rememberFeel()
    val scope = rememberCoroutineScope()
    // they come a moment later, left of the one that's on: without this nobody sees them
    LaunchedEffect(others.isNotEmpty()) {
        if (others.isNotEmpty() && !list.isScrollInProgress) list.scrollToItem((all.indexOfFirst { it.id == on.id } - 1).coerceAtLeast(0))
    }
    LazyRow(state = list, contentPadding = PaddingValues(horizontal = 20.dp, vertical = if (low) 6.dp else 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(all, key = { it.id }) { skin ->
            val from = others.firstOrNull { it.skin.id == skin.id }
            val line = if (others.isEmpty()) null else if (from == null || from.yours) "" else "from ${skin.by}"
            SkinCard(skin, line, scene, skin.id == on.id, look, low) {
                feel.tick()
                gallery.trying = from
                if (from == null) put(skin)
            }
        }
    }
    Bring(on, own, gallery, others.count { !it.yours }) { scope.launch { list.animateScrollToItem(own.size + others.indexOfFirst { !it.yours }) } }
}

/** a small still picture of the player in that skin, with the song's own cover */
@Composable
private fun SkinCard(skin: Skin, line: String?, scene: SkinScene, on: Boolean, now: SkinLook, low: Boolean, onClick: () -> Unit) {
    val mini = remember(skin, now) { now.of(skin) }
    val still = remember { SkinClock() }
    val small = SkinScene(
        look = mini, title = scene.title, artist = scene.artist, artworkUrl = scene.artworkUrl, itemType = scene.itemType,
        playing = false, progress = { 0.38f }, durationMs = scene.durationMs, wave = scene.wave, live = false,
    )
    Column(
        Modifier.width(if (low) 84.dp else 112.dp).semantics { selected = on }.clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClickLabel = "Use ${skin.name}", onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().height(if (low) 104.dp else 148.dp).clip(RoundedCornerShape(16.dp))
                .border(if (on) 2.5.dp else 1.dp, if (on) Color.White else Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp)),
        ) {
            SkinBackdrop(mini, scene.artworkUrl, null)
            Column(Modifier.fillMaxSize().padding(if (low) 7.dp else 10.dp)) {
                SkinStage(small, still, Modifier.fillMaxWidth().weight(1f))
                Spacer(Modifier.height(4.dp))
                Box(Modifier.height(if (low) 14.dp else 22.dp)) { SkinSeek(small, remember { Held() }) }
            }
        }
        Text(skin.name, color = if (on) Color.White else Color.White.copy(alpha = 0.72f), fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, bottom = if (line == null) 6.dp else 0.dp))
        // every card has the line as soon as one does, or the row jumps while it's scrolled
        if (line != null) Text(line, color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 6.dp))
    }
}

/** hand one on, or take one in */
@Composable
private fun Bring(on: Skin, own: List<Skin>, gallery: SkinGallery, others: Int, onOthers: () -> Unit) {
    val context = LocalContext.current
    val clip = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val take: (String?) -> Unit = { text ->
        Skin.read(text.orEmpty()).onSuccess {
            val (all, mine) = SkinStore.add(own, it)
            gallery.trying = null
            keep(all, mine)
            say(context, "${mine.name} is added")
        }.onFailure { say(context, it.message ?: "That isn't a skin file.") }
    }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        // a winamp skin is a zip, one of ours is text
        if (uri != null) scope.launch { if (isZip(context, uri)) net.ssync.app.player.classic.take(context, scope, uri) else take(readSkin(context, uri)) }
    }
    val yours = gallery.yours(on)
    val mine = own.any { it.id == on.id }
    var naming by remember(on.id) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val ask: (suspend () -> String) -> Unit = { what ->
        if (!busy) scope.launch {
            busy = true
            say(context, try { what() } finally { busy = false })
        }
    }
    if (naming) AskFor("What's it called?", on.name, done = "Share", onDismiss = { naming = false }) { name ->
        naming = false
        ask { gallery.share(own, on, name) }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (others > 0) Pill("$others from people here", onClick = onOthers)
        if (gallery.open && mine && yours == null) Pill("Share with everyone here") { naming = true }
        if (yours != null) {
            if (mine && !SkinStore.same(yours.skin, on)) Pill("Share the change") { ask { gallery.share(own, on, on.name) } }
            Pill("Stop sharing") { ask { gallery.unshare(yours) } }
        }
        val classic = PlayerDevicePrefs.state.collectAsState().value.classic
        Pill("Classic when sideways", classic) {
            PlayerDevicePrefs.update { it.copy(classic = !classic) }
            say(context, if (classic) "The classic player is off" else "Turn your phone sideways for the classic player")
        }
        Pill("Send a copy") { share(context, on) }
        Pill("Paste a skin") { take(clip.getText()?.text) }
        Pill("Open a file") { file.launch(arrayOf("*/*")) }
        if (mine) Pill("Delete ${on.name}") {
            keep(SkinStore.remove(own, on.id), SkinShelf.DEFAULT)
            if (yours != null) ask { gallery.unshare(yours) } else say(context, "${on.name} is deleted")
        }
    }
}

private fun say(context: Context, line: String) = Toast.makeText(context.applicationContext, line, Toast.LENGTH_SHORT).show()

private fun share(context: Context, skin: Skin) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "${skin.name}, a SoulSync skin").putExtra(Intent.EXTRA_TEXT, Skin.write(skin))
    runCatching { context.startActivity(Intent.createChooser(send, "Share ${skin.name}")) }
}

private suspend fun isZip(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
    runCatching { context.contentResolver.openInputStream(uri)?.use { it.read() == 'P'.code && it.read() == 'K'.code } }.getOrNull() ?: false
}

/** no more than a skin can be: what's picked may be anything */
private suspend fun readSkin(context: Context, uri: Uri): String? = readText(context, uri, Skin.MOST_LETTERS * 4)

/** a picked file's text, no more than [most] bytes of it */
internal suspend fun readText(context: Context, uri: Uri, most: Int): String? = withContext(Dispatchers.IO) {
    runCatching {
        context.contentResolver.openInputStream(uri)?.use { s ->
            val buffer = ByteArray(most + 1)
            var n = 0
            while (n < buffer.size) {
                val got = s.read(buffer, n, buffer.size - n)
                if (got < 0) break
                n += got
            }
            String(buffer, 0, n, Charsets.UTF_8)
        }
    }.getOrNull()
}

/** what can be changed on any skin. the first change to one of ours makes a copy that's yours */
@Composable
internal fun SkinEditor(on: Skin, own: List<Skin>, low: Boolean, high: Dp = if (low) 210.dp else 390.dp) {
    fun change(by: (Skin) -> Skin) = SkinStore.change(own, on, by).let { (all, mine) -> keep(all, mine) }
    // never so tall that the player it changes is gone
    Column(Modifier.heightIn(max = high).verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Choice("Behind it", listOf("blur" to "Cover, blurred", "cover" to "Cover", "flat" to "One colour", "fade" to "Fade", "glow" to "Glow"), on.back.kind) { k ->
            change { it.copy(back = backOf(it.back, k)) }
        }
        if (on.stage == "desktop") {
            Choice("Window", FACES, on.parts["face"].orEmpty()) { c -> change { it.copy(parts = it.parts + ("face" to c)) } }
            Swatches("Title bar", on.parts["title"].orEmpty()) { c -> change { it.copy(parts = it.parts + ("title" to c) + ("title2" to c) + ("played" to c)) } }
        } else if (on.stage == "pocket") {
            Choice("Glass", listOf("sans" to "In colour", "mono" to "Two colours"), if (on.font == "mono") "mono" else "sans") { f -> change { it.copy(font = f) } }
            Choice("Case", CASES, on.parts["body"].orEmpty()) { c -> change { it.copy(parts = it.parts + ("body" to c) + ("body2" to c.substringBefore('*') + "*0.72")) } }
            Swatches("Highlight", on.parts["bar"].orEmpty()) { c -> change { it.copy(parts = it.parts + ("bar" to c)) } }
        } else if (on.stage == "rack") {
            Choice("Front", FRONTS, on.parts["metal"] ?: "#C9CCD1") { c -> change { it.copy(parts = it.parts + ("metal" to c)) } }
            Swatches("Display", on.parts["glow"].orEmpty()) { c -> change { it.copy(parts = it.parts + ("glow" to c)) } }
        } else {
            Swatches("Colour", on.accent) { c -> change { it.copy(accent = c) } }
        }
        // a skin that's the whole player brings its own bar and its own letters
        if (on.stage in Skin.WHOLE) return@Column
        Choice("Seek bar", listOf("wave" to "The song", "line" to "Line", "dots" to "Dots", "ticks" to "Ruler"), on.seek) { k -> change { it.copy(seek = k) } }
        Choice("Letters", listOf("sans" to "Plain", "condensed" to "Narrow", "serif" to "Book", "mono" to "Typed", "hand" to "By hand", "script" to "Script"), on.font) { k -> change { it.copy(font = k) } }
        if (on.stage == "cover" || on.stage == "type") {
            Choice("Corners", listOf("0" to "Square", "8" to "Small", "22" to "Round", "44" to "Rounder"), on.corner.toString()) { k -> change { it.copy(corner = k.toInt()) } }
        }
    }
}

private fun backOf(now: SkinBack, kind: String): SkinBack = when (kind) {
    "glow", "fade" -> if (now.colors.size > 1) now.copy(kind = kind) else now.copy(kind = kind, colors = if (kind == "glow") listOf(now.colors.first(), "\$main", "\$accent") else listOf("\$main*0.45", now.colors.first()))
    else -> now.copy(kind = kind)
}

@Composable
private fun Choice(label: String, options: List<Pair<String, String>>, picked: String, onPick: (String) -> Unit) = Line(label) {
    options.forEach { (key, name) -> Pill(name, key == picked) { onPick(key) } }
}

private val FRONTS = listOf("#C9CCD1" to "Silver", "#26282C" to "Black", "#D6C49C" to "Champagne", "\$main*0.7" to "Cover", "#8A5A3A" to "Copper", "#5C6B7A" to "Steel")

private val CASES = listOf("#F3F4F1" to "White", "#C9CDD3" to "Silver", "#2A2C31" to "Black", "\$main*0.9" to "Cover", "#D9483B" to "Red", "#3F7FC4" to "Blue", "#B6D957" to "Lime", "#F09CC0" to "Pink", "#E8B23A" to "Gold")

private val FACES = listOf("#C4C7CB" to "Grey", "#CFCBC6" to "Sand", "#4B505B" to "Dark", "\$main*0.6" to "Cover", "#EFC7DE" to "Pink", "#BFD3E6" to "Sky", "#BFD8BF" to "Mint")

private val SWATCHES = listOf("\$main+0.25", "\$accent+0.25", "#FFFFFF", "#FF5A5F", "#FF9F43", "#FFD166", "#7CE0A3", "#38E1C6", "#46C7FF", "#8E7CFF", "#FF7AC6")

@Composable
private fun Swatches(label: String, picked: String, onPick: (String) -> Unit) = Line(label) {
    SWATCHES.forEach { c ->
        when (c) {
            SWATCHES[0] -> Pill("Cover", c == picked) { onPick(c) }
            SWATCHES[1] -> Pill("Cover, second", c == picked) { onPick(c) }
            else -> Box(
                Modifier.size(34.dp).clip(CircleShape).background(Color(net.ssync.player.skins.SkinColor.read(c, net.ssync.player.skins.CoverColors.OURS)))
                    .border(if (c == picked) 3.dp else 1.dp, if (c == picked) Color.White else Color.White.copy(alpha = 0.2f), CircleShape)
                    .semantics { selected = c == picked }.clickable(onClickLabel = "Use this colour", role = Role.Button) { onPick(c) },
            )
        }
    }
}

@Composable
private fun Line(label: String, content: @Composable () -> Unit) = Column {
    Text(label, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, bottom = 6.dp))
    Row(Modifier.fillMaxWidth().ownLine().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { content() }
}

@Composable
private fun Pill(label: String, on: Boolean = false, onClick: () -> Unit) = Box(
    Modifier.height(36.dp).clip(CircleShape).background(if (on) Color.White else Color.White.copy(alpha = 0.10f)).semantics { selected = on }.clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
    contentAlignment = Alignment.Center,
) { Text(label, color = if (on) Color(0xFF14161D) else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }

@Composable
private fun Word(label: String, strong: Boolean = false, onClick: () -> Unit) = Box(
    Modifier.height(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
    contentAlignment = Alignment.Center,
) { Text(label, color = if (strong) Color.White else Color.White.copy(alpha = 0.75f), fontSize = 14.sp, fontWeight = if (strong) FontWeight.Bold else FontWeight.Medium) }
