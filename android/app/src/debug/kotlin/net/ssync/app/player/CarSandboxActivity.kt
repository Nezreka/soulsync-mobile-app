package net.ssync.app.player

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.lifecycleScope
import androidx.media3.session.SessionToken
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.ssync.player.DownloadTask
import net.ssync.player.OfflineCodec
import net.ssync.player.PlayerApiClient
import net.ssync.player.SoulSyncPlaybackService
import net.ssync.player.TaskState
import net.ssync.storage.KeystoreServerVault
import net.ssync.storage.PairedServerRecord
import okhttp3.OkHttpClient

/**
 * what a car gets, without a car: it connects to the player the way android
 * auto does, with no server and nothing of the app set up. extras: "songs"
 * saves some downloads first ("books" a book and an episode too), "open" is the list to show, "play" an id to
 * play, "say" words to say. "keep" leaves the downloads of before, "paired"
 * makes up a server that never answers, "bar" shows the app's own mini player
 */
class CarSandboxActivity : ComponentActivity() {
    private var tabs by mutableStateOf<List<MediaBrowser.MediaItem>>(emptyList())
    private var rows by mutableStateOf<List<MediaBrowser.MediaItem>>(emptyList())
    private var state by mutableStateOf("connecting")
    private var now by mutableStateOf("")
    private lateinit var browser: MediaBrowser

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val saved = File(filesDir, "soulsync_offline")
        // only ever a folder it made itself: somebody's downloads stay as they are
        val mine = File(saved, "made-by-the-car-sandbox")
        if (intent.getBooleanExtra("paired", false)) runBlocking { pretendPaired() }
        if (!intent.getBooleanExtra("keep", false) && (!saved.exists() || mine.exists())) {
            saved.deleteRecursively()
            if (intent.getBooleanExtra("songs", false)) {
                save(saved, intent.getBooleanExtra("books", false))
                mine.createNewFile()
            }
        }
        browser = MediaBrowser(this, ComponentName(this, SoulSyncPlaybackService::class.java), object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() {
                state = "connected, root \"${browser.root}\""
                show(browser.root) { tabs = it }
                show(intent.getStringExtra("open") ?: "listen") { rows = it }
                val drive = MediaController(this@CarSandboxActivity, browser.sessionToken)
                intent.getStringExtra("play")?.let { drive.transportControls.playFromMediaId(it, null) }
                intent.getStringExtra("say")?.let { drive.transportControls.playFromSearch(it, null) }
                window.decorView.postDelayed(object : Runnable {
                    override fun run() {
                        val song = drive.metadata?.description
                        now = "state ${drive.playbackState?.state}, at ${drive.playbackState?.position} ms, ${drive.queue?.size ?: 0} in the queue: ${song?.title} / ${song?.subtitle}"
                        window.decorView.postDelayed(this, 500)
                    }
                }, 500)
            }

            override fun onConnectionFailed() {
                state = "refused"
            }
        }, null)
        browser.connect()
        setContent { Screen() }
    }

    /** a phone that has a server already keeps it */
    private suspend fun pretendPaired() {
        val vault = KeystoreServerVault(applicationContext)
        if (vault.load() != null) return
        vault.save(
            PairedServerRecord(
                lookupId = "sandbox", serverPubkey = "sandbox", certFingerprintSha256 = "00".repeat(32), candidateAddresses = emptyList(),
                lastWorkingBaseUrl = "https://127.0.0.1:9", deviceToken = "sandbox", profileId = "1", profileName = "Sandbox",
            ),
        )
    }

    /** the app's mini player on the same player, the way PlayerShell follows it */
    @Composable
    private fun Bar() {
        var player by remember { mutableStateOf<androidx.media3.session.MediaController?>(null) }
        val coordinator = remember { PlaybackCoordinator(PlayerApiClient("http://sandbox.invalid", OkHttpClient()), lifecycleScope, { player }) }
        LaunchedEffect(Unit) {
            val token = SessionToken(this@CarSandboxActivity, ComponentName(this@CarSandboxActivity, SoulSyncPlaybackService::class.java))
            val asked = androidx.media3.session.MediaController.Builder(this@CarSandboxActivity, token).buildAsync()
            asked.addListener({ player = asked.get() }, mainExecutor)
            while (true) {
                coordinator.rehydrateFromController()
                coordinator.syncAudioProgress()
                delay(500)
            }
        }
        val pictures = remember { createPinnedImageLoader(applicationContext, "http://sandbox.invalid", OkHttpClient()) }
        CompositionLocalProvider(LocalSoulSyncImageLoader provides pictures) {
            coordinator.activeItem?.let { MiniTransportBarHost(coordinator, it) }
        }
    }

    override fun onDestroy() {
        browser.disconnect()
        super.onDestroy()
    }

    private fun show(id: String, then: (List<MediaBrowser.MediaItem>) -> Unit) = browser.subscribe(id, object : MediaBrowser.SubscriptionCallback() {
        override fun onChildrenLoaded(parentId: String, children: List<MediaBrowser.MediaItem>) = then(children)
        override fun onError(parentId: String) {
            state = "no answer for $parentId"
        }
    })

    @Composable
    private fun Screen() = Column(Modifier.fillMaxSize().background(Color(0xFF101418)).padding(24.dp)) {
        Text(state, color = Color.Gray, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            tabs.forEach { tab ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { show(tab.mediaId.orEmpty()) { rows = it } }) {
                    Picture(tab, 28)
                    Text("${tab.description.title}", color = Color.White, fontSize = 13.sp)
                }
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(rows) { row ->
                val group = row.description.extras?.getString("android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT")
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 5.dp)) {
                    Picture(row, 44)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text("${row.description.title}" + if (row.isPlayable) "  ▶" else if (row.isBrowsable) "  ›" else "", color = Color.White, fontSize = 16.sp)
                        Text(listOfNotNull(row.description.subtitle, group?.let { "[$it]" }, row.mediaId).joinToString("  "), color = Color.Gray, fontSize = 11.sp)
                    }
                }
            }
        }
        if (intent.getBooleanExtra("bar", false)) Bar()
        Text(now, color = Color(0xFF1ED760), fontSize = 13.sp)
    }

    /** as the car reads it: from the address alone */
    @Composable
    private fun Picture(row: MediaBrowser.MediaItem, size: Int) {
        val uri = row.description.iconUri
        val picture by produceState<ImageBitmap?>(null, uri) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    when (uri?.scheme) {
                        "content" -> contentResolver.openInputStream(uri)?.use(BitmapFactory::decodeStream)?.asImageBitmap()
                        "android.resource" -> {
                            val id = resources.getIdentifier(uri.lastPathSegment, uri.pathSegments[0], uri.authority)
                            resources.getDrawable(id, theme).toBitmap(96, 96).asImageBitmap()
                        }
                        else -> null
                    }
                }.getOrNull()
            }
        }
        Box(Modifier.size(size.dp).background(if (picture == null) Color(0xFF5A1E1E) else Color.Transparent)) {
            picture?.let { Image(it, null, Modifier.fillMaxSize()) }
        }
    }

    /** three songs of an album and one on its own, as the app saves them. each hums a note of its own */
    private fun save(dir: File, books: Boolean) {
        dir.mkdirs()
        val songs = listOf("Atlas" to "Bicep", "Apricots" to "Bicep", "Saku" to "Bicep", "Kyoto" to "Phoebe Bridgers").mapIndexed { i, (title, artist) ->
            val sound = File(dir, "$i.wav").apply { writeBytes(hum(220.0 + 60 * i)) }
            val cover = File(dir, "$i.jpg")
            val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).also { b ->
                Canvas(b).apply {
                    drawColor(if (i < 3) 0xFF2F5D8A.toInt() else 0xFF8A3D5D.toInt())
                    drawCircle(100f, 100f, 60f, Paint().apply { color = 0xFFFFD27F.toInt() })
                }
            }
            cover.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            DownloadTask(
                key = "track:${i + 1}", itemType = "track", itemId = "${i + 1}", title = title, artist = artist,
                groupType = if (i < 3) "album" else "track", groupId = if (i < 3) "12" else "4", groupTitle = if (i < 3) "Isles" else "",
                sortIndex = i, state = TaskState.DOWNLOADED, localPath = sound.path, localArtwork = cover.path,
                totalBytes = sound.length(), completedAtMs = 1_000L * (10 - i),
            )
        }
        val spoken = if (!books) emptyList() else listOf(
            Triple("audiobook", "B0HAIL", "Project Hail Mary"), Triple("podcast_episode", "3:ep:2", "The one about the moon"),
        ).mapIndexed { i, (type, id, title) ->
            val sound = File(dir, "spoken$i.wav").apply { writeBytes(hum(330.0 + 60 * i, seconds = 180)) }
            DownloadTask(
                key = "$type:$id", itemType = type, itemId = id, title = title, artist = if (i == 0) "Andy Weir" else "Hard Fork",
                groupType = if (i == 0) "audiobook" else "podcast", groupId = id, groupTitle = if (i == 0) title else "Hard Fork",
                state = TaskState.DOWNLOADED, localPath = sound.path, localArtwork = File(dir, "3.jpg").path,
                totalBytes = sound.length(), completedAtMs = 1_000L * (20 - i), positionS = if (i == 0) 60.0 else 0.0, durationS = 180.0,
            )
        }
        File(dir, "downloads.json").writeText(OfflineCodec.encodeTasks(songs + spoken))
    }

    private fun hum(hz: Double, seconds: Int = 30, rate: Int = 8000): ByteArray {
        val size = seconds * rate * 2
        val out = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(size)
        for (i in 0 until seconds * rate) out.putShort((3000 * sin(2 * PI * hz * i / rate)).toInt().toShort())
        return out.array()
    }
}
