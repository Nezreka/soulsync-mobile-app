package net.ssync.app.player

import android.Manifest
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.ssync.network.CandidateAddressRacer
import net.ssync.network.CertPinningOkHttp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.theme.SoulSyncTheme
import net.ssync.player.HearResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.SoulSyncPlaybackService
import net.ssync.player.provePublic
import net.ssync.player.together.ListeningRooms
import net.ssync.storage.KeystoreServerVault
import okhttp3.OkHttpClient

/**
 * Hear over the lock screen: identify, tapped on a locked phone, listens right
 * there and shows the song. nothing else of the app is ever up here, and
 * opening the song asks for the pin or finger first.
 *
 * the manifest's showWhenLocked is what lets android open it without asking.
 * nobody but our own buttons gets in (it isn't exported), and the rules are the
 * Hear page's: the microphone runs for a tap, while this is in front, and is
 * off the moment it isn't.
 *
 * on an unlocked phone it only hands on to the app's own Hear page.
 */
class HearLockActivity : ComponentActivity() {
    private val tap = HearTap()
    private val hands = Handler(Looper.getMainLooper())
    private var server by mutableStateOf<Server?>(null)
    /** the phone is asking for its pin or finger */
    private var asking = false
    private var tries = 0
    private lateinit var listening: HearListening

    private class Server(val api: PlayerApiClient, val http: OkHttpClient)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!locked()) {
            // android 14's tile asks for the pin before it opens us
            startActivity(HearArrival.intent(this))
            finish()
            return
        }
        if (Build.VERSION.SDK_INT < 27) {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
        listening = HearListening(
            lifecycleScope,
            server = { (server ?: find())?.also { server = it }?.api },
            quiet = ::hush,
            onDeviceRevoked = { listening.ui = HearUi.Failed(NOT_PAIRED) },
            atOnce = true,
        )
        // made again by android itself: nobody tapped
        if (savedInstanceState == null) tap.tapped()
        setContent { SoulSyncTheme { Page() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // a song from before was still up here, and the phone is unlocked by now
        if (!locked() || !::listening.isInitialized) {
            if (!isFinishing) startActivity(HearArrival.intent(this))
            return finishAndRemoveTask()
        }
        if (!listening.active) tap.tapped()
    }

    override fun onStart() {
        super.onStart()
        hands.removeCallbacksAndMessages(null)
    }

    /** the screen goes dark, a call, home: the microphone is off that moment */
    override fun onPause() {
        super.onPause()
        if (!::listening.isInitialized || !listening.settle()) return
        listening.ui = if (tap.interrupted(SystemClock.elapsedRealtime())) HearUi.Idle
        else HearUi.Failed("Listening stopped because the screen went away.")
    }

    override fun onStop() {
        super.onStop()
        if (::listening.isInitialized && !asking && !isFinishing) gone()
    }

    private fun gone() {
        // a song that was found can be looked at once more, the rest is over
        hands.postDelayed(::finishAndRemoveTask, if (listening.ui is HearUi.Found) KEEPS_A_SONG_MS else GONE_MS)
    }

    override fun onDestroy() {
        hands.removeCallbacksAndMessages(null)
        if (::listening.isInitialized) listening.end()
        super.onDestroy()
    }

    private fun locked(): Boolean = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    /** the first time it's explained, and android asks for the microphone: both belong into the app */
    private fun mayListen(): Boolean = HearPlace.explained(this) &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun listen() {
        if (mayListen()) listening.start()
        else {
            listening.ui = HearUi.Failed("Unlock your phone this once. Hear says what happens to the sound before it listens for the first time.")
            open(null)
        }
    }

    /** into the app, with the song when there is one */
    private fun open(song: HearResult?) {
        if (asking || isFinishing) return
        fun through() {
            if (isFinishing) return
            if (song != null) HearPlace.found = song
            startActivity(if (song != null) HearArrival.page(this) else HearArrival.intent(this))
            finishAndRemoveTask()
        }
        val guard = getSystemService(KeyguardManager::class.java)
        if (guard == null || !guard.isKeyguardLocked) return through()
        asking = true
        tries++
        val at = SystemClock.elapsedRealtime()
        fun again() {
            asking = false
            if (tries < MOST_TRIES) hands.postDelayed({ open(song) }, AGAIN_MS) else tries = 0
        }
        guard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = through()

            // a no this fast isn't a person's: the panel with the tile was still closing
            override fun onDismissCancelled() {
                if (HearArrival.byItself(at, SystemClock.elapsedRealtime())) return again()
                asking = false
                tries = 0
                // the screen went dark over the question
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) gone()
            }

            override fun onDismissError() = again()
        })
    }

    /** your own server, wherever it answers now. the app isn't open to know */
    private suspend fun find(): Server? = withContext(Dispatchers.IO) {
        runCatching {
            val record = KeystoreServerVault(applicationContext).load() ?: return@runCatching null
            val http = CertPinningOkHttp.createPinnedClient(record.certFingerprintSha256, deviceTokenProvider = { record.deviceToken })
            provePublic(record)
            val base = CandidateAddressRacer(http).selectBestBaseUrl(record.candidateAddresses) ?: record.lastWorkingBaseUrl
            Server(PlayerApiClient(base, http), http)
        }.getOrNull()
    }

    /** our own music would only hear itself. a listening room goes on for the others */
    private fun hush() {
        if (ListeningRooms.on) return
        val token = SessionToken(this, ComponentName(this, SoulSyncPlaybackService::class.java))
        val coming = MediaController.Builder(this, token).buildAsync()
        coming.addListener({
            runCatching { coming.get() }.getOrNull()?.let { if (it.isPlaying) it.pause() }
            MediaController.releaseFuture(coming)
        }, ContextCompat.getMainExecutor(this))
    }

    @Composable
    private fun Page() {
        val inFront = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(tap.wanted, inFront) {
            if (!tap.wanted) return@LaunchedEffect
            // the panel it was tapped in closes first: a pause ends the listening
            delay(if (inFront) SETTLED_MS else NO_FOCUS_MS)
            lifecycle.withResumed { if (tap.take(SystemClock.elapsedRealtime())) listen() }
        }
        val busy = listening.ui is HearUi.Listening
        LaunchedEffect(busy) {
            // the lock screen goes dark within seconds
            if (busy) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val on = server
        val song = (listening.ui as? HearUi.Found)?.result
        val kept = remember(song, on) {
            if (song == null || on == null) null
            else HearKeeping(
                lifecycleScope, song, on.api,
                onDeviceRevoked = { listening.ui = HearUi.Failed(NOT_PAIRED) },
                // the app behind the lock has its own hearts
                onHeart = { HearPlace.heartsMoved++ },
            )
        }
        val art = song?.let { on?.api?.artwork }?.let { a ->
            song.openAlbumId?.let { a.albumArtwork(it) } ?: a.resolve(song.recording?.imageUrl)
        }
        HearLockPage(
            ui = listening.ui,
            level = listening.level,
            kept = kept,
            onListen = ::listen,
            onStop = listening::stop,
            onOpen = { tries = 0; open(kept?.now ?: song) },
            onClose = ::finishAndRemoveTask,
        ) { modifier ->
            if (on != null && art != null) {
                val pictures = remember(on) { createPinnedImageLoader(applicationContext, on.api.baseUrl, on.http, onDisk = false) }
                CompositionLocalProvider(LocalSoulSyncImageLoader provides pictures) {
                    SoulSyncArtwork(url = art, contentDescription = null, fallbackIcon = Icons.Default.MusicNote, modifier = modifier)
                }
            } else {
                Box(modifier.background(Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.MusicNote, contentDescription = null, tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(56.dp))
                }
            }
        }
    }

    companion object {
        private const val REQUEST = 0x4ea3
        private const val SETTLED_MS = 300L
        private const val NO_FOCUS_MS = 1_500L
        private const val AGAIN_MS = 400L
        private const val MOST_TRIES = 4
        private const val GONE_MS = 1_000L
        private const val KEEPS_A_SONG_MS = 120_000L
        private const val NOT_PAIRED = "This phone isn't connected to your SoulSync any more. Open the app to connect it again."

        fun intent(context: Context): Intent = Intent(context, HearLockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)

        fun pending(context: Context): PendingIntent = PendingIntent.getActivity(
            context, REQUEST, intent(context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

/**
 * one tap, one listen. a pause right after it began is the phone's own (the
 * panel with the tile closing over us), and the tap still counts when we're
 * back a moment later
 */
internal class HearTap {
    var wanted by mutableStateOf(false)
        private set
    private var began = 0L
    private var starts = 0
    private var until = Long.MAX_VALUE

    fun tapped() {
        starts = 0
        until = Long.MAX_VALUE
        wanted = true
    }

    fun take(now: Long): Boolean {
        if (!wanted) return false
        wanted = false
        if (now > until) return false
        began = now
        starts++
        return true
    }

    fun interrupted(now: Long): Boolean {
        if (starts == 0 || starts >= MOST_STARTS || now - began > HearArrival.SETTLES_IN_MS) return false
        until = now + BACK_WITHIN_MS
        wanted = true
        return true
    }

    private companion object {
        const val MOST_STARTS = 3
        const val BACK_WITHIN_MS = 5_000L
    }
}

/** what a locked phone shows: the listening, the song, and the way into the app */
@Composable
internal fun HearLockPage(
    ui: HearUi,
    level: Float,
    kept: HearKeeping?,
    onListen: () -> Unit,
    onStop: () -> Unit,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    cover: @Composable (Modifier) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().background(Color(0xFF0B0B0F)).safeDrawingPadding().padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Hear", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Close, contentDescription = "Close", tint = SoulSyncColors.TextSoft)
            }
        }
        Column(
            modifier = Modifier.weight(1f).widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
        ) {
            when (ui) {
                HearUi.Idle, HearUi.FirstAsk -> {
                    HearMicButton(listening = false, level = 0f, onClick = onListen)
                    Words("Tap to listen", "Hold your phone up to the music.")
                }
                is HearUi.Listening -> {
                    HearMicButton(listening = true, level = level, onClick = onStop)
                    if (ui.searching) Words("Searching...", "Your server has the sound. You can put the phone down.")
                    else Words("Listening...", "Hold your phone up to the music.")
                }
                is HearUi.Found -> {
                    val song = ui.result.recording
                    cover(Modifier.size(220.dp).clip(RoundedCornerShape(18.dp)))
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (ui.result.isLikely) Text("LIKELY", color = Color(0xFFF5C15C), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(
                            song?.title.orEmpty(), color = Color.White, fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                        )
                        Text(song?.artist.orEmpty(), color = SoulSyncColors.TextSoft, fontSize = 17.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        song?.album?.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = SoulSyncColors.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Text(
                            ui.result.provenance(),
                            color = if (ui.result.inLibrary) SoulSyncColors.AccentLight else SoulSyncColors.TextSecondary, fontSize = 13.sp,
                        )
                    }
                    // a likely one is somebody's guess: say it's right first
                    var sure by remember(ui.result) { mutableStateOf(!ui.result.isLikely) }
                    if (sure && kept != null) HearKeepButtons(kept, centred = true)
                    HearPills(
                        buildList {
                            add((if (ui.result.inLibrary) "Play or open" else "Open in SoulSync") to onOpen)
                            if (!sure && kept?.any == true) add("That's the song" to { sure = true })
                            add("Listen again" to onListen)
                        },
                    )
                }
                is HearUi.NoMatch -> {
                    Words("No match", "Nothing that answered knows that one. A quiet room or a short listen can do that too.")
                    HearPills(listOf("Try again" to onListen))
                }
                HearUi.CouldntHear -> {
                    Words("Couldn't hear it well enough", "Move closer to the music and try again.")
                    HearPills(listOf("Try again" to onListen))
                }
                is HearUi.Failed -> {
                    Words(null, ui.why)
                    HearPills(listOf("Try again" to onListen, "Open SoulSync" to onOpen))
                }
            }
        }
        Text("While your phone is locked, only the song shows here.", color = SoulSyncColors.TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Words(title: String?, text: String) = Column(
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    if (title != null) Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    Text(text, color = SoulSyncColors.TextSoft, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
}
