package net.ssync.app.player.classic

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.ssync.app.player.PlayerDevicePrefs
import net.ssync.player.classic.ClassicBars
import net.ssync.player.classic.ClassicMap

/** every skin as a small player. a tap puts it on, the big one beside the list shows it */
@Composable
internal fun ClassicSkins(on: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val all = remember(ClassicShelf.changed) { ClassicShelf.all(context) }
    val add = rememberAddSkin()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Classic skins", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Chip("Done", plain = true, onClick = onDone)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Add a skin", onClick = add)
            Chip("Find skins") { find(context) }
            all.firstOrNull { it.id == on && it.file != null }?.let { mine ->
                Chip("Delete ${mine.name}") {
                    ClassicShelf.drop(context, mine.id)
                    PlayerDevicePrefs.update { it.copy(classicSkin = ClassicShelf.OURS) }
                }
            }
        }
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(all, key = { it.id }) { e -> SkinTile(e, e.id == on) { PlayerDevicePrefs.update { it.copy(classicSkin = e.id) } } }
            if (all.size == 1) item {
                Text("Any skin made for Winamp 2 works here. They're .wsz files.", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, lineHeight = 17.sp)
            }
        }
    }
}

@Composable
private fun SkinTile(e: ClassicEntry, on: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val look by produceState<ClassicLook?>(null, e.id) { value = ClassicShelf.look(context, e.id) }
    Column(Modifier.fillMaxWidth().semantics { selected = on; contentDescription = e.name }.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClickLabel = "Use ${e.name}", onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(ClassicMap.WIDTH / ClassicMap.HEIGHT.toFloat()).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.06f))
                .border(if (on) 2.5.dp else 1.dp, if (on) Color.White else Color.White.copy(alpha = 0.16f), RoundedCornerShape(6.dp)),
        ) { look?.let { l -> Canvas(Modifier.fillMaxSize()) { drawClassic(l, SAMPLE) } } }
        Text(e.name, color = if (on) Color.White else Color.White.copy(alpha = 0.75f), fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
    }
}

/** a player that plays, for the small pictures */
private val SAMPLE = ClassicFrame(
    words = "SoulSync", seconds = 83, state = ClassicFrame.State.PLAYING, kbps = 320, khz = 44, channels = 2, place = 0.34f, volume = 0.75f,
    bars = ClassicBars().apply { step(FloatArray(19) { i -> (0.95f - i * 0.035f) * (0.62f + 0.38f * kotlin.math.sin(i * 1.9f)) }, 0.016f) },
)

@Composable
internal fun rememberAddSkin(): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // phones have no name for .wsz: with a filter it couldn't be picked
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) take(context, scope, uri) }
    return { file.launch(arrayOf("*/*")) }
}

/** a skin from a file goes on the shelf and on the player */
internal fun take(context: Context, scope: CoroutineScope, uri: Uri) {
    scope.launch {
        ClassicShelf.add(context, uri).onSuccess { id ->
            PlayerDevicePrefs.update { it.copy(classic = true, classicSkin = id) }
            say(context, "${id.removeSuffix(".wsz")} is on. Turn your phone sideways.")
        }.onFailure { say(context, it.message ?: "That skin can't be read.") }
    }
}

private fun find(context: Context) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://skins.webamp.org")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { say(context, "There's no browser on this device.") }
}

private fun say(context: Context, line: String) = Toast.makeText(context.applicationContext, line, Toast.LENGTH_SHORT).show()

@Composable
private fun Chip(label: String, plain: Boolean = false, onClick: () -> Unit) = Box(
    Modifier.height(38.dp).clip(CircleShape).background(if (plain) Color.Transparent else Color.White.copy(alpha = 0.12f)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
    contentAlignment = Alignment.Center,
) { Text(label, color = Color.White, fontSize = 13.sp, fontWeight = if (plain) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1) }
