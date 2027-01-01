package net.ssync.app.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Diversity3
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.zIndex
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.session.MediaController
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.app.R
import net.ssync.network.CandidateAddressRacer
import net.ssync.network.CertPinningOkHttp
import net.ssync.app.player.social.CatalogPlaylistScreen
import net.ssync.app.player.social.FollowedPlaylistScreen
import net.ssync.app.player.social.ProfileScreen
import net.ssync.app.player.social.SOCIAL_PLACE
import net.ssync.app.player.social.SocialPeople
import net.ssync.app.player.social.SocialScreen
import net.ssync.app.player.social.showsSocial
import net.ssync.app.player.speakers.LocalSpeaker
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.DeviceProfileInfo
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.storage.KeystoreServerVault
import net.ssync.storage.PairedServerRecord

/** a phone on its side is about 360 high, the lowest tablet 600 */
internal const val LOW_SCREEN_DP = 480

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerShell(
    record: PairedServerRecord,
    mediaController: MediaController?,
    onDeviceRevoked: () -> Unit,
    onUnpair: () -> Unit,
    onSettingsChanged: (net.ssync.player.PlayerSettings) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentRecord by remember(record) { mutableStateOf(record) }
    var profileEpoch by remember { mutableIntStateOf(0) }
    // plex's "Who's watching?" once a launch, unless this install signs in on
    // its own (Settings, "Sign in automatically") as the last profile
    val launch = remember(record) { ProfileGate.launch(context, record) }
    var showWhoIsWatching by remember(record) { mutableStateOf(launch != ProfileGate.Launch.STRAIGHT_IN) }

    val pinnedClient = remember(currentRecord.certFingerprintSha256, currentRecord.deviceToken) {
        CertPinningOkHttp.createPinnedClient(
            expectedCertFingerprintSha256 = currentRecord.certFingerprintSha256,
            deviceTokenProvider = { currentRecord.deviceToken },
            onUnauthorized = onDeviceRevoked,
        )
    }
    var activeBaseUrl by remember(currentRecord.lastWorkingBaseUrl) {
        mutableStateOf(currentRecord.lastWorkingBaseUrl)
    }
    // your own server's client: the account, settings, downloads, notifications
    val homeApi = remember(activeBaseUrl, pinnedClient, profileEpoch) {
        PlayerApiClient(
            baseUrl = activeBaseUrl,
            pinnedAuthenticatedClient = pinnedClient,
        )
    }
    // what the pages ask: the same, or a friend's place while visiting one
    val friendPlace = Visiting.place
    val api = remember(homeApi, friendPlace?.id) {
        if (friendPlace == null) homeApi else {
            PlayerApiClient(net.ssync.network.VisitPaths.base(activeBaseUrl, friendPlace.id), pinnedClient)
        }
    }

    var networkEpoch by remember { mutableIntStateOf(0) }

    // Listen for Wi-Fi <-> 5G/LTE network transitions so we automatically re-race LAN/WAN candidates
    DisposableEffect(context) {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkEpoch += 1
            }

            override fun onLost(network: Network) {
                networkEpoch += 1
            }
        }
        runCatching { cm?.registerDefaultNetworkCallback(callback) }
        onDispose {
            runCatching { cm?.unregisterNetworkCallback(callback) }
        }
    }

    // downloads: the store, the server's client for them, and the admin role
    var isAdminUser by remember { mutableStateOf(false) }
    LaunchedEffect(homeApi, context) {
        OfflineDownloads.init(context)
        OfflineSync.attach(context, homeApi)
        WatchedMarksWiring.attach()
        val dlMeta = (homeApi.fetchMyDownloads(includeRemoved = false) as? MusicApiResult.Success)?.data
        if (dlMeta != null) isAdminUser = dlMeta.isAdmin
    }
    // the reconcile loop (phones only: a tv keeps no downloads). it also
    // notices when the server can't be reached, and the app goes offline
    if (!LocalIsTv.current) {
        // only while the app is on screen: in the background it would poll for nothing
        val dlLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(dlLifecycle) {
            dlLifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                OfflineSync.runWhileOpen(context)
            }
        }
        LaunchedEffect(networkEpoch) { if (networkEpoch > 0) OfflineSync.onNetworkChanged(context) }
    }
    val serverOnline by OfflineSync.online.collectAsState()
    // the offline check found the server at another of its addresses (left home: lan to wan)
    val preferredBase by OfflineSync.preferredBaseUrl.collectAsState()
    LaunchedEffect(preferredBase) {
        val best = preferredBase ?: return@LaunchedEffect
        OfflineSync.preferredTaken()
        if (best != activeBaseUrl) {
            activeBaseUrl = best
            currentRecord = currentRecord.copy(lastWorkingBaseUrl = best)
        }
    }

    // Refresh live LAN + WAN candidate addresses from /api/devices/me (picks up UPnP port changes,
    // tailscale and a proved tunnel address without re-pairing)
    LaunchedEffect(homeApi, currentRecord.lookupId) {
        net.ssync.player.provePublic(currentRecord)
        val fresh = refreshCandidates(homeApi, currentRecord)
        if (fresh != null) {
            if (fresh != currentRecord.candidateAddresses) {
                val updated = currentRecord.copy(candidateAddresses = fresh)
                currentRecord = updated
                KeystoreServerVault(context.applicationContext).save(updated)
            }
        }
    }

    // Seamless Wi-Fi <-> 5G LAN/WAN failover: race cached candidate addresses on start & network change
    LaunchedEffect(currentRecord.lookupId, pinnedClient, networkEpoch) {
        net.ssync.player.provePublic(currentRecord)
        if (currentRecord.candidateAddresses.size > 1) {
            val best = CandidateAddressRacer(pinnedClient).selectBestBaseUrl(currentRecord.candidateAddresses)
            if (best != null && best != activeBaseUrl) {
                activeBaseUrl = best
                val updated = currentRecord.copy(lastWorkingBaseUrl = best)
                currentRecord = updated
                KeystoreServerVault(context.applicationContext).save(updated)
            }
        }
    }
    val imageLoader = remember(context, activeBaseUrl, pinnedClient) {
        createPinnedImageLoader(context.applicationContext, activeBaseUrl, pinnedClient)
    }
    var showCastSheet by remember { mutableStateOf(false) }
    // "play on": the TV this phone is driving (RemotePlay)
    var remoteTarget by remember { mutableStateOf<net.ssync.player.RemoteTarget?>(null) }
    val castController = rememberCastController()
    val latestMediaController by rememberUpdatedState(mediaController)
    val latestBaseUrl by rememberUpdatedState(activeBaseUrl)
    val latestApi by rememberUpdatedState(api)
    // one coordinator for the session: a network switch or a new api client
    // used to rebuild it, and the open video and mini bar vanished mid-play
    val coordinator = remember(castController) {
        PlaybackCoordinator(
            api = api,
            scope = scope,
            controllerProvider = { latestMediaController },
            castHandler = { item, upcoming ->
                // what a cast device can't reach plays here
                if (castController.isConnected && MusicCast.reaches(item)) {
                    val ok = castController.castItem(latestApi, latestBaseUrl, item, item.resumePositionMs, upcoming.filter(MusicCast::reaches))
                    if (ok && !castController.isCastingMedia) showCastSheet = true
                    ok
                } else {
                    false
                }
            },
        )
    }

    // a video playing keeps the screen on: the phone dimmed and slept mid-film.
    // paused, closed, finished or only music: the system's own sleep again
    val keepAwakeView = androidx.compose.ui.platform.LocalView.current
    val watching = coordinator.isPlaying && coordinator.showVideoOverlay
    DisposableEffect(keepAwakeView, watching) {
        keepAwakeView.keepScreenOn = watching
        onDispose { keepAwakeView.keepScreenOn = false }
    }
    SideEffect {
        HearPlace.demo = net.ssync.player.demo.DemoPlace.isDemo(record)
        SearchHistory.demo = HearPlace.demo
        coordinator.api = api
        coordinator.homeApi = homeApi
        MissingPlays.casting = castController.isConnected
        coordinator.castConnected = castController.isConnected
        coordinator.castMusicOn = castController.connectedDeviceName.takeIf { castController.isCastingMedia && castController.castsAudio }
    }
    QueueNotices(coordinator)
    net.ssync.app.player.together.ListenTogetherHost(coordinator, homeApi, castController.isConnected)

    // Keep Chromecast Live Guide & queued playback advancing continuously even when the Cast sheet is closed
    LaunchedEffect(castController, coordinator) {
        castController.onMediaFinished = { coordinator.playNextVideo() }
        castController.onQueueItemChanged = { title, key -> coordinator.syncCastAdvancedTo(title, key) }
        castController.onMusicLeft = { at -> coordinator.musicBackFromCast(at) }
    }
    LaunchedEffect(castController.isConnected) {
        while (castController.isConnected) {
            castController.refreshRemoteState()
            delay(1_500L)
        }
    }

    val isTv = LocalIsTv.current
    var backStack by remember { mutableStateOf<List<PlayerDestination>>(listOf(PlayerDestination.Home)) }
    // Back finds a page as it was left (PageMemory)
    val pagePlaces = if (isTv) null else androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val pageMemory = remember { PageMemory(pagePlaces) }
    LaunchedEffect(backStack) { pageMemory.keepOnly(backStack) }
    val current = backStack.last()
    var showProfileSheet by remember { mutableStateOf(false) }
    var openHomeEditor by remember { mutableStateOf(false) }
    // On TV start with a sleek collapsed icon rail (auto-expands on D-pad focus) and allow hiding it completely
    // so does a phone held sideways: opened, it took a third of a screen that's low already
    val lowScreen = LocalConfiguration.current.screenHeightDp < LOW_SCREEN_DP
    var sidebarCollapsed by remember(isTv, lowScreen) { mutableStateOf(isTv || lowScreen) }
    var tvSidebarHidden by remember(isTv) { mutableStateOf(false) }
    var sidebarHasFocus by remember { mutableStateOf(false) }
    // the drawer's focus as last reported, read a frame later (a loss and a
    // regain can come together when focus moves inside it)
    val sidebarFocusNow = remember { booleanArrayOf(false) }
    var tvSidebarForcedOpen by remember { mutableStateOf(false) }
    var sidebarParked by remember { mutableStateOf(false) }
    val pillKeys = remember { TvPillKeys() }
    // when Left was last pressed in the page: the sidebar opens for a Left
    // (or Back / the menu button, tvSidebarForcedOpen), never for focus that
    // only landed on its pill, as the launch's first focus does
    var lastLeftKeyAt by remember { mutableStateOf(0L) }
    var suppressSidebarAutoFocusUntilMs by remember { mutableStateOf(0L) }
    val sidebarFocusRequester = remember { FocusRequester() }
    // the collapsed pill's own: sidebarFocusRequester is on a drawer item too
    val sidebarPillFocus = remember { FocusRequester() }
    val contentFocusRequester = remember { FocusRequester() }
    // the page has the focus already: it put it on the card it wants
    val contentFocusNow = remember { booleanArrayOf(false) }
    val pageLanding = remember {
        TvPageLanding(scope, contentFocusRequester) { contentFocusNow[0] || sidebarHasFocus || tvSidebarForcedOpen }
    }
    var headerScrolled by remember { mutableStateOf(false) }
    var homeHasHero by remember { mutableStateOf(false) }
    var watchingOthersCount by remember { mutableIntStateOf(0) }
    var activeAvatarUrl by remember { mutableStateOf<String?>(null) }
    var isGuest by remember { mutableStateOf(false) }
    var contextMenuItem by remember { mutableStateOf<MediaContextItem?>(null) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    LaunchedEffect(tvSidebarForcedOpen) {
        if (tvSidebarForcedOpen) {
            delay(40L)
            runCatching { sidebarFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(homeApi, currentRecord.profileId, profileEpoch) {
        val api = homeApi
        val fallback = api.artwork.profileAvatar(currentRecord.profileId)
        val activeProf = (api.fetchActiveDeviceProfile() as? MusicApiResult.Success)?.data
        isGuest = activeProf?.guest == true
        if (activeProf != null) net.ssync.player.MusicQueue.guest = activeProf.guest
        val fetched = activeProf?.avatarUrl
            ?: (api.fetchDeviceProfiles() as? MusicApiResult.Success)?.data
                ?.firstOrNull { it.id.toString() == currentRecord.profileId }
                ?.avatarUrl
        activeAvatarUrl = api.artwork.resolve(fetched) ?: fallback
    }

    LaunchedEffect(current) {
        headerScrolled = false
    }

    // the sidebar's sky (weather and holidays), kept fresh while the player is open
    SidebarSkyUpdater(homeApi, currentRecord.profileId)

    // go to a friend's place, or back home (null). what plays belongs to the
    // place being left, so it stops, and nothing kept for it stays on screen
    fun visit(to: net.ssync.player.FriendPlace?, open: PlayerDestination? = null) {
        if (to?.id != Visiting.place?.id) {
            // your own queue waits at home
            net.ssync.player.MusicQueue.setAside()
            coordinator.stopPlayback()
            if (to == null) net.ssync.player.MusicQueue.moved()
            remoteTarget = null
            contextMenuItem = null
            HomeWarmCache.forgetProfile()
            HomeWarmCache.ownPageLibraries.value = emptyList()
            net.ssync.player.WatchedMarks.moveTo(to?.id)
            Visiting.go(to)
            pageMemory.forgetAll()
            profileEpoch += 1
        }
        showProfileSheet = false
        backStack = listOfNotNull(PlayerDestination.Home, open)
    }
    VisitKeeper(homeApi, api.takeIf { friendPlace != null }, onEnd = { visit(null) })
    val copyHome = rememberCopyHome(homeApi, friendPlace)

    fun navigateTo(dest: PlayerDestination, clearToRoot: Boolean = false) {
        // offline: say why the page won't open rather than quietly showing downloads again
        if (!serverOnline && !isTv && dest != PlayerDestination.Settings && dest != PlayerDestination.Downloads) {
            val name = currentRecord.serverName?.ifBlank { null } ?: PlayerNavPrefs.serverName.value
            android.widget.Toast.makeText(context, "That needs $name. You're offline, so only downloads are here.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        // a page a friend's server doesn't have is your own server's
        if (Visiting.place != null && !VisitNav.hasPage(dest)) {
            visit(null, dest)
            return
        }
        // opened anew it starts at its top, also when it's further down the way back
        if (dest != backStack.last()) pageMemory.forget(dest)
        backStack = if (clearToRoot) listOf(dest) else backStack + dest
        // Home from the sidebar is always the top of Home, even from Home
        // scrolled down: it doesn't change the page, so Home is told
        if (clearToRoot && dest == PlayerDestination.Home) HomeTop.request()
    }

    fun popBack() {
        if (backStack.size > 1) {
            backStack = backStack.dropLast(1)
        }
    }

    // a video ended with nothing next and nobody touched it: close it and land
    // on its page (VideoEndReturn). the page goes in first, in the same frame
    // as the close, so a tv's focus lands on it (its FocusOnOpen), never on nothing
    // the close only ends the session (save = false): the overlay's dispose
    // makes the one save with the real end position (the coordinator's
    // positionMs isn't kept up during playback)
    fun endReturn(item: ActivePlayable, endedAtMs: Long) {
        if (PipState.inPip) return
        if (!net.ssync.player.VideoEndReturn.due(endedAtMs, coordinator.lastActivityMs, android.os.SystemClock.elapsedRealtime(), coordinator.videoQueue.size > 1)) return
        scope.launch {
            val ctx = if (item.itemType == "episode") {
                item.itemId.toIntOrNull()?.let { (api.fetchEpisodeContext(it) as? MusicApiResult.Success)?.data }
            } else null
            val now = coordinator.activeItem
            if (now == null || now.itemId != item.itemId || now.streamUrl != item.streamUrl) return@launch
            if (coordinator.lastActivityMs >= endedAtMs || coordinator.isVideoMinimized || PipState.inPip || coordinator.videoQueue.size > 1) return@launch
            val dest = net.ssync.player.VideoEndReturn.page(
                item.itemType, item.itemId, item.parentId, item.isLiveGuide,
                ctx?.showId, ctx?.seasonNumber, ctx?.episodeNumber,
            )?.destination(item.subtitle)
            if (dest != null && (serverOnline || isTv)) {
                if (dest != backStack.last()) pageMemory.forget(dest)
                backStack = endReturnStack(backStack, dest)
            }
            coordinator.closeVideo(item, 0L, 0L, save = false)
        }
    }
    // the wait itself: the overlay's ended frame starts it, a key or touch
    // (lastActivityMs), something next or a new item ends it
    val endWait = coordinator.endWait
    LaunchedEffect(endWait) {
        val wait = endWait ?: return@LaunchedEffect
        delay(net.ssync.player.VideoEndReturn.AFTER_MS)
        val item = coordinator.activeItem ?: return@LaunchedEffect
        if (coordinator.endWaitKey(item) != wait.itemKey) return@LaunchedEffect
        endReturn(item, wait.atMs)
    }

    // notifications: the bell's count while open, the 15 minute job, and taps from the tray
    NotificationsWhileOpen(homeApi, currentRecord, isTv)
    val notifyUnread by NotificationCenter.unread.collectAsState()
    val notifyTap by NotificationCenter.pendingTap.collectAsState()
    // the ways to Hear from outside the app are there while Hear is
    val hearsHere = rememberHears(visiting = false) && !isTv && !net.ssync.player.demo.DemoPlace.isDemo(record)
    val hearsOutside = hearsHere && Visiting.place == null
    if (!isTv) LaunchedEffect(hearsOutside) { HearSurfaces.update(context, hearsOutside) }
    LaunchedEffect(notifyTap, api) {
        if (notifyTap == null) return@LaunchedEffect
        val tap = NotificationCenter.consumeTap() ?: return@LaunchedEffect
        // it's about something on your own server
        if (Visiting.place != null) visit(null)
        if (tap.link == net.ssync.player.NowPlayingWidget.SHUFFLE_LINK) {
            // the widget's play with nothing loaded: shuffle the library, once
            // who's watching is done (music never starts ahead of a pin)
            // on the shell's scope: taking the tap clears it, which restarts
            // this effect, and the wait for who's watching was cancelled with it
            scope.launch {
                androidx.compose.runtime.snapshotFlow { showWhoIsWatching }.first { !it }
                shuffleLibrary(homeApi, coordinator, context)
            }
            return@LaunchedEffect
        }
        if (tap.link == HearArrival.LINK) {
            // a button that's still there from before has no Hear to open.
            // and nobody listens underneath who's watching
            if (!hearsHere) HearArrival.drop()
            val to = if (hearsHere) PlayerDestination.Hear else PlayerDestination.Home
            scope.launch {
                androidx.compose.runtime.snapshotFlow { showWhoIsWatching }.first { !it }
                navigateTo(to)
            }
            return@LaunchedEffect
        }
        if (NotificationRoutes.opensNotificationSettings(tap.link)) NotificationsSettingsJump.request()
        ReviewJump.request(ReviewJump.idIn(tap.link))
        TitleLinks.note(tap.link)
        scope.launch { net.ssync.app.player.together.ListenTogether.follow(tap.link) }
        navigateTo(NotificationRoutes.destinationFor(tap.link) ?: PlayerDestination.Notifications)
        if (tap.ids.isNotEmpty()) {
            NotificationCenter.onRead(context, tap.ids)
            notificationsClient(homeApi).markRead(tap.ids)
        }
    }

    var showExitConfirm by remember { mutableStateOf(false) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val activityContext = androidx.compose.ui.platform.LocalContext.current

    // Guarantee TV sidebar collapses immediately whenever destination changes
    LaunchedEffect(current) {
        if (isTv) {
            tvSidebarForcedOpen = false
            sidebarHasFocus = false
            suppressSidebarAutoFocusUntilMs = System.currentTimeMillis() + 700L
        }
    }

    // a page whose first button has the page's own things to its left (an album's
    // play) sends left here: plain focus search found those and never the sidebar
    SideEffect {
        TvSidebarDoor.open = if (!isTv) null else {
            {
                lastLeftKeyAt = System.currentTimeMillis()
                val onPill = !tvSidebarHidden && runCatching { sidebarPillFocus.requestFocus() }.isSuccess
                if (!onPill) {
                    tvSidebarForcedOpen = true
                    runCatching { sidebarFocusRequester.requestFocus() }
                }
            }
        }
    }

    BackHandler(
        enabled = showExitConfirm ||
            drawerState.isOpen ||
            (coordinator.showVideoOverlay && !isTv) ||
            coordinator.showAudioSheet ||
            (isTv && (sidebarHasFocus || tvSidebarForcedOpen)) ||
            backStack.size > 1 ||
            (isTv && !coordinator.showVideoOverlay) ||
            // offline there is no Home to go to
            (!isTv && serverOnline && current != PlayerDestination.Home),
    ) {
        when {
            showExitConfirm -> showExitConfirm = false
            drawerState.isOpen -> scope.launch { drawerState.close() }
            coordinator.showVideoOverlay && !isTv -> coordinator.minimizeVideo(coordinator.positionMs, coordinator.durationMs)
            coordinator.showAudioSheet -> coordinator.showAudioSheet = false
            isTv && (sidebarHasFocus || tvSidebarForcedOpen) -> {
                // Pressing Back while on the TV sidebar prompts to verify exiting the app
                showExitConfirm = true
            }
            backStack.size > 1 -> popBack()
            // a top-level page (Movies, TV, Music...) backs out to Home first: on a tv
            // only Home's Back opens the sidebar, and the sidebar's asks to leave. on a
            // phone Back from Music closed the app
            current != PlayerDestination.Home -> navigateTo(PlayerDestination.Home, clearToRoot = true)
            isTv -> {
                // Home's Back opens the sidebar the way Left does: focus goes to the
                // collapsed pill and the sidebar opens around it. asking for a drawer
                // item first (not composed while collapsed) dropped the focus into the
                // page, which scrolled up a row, and the sidebar never opened
                lastLeftKeyAt = System.currentTimeMillis()
                val onPill = !tvSidebarHidden && runCatching { sidebarPillFocus.requestFocus() }.isSuccess
                if (!onPill) {
                    tvSidebarForcedOpen = true
                    runCatching { sidebarFocusRequester.requestFocus() }
                }
            }
        }
    }

    // Real-time MediaController listener + ON_RESUME rehydration so song transitions,
    // car Bluetooth AVRCP skips, background album playback, and Activity recreates NEVER desync UI!
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(mediaController, coordinator, lifecycleOwner) {
        val controller = mediaController
        val playerListener = if (controller != null) {
            object : androidx.media3.common.Player.Listener {
                override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                    coordinator.syncAudioProgress()
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    coordinator.syncAudioProgress()
                }
                override fun onPlaybackStateChanged(playbackState: Int) {
                    coordinator.syncAudioProgress()
                }
                override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                    coordinator.rehydrateFromController()
                }
                override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                    coordinator.syncAudioProgress()
                }
                override fun onRepeatModeChanged(repeatMode: Int) {
                    coordinator.syncAudioProgress()
                }
            }.also {
                controller.addListener(it)
                coordinator.rehydrateFromController()
            }
        } else {
            null
        }
        val lifecycleObserver = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                coordinator.rehydrateFromController()
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            if (controller != null && playerListener != null) {
                controller.removeListener(playerListener)
            }
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
        }
    }

    LaunchedEffect(coordinator, mediaController, coordinator.activeItem, coordinator.showAudioSheet) {
        val active = coordinator.activeItem
        if (active != null && !active.isVideo) {
            val tickMs = if (coordinator.showAudioSheet) 250L else 1_000L
            while (true) {
                coordinator.syncAudioProgress()
                delay(tickMs)
            }
        }
    }
    var playerSettings by remember { mutableStateOf(net.ssync.player.PlayerSettings()) }

    LaunchedEffect(playerSettings.accentColor) {
        SoulSyncColors.applyAccent(playerSettings.accentColor)
    }
    LaunchedEffect(playerSettings.canvasTheme) {
        SoulSyncColors.applyCanvas(playerSettings.canvasTheme)
    }
    LaunchedEffect(playerSettings.asksToResume, coordinator) { coordinator.askResume = playerSettings.asksToResume }

    // the guide builds itself in the background once home is up, so the
    // first open paints at once instead of "Tuning channels..." (Dec 10)
    LaunchedEffect(api) {
        if (Visiting.place != null) return@LaunchedEffect // a friend shares no guide
        var waited = 0
        while (!(HomeWarmCache.hasLoadedOnce && HomeWarmCache.baseUrl == api.baseUrl) && waited < 90) {
            delay(1_000L)
            waited++
        }
        // home's own work first: the preload never competes with its first paint
        delay(4_000L)
        // nor with a video that's loading: the guide can't be opened over one,
        // so it can wait
        snapshotFlow { coordinator.activeItem?.isVideo == true }.first { !it }
        if ("/player/guide" !in PlayerNavPrefs.hidden.value) runCatching { GuidePreload.warm(api) }
    }

    LaunchedEffect(homeApi) {
        val api = homeApi
        // another server or profile: not until it says so itself
        PlayerNavPrefs.social.value = false
        SocialPeople.asks.intValue = 0
        net.ssync.app.player.social.Talks.forget()
        (api.fetchPresence() as? MusicApiResult.Success)?.let { p ->
            watchingOthersCount = p.data.sessions.count { !it.you }
        }
        // a busy server can time this out at launch: then the app ran all session on the
        // defaults (green accent, "SoulSync", no sidebar order). try again, backing off
        for (wait in listOf(0L, 3_000L, 8_000L, 20_000L, 45_000L)) {
            if (wait > 0) delay(wait)
            val s = api.fetchSettings()
            if (s is MusicApiResult.Success) {
                playerSettings = s.data
                tellPlaybackService(context, s.data)
                MissingPlays.learn(api, s.data)
                PlayerNavPrefs.order.value = s.data.effectiveSidebarOrder
                PlayerNavPrefs.hidden.value = s.data.effectiveSidebarHidden
                PlayerNavPrefs.social.value = s.data.server.social
                // who asked to be your friend: the sidebar says how many
                if (s.data.server.social) launch {
                    delay(5_000L)
                    SocialPeople.of(api).load()
                }
                if (s.data.server.name.isNotBlank()) PlayerNavPrefs.serverName.value = s.data.server.name
                break
            }
            if (s is MusicApiResult.DeviceRevoked) break
        }
    }

    val hasFullBleedHero = serverOnline && (
        (current is PlayerDestination.Home && homeHasHero) ||
            current is PlayerDestination.MovieDetail ||
            current is PlayerDestination.ShowDetail ||
            current is PlayerDestination.EpisodeDetail ||
            // a channel is a show: its hero runs under the header the same way
            current is PlayerDestination.YouTubeChannel ||
            current is PlayerDestination.SocialProfile
        )

    // a conversation has one bar of its own: with the keyboard up there's no room for two
    val hasItsOwnBar = serverOnline && !isTv && current is PlayerDestination.SocialTalk

    // the device now acts as this profile: what the menu's switch and
    // "Who's watching?" both end in
    val applyProfile: (DeviceProfileInfo) -> Unit = { chosen ->
        scope.launch {
            val updated = currentRecord.copy(
                profileId = chosen.id.toString(),
                profileName = chosen.name,
            )
            val changed = updated.profileId != currentRecord.profileId
            // someone else's visit isn't theirs to walk into
            if (changed) {
                // it's somebody else's name in the room
                coordinator.leaveRoom()
                Visiting.go(null)
                net.ssync.player.WatchedMarks.moveTo(null)
            }
            currentRecord = updated
            PlayerDevicePrefs.setOpenProfile(context, record.lookupId, if (chosen.needs == null) updated.profileId else null)
            activeAvatarUrl = api.artwork.resolve(chosen.avatarUrl)
                ?: api.artwork.profileAvatar(chosen.id.toString())
            KeystoreServerVault(context.applicationContext).save(updated)
            showProfileSheet = false
            if (changed) {
                coordinator.leaveResting()
                net.ssync.player.MusicQueue.moved()
                // the last profile's home and guide stayed on screen
                // (its continue watching, its watchlist) until a restart
                HomeWarmCache.forgetProfile()
                forgetGuideForProfileSwitch()
                SocialHub.forget()
                ShareLinksHub.forget()
                ShareInbox.forget()
                RatingsHub.forget()
                MissingPlays.forget()
                TasteHub.forget()
                net.ssync.app.games.GameHost.forget()
                net.ssync.player.HomeDiskSnapshot.clear(context.applicationContext.cacheDir)
                pageMemory.forgetAll()
                profileEpoch += 1
                navigateTo(PlayerDestination.Home, clearToRoot = true)
            }
        }
    }

    // one liked-songs state for every page's hearts, fresh for each profile
    val sharedLiked = remember(api, currentRecord.profileId, profileEpoch) { LikedTracksState(api) }
    HeartsFollow(sharedLiked)
    CompositionLocalProvider(
        LocalSharedLikedTracks provides sharedLiked,
        LocalSoulSyncImageLoader provides imageLoader,
        LocalPlayerSettings provides playerSettings,
        // at a friend's place nothing is yours to keep, rate or ask for: as a guest there
        LocalIsGuest provides (isGuest || friendPlace != null),
        LocalVisiting provides (friendPlace != null),
        LocalCopyHome provides copyHome,
        LocalMediaContextMenu provides { contextMenuItem = it },
        // a friend's title on your own home opens at their place
        LocalOpenFriendTitle provides { place, dest -> visit(place, dest) },
        // "not in your library" opens the title's page, wherever it was tapped
        LocalOpenUnownedTitle provides { t ->
            navigateTo(PlayerDestination.UnownedTitle(t.kind, t.tmdbId, t.title, t.posterUrl))
        },
        LocalTrailerPlayer provides { key, title ->
            coordinator.playVideo(
                ActivePlayable(
                    itemType = "trailer",
                    itemId = key,
                    title = if (!title.isNullOrBlank()) "$title · Trailer" else "Trailer",
                    subtitle = "Trailer",
                    streamUrl = "${homeApi.baseUrl.trimEnd('/')}/api/player/trailer/$key/stream",
                    isVideo = true,
                ),
            )
        },
    ) {
        // "Who's watching?" stands in for the whole shell until a profile is
        // picked: composed under it, home took the focus and the remote drove
        // the page behind the picker
        if (showWhoIsWatching) {
            WhoIsWatching(
                api = homeApi,
                last = record.profileId.takeIf { launch == ProfileGate.Launch.LAST_PROFILE },
                onPicked = { chosen ->
                    ProfileGate.pickedThisLaunch = true
                    showWhoIsWatching = false
                    applyProfile(chosen)
                },
                onSkip = {
                    ProfileGate.pickedThisLaunch = true
                    showWhoIsWatching = false
                },
            )
            return@CompositionLocalProvider
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(SoulSyncColors.BgPrimary),
        ) {
            val usePermanentSidebar = maxWidth >= 700.dp
            val tvIsSpotlightHome = isTv && (
                current is PlayerDestination.Home ||
                    current is PlayerDestination.Calendar ||
                    current is PlayerDestination.Movies ||
                    current is PlayerDestination.Tv ||
                    current is PlayerDestination.Library ||
                    current is PlayerDestination.MovieDetail ||
                    current is PlayerDestination.ShowDetail ||
                    // the episode page too: the shell's top bar covered the top of its hero
                    current is PlayerDestination.EpisodeDetail ||
                    // and a youtube channel, a show page with years for seasons
                    current is PlayerDestination.YouTubeChannel ||
                    // a title not in the library: its page, drawn like a library one
                    (isTv && current is PlayerDestination.UnownedTitle) ||
                    current is PlayerDestination.CollectionDetail ||
                    current is PlayerDestination.Music ||
                    current is PlayerDestination.ArtistDetail ||
                    current is PlayerDestination.AlbumDetail ||
                    current is PlayerDestination.Playlists ||
                    current is PlayerDestination.YouTube ||
                    current is PlayerDestination.VideoPlaylists ||
                    current is PlayerDestination.Podcasts ||
                    current is PlayerDestination.Audiobooks ||
                    current is PlayerDestination.Games ||
                    current is PlayerDestination.GameDetail ||
                    current is PlayerDestination.GameSystem ||
                    // a book's and a show's page open on their own hero, like a movie's
                    current is PlayerDestination.AudiobookDetail ||
                    current is PlayerDestination.PodcastDetail ||
                    // the remote's back is the back button; the bell is the page itself
                    current is PlayerDestination.Notifications ||
                    current is PlayerDestination.Watchlist ||
                    current is PlayerDestination.WatchingNow ||
                    current is PlayerDestination.YourRatings ||
                    current is PlayerDestination.Social ||
                    current is PlayerDestination.SocialProfile ||
                    current is PlayerDestination.SocialTalk ||
                    current is PlayerDestination.SocialEdit ||
                    current is PlayerDestination.CatalogPlaylist ||
                    current is PlayerDestination.CatalogBy ||
                    current is PlayerDestination.FollowedPlaylist ||
                    current is PlayerDestination.Settings ||
                    current is PlayerDestination.Downloads ||
                    current is PlayerDestination.AdminUsers
                )
            val tvSidebarExpanded = isTv && (sidebarHasFocus || tvSidebarForcedOpen)
            val tvShowSidebarRail = isTv && (!tvSidebarHidden || tvSidebarExpanded)
            val tvContentStartPadding by animateDpAsState(
                targetValue = if (isTv && !tvSidebarHidden && !tvIsSpotlightHome) 68.dp else 0.dp,
                label = "tvContentStartPad",
            )

            val mainScaffold: @Composable () -> Unit = {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(SoulSyncColors.BgPrimary)
                        .navigationBarsPadding(),
                ) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            if (usePermanentSidebar && !isTv) {
                                PlayerSidebar(
                                    current = current,
                                    collapsed = sidebarCollapsed,
                                    watchingCount = watchingOthersCount,
                                    isAdmin = isAdminUser,
                                    showCollapseToggle = true,
                                    collapseLabel = if (sidebarCollapsed) "Expand" else "Collapse",
                                    onNavigate = { navigateTo(it, clearToRoot = true) },
                                    onLeaveVisit = { visit(null) },
                                    onToggleCollapse = { sidebarCollapsed = !sidebarCollapsed },
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .padding(start = tvContentStartPadding)
                                    .onFocusChanged { contentFocusNow[0] = it.hasFocus }
                                    .focusRequester(contentFocusRequester)
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.type == KeyEventType.KeyDown) CardReturn.keys++
                                        if (ev.key == androidx.compose.ui.input.key.Key.DirectionLeft) {
                                            // held or clicked fast, left stops at the row's start; one after a rest may open the sidebar
                                            TvLeftEdge.onLeftKey(ev.type == KeyEventType.KeyDown, ev.nativeKeyEvent.repeatCount, ev.nativeKeyEvent.eventTime)
                                            if (ev.type == KeyEventType.KeyDown) lastLeftKeyAt = System.currentTimeMillis()
                                        } else if (ev.type == KeyEventType.KeyDown) {
                                            TvLeftEdge.onOtherKey()
                                        }
                                        false
                                    }
                                    .then(if (isTv) Modifier.movesStayOnPage(focusManager) else Modifier),
                            ) {
                                val minimizedTitle = coordinator.activeItem
                                    ?.takeIf { it.isVideo && coordinator.isVideoMinimized }
                                    ?.title
                                if (!tvIsSpotlightHome && !hasItsOwnBar) {
                                    // Keep FloatingTopHeader first in focus order (with zIndex(3f) so it floats visually on top)
                                    // so pressing D-pad Down / Next from Search or Profile always enters PlayerContent cleanly.
                                    FloatingTopHeader(
                                        record = currentRecord,
                                        avatarUrl = activeAvatarUrl ?: api.artwork.profileAvatar(currentRecord.profileId),
                                        showBack = backStack.size > 1 || PageInPage.back != null,
                                        showMenuButton = !usePermanentSidebar || (isTv && tvSidebarHidden),
                                        showCastButton = !isTv && friendPlace == null,
                                        minimizedVideoTitle = minimizedTitle,
                                        tvMiniAudioSlot = if (isTv && !castController.isCastingMedia && coordinator.activeItem != null && !coordinator.activeItem!!.isVideo) {
                                            {
                                                coordinator.activeItem?.let { audioItem ->
                                                    TvTopRightMiniPlayer(
                                                        coordinator = coordinator,
                                                        item = audioItem,
                                                    )
                                                }
                                            }
                                        } else {
                                            null
                                        },
                                        transparentOverHero = hasFullBleedHero && !isTv && !headerScrolled,
                                        castConnected = castController.isConnected,
                                        onBack = { PageInPage.back?.invoke() ?: popBack() },
                                        onOpenDrawer = {
                                            if (isTv) {
                                                tvSidebarForcedOpen = true
                                                runCatching { sidebarFocusRequester.requestFocus() }
                                            } else {
                                                scope.launch { drawerState.open() }
                                            }
                                        },
                                        onExpandMinimizedVideo = { coordinator.expandVideo() },
                                        onCastClick = { showCastSheet = true },
                                        // the search page has a bar of its own right under this one
                                        onSearch = if (current is PlayerDestination.Search || current is PlayerDestination.SearchQuery) {
                                            null
                                        } else {
                                            { navigateTo(PlayerDestination.Search) }
                                        },
                                        onHear = if (current is PlayerDestination.Hear || !rememberHears()) {
                                            null
                                        } else {
                                            { navigateTo(PlayerDestination.Hear) }
                                        },
                                        onProfileClick = { showProfileSheet = true },
                                        notifyCount = notifyUnread,
                                        onNotifications = { navigateTo(PlayerDestination.Notifications) },
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .then(
                                            if (tvIsSpotlightHome || hasItsOwnBar || (hasFullBleedHero && !isTv)) Modifier
                                            else Modifier.statusBarsPadding().padding(top = if (isTv) 56.dp else 60.dp),
                                        ),
                                ) {
                                    key(profileEpoch) {
                                        AnimatedContent(
                                            targetState = current,
                                            transitionSpec = {
                                                (fadeIn(tween(220)) + scaleIn(tween(240), initialScale = 0.985f))
                                                    .togetherWith(fadeOut(tween(140)))
                                            },
                                            label = "playerPageTransition",
                                        ) { targetDest ->
                                            pageMemory.Page(targetDest) {
                                            // no connection: only what's on the phone (settings stays reachable)
                                            if (!serverOnline && !isTv && targetDest != PlayerDestination.Settings) {
                                                DownloadsScreen(homeApi, coordinator, offlineMode = true)
                                            } else if (friendPlace != null && Visiting.problem != null && VisitNav.hasPage(targetDest) &&
                                                targetDest != PlayerDestination.Settings && targetDest != PlayerDestination.Notifications &&
                                                targetDest != PlayerDestination.Hear
                                            ) {
                                                VisitProblem(
                                                    name = friendPlace.name,
                                                    message = Visiting.problem.orEmpty(),
                                                    homeName = PlayerNavPrefs.serverName.value,
                                                    onRetry = {
                                                        // the pages load again too, not only the question
                                                        scope.launch {
                                                            askShared(api)
                                                            if (Visiting.problem == null) profileEpoch += 1
                                                        }
                                                    },
                                                    onHome = { visit(null) },
                                                )
                                            } else PlayerContent(
                                                current = targetDest,
                                                record = currentRecord,
                                                api = api,
                                                homeApi = homeApi,
                                                pinnedHttpClient = pinnedClient,
                                                coordinator = coordinator,
                                                openHomeEditor = openHomeEditor,
                                                onConsumeHomeEditor = { openHomeEditor = false },
                                                onCustomizeHome = {
                                                    openHomeEditor = true
                                                    navigateTo(PlayerDestination.Home, clearToRoot = true)
                                                },
                                                onNavigate = { navigateTo(it) },
                                                onReplace = { d -> backStack = backStack.dropLast(1) + d },
                                                onScrolledChanged = { headerScrolled = it },
                                                onHasHeroChanged = { homeHasHero = it },
                                                onDeviceRevoked = onDeviceRevoked,
                                                onUnpair = onUnpair,
                                                isAdmin = isAdminUser,
                                                onSettingsChanged = {
                                                    playerSettings = it
                                                    tellPlaybackService(context, it)
                                                    scope.launch { MissingPlays.learn(homeApi, it) }
                                                    PlayerNavPrefs.order.value = it.sidebarOrder.ifEmpty { PlayerNavPrefs.order.value }
                                                },
                                            )
                                            }
                                        }
                                    }
                                    // the full-screen tv pages have no shell header. home, calendar, the
                                    // movies / tv hubs and the title pages draw the mini player in their
                                    // own top bar; every other one (music, an album, playlists, youtube,
                                    // podcasts, audiobooks, watchlist, settings...) drew none, so music
                                    // started from them played with nothing on screen to show or stop it.
                                    val tvAudio = coordinator.activeItem?.takeIf { !it.isVideo }
                                    val drawsItsOwn = current is PlayerDestination.Home ||
                                        current is PlayerDestination.Calendar ||
                                        current is PlayerDestination.Movies ||
                                        current is PlayerDestination.Tv ||
                                        current is PlayerDestination.Library ||
                                        current is PlayerDestination.MovieDetail ||
                                        current is PlayerDestination.ShowDetail ||
                                        current is PlayerDestination.EpisodeDetail ||
                                        current is PlayerDestination.YouTubeChannel ||
                                        current is PlayerDestination.Games ||
                                        current is PlayerDestination.GameDetail ||
                                        current is PlayerDestination.GameSystem ||
                                        current is PlayerDestination.UnownedTitle
                                    if (isTv && tvIsSpotlightHome && !drawsItsOwn && tvAudio != null &&
                                        !castController.isCastingMedia
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(top = 16.dp, end = 24.dp)
                                                .zIndex(4f),
                                        ) {
                                            TvTopRightMiniPlayer(coordinator = coordinator, item = tvAudio)
                                        }
                                    }
                                }
                            }
                        }

                        // TV overlay auto-expanding rail (glides smoothly over content without layout reflow)
                        if (isTv) {
                            // drawn as one see-through color. faded as a layer, the whole
                            // screen was painted twice a frame while the drawer came in
                            val dim = animateFloatAsState(if (tvSidebarExpanded) 0.52f else 0f, tween(220), label = "drawerDim")
                            Box(Modifier.fillMaxSize().drawBehind { if (dim.value > 0.004f) drawRect(Color.Black, alpha = dim.value) })

                            if (tvShowSidebarRail) Box(
                                // Right leaves the open sidebar for the page. focus search
                                // alone found nothing to the right of it (the page sits under
                                // the sidebar's dimmed overlay), so the only way out was to
                                // pick a place again.
                                modifier = Modifier.onPreviewKeyEvent { ev ->
                                    if (!tvSidebarExpanded && !sidebarParked && TvPillKeys.has(ev.key)) {
                                        if (pillKeys.opens(ev.key, ev.type == KeyEventType.KeyDown)) sidebarHasFocus = true
                                        true
                                    } else if (tvSidebarExpanded &&
                                        ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                                        ev.key == androidx.compose.ui.input.key.Key.DirectionRight
                                    ) {
                                        // park on the pill, close the drawer, then step right
                                        // from the pill: that's the row level with it, the one
                                        // you left (the page didn't move). focusing the page
                                        // itself landed on its first composed card, a row or
                                        // two up, and the page scrolled there
                                        sidebarParked = true
                                        runCatching { sidebarPillFocus.requestFocus() }
                                        tvSidebarForcedOpen = false
                                        sidebarHasFocus = false
                                        scope.launch {
                                            // the drawer gone and the pill back in its place
                                            // before stepping right from it
                                            androidx.compose.runtime.withFrameNanos { }
                                            androidx.compose.runtime.withFrameNanos { }
                                            delay(60L)
                                            // the page's focus restorers walk back down to the
                                            // card you left (the content box, the page's list,
                                            // its row): opening the sidebar no longer moved it
                                            if (!TvReturnFocus.restore()) {
                                                runCatching { contentFocusRequester.requestFocus() }
                                            }
                                            sidebarParked = false
                                        }
                                        true
                                    } else {
                                        false
                                    }
                                },
                            ) {
                                PlayerSidebar(
                                    current = current,
                                    collapsed = !tvSidebarExpanded,
                                    watchingCount = watchingOthersCount,
                                    isAdmin = isAdminUser,
                                    showCollapseToggle = true,
                                    collapseLabel = if (tvSidebarHidden) "Pin Sidebar Rail" else "Hide Sidebar",
                                    isOverlay = tvSidebarExpanded,
                                    profileName = currentRecord.profileName,
                                    avatarUrl = activeAvatarUrl ?: api.artwork.profileAvatar(currentRecord.profileId),
                                    onProfileClick = {
                                        tvSidebarForcedOpen = false
                                        sidebarHasFocus = false
                                        focusManager.clearFocus(force = true)
                                        showProfileSheet = true
                                    },
                                    firstItemFocusRequester = sidebarFocusRequester,
                                    pillFocusRequester = sidebarPillFocus,
                                    // read when the focus lands, not when composed: it's
                                    // set in the same frame the focus is parked
                                    parkOnPill = { sidebarParked },
                                    onFocusStateChanged = { hasFocus ->
                                        val now = System.currentTimeMillis()
                                        sidebarFocusNow[0] = hasFocus
                                        // only focus ARRIVING is checked: moving inside the open
                                        // drawer reports focus again, and a press more than 800 ms
                                        // after the Left that opened it was thrown back to the page
                                        // (up toward the profile "sometimes" worked)
                                        if (hasFocus &&
                                            !sidebarHasFocus &&
                                            !tvSidebarForcedOpen &&
                                            (now < suppressSidebarAutoFocusUntilMs || now - lastLeftKeyAt > 800L)
                                        ) {
                                            // Page transition destroyed the old focused card while the new page
                                            // was still mounting/loading: keep the sidebar collapsed without
                                            // calling focusManager.clearFocus() synchronously (which recurses
                                            // via View.rootViewRequestFocus() on Android TV and crashes).
                                            sidebarHasFocus = false
                                            // the new page may have the focus by then: asking
                                            // again moved it off the card it chose, to the
                                            // page's first button (Games: Surprise me)
                                            pageLanding.start(120L)
                                        } else if (hasFocus) {
                                            sidebarHasFocus = true
                                        } else {
                                            // moving from the list up to the profile row reports
                                            // the drawer losing focus and getting it back in the
                                            // same instant. acting on the loss closed the drawer
                                            // (the row went with it) and the regain then looked
                                            // like stray focus: a loss counts only if it lasts a frame
                                            scope.launch {
                                                androidx.compose.runtime.withFrameNanos { }
                                                if (!sidebarFocusNow[0]) {
                                                    sidebarHasFocus = false
                                                    tvSidebarForcedOpen = false
                                                }
                                            }
                                        }
                                    },
                                    onLeaveVisit = { visit(null) },
                                    onNavigate = { dest ->
                                        tvSidebarForcedOpen = false
                                        sidebarHasFocus = false
                                        focusManager.clearFocus(force = true)
                                        navigateTo(dest, clearToRoot = true)
                                        pageLanding.start(90L)
                                    },
                                    onToggleCollapse = {
                                        tvSidebarHidden = !tvSidebarHidden
                                        tvSidebarForcedOpen = false
                                        sidebarHasFocus = false
                                        focusManager.clearFocus(force = true)
                                        scope.launch {
                                            delay(60L)
                                            runCatching { contentFocusRequester.requestFocus() }
                                        }
                                    },
                                )
                            }
                        }
                    }

                    // Persistent Live Cast Mini-Bar (when casting to TV)
                    if (castController.isCastingMedia) {
                        CastMiniBar(
                            castController = castController,
                            onExpand = { showCastSheet = true },
                        )
                    }

                    net.ssync.app.player.social.MessagesWaiting(homeApi)

                    // a jukebox this phone picks songs for. your own music may play under it
                    if (!isTv) net.ssync.app.player.together.JukeboxBar(homeApi)

                    // Persistent Mini Transport Bar on Phone/Tablet (on TV, docked as a sleek top-right pill next to Profile)
                    val active = coordinator.activeItem
                    if (!isTv && !castController.isCastingMedia && active != null && !active.isVideo) {
                        MiniTransportBarHost(
                            coordinator = coordinator,
                            item = active,
                        )
                    }
                    // the small video floats at the bottom: the page ends above it, or its last
                    // rows could never be seen
                    if (!isTv && active?.isVideo == true && coordinator.isVideoMinimized) {
                        Spacer(Modifier.height(PhoneMiniRoom.of(lowScreen).tall))
                    }
                }
            }

            if (usePermanentSidebar) {
                mainScaffold()
            } else {
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    scrimColor = Color.Black.copy(alpha = 0.68f),
                    drawerContent = {
                        ModalDrawerSheet(
                            drawerContainerColor = SoulSyncColors.BgPrimary,
                            drawerContentColor = SoulSyncColors.TextPrimary,
                            modifier = Modifier.width(272.dp),
                        ) {
                            PlayerSidebar(
                                current = current,
                                collapsed = false,
                                watchingCount = watchingOthersCount,
                                isAdmin = isAdminUser,
                                showCollapseToggle = false,
                                skyVisible = drawerState.currentValue != DrawerValue.Closed || drawerState.targetValue != DrawerValue.Closed,
                                onNavigate = { dest ->
                                    scope.launch { drawerState.close() }
                                    navigateTo(dest, clearToRoot = true)
                                },
                                onLeaveVisit = {
                                    scope.launch { drawerState.close() }
                                    visit(null)
                                },
                                onToggleCollapse = {},
                            )
                        }
                    },
                    content = mainScaffold,
                )
            }

            if (showExitConfirm) {
                TvCinemaExitConfirmDialog(
                    onStay = { showExitConfirm = false },
                    onExit = {
                        showExitConfirm = false
                        (activityContext as? android.app.Activity)?.finish()
                    },
                )
            }

            if (showProfileSheet) {
                ProfileMenuSheet(
                    record = currentRecord,
                    activeAvatarUrl = activeAvatarUrl,
                    api = homeApi,
                    onVisit = { visit(it) },
                    onProfileSwitched = applyProfile,
                    onOpenSettings = {
                        showProfileSheet = false
                        navigateTo(PlayerDestination.Settings)
                    },
                    onCustomizeHome = {
                        showProfileSheet = false
                        openHomeEditor = true
                        navigateTo(PlayerDestination.Home, clearToRoot = true)
                    },
                    onUnpair = {
                        showProfileSheet = false
                        onUnpair()
                    },
                    onDismiss = { showProfileSheet = false },
                )
            }

            // a TV waits for a phone's commands while the app is open
            // (from your own server: its numbers are your titles, wherever the TV is)
            if (isTv) RemoteInbox(homeApi, coordinator)

            remoteTarget?.let { target ->
                RemoteControlSheet(
                    api = homeApi,
                    target = target,
                    phoneItem = coordinator.activeItem,
                    phonePositionMs = coordinator.positionMs,
                    onBringBack = { now ->
                        val isVideo = now.itemType != "track" && now.itemType != "podcast_episode" && now.itemType != "audiobook"
                        val item = ActivePlayable(
                            itemType = now.itemType,
                            itemId = now.itemId,
                            title = now.title,
                            subtitle = now.subtitle.orEmpty(),
                            artworkUrl = homeApi.artwork.resolve(now.artwork) ?: homeApi.artwork.forItem(now.itemType, now.itemId, preferBackdrop = isVideo),
                            streamUrl = homeApi.streamUrl(now.itemType, now.itemId),
                            isVideo = isVideo,
                            resumePositionMs = (now.position * 1000).toLong(),
                            parentId = now.parentId,
                        )
                        if (isVideo) coordinator.playVideo(item) else coordinator.playAudio(item)
                    },
                    onHandedOff = {
                        // it's on the TV now: stop it here
                        if (coordinator.showVideoOverlay || coordinator.isVideoMinimized) {
                            coordinator.hideLocalVideoForCast()
                        } else if (coordinator.isPlaying) {
                            coordinator.togglePlayPause()
                        }
                    },
                    onDismiss = { remoteTarget = null },
                )
            }

            if (showCastSheet) {
                CastDeviceSheet(
                    castController = castController,
                    api = api,
                    baseUrl = activeBaseUrl,
                    activeItem = coordinator.activeItem,
                    currentPositionMs = coordinator.positionMs,
                    upcoming = coordinator.castUpcoming(),
                    nextUp = coordinator.castNext(castController.castingKey),
                    // a song is skipped on the device, not from here
                    onPlayNext = if (coordinator.activeItem?.isVideo == false) null else ({ coordinator.playNextVideo(autoplay = false) }),
                    onCastStarted = {
                        if (coordinator.showVideoOverlay || coordinator.isVideoMinimized) {
                            coordinator.hideLocalVideoForCast()
                        } else if (coordinator.isPlaying) {
                            coordinator.togglePlayPause()
                        }
                    },
                    onDismiss = { showCastSheet = false },
                    onRemoteTarget = if (isTv) null else { t ->
                        showCastSheet = false
                        remoteTarget = t
                    },
                )
            }

            AnimatedVisibility(
                visible = coordinator.showAudioSheet,
                enter = fadeIn(tween(240)) + scaleIn(tween(260), initialScale = 0.97f),
                exit = fadeOut(tween(180)),
                modifier = Modifier.fillMaxSize(),
            ) {
                AudioNowPlayingSheet(
                    coordinator = coordinator,
                    api = coordinator.activeItem?.let { coordinator.apiFor(it) } ?: api,
                    castConnected = castController.isConnected,
                    onTop = transition.targetState == androidx.compose.animation.EnterExitState.Visible &&
                        !coordinator.showVideoOverlay && net.ssync.app.games.GameHost.request == null,
                    onOpenCast = { showCastSheet = true },
                    onOpenPage = {
                        coordinator.showAudioSheet = false
                        navigateTo(it)
                    },
                    onDismiss = { coordinator.showAudioSheet = false },
                )
            }

            val videoItem = coordinator.activeItem
            val showVideo = videoItem != null && videoItem.isVideo && (coordinator.showVideoOverlay || coordinator.isVideoMinimized)
            AnimatedVisibility(
                visible = showVideo,
                enter = fadeIn(tween(260)) + scaleIn(tween(280), initialScale = 0.96f),
                exit = fadeOut(tween(200)),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (videoItem != null && videoItem.isVideo) {
                    key(videoItem.streamUrl, videoItem.itemId) {
                        VideoPlayerOverlay(
                            item = videoItem,
                            api = remember(homeApi, api) { coordinator.apiFor(videoItem) },
                            onSaveProgress = { pos, dur -> coordinator.saveVideoProgress(videoItem, pos, dur) },
                            pinnedHttpClient = pinnedClient,
                            minimized = coordinator.isVideoMinimized,
                            castConnected = castController.isConnected,
                            onOpenCast = { showCastSheet = true },
                            onOpenChannel = { channelId ->
                                coordinator.minimizeVideo(coordinator.positionMs, coordinator.durationMs)
                                navigateTo(PlayerDestination.YouTubeChannel(channelId, videoItem.subtitle.ifBlank { "Channel" }, videoItem.itemId))
                            },
                            onMinimize = { pos, dur -> coordinator.minimizeVideo(pos, dur) },
                            onExpand = { coordinator.expandVideo() },
                            onLeaveParty = { coordinator.detachWatchParty() },
                            nextVideoTitle = coordinator.videoQueue.getOrNull(1)?.title,
                            nextVideo = coordinator.videoQueue.getOrNull(1),
                            onVideoEnded = { coordinator.playNextVideo() },
                            onSkipNext = { coordinator.playNextVideo(autoplay = false) },
                            hasPrevious = coordinator.hasPreviousVideo(videoItem),
                            onPrevious = { coordinator.playPreviousVideo() },
                            onPlayedToEnd = { coordinator.playedToEnd(playerSettings.stillWatchingAfter) },
                            stillWatching = coordinator.stillWatching,
                            onKeepWatching = { coordinator.keepWatching() },
                            onActivity = { coordinator.noteActivity() },
                            onSurfChannel = if (videoItem.isLiveGuide && coordinator.liveChannelSurfer != null) {
                                { delta -> coordinator.surfLiveChannel(delta) }
                            } else {
                                null
                            },
                            onPlayItem = { next -> coordinator.playVideo(next) },
                            onOpenPage = { dest ->
                                coordinator.minimizeVideo(coordinator.positionMs, coordinator.durationMs)
                                navigateTo(dest)
                            },
                            onStartedOver = { from -> coordinator.noteStartedOver(videoItem, from) },
                            onEndWait = { at -> coordinator.noteEndWait(videoItem, at) },
                            // fading out: the page underneath gets the focus back (HudFocus.kt)
                            leaving = transition.targetState != androidx.compose.animation.EnterExitState.Visible,
                            onClose = { pos, dur -> coordinator.closeVideo(videoItem, pos, dur) },
                        )
                    }
                }
            }
            // an ended video's way back to its page, counting down over it
            EndReturnCountdown(coordinator, isTv)
            // a game played, joined as co-op or watched: full screen over everything
            val gameRequest = net.ssync.app.games.GameHost.request
            LaunchedEffect(gameRequest) {
                // the game's sound is the only sound: music or a video stops
                if (gameRequest != null && coordinator.isPlaying) coordinator.togglePlayPause()
            }
            if (gameRequest != null) {
                key(gameRequest) {
                    if (gameRequest is net.ssync.app.games.GameRequest.Watch) {
                        androidx.activity.compose.BackHandler { net.ssync.app.games.GameHost.request = null }
                        net.ssync.app.games.GameWatchOverlay(
                            api = api,
                            session = gameRequest.session,
                            pinnedClient = pinnedClient,
                            onExit = { net.ssync.app.games.GameHost.request = null },
                        )
                    } else {
                        net.ssync.app.games.GamePlayOverlay(
                            api = api,
                            request = gameRequest,
                            onExit = { net.ssync.app.games.GameHost.request = null },
                        )
                    }
                }
            }
            net.ssync.app.games.GameFocusReturn({ contentFocusNow[0] }, contentFocusRequester)
            LaunchedEffect(homeApi) { net.ssync.app.games.GameHost.findOut(homeApi) }
            // the sides the server turned off: at sign-in and on every resume
            ServerSidesWatcher(homeApi)

            // the server's screensaver after a quiet while, never over a video or a game
            val saverItem = coordinator.activeItem
            ScreensaverHost(
                baseUrl = activeBaseUrl,
                pinnedClient = pinnedClient,
                isTv = isTv,
                blocked = gameRequest != null ||
                    (saverItem?.isVideo == true && coordinator.isPlaying &&
                        (coordinator.showVideoOverlay || coordinator.isVideoMinimized)),
                musicPlaying = coordinator.isPlaying && saverItem != null && saverItem.isVideo != true,
                marqueeTitle = saverItem?.takeIf { coordinator.isPlaying }?.title.orEmpty(),
                cityApi = homeApi,
            )

            // Settings > Ask to resume or start over
            ResumeAskHost(coordinator)

            // "rate it?" after something finished: it keeps out while the player is up
            RatePromptHost(api = homeApi, coordinator = coordinator, onNavigate = { navigateTo(it) })

            // an admin stopped this stream, or sent a message, from Server
            // Activity: the answer to the last heartbeat carried it
            val serverOrder by net.ssync.player.ServerOrders.current.collectAsState()
            LaunchedEffect(serverOrder) {
                if (serverOrder?.stop == true) coordinator.stopPlayback()
            }
            serverOrder?.let { order ->
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { net.ssync.player.ServerOrders.dismiss() },
                    confirmButton = {
                        androidx.compose.material3.TextButton(
                            onClick = { net.ssync.player.ServerOrders.dismiss() },
                        ) { Text("OK") }
                    },
                    title = { Text(order.header) },
                    text = { Text(order.text) },
                )
            }

            // auto quality: converting a 4K file asks first (FourKDialog.kt)
            FourKDialogHost(api)

            CopyHomeHost(copyHome)

            // the first profile, message or request asks for a yes to the rules
            net.ssync.app.player.social.RulesHost(homeApi)

            // a music link shared to the app: what it is and what to do with it
            SharedLinkDialog(homeApi, coordinator, onNavigate = { visit(null, it) })
            net.ssync.app.player.together.ListenTogetherSheets(homeApi, castController.isConnected)
            contextMenuItem?.let { item ->
                MediaContextMenuSheet(
                    item = item,
                    api = api,
                    coordinator = coordinator,
                    onNavigate = { navigateTo(it) },
                    onAlbum = (backStack.last() as? PlayerDestination.AlbumDetail)?.albumId,
                    onDismiss = { contextMenuItem = null },
                )
            }
        }
    }
}

@Composable
internal fun ProfileAvatarCircle(
    avatarUrl: String?,
    name: String,
    size: Dp,
    fontSize: TextUnit,
    containerColor: Color = SoulSyncColors.Accent,
    initialColor: Color = Color.Black,
) {
    val context = LocalContext.current
    val imageLoader = LocalSoulSyncImageLoader.current
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "S",
            color = initialColor,
            fontSize = fontSize,
            fontWeight = FontWeight.ExtraBold,
        )
        if (!avatarUrl.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(avatarUrl)
                    .crossfade(150)
                    .build(),
                imageLoader = imageLoader,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
        }
    }
}

@Composable
private fun FloatingTopHeader(
    record: PairedServerRecord,
    avatarUrl: String?,
    showBack: Boolean,
    showMenuButton: Boolean,
    showCastButton: Boolean = true,
    minimizedVideoTitle: String? = null,
    tvMiniAudioSlot: (@Composable () -> Unit)? = null,
    transparentOverHero: Boolean,
    castConnected: Boolean,
    onBack: () -> Unit,
    onOpenDrawer: () -> Unit,
    onExpandMinimizedVideo: () -> Unit = {},
    onCastClick: () -> Unit,
    onSearch: (() -> Unit)?,
    onHear: (() -> Unit)? = null,
    onProfileClick: () -> Unit,
    notifyCount: Int = 0,
    onNotifications: (() -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    val isTv = LocalIsTv.current
    val bgModifier = if (transparentOverHero) {
        Modifier.background(
            Brush.verticalGradient(
                listOf(SoulSyncColors.BgPrimary.copy(alpha = if (isTv) 0.48f else 0.82f), Color.Transparent),
            ),
        )
    } else {
        Modifier.background(SoulSyncColors.BgPrimary.copy(alpha = 0.94f))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(3f)
            .then(bgModifier)
            .onPreviewKeyEvent { ev ->
                if (isTv && ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN) {
                    // Always guarantee D-pad Down from Search / Profile drops smoothly back into main page content
                    if (!focusManager.moveFocus(FocusDirection.Down)) {
                        focusManager.moveFocus(FocusDirection.Next)
                    }
                    true
                } else {
                    false
                }
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(58.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showBack) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(SoulSyncColors.PanelGlass)
                        .dpadFocusable(CircleShape),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Spacer(modifier = Modifier.width(8.dp))
            } else if (showMenuButton) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .tvArtFocus(RoundedCornerShape(999.dp))
                        .clickable(onClick = onOpenDrawer)
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.Menu,
                        contentDescription = "Open menu",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    val logoBitmap = androidx.compose.ui.graphics.ImageBitmap.imageResource(id = R.drawable.soulsync_mark)
                    Image(
                        bitmap = logoBitmap,
                        contentDescription = "SoulSync",
                        filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
            }

            // Sleek Search pill right beside the logo mark. a phone only: the tv's
            // sidebar has Search, and this pill sat a little left of the page, so
            // left from a row landed on it instead of opening the sidebar (Dec 6)
            if (!isTv && onSearch != null) Row(
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(SoulSyncColors.PanelGlass)
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(999.dp))
                    .dpadFocusable(RoundedCornerShape(999.dp))
                    .clickable(onClick = onSearch)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = "Search",
                    tint = SoulSyncColors.TextSoft,
                    modifier = Modifier.size(17.dp),
                )
                // with hear's mic beside it a small phone has no room for the
                // word: the photo at the end was squeezed into an oval
                if (onHear == null || LocalConfiguration.current.screenWidthDp >= 384) Text(
                    text = "Search",
                    color = SoulSyncColors.TextSoft,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            // hear's mic, right beside search: one tap to name a song that's playing
            if (!isTv && onHear != null) {
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = onHear,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(SoulSyncColors.PanelGlass)
                        .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                        .dpadFocusable(CircleShape),
                ) {
                    Icon(
                        Icons.Default.Mic,
                        contentDescription = "Hear: identify a song",
                        tint = SoulSyncColors.TextSoft,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // a phone shows the minimized video in the mini player at the
            // bottom: a pill here too squeezed the profile photo into an
            // oval and pushed the bell off. the tv keeps it
            if (isTv && !minimizedVideoTitle.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(SoulSyncColors.Accent.copy(alpha = 0.24f))
                        .border(1.dp, SoulSyncColors.AccentLight, RoundedCornerShape(999.dp))
                        .dpadFocusable(RoundedCornerShape(999.dp))
                        .clickable(onClick = onExpandMinimizedVideo)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = "Resume video",
                        tint = SoulSyncColors.AccentLight,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Resume: $minimizedVideoTitle",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(140.dp),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
            }

            if (tvMiniAudioSlot != null) {
                tvMiniAudioSlot()
                Spacer(modifier = Modifier.width(10.dp))
            }

            if (onNotifications != null) {
                NotificationBellButton(count = notifyCount, onClick = onNotifications)
                Spacer(modifier = Modifier.width(8.dp))
            }

            if (showCastButton) {
                val castConnected = castConnected || LocalSpeaker.current?.ready == true
                IconButton(
                    onClick = onCastClick,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (castConnected) SoulSyncColors.Accent.copy(alpha = 0.22f) else SoulSyncColors.PanelGlass)
                        .border(
                            1.dp,
                            if (castConnected) SoulSyncColors.Accent else Color.White.copy(alpha = 0.12f),
                            CircleShape,
                        )
                        .dpadFocusable(CircleShape),
                ) {
                    Icon(
                        imageVector = if (castConnected) Icons.Default.CastConnected else Icons.Default.Cast,
                        contentDescription = "Cast",
                        tint = if (castConnected) SoulSyncColors.AccentLight else Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))
            }

            // Clean circular Profile avatar button -> opens Profile & Household Switcher Sheet
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .border(1.5.dp, SoulSyncColors.LineStrong, CircleShape)
                    .tvArtFocus(CircleShape)
                    .clickable(onClick = onProfileClick),
                contentAlignment = Alignment.Center,
            ) {
                ProfileAvatarCircle(
                    avatarUrl = avatarUrl,
                    name = record.profileName,
                    size = 34.dp,
                    fontSize = 14.sp,
                )
            }
        }
        if (!transparentOverHero) {
            HorizontalDivider(color = SoulSyncColors.Line, thickness = 1.dp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileMenuSheet(
    record: PairedServerRecord,
    activeAvatarUrl: String?,
    api: PlayerApiClient,
    onProfileSwitched: (DeviceProfileInfo) -> Unit,
    onVisit: (net.ssync.player.FriendPlace?) -> Unit,
    onOpenSettings: () -> Unit,
    onCustomizeHome: () -> Unit,
    onUnpair: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var profiles by remember { mutableStateOf<List<DeviceProfileInfo>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var pendingAuthProfile by remember { mutableStateOf<DeviceProfileInfo?>(null) }
    var credentialInput by remember { mutableStateOf("") }
    var switching by remember { mutableStateOf(false) }
    var switchError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(api) {
        loading = true
        (api.fetchSwitchProfiles() as? MusicApiResult.Success)?.let { profiles = it.data }
        loading = false
        // who's online now, for the servers below
        (api.fetchFriends() as? MusicApiResult.Success)?.let { Visiting.friends = it.data }
    }

    fun submitSwitch(target: DeviceProfileInfo, pin: String? = null, password: String? = null) {
        if (switching) return
        switching = true
        switchError = null
        scope.launch {
            when (val r = api.switchDeviceProfile(target.id, pin = pin, password = password)) {
                is MusicApiResult.Success -> {
                    pendingAuthProfile = null
                    credentialInput = ""
                    onProfileSwitched(r.data)
                }
                is MusicApiResult.Error -> switchError = r.message
                MusicApiResult.DeviceRevoked -> switchError = "Device session revoked."
            }
            switching = false
        }
    }

    AdaptiveTvSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xF60C101E),
        contentColor = Color.White,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.radialGradient(
                        listOf(SoulSyncColors.Accent.copy(alpha = 0.14f), Color.Transparent),
                        radius = 650f,
                    ),
                )
                // a household's profiles run past the tv panel's height: the
                // sheet scrolls, and a focused profile scrolls itself into view
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // AAA Cinema Profile Hero Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                    .padding(14.dp),
            ) {
                val currentProfileAvatar = activeAvatarUrl
                    ?: profiles
                        .firstOrNull { it.id.toString() == record.profileId }
                        ?.avatarUrl
                        ?.let { api.artwork.resolve(it) }
                    ?: api.artwork.profileAvatar(record.profileId)
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .border(2.dp, Color.White.copy(alpha = 0.65f), CircleShape)
                        .padding(2.dp),
                ) {
                    ProfileAvatarCircle(
                        avatarUrl = currentProfileAvatar,
                        name = record.profileName,
                        size = 50.dp,
                        fontSize = 19.sp,
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = record.profileName,
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color(0x2E34D399))
                                .border(0.75.dp, Color(0x6634D399), CircleShape)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "ACTIVE",
                                color = Color(0xFF6EE7B7),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.7.sp,
                            )
                        }
                    }
                    Text(
                        text = if (net.ssync.player.demo.DemoPlace.isDemo(record)) "Films and music anybody may play"
                        else "${record.serverName ?: "SoulSync"} · ${record.formattedFingerprint}",
                        color = Color.White.copy(alpha = 0.58f),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // login mode (#2846): someone else signs in as themselves
            if (!loading && api.signInRequired) {
                AccountSignInSection(api) { onProfileSwitched(it) }
            }

            // your server and your friends' (nothing at all with no friends to visit).
            // above the profiles: a long list of those would bury them
            val here = Visiting.place
            if (Visiting.friends.isNotEmpty() || here != null) {
                Text(
                    text = "SERVERS",
                    color = Color.White.copy(alpha = 0.52f),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.1.sp,
                )
                ServerRow(PlayerNavPrefs.serverName.value, "Your server", online = null, current = here == null) {
                    if (here == null) onDismiss() else onVisit(null)
                }
                Visiting.friends.forEach { f ->
                    ServerRow(f.name, if (f.online) "Online" else "Offline", online = f.online, current = here?.id == f.id) {
                        if (here?.id == f.id) onDismiss() else onVisit(f)
                    }
                }
            }

            // Switch profile section
            val others = profiles.filter { it.id.toString() != record.profileId }
            if (others.isNotEmpty()) {
                Text(
                    text = "SWITCH PROFILE",
                    color = Color.White.copy(alpha = 0.52f),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.1.sp,
                )
                others.forEach { p ->
                    var pFocused by remember(p.id) { mutableStateOf(false) }
                    val isPending = pendingAuthProfile?.id == p.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                when {
                                    pFocused -> Color.White
                                    isPending -> Color.White.copy(alpha = 0.14f)
                                    else -> Color.White.copy(alpha = 0.05f)
                                },
                            )
                            .border(
                                1.dp,
                                when {
                                    pFocused -> Color.White
                                    isPending -> Color.White.copy(alpha = 0.55f)
                                    else -> Color.White.copy(alpha = 0.10f)
                                },
                                RoundedCornerShape(14.dp),
                            )
                            .onFocusChanged { pFocused = it.isFocused || it.hasFocus }
                            .clickableWhile(!switching) {
                                switchError = null
                                if (p.needs != null) {
                                    pendingAuthProfile = p
                                    credentialInput = ""
                                } else {
                                    submitSwitch(p)
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ProfileAvatarCircle(
                            avatarUrl = api.artwork.resolve(p.avatarUrl) ?: api.artwork.profileAvatar(p.id.toString()),
                            name = p.name,
                            size = 38.dp,
                            fontSize = 15.sp,
                            containerColor = Color.White.copy(alpha = 0.14f),
                            initialColor = Color.White,
                        )
                        Text(
                            text = p.name,
                            color = if (pFocused) SoulSyncColors.Ink else Color.White,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        if (p.needs != null) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "Requires ${p.needs}",
                                tint = if (pFocused) Color(0xFF475569) else Color.White.copy(alpha = 0.58f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                val authTarget = pendingAuthProfile
                if (authTarget != null) {
                    val isPassword = authTarget.needs == "password"
                    // tv: a text field keeps the remote's arrows for its cursor, so
                    // Down never reached the switch button. Down (or the keyboard's
                    // done key) leaves the field; done also switches right away
                    val switchButtonFocus = remember { FocusRequester() }
                    val credentialField = remember { FocusRequester() }
                    LaunchedEffect(authTarget.id) {
                        delay(120L)
                        runCatching { credentialField.requestFocus() }
                    }
                    val submitCredential = {
                        if (credentialInput.isNotBlank() && !switching) {
                            if (isPassword) submitSwitch(authTarget, password = credentialInput)
                            else submitSwitch(authTarget, pin = credentialInput)
                        }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Enter ${if (isPassword) "password" else "PIN"} for ${authTarget.name}",
                            color = Color.White,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        OutlinedTextField(
                            value = credentialInput,
                            onValueChange = { credentialInput = it },
                            placeholder = { Text(if (isPassword) "Password" else "PIN") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                keyboardType = if (isPassword) androidx.compose.ui.text.input.KeyboardType.Password
                                else androidx.compose.ui.text.input.KeyboardType.NumberPassword,
                                imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                            ),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { submitCredential() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(credentialField)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown &&
                                        ev.key == androidx.compose.ui.input.key.Key.DirectionDown &&
                                        credentialInput.isNotBlank()
                                    ) {
                                        runCatching { switchButtonFocus.requestFocus() }
                                        true
                                    } else {
                                        false
                                    }
                                },
                        )
                        TvAwareButton(
                            onClick = { submitCredential() },
                            enabled = !switching && credentialInput.isNotBlank(),
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .focusRequester(switchButtonFocus)
                                .dpadFocusable(CircleShape, onLightSurface = true),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = SoulSyncColors.Ink,
                            ),
                        ) {
                            Text(if (switching) "Switching…" else "Switch to ${authTarget.name}", fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }

                if (switchError != null) {
                    Text(switchError!!, color = Color(0xFFFF6B6B), fontSize = 12.sp)
                }
            } else if (!loading && profiles.size <= 1) {
                Text(
                    text = "Signed in as the only profile available on this device.",
                    color = Color.White.copy(alpha = 0.54f),
                    fontSize = 12.sp,
                )
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

            ProfileSheetAction(
                icon = Icons.Default.Tune,
                label = "Customize Home",
                onClick = onCustomizeHome,
            )
            ProfileSheetAction(
                icon = Icons.Default.Settings,
                label = "Player Settings",
                onClick = onOpenSettings,
            )
            if (net.ssync.player.demo.DemoPlace.isDemo(record)) {
                ProfileSheetAction(
                    icon = Icons.AutoMirrored.Filled.Logout,
                    label = "Leave the demo",
                    onClick = onUnpair,
                )
            }
        }
    }
}

@Composable
private fun TvCinemaExitConfirmDialog(
    onStay: () -> Unit,
    onExit: () -> Unit,
) {
    val stayFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60L)
        runCatching { stayFocus.requestFocus() }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onStay) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.verticalGradient(listOf(Color(0xFA141828), Color(0xFA0B0E18))),
                )
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(24.dp))
                .padding(horizontal = 28.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SoulSyncAnimatedBrandMark(size = 46.dp)
            Text(
                text = "Exit SoulSync?",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                text = "Are you sure you want to close the app?",
                color = Color.White.copy(alpha = 0.68f),
                fontSize = 13.5.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                var stayFocused by remember { mutableStateOf(false) }
                var exitFocused by remember { mutableStateOf(false) }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(if (stayFocused) Color.White else Color.White.copy(alpha = 0.14f))
                        .border(1.2.dp, if (stayFocused) Color.White else Color.White.copy(alpha = 0.28f), CircleShape)
                        .focusRequester(stayFocus)
                        .onFocusChanged { stayFocused = it.isFocused || it.hasFocus }
                        .clickable(onClick = onStay)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Stay",
                        color = if (stayFocused) SoulSyncColors.Ink else Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(if (exitFocused) Color(0xFFEF4444) else Color(0x28EF4444))
                        .border(1.2.dp, if (exitFocused) Color(0xFFFCA5A5) else Color(0x66EF4444), CircleShape)
                        .onFocusChanged { exitFocused = it.isFocused || it.hasFocus }
                        .clickable(onClick = onExit)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Exit App",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
        }
    }
}

/** one server to be at: yours or a friend's */
@Composable
private fun ServerRow(name: String, detail: String, online: Boolean?, current: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val ink = if (focused) SoulSyncColors.Ink else Color.White
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (focused) Color.White else Color.White.copy(alpha = if (current) 0.14f else 0.05f))
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = name, color = ink, fontSize = 15.5.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (online != null) OnlineDot(online)
        Text(text = if (current) "Here now" else detail, color = ink.copy(alpha = 0.65f), fontSize = 12.sp)
    }
}

@Composable
private fun ProfileSheetAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.04f))
            .border(1.dp, if (focused) Color.White else Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (focused) SoulSyncColors.Ink else Color.White.copy(alpha = 0.80f),
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            color = if (focused) SoulSyncColors.Ink else Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        Icon(
            Icons.Default.ChevronRight,
            contentDescription = null,
            tint = if (focused) Color(0xFF475569) else Color.White.copy(alpha = 0.45f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun SoulSyncAnimatedBrandMark(
    size: Dp,
) {
    // on a TV the mark stands still. an animation that never ends makes the
    // whole screen draw again sixty times a second for as long as the app is
    // open (366 frames in six idle seconds on a Shield, each costing the GPU
    // 12 ms of its 16), so there was nothing left over when you pressed a key.
    if (LocalIsTv.current) {
        // its own picture, made at about twice the size it is drawn at: the 512 px mark squeezed
        // into 56 px on screen came out jagged
        Image(
            bitmap = androidx.compose.ui.graphics.ImageBitmap.imageResource(id = R.drawable.soulsync_mark_tv),
            contentDescription = "SoulSync",
            filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
            modifier = Modifier.padding(4.dp).size(size),
        )
        return
    }
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "sidebarBrandAnim")
    val breathe by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = androidx.compose.animation.core.EaseInOut),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "brandBreathe",
    )
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = androidx.compose.animation.core.EaseInOut),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "brandAuraDrift",
    )
    val logoBitmap = androidx.compose.ui.graphics.ImageBitmap.imageResource(id = R.drawable.soulsync_mark)
    Box(
        modifier = Modifier.size(size + 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Soft dual-lobe chromatic aura echoing the SoulSync cinema boot animation
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        0.0f to SoulSyncColors.AccentLight.copy(alpha = 0.24f + breathe * 0.14f),
                        0.55f to Color(0xFF38BDF8).copy(alpha = 0.10f + drift * 0.08f),
                        1.0f to Color.Transparent,
                    ),
                ),
        )
        Image(
            bitmap = logoBitmap,
            contentDescription = "SoulSync",
            filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    val s = 0.96f + breathe * 0.07f
                    scaleX = s
                    scaleY = s
                    rotationZ = (drift - 0.5f) * 2.4f
                },
        )
    }
}

/** the profile's own sidebar order and hidden places (player settings), observable by the sidebar */
internal object PlayerNavPrefs {
    val order = mutableStateOf<List<String>>(emptyList())
    val hidden = mutableStateOf<Set<String>>(emptySet())

    /** the server is connected to MetaSync, and this profile may have friends */
    val social = mutableStateOf(false)

    /** what the admin named the server (player setup); "SoulSync" until one is set */
    val serverName = mutableStateOf("SoulSync")
}

/** one place in a sidebar section, by the id the web player uses for it */
private class SidebarPlace(
    val id: String,
    val icon: ImageVector,
    val label: String,
    val selected: Boolean,
    val open: () -> Unit,
)

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun PlayerSidebar(
    current: PlayerDestination,
    collapsed: Boolean,
    watchingCount: Int,
    isAdmin: Boolean,
    showCollapseToggle: Boolean,
    collapseLabel: String = "Collapse",
    isOverlay: Boolean = false,
    profileName: String? = null,
    avatarUrl: String? = null,
    onProfileClick: (() -> Unit)? = null,
    firstItemFocusRequester: FocusRequester? = null,
    pillFocusRequester: FocusRequester? = null,
    onFocusStateChanged: ((Boolean) -> Unit)? = null,
    /** focus is parked on the pill on the way back to the page: it neither
     *  reports focus (which would open the sidebar again) nor hands it on */
    parkOnPill: () -> Boolean = { false },
    /** false while a modal drawer is closed off-screen so the sky pauses */
    skyVisible: Boolean = true,
    onNavigate: (PlayerDestination) -> Unit,
    onLeaveVisit: () -> Unit = {},
    onToggleCollapse: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val sidebarScrollState = rememberScrollState()
    val activeItemFocusRequester = remember { FocusRequester() }
    var wasSidebarFocused by remember { mutableStateOf(false) }

    val isHomeSel = current is PlayerDestination.Home
    val isSearchSel = current is PlayerDestination.Search || current is PlayerDestination.SearchQuery
    LaunchedEffect(isHomeSel, wasSidebarFocused, collapsed) {
        if (isTv && !collapsed && isHomeSel && wasSidebarFocused) {
            sidebarScrollState.animateScrollTo(0)
        }
    }

    // When TV collapsed, render Plex-style floating minimal glass pill centered on the left edge!
    // Pressing Left onto it immediately expands into the floating rounded drawer & focuses the active page.
    //
    // the pill stays in the tree while the drawer is open (at no size): the
    // focus is on it as the drawer opens, and taking it away dropped the focus
    // into the page for a moment, on its first card a row or two up, and the
    // page scrolled there every time the sidebar opened
    if (isTv) {
        Box(
            modifier = if (collapsed) {
                Modifier
                    .fillMaxHeight()
                    .padding(start = 12.dp)
            } else {
                // 1dp, see-through: a node with no size can't keep the focus
                Modifier
                    .fillMaxHeight()
                    .padding(start = 12.dp)
                    .graphicsLayer { alpha = 0f }
            },
            contentAlignment = Alignment.CenterStart,
        ) {
            Column(
                modifier = Modifier
                    .then(if (collapsed) Modifier.width(46.dp) else Modifier.size(1.dp))
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xC40A0C16))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                    .onFocusChanged { state ->
                        if ((state.isFocused || state.hasFocus) && !parkOnPill()) {
                            if (collapsed) {
                                onFocusStateChanged?.invoke(true)
                            } else {
                                // the drawer is open: its own item takes it
                                runCatching { activeItemFocusRequester.requestFocus() }
                            }
                        }
                    }
                    .then(firstItemFocusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
                    .then(pillFocusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
                    .focusProperties { canFocus = !TvLeftEdge.onPageOnly }
                    .clickable { onFocusStateChanged?.invoke(true) }
                    .padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SoulSyncAnimatedBrandMark(size = 24.dp)
                if (profileName != null) {
                    ProfileAvatarCircle(
                        avatarUrl = avatarUrl,
                        name = profileName,
                        size = 26.dp,
                        fontSize = 11.sp,
                    )
                }
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Search",
                    tint = if (isSearchSel) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.78f),
                    modifier = Modifier.size(18.dp),
                )
                Icon(
                    imageVector = Icons.Default.Home,
                    contentDescription = "Home",
                    tint = if (isHomeSel) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.78f),
                    modifier = Modifier.size(18.dp),
                )
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = "Menu",
                    tint = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (collapsed) return
    }

    // Auto-focus active page on frame 0 when expanding from the TV floating pill!
    LaunchedEffect(isTv, collapsed) {
        if (isTv && !collapsed) {
            runCatching { activeItemFocusRequester.requestFocus() }
        }
    }
    val isGuideSel = current is PlayerDestination.Guide
    val isCalendarSel = current is PlayerDestination.Calendar
    val isWatchlistSel = current is PlayerDestination.Watchlist
    val isYourRatingsSel = current is PlayerDestination.YourRatings
    val isWatchingNowSel = current is PlayerDestination.WatchingNow
    val isSocialSel = current is PlayerDestination.Social || current is PlayerDestination.SocialProfile || current is PlayerDestination.SocialTalk ||
        current is PlayerDestination.SocialEdit || current is PlayerDestination.CatalogPlaylist || current is PlayerDestination.CatalogBy || current is PlayerDestination.FollowedPlaylist
    val isMoviesSel = current is PlayerDestination.Movies ||
        current is PlayerDestination.MovieDetail ||
        (current is PlayerDestination.CollectionDetail && current.collection.mediaType == "movie")
    val isTvSel = current is PlayerDestination.Tv ||
        current is PlayerDestination.ShowDetail ||
        current is PlayerDestination.EpisodeDetail ||
        (current is PlayerDestination.CollectionDetail && current.collection.mediaType != "movie")
    val isYouTubeSel = current is PlayerDestination.YouTube || current is PlayerDestination.YouTubeChannel
    val isVideoPlaylistsSel = current is PlayerDestination.VideoPlaylists
    val isMusicSel = current is PlayerDestination.Music || current is PlayerDestination.AlbumDetail || current is PlayerDestination.ArtistDetail ||
        current is PlayerDestination.MusicGenre || current is PlayerDestination.MusicLabel || current is PlayerDestination.MusicMood ||
        current is PlayerDestination.MusicFolder
    val isPlaylistsSel = current is PlayerDestination.Playlists || current is PlayerDestination.PlaylistDetail ||
        current is PlayerDestination.DiscoverPlaylistDetail
    val isPodcastsSel = current is PlayerDestination.Podcasts || current is PlayerDestination.PodcastDetail
    val isAudiobooksSel = current is PlayerDestination.Audiobooks || current is PlayerDestination.AudiobookDetail
    val isAdminOrDownloadsSel = if (isAdmin) {
        current is PlayerDestination.AdminUsers || current is PlayerDestination.Downloads
    } else {
        current is PlayerDestination.Downloads
    }
    val isSettingsSel = current is PlayerDestination.Settings
    val anySidebarSelected = isHomeSel || isSearchSel || isGuideSel || isCalendarSel || isWatchlistSel ||
        isWatchingNowSel || isSocialSel || isMoviesSel || isTvSel || isYouTubeSel || isVideoPlaylistsSel || isMusicSel ||
        isPlaylistsSel || isPodcastsSel || isAudiobooksSel || isAdminOrDownloadsSel || isSettingsSel ||
        current is PlayerDestination.Hear ||
        current is PlayerDestination.Library || current is PlayerDestination.HomeVideos || current is PlayerDestination.HomeVideoAlbum

    fun activeMod(selected: Boolean, extra: Modifier = Modifier): Modifier =
        if (selected) extra.focusRequester(activeItemFocusRequester) else extra

    val animatedWidth by animateDpAsState(
        targetValue = if (collapsed) 68.dp else if (isTv) 264.dp else 252.dp,
        animationSpec = tween(durationMillis = 220, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "sidebarWidth",
    )
    val tvFloatingDrawer = isTv && isOverlay
    val drawerShape = if (tvFloatingDrawer) RoundedCornerShape(22.dp) else RoundedCornerShape(0.dp)
    Row(
        modifier = Modifier
            .then(if (tvFloatingDrawer) Modifier.padding(start = 14.dp, top = 14.dp, bottom = 14.dp) else Modifier)
            .width(animatedWidth)
            .fillMaxHeight()
            .clip(drawerShape)
            .background(
                if (tvFloatingDrawer) {
                    Brush.verticalGradient(
                        listOf(Color(0xF60A0C15), Color(0xF60D101E)),
                    )
                } else if (isOverlay) {
                    Brush.horizontalGradient(
                        listOf(Color(0xFA090B14), Color(0xF2101424)),
                    )
                } else {
                    Brush.verticalGradient(
                        listOf(SoulSyncColors.Ink, Color(0xFF0D101D)),
                    )
                },
            )
            .then(
                if (tvFloatingDrawer) Modifier.border(1.dp, Color.White.copy(alpha = 0.14f), drawerShape)
                else Modifier,
            )
            .then(
                if (isTv) {
                    Modifier
                        .leftStaysInSidebar(LocalFocusManager.current)
                        .focusProperties {
                            // a held left or fast clicks stop at the row's start: only a rested press comes in
                            enter = { if (TvLeftEdge.blocksEntry()) FocusRequester.Cancel else activeItemFocusRequester }
                        }
                        .focusGroup()
                } else {
                    Modifier
                },
            )
            .onFocusChanged { state ->
                val nowFocused = state.hasFocus
                wasSidebarFocused = nowFocused
                onFocusStateChanged?.invoke(nowFocused)
            },
    ) {
        // the menu first, its decorations two frames later: all of it at once was
        // more than one frame could hold, and the drawer came in late
        var menuShown by remember { mutableStateOf(!isTv) }
        LaunchedEffect(Unit) { repeat(2) { androidx.compose.runtime.withFrameNanos { } }; menuShown = true }
        val skyEnabled = !collapsed && skyVisible && menuShown
        val density = LocalDensity.current.density
        var headerBottomDp by remember { mutableFloatStateOf(if (isTv) 52f else 68f) }

        SidebarSky(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            enabled = skyEnabled,
            skyTopDp = headerBottomDp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(horizontal = if (isTv) 8.dp else 10.dp, vertical = if (isTv) 8.dp else 16.dp),
                horizontalAlignment = if (collapsed) Alignment.CenterHorizontally else Alignment.Start,
            ) {
                // Animated SoulSync cinema brand header, with weather label and header holiday props
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .onSizeChanged { headerBottomDp = it.height / density + (if (isTv) 8f else 16f) },
                ) {
                    SidebarHolidayHeaderProps(
                        enabled = skyEnabled,
                        modifier = Modifier.matchParentSize(),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = if (collapsed) 0.dp else 6.dp, vertical = if (isTv) 2.dp else 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.Start,
                    ) {
                        SoulSyncAnimatedBrandMark(size = if (isTv) 28.dp else 32.dp)
                        if (!collapsed) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = Visiting.place?.name ?: PlayerNavPrefs.serverName.value,
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 18.sp,
                                    letterSpacing = (-0.2).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (LocalVisiting.current) {
                                    Text("Visiting", color = SoulSyncColors.AccentLight, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                                Box(
                                    modifier = Modifier
                                        .width(44.dp)
                                        .height(2.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(Color(0xFFF43F5E), SoulSyncColors.AccentLight, Color(0xFF38BDF8)),
                                            ),
                                        ),
                                )
                            }
                        }
                    }
                    SidebarWeatherLabel(
                        // a long name (a friend's server, mostly) takes the whole line
                        enabled = skyEnabled && !LocalVisiting.current && PlayerNavPrefs.serverName.value.length <= 16,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 6.dp),
                    )
                }

            Spacer(modifier = Modifier.height(if (isTv) 10.dp else 14.dp))

            // up from Search lands here. left alone, focus search from the
            // scrolling list picked the page under the open drawer (its top
            // tabs) as often as this row, and the drawer closed on the way
            val profileRowFocus = remember { FocusRequester() }
            if (isTv && !collapsed && profileName != null && onProfileClick != null) {
                var profileFocused by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(profileRowFocus)
                        // the top of the drawer: up and left stay, never the page under it
                        .focusProperties {
                            up = FocusRequester.Cancel
                            left = FocusRequester.Cancel
                        }
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (profileFocused) Color.White else Color.White.copy(alpha = 0.05f))
                        .onFocusChanged { profileFocused = it.isFocused || it.hasFocus }
                        .clickable(onClick = onProfileClick)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ProfileAvatarCircle(
                        avatarUrl = avatarUrl,
                        name = profileName,
                        size = 26.dp,
                        fontSize = 11.sp,
                    )
                    Text(
                        text = profileName,
                        color = if (profileFocused) SoulSyncColors.Ink else Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = if (profileFocused) SoulSyncColors.Ink else SoulSyncColors.TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
            }

            // the server's name, the weather and the profile stay put; everything
            // under them scrolls (they slid off the top with the list, Dec 10)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(sidebarScrollState),
                horizontalAlignment = if (collapsed) Alignment.CenterHorizontally else Alignment.Start,
            ) {
            if (isTv && !collapsed && profileName != null && onProfileClick != null) {
                SidebarItem(
                    icon = Icons.Default.Search,
                    label = "Search",
                    selected = isSearchSel,
                    collapsed = collapsed,
                    itemModifier = activeMod(isSearchSel).focusProperties { up = profileRowFocus },
                ) { onNavigate(PlayerDestination.Search) }
            }

            SidebarItem(
                icon = Icons.Default.Home,
                label = "Home",
                selected = isHomeSel,
                collapsed = collapsed,
                itemModifier = activeMod(
                    selected = isHomeSel || !anySidebarSelected,
                    extra = firstItemFocusRequester?.let { Modifier.focusRequester(it) } ?: Modifier,
                ),
            ) { onNavigate(PlayerDestination.Home) }
            // hear: name a song that's playing. only where there's a microphone,
            // most tvs have none
            val isHearSel = current is PlayerDestination.Hear
            if (rememberHears()) SidebarItem(
                icon = Icons.Default.Mic,
                label = "Hear",
                selected = isHearSel,
                collapsed = collapsed,
                itemModifier = activeMod(isHearSel),
            ) { onNavigate(PlayerDestination.Hear) }
            // an off side's places go too (soulsync #2783)
            val sidesOff = ServerSidesHub.off.value
            val visiting = LocalVisiting.current
            if (visiting) {
                SidebarItem(Icons.AutoMirrored.Filled.ArrowBack, "Back to ${PlayerNavPrefs.serverName.value}", false, collapsed) { onLeaveVisit() }
            }
            val leftOut = hiddenWithSides(PlayerNavPrefs.hidden.value, sidesOff)
                .let { if (visiting) VisitNav.hidden(it, Visiting.shared) else it }
            if ("/player/guide" !in leftOut) SidebarItem(Icons.Default.LiveTv, "Live Guide", isGuideSel, collapsed, itemModifier = activeMod(isGuideSel)) { onNavigate(PlayerDestination.Guide) }
            if ("/player/calendar" !in leftOut) SidebarItem(Icons.Default.CalendarMonth, "Calendar", isCalendarSel, collapsed, itemModifier = activeMod(isCalendarSel)) { onNavigate(PlayerDestination.Calendar) }
            if ("/player/watchlist" !in leftOut && !LocalIsGuest.current) SidebarItem(Icons.Default.Bookmark, "Watchlist", isWatchlistSel, collapsed, itemModifier = activeMod(isWatchlistSel)) { onNavigate(PlayerDestination.Watchlist) }
            if ("/player/watching" !in leftOut) SidebarItem(
                icon = Icons.Default.Group,
                label = "Watching now",
                selected = isWatchingNowSel,
                collapsed = collapsed,
                badgeCount = watchingCount,
                itemModifier = activeMod(isWatchingNowSel),
            ) { onNavigate(PlayerDestination.WatchingNow) }
            if (SOCIAL_PLACE !in leftOut && showsSocial()) SidebarItem(
                icon = Icons.Default.Diversity3,
                label = "Social",
                selected = isSocialSel,
                collapsed = collapsed,
                badgeCount = SocialPeople.asks.intValue + net.ssync.app.player.social.Talks.unread.intValue,
                itemModifier = activeMod(isSocialSel),
            ) { onNavigate(PlayerDestination.Social) }

            // the two sections below are drawn in the profile's own order, with the places it
            // left out gone (player settings, the same ones the web player's sidebar follows)
            val navOrder = PlayerNavPrefs.order.value
            val navHidden = leftOut
            val ownPageLibraries = HomeWarmCache.ownPageLibraries.value
            // a library an admin gave its own page (Anime, Kids, 4K): an entry after the page it is a kind of
            fun libraryPlaces(kind: String) = ownPageLibraries.filter { it.kind == kind && net.ssync.player.ServerSides.showsLibraryKind(kind, sidesOff) }.map { lib ->
                if (kind == "home") {
                    // home videos: their own page, and its albums count as on it
                    val here = (current is PlayerDestination.HomeVideos && current.library.id == lib.id) ||
                        (current is PlayerDestination.HomeVideoAlbum && current.library.id == lib.id)
                    SidebarPlace("lib:${lib.id}", Icons.Default.VideoLibrary, lib.name.ifBlank { "Home videos" }, here) {
                        onNavigate(PlayerDestination.HomeVideos(lib))
                    }
                } else SidebarPlace(
                    "lib:${lib.id}",
                    if (kind == "movie") Icons.Default.Movie else Icons.Default.Tv,
                    lib.name,
                    current is PlayerDestination.Library && current.library.id == lib.id,
                ) { onNavigate(PlayerDestination.Library(lib)) }
            }
            val watchPlaces = listOf(SidebarPlace("/player/movies", Icons.Default.Movie, "Movies", isMoviesSel) { onNavigate(PlayerDestination.Movies) }) +
                libraryPlaces("movie") +
                listOf(SidebarPlace("/player/tv", Icons.Default.Tv, "TV Shows", isTvSel) { onNavigate(PlayerDestination.Tv) }) +
                libraryPlaces("show") +
                listOf(
                    SidebarPlace("/player/youtube", Icons.Default.SmartDisplay, "YouTube", isYouTubeSel) { onNavigate(PlayerDestination.YouTube) },
                    SidebarPlace("/player/video-playlists", Icons.AutoMirrored.Filled.QueueMusic, "Video playlists", isVideoPlaylistsSel) { onNavigate(PlayerDestination.VideoPlaylists) },
                ) +
                libraryPlaces("home")
            val listenPlaces = listOf(
                SidebarPlace("/player/music", Icons.Default.MusicNote, "Music", isMusicSel) { onNavigate(PlayerDestination.Music) },
                SidebarPlace("/player/music/playlists", Icons.AutoMirrored.Filled.QueueMusic, "Playlists", isPlaylistsSel) { onNavigate(PlayerDestination.Playlists) },
                SidebarPlace("/player/podcasts", Icons.Default.Podcasts, "Podcasts", isPodcastsSel) { onNavigate(PlayerDestination.Podcasts) },
                SidebarPlace("/player/audiobooks", Icons.Default.Headphones, "Audiobooks", isAudiobooksSel) { onNavigate(PlayerDestination.Audiobooks) },
            )
            for ((title, places) in listOf("WATCH" to watchPlaces, "LISTEN" to listenPlaces)) {
                val byId = places.associateBy { it.id }
                val shown = net.ssync.player.NavOrder.arrange(places.map { it.id }, navOrder, navHidden).mapNotNull { byId[it] }
                if (shown.isEmpty()) continue
                SidebarSectionBreak(title, collapsed)
                shown.forEach { place ->
                    SidebarItem(place.icon, place.label, place.selected, collapsed, itemModifier = activeMod(place.selected), onClick = place.open)
                }
            }
            // games: only for a profile that has them (the catalog answered)
            if (net.ssync.app.games.GameHost.available == true && "/player/games" !in navHidden) {
                val isGamesSel = current is PlayerDestination.Games || current is PlayerDestination.GameDetail || current is PlayerDestination.GameSystem
                SidebarSectionBreak("PLAY", collapsed)
                SidebarItem(Icons.Default.SportsEsports, "Games", isGamesSel, collapsed, itemModifier = activeMod(isGamesSel)) {
                    onNavigate(PlayerDestination.Games)
                }
            }

            Spacer(modifier = Modifier.weight(1f))
            Box(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(
                    color = Color.White.copy(alpha = 0.08f),
                    modifier = Modifier.padding(horizontal = if (collapsed) 10.dp else 4.dp, vertical = 8.dp),
                )
                SidebarHolidayDividerProps(
                    enabled = skyEnabled,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = if (collapsed) 10.dp else 4.dp),
                )
            }

            // your ratings sits down here with Users & Downloads (Boulder, Dec 16)
            if ("/player/ratings" !in leftOut && !LocalIsGuest.current) SidebarItem(Icons.Default.StarBorder, "Your ratings", isYourRatingsSel, collapsed, itemModifier = activeMod(isYourRatingsSel)) { onNavigate(PlayerDestination.YourRatings) }
            if (visiting) {
                // downloads and the people here are your own server's
            } else if (isAdmin) {
                SidebarItem(
                    Icons.Default.AdminPanelSettings,
                    "Users & Downloads",
                    isAdminOrDownloadsSel,
                    collapsed,
                    itemModifier = activeMod(isAdminOrDownloadsSel),
                ) { onNavigate(PlayerDestination.AdminUsers) }
            } else {
                SidebarItem(
                    Icons.Default.Download,
                    "Downloads",
                    isAdminOrDownloadsSel,
                    collapsed,
                    itemModifier = activeMod(isAdminOrDownloadsSel),
                ) { onNavigate(PlayerDestination.Downloads) }
            }
            val notifyCount by NotificationCenter.unread.collectAsState()
            val isNotifySel = current is PlayerDestination.Notifications
            SidebarItem(Icons.Default.Notifications, "Notifications", isNotifySel, collapsed, badgeCount = notifyCount, itemModifier = activeMod(isNotifySel)) { onNavigate(PlayerDestination.Notifications) }
            SidebarItem(Icons.Default.Settings, "Player Settings", isSettingsSel, collapsed, itemModifier = activeMod(isSettingsSel)) { onNavigate(PlayerDestination.Settings) }
            if (showCollapseToggle) {
                SidebarItem(
                    icon = if (collapsed) Icons.Default.ChevronRight else Icons.Default.ChevronLeft,
                    label = collapseLabel,
                    selected = false,
                    collapsed = collapsed,
                    onClick = onToggleCollapse,
                )
            }
            }
            }
            // bottom-edge holiday props (pumpkins, turkey, snowcap + tree, spill light)
            SidebarHolidayCardProps(
                enabled = skyEnabled,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        if (!tvFloatingDrawer) {
            // Subtle luminous right-edge separator
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(
                        if (isOverlay) SoulSyncColors.AccentLight.copy(alpha = 0.28f)
                        else Color.White.copy(alpha = 0.08f),
                    ),
            )
        }
    }
}

@Composable
private fun SidebarSectionBreak(text: String, collapsed: Boolean) {
    if (collapsed) {
        Box(
            modifier = Modifier
                .padding(vertical = 6.dp)
                .width(22.dp)
                .height(1.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f)),
        )
    } else {
        Text(
            text = text,
            color = SoulSyncColors.TextSecondary.copy(alpha = 0.78f),
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.4.sp,
            modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 5.dp),
        )
    }
}

@Composable
private fun SidebarItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    collapsed: Boolean,
    badgeCount: Int = 0,
    itemModifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val isTv = LocalIsTv.current
    var focused by remember { mutableStateOf(false) }
    val fg = when {
        isTv && focused -> SoulSyncColors.Ink
        selected || focused -> Color.White
        else -> SoulSyncColors.TextSoft
    }
    val iconTint = when {
        isTv && focused -> SoulSyncColors.Ink
        focused -> Color.White
        selected -> SoulSyncColors.AccentLight
        else -> SoulSyncColors.TextSoft
    }
    val itemShape = if (isTv) RoundedCornerShape(999.dp) else RoundedCornerShape(12.dp)
    val rowBg = when {
        isTv && focused -> Brush.horizontalGradient(listOf(Color.White, Color.White))
        focused -> Brush.horizontalGradient(
            listOf(SoulSyncColors.Accent.copy(alpha = 0.52f), SoulSyncColors.AccentLight.copy(alpha = 0.24f)),
        )
        selected -> Brush.horizontalGradient(
            listOf(SoulSyncColors.Accent.copy(alpha = 0.24f), SoulSyncColors.Accent.copy(alpha = 0.06f)),
        )
        else -> Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
    }
    val borderColor = if (!isTv && focused) SoulSyncColors.AccentLight.copy(alpha = 0.72f) else Color.Transparent
    Row(
        modifier = itemModifier
            .fillMaxWidth()
            .then(
                if (isTv) {
                    // white when it has the focus, else nothing at all: two dozen rows
                    // each drew a clip, an empty gradient and an empty border
                    Modifier.drawBehind {
                        if (focused) drawRoundRect(Color.White, cornerRadius = CornerRadius(size.height / 2f))
                        else if (selected) drawRoundRect(rowBg, cornerRadius = CornerRadius(size.height / 2f))
                    }
                } else {
                    Modifier.clip(itemShape).background(rowBg).border(1.dp, borderColor, itemShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .then(
                if (isTv) Modifier.clickable(interactionSource = null, indication = null, onClick = onClick)
                else Modifier.clickable(onClick = onClick),
            )
            .padding(
                start = if (collapsed) 0.dp else 8.dp,
                end = if (collapsed) 0.dp else 12.dp,
                top = if (isTv) 7.dp else 10.dp,
                bottom = if (isTv) 7.dp else 10.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.Start,
    ) {
        // Signature glowing left accent bar for the active destination
        if (!collapsed) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(18.dp)
                    .clip(CircleShape)
                    .background(if (selected) SoulSyncColors.AccentLight else Color.Transparent),
            )
            Spacer(modifier = Modifier.width(9.dp))
        }
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = iconTint, modifier = Modifier.size(if (isTv) 19.dp else 20.dp))
            if (collapsed && badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF10B981)),
                )
            }
        }
        if (!collapsed) {
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = label,
                color = fg,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color(0xFF10B981).copy(alpha = 0.22f))
                        .border(1.dp, Color(0xFF10B981).copy(alpha = 0.5f), CircleShape)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badgeCount.toString(),
                        color = Color(0xFF6EE7B7),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerContent(
    current: PlayerDestination,
    record: PairedServerRecord,
    api: PlayerApiClient,
    /** your own server's client, for the pages that are never a friend's (hear) */
    homeApi: PlayerApiClient = api,
    pinnedHttpClient: okhttp3.OkHttpClient,
    coordinator: PlaybackCoordinator,
    openHomeEditor: Boolean,
    onConsumeHomeEditor: () -> Unit,
    onCustomizeHome: () -> Unit,
    onNavigate: (PlayerDestination) -> Unit,
    /** this page swaps for another (a title found in the library after all) */
    onReplace: (PlayerDestination) -> Unit = onNavigate,
    onScrolledChanged: (Boolean) -> Unit,
    onHasHeroChanged: (Boolean) -> Unit,
    onDeviceRevoked: () -> Unit,
    onUnpair: () -> Unit,
    isAdmin: Boolean = false,
    onSettingsChanged: (net.ssync.player.PlayerSettings) -> Unit = {},
) {
    when (current) {
        PlayerDestination.Home -> HomeScreen(
            api = api,
            pinnedHttpClient = pinnedHttpClient,
            coordinator = coordinator,
            onNavigate = onNavigate,
            onDeviceRevoked = onDeviceRevoked,
            onScrolledChanged = onScrolledChanged,
            onHasHeroChanged = onHasHeroChanged,
            openEditorInitially = openHomeEditor,
            onEditorConsumed = onConsumeHomeEditor,
        )
        PlayerDestination.Guide -> GuideScreen(api, coordinator, onDeviceRevoked, onNavigate)
        PlayerDestination.Calendar -> CalendarScreen(api, onNavigate, onDeviceRevoked, coordinator = coordinator)
        PlayerDestination.Downloads -> DownloadsScreen(api, coordinator)
        PlayerDestination.AdminUsers -> AdminUsersScreen(api, coordinator, onDeviceRevoked)
        PlayerDestination.Movies -> MoviesScreen(api, { onNavigate(PlayerDestination.MovieDetail(it)) }, onDeviceRevoked, coordinator = coordinator, onNavigate = onNavigate)
        is PlayerDestination.Library -> if (current.library.kind == "movie") {
            MoviesScreen(api, { onNavigate(PlayerDestination.MovieDetail(it)) }, onDeviceRevoked, coordinator = coordinator, onNavigate = onNavigate, library = current.library)
        } else {
            TvScreen(api, { onNavigate(PlayerDestination.ShowDetail(it)) }, onDeviceRevoked, coordinator = coordinator, onNavigate = onNavigate, library = current.library)
        }
        is PlayerDestination.HomeVideos -> HomeVideosScreen(current.library, api, coordinator, isAdmin, onNavigate, onDeviceRevoked)
        is PlayerDestination.HomeVideoAlbum -> HomeVideoAlbumScreen(current.library, current.album, api, coordinator, isAdmin, onDeviceRevoked)
        is PlayerDestination.MovieDetail -> MovieDetailScreen(current.movieId, api, coordinator, onNavigate, onDeviceRevoked)
        is PlayerDestination.CollectionDetail -> CollectionDetailScreen(current.collection, api, onNavigate, onDeviceRevoked)
        PlayerDestination.AllCollections -> AllCollectionsScreen(api, onNavigate, onDeviceRevoked)
        PlayerDestination.Tv -> TvScreen(api, { onNavigate(PlayerDestination.ShowDetail(it)) }, onDeviceRevoked, coordinator = coordinator, onNavigate = onNavigate)
        is PlayerDestination.ShowDetail -> ShowDetailScreen(
            showId = current.showId,
            api = api,
            coordinator = coordinator,
            onNavigate = onNavigate,
            onDeviceRevoked = onDeviceRevoked,
            initialSeason = current.initialSeason,
            highlightEpisode = current.highlightEpisode,
        )
        // a tv has no episode page (Plex's way): an episode opens its season with it focused
        is PlayerDestination.EpisodeDetail -> if (LocalIsTv.current) {
            ShowDetailScreen(
                showId = current.showId,
                api = api,
                coordinator = coordinator,
                onNavigate = onNavigate,
                onDeviceRevoked = onDeviceRevoked,
                highlightEpisodeId = current.episodeId,
            )
        } else {
            EpisodeDetailScreen(current.showId, current.episodeId, api, coordinator, onNavigate, onDeviceRevoked)
        }
        is PlayerDestination.PersonDetail -> PersonDetailScreen(current.tmdbId, current.name, api, onNavigate, onDeviceRevoked)
        PlayerDestination.Music -> MusicScreen(api, coordinator, onNavigate, onDeviceRevoked)
        PlayerDestination.Playlists -> MusicScreen(api, coordinator, onNavigate, onDeviceRevoked, startOnPlaylists = true)
        is PlayerDestination.ArtistDetail -> CinemaArtistDetailScreen(
            artistId = current.artistId,
            api = api,
            coordinator = coordinator,
            onNavigate = onNavigate,
            onDeviceRevoked = onDeviceRevoked,
            seed = current.seed,
        )
        is PlayerDestination.AlbumDetail -> CinemaAlbumDetailScreen(
            albumId = current.albumId,
            api = api,
            coordinator = coordinator,
            onDeviceRevoked = onDeviceRevoked,
            onNavigate = onNavigate,
            highlightTrackId = current.highlightTrackId,
            seed = current.seed,
        )
        is PlayerDestination.PlaylistDetail -> PlaylistDetailScreen(current.playlistId, api, coordinator, onDeviceRevoked)
        is PlayerDestination.DiscoverPlaylistDetail ->
            DiscoverPlaylistDetailScreen(current.key, current.title, api, coordinator, onDeviceRevoked)
        is PlayerDestination.MusicGenre, is PlayerDestination.MusicLabel, is PlayerDestination.MusicMood, is PlayerDestination.MusicFolder ->
            net.ssync.app.player.genres.ShelfRoute(current, api, coordinator, onNavigate, onDeviceRevoked)
        PlayerDestination.YouTube -> YouTubeScreen(
            api, coordinator, { id, title -> onNavigate(PlayerDestination.YouTubeChannel(id, title)) }, onDeviceRevoked,
            onVideoClick = { id, title, video -> onNavigate(PlayerDestination.YouTubeChannel(id, title, video)) },
        )
        is PlayerDestination.UnownedTitle -> UnownedTitleScreen(
            dest = current,
            api = api,
            coordinator = coordinator,
            onNavigate = onNavigate,
            onReplace = onReplace,
            onDeviceRevoked = onDeviceRevoked,
        )
        is PlayerDestination.YouTubeChannel -> if (LocalIsTv.current) {
            // a channel is a show with years for seasons, on the tv
            TvYoutubeChannelDetail(
                channelId = current.channelId,
                fallbackTitle = current.title,
                focusVideoId = current.focusVideoId,
                api = api,
                coordinator = coordinator,
                onDeviceRevoked = onDeviceRevoked,
            )
        } else {
            PhoneYoutubeChannel(
                current.channelId, current.title, api, coordinator, onDeviceRevoked,
                focusVideoId = current.focusVideoId,
            )
        }
        PlayerDestination.VideoPlaylists -> VideoPlaylistsScreen(api, coordinator, onDeviceRevoked)
        PlayerDestination.Podcasts -> PodcastsScreen(api, coordinator, { onNavigate(PlayerDestination.PodcastDetail(it)) }, onDeviceRevoked)
        is PlayerDestination.PodcastDetail -> PodcastDetailScreen(current.sub, api, coordinator, onDeviceRevoked)
        PlayerDestination.Audiobooks -> AudiobooksScreen(api, coordinator, { onNavigate(PlayerDestination.AudiobookDetail(it)) }, onDeviceRevoked)
        is PlayerDestination.AudiobookDetail -> AudiobookDetailScreen(current.book, api, coordinator) { onNavigate(PlayerDestination.AudiobookDetail(it)) }
        PlayerDestination.Watchlist -> WatchlistScreen(api, onNavigate, onDeviceRevoked)
        PlayerDestination.Games -> net.ssync.app.games.GamesHomeScreen(api, coordinator, onOpenSystem = { onNavigate(PlayerDestination.GameSystem(it)) }) { onNavigate(PlayerDestination.GameDetail(it.id)) }
        is PlayerDestination.GameSystem -> net.ssync.app.games.GameSystemScreen(api, current.code, coordinator) { onNavigate(PlayerDestination.GameDetail(it.id)) }
        is PlayerDestination.GameDetail -> net.ssync.app.games.GameDetailScreen(api, current.gameId, coordinator) { onNavigate(PlayerDestination.GameDetail(it.id)) }
        PlayerDestination.YourRatings -> YourRatingsScreen(api, onNavigate, onDeviceRevoked)
        PlayerDestination.WatchingNow -> WatchingNowScreen(api, coordinator, onNavigate, onDeviceRevoked)
        is PlayerDestination.StartWatchParty -> WatchingNowScreen(
            api = api,
            coordinator = coordinator,
            onNavigate = onNavigate,
            onDeviceRevoked = onDeviceRevoked,
            initialSeed = MobilePartySeed(
                itemType = current.itemType,
                itemId = current.itemId,
                title = current.title,
                artwork = current.artwork,
                backdrop = current.backdrop,
                subtitle = current.subtitle,
                showId = current.showId,
            ),
        )
        PlayerDestination.Search -> SearchScreen(api, coordinator, onNavigate, onDeviceRevoked)
        is PlayerDestination.SearchQuery -> SearchScreen(api, coordinator, onNavigate, onDeviceRevoked, initialQuery = current.query)
        // hear always runs on your own server, even while visiting a friend:
        // the mic's audio is yours alone (design §7). the coordinator's home
        // client is the same one, so a hear result plays from home too
        PlayerDestination.Hear -> HearScreen(homeApi, coordinator, onNavigate, onDeviceRevoked)
        // friends are your own server's, wherever you're visiting
        PlayerDestination.Social -> SocialScreen(homeApi, onNavigate)
        is PlayerDestination.SocialProfile -> ProfileScreen(current.handle, current.seed, homeApi, coordinator, onNavigate, onScrolledChanged)
        PlayerDestination.SocialEdit -> net.ssync.app.player.social.EditPageScreen(homeApi, onNavigate)
        is PlayerDestination.SocialTalk -> net.ssync.app.player.social.TalkScreen(current.handle, current.seed, homeApi, onNavigate) { coordinator.showVideoOverlay || coordinator.showAudioSheet }
        is PlayerDestination.CatalogPlaylist -> CatalogPlaylistScreen(current.entry, homeApi, onNavigate)
        is PlayerDestination.CatalogBy -> net.ssync.app.player.social.CatalogByScreen(current.owner, homeApi, onNavigate)
        is PlayerDestination.FollowedPlaylist -> FollowedPlaylistScreen(current.followId, current.name, current.cover, homeApi, coordinator)
        PlayerDestination.Notifications -> NotificationsScreen(api, onNavigate, onDeviceRevoked)
        is PlayerDestination.ShareDetail -> {
            val back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current
            ShareDetailScreen(
                api = api,
                shareId = current.shareId,
                onPlay = { share, fromMoment -> playShare(api, coordinator, share, fromMoment, onNavigate) },
                onNavigate = onNavigate,
            ) {
                back?.onBackPressedDispatcher?.onBackPressed() ?: onNavigate(PlayerDestination.Home)
            }
        }
        PlayerDestination.Settings -> SettingsScreen(
            record = record,
            api = api,
            onCustomizeHome = onCustomizeHome,
            onUnpair = onUnpair,
            onSettingsChanged = onSettingsChanged,
        )
    }
}

/**
 * What is playing, in the corner of a TV page: the cover, the title and
 * artist, how far in it is, and play / next / stop. One card of a fixed
 * width. (It used to size itself around a progress strip that asked for a
 * fraction of all the room there was, so it grew a little wider every
 * second the song played.)
 */
/** whether the corner mini player is on screen, so pages can keep its corner clear */
internal object TvMiniPlayerState {
    private var count by mutableIntStateOf(0)
    val shown: Boolean get() = count > 0
    fun add() { count += 1 }
    fun remove() { count = (count - 1).coerceAtLeast(0) }
}

@Composable
internal fun TvTopRightMiniPlayer(
    coordinator: PlaybackCoordinator,
    item: ActivePlayable,
) {
    DisposableEffect(Unit) {
        TvMiniPlayerState.add()
        onDispose { TvMiniPlayerState.remove() }
    }
    val isPlaying = coordinator.isPlaying
    val duration = coordinator.durationMs
    val position = coordinator.positionMs
    val frac = if (duration > 0L) (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 0f
    val accent = SoulSyncColors.AccentLight
    val shape = RoundedCornerShape(14.dp)
    // compact at rest, the way plex's sits in its top bar: cover, title and
    // play/pause. it opens to next and stop while you're on it. at full width
    // all the time it covered what the page had up there (a show's seasons)
    var focusedWithin by remember { mutableStateOf(false) }
    val width by animateDpAsState(if (focusedWithin) 396.dp else 280.dp, tween(180), label = "tvMiniWidth")

    Surface(
        shape = shape,
        color = Color(0xF2121420),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
        shadowElevation = 10.dp,
        modifier = Modifier
            .width(width)
            .height(52.dp)
            .focusProperties { canFocus = !TvPageLanding.waiting }
            .onFocusChanged { focusedWithin = it.hasFocus },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                // the progress line is drawn on the card, along its foot: it takes no room
                .drawBehind {
                    val h = 2.dp.toPx()
                    drawRect(Color.White.copy(alpha = 0.08f), Offset(0f, size.height - h), Size(size.width, h))
                    drawRect(accent, Offset(0f, size.height - h), Size(size.width * frac, h))
                },
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(start = 7.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // the cover and the words open the full player
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(vertical = 4.dp)
                        .tvArtFocus(RoundedCornerShape(10.dp))
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { coordinator.showAudioSheet = true },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SoulSyncArtwork(
                        url = item.artworkUrl,
                        contentDescription = item.title,
                        fallbackIcon = Icons.Default.MusicNote,
                        maxPx = 192,
                        modifier = Modifier.size(38.dp).clip(RoundedCornerShape(8.dp)),
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                        Text(
                            text = item.title,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = mutedLine(
                                video = false,
                                listOfNotNull(
                                    item.subtitle.takeIf { it.isNotBlank() },
                                    if (duration > 0L) "${formatTimeMs(position)} / ${formatTimeMs(duration)}" else null,
                                ).joinToString("  ·  "),
                            ),
                            color = SoulSyncColors.TextSecondary,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
                TvMiniButton(
                    icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    label = if (isPlaying) "Pause" else "Play",
                    strong = true,
                ) { coordinator.togglePlayPause() }
                if (focusedWithin) {
                    TvMiniButton(Icons.Default.SkipNext, "Next") { coordinator.skipNext() }
                    TvMiniButton(Icons.Default.Stop, "Stop", quiet = true) { coordinator.stopPlayback() }
                }
            }
        }
    }
}

@Composable
private fun TvMiniButton(
    icon: ImageVector,
    label: String,
    strong: Boolean = false,
    quiet: Boolean = false,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .padding(horizontal = 2.dp)
            .size(36.dp)
            .clip(CircleShape)
            .background(if (strong) Color.White.copy(alpha = 0.14f) else Color.Transparent)
            .dpadFocusable(CircleShape),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (quiet) SoulSyncColors.TextSoft else Color.White,
            modifier = Modifier.size(if (strong) 20.dp else 18.dp),
        )
    }
}

@Composable
internal fun MiniTransportBarHost(
    coordinator: PlaybackCoordinator,
    item: ActivePlayable,
) {
    val frac = if (coordinator.durationMs > 0L) {
        (coordinator.positionMs.toFloat() / coordinator.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    MiniTransportBar(
        item = item,
        isPlaying = coordinator.isPlaying,
        progressFraction = frac,
        onExpand = { coordinator.showAudioSheet = true },
        onTogglePlayPause = { coordinator.togglePlayPause() },
        onNext = { coordinator.skipNext() },
        onStop = { coordinator.stopPlayback() },
    )
}

@Composable
private fun MiniTransportBar(
    item: ActivePlayable,
    isPlaying: Boolean,
    progressFraction: Float = 0f,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onStop: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xEE151724),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
        shadowElevation = 12.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .tvArtFocus(RoundedCornerShape(16.dp))
            .clickable(onClick = onExpand),
    ) {
        Column {
            // Iconic Plexamp top hairline progress bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(Color.White.copy(alpha = 0.08f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(SoulSyncColors.AccentLight),
                )
            }
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))) {
                    SoulSyncArtwork(url = item.artworkUrl, contentDescription = item.title, fallbackIcon = audioFallbackIcon(item.itemType), modifier = Modifier.fillMaxSize())
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val line = mutedLine(video = false, item.subtitle).let { l -> LocalSpeaker.current?.takeIf { it.ready }?.let { "On ${it.speaker.title} · $l" } ?: l }
                    if (line.isNotBlank()) {
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall,
                            color = SoulSyncColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
                // play/pause, next, stop: 48dp targets that never shrink, the title gives way
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(48.dp).dpadFocusable(CircleShape),
                ) {
                    Box(
                        modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.Black,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                IconButton(onClick = onNext, modifier = Modifier.size(48.dp).dpadFocusable(CircleShape)) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(24.dp))
                }
                IconButton(onClick = onStop, modifier = Modifier.size(48.dp).dpadFocusable(CircleShape)) {
                    Icon(Icons.Default.Stop, contentDescription = "Stop", tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

/** the room the detail pages' top right takes: the clock, and the compact
 *  music player beside it (TvTopRightMiniPlayer's resting width) */
internal val TvHudReserve = 150.dp
internal val TvHudReserveWithMusic = 450.dp

/** the room above a page's title. it was the height of the bar once, when pages went under it: now an empty strip */
internal val PageTop = 14.dp

/** the same corner on a page with no clock: the player at rest and its margin */
internal val TvMiniReserve = 316.dp
