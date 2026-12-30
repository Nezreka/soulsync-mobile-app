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
import android.os.PowerManager
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.ImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.ssync.app.player.skins.rememberCoverColors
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
    private val leave = Runnable { if (!isFinishing) finishAndRemoveTask() }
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

    override fun onResume() {
        super.onResume()
        hands.removeCallbacks(leave)
    }

    /** the screen goes dark, a call, home: the microphone is off that moment */
    override fun onPause() {
        super.onPause()
        if (!::listening.isInitialized) return
        if (listening.settle()) {
            listening.ui = if (tap.interrupted(SystemClock.elapsedRealtime())) HearUi.Idle
            else HearUi.Failed("Listening stopped because the screen went away.")
        }
        // a busy phone says onStop seconds later. whoever woke it before that
        // found this still lying over the lock screen
        if (!asking && getSystemService(PowerManager::class.java)?.isInteractive == false) gone(dark = true)
    }

    override fun onStop() {
        super.onStop()
        if (::listening.isInitialized && !asking && !isFinishing) gone()
    }

    private fun gone(dark: Boolean = false) {
        hands.removeCallbacks(leave)
        when {
            // a song that was found can be looked at once more, the rest is over
            listening.ui is HearUi.Found -> hands.postDelayed(leave, KEEPS_A_SONG_MS)
            // nothing comes back from the dark: no waiting, or a quick second
            // press on the power button still finds it here
            dark -> leave.run()
            else -> hands.postDelayed(leave, GONE_MS)
        }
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
        // the songs heard before are the app's to show. a guest's server has no hearts, and nothing is kept
        LaunchedEffect(kept) { if (song != null && kept?.any == true) HearHeard.mine(this@HearLockActivity)?.add(song) }
        LaunchedEffect(kept?.liked, kept?.wanted) { kept?.takeIf { it.any }?.let { HearHeard.mine(this@HearLockActivity)?.learned(it.now) } }
        HearFeel(listening.ui)
        val art = if (song != null && on != null) song.hearCover(on.api) else null
        // nobody above us has one: until the server is found it's a plain one, and there's no cover yet either
        val pictures = remember(on) {
            on?.let { createPinnedImageLoader(applicationContext, it.api.baseUrl, it.http, onDisk = false) } ?: ImageLoader(applicationContext)
        }
        CompositionLocalProvider(LocalSoulSyncImageLoader provides pictures) {
            Locked(kept, song, on, art)
        }
    }

    @Composable
    private fun Locked(kept: HearKeeping?, song: HearResult?, on: Server?, art: String?) {
        HearLockPage(
            ui = listening.ui,
            live = listening.live,
            tooQuiet = listening.tooQuiet,
            kept = kept,
            colors = rememberHearColors(rememberCoverColors(art)),
            onListen = ::listen,
            onStop = listening::stop,
            onOpen = { tries = 0; open(kept?.now ?: song) },
            onClose = ::finishAndRemoveTask,
            // a very small screen keeps the room for its buttons
            sung = if (song?.inLibrary == true && on != null && LocalConfiguration.current.screenHeightDp >= 660) ({ HearSung(song, on.api) }) else null,
        ) { modifier ->
            if (art != null) SoulSyncArtwork(url = art, contentDescription = null, fallbackIcon = Icons.Default.MusicNote, modifier = modifier)
            else Box(modifier.background(Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.MusicNote, contentDescription = null, tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(56.dp))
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
    live: HearLive,
    tooQuiet: Boolean,
    kept: HearKeeping?,
    colors: HearColors,
    onListen: () -> Unit,
    onStop: () -> Unit,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    /** the words sung right now, when they're known */
    sung: (@Composable () -> Unit)? = null,
    cover: @Composable (Modifier) -> Unit,
) = Box(Modifier.fillMaxSize().background(Color(0xFF08080B))) {
    AnimatedVisibility(ui is HearUi.Found, enter = fadeIn(tween(700)), exit = fadeOut(tween(200))) { HearBackdrop(colors, cover = cover) }
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Hear", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Close, contentDescription = "Close", tint = SoulSyncColors.TextSoft)
            }
        }
        AnimatedContent(
            targetState = ui,
            contentKey = { (it as? HearUi.Found)?.result?.recording },
            transitionSpec = { fadeIn(tween(420)) togetherWith fadeOut(tween(260)) },
            label = "hearLock",
            modifier = Modifier.weight(1f).widthIn(max = 480.dp).fillMaxWidth(),
        ) { now ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
            ) {
                if (now is HearUi.Found) LockedSong(now.result, colors, kept, onListen, onOpen, sung, cover)
                else {
                    HearButton(now, live, tooQuiet, onTap = if (now is HearUi.Listening) onStop else onListen)
                    if (now is HearUi.Failed) HearPills(listOf("Try again" to onListen, "Open SoulSync" to onOpen))
                    else if (now is HearUi.NoMatch || now == HearUi.CouldntHear) HearPills(listOf("Try again" to onListen))
                }
            }
        }
        Text("Your phone stays locked.", color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

/** a song over the lock screen. it opens in the app, after the pin or finger */
@Composable
private fun LockedSong(
    result: HearResult,
    colors: HearColors,
    kept: HearKeeping?,
    onListen: () -> Unit,
    onOpen: () -> Unit,
    sung: (@Composable () -> Unit)?,
    cover: @Composable (Modifier) -> Unit,
) {
    // a likely one is somebody's guess: say it's right first
    var sure by remember(result) { mutableStateOf(!result.isLikely) }
    val open = HearMain(if (result.inLibrary) Icons.Default.PlayArrow else Icons.AutoMirrored.Filled.OpenInNew, if (result.inLibrary) "Play or open" else "Open in SoulSync", run = onOpen)
    val wish = if (sure && kept != null) kept.wishButton() else null
    val main = when {
        !sure && kept?.any == true -> HearMain(Icons.Default.Check, "That's the song") { sure = true }
        else -> wish ?: open
    }
    HearFoundView(
        result, colors, main,
        deeds = listOfNotNull(
            if (sure && kept != null) kept.heart() else null,
            if (main !== open) HearDeed(open.icon, open.label, run = open.run) else null,
        ),
        note = if (!sure) LIKELY_MEANS else kept?.note,
        onAgain = onListen,
        sung = if (sure) sung else null,
        cover = cover,
    )
}
