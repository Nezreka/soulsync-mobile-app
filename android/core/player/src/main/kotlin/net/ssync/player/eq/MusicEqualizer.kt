package net.ssync.player.eq

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.ssync.player.Reply
import net.ssync.player.fx.Effects

/**
 * the music's equalizer on this device: what it's set to, for each thing the
 * music comes out of, and the list of the person's own curves. the players
 * read [sound] as they go, so a change is heard mid-song.
 */
class MusicEqualizer(private val read: () -> String?, private val write: (String) -> Unit, old: () -> EqSetting = { EqSetting() }) {
    @Serializable
    data class Book(
        val everywhere: EqSetting = EqSetting(),
        /** the outputs with a setting of their own */
        val own: Map<String, EqSetting> = emptyMap(),
        val curves: List<EqCurve> = emptyList(),
        /** changed here and not on the server yet */
        val unsent: Set<String> = emptySet(),
        val gone: Set<String> = emptySet(),
        /** the dacs that get a song as it is, with none of this done to it */
        val direct: Set<String> = emptySet(),
    ) {
        fun of(output: AudioOutput): EqSetting = own[output.key] ?: everywhere
        fun straight(output: AudioOutput): Boolean = output.kind == AudioOutput.Kind.USB && output.key in direct
    }

    private val _book = MutableStateFlow(runCatching { read()?.let { json.decodeFromString(Book.serializer(), it) } }.getOrNull() ?: Book(everywhere = old()))
    val book: StateFlow<Book> = _book.asStateFlow()

    private val _output = MutableStateFlow(AudioOutput.SPEAKER)
    val output: StateFlow<AudioOutput> = _output.asStateFlow()

    /** what's heard now. a new object is a change */
    @Volatile var sound: EqSound? = null
        private set
    @Volatile var effects: Effects = Effects.NONE
        private set
    private var heard: EqSetting? = null

    init {
        hear()
    }

    val now: EqSetting get() = _book.value.of(_output.value)

    @Synchronized
    private fun hear() {
        val next = now
        if (next == heard) return
        // only a dial was turned: the bands' sound stays the object it was, and no change is heard there
        if (next.copy(effects = Effects.NONE) != heard?.copy(effects = Effects.NONE)) sound = next.sound()
        effects = next.effects
        heard = next
    }

    /** the music comes out of something else now */
    fun movedTo(output: AudioOutput) {
        _output.value = output
        hear()
    }

    /** [kept] false: a finger is still on it. it's heard, and written down when it lets go */
    private fun change(kept: Boolean = true, next: (Book) -> Book) {
        _book.update(next)
        hear()
        if (kept) keep()
    }

    fun keep() = write(json.encodeToString(Book.serializer(), _book.value))

    private fun Book.with(setting: EqSetting): Book =
        _output.value.key.let { key -> if (key in own) copy(own = own + (key to setting)) else copy(everywhere = setting) }

    fun set(kept: Boolean = true, next: (EqSetting) -> EqSetting) = change(kept) { it.with(next(it.of(_output.value))) }

    /** give the output that plays a setting of its own, or have it follow the others again */
    fun ownForThis(own: Boolean) = change { book ->
        val key = _output.value.key
        if (own) book.copy(own = book.own + (key to book.of(_output.value))) else book.copy(own = book.own - key)
    }

    /** songs go to the dac that's plugged in as they are, or not */
    fun straight(on: Boolean) = change { it.copy(direct = if (on) it.direct + _output.value.key else it.direct - _output.value.key) }

    fun preset(key: String) = set { it.copy(on = true, preset = key, curve = null) }

    /** one of the ten sliders. the first one moved goes on from what the preset has */
    fun slide(band: Int, db: Float, kept: Boolean = true) = set(kept) {
        val gains = it.sliders().toMutableList().also { g -> g[band] = EqSliders.half(db) }
        it.copy(on = true, preset = EqSetting.CUSTOM, gains = gains, curve = null)
    }

    fun play(curve: EqCurve) = set { it.copy(on = true, curve = curve) }

    /** a new curve in the list, and on */
    fun add(name: String, preampDb: Double, bands: List<EqBand>): EqCurve {
        val curve = EqCurve(EqCurve.newId(), name, preampDb, bands).clean()
        change { it.keeping(curve).with(it.of(_output.value).copy(on = true, curve = curve)) }
        return curve
    }

    /** a change to the curve that's on, for every output it's on */
    fun edit(kept: Boolean = true, next: (EqCurve) -> EqCurve) = change(kept) { book ->
        val curve = book.of(_output.value).curve?.let { next(it).copy(id = it.id).clean() } ?: return@change book
        book.keeping(curve).everywhereIts(curve)
    }

    private fun Book.keeping(curve: EqCurve) = copy(curves = (curves.filter { it.id != curve.id } + curve).inOrder(), unsent = unsent + curve.id, gone = gone - curve.id)

    private fun Book.everywhereIts(curve: EqCurve): Book {
        fun EqSetting.its() = if (this.curve?.id == curve.id) copy(curve = curve) else this
        return copy(everywhere = everywhere.its(), own = own.mapValues { it.value.its() })
    }

    /** out of the list for good. where it was on, it's flat and off */
    fun drop(id: String) = change { book ->
        fun EqSetting.without() = if (curve?.id == id) copy(on = false, preset = "flat", curve = null) else this
        book.copy(
            everywhere = book.everywhere.without(), own = book.own.mapValues { it.value.without() },
            curves = book.curves.filter { it.id != id }, unsent = book.unsent - id, gone = book.gone + id,
        )
    }

    /** send what changed here, then take the server's list. null: all of it went well. otherwise why not */
    suspend fun sync(server: EqClient): String? = sending.withLock {
        var said: String? = null
        for (id in _book.value.gone) {
            val answer = server.delete(id)
            // a 404: it's gone there already, or the server never had a list
            if (answer is Reply.Ok || (answer is Reply.Refused && answer.code == 404)) change { it.copy(gone = it.gone - id) }
            else said = (answer as? Reply.Refused)?.error?.ifEmpty { null } ?: OUT_OF_REACH
        }
        for (id in _book.value.unsent) {
            val curve = _book.value.curves.firstOrNull { it.id == id }
            if (curve == null) {
                change { it.copy(unsent = it.unsent - id) }
                continue
            }
            when (val answer = server.keep(curve)) {
                // changed again meanwhile: it goes once more
                is Reply.Ok -> change { b -> if (b.curves.any { it == curve }) b.copy(unsent = b.unsent - id) else b }
                is Reply.Refused -> said = if (answer.code == 404) OLD_SERVER else answer.error.ifEmpty { "The server didn't take \"${curve.name}\"." }
                is Reply.Unreachable -> said = OUT_OF_REACH
            }
        }
        when (val answer = server.curves()) {
            is Reply.Ok -> change { book ->
                val theirs = answer.data.filter { it.id !in book.unsent && it.id !in book.gone }
                theirs.fold(book.copy(curves = (theirs + book.curves.filter { it.id in book.unsent }).inOrder())) { b, curve -> b.everywhereIts(curve) }
            }
            is Reply.Refused -> if (said == null && answer.code == 404) said = OLD_SERVER
            is Reply.Unreachable -> said = OUT_OF_REACH
        }
        said
    }

    /** while the equalizer is open: the server's list, and each change a moment after it's made */
    @OptIn(FlowPreview::class)
    suspend fun follow(server: EqClient, said: (String?) -> Unit) {
        said(sync(server))
        _book.map { Triple(it.unsent, it.gone, it.curves) }.distinctUntilChanged().debounce(SETTLED).collect { if (waiting()) said(sync(server)) }
    }

    /** it was closed, maybe before the last change was sent */
    fun leave(server: EqClient) {
        if (waiting()) later.launch { sync(server) }
    }

    private fun waiting() = _book.value.let { it.unsent.isNotEmpty() || it.gone.isNotEmpty() }

    private val sending = Mutex()
    private val later by lazy { CoroutineScope(SupervisorJob() + Dispatchers.IO) }

    companion object {
        const val OUT_OF_REACH = "The server can't be reached. Your curves are kept on this device until then."
        const val OLD_SERVER = "Your server is too old to keep curves. They're on this device only."
        private const val SETTLED = 600L
        private const val PREFS = "soulsync_player_device_prefs"
        private const val KEY = "equalizer"
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = false }

        private fun List<EqCurve>.inOrder() = sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

        private var one: MusicEqualizer? = null
        private var outputs: AudioOutputs? = null

        /** the service that plays and the screens share one */
        @Synchronized
        fun of(context: Context): MusicEqualizer = one ?: run {
            val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            MusicEqualizer(
                read = { sp.getString(KEY, null) },
                write = { sp.edit().putString(KEY, it).apply() },
                old = { EqSetting.fromOld(sp.getBoolean("eq_enabled", false), sp.getString("eq_preset", null), sp.getString("eq_custom", null)) },
            ).also {
                one = it
                outputs = AudioOutputs(context, it::movedTo)
            }
        }

        /** the music may have been moved to other headphones */
        fun look() {
            outputs?.look()
        }
    }
}
