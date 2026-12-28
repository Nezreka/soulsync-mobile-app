package net.ssync.player.speakers

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** the speaker the music plays on. [ready] false: it's being asked */
data class OnSpeaker(val speaker: Speaker, val ready: Boolean, /** null: it doesn't let itself be set */ val volume: Int? = null, val muted: Boolean = false)

/**
 * the speakers at home, and the one that's on. what plays goes on playing here,
 * without a sound, and the speaker gets it with everything that's done to it:
 * the equalizer, the effects, the fades. for the music player only, a film's
 * sound stays where its picture is.
 */
object Speakers {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val one = Mutex()
    private var app: Context? = null
    private var link: SpeakerLink? = null
    private var watch: Job? = null
    private var hush: Job? = null
    private var hushed = false
    private var awake: Awake? = null

    private val _found = MutableStateFlow<List<Speaker>>(emptyList())
    val found: StateFlow<List<Speaker>> = _found.asStateFlow()
    private val _looking = MutableStateFlow(false)
    val looking: StateFlow<Boolean> = _looking.asStateFlow()
    private val _now = MutableStateFlow<OnSpeaker?>(null)
    val now: StateFlow<OnSpeaker?> = _now.asStateFlow()
    private val lines = MutableSharedFlow<String>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** a line to show once */
    val said: SharedFlow<String> = lines.asSharedFlow()

    /** where the decks put their sound. null: out of this device, as always */
    @Volatile internal var mix: SoundMix? = null
        private set
    /** the player's own sound has to start over, it goes somewhere else now. [back]: what wasn't heard yet. [wait]: and it pauses */
    internal var moved: ((back: Long, wait: Boolean) -> Unit)? = null
    /** the speaker's own play or pause button. [back]: what it hasn't played of what the phone has */
    internal var pressed: ((play: Boolean, back: Long) -> Unit)? = null

    val on: Boolean get() = mix != null
    /** what's heard is this much behind what the player says */
    val lagMs: Long get() = if (mix == null) 0 else link?.lagMs ?: 0

    /** asks around once. the ones that answered before stay in the list until they miss two rounds */
    private val missed = HashMap<String, Int>()
    suspend fun look(context: Context) {
        app = context.applicationContext
        if (!_looking.compareAndSet(expect = false, update = true)) return
        try {
            val answered = HashSet<String>()
            withContext(Dispatchers.IO) {
                runInterruptible {
                    SpeakerFinder.search { speaker ->
                        answered += speaker.id
                        _found.update { list -> (list.filter { it.id != speaker.id } + speaker).sortedBy { it.name.lowercase() } }
                    }
                }
            }
            _found.value.forEach { missed[it.id] = if (it.id in answered) 0 else (missed[it.id] ?: 0) + 1 }
            _found.update { list -> list.filter { (missed[it.id] ?: 0) < 2 || it.id == _now.value?.speaker?.id } }
        } finally {
            _looking.value = false
        }
    }

    /** the music goes to [speaker]. null: it does. else why not */
    suspend fun connect(context: Context, speaker: Speaker): String? = scope.launchAndWait {
        // another one was tapped while the first is still being asked
        if (_now.value?.ready == false) link?.giveUp()
        one.withLock {
            app = context.applicationContext
            val late = lagMs
            val was = drop(stop = true)
            _now.value = OnSpeaker(speaker, ready = false)
            val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            val works = prefs.getString(speaker.id, null)?.let { name -> Wire.entries.firstOrNull { it.name == name } }
            val opened = withContext(Dispatchers.IO) {
                val at = SpeakerFinder.ownAddress(speaker.host) ?: return@withContext null
                runCatching {
                    val made = SpeakerLink(speaker, SoundMix(RATE), SoundServer(RATE, at))
                    link = made
                    made.open(works).also { if (it is Opened.No) made.close(stop = true) }
                }.getOrNull()
            }
            val made = link
            if (opened !is Opened.Yes || made == null) {
                link = null
                _now.value = null
                if (was) moved?.invoke(late, true)
                return@withLock (opened as? Opened.No)?.why ?: "This phone isn't on the same network as ${speaker.name}"
            }
            prefs.edit().putString(speaker.id, opened.wire.name).apply()
            awake = Awake(context.applicationContext)
            mix = made.mix
            val remote = SpeakerRemote(speaker)
            val (volume, muted) = withContext(Dispatchers.IO) { remote.volume() to (remote.mute() == true) }
            _now.value = OnSpeaker(speaker, ready = true, volume = volume, muted = muted)
            moved?.invoke(late, false)
            watch = scope.launch { follow(made, remote) }
            null
        }
    }

    /** back to this phone, where it is in the song */
    fun leave() {
        if (_now.value?.ready == false) link?.giveUp()
        scope.launch {
            one.withLock {
                val late = lagMs
                if (drop(stop = true)) moved?.invoke(late, false)
            }
        }
    }

    /** true: there was one on */
    private suspend fun drop(stop: Boolean): Boolean {
        watch?.cancel()
        hush?.cancel()
        hush = null
        val was = link
        val on = mix != null
        val quiet = hushed
        hushed = false
        link = null
        mix = null
        _now.value = null
        awake?.end()
        awake = null
        if (was != null) withContext(Dispatchers.IO) {
            if (quiet) SpeakerRemote(was.speaker).mute(false)
            was.close(stop)
        }
        return on
    }

    private suspend fun follow(link: SpeakerLink, remote: SpeakerRemote) {
        var round = 0
        while (scope.isActive) {
            delay(ROUND_MS)
            val seen = withContext(Dispatchers.IO) { link.look() }
            when (seen) {
                SpeakerLink.Look.RESTS -> pressed?.invoke(false, lagMs + ROUND_MS / 2)
                SpeakerLink.Look.WAKES -> pressed?.invoke(true, 0)
                else -> Unit
            }
            val forgotten = link.mix.silentMs > REST_MS
            if (seen == SpeakerLink.Look.GONE || forgotten) {
                // somebody took it over, or it's gone, or nothing has played for long. the phone doesn't start blaring instead
                scope.launch {
                    one.withLock {
                        if (this@Speakers.link !== link) return@withLock
                        val late = lagMs
                        drop(stop = forgotten)
                        moved?.invoke(if (forgotten) 0 else late + ROUND_MS, true)
                        if (!forgotten) lines.tryEmit("${link.speaker.name} stopped listening")
                    }
                }
                return
            }
            // turned at the speaker itself, or by somebody else
            if (++round % 3 == 0 && !hushed && SystemClock.elapsedRealtime() - touched > 3000) {
                val (volume, muted) = withContext(Dispatchers.IO) { remote.volume() to (remote.mute() == true) }
                if (!hushed && SystemClock.elapsedRealtime() - touched > 3000) _now.update { it?.copy(volume = volume ?: it.volume, muted = muted) }
            }
        }
    }

    /** the phone plays (again): a speaker that was paused at itself has to be told */
    internal fun wake() {
        val at = link?.takeIf { it.resting && mix != null } ?: return
        scope.launch(Dispatchers.IO) { at.again() }
    }

    // ── its volume ──

    private var touched = 0L
    private var wanted: Int? = null
    private var telling: Job? = null

    fun volume(percent: Int) {
        val remote = SpeakerRemote(link?.speaker ?: return)
        val to = percent.coerceIn(0, 100)
        touched = SystemClock.elapsedRealtime()
        _now.update { it?.copy(volume = to, muted = false) }
        wanted = to
        // a finger on the slider: only the last one counts
        if (telling?.isActive == true) return
        telling = scope.launch {
            while (true) {
                val next = wanted ?: break
                wanted = null
                withContext(Dispatchers.IO) { remote.volume(next) }
            }
        }
    }

    fun mute(on: Boolean) {
        val remote = SpeakerRemote(link?.speaker ?: return)
        touched = SystemClock.elapsedRealtime()
        _now.update { it?.copy(muted = on) }
        scope.launch(Dispatchers.IO) { remote.mute(on) }
    }

    /**
     * somebody pressed pause or skipped: what the speaker still has of the old
     * sound isn't wanted any more. it can't be told to forget it, so it's muted
     * until that has gone by. false: this one can't be muted, it plays on for a moment
     */
    internal fun hush(): Boolean {
        val at = link ?: return false
        if (mix == null || at.speaker.volume == null && at.speaker.groupVolume == null) return false
        if (_now.value?.muted == true) return true
        hush?.cancel()
        hush = scope.launch {
            val remote = SpeakerRemote(at.speaker)
            if (!hushed) {
                // said before it's done: nobody is to take this for a mute of theirs
                hushed = true
                if (!withContext(Dispatchers.IO) { remote.mute(true) }) {
                    hushed = false
                    return@launch
                }
            }
            delay(at.lagMs)
            withContext(Dispatchers.IO) { remote.mute(_now.value?.muted == true) }
            hushed = false
        }
        return true
    }

    /** three notes on [speaker], to hear which one it is. null: it played */
    suspend fun test(speaker: Speaker): String? = withContext(Dispatchers.IO) {
        val at = SpeakerFinder.ownAddress(speaker.host) ?: return@withContext "This phone isn't on the same network as ${speaker.name}"
        val server = runCatching { SoundServer(RATE, at) }.getOrNull() ?: return@withContext "Couldn't open a line to ${speaker.name}"
        try {
            server.sample = Wav.chime(RATE)
            val remote = SpeakerRemote(speaker)
            remote.play(server.sampleAddress, Wire.WAV, RATE, "SoulSync")
            delay(4500)
            runCatching { remote.stop() }
            null
        } catch (no: SpeakerSaysNo) {
            "${speaker.name} said no (${no.code})"
        } catch (_: java.io.IOException) {
            "${speaker.name} doesn't answer"
        } finally {
            server.close()
        }
    }

    /** cd and nearly everything that's streamed. the rest is turned into it, as the phone would do anyway */
    private const val RATE = 44_100
    private const val FILE = "speakers"
    /** paused this long, a speaker is let go */
    private const val REST_MS = 20 * 60_000L
    private const val ROUND_MS = 2000L

    private suspend fun <T> CoroutineScope.launchAndWait(does: suspend () -> T): T {
        // the sheet it was asked from may be closed meanwhile
        val answer = kotlinx.coroutines.CompletableDeferred<T>()
        launch { runCatching { does() }.fold(answer::complete, answer::completeExceptionally) }
        return answer.await()
    }

    /** the phone may turn its screen off, not its wi-fi or itself */
    private class Awake(context: Context) {
        @Suppress("DEPRECATION")
        private val wifi = runCatching {
            (context.getSystemService(Context.WIFI_SERVICE) as WifiManager).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "soulsync:speaker").apply { setReferenceCounted(false); acquire() }
        }.getOrNull()
        private val cpu = runCatching {
            (context.getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "soulsync:speaker").apply { setReferenceCounted(false); acquire(12 * 3600_000L) }
        }.getOrNull()

        fun end() {
            runCatching { wifi?.release() }
            runCatching { cpu?.release() }
        }
    }
}
