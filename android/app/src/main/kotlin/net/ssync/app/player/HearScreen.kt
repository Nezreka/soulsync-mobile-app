package net.ssync.app.player

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.withResumed
import kotlinx.coroutines.delay
import net.ssync.player.HearResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.together.ListeningRooms

/**
 * hear (design §5-§8): tap, the phone listens for up to 12 seconds, the
 * capture streams in ~2.5 s wav segments to the user's own server, and the
 * answer fills the page: play it or open it if it's in the library, wish for
 * it if it isn't.
 *
 * the microphone rules are the design's, and they are not negotiable:
 * capture starts only on a tap (here, or on one of our own buttons outside),
 * the listening state shows itself the whole time, and HearRecorder has no
 * background or remote way in.
 */

internal object HearPlace {
    /** the demo has no server that could listen */
    var demo by mutableStateOf(false)

    /** a song found over the lock screen, on its way to the Hear page */
    var found by mutableStateOf<HearResult?>(null)

    /** hearts given over the lock screen so far: the open app reads its liked songs again */
    var heartsMoved by mutableIntStateOf(0)

    /** whether it was said, once, what happens to the sound */
    fun explained(context: Context): Boolean =
        context.getSharedPreferences(HEAR_PREFS, Context.MODE_PRIVATE).getBoolean(KEY_HONESTY_SHOWN, false)
}

/** whether hear has a way in: a microphone, music on, and your own server */
@Composable
internal fun rememberHears(visiting: Boolean = LocalVisiting.current): Boolean {
    val context = LocalContext.current
    val mic = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE) }
    return mic && musicIsOn() && !HearPlace.demo && !visiting
}

private const val HEAR_PREFS = HearSurfaces.PREFS
private const val KEY_HONESTY_SHOWN = "hear_honesty_shown"

@Composable
internal fun HearScreen(
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    onDeviceRevoked: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val asked by rememberUpdatedState(api)
    val listening = remember {
        HearListening(
            scope,
            server = { asked },
            // a listening room goes on for the others
            quiet = { if (coordinator.isPlaying && !ListeningRooms.on) coordinator.togglePlayPause() },
            onDeviceRevoked = onDeviceRevoked,
        )
    }
    val guest = LocalIsGuest.current
    // the songs found so far. a guest leaves nothing behind
    val heard by produceState<HearHeard?>(null, guest) { value = if (guest) null else HearHeard.mine(context) }

    fun honestyShown(): Boolean = HearPlace.explained(context)

    fun micGranted(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun startCapture() {
        if (listening.active) return
        HearTouch.begins(view)
        listening.start()
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            startCapture()
        } else {
            // refused twice, android doesn't ask again: only its settings help
            listening.ui = HearUi.Failed("Hear can't listen without the microphone. Allow it for SoulSync and try again.", settings = true)
        }
    }

    fun onListenTap() {
        if (!honestyShown()) {
            // the first identification ever: say plainly what happens to
            // the audio and the hashes before any capture starts (design
            // §7). the session protocol carries no flag for this in v1;
            // the statement is the app's, shown once, never again.
            listening.ui = HearUi.FirstAsk
            return
        }
        if (!micGranted()) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        startCapture()
    }

    // found over the lock screen, and opened from there
    LaunchedEffect(HearPlace.found) {
        val song = HearPlace.found ?: return@LaunchedEffect
        HearPlace.found = null
        listening.end()
        listening.ui = HearUi.Found(song)
    }

    // another app, a locked phone: the microphone is off at once
    val onScreen = rememberOnScreen()
    LaunchedEffect(onScreen.value) {
        if (!onScreen.value) listening.micOff()
    }

    // the app leaves the foreground (home, lock, a call): the microphone
    // stops that moment and the session is cancelled, never carried into
    // the background (design §7). leaving the page does the same through
    // the dispose below
    fun settleBackgrounded() {
        if (!listening.settle()) return
        listening.ui = if (HearArrival.interrupted()) HearUi.Idle
        else HearUi.Failed("Listening stopped because the app went to the background. Hear never listens back there.")
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    // identify was tapped outside the app: the same as the button here, once
    // the phone is unlocked and this page is in front. for good: while the
    // panel with the tile still closes over it android pauses it once more,
    // and a pause ends the listening
    val arrival by HearArrival.state.collectAsState()
    val inFront = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(arrival, inFront) {
        if (arrival != HearArrival.State.READY || !inFront) return@LaunchedEffect
        delay(300)
        lifecycleOwner.lifecycle.withResumed { if (HearArrival.consume()) onListenTap() }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                settleBackgrounded()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            listening.end()
        }
    }

    LaunchedEffect(listening.ui, heard) {
        val song = (listening.ui as? HearUi.Found)?.result ?: return@LaunchedEffect
        // one from the list is there already, and keeps its time
        if (song.micAt > 0L) heard?.add(song)
    }
    HearFeel(listening.ui)
    BackHandler(enabled = listening.ui is HearUi.Found || listening.ui == HearUi.FirstAsk) { listening.ui = HearUi.Idle }

    // the song, the first question, or the button: they fade into each other,
    // and the button stays the same one from the tap to the answer
    AnimatedContent(
        targetState = listening.ui,
        contentKey = { if (it is HearUi.Found) it.result.recording else it == HearUi.FirstAsk },
        transitionSpec = { fadeIn(tween(420)) togetherWith fadeOut(tween(260)) },
        label = "hear",
        modifier = Modifier.fillMaxSize(),
    ) { ui ->
        when (ui) {
            is HearUi.Found -> HearFoundPage(
                ui.result, api, coordinator, heard, onNavigate, onDeviceRevoked,
                onBack = { listening.ui = HearUi.Idle }, onAgain = ::onListenTap,
            )
            HearUi.FirstAsk -> HearFirstAsk(
                onYes = {
                    context.getSharedPreferences(HEAR_PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_HONESTY_SHOWN, true).apply()
                    if (micGranted()) startCapture() else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                onNo = { listening.ui = HearUi.Idle },
            )
            else -> HearStage(
                ui, listening, heard, api, onTap = { if (ui is HearUi.Listening) listening.stop() else onListenTap() },
                onSearch = { onNavigate(PlayerDestination.Search) }, onSong = { listening.ui = HearUi.Found(it) },
            )
        }
    }
}

/** a hand feels it too: the phone is held up to the music, not looked at */
@Composable
internal fun HearFeel(ui: HearUi) {
    val view = LocalView.current
    LaunchedEffect(ui) {
        when (ui) {
            is HearUi.Found -> if (ui.result.micAt > 0L) HearTouch.found(view)
            is HearUi.NoMatch, HearUi.CouldntHear -> HearTouch.nothing(view)
            else -> Unit
        }
    }
}

@Composable
internal fun HearPills(actions: List<Pair<String, () -> Unit>>) = LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    items(actions.size) { i ->
        val (label, run) = actions[i]
        LyricsPill(label = label, on = i == 0, onClick = run)
    }
}
