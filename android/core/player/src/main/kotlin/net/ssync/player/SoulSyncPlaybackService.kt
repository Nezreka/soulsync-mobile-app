package net.ssync.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import net.ssync.network.CertPinningOkHttp
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import net.ssync.player.direct.DirectRules
import net.ssync.player.eq.MusicEqualizer
import net.ssync.player.fx.Effects
import net.ssync.player.speakers.SpeakerControls
import net.ssync.player.speakers.Speakers
import net.ssync.player.together.JukeboxAwake
import net.ssync.player.together.ListeningRooms
import net.ssync.player.together.RoomControls
import net.ssync.player.together.roomSong
import net.ssync.storage.KeystoreServerVault
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.sin

/**
 * Shared 512 MB LRU Media3 disk cache for instant gapless playback,
 * 10-track lookahead pre-caching, and seamless dual-deck crossfading.
 */
@UnstableApi
object SoulSyncAudioCache {
    private const val MAX_CACHE_BYTES = 512L * 1024L * 1024L
    @Volatile
    private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache {
        return cache ?: synchronized(this) {
            cache ?: run {
                val dir = File(context.applicationContext.cacheDir, "soulsync_audio_cache")
                SimpleCache(
                    dir,
                    LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
                    StandaloneDatabaseProvider(context.applicationContext),
                ).also { cache = it }
            }
        }
    }
}

/**
 * Background audio playback service powered by AndroidX Media3 (`ExoPlayer` + `MediaSessionService`).
 *
 * Features:
 * - 512 MB Media3 `SimpleCache` + 10-track lookahead pre-fetcher so upcoming tracks are ready on disk
 * - Dual-deck equal-power (cos/sin) crossfade with Smart Album Gapless (auto-disabled for
 *   consecutive tracks from the same album)
 * - Streams FLAC / Opus / MP3 / AAC over the cert-pinned, device-token-authenticated OkHttpClient
 */
private const val ACTION_LIKE = "net.ssync.player.LIKE"
private const val ACTION_SHUFFLE = "net.ssync.player.SHUFFLE"
private const val ACTION_BACK = "net.ssync.player.BACK_15"
private const val ACTION_AHEAD = "net.ssync.player.AHEAD_30"
/** a song plays this long before the ones after it are loaded */
private const val PREFETCH_AFTER_MS = 1_000L

class SoulSyncPlaybackService : androidx.media3.session.MediaLibraryService() {

    private var mediaSession: MediaLibrarySession? = null
    private var jukebox: JukeboxAwake? = null
    /** android auto and other media browsers: the library as folders (CarLibrary) */
    private val car by lazy {
        CarLibrary(applicationContext) { type, id ->
            val profile = runCatching { KeystoreServerVault(applicationContext).load()?.profileId }.getOrNull()
            profile?.let { PlaceBooks.of(applicationContext).of(it).of(type, id) }?.let { net.ssync.player.car.CarPlace((it.positionS * 1000).toLong(), it.kind == "watched") }
        }
    }
    private var places: PlaceKeeper? = null
    @Volatile private var lastSearch: Pair<String, List<MediaItem>>? = null

    /** a row of its own for every song that comes in, whoever sends it */
    private fun List<MediaItem>.withRows(): MutableList<MediaItem> {
        val taken = MusicQueue.shot.value?.items.orEmpty().mapTo(HashSet()) { MusicQueue.rowOf(it) }
        return mapTo(ArrayList(size)) { item -> MusicQueue.withRow(item, taken).also { taken += MusicQueue.rowOf(it) } }
    }

    /** a suspend answer as the future media3 wants, run on the service's scope */
    private fun <T> later(block: suspend () -> T): com.google.common.util.concurrent.ListenableFuture<T> {
        val future = com.google.common.util.concurrent.SettableFuture.create<T>()
        serviceScope.launch {
            runCatching { block() }
                .onSuccess { future.set(it) }
                .onFailure { future.setException(it) }
        }
        return future
    }
    private var fadeOutPlayer: ExoPlayer? = null
    /** a book or a podcast is on. the decks read it from their own thread */
    @Volatile private var spoken = false
    /** songs go past everything here, to a usb dac */
    @Volatile private var straight = false
    /** songs skipped back to back because they wouldn't play (SkipOnError) */
    private var skippedInARow = 0
    /** songs nobody has, passed over back to back (MissingSongs.kt) */
    private var passedInARow = 0
    /** goes on with more songs when the queue runs low (MusicKeeper.kt) */
    private var keeper: MusicKeeper? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var crossfadeMonitorJob: Job? = null
    private var activeFadeJob: Job? = null
    /** how long the second player took to be heard the last time */
    private var deckBeginsMs = 250L
    /** the sound between two songs in smart fades and dj mode (SongMixer.kt) */
    private val mixes = MixDesk()
    private var mixer: SongMixer? = null
    /** how loud each song plays (SongLevels.kt) */
    private val levels = LevelDesk()
    private var levelBook: SongLevelBook? = null
    /** which size each song is streamed in (SongSizes.kt) */
    private var songSizes: SongSizes? = null
    private var prefetchJob: Job? = null
    private val prefetchedKeys = ConcurrentHashMap.newKeySet<String>()
    private var lastCrossfadeMediaId: String? = null
    private var apiClient: okhttp3.Call.Factory? = null
    /** songs liked from the lock screen this run: the button shows it filled */
    private val likedHere = ConcurrentHashMap.newKeySet<String>()

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        SongFiles.open(applicationContext)
        runCatching { getSystemService(android.net.ConnectivityManager::class.java)?.registerDefaultNetworkCallback(networks) }
        // the server key learned from its pinned certificate survives a renewal (KeyPinStore)
        net.ssync.network.KeyPinStore.file = java.io.File(applicationContext.filesDir, "key_pins.txt")

        val httpClient = buildPinnedPlaybackClient()
        apiClient = httpClient
        val upstreamFactory = OkHttpDataSource.Factory(httpClient)
        val audioCache = SoulSyncAudioCache.get(this)
        val cacheDataSourceFactory = CacheDataSource.Factory()
            .setCache(audioCache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        // a downloaded song is a file:// uri, which OkHttp can't open ("Malformed
        // URL"): DefaultDataSource sends files to the file reader and the rest
        // through the pinned, cached http source
        // a song that isn't in the library is found first, then streamed like the rest
        val finder = MissingSongFinder(httpClient)
        val missing = MissingSongResolver(finder)
        val prefs = applicationContext.getSharedPreferences(MusicPrefs.FILE, Context.MODE_PRIVATE)
        val sizes = SongSizes({ SongSize.made(prefs) }, { SongSize.wanted(this, prefs) }, audioCache::hasWhole).also { songSizes = it }
        val playbackDataSourceFactory = DefaultDataSource.Factory(
            this,
            ResolvingDataSource.Factory(cacheDataSourceFactory) { sizes.applied(missing.resolveDataSpec(it), plays = true) },
        )

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // Tap live PCM audio directly from ExoPlayer into AudioSpectrumBus for 60fps FFT visualizers
        // (before the volume: a quiet song dances as much as a loud one)
        val volume = PlayerVolumes.music(this)
        // the equalizer shapes both decks, so a crossfade doesn't jump between
        // an equalized song and a flat one
        val equalizer = MusicEqualizer.of(this)
        // the dials are for songs: nobody reads a book aloud in a hall
        val effects = { if (spoken) Effects.NONE else equalizer.effects }
        val renderersFactory = VolumeRenderers(this, volume, TeeAudioProcessor(AudioSpectrumBus), desk = mixes, levels = levels, equalizer = equalizer::sound, effects = effects, direct = { straight }, listen = AudioSpectrumBus, speakers = true)

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(playbackDataSourceFactory))
            .setLoadControl(SongLoad())
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            // with the screen off the phone slept between two songs, or while one was still loading
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        // Secondary deck used solely for equal-power crossfade tail (no audio focus theft)
        fadeOutPlayer = ExoPlayer.Builder(this, VolumeRenderers(this, volume, levels = levels, equalizer = equalizer::sound, effects = effects, speakers = true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(playbackDataSourceFactory))
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ false)
            .build()

        listOfNotNull(player, fadeOutPlayer).forEach { deck -> serviceScope.launch { VolumeFollower(deck, volume).run() } }

        serviceScope.launch { combine(equalizer.book, equalizer.output) { b, o -> b.straight(o) }.distinctUntilChanged().collect { settle(player) } }

        // first of the listeners: it puts new songs in their place before the others look
        val deck = MusicDeck(player) { keeper }.also { player.addListener(it) }
        // the second: the others ask it whether anybody is listening
        val ahead = MissingSongAhead(player, finder, serviceScope)
        if (resources.getBoolean(R.bool.ss_keeps_last_queue)) {
            MusicQueue.last = LastQueue(
                player,
                QueueShelf(java.io.File(filesDir, QueueShelf.DIR)),
                serviceScope,
                server = { KeystoreServerVault(applicationContext).load() },
                place = car::place,
                woke = {
                    keeper?.woke()
                    MusicQueue.desk?.woke()
                    ahead.woke()
                    triggerLookaheadPrefetch(player, cacheDataSourceFactory, prefs)
                },
            ).also { player.addListener(it) }
        }
        MusicQueue.open(QueueEditor(deck, ::libraryNumber) { it.addedItself() })

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                spoken = mediaItem?.mediaMetadata?.extras?.getString("itemType") in listOf("audiobook", "podcast_episode", "podcast")
                settle(player)
                val at = player.currentMediaItemIndex
                val near = listOf(at, player.previousMediaItemIndex, player.nextMediaItemIndex).filter { it in 0 until player.mediaItemCount }
                sizes.keep(near.mapNotNull { player.getMediaItemAt(it).localConfiguration }.map { it.customCacheKey ?: "${it.uri}" }.toSet())
                triggerLookaheadPrefetch(player, cacheDataSourceFactory, prefs)
            }

            // a song the server won't stream (403: not this profile's to play,
            // 404: its file is gone) or can't be read is skipped, the way
            // plexamp does, instead of the whole queue stopping on it. a run
            // of them in a row stops after a few, so a dead server doesn't spin
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val missing = NobodyHasIt.why(error)
                fun skips(hasNext: Boolean) =
                    if (missing?.sure == true) SkipOnError.passesOver(hasNext, passedInARow, player.mediaItemCount)
                    else SkipOnError.decide(error.errorCode, hasNext, skippedInARow, late = missing != null)
                val next = skips(player.hasNextMediaItem())
                keeper?.stuck = !next && skips(hasNext = true)
                if (next) {
                    if (missing?.sure == true) passedInARow++ else skippedInARow++
                    android.util.Log.w("SoulSyncPlayback", "skipping a song that won't play: ${error.errorCodeName}")
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                }
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = settle(player)

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    MusicEqualizer.look()
                    skippedInARow = 0
                    passedInARow = 0
                }
            }

            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (timeline.isEmpty) volume.newPick()
                triggerLookaheadPrefetch(player, cacheDataSourceFactory, prefs)
            }

            // a pause mid-crossfade pauses all of it: the outgoing deck kept
            // playing for up to 12 seconds under a paused player
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (playWhenReady) return
                activeFadeJob?.cancel()
                activeFadeJob = null
                fadeOutPlayer?.let {
                    it.stop()
                    it.clearMediaItems()
                }
                player.volume = 1f
            }
        })

        places = PlaceKeeper(player, serviceScope, PlaceClient(httpClient), PlaceBooks.of(applicationContext), { KeystoreServerVault(applicationContext).load() }).also {
            player.addListener(it)
            it.follow()
        }
        keeper = MusicKeeper(player, httpClient, serviceScope, prefs, ::homeBase).also { player.addListener(it) }
        player.addListener(ahead)
        mixer = SongMixer(
            mixes,
            serviceScope,
            client = { MusicNextClient(it, httpClient) },
            home = ::homeBase,
            again = { player.seekTo(player.currentPosition) },
            plain = { pair, seconds, rate -> phoneFade(player, playbackDataSourceFactory, pair, seconds, rate) },
        )
        val book = SongLevelBook(
            levels,
            serviceScope,
            prefs,
            kept = applicationContext.getSharedPreferences(SongLevelBook.FILE, Context.MODE_PRIVATE),
            client = { MusicNextClient(it, httpClient) },
            home = ::homeBase,
        ).also { levelBook = it }
        serviceScope.launch { MusicQueue.shot.collect(book::follow) }
        MusicQueue.desk = MusicDj(httpClient, serviceScope, prefs, ::homeBase).also { dj -> serviceScope.launch { dj.follow() } }
        startCrossfadeMonitor(player, prefs)
        countPlays(player)
        ListeningRooms.open(player, serviceScope)
        JukeboxAwake(this, player).let { awake ->
            jukebox = awake
            player.addListener(awake)
            serviceScope.launch { ListeningRooms.room.collect { awake.look() } }
        }
        // the lock screen and the media notification: the song, its artist and its
        // cover. the cover is fetched over the same signed-in, pinned client the
        // music streams on (the stock loader had no token and got nothing), and a
        // tap on the card opens the app
        val artLoader = androidx.media3.session.CacheBitmapLoader(
            // the full cover now (the lock screen fills the screen with it),
            // decoded no bigger than 1024 px: some originals are 3000 px
            androidx.media3.datasource.DataSourceBitmapLoader(
                androidx.media3.datasource.DataSourceBitmapLoader.DEFAULT_EXECUTOR_SERVICE.get(),
                upstreamFactory,
                null,
                1024,
            ),
        )
        val openApp = packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
            android.app.PendingIntent.getActivity(
                this,
                0,
                launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
        // in a listening party the buttons are the room's (RoomControls), with a speaker on some of them are its own
        val controls = SpeakerControls(RoomControls(player), serviceScope, alone = { !ListeningRooms.on })
        Speakers.moved = { back, wait -> elsewhere(player, back, wait) }
        Speakers.pressed = { play, back ->
            if (play) controls.play() else if (player.isPlaying) {
                player.pause()
                player.seekTo((player.currentPosition - back).coerceAtLeast(0))
            }
        }
        mediaSession = MediaLibrarySession.Builder(this, controls, LockScreenActions())
            .setBitmapLoader(artLoader)
            .apply { if (openApp != null) setSessionActivity(openApp) }
            .build()
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                refreshLockScreenButtons()
                pushWidget(withArt = true)
            }
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = refreshLockScreenButtons()
            override fun onIsPlayingChanged(isPlaying: Boolean) = pushWidget(withArt = false)
            override fun onMediaMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) = pushWidget(withArt = true)
        })
        refreshLockScreenButtons()
        pushWidget(withArt = true)
        MusicQueue.last?.run {
            follow()
            back()
        }
    }

    /** the Now Playing widget follows the player: the item, playing or not,
     * and its cover (loaded the way the lock screen loads it) */
    @OptIn(UnstableApi::class)
    private fun pushWidget(withArt: Boolean) {
        val session = mediaSession ?: return
        val player = session.player
        val item = player.currentMediaItem
        val meta = player.mediaMetadata
        val title = meta.title?.toString()
        val subtitle = meta.artist?.toString()
        val key = item?.mediaId
        val playing = player.isPlaying
        NowPlayingWidget.push(applicationContext, key, title, subtitle, playing, null)
        if (!withArt || item == null) return
        val future = runCatching { session.bitmapLoader.loadBitmapFromMetadata(meta) }.getOrNull() ?: return
        future.addListener({
            val art = runCatching { future.get() }.getOrNull() ?: return@addListener
            // still the same item by the time the cover came
            if (mediaSession?.player?.currentMediaItem?.mediaId != key) return@addListener
            NowPlayingWidget.push(applicationContext, key, title, subtitle, mediaSession?.player?.isPlaying == true, art)
        }, java.util.concurrent.Executor { android.os.Handler(android.os.Looper.getMainLooper()).post(it) })
    }

    // ── like and shuffle on the lock screen and the media notification ──

    private val likeCommand = androidx.media3.session.SessionCommand(ACTION_LIKE, android.os.Bundle.EMPTY)
    private val shuffleCommand = androidx.media3.session.SessionCommand(ACTION_SHUFFLE, android.os.Bundle.EMPTY)
    private val backCommand = androidx.media3.session.SessionCommand(ACTION_BACK, android.os.Bundle.EMPTY)
    private val aheadCommand = androidx.media3.session.SessionCommand(ACTION_AHEAD, android.os.Bundle.EMPTY)

    /** the song a heart would like. a friend's has none: its number is another song's here */
    private fun currentSong(): MediaItem? = mediaSession?.player?.currentMediaItem?.takeIf {
        it.mediaMetadata.extras?.getString("itemType") == "track" &&
            net.ssync.network.VisitPaths.friendId(it.localConfiguration?.uri?.toString()) == null
    }

    private fun stepButton(icon: Int, name: String, command: androidx.media3.session.SessionCommand) =
        androidx.media3.session.CommandButton.Builder(icon).setDisplayName(name).setSessionCommand(command).build()

    /** a song: like and shuffle. a book: a step back and ahead. anything else: shuffle only when there's a queue */
    @OptIn(UnstableApi::class)
    private fun refreshLockScreenButtons() {
        val session = mediaSession ?: return
        val player = session.player
        val song = currentSong()
        val buttons = buildList {
            if (song != null) {
                val liked = song.mediaId in likedHere
                add(
                    androidx.media3.session.CommandButton.Builder()
                        .setDisplayName(if (liked) "Liked" else "Like")
                        .setIconResId(if (liked) R.drawable.ic_ss_heart_filled else R.drawable.ic_ss_heart)
                        .setSessionCommand(likeCommand)
                        .build(),
                )
            }
            if (player.currentMediaItem?.isSpoken() == true) {
                add(stepButton(androidx.media3.session.CommandButton.ICON_SKIP_BACK_15, "Back 15 seconds", backCommand))
                add(stepButton(androidx.media3.session.CommandButton.ICON_SKIP_FORWARD_30, "Ahead 30 seconds", aheadCommand))
            } else if (player.mediaItemCount > 1) {
                val on = player.shuffleModeEnabled
                add(
                    androidx.media3.session.CommandButton.Builder()
                        .setDisplayName(if (on) "Shuffle on" else "Shuffle off")
                        .setIconResId(if (on) R.drawable.ic_ss_shuffle_on else R.drawable.ic_ss_shuffle)
                        .setSessionCommand(shuffleCommand)
                        .build(),
                )
            }
        }
        session.setCustomLayout(buttons)
    }

    /** like or unlike the playing song, the way the app's heart does
     * (/api/user-playlists/liked), over the same signed-in client */
    private fun toggleLike() {
        val song = currentSong() ?: return
        val id = song.mediaId
        val trackId = id.toIntOrNull()
        val uri = song.localConfiguration?.uri ?: return
        if (uri.scheme != "http" && uri.scheme != "https") return  // a downloaded file: no server here
        val path = uri.path.orEmpty()
        val base = "${uri.scheme}://${uri.encodedAuthority}" + path.substringBefore("/api/", "")
        val liked = id in likedHere
        if (liked) likedHere.remove(id) else likedHere.add(id)
        refreshLockScreenButtons()
        val payload = org.json.JSONObject().put(
            "tracks",
            org.json.JSONArray().put(
                org.json.JSONObject()
                    .put("title", song.mediaMetadata.title?.toString().orEmpty())
                    .put("artist", song.mediaMetadata.artist?.toString().orEmpty())
                    .apply { if (trackId != null) put("lib2_track_id", trackId) },
            ),
        ).toString()
        val client = apiClient ?: return
        serviceScope.launch(Dispatchers.IO) {
            val ok = runCatching {
                val req = okhttp3.Request.Builder()
                    .url("$base/api/user-playlists/liked" + if (liked) "/remove" else "")
                    .post(okhttp3.RequestBody.create("application/json".toMediaTypeOrNull(), payload))
                    .build()
                client.newCall(req).execute().use { it.isSuccessful }
            }.getOrDefault(false)
            if (!ok) {
                // the server said no: the button goes back
                if (liked) likedHere.add(id) else likedHere.remove(id)
                launch(Dispatchers.Main) { refreshLockScreenButtons() }
            }
        }
    }

    /** the session's callback: like and shuffle on the lock screen, and the
     * library a car browses, searches and plays from */
    private inner class LockScreenActions : MediaLibrarySession.Callback {
        @OptIn(UnstableApi::class)
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(likeCommand)
                .add(shuffleCommand)
                .add(backCommand)
                .add(aheadCommand)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .build()
        }

        // the tv remote's cec pause resumes when paused, see MediaKeys
        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: android.content.Intent,
        ): Boolean = CecPauseResumes.resumes(session, intent)

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: androidx.media3.session.SessionCommand,
            args: android.os.Bundle,
        ): com.google.common.util.concurrent.ListenableFuture<androidx.media3.session.SessionResult> {
            when (customCommand.customAction) {
                ACTION_LIKE -> toggleLike()
                ACTION_SHUFFLE -> session.player.shuffleModeEnabled = !session.player.shuffleModeEnabled
                ACTION_BACK -> session.player.run { seekTo((currentPosition - 15_000L).coerceAtLeast(0L)) }
                // never over the end: the next book isn't what they asked for
                ACTION_AHEAD -> session.player.run { seekTo((currentPosition + 30_000L).coerceAtMost((duration - 1_000L).takeIf { duration > 0 } ?: Long.MAX_VALUE)) }
            }
            return com.google.common.util.concurrent.Futures.immediateFuture(
                androidx.media3.session.SessionResult(androidx.media3.session.SessionResult.RESULT_SUCCESS),
            )
        }

        /** play on the headphones, in the car or on the widget, and the app was closed */
        @OptIn(UnstableApi::class)
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): com.google.common.util.concurrent.ListenableFuture<MediaSession.MediaItemsWithStartPosition> = later {
            MusicQueue.last?.again() ?: run {
                // nothing to go on with: the notification a start has to show goes again
                if (mediaSession.player.mediaItemCount == 0) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                throw UnsupportedOperationException("no queue from the last time")
            }
        }

        // ── the library a car browses (CarLibrary) ──

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: androidx.media3.session.MediaLibraryService.LibraryParams?,
        ): com.google.common.util.concurrent.ListenableFuture<androidx.media3.session.LibraryResult<MediaItem>> =
            com.google.common.util.concurrent.Futures.immediateFuture(
                // the car's "recently played" suggestions at start: there's no
                // such list yet, and the whole menu would show up as one
                if (params?.isRecent == true) {
                    androidx.media3.session.LibraryResult.ofError(androidx.media3.session.SessionError.ERROR_NOT_SUPPORTED)
                } else {
                    androidx.media3.session.LibraryResult.ofItem(car.root(), params)
                },
            )

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: androidx.media3.session.MediaLibraryService.LibraryParams?,
        ): com.google.common.util.concurrent.ListenableFuture<androidx.media3.session.LibraryResult<com.google.common.collect.ImmutableList<MediaItem>>> =
            later {
                androidx.media3.session.LibraryResult.ofItemList(
                    com.google.common.collect.ImmutableList.copyOf(net.ssync.player.car.CarIds.page(car.children(parentId), page, pageSize)),
                    params,
                )
            }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: androidx.media3.session.MediaLibraryService.LibraryParams?,
        ): com.google.common.util.concurrent.ListenableFuture<androidx.media3.session.LibraryResult<Void>> {
            serviceScope.launch {
                val hits = runCatching { car.search(query) }.getOrDefault(emptyList())
                lastSearch = query to hits
                session.notifySearchResultChanged(browser, query, hits.size, params)
            }
            return com.google.common.util.concurrent.Futures.immediateFuture(
                androidx.media3.session.LibraryResult.ofVoid(),
            )
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: androidx.media3.session.MediaLibraryService.LibraryParams?,
        ): com.google.common.util.concurrent.ListenableFuture<androidx.media3.session.LibraryResult<com.google.common.collect.ImmutableList<MediaItem>>> =
            later {
                val hits = lastSearch?.takeIf { it.first == query }?.second ?: car.search(query)
                androidx.media3.session.LibraryResult.ofItemList(
                    com.google.common.collect.ImmutableList.copyOf(net.ssync.player.car.CarIds.page(hits, page, pageSize)), params,
                )
            }

        /** a car (or the assistant) picks an item by id: it becomes its whole
         * queue. the app's own items arrive with their stream already set */
        @OptIn(UnstableApi::class)
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): com.google.common.util.concurrent.ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val picked = mediaItems.singleOrNull()
            if (picked == null || picked.localConfiguration != null) {
                return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
            }
            // "hey google, play soulsync" names nothing: that's a shuffle
            val query = picked.requestMetadata.searchQuery?.trim()?.takeIf { it.isNotEmpty() }
            return later {
                val byId = picked.mediaId.takeIf { it.isNotBlank() }?.let { car.resolve(it) }
                val bySearch = if (byId == null && query != null) {
                    car.asked(net.ssync.player.car.CarSearch.heard(query) { picked.requestMetadata.extras?.getString(it) })
                } else {
                    null
                }
                val pick = byId ?: bySearch ?: car.resolve(net.ssync.player.car.CarIds.SHUFFLE)
                MediaSession.MediaItemsWithStartPosition(pick?.items.orEmpty().withRows(), pick?.start ?: 0, pick?.startMs ?: C.TIME_UNSET)
            }
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): com.google.common.util.concurrent.ListenableFuture<MutableList<MediaItem>> {
            if (mediaItems.all { it.localConfiguration != null }) {
                return com.google.common.util.concurrent.Futures.immediateFuture(mediaItems.withRows())
            }
            return later {
                mediaItems.flatMap { item ->
                    if (item.localConfiguration != null) listOf(item)
                    else car.resolve(item.mediaId)?.let { it.items.drop(it.start).take(1) }.orEmpty()
                }.withRows()
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun triggerLookaheadPrefetch(
        player: ExoPlayer,
        cacheDataSourceFactory: CacheDataSource.Factory,
        prefs: SharedPreferences,
    ) {
        // what it was loading may not be next any more
        prefetchJob?.cancel()
        val count = prefs.getInt("prefetch_count", 10).coerceIn(0, 10)
        if (count <= 0 || player.mediaItemCount == 0 || MusicQueue.resting) return
        // as they'll play: shuffled, the list's neighbours aren't what comes next.
        // only remote audio: a download is here already. and no episodes: ten of
        // them are a gigabyte of somebody's mobile data
        val upcoming = player.placesAhead(count).map(player::getMediaItemAt)
            .filter { it.localConfiguration?.uri?.scheme in setOf("http", "https") && !it.isSpoken() }
        if (upcoming.isEmpty()) return

        prefetchJob = serviceScope.launch(Dispatchers.IO) {
            // someone skipping through songs isn't where they want to be yet
            delay(PREFETCH_AFTER_MS)
            for (item in upcoming) {
                if (!isActive) break
                val uri = item.localConfiguration?.uri ?: continue
                val own = DataSpec.Builder().setUri(uri).setKey(item.localConfiguration?.customCacheKey ?: uri.toString()).build()
                val dataSpec = songSizes?.applied(own, plays = false) ?: own
                val key = dataSpec.key.orEmpty()
                if (!prefetchedKeys.add(key)) continue
                runCatching {
                    val ds = cacheDataSourceFactory.createDataSource()
                    val download = CacheWriter(ds, dataSpec, null, null)
                    stoppable(stop = download::cancel) { download.cache() }
                }.onFailure {
                    prefetchedKeys.remove(key)
                }
            }
        }
    }

    /**
     * songs go into the listening history, as the web player's do (SongListen):
     * nothing heard in the app reached stats, scrobbles or recommendations,
     * only songs played from a download while offline. here and not in the
     * page, so it counts with the screen off and from the car.
     */
    private fun countPlays(player: ExoPlayer) {
        val listen = SongListen()
        val client = SongPlaysClient(apiClient ?: return)
        var playId: Long? = null
        var run = 0
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // the next one, or the same again: a late answer belongs to the one before
                listen.again()
                playId = null
                run++
            }
        })
        serviceScope.launch {
            while (isActive) {
                delay(1_000L)
                if (!player.isPlaying) continue
                val item = player.currentMediaItem ?: continue
                val meta = item.mediaMetadata
                if (meta.extras?.getString("itemType") != "track") continue
                val uri = item.localConfiguration?.uri ?: continue
                val missing = MissingSong.read(uri.toString())
                // thirty seconds of a song isn't a listen
                if (missing != null && MissingSongs.clips.value[item.mediaId] != false) continue
                val durationMs = player.duration.takeIf { it > 0L } ?: 0L
                when (listen.hear("$run:${item.mediaId}", 1_000L, durationMs, playId)) {
                    SongListen.Mark.NONE -> Unit
                    SongListen.Mark.LOGGED -> {
                        val mine = run
                        // the words now: the player may be on the next song when the call goes out
                        val title = meta.title?.toString().orEmpty()
                        val artist = SongPlaysClient.artistOf(meta.artist?.toString())
                        val playlist = meta.extras?.getInt("playlistId", 0)?.takeIf { it > 0 }
                        val mix = meta.extras?.getString(QueueMarks.MIX)?.takeIf { it.isNotBlank() }
                        launch(Dispatchers.IO) {
                            val base = missing?.first ?: SongPlaysClient.baseOf(uri.toString()) ?: homeBase() ?: return@launch
                            val id = client.log(base, item.mediaId.takeIf { missing == null }, title, artist, durationMs, playlist, missing?.second?.album, mix)
                            launch(Dispatchers.Main) { if (run == mine) playId = id }
                        }
                    }
                    SongListen.Mark.COUNTED -> {
                        val id = playId ?: continue
                        launch(Dispatchers.IO) {
                            (missing?.first ?: SongPlaysClient.baseOf(uri.toString()) ?: homeBase())?.let { client.counted(it, id) }
                        }
                    }
                }
            }
        }
    }

    /** whether songs go straight to the dac or not. a song's sound picks its way when it begins, so it begins again where it is */
    private fun settle(player: ExoPlayer) {
        val eq = MusicEqualizer.of(this)
        val want = !Speakers.on && DirectRules.wanted(eq.book.value.straight(eq.output.value), spoken, player.playbackParameters.speed)
        if (want == straight) return
        straight = want
        if (player.playbackState != Player.STATE_BUFFERING && player.playbackState != Player.STATE_READY) return
        player.stop()
        player.prepare()
    }

    /** the sound goes to a speaker now, or comes back from one. [back]: what wasn't heard yet */
    private fun elsewhere(player: ExoPlayer, back: Long, wait: Boolean) {
        if (wait) player.pause()
        player.setHandleAudioBecomingNoisy(!Speakers.on)
        MusicEqualizer.look()
        settle(player)
        if (player.playbackState != Player.STATE_BUFFERING && player.playbackState != Player.STATE_READY) return
        activeFadeJob?.cancel()
        activeFadeJob = null
        fadeOutPlayer?.stop()
        player.volume = 1f
        val at = (player.currentPosition - back).coerceAtLeast(0)
        player.stop()
        player.seekTo(at)
        player.prepare()
    }

    /** a downloaded song names no server: the paired one */
    private suspend fun homeBase(): String? =
        runCatching { KeystoreServerVault(applicationContext).load()?.lastWorkingBaseUrl?.trimEnd('/') }.getOrNull()

    @OptIn(UnstableApi::class)
    private fun startCrossfadeMonitor(player: ExoPlayer, prefs: SharedPreferences) {
        crossfadeMonitorJob?.cancel()
        crossfadeMonitorJob = serviceScope.launch {
            while (isActive) {
                delay(200L)
                val cfSec = prefs.getInt("crossfade_seconds", 4).coerceIn(0, 12)
                val autoMix = AutoMix.read(prefs.getString(AutoMix.PREF, null))
                if (!player.isPlaying) continue
                val curr = player.currentMediaItem ?: continue
                val nextIdx = player.nextMediaItemIndex
                val next = if (nextIdx in 0 until player.mediaItemCount) player.getMediaItemAt(nextIdx) else null

                // a room's songs start for everyone at once, a blend would be ahead of them
                // and one that goes straight to a dac is left as it is, its end too
                val fades = next != null && !straight && !SongEnd.stops && curr.roomSong() == null && CrossfadeRules.fades(
                    now = curr.albumSong(),
                    next = next.albumSong(),
                    repeatOne = player.repeatMode == Player.REPEAT_MODE_ONE,
                    smartGapless = prefs.getBoolean("smart_album_gapless", true),
                )
                val dur = player.duration
                val pos = player.currentPosition
                val mixed = mixer?.watch(
                    now = MusicQueue.rowOf(curr),
                    next = if (player.repeatMode == Player.REPEAT_MODE_ONE) null else next?.let(MusicQueue::rowOf),
                    pair = if (fades) (CrossfadeRules.pair(curr, next!!) ?: CrossfadeRules.rows(curr, next)).let { it.copy(fromDb = levels.dbOf(it.from), toDb = levels.dbOf(it.to)) } else null,
                    mode = autoMix,
                    longest = if (autoMix == AutoMix.SMART && cfSec > 0) cfSec else AutoMix.LONGEST,
                    leftMs = dur - pos,
                    fade = cfSec,
                ) == true
                if (mixed || !fades || cfSec <= 0) continue

                val cfMs = cfSec * 1000L
                if (dur <= cfMs + 2500L) continue
                val remaining = dur - pos
                val fadeKey = MusicQueue.rowOf(curr)
                if (remaining in 400L..cfMs && lastCrossfadeMediaId != fadeKey) {
                    lastCrossfadeMediaId = fadeKey
                    performEqualPowerCrossfade(player, curr, pos, remaining.coerceAtMost(cfMs))
                }
            }
        }
    }

    /** the ordinary fade between the song that plays and the next, mixed here ([PhoneFade]) */
    @OptIn(UnstableApi::class)
    private suspend fun phoneFade(player: ExoPlayer, songs: androidx.media3.datasource.DataSource.Factory, pair: MixPair, seconds: Int, rate: Int): SongMix? {
        val from = player.currentMediaItem?.takeIf { MusicQueue.rowOf(it) == pair.from } ?: return null
        val next = player.nextMediaItemIndex.takeIf { it in 0 until player.mediaItemCount }?.let(player::getMediaItemAt) ?: return null
        if (MusicQueue.rowOf(next) != pair.to || from.localConfiguration == null || next.localConfiguration == null) return null
        val lastS = player.duration.takeIf { it > 0 }?.div(1000.0) ?: return null
        return kotlinx.coroutines.withContext(Dispatchers.IO) { PhoneFade.make(songs, from, next, lastS, seconds, rate, pair.fromDb, pair.toDb) }
    }

    /** what's left for songs the phone couldn't mix, and a jump to a song's last seconds */
    @OptIn(UnstableApi::class)
    private fun performEqualPowerCrossfade(
        primary: ExoPlayer,
        outgoingItem: MediaItem,
        outgoingPosMs: Long,
        fadeDurationMs: Long,
    ) {
        val outDeck = fadeOutPlayer ?: return
        activeFadeJob?.cancel()

        // the second player takes the song over. it needs a moment to begin: it's sent
        // that far ahead, and the first one plays on until it's really there
        val from = outgoingPosMs + deckBeginsMs
        outDeck.stop()
        outDeck.setMediaItem(outgoingItem)
        outDeck.seekTo(from)
        outDeck.volume = 0f
        outDeck.prepare()
        outDeck.playWhenReady = true

        activeFadeJob = serviceScope.launch {
            var waited = 0L
            while (outDeck.currentPosition < from + 20 && waited < 1_500L) {
                delay(10L)
                waited += 10
            }
            if (primary.currentMediaItem?.let(MusicQueue::rowOf) != MusicQueue.rowOf(outgoingItem)) {
                // it's on another song by itself already
                outDeck.stop()
                outDeck.clearMediaItems()
                return@launch
            }
            deckBeginsMs = (deckBeginsMs + primary.currentPosition - outDeck.currentPosition).coerceIn(0L, 1_000L)
            outDeck.volume = 1f
            primary.volume = 0f
            primary.seekToNextMediaItem()
            primary.playWhenReady = true

            val steps = (fadeDurationMs / 50L).coerceAtLeast(8L)
            for (step in 1..steps) {
                if (!isActive) break
                val t = step.toDouble() / steps.toDouble()
                val outGain = cos(t * Math.PI / 2.0).toFloat().coerceIn(0f, 1f)
                val inGain = sin(t * Math.PI / 2.0).toFloat().coerceIn(0f, 1f)
                outDeck.volume = outGain
                primary.volume = inGain
                delay(50L)
            }
            outDeck.stop()
            outDeck.clearMediaItems()
            primary.volume = 1f
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android's 5-second startForegroundService() contract, for a start with
        // nothing loaded (a media button with no queue). with something loaded,
        // Media3 posts the real media notification under the same id (1001): the
        // stand-in posted on every start overwrote it, so the lock screen and the
        // shade said "SoulSync, Playing audio" instead of the song
        if ((mediaSession?.player?.mediaItemCount ?: 0) == 0) ensureForegroundNotification()
        return super.onStartCommand(intent, flags, startId)
    }

    private fun ensureForegroundNotification() {
        runCatching {
            val channelId = "soulsync_media_playback"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                if (nm != null && nm.getNotificationChannel(channelId) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(
                            channelId,
                            "SoulSync Playback",
                            NotificationManager.IMPORTANCE_LOW,
                        ).apply {
                            setShowBadge(false)
                            setSound(null, null)
                        },
                    )
                }
            }
            val notif = Notification.Builder(this, channelId)
                .setContentTitle("SoulSync")
                .setContentText("Playing audio")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setOngoing(false)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(1001, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(1001, notif)
            }
        }
    }

    /** a jukebox keeps its place in the shade while nothing is on: without it android freezes the app, and the next pick isn't heard */
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) =
        super.onUpdateNotification(session, startInForegroundRequired || ListeningRooms.jukebox)

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaSession

    override fun onDestroy() {
        // the widget shows what its play button goes on with. without a queue it offers a shuffle
        runCatching {
            val song = mediaSession?.player?.currentMediaItem.takeIf { MusicQueue.last?.mine == true }
            NowPlayingWidget.push(applicationContext, song?.mediaId, song?.mediaMetadata?.title?.toString(), song?.mediaMetadata?.artist?.toString(), false, null)
        }
        MusicQueue.close()
        ListeningRooms.close()
        jukebox?.end()
        Speakers.moved = null
        Speakers.pressed = null
        Speakers.leave()
        runCatching { getSystemService(android.net.ConnectivityManager::class.java)?.unregisterNetworkCallback(networks) }
        car.release()
        crossfadeMonitorJob?.cancel()
        activeFadeJob?.cancel()
        mixer?.forget()
        prefetchJob?.cancel()
        serviceScope.cancel()
        keeper?.release()
        levelBook?.release()
        keeper = null
        fadeOutPlayer?.release()
        fadeOutPlayer = null
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    /**
     * the playback client, from the pairing in the vault. it was read once
     * when the service started: unpair and pair again (or start unpaired)
     * while the service lived and every stream failed the old pin, or went
     * out with no token. this re-reads the vault now and then and rebuilds
     * the client when the pairing changed.
     */
    private val calls = VaultCallFactory()
    private fun buildPinnedPlaybackClient(): okhttp3.Call.Factory = calls

    /** the wifi came or went. what was found on the network before says nothing about this one */
    private val networks = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) {
            calls.moved()
            car.moved()
            places?.flush()
        }
    }

    private inner class VaultCallFactory : okhttp3.Call.Factory {
        @Volatile private var key: String? = null
        @Volatile private var client: OkHttpClient = OkHttpClient()
        @Volatile private var checkedAt = 0L
        @Volatile private var reach: ServerReach? = null

        fun moved() {
            reach?.moved()
            checkedAt = 0L
        }

        private fun current(): OkHttpClient {
            val now = System.currentTimeMillis()
            if (now - checkedAt < 30_000L && key != null) return client
            checkedAt = now
            val record = runCatching { runBlocking { KeystoreServerVault(applicationContext).load() } }.getOrNull()
            val nextKey = record?.let { "${it.certFingerprintSha256}|${it.deviceToken}|${it.lastWorkingBaseUrl}|${it.candidateAddresses.map { a -> a.url }}" } ?: ""
            if (nextKey != key) {
                client = if (record != null) {
                    val pinned = CertPinningOkHttp.createPinnedClient(
                        expectedCertFingerprintSha256 = record.certFingerprintSha256,
                        deviceTokenProvider = { record.deviceToken },
                    )
                    // a queue made at home goes on in the street
                    pinned.newBuilder().addInterceptor(ServerReach.of(record, pinned).also { reach = it }).build()
                } else {
                    OkHttpClient()
                }
                key = nextKey
            }
            return client
        }

        override fun newCall(request: okhttp3.Request): okhttp3.Call = current().newCall(request)
    }
}
