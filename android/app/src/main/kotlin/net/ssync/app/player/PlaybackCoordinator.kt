package net.ssync.app.player

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.ssync.player.GuideOnAir
import net.ssync.player.MusicApiResult
import net.ssync.player.MusicNextClient
import net.ssync.player.MusicQueue
import net.ssync.player.PlayerApiClient
import net.ssync.player.QueueEditor
import net.ssync.player.QueueMarks
import net.ssync.player.QueueRows
import net.ssync.player.Reply
import net.ssync.player.ResumeRules
import net.ssync.player.ShuffleSpot
import net.ssync.player.SongPlaysClient
import net.ssync.player.StartIntent
import net.ssync.player.StartOverHolds
import net.ssync.player.VideoPlaylistEntry
import net.ssync.player.VideoPrevious
import net.ssync.player.VideoUpNext
import net.ssync.player.playOrder
import net.ssync.player.together.ListeningRooms
import net.ssync.player.together.RoomKeeper
import net.ssync.player.together.RoomWhere
import net.ssync.player.together.roomSong
import net.ssync.network.VisitPaths

data class ActivePlayable(
    val itemType: String,
    val itemId: String,
    val title: String,
    val subtitle: String = "",
    val artworkUrl: String? = null,
    val streamUrl: String,
    val isVideo: Boolean = false,
    val resumePositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val parentId: String? = null,
    val partyId: String? = null,
    /** True when playing from the Live Guide: never save Continue Watching progress; only mark movies watched at >=92%. */
    val isLiveGuide: Boolean = false,
    val channelId: String? = null,
    val channelName: String? = null,
    val channelNumber: Int? = null,
    /** one file of the title ("Play version"); null plays the best one */
    val part: String? = null,
    /** how the play was asked for: resume, start over, or as given */
    val startIntent: StartIntent = StartIntent.AUTO,
    /** the saved point it resumed from on its own, for the "Resumed at" chip; 0 is none */
    val resumedFromMs: Long = 0L,
    /** the playlist it was started from: one set to "don't count plays" keeps it out of history */
    val playlistId: Int? = null,
    /** the daily mix or discover playlist it was started from */
    val mixKey: String? = null,
    /** in the queue on its own: part of a radio, or put there when the music ran out (QueueMarks) */
    val added: String? = null,
    /** one of the DJ's songs: what it was set to, and which way it picked this one */
    val djMode: String? = null,
    val djWay: String? = null,
    /** a shuffle over more songs than the queue holds, and where it goes on */
    val shuffle: ShuffleSpot? = null,
    /** its row in the music queue (QueueRows): the same song queued twice has two */
    val row: String = "",
)

/** a start waiting on the Resume / Start over sheet (Settings > ask to resume) */
data class ResumeAsk(
    val item: ActivePlayable,
    val upcoming: List<ActivePlayable>,
    val audio: Boolean,
    val atMs: Long,
    /** autoplay asking: what was playing (it still is, ended), and it resumes on its own after 10 s */
    val autoplayFrom: ActivePlayable? = null,
)

/**
 * Coordinates unified playback across all SoulSync `/player` media types:
 * - Audio (Music tracks, Podcasts, Audiobooks, Music Channels) via Media3 [MediaController]
 * - Video (Movies, TV Episodes, YouTube, Live Video Guide) via full-screen [VideoPlayerOverlay]
 * - Progress reporting (`PUT /api/player/progress`) and live presence (`POST /api/player/presence`)
 */
@Stable
class PlaybackCoordinator(
    /**
     * the current client. it's replaced when the phone moves between wi-fi
     * and mobile data (another base url) or the profile changes; the
     * coordinator stays, so what's playing doesn't vanish mid-video
     */
    api: PlayerApiClient,
    private val scope: CoroutineScope,
    private val controllerProvider: () -> MediaController?,
    private val castHandler: (suspend (ActivePlayable, List<ActivePlayable>) -> Boolean)? = null,
) {
    var api: PlayerApiClient = api

    /** your own server's client; [api] is a friend's while visiting one */
    var homeApi: PlayerApiClient = api

    /**
     * the server an item plays from. its number names another title anywhere
     * else, so its place, its lyrics and its watched mark go where it came
     * from, also when that's no longer where you are
     */
    fun apiFor(item: ActivePlayable): PlayerApiClient {
        val friend = VisitPaths.friendId(item.streamUrl)
        return when (friend) {
            VisitPaths.friendId(api.baseUrl) -> api
            null -> homeApi
            else -> PlayerApiClient(VisitPaths.base(homeApi.baseUrl, friend), homeApi.pinnedAuthenticatedClient)
        }
    }

    private fun playingApi(): PlayerApiClient = activeItem?.let { apiFor(it) } ?: api

    private fun isFriends(item: ActivePlayable): Boolean = VisitPaths.friendId(item.streamUrl) != null

    var activeItem by mutableStateOf<ActivePlayable?>(null)
        private set
    /** the music queue in the order it plays */
    var queue by mutableStateOf<List<ActivePlayable>>(emptyList())
        private set
    var videoQueue by mutableStateOf<List<ActivePlayable>>(emptyList())
        private set

    /** what played before the video now, oldest first: the player's previous button steps back through it */
    var videoHistory by mutableStateOf<List<ActivePlayable>>(emptyList())
        private set
    var isPlaying by mutableStateOf(false)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var playbackSpeed by mutableFloatStateOf(1.0f)
        private set
    var shuffleEnabled by mutableStateOf(false)
        private set
    var repeatMode by mutableStateOf(androidx.media3.common.Player.REPEAT_MODE_OFF)
        private set
    var showAudioSheet by mutableStateOf(false)
    var showVideoOverlay by mutableStateOf(false)
    var isVideoMinimized by mutableStateOf(false)
    var lyricsText by mutableStateOf<String?>(null)
        private set

    /** Registered by GuideScreen/HomeScreen so VideoPlayerOverlay can surf live channels (CH ▲ / CH ▼). */
    var liveChannelSurfer by mutableStateOf<((currentChannelId: String, delta: Int) -> Unit)?>(null)

    /** Registered by GuideScreen/HomeScreen so a 24/7 Live Guide channel refills its upcoming schedule forever. */
    var liveChannelRefiller by mutableStateOf<((channelId: String) -> List<ActivePlayable>)?>(null)

    fun surfLiveChannel(delta: Int) {
        val currentCh = activeItem?.channelId ?: return
        liveChannelSurfer?.invoke(currentCh, delta)
    }

    /**
     * a downloaded item plays from its file. offline, it also resumes where
     * it was left (the server's position can't be asked) and its play is
     * kept to send when the connection is back
     */
    private fun resolveOffline(item: ActivePlayable): ActivePlayable {
        // a friend's song 12 isn't the song 12 downloaded here
        if (isFriends(item)) return item
        val local = OfflineDownloads.localUri(item.itemType, item.itemId) ?: return item
        val task = OfflineDownloads.task(item.itemType, item.itemId)
        // a start over stays at 0
        val resume = if (item.resumePositionMs <= 0L && item.startIntent != StartIntent.START_OVER && task != null &&
            !task.watched && ResumeRules.resumePointMs((task.positionS * 1000).toLong()) > 0L
        ) {
            (task.positionS * 1000).toLong()
        } else {
            item.resumePositionMs
        }
        return item.copy(streamUrl = local, resumePositionMs = resume)
    }

    private fun isLocalFile(item: ActivePlayable): Boolean = item.streamUrl.startsWith("file:")

    // ── resume and start over (the web player's rules, ResumeRules) ──────────
    /** the profile's "ask to resume or start over" setting; the shell keeps it current */
    var askResume by mutableStateOf(false)

    /** a start waiting on the Resume / Start over sheet */
    var pendingAsk by mutableStateOf<ResumeAsk?>(null)
        private set

    private val holds = StartOverHolds()

    private fun holdKey(item: ActivePlayable) = VisitPaths.itemKey(item.itemType, item.itemId, item.streamUrl)

    /** started over in the player (the chip, the Start over button) from [fromMs] */
    fun noteStartedOver(item: ActivePlayable, fromMs: Long) {
        holds.hold(holdKey(item), fromMs)
    }

    /** Back on the sheet: nothing plays, you stay where you were (same as the web) */
    fun cancelResumeAsk() {
        pendingAsk = null
    }

    /** the sheet's answer */
    fun answerResumeAsk(resume: Boolean) {
        val a = pendingAsk ?: return
        pendingAsk = null
        if (a.autoplayFrom != null) {
            // closed or replaced while it asked: nothing to carry on from
            if (activeItem !== a.autoplayFrom) return
            if (!resume) holds.hold(holdKey(a.item), a.atMs)
            val chosen = a.item.copy(
                startIntent = if (resume) StartIntent.RESUME else StartIntent.START_OVER,
                resumePositionMs = if (resume) a.atMs else 0L,
                resumedFromMs = 0L,
            )
            advanceTo(chosen, listOf(chosen) + a.upcoming)
            return
        }
        begin(a.item.copy(startIntent = if (resume) StartIntent.RESUME else StartIntent.START_OVER), a.upcoming, a.audio, a.atMs)
    }

    /** Start over on the now playing sheet (an audiobook, a podcast episode): a seek to 0, and the hold */
    fun startOverAudio() {
        val item = activeItem ?: return
        if (item.isVideo || item.itemType !in setOf("audiobook", "podcast_episode")) return
        holds.hold(holdKey(item), positionMs)
        seekTo(0L)
    }

    /** a download's own position, when the server can't be asked */
    private fun localResumeMs(item: ActivePlayable): Long {
        if (isFriends(item)) return 0L
        val task = OfflineDownloads.task(item.itemType, item.itemId) ?: return 0L
        return if (task.watched) 0L else ResumeRules.resumePointMs((task.positionS * 1000).toLong())
    }

    private fun startResumable(item: ActivePlayable, upcoming: List<ActivePlayable>, audio: Boolean) {
        pendingAsk = null
        // a position with no intent is an explicit start (a moment, a hand-off): as given
        if (item.startIntent == StartIntent.AUTO && item.resumePositionMs > 0L) {
            launchNow(item, upcoming, audio)
            return
        }
        if (item.resumePositionMs > 0L || item.startIntent == StartIntent.START_OVER) {
            begin(item, upcoming, audio, item.resumePositionMs)
            return
        }
        // the saved position first (briefly; a slow server just starts at the top)
        scope.launch {
            val res = kotlinx.coroutines.withTimeoutOrNull(1_500L) { apiFor(item).fetchProgress(item.itemType, item.itemId) }
            val savedMs = when (res) {
                is MusicApiResult.Success -> res.data?.let { ResumeRules.resumePointMs(it.first, it.second) } ?: 0L
                else -> localResumeMs(item)
            }
            begin(item, upcoming, audio, savedMs)
        }
    }

    private fun begin(item: ActivePlayable, upcoming: List<ActivePlayable>, audio: Boolean, savedMs: Long) {
        val plan = ResumeRules.plan(item.startIntent, savedMs, askResume)
        if (plan.ask) {
            pendingAsk = ResumeAsk(item, upcoming, audio, plan.startMs)
            return
        }
        if (plan.holdUntilMs > 0L) holds.hold(holdKey(item), savedMs)
        launchNow(item.copy(resumePositionMs = plan.startMs, resumedFromMs = plan.chipFromMs), upcoming, audio)
    }

    private fun launchNow(item: ActivePlayable, upcoming: List<ActivePlayable>, audio: Boolean) {
        if (audio) startAudioNow(item, upcoming) else startVideo(item, upcoming)
    }

    /** a play of a downloaded item while offline counts once the server is back */
    private fun notePlayStart(item: ActivePlayable) {
        if (isLocalFile(item) && !OfflineSync.online.value) {
            OfflineSync.queueEvent("play", item.itemType, item.itemId)
        }
    }

    /**
     * save a position (and watched mark) on the server, or keep it for later
     * when the server can't be reached; downloads also remember it locally
     */
    private suspend fun saveOrQueue(
        item: ActivePlayable,
        positionMs: Long,
        durationMs: Long,
        finished: Boolean,
        markWatched: Boolean,
    ) {
        if (item.itemType == "trailer") return
        // started over: nothing is saved (here, on the server, or for continue
        // watching) until it's back to min(P, 2 min). finished always goes
        if (!holds.allows(holdKey(item), positionMs, finished || markWatched)) return
        if (isFriends(item)) {
            // kept by your own server, under the friend's name. the marks, the
            // downloads and the offline queue below know titles here only
            val there = apiFor(item)
            val r = there.saveProgress(
                itemType = item.itemType, itemId = item.itemId, positionSeconds = positionMs / 1000.0,
                durationSeconds = durationMs.takeIf { it > 0 }?.let { it / 1000.0 }, finished = finished, meta = buildProgressMeta(item),
            )
            if (markWatched && r is MusicApiResult.Success) there.markWatched(itemType = item.itemType, itemId = item.itemId)
            ProgressTicks.tick++
            return
        }
        val api = homeApi
        val pos = positionMs / 1000.0
        val dur = durationMs.takeIf { it > 0 }?.let { it / 1000.0 } ?: 0.0
        // watched again since a mark: its new place counts
        if (!finished && !markWatched) net.ssync.player.WatchedMarks.played(item.itemType, item.itemId)
        OfflineSync.noteLocal(item.itemType, item.itemId, pos, dur, markWatched || finished)
        val saved = if (OfflineSync.online.value || !isLocalFile(item)) {
            api.saveProgress(
                itemType = item.itemType,
                itemId = item.itemId,
                positionSeconds = pos,
                durationSeconds = dur.takeIf { it > 0 },
                finished = finished,
                meta = buildProgressMeta(item),
            )
        } else {
            MusicApiResult.Error("offline")
        }
        if (saved is MusicApiResult.Error) {
            if (isLocalFile(item) || !OfflineSync.online.value) OfflineSync.queueEvent("progress", item.itemType, item.itemId, pos, dur)
        }
        // played through and the server has it: maybe ask "rate it?" (the server decides)
        if (finished && saved is MusicApiResult.Success) RatePrompts.finished(api, item)
        if (markWatched) {
            val w = if (saved is MusicApiResult.Success) api.markWatched(itemType = item.itemType, itemId = item.itemId) else saved
            if (w is MusicApiResult.Error && (isLocalFile(item) || !OfflineSync.online.value)) {
                OfflineSync.queueEvent("watched", item.itemType, item.itemId, pos, dur)
            }
        }
        // title pages fetch their resume point again
        ProgressTicks.tick++
    }

    // ── listening together: what's played or queued here goes to the room (ListeningRooms) ──

    /** true: it was for the room, which says what came of it */
    private fun roomTakes(items: List<ActivePlayable>, where: RoomWhere): Boolean {
        if (!ListeningRooms.on) return false
        val songs = items.mapNotNull { s -> s.itemId.toIntOrNull()?.takeIf { s.itemType == "track" && s.inLibrary && !isFriends(s) }?.let { it to s.title } }
        ListeningRooms.tell { add(songs.map { it.first }, where, songs.singleOrNull()?.second ?: AudioQueueEdit.songCount(songs.size)) }
        return true
    }

    /** a film, a book, a cast device: that's not for the room */
    fun leaveRoom() {
        if (!ListeningRooms.on) return
        ListeningRooms.tell { leave() }
        ListeningRooms.line("You left the listening party")
    }

    fun playAudio(item: ActivePlayable, upcoming: List<ActivePlayable> = emptyList()) {
        if (item.itemType == "track" && !item.isLiveGuide) {
            if (roomTakes(listOf(item) + upcoming, RoomWhere.NOW)) return
        } else {
            leaveRoom()
        }
        holds.clear(holdKey(item))
        // an audiobook or a podcast episode picks up where it was left, like a video
        if (item.partyId.isNullOrBlank() && item.itemType in setOf("audiobook", "podcast_episode")) {
            startResumable(item, upcoming, audio = true)
        } else {
            startAudioNow(item, upcoming)
        }
    }

    private fun startAudioNow(item: ActivePlayable, upcoming: List<ActivePlayable>) {
        val resolvedItem = asRow(item)
        val resolvedUpcoming = upcoming.map { asRow(it) }
        showVideoOverlay = false
        isVideoMinimized = false
        activeItem = resolvedItem
        positionMs = resolvedItem.resumePositionMs.coerceAtLeast(0L)
        durationMs = resolvedItem.durationMs.coerceAtLeast(0L)
        queue = listOf(resolvedItem) + resolvedUpcoming
        // until the player has it (on a cast device it never does)
        queueLive = false
        notePlayStart(resolvedItem)
        // an earlier video session's queue mustn't start on the tv when this ends
        videoQueue = emptyList()
        lyricsText = null

        val caster = castHandler
        if (caster != null) {
            scope.launch {
                val handledByCast = caster(item, queue.drop(1))
                if (handledByCast) {
                    controllerProvider()?.pause()
                    audioOnCast = true
                    isPlaying = true
                    reportPresence(item, paused = false)
                    return@launch
                }
                startLocalAudio(resolvedItem)
            }
            return
        }
        startLocalAudio(resolvedItem)
    }

    /** Append a track to the active playback queue (or start playing if nothing is active). */
    /** up next after the video playing now (play on's enqueue); nothing playing: it plays */
    fun queueVideoNext(item: ActivePlayable) {
        val cur = videoQueue.firstOrNull()
        if (cur == null || !(showVideoOverlay || isVideoMinimized)) {
            playVideo(item)
            return
        }
        videoQueue = listOf(cur, item) + videoQueue.drop(1).filterNot { it.itemType == item.itemType && it.itemId == item.itemId }
    }

    fun enqueueAudio(item: ActivePlayable) {
        if (activeItem == null) {
            playAudio(item)
            return
        }
        if (roomTakes(listOf(item), RoomWhere.END) || queueIsAway()) return
        val song = asRow(item)
        queue = queue + song
        controllerProvider()?.addMediaItem(toMediaItem(song))
    }

    /** a song as it goes into the queue: from its download if there is one, on a row of its own */
    private fun asRow(item: ActivePlayable): ActivePlayable = resolveOffline(item).copy(row = QueueRows.next())

    /** songs right after the one playing, in their order (a playlist's play next); nothing playing: they play */
    fun playAudioNext(items: List<ActivePlayable>): Boolean {
        if (items.isEmpty()) return false
        val cur = activeItem
        if (cur == null || cur.isVideo) {
            playAudio(items.first(), items.drop(1))
            return true
        }
        if (roomTakes(items, RoomWhere.NEXT) || queueIsAway()) return false
        val resolved = items.map { asRow(it) }
        val at = AudioQueueEdit.currentIndex(queue, cur)
        queue = AudioQueueEdit.insertAfter(queue, at, resolved)
        controllerProvider()?.let { c ->
            val slot = (c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount)
            // marked: shuffled, or with the next song just starting, that place alone doesn't make it next
            c.addMediaItems(slot, resolved.map { toMediaItem(it, next = true) })
        }
        return true
    }

    /**
     * everything after the song playing becomes [items] (a radio started from
     * it): the song keeps playing, what was queued after it goes. nothing
     * playing, or a video: they play. false: a cast device or a room has the queue
     */
    fun replaceUpNext(items: List<ActivePlayable>): Boolean {
        if (items.isEmpty()) return false
        val cur = activeItem
        if (cur == null || cur.isVideo) {
            playAudio(items.first(), items.drop(1))
            return true
        }
        if (queueOnCast || ListeningRooms.on) return false
        val resolved = items.map { asRow(it) }
        val controller = controllerProvider()
        // it comes in an order of its own: the shuffle of what was there ends
        val shuffled = controller?.shuffleModeEnabled == true
        val at = AudioQueueEdit.currentIndex(queue, cur)
        queue = if (shuffled) listOf(cur) + resolved else AudioQueueEdit.replaceAfter(queue, at, resolved)
        controller?.let { c ->
            if (shuffled) c.shuffleModeEnabled = false
            val playing = c.currentMediaItemIndex
            if (playing >= 0 && playing + 1 < c.mediaItemCount) c.removeMediaItems(playing + 1, c.mediaItemCount)
            // shuffled, the songs before it in the list may never have played
            if (shuffled && playing > 0) c.removeMediaItems(0, playing)
            c.addMediaItems(resolved.map { toMediaItem(it) })
        }
        return true
    }

    /** songs at the end of the queue, in their order (a playlist's add to queue); nothing playing: they play */
    fun enqueueAudio(items: List<ActivePlayable>): Boolean {
        if (items.isEmpty()) return false
        val cur = activeItem
        if (cur == null || cur.isVideo) {
            playAudio(items.first(), items.drop(1))
            return true
        }
        if (roomTakes(items, RoomWhere.END) || queueIsAway()) return false
        val resolved = items.map { asRow(it) }
        queue = queue + resolved
        controllerProvider()?.addMediaItems(resolved.map { toMediaItem(it) })
        return true
    }

    // ── the queue on Now Playing: every change is made on the player itself ──

    /** the cast device's name while it plays the music. the shell keeps these current */
    var castMusicOn by mutableStateOf<String?>(null)
    var castConnected = false

    /** the music plays on a cast device: its queue went along and can't be changed from here */
    val queueOnCast: Boolean get() = castMusicOn != null && (audioOnCast || !isPlaying)

    /** the list on screen is the player's own, so it can be changed */
    private var queueLive by mutableStateOf(false)
    val queueEditable: Boolean get() = queueLive && !queueOnCast && !ListeningRooms.on

    /** why it can't be changed for as long as that lasts. [queueEditable] is also false for the moment the
     *  player needs to hear of a change, and a list that goes away for it loses its place and the focus */
    val queueAway: String? get() = if (queueOnCast || ListeningRooms.on) queueElsewhere else null

    /** why the queue wasn't changed */
    val queueElsewhere: String get() = if (ListeningRooms.on) RoomKeeper.SAME_ORDER else QueueText.onCast(castMusicOn)

    /** a line to show once: a change that couldn't be made */
    var queueNotice by mutableStateOf<String?>(null)

    private fun queueIsAway(): Boolean {
        val away = queueOnCast
        if (away) queueNotice = QueueText.onCast(castMusicOn)
        return away
    }

    /** false: there was nothing to change */
    fun editQueue(change: QueueEditor<MediaItem>.() -> Boolean): Boolean {
        if (!queueEditable || MusicQueue.editor?.change() != true) return false
        MusicQueue.shot.value?.let { followShot(it) }
        return true
    }

    /** plays a song of the queue; the others keep their places */
    fun playFromQueue(row: String) {
        val at = queue.indexOfFirst { it.row == row }
        val item = queue.getOrNull(at) ?: return
        val controller = controllerProvider()
        if (ListeningRooms.on) {
            val song = MusicQueue.shot.value?.items?.firstOrNull { MusicQueue.rowOf(it) == row }?.roomSong() ?: return
            ListeningRooms.tell { jump(song) }
            return
        }
        val place = controller?.let { c -> (0 until c.mediaItemCount).firstOrNull { MusicQueue.rowOf(c.getMediaItemAt(it)) == row } }
        // a book or a podcast resumes where it was left, and a cast device gets the queue from there
        if (controller == null || place == null || !queueEditable || castConnected || item.itemType != "track") {
            playAudio(item, queue.drop(at + 1))
            return
        }
        controller.seekToDefaultPosition(place)
        if (controller.playbackState == androidx.media3.common.Player.STATE_IDLE) controller.prepare()
        controller.play()
    }

    /** the server is asked for an order */
    var orderingQueue by mutableStateOf(false)
        private set

    internal fun orderQueueBySound(done: (QueueText.Ordered) -> Unit) {
        if (orderingQueue || !queueEditable) return
        val ask = MusicQueue.editor?.soundAsk() ?: return done(QueueText.Ordered.NOT_ENOUGH)
        orderingQueue = true
        scope.launch {
            val reply = MusicNextClient(homeApi.baseUrl, homeApi.pinnedAuthenticatedClient).flow(ask.songs, ask.now)
            orderingQueue = false
            done(
                when {
                    reply !is Reply.Ok -> QueueText.Ordered.FAILED
                    editQueue { arrange(ask, reply.data) } -> QueueText.Ordered.DONE
                    else -> QueueText.Ordered.SAME
                },
            )
        }
    }

    private var seenShot: net.ssync.player.QueueShot? = null

    private fun followShot(shot: net.ssync.player.QueueShot) {
        seenShot = shot
        queueLive = true
        AudioQueueEdit.mirror(queue, shot.items.map(MusicQueue::rowOf)) { fromMediaItem(shot.items[it]) }?.let { queue = it }
    }

    /** the player's own list is the queue: the service adds songs to it and lets old ones go */
    private fun followQueue(controller: MediaController) {
        val shot = MusicQueue.shot.value
        val row = MusicQueue.rowOf(controller.currentMediaItem)
        // the player hears of a new queue or a new song a moment after the controller here
        if (shot != null && shot.items.size == controller.mediaItemCount && shot.items.any { MusicQueue.rowOf(it) == row }) {
            followShot(shot)
            return
        }
        queueLive = false
        val items = controller.playOrder().map(controller::getMediaItemAt)
        AudioQueueEdit.mirror(queue, items.map(MusicQueue::rowOf), ordered = false) { fromMediaItem(items[it]) }?.let { queue = it }
    }

    /** the queue's own entry for what the player plays */
    private fun entryOf(media: MediaItem): ActivePlayable {
        val row = MusicQueue.rowOf(media)
        return queue.firstOrNull { if (row.isEmpty()) it.itemId == media.mediaId else it.row == row } ?: fromMediaItem(media)
    }

    private fun plays(item: ActivePlayable, media: MediaItem): Boolean {
        val row = MusicQueue.rowOf(media)
        return if (row.isEmpty() || item.row.isEmpty()) item.itemId == media.mediaId else item.row == row
    }

    private fun startLocalAudio(item: ActivePlayable) {
        audioOnCast = false
        net.ssync.player.PlayerVolumes.newMusic()
        val controller = controllerProvider()
        if (controller != null) {
            val mediaItems = queue.map { toMediaItem(it) }
            controller.setMediaItems(mediaItems, 0, item.resumePositionMs)
            controller.setPlaybackSpeed(playbackSpeed)
            controller.prepare()
            controller.play()
            isPlaying = true
        }

        if (item.itemType == "track" && item.inLibrary) {
            scope.launch {
                val res = apiFor(item).fetchTrackLyrics(item.itemId)
                if (res is MusicApiResult.Success) {
                    lyricsText = res.data
                }
            }
        }
        reportPresence(item, paused = false)
    }

    /**
     * play a video, from where it was left when nothing says otherwise: the
     * saved position is looked up first (briefly; a slow server just starts at
     * the top), the way the web player does. pressing play on an episode card
     * always started at 0:00.
     */
    fun playVideo(item: ActivePlayable, upcoming: List<ActivePlayable> = emptyList()) {
        leaveRoom()
        // a fresh pick starts a fresh run: previous won't step back into the last one
        videoHistory = emptyList()
        holds.clear(holdKey(item))
        // a watch party and the live guide keep their own start rules
        if (!item.partyId.isNullOrBlank() || item.isLiveGuide ||
            item.itemType !in setOf("movie", "episode", "youtube", "home")
        ) {
            startVideo(item, upcoming)
            return
        }
        startResumable(item, upcoming, audio = false)
    }

    private fun startVideo(item: ActivePlayable, upcoming: List<ActivePlayable>) {
        // Pause background audio when starting video
        controllerProvider()?.pause()
        showAudioSheet = false
        isVideoMinimized = false
        // someone picked this: no question pending, the count starts over
        stillWatching = false
        autoRun = 0
        val videoItem = resolveOffline(item).copy(isVideo = true)
        val resolvedUpcoming = upcoming.map { resolveOffline(it).copy(isVideo = true) }
        notePlayStart(videoItem)
        videoQueue = listOf(videoItem) + resolvedUpcoming
        activeItem = videoItem
        positionMs = videoItem.resumePositionMs.coerceAtLeast(0L)
        durationMs = videoItem.durationMs.coerceAtLeast(0L)
        val caster = castHandler
        // one episode, movie or youtube video played on its own: the server
        // says what follows (next episodes, the collection, the channel's next
        // video). a picked queue or the guide keeps its own
        if (VideoUpNext.follows(videoItem.itemType, videoItem.isLiveGuide, resolvedUpcoming.size)) {
            followWithUpNext(videoItem.itemType, videoItem.itemId)
        }
        if (caster != null) {
            scope.launch {
                val handledByCast = caster(videoItem, resolvedUpcoming)
                if (handledByCast) {
                    showVideoOverlay = false
                    isPlaying = true
                    reportPresence(videoItem, paused = false, overridePositionMs = positionMs, overrideDurationMs = durationMs)
                    return@launch
                }
                showVideoOverlay = true
                isPlaying = true
                reportPresence(videoItem, paused = false, overridePositionMs = positionMs, overrideDurationMs = durationMs)
            }
            return
        }
        showVideoOverlay = true
        isPlaying = true
        reportPresence(videoItem, paused = false, overridePositionMs = positionMs, overrideDurationMs = durationMs)
    }

    /** queue what /api/player/up-next says comes after this one, if it's still the one playing */
    private fun followWithUpNext(expectedType: String, expectedId: String) {
        scope.launch {
            val res = playingApi().fetchUpNext(expectedType, expectedId)
            if (res !is MusicApiResult.Success || res.data.items.isEmpty()) return@launch
            val cur = activeItem ?: return@launch
            if (cur.itemType != expectedType || cur.itemId != expectedId || videoQueue.size != 1) return@launch
            videoQueue = listOf(cur) + res.data.items.map { upNextPlayable(it) }
        }
    }

    private fun upNextPlayable(entry: VideoPlaylistEntry): ActivePlayable {
        // relative server art, or a youtube thumbnail (the expiring A/B ones fixed up)
        val api = playingApi()
        val art = api.artwork.resolve(entry.artwork)
            ?: api.artwork.forItem(entry.itemType, entry.itemId, parentId = entry.parentId)
        return resolveOffline(
            ActivePlayable(
                itemType = entry.itemType,
                itemId = entry.itemId,
                title = entry.title.ifBlank { "Untitled" },
                subtitle = entry.subtitle,
                artworkUrl = art,
                streamUrl = api.streamUrl(entry.itemType, entry.itemId),
                isVideo = true,
                durationMs = (entry.durationS * 1000.0).toLong().coerceAtLeast(0L),
                parentId = entry.parentId,
            ),
        ).copy(isVideo = true)
    }

    /**
     * Called when Chromecast's native media queue advances on its own to the next
     * queued item on the TV. Keeps activeItem, videoQueue, and Live Presence in sync
     * without interrupting Chromecast playback.
     */
    fun syncCastAdvancedTo(title: String?, key: String? = null) {
        activeItem?.takeIf { audioOnCast && !it.isVideo }?.let {
            followCastSong(it, key)
            return
        }
        if (videoQueue.size <= 1) return
        val finished = activeItem
        if (finished != null && finished.isLiveGuide && finished.itemType == "movie") {
            scope.launch {
                apiFor(finished).markWatched(itemType = "movie", itemId = finished.itemId)
            }
        }
        // the item's own key first; a title only for media cast before keys
        val byKey = key?.let { k -> videoQueue.indexOfFirst { "${it.itemType}:${it.itemId}" == k }.takeIf { it > 0 } }
        val idx = byKey ?: if (!title.isNullOrBlank()) {
            videoQueue.indexOfFirst { it.title.equals(title, ignoreCase = true) }.takeIf { it > 0 } ?: 1
        } else {
            1
        }
        val remaining = videoQueue.drop(idx)
        if (remaining.isEmpty()) return
        val next = remaining.first().copy(resumePositionMs = 0L)
        rememberPlayed(activeItem)
        videoQueue = remaining
        activeItem = next
        positionMs = 0L
        durationMs = next.durationMs.coerceAtLeast(0L)
        isPlaying = true
        reportPresence(next, paused = false, overridePositionMs = 0L, overrideDurationMs = durationMs)
    }

    private fun followCastSong(from: ActivePlayable, key: String?) {
        val next = MusicCast.playing(queue, from, key) ?: return
        activeItem = next
        positionMs = 0L
        durationMs = next.durationMs.coerceAtLeast(0L)
        lyricsText = null
        reportPresence(next, paused = false, overridePositionMs = 0L, overrideDurationMs = durationMs)
        if (next.itemType != "track") return
        scope.launch {
            val res = apiFor(next).fetchTrackLyrics(next.itemId)
            if (res is MusicApiResult.Success && activeItem === next) lyricsText = res.data
        }
    }

    /** what goes along when the item playing moves to a cast device */
    fun castUpcoming(): List<ActivePlayable> {
        val item = activeItem
        return if (item != null && !item.isVideo) MusicCast.rest(queue, item) else videoQueue.drop(1)
    }

    /** what the cast device plays after [key], the one it's on */
    fun castNext(key: String?): ActivePlayable? {
        val item = activeItem
        return if (item != null && !item.isVideo) MusicCast.next(queue, item, key) else videoQueue.getOrNull(1)
    }

    /** music that was started on a cast device stopped there: this phone has it, paused at the same spot */
    fun musicBackFromCast(atMs: Long) {
        if (!audioOnCast) return
        audioOnCast = false
        val item = activeItem?.takeIf { !it.isVideo } ?: return
        val controller = controllerProvider() ?: return
        isPlaying = false
        positionMs = atMs
        controller.pause()
        controller.setMediaItems(queue.map { toMediaItem(it) }, AudioQueueEdit.currentIndex(queue, item).coerceAtLeast(0), atMs)
        controller.prepare()
    }

    /** Hide the local video overlay when handing off playback to Chromecast while keeping activeItem & videoQueue intact. */
    fun hideLocalVideoForCast() {
        handingOffToCast = true
        showVideoOverlay = false
        isVideoMinimized = false
    }

    /** the local overlay is closing because the tv took over: keep the queue */
    private var handingOffToCast = false

    /** Advance to the next queued video (e.g., next scheduled program on a Live Guide channel). */
    /** videos played on by themselves since anyone touched anything (web: the engine's autoRun) */
    private var autoRun = 0

    /** "are you still watching?" is up: the next one waits for an answer */
    var stillWatching by mutableStateOf(false)
        private set

    /** the last key or touch on the video (elapsedRealtime): an ended video's way back waits for none */
    var lastActivityMs by mutableLongStateOf(0L)
        private set

    /** an ended video with nothing next, waiting to go back to its page (VideoEndReturn) */
    data class EndWait(val itemKey: String, val atMs: Long)
    var endWait by mutableStateOf<EndWait?>(null)

    fun endWaitKey(item: ActivePlayable): String = "${item.itemType}:${item.itemId}:${item.streamUrl}"

    /** the overlay's ended frame: [atMs] 0 is playing again (the wait goes) */
    fun noteEndWait(item: ActivePlayable, atMs: Long) {
        endWait = if (atMs > 0L) EndWait(endWaitKey(item), atMs) else endWait?.takeIf { it.itemKey != endWaitKey(item) }
    }

    /** someone pressed, tapped or moved: they're still there */
    fun noteActivity() {
        autoRun = 0
        lastActivityMs = android.os.SystemClock.elapsedRealtime()
    }

    /**
     * the overlay's video played to its end with autoplay on: on to the next
     * one, unless a run of them nobody touched asks first. the guide and the
     * end of a queue go on as they always did.
     */
    fun playedToEnd(stillWatchingAfter: Int) {
        val cur = activeItem
        if (cur == null || cur.isLiveGuide || videoQueue.size <= 1) {
            playNextVideo()
            return
        }
        if (VideoUpNext.asksStillWatching(autoRun, stillWatchingAfter)) {
            stillWatching = true
            return
        }
        autoRun++
        playNextVideo(auto = true)
    }

    /** the answer: yes, play the next one */
    fun keepWatching() {
        playNextVideo()
    }

    /**
     * [auto]: it played on by itself (counts toward "still watching?").
     * [autoplay]: false for a person's own Next, whose resume ask waits for them
     */
    fun playNextVideo(auto: Boolean = false, autoplay: Boolean = true): Boolean {
        val finished = activeItem
        // a guide channel moves on by its clock, not its queue: what's on now,
        // at its minute (GuideOnAir). the queue it was tuned with is the
        // fallback when the server can't say
        if (finished != null && finished.isLiveGuide && finished.isVideo &&
            finished.itemType != "live_tv" && !finished.channelId.isNullOrBlank()
        ) {
            stillWatching = false
            if (!auto) autoRun = 0
            if (finished.itemType == "movie") {
                scope.launch { apiFor(finished).markWatched(itemType = "movie", itemId = finished.itemId) }
            }
            val channelId = finished.channelId!!
            scope.launch {
                val nowSec = System.currentTimeMillis() / 1000L
                val programs = ServerGuide.channelPrograms(api, channelId, nowSec - 60L, nowSec + 6L * 3_600L)
                // closed or moved on while it asked
                if (activeItem !== finished) return@launch
                val slots = programs.orEmpty().map { GuideOnAir.Slot(it.startEpochSec, it.endEpochSec, it.itemType, it.itemId) }
                val pick = GuideOnAir.next(slots, System.currentTimeMillis() / 1000L, finished.itemType, finished.itemId)
                if (programs == null || pick == null) {
                    playNextVideoFromQueue(auto, autoplay, markMovie = false)
                    return@launch
                }
                val upcoming = programs.drop(pick.index).take(18).mapIndexed { i, p ->
                    resolveOffline(
                        finished.copy(
                            itemType = p.itemType,
                            itemId = p.itemId,
                            title = p.title,
                            subtitle = if (p.itemType == "commercial") {
                                "Commercial Break · CH ${finished.channelNumber ?: ""} ${finished.channelName.orEmpty()}".trim()
                            } else {
                                "CH ${finished.channelNumber ?: ""} · ${finished.channelName.orEmpty()}"
                            },
                            artworkUrl = p.artworkUrl,
                            streamUrl = playingApi().streamUrl(p.itemType, p.itemId),
                            resumePositionMs = if (i == 0) pick.offsetSec * 1000L else 0L,
                            durationMs = ((p.endEpochSec - p.startEpochSec).coerceAtLeast(0L)) * 1000L,
                            parentId = null,
                            part = null,
                            startIntent = StartIntent.AUTO,
                            resumedFromMs = 0L,
                        ),
                    ).copy(isVideo = true)
                }
                holds.clear(holdKey(upcoming.first()))
                advanceTo(upcoming.first(), upcoming)
            }
            return true
        }
        return playNextVideoFromQueue(auto, autoplay, markMovie = true)
    }

    private fun playNextVideoFromQueue(auto: Boolean, autoplay: Boolean, markMovie: Boolean): Boolean {
        stillWatching = false
        // a person picked the next one: the count starts over
        if (!auto) autoRun = 0
        val finished = activeItem
        if (markMovie && finished != null && finished.isLiveGuide && finished.itemType == "movie") {
            scope.launch {
                apiFor(finished).markWatched(itemType = "movie", itemId = finished.itemId)
            }
        }
        val remaining = videoQueue.drop(1)
        // a live guide channel ran out of queue: its next hours are scheduled
        // off the main thread (the refill builds the whole guide: on the main
        // thread it froze the tv at the program change), then this goes on
        val refill = liveChannelRefiller
        if (remaining.isEmpty() && finished != null && finished.isLiveGuide && !finished.channelId.isNullOrBlank() && refill != null) {
            val channelId = finished.channelId!!
            scope.launch {
                val refilled = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    refill(channelId).map { resolveOffline(it).copy(isVideo = true) }
                }
                // closed or moved on while it scheduled
                if (activeItem !== finished || refilled.isEmpty()) return@launch
                videoQueue = listOf(finished) + refilled
                playNextVideoFromQueue(auto, autoplay, markMovie = false)
            }
            return true
        }
        if (remaining.isEmpty()) return false
        val next = remaining.first().copy(resumePositionMs = 0L, startIntent = StartIntent.AUTO, resumedFromMs = 0L)
        // on to the next one: the one before may be played through (the server
        // knows from its saved position and only then says ask). a last one
        // closes the player instead, and that save asks
        if (finished != null && !finished.isLiveGuide) {
            scope.launch {
                kotlinx.coroutines.delay(1_500L)
                RatePrompts.finished(api, finished)
            }
        }
        // keep a Live Guide queue topped up. rebuilding every channel is heavy:
        // it runs off the main thread (it janked or stalled the tv at each
        // program change) and lands on the queue when it's done
        if (remaining.size <= 3 && next.isLiveGuide && !next.channelId.isNullOrBlank() && refill != null) {
            val channelId = next.channelId!!
            scope.launch {
                val extra = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    refill(channelId).map { resolveOffline(it).copy(isVideo = true) }
                }
                if (activeItem?.channelId != channelId) return@launch
                val have = videoQueue
                val add = extra.filter { cand -> have.none { it.itemType == cand.itemType && it.itemId == cand.itemId } }
                if (add.isNotEmpty()) videoQueue = have + add
            }
        }
        holds.clear(holdKey(next))
        // autoplay into something partway through resumes it, with the chip,
        // like the web. the lookup gets 1.5 s (ResumeRules.savedPointOrZero),
        // then it starts at 0: a slow server never holds up the next episode.
        // the guide and parties keep their own rules
        val resumable = !next.isLiveGuide && next.partyId.isNullOrBlank() && finished?.partyId.isNullOrBlank() &&
            next.itemType in setOf("movie", "episode", "youtube", "home")
        if (!resumable || finished == null) {
            advanceTo(next, remaining)
            return true
        }
        scope.launch {
            val savedMs = ResumeRules.savedPointOrZero {
                (apiFor(next).fetchProgress(next.itemType, next.itemId) as? MusicApiResult.Success)?.data
                    ?: localResumeMs(next).takeIf { it > 0L }?.let { it / 1000.0 to false }
            }
            // closed or replaced while it looked
            if (activeItem !== finished) return@launch
            val plan = ResumeRules.plan(StartIntent.SAVED, savedMs, askResume)
            if (plan.ask) {
                val ask = ResumeAsk(next, remaining.drop(1), audio = false, atMs = plan.startMs, autoplayFrom = finished)
                pendingAsk = ask
                // a person's own Next waits for them; autoplay never stalls
                ResumeRules.askTimeoutMs(autoplay)?.let { kotlinx.coroutines.delay(it) } ?: return@launch
                if (pendingAsk === ask) answerResumeAsk(resume = true)
                return@launch
            }
            val ready = next.copy(startIntent = StartIntent.SAVED, resumePositionMs = plan.startMs, resumedFromMs = plan.chipFromMs)
            advanceTo(ready, listOf(ready) + remaining.drop(1))
        }
        return true
    }

    /** the queue moves on to [next] (the head of [remaining]) on this screen or the tv */
    private fun advanceTo(next: ActivePlayable, remaining: List<ActivePlayable>) {
        rememberPlayed(activeItem)
        videoQueue = remaining
        activeItem = next
        positionMs = next.resumePositionMs.coerceAtLeast(0L)
        durationMs = next.durationMs.coerceAtLeast(0L)
        isPlaying = true
        val at = positionMs
        val caster = castHandler
        if (caster != null) {
            scope.launch {
                val handledByCast = caster(next, remaining.drop(1))
                if (handledByCast) {
                    showVideoOverlay = false
                }
                reportPresence(next, paused = false, overridePositionMs = at, overrideDurationMs = durationMs)
            }
        } else {
            reportPresence(next, paused = false, overridePositionMs = at, overrideDurationMs = durationMs)
        }
    }

    /** a video moved on from joins the history (not the guide or a party: those have no previous) */
    private fun rememberPlayed(played: ActivePlayable?) {
        if (played == null || !played.isVideo || played.isLiveGuide || !played.partyId.isNullOrBlank()) return
        videoHistory = VideoPrevious.pushed(
            videoHistory.filterNot { it.itemType == played.itemType && it.itemId == played.itemId },
            played,
        )
    }

    /** previous has somewhere to go: something played before, or an episode's show to look in */
    fun hasPreviousVideo(item: ActivePlayable?): Boolean {
        if (item == null || item.isLiveGuide || !item.partyId.isNullOrBlank()) return false
        return videoHistory.isNotEmpty() || item.itemType == "episode"
    }

    /**
     * the one before: back through what played this run, or for an episode
     * played on its own, the owned episode before it in the show. the one
     * playing now goes back to the front of up next. false when there's none.
     */
    fun playPreviousVideo(): Boolean {
        val cur = activeItem ?: return false
        if (!hasPreviousVideo(cur)) return false
        stillWatching = false
        autoRun = 0
        val prev = videoHistory.lastOrNull()
        if (prev != null) {
            videoHistory = videoHistory.dropLast(1)
            goBackTo(prev, cur)
            return true
        }
        val episodeId = cur.itemId.toIntOrNull() ?: return false
        scope.launch {
            val api = apiFor(cur)
            val ctx = (api.fetchEpisodeContext(episodeId) as? MusicApiResult.Success)?.data ?: return@launch
            val show = (api.fetchShowDetail(ctx.showId) as? MusicApiResult.Success)?.data ?: return@launch
            val before = VideoPrevious.episodeBefore(
                VideoPrevious.ownedEpisodes(show),
                ctx.seasonNumber ?: return@launch,
                ctx.episodeNumber ?: return@launch,
            ) ?: return@launch
            // moved on or closed while it looked
            if (activeItem !== cur) return@launch
            val ep = show.seasons.firstOrNull { it.seasonNumber == before.season }
                ?.episodes?.firstOrNull { it.id == before.id }
            val entry = VideoPlaylistEntry(
                itemType = "episode",
                itemId = before.id.toString(),
                title = show.title,
                subtitle = "S${before.season} E${before.episode}" + (ep?.title?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                artwork = "/api/video/poster/show/${show.id}",
                durationS = ((ep?.runtimeMinutes ?: 0) * 60).toDouble(),
                parentId = show.id.toString(),
            )
            goBackTo(upNextPlayable(entry), cur)
        }
        return true
    }

    /** start [prev] with [cur] and the rest of up next after it, keeping the history */
    private fun goBackTo(prev: ActivePlayable, cur: ActivePlayable) {
        val upcoming = listOf(cur.copy(resumePositionMs = 0L, resumedFromMs = 0L)) + videoQueue.drop(1)
        val start = prev.copy(resumePositionMs = 0L, startIntent = StartIntent.SAVED, resumedFromMs = 0L)
        holds.clear(holdKey(start))
        startResumable(start, upcoming, audio = false)
    }

    private fun toRelativeArtwork(url: String?, item: ActivePlayable): String? {
        val raw = url?.trim().takeIf { !it.isNullOrBlank() } ?: return null
        if (raw.startsWith("file://", ignoreCase = true) || raw.startsWith("content://", ignoreCase = true)) {
            return null
        }
        val base = apiFor(item).baseUrl.trimEnd('/')
        if (raw.startsWith(base, ignoreCase = true)) {
            val rel = raw.substring(base.length)
            if (rel.startsWith("/")) return rel
        }
        return raw
    }

    private fun buildProgressMeta(item: ActivePlayable): net.ssync.player.ProgressMeta {
        val href = PlayerLinks.progressHref(item.itemType, item.itemId, item.parentId)
        val relArt = toRelativeArtwork(item.artworkUrl, item)
        return net.ssync.player.ProgressMeta(
            title = item.title.takeIf { it.isNotBlank() },
            subtitle = item.subtitle.takeIf { it.isNotBlank() },
            artwork = relArt,
            backdrop = relArt,
            href = href,
            parentId = PlayerLinks.progressParentId(item.itemType, item.parentId),
        )
    }

    fun minimizeVideo(currentPositionMs: Long, currentDurationMs: Long) {
        val current = activeItem ?: return
        if (!current.isVideo) return
        positionMs = currentPositionMs.coerceAtLeast(0L)
        if (currentDurationMs > 0L) durationMs = currentDurationMs
        showVideoOverlay = false
        isVideoMinimized = true
    }

    fun expandVideo() {
        val current = activeItem ?: return
        if (!current.isVideo) return
        isVideoMinimized = false
        showVideoOverlay = true
    }

    fun detachWatchParty() {
        val current = activeItem ?: return
        if (current.partyId != null) {
            activeItem = current.copy(partyId = null)
        }
    }

    /**
     * the overlay for [closed] went away. its position is saved under [closed],
     * never under whatever is active now: the overlay also goes when the next
     * program, a channel surf or a new video replaces it, and reading
     * activeItem then closed the new one and saved the old position on it.
     * the player only shuts when [closed] is still what's active (the person
     * closed it), and never on a hand-off to cast.
     */
    /** a video's position while it plays: saved like a close (offline it waits), never marked finished here */
    fun saveVideoProgress(item: ActivePlayable, positionMs: Long, durationMs: Long) {
        if (item.isLiveGuide || item.itemType == "trailer") return
        scope.launch {
            saveOrQueue(item, positionMs, durationMs, finished = false, markWatched = false)
        }
    }

    /**
     * [save] false: only the session ends here (the player goes, the party and
     * presence let go). the ended video's way back closes like this, and the
     * overlay's dispose then makes the one save, with the real end position
     */
    fun closeVideo(closed: ActivePlayable, lastPositionMs: Long, totalDurationMs: Long, save: Boolean = true) {
        stillWatching = false
        endWait = null
        val current = closed
        val stillActive = activeItem?.let { it.itemId == closed.itemId && it.streamUrl == closed.streamUrl } == true
        val toCast = handingOffToCast
        handingOffToCast = false
        if (stillActive && !toCast) {
            showVideoOverlay = false
            isVideoMinimized = false
            isPlaying = false
            activeItem = null
            videoQueue = emptyList()
            videoHistory = emptyList()
        }
        run {
            scope.launch {
                // a hand-off to the next item (or the tv) isn't leaving the party
                if (stillActive && !toCast && !current.partyId.isNullOrBlank()) {
                    api.leaveWatchParty(current.partyId)
                }
                val reachedCredits = totalDurationMs > 0 && lastPositionMs >= (totalDurationMs * 0.92)
                if (!save) {
                    // the overlay's dispose saves it (closeVideo again, with its real position)
                } else if (current.isLiveGuide) {
                    // Guide playback never appears in Continue Watching; only tracks watched state for movies.
                    if (reachedCredits && current.itemType == "movie") {
                        apiFor(current).markWatched(itemType = "movie", itemId = current.itemId)
                    }
                } else {
                    saveOrQueue(
                        item = current,
                        positionMs = lastPositionMs,
                        durationMs = totalDurationMs,
                        finished = reachedCredits,
                        markWatched = reachedCredits && (current.itemType == "movie" || current.itemType == "episode" || current.itemType == "youtube" || current.itemType == "home"),
                    )
                }
                if (stillActive && !toCast) homeApi.clearPresence()
            }
        }
    }

    // ── the sleep timer: here, not in the now playing sheet, so closing the
    // sheet (or the screen going off) doesn't cancel it ────────────────────
    /** when it stops, epoch ms; 0 is off */
    var sleepEndsAtMs by mutableStateOf(0L)
        private set
    /** stop when the song or episode playing now ends */
    var sleepAtEndOfItem by mutableStateOf(false)
        private set
    private var sleepJob: kotlinx.coroutines.Job? = null

    /** the playback service is told too: a song that's the last one tonight isn't blended into the next */
    private fun stopAtEnd(on: Boolean) {
        sleepAtEndOfItem = on
        net.ssync.player.SongEnd.stops = on
    }

    /** minutes > 0 starts it (or moves it), 0 turns it off */
    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        stopAtEnd(false)
        restoreVolume()
        if (minutes <= 0) {
            sleepEndsAtMs = 0L
            return
        }
        sleepEndsAtMs = System.currentTimeMillis() + minutes * 60_000L
        sleepJob = scope.launch {
            while (true) {
                val left = sleepEndsAtMs - System.currentTimeMillis()
                if (left <= 0L) break
                // the last ten seconds fade out instead of a sudden stop
                if (left < 10_000L) controllerProvider()?.volume = (left / 10_000f).coerceIn(0f, 1f)
                kotlinx.coroutines.delay(if (left < 10_000L) 200L else 1_000L)
            }
            sleepNow()
        }
    }

    /** stop at the end of what's playing now */
    fun sleepAtEndOfThisItem() {
        sleepJob?.cancel()
        restoreVolume()
        sleepEndsAtMs = 0L
        stopAtEnd(true)
        val key = activeItem?.let { "${it.itemType}:${it.itemId}" }
        sleepJob = scope.launch {
            while (true) {
                kotlinx.coroutines.delay(250L)
                val now = activeItem?.let { "${it.itemType}:${it.itemId}" }
                val dur = durationMs
                val nearEnd = dur > 0L && positionMs >= dur - 900L
                // it ended, or the next one already started
                if (nearEnd || (now != key && now != null)) break
                if (now == null) break
            }
            sleepNow()
        }
    }

    private fun sleepNow() {
        if (ListeningRooms.on) ListeningRooms.tell { rest() } else if (isPlaying) togglePlayPause()
        restoreVolume()
        sleepEndsAtMs = 0L
        stopAtEnd(false)
    }

    private fun restoreVolume() {
        runCatching { controllerProvider()?.volume = 1f }
    }

    fun togglePlayPause() {
        if (ListeningRooms.on) {
            val on = controllerProvider()?.isPlaying == true
            ListeningRooms.tell { if (on) pause() else resume() }
            return
        }
        val controller = controllerProvider() ?: return
        if (controller.isPlaying) {
            controller.pause()
            isPlaying = false
            activeItem?.let { reportPresence(it, paused = true) }
        } else {
            controller.play()
            isPlaying = true
            activeItem?.let { reportPresence(it, paused = false) }
        }
    }

    fun skipNext() {
        if (ListeningRooms.on) return ListeningRooms.tell { next() }
        controllerProvider()?.seekToNextMediaItem()
    }

    fun skipPrevious() {
        if (ListeningRooms.on) return ListeningRooms.tell { previous() }
        controllerProvider()?.seekToPreviousMediaItem()
    }

    /** the queue on screen was the last profile's, and nobody played it */
    fun leaveResting() {
        if (!MusicQueue.resting) return
        showAudioSheet = false
        activeItem = null
        queue = emptyList()
        positionMs = 0L
        durationMs = 0L
        lyricsText = null
    }

    fun stopPlayback() {
        controllerProvider()?.run {
            stop()
            clearMediaItems()
        }
        showAudioSheet = false
        showVideoOverlay = false
        isVideoMinimized = false
        isPlaying = false
        activeItem = null
        queue = emptyList()
        videoQueue = emptyList()
        videoHistory = emptyList()
        positionMs = 0L
        durationMs = 0L
        lyricsText = null
        scope.launch {
            homeApi.clearPresence()
        }
    }

    fun seekTo(ms: Long) {
        if (ListeningRooms.on) {
            if (ListeningRooms.room.value?.party?.steers == true) positionMs = ms.coerceAtLeast(0L)
            ListeningRooms.tell { seek(ms / 1000.0) }
            return
        }
        controllerProvider()?.seekTo(ms.coerceAtLeast(0L))
        positionMs = ms.coerceAtLeast(0L)
    }

    fun cycleSpeed() {
        if (ListeningRooms.on) return ListeningRooms.line(RoomKeeper.SAME_ORDER)
        val next = when (playbackSpeed) {
            1.0f -> 1.25f
            1.25f -> 1.5f
            1.5f -> 2.0f
            else -> 1.0f
        }
        playbackSpeed = next
        controllerProvider()?.setPlaybackSpeed(next)
    }

    fun toggleShuffle() {
        if (ListeningRooms.on) return ListeningRooms.line(RoomKeeper.SAME_ORDER)
        val next = !shuffleEnabled
        shuffleEnabled = next
        controllerProvider()?.shuffleModeEnabled = next
    }

    fun cycleRepeatMode() {
        if (ListeningRooms.on) return ListeningRooms.line(RoomKeeper.SAME_ORDER)
        val next = when (repeatMode) {
            androidx.media3.common.Player.REPEAT_MODE_OFF -> androidx.media3.common.Player.REPEAT_MODE_ALL
            androidx.media3.common.Player.REPEAT_MODE_ALL -> androidx.media3.common.Player.REPEAT_MODE_ONE
            else -> androidx.media3.common.Player.REPEAT_MODE_OFF
        }
        repeatMode = next
        controllerProvider()?.repeatMode = next
    }

    private fun fromMediaItem(mediaItem: MediaItem): ActivePlayable {
        val meta = mediaItem.mediaMetadata
        val extras = meta.extras
        val itemType = extras?.getString(QueueMarks.TYPE)?.takeIf { it.isNotBlank() } ?: "track"
        val parentId = extras?.getString(QueueMarks.PARENT)?.takeIf { it.isNotBlank() }
        val artUrl = extras?.getString(QueueMarks.ART)?.takeIf { it.isNotBlank() }
            ?: meta.artworkUri?.toString()?.takeIf { it.isNotBlank() }
        val stream = mediaItem.localConfiguration?.uri?.toString() ?: extras?.getString(QueueMarks.STREAM).orEmpty()
        return ActivePlayable(
            itemType = itemType,
            itemId = mediaItem.mediaId,
            title = meta.title?.toString()?.takeIf { it.isNotBlank() } ?: "Track",
            subtitle = meta.artist?.toString().orEmpty(),
            artworkUrl = artUrl,
            streamUrl = stream,
            isVideo = false,
            parentId = parentId,
            durationMs = meta.durationMs ?: 0L,
            playlistId = extras?.getInt(QueueMarks.PLAYLIST, 0)?.takeIf { it > 0 },
            mixKey = extras?.getString(QueueMarks.MIX),
            added = extras?.getString(QueueMarks.ADDED),
            djMode = extras?.getString(QueueMarks.DJ_MODE),
            djWay = extras?.getString(QueueMarks.DJ_WAY),
            shuffle = QueueMarks.readShuffle(extras?.getString(QueueMarks.SHUFFLE)),
            row = MusicQueue.rowOf(mediaItem),
        )
    }

    /**
     * Rehydrates [activeItem], [queue], position, duration, and transport state directly from
     * Media3's live [MediaController]. Called when the Activity resumes (e.g. unlocking the phone
     * in the car over Bluetooth), when MediaController connects, or on any Player.Listener event.
     */
    fun rehydrateFromController() {
        if (audioOnCast) return
        val controller = controllerProvider() ?: return
        val cur = activeItem
        if (cur != null && cur.isVideo) return

        val currentMedia = controller.currentMediaItem ?: return
        val playingOrReady = controller.isPlaying ||
            controller.playbackState == androidx.media3.common.Player.STATE_READY ||
            controller.playbackState == androidx.media3.common.Player.STATE_BUFFERING

        // from the last time (LastQueue): it's there to go on with, though nothing is loaded for it
        if (cur == null && !playingOrReady && !MusicQueue.resting) return

        followQueue(controller)

        val resolved = entryOf(currentMedia)
        val prevItemId = activeItem?.itemId
        if (activeItem?.let { plays(it, currentMedia) } != true) {
            activeItem = resolved
            lyricsText = null
            if (resolved.itemType == "track" && resolved.inLibrary) {
                scope.launch {
                    val res = apiFor(resolved).fetchTrackLyrics(resolved.itemId)
                    if (res is MusicApiResult.Success && activeItem?.itemId == resolved.itemId) {
                        lyricsText = res.data
                    }
                }
            }
        }
        positionMs = controller.currentPosition.coerceAtLeast(0L)
        val ctrlDur = controller.duration
        durationMs = when {
            ctrlDur > 0L -> ctrlDur
            resolved.durationMs > 0L -> resolved.durationMs
            prevItemId == resolved.itemId && durationMs > 0L -> durationMs
            else -> 0L
        }
        isPlaying = controller.isPlaying
        shuffleEnabled = controller.shuffleModeEnabled
        repeatMode = controller.repeatMode
    }

    private var lastAudioPresenceBeatMs = 0L

    /** the audio is on a cast device: the local controller holds a paused old item */
    private var audioOnCast = false
    private var lastProgressSaveMs = 0L
    private var wasPlayingAudio = false
    private var lastEndedTrack: String? = null

    fun syncAudioProgress() {
        // the tv is playing it: the paused local player says nothing true about it
        if (audioOnCast) return
        val controller = controllerProvider() ?: return
        var item = activeItem
        if (item == null) {
            rehydrateFromController()
            item = activeItem ?: return
        }
        if (item.isVideo) return

        // the queue moved on (skip, auto-advance, Bluetooth AVRCP, crossfade):
        // ALWAYS sync to controller.currentMediaItem even if queue was recreated!
        val prevItemId = item.itemId
        val prevItem = item
        val currentMedia = controller.currentMediaItem
        if (MusicQueue.shot.value !== seenShot) followQueue(controller)
        if (currentMedia != null && !plays(item, currentMedia)) {
            // the song before ran to its end (not skipped): its album may be done
            if (prevItem.itemType == "track" && durationMs > 0 && positionMs >= durationMs - 4_000L) {
                if (!isFriends(prevItem)) RatePrompts.trackEnded(homeApi, prevItem, queue)
            }
            val next = entryOf(currentMedia)
            activeItem = next
            item = next
            lyricsText = null
            notePlayStart(next)
            if (next.itemType == "track" && next.inLibrary) {
                scope.launch {
                    val res = apiFor(next).fetchTrackLyrics(next.itemId)
                    if (res is MusicApiResult.Success && activeItem?.itemId == next.itemId) lyricsText = res.data
                }
            }
            val nextDur = controller.duration.takeIf { it > 0L } ?: next.durationMs.coerceAtLeast(0L)
            reportPresence(next, paused = !controller.isPlaying, overridePositionMs = 0L, overrideDurationMs = nextDur)
        }
        positionMs = controller.currentPosition.coerceAtLeast(0L)
        val ctrlDur = controller.duration
        durationMs = when {
            ctrlDur > 0L -> ctrlDur
            item.durationMs > 0L -> item.durationMs
            prevItemId == item.itemId && durationMs > 0L -> durationMs
            else -> 0L
        }
        isPlaying = controller.isPlaying
        // the player saves a book's place itself while nobody looks (PlaceKeeper)
        if (item.itemType in net.ssync.player.SpokenPlaces.TYPES) net.ssync.player.SpokenPlaces.appLooks()
        // the queue's last song ended and playback stopped there
        if (!isPlaying && !MusicQueue.resting && item.itemType == "track" && durationMs > 0 && positionMs >= durationMs - 1_500L && lastEndedTrack != item.itemId) {
            lastEndedTrack = item.itemId
            if (!isFriends(item)) RatePrompts.trackEnded(homeApi, item, queue)
        } else if (isPlaying && positionMs < durationMs - 1_500L && lastEndedTrack == item.itemId) {
            lastEndedTrack = null
        }
        shuffleEnabled = controller.shuffleModeEnabled
        repeatMode = controller.repeatMode

        val now = System.currentTimeMillis()
        // nobody listens to a queue that was only brought back
        if (now - lastAudioPresenceBeatMs >= 10_000L && !MusicQueue.resting) {
            lastAudioPresenceBeatMs = now
            reportPresence(item, paused = !isPlaying, overridePositionMs = positionMs, overrideDurationMs = durationMs)
        }

        // every 15 seconds while it plays, and once as it pauses: it was every
        // second, paused or not
        val pausedNow = wasPlayingAudio && !isPlaying
        val due = isPlaying && now - lastProgressSaveMs >= 15_000L
        wasPlayingAudio = isPlaying
        if ((due || pausedNow) && !item.isLiveGuide && positionMs > 0 &&
            item.itemType in setOf("podcast_episode", "audiobook")
        ) {
            lastProgressSaveMs = now
            val saving = item
            val at = positionMs
            val length = durationMs
            scope.launch {
                val finished = length > 0 && at >= length * 0.95
                saveOrQueue(saving, at, length, finished = finished, markWatched = false)
            }
        }
    }

    private fun reportPresence(
        item: ActivePlayable,
        paused: Boolean,
        overridePositionMs: Long? = null,
        overrideDurationMs: Long? = null,
    ) {
        // a friend's title isn't one of this server's: nobody here could open it. nor is a song that isn't in the library
        if (item.itemType == "trailer" || isFriends(item) || !item.inLibrary) return
        val posMs = (overridePositionMs ?: positionMs.takeIf { it > 0L } ?: item.resumePositionMs).coerceAtLeast(0L)
        val durMs = (overrideDurationMs ?: durationMs.takeIf { it > 0L } ?: item.durationMs).coerceAtLeast(0L)
        val channelRef = item.channelId?.takeIf { it.isNotBlank() }?.let { cid ->
            net.ssync.player.PresenceChannelRef(
                id = cid,
                name = item.channelName.orEmpty(),
                number = item.channelNumber,
            )
        }
        scope.launch {
            homeApi.sendPresence(
                itemType = item.itemType,
                itemId = item.itemId,
                title = item.title,
                // the server tells last.fm who a song is by from this
                subtitle = item.subtitle.let { if (item.itemType == "track") SongPlaysClient.artistOf(it) else it }.ifBlank { null },
                artwork = toRelativeArtwork(item.artworkUrl, item),
                positionSeconds = posMs / 1000.0,
                durationSeconds = durMs.takeIf { it > 0L }?.let { it / 1000.0 },
                paused = paused,
                live = item.isLiveGuide,
                channel = channelRef,
                playlistId = item.playlistId,
                mixKey = item.mixKey,
            )
        }
    }

    private fun toMediaItem(item: ActivePlayable, next: Boolean = false): MediaItem {
        val extras = android.os.Bundle().apply {
            putString(QueueMarks.TYPE, item.itemType)
            putString(QueueMarks.ROW, item.row)
            if (next) putBoolean(QueueMarks.NEXT, true)
            putString(QueueMarks.STREAM, item.streamUrl)
            if (!item.parentId.isNullOrBlank()) putString(QueueMarks.PARENT, item.parentId)
            if (!item.artworkUrl.isNullOrBlank()) putString(QueueMarks.ART, item.artworkUrl)
            item.playlistId?.let { putInt(QueueMarks.PLAYLIST, it) }
            item.mixKey?.let { putString(QueueMarks.MIX, it) }
            item.added?.let { putString(QueueMarks.ADDED, it) }
            item.djMode?.let { putString(QueueMarks.DJ_MODE, it) }
            item.djWay?.let { putString(QueueMarks.DJ_WAY, it) }
            item.shuffle?.let { putString(QueueMarks.SHUFFLE, QueueMarks.write(it)) }
            // a music channel has its own songs to come, a watch party its host's
            if (item.isLiveGuide || !item.partyId.isNullOrBlank()) putBoolean(QueueMarks.CLOSED, true)
        }
        val metaBuilder = MediaMetadata.Builder()
            .setTitle(item.title)
            .setArtist(item.subtitle)
            .setExtras(extras)
        if (!item.artworkUrl.isNullOrBlank()) {
            // the lock screen draws it across the whole screen: the full cover,
            // not the 256 px thumbnail the lists use
            val full = net.ssync.player.PlayerArtwork.full(item.artworkUrl) ?: item.artworkUrl
            runCatching { metaBuilder.setArtworkUri(android.net.Uri.parse(full)) }
        }
        return MediaItem.Builder()
            .setMediaId(item.itemId)
            .setUri(item.streamUrl)
            .setCustomCacheKey(VisitPaths.itemKey(item.itemType, item.itemId, item.streamUrl))
            .setMediaMetadata(metaBuilder.build())
            .build()
    }
}
