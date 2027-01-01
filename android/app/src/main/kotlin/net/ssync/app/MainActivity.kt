package net.ssync.app

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.os.Build
import androidx.lifecycle.lifecycleScope
import net.ssync.app.player.PlayerShell
import net.ssync.connect.PairingLink
import net.ssync.connect.PairingLinkDecision
import net.ssync.connect.DeviceCodeClient
import net.ssync.connect.RendezvousClient
import net.ssync.network.isFireTv
import net.ssync.pairing.PairingScreen
import net.ssync.pairing.PairingViewModel
import net.ssync.pairing.pairingDeviceName
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.theme.SoulSyncTheme
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.TvFocusIndication
import net.ssync.pairing.ui.isAndroidTv
import net.ssync.player.SoulSyncPlaybackService
import net.ssync.player.demo.DemoPlace
import net.ssync.storage.KeystoreServerVault
import net.ssync.storage.PairedServerRecord

class MainActivity : ComponentActivity() {
    // a soulsync://pair link from a phone camera, waiting for the root to take it
    private var incomingLink by mutableStateOf<String?>(null)

    // a game being played takes the controller first: its buttons and sticks
    // are the game's, never the app's focus (net.ssync.app.games.GameInputHook)
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        // a key while the screensaver is up only wakes the app
        if (event.action == android.view.KeyEvent.ACTION_DOWN && net.ssync.app.player.Screensaver.consumeKey(event.keyCode)) return true
        net.ssync.app.player.Screensaver.noteActivity()
        return net.ssync.app.games.GameInputHook.dispatchKey(event) { super.dispatchKeyEvent(it) } ||
            (tv && HeldOk.handle(event, window.decorView)) || super.dispatchKeyEvent(event) ||
            (fireTv && FireTvMenu.handle(event, window.decorView) { super.dispatchKeyEvent(it) })
    }

    private val tv by lazy { isAndroidTv() }

    // the one remote here with a Menu button
    private val fireTv by lazy { isFireTv() }

    override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent): Boolean {
        net.ssync.app.player.Screensaver.noteActivity()
        return net.ssync.app.games.GameInputHook.dispatchMotion(ev) || super.dispatchGenericMotionEvent(ev)
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        net.ssync.app.player.Screensaver.noteActivity()
        return net.ssync.app.games.GameInputHook.dispatchTouch(ev) || super.dispatchTouchEvent(ev)
    }

    // a captured mouse (a PC being played) comes in here
    override fun dispatchTrackballEvent(ev: android.view.MotionEvent): Boolean =
        net.ssync.app.games.GameInputHook.dispatchMotion(ev) || super.dispatchTrackballEvent(ev)

    private fun takeLink(intent: Intent?) {
        // identify, tapped outside the app: it listens once the phone is unlocked
        net.ssync.app.player.HearArrival.take(this, intent)
        // a tapped notification: the shell opens its screen
        if (net.ssync.app.player.NotificationCenter.takeIntent(intent)) return
        // a music link shared to the app (spotify, apple music, the pixel's now playing...)
        val took = net.ssync.app.player.SharedLinkInbox.take(intent)
        if (took != net.ssync.app.player.SharedLinkInbox.Took.NOT_A_SHARE) {
            // used up: a later launch or a rotation doesn't show it again
            intent?.action = Intent.ACTION_MAIN
            if (took == net.ssync.app.player.SharedLinkInbox.Took.NO_MUSIC_LINK) {
                android.widget.Toast.makeText(this, "No music link in that", android.widget.Toast.LENGTH_SHORT).show()
            }
            return
        }
        val raw = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString ?: return
        if (PairingLink.isPairingLink(raw)) incomingLink = raw
    }

    private fun pipParams(auto: Boolean): android.app.PictureInPictureParams =
        android.app.PictureInPictureParams.Builder()
            .setAspectRatio(android.util.Rational(16, 9))
            .apply { if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(auto) }
            .build()

    /** android 12+: the system shrinks the video itself on home or a swipe
     * (gesture navigation never reliably called onUserLeaveHint), so the
     * window is told ahead whenever a phone video is playing full screen */
    private fun watchPip() {
        if (Build.VERSION.SDK_INT < 31) return
        if (!packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        lifecycleScope.launch {
            androidx.compose.runtime.snapshotFlow { net.ssync.app.player.PipState.canEnter }.collect { can ->
                android.util.Log.i("SoulSyncPip", "auto enter $can")
                runCatching { setPictureInPictureParams(pipParams(can)) }
            }
        }
    }

    /** older android: home with a phone video playing keeps it in a window */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= 31) return
        if (!net.ssync.app.player.PipState.canEnter) return
        if (!packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        runCatching { enterPictureInPictureMode(pipParams(false)) }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        net.ssync.app.player.PipState.inPip = isInPictureInPictureMode
    }

    override fun onResume() {
        super.onResume()
        net.ssync.app.player.HearArrival.unlock(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeLink(intent)
    }

    @OptIn(
        androidx.compose.material3.ExperimentalMaterial3Api::class,
        androidx.compose.foundation.ExperimentalFoundationApi::class,
    )
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // the server key learned from its pinned certificate survives a renewal (KeyPinStore)
        net.ssync.network.KeyPinStore.file = java.io.File(applicationContext.filesDir, "key_pins.txt")
        if (!net.ssync.app.player.HomeWarmCache.hasLoadedOnce) net.ssync.player.HomeDiskSnapshot.readAhead(applicationContext.cacheDir)
        // a recreated activity already handled the link it started with
        if (savedInstanceState == null) takeLink(intent)
        watchPip()
        setContent {
            val isTv = remember { isAndroidTv() }
            // a TV draws artwork large: ask for sizes to match (PlayerArtwork.largeScreen)
            remember(isTv) { net.ssync.player.PlayerArtwork.largeScreen = isTv; isTv }
            val baseDensity = LocalDensity.current
            val effectiveDensity = remember(baseDensity, isTv) {
                if (isTv) {
                    // Keep exact 1:1 native TV pixel density (2.0f on Shield TV 1080p->4K) so
                    // text, borders, and logos NEVER suffer blurry fractional subpixel resampling;
                    // gently scale typography (0.90f) for crisp 10-foot cinema proportions.
                    Density(
                        density = baseDensity.density,
                        fontScale = baseDensity.fontScale * 0.90f,
                    )
                } else {
                    baseDensity
                }
            }
            SoulSyncTheme {
                val baseRipple = androidx.compose.material3.LocalRippleConfiguration.current
                val tvRipple = remember {
                    androidx.compose.material3.RippleConfiguration(
                        color = androidx.compose.ui.graphics.Color.White,
                        rippleAlpha = androidx.compose.material.ripple.RippleAlpha(
                            draggedAlpha = 0.20f,
                            focusedAlpha = 0.14f,
                            hoveredAlpha = 0.14f,
                            pressedAlpha = 0.28f,
                        ),
                    )
                }
                CompositionLocalProvider(
                    LocalIsTv provides isTv,
                    LocalDensity provides effectiveDensity,
                    androidx.compose.material3.LocalRippleConfiguration provides if (isTv) tvRipple else baseRipple,
                    androidx.compose.material3.LocalMinimumInteractiveComponentSize provides if (isTv) androidx.compose.ui.unit.Dp.Unspecified else androidx.compose.ui.unit.Dp(48f),
                ) {
                    SoulSyncRoot(incomingLink = incomingLink, onLinkTaken = { incomingLink = null })
                }
            }
        }
    }
}

@Composable
private fun SoulSyncRoot(incomingLink: String?, onLinkTaken: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vault = remember(context) { KeystoreServerVault(context.applicationContext) }

    var loaded by remember { mutableStateOf(false) }
    var pairedRecord by remember { mutableStateOf<PairedServerRecord?>(null) }
    var revokedNotice by remember { mutableStateOf<String?>(null) }
    // a scanned link: for the pairing screen, or asked about when already paired
    var linkToPair by remember { mutableStateOf<Result<PairingLink>?>(null) }
    var linkPrompt by remember { mutableStateOf<LinkPrompt?>(null) }
    var linkProblem by remember { mutableStateOf<String?>(null) }
    // pairing again (same server or a switch): the old pairing stays until it's done
    var repairing by remember { mutableStateOf(false) }

    LaunchedEffect(vault) {
        val kept = vault.load()
        pairedRecord = if (kept == null || !DemoPlace.isDemo(kept)) kept else {
            // it has one profile: nothing to ask
            net.ssync.app.player.ProfileGate.pickedThisLaunch = true
            withContext(Dispatchers.IO) { DemoPlace.back(context, kept) }.also { if (it != kept) vault.save(it) }
        }
        loaded = true
    }
    // whatever comes after the demo: its server stops, and its songs leave the queue
    suspend fun leaveDemo(was: PairedServerRecord?) {
        if (!DemoPlace.isDemo(was)) return
        net.ssync.player.MusicQueue.forget(context)
        withContext(Dispatchers.IO) {
            net.ssync.app.player.OfflineDownloads.forgetSince(context, DemoPlace.since(context))
            DemoPlace.leave(context)
        }
    }
    // a link shared before this device is paired has nowhere to go: drop it,
    // rather than pop it up once pairing is done
    val sharedLink by net.ssync.app.player.SharedLinkInbox.pending.collectAsState()
    LaunchedEffect(loaded, pairedRecord, sharedLink) {
        if (loaded && pairedRecord == null && sharedLink != null) net.ssync.app.player.SharedLinkInbox.clear()
    }
    // and nobody listens before that: the buttons outside the app go too
    LaunchedEffect(loaded, pairedRecord == null) {
        if (!loaded || pairedRecord != null || context.isAndroidTv()) return@LaunchedEffect
        net.ssync.app.player.HearArrival.drop()
        net.ssync.app.player.HearSurfaces.update(context, false)
    }

    LaunchedEffect(incomingLink, loaded) {
        val raw = incomingLink ?: return@LaunchedEffect
        if (!loaded) return@LaunchedEffect
        onLinkTaken()
        val parsed = PairingLink.parse(raw)
        val record = pairedRecord
        val demo = DemoPlace.isDemo(record)
        if (record == null || repairing || demo) {
            linkToPair = parsed
            // the demo is nothing to ask about before it's replaced
            if (demo) repairing = true
            return@LaunchedEffect
        }
        parsed.fold(
            onSuccess = { linkPrompt = LinkPrompt(it, PairingLinkDecision.decide(it, record.fingerprint)) },
            onFailure = { linkProblem = it.message ?: PairingLink.BAD_LINK },
        )
    }

    var controller by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(context, pairedRecord) {
        if (pairedRecord == null) {
            controller = null
            onDispose { }
        } else {
            val token = SessionToken(context, ComponentName(context, SoulSyncPlaybackService::class.java))
            val future: ListenableFuture<MediaController> = MediaController.Builder(context, token).buildAsync()
            future.addListener(
                {
                    runCatching { controller = future.get() }
                },
                ContextCompat.getMainExecutor(context),
            )
            onDispose {
                MediaController.releaseFuture(future)
                controller = null
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().tvBack()) {
        if (loaded) {
            val activeRecord = pairedRecord
            if (activeRecord == null || repairing) {
                val pairingViewModel = remember(vault, revokedNotice, repairing) {
                    PairingViewModel(
                        vault = vault,
                        rendezvousClient = RendezvousClient(baseUrl = BuildConfig.CONNECT_BASE_URL),
                        // sign in with a code (DESIGN-CONNECT 11), offered when the service has it
                        deviceCodes = DeviceCodeClient(baseUrl = BuildConfig.CONNECT_BASE_URL),
                        appVersion = BuildConfig.VERSION_NAME,
                        deviceName = pairingDeviceName(context),
                        codeFirst = context.isAndroidTv(),
                    )
                }
                LaunchedEffect(pairingViewModel, linkToPair) {
                    val pending = linkToPair ?: return@LaunchedEffect
                    linkToPair = null
                    pending.fold(
                        onSuccess = { pairingViewModel.startFromLink(it) },
                        onFailure = { pairingViewModel.showLinkProblem(it.message ?: PairingLink.BAD_LINK) },
                    )
                }
                if (activeRecord != null) {
                    // back keeps the current pairing
                    BackHandler { repairing = false }
                }
                PairingScreen(
                    viewModel = pairingViewModel,
                    noticeBanner = if (activeRecord != null) {
                        "Still connected to ${serverLabel(activeRecord)}. Go back to keep it."
                    } else {
                        revokedNotice
                    },
                    onPaired = { saved ->
                        // the profile was just picked while pairing: who's
                        // watching asking again straight after read as a second sign-in
                        net.ssync.app.player.ProfileGate.pickedThisLaunch = true
                        revokedNotice = null
                        repairing = false
                        val before = pairedRecord
                        pairedRecord = saved
                        scope.launch { leaveDemo(before) }
                    },
                    onTryDemo = if (activeRecord != null) null else {
                        {
                            scope.launch {
                                val demo = withContext(Dispatchers.IO) { runCatching { DemoPlace.enter(context) }.getOrNull() } ?: return@launch
                                vault.save(demo)
                                net.ssync.app.player.ProfileGate.pickedThisLaunch = true
                                revokedNotice = null
                                pairedRecord = demo
                            }
                        }
                    },
                )
            } else {
                net.ssync.app.player.speakers.SpeakerHost {
                    PlayerShell(
                        record = activeRecord,
                        mediaController = controller,
                        onDeviceRevoked = {
                            scope.launch {
                                vault.clear()
                                net.ssync.player.MusicQueue.forget(context)
                                revokedNotice = "This device was revoked in SoulSync. Pair again to continue listening."
                                pairedRecord = null
                            }
                        },
                        onUnpair = {
                            scope.launch {
                                vault.clear()
                                net.ssync.player.MusicQueue.forget(context)
                                revokedNotice = null
                                pairedRecord = null
                                leaveDemo(activeRecord)
                            }
                        },
                    )
                }
            }
        }
        SoulSyncBootOverlay(ready = loaded, hold = net.ssync.app.player.BootHold.on)

        val prompt = linkPrompt
        val record = pairedRecord
        if (prompt != null && record != null && !repairing) {
            PairingLinkPromptDialog(
                prompt = prompt,
                currentServer = serverLabel(record),
                onKeep = { linkPrompt = null },
                onPair = {
                    linkPrompt = null
                    linkToPair = Result.success(prompt.link)
                    repairing = true
                },
            )
        }
        linkProblem?.let { message ->
            PairingLinkProblemDialog(message = message, onDismiss = { linkProblem = null })
        }
    }
}

private fun serverLabel(record: PairedServerRecord): String =
    record.serverName?.takeIf { it.isNotBlank() } ?: "your SoulSync server"
