package net.ssync.player

import android.content.SharedPreferences
import androidx.media3.common.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import net.ssync.network.VisitPaths

/**
 * Knows how loud the songs around the one playing are, and lays their levels on
 * the [desk] before the player gets to them. What the server said is kept on the
 * device: a download plays at the same level with no server in reach.
 */
internal class SongLevelBook(
    private val desk: LevelDesk,
    private val scope: CoroutineScope,
    private val prefs: SharedPreferences,
    private val kept: SharedPreferences,
    private val client: (base: String) -> MusicNextClient,
    private val home: suspend () -> String?,
) {
    /**
     * a song of the queue, as far as its level goes. [id] null: nobody can say how loud
     * it is. [base]: the server it's from; null, it's on this device: the paired one's
     */
    data class Row(val row: String, val song: SameAlbum.Song, val id: Int?, val base: String?)

    /** a number is a song on one server only */
    private fun keyOf(it: Row): String? = it.id?.let { id -> "${it.base ?: kept.getString(HOME, null)} $id" }

    private val known = HashMap<String, SongLoudness>()
    private val asked = HashSet<String>()
    private var around: List<Row> = emptyList()
    private var shuffled = false

    // held here: the preferences only keep a weak hold on their listeners
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (LevelRules.isOne(key)) look() }

    init {
        prefs.registerOnSharedPreferenceChangeListener(changed)
    }

    fun release() = prefs.unregisterOnSharedPreferenceChangeListener(changed)

    fun follow(shot: QueueShot?) = follow(shot?.items.orEmpty(), shot?.now ?: 0, shot?.shuffled == true, ::rowOf)

    internal fun <T> follow(queue: List<T>, now: Int, shuffled: Boolean, row: (T) -> Row) {
        around = queue.subList((now - BEHIND).coerceIn(0, queue.size), (now + AHEAD).coerceIn(0, queue.size)).map(row)
        this.shuffled = shuffled
        look()
    }

    private fun look() {
        val rules = LevelRules.read(prefs)
        if (rules.mode == LevelMode.OFF) return desk.lay(emptyMap())
        lay(rules)
        around.filter { it.song.isSong && it.id != null && keyOf(it) !in asked }.groupBy { it.base }.forEach { (base, rows) ->
            val ids = rows.mapNotNull { it.id }.distinct()
            asked += rows.mapNotNull(::keyOf)
            scope.launch { ask(base, ids) }
        }
    }

    private suspend fun ask(from: String?, ids: List<Int>) {
        val base = from ?: home()
        if (from == null && base != null && kept.getString(HOME, null) != base) kept.edit().putString(HOME, base).apply()
        val keys = ids.associateWith { "${from ?: kept.getString(HOME, null)} $it" }
        val said = base?.let { client(it).loudness(ids) }
        if (said !is Reply.Ok) {
            // the next song asks again; an older server will never know
            if (said !is Reply.Refused) asked -= keys.values.toSet()
            return
        }
        keys.forEach { (id, key) ->
            val song = said.data[id]
            if (song == null) asked -= key // it's still to be measured
            else {
                known[key] = song
                keep(key, song)
            }
        }
        val rules = LevelRules.read(prefs)
        if (rules.mode != LevelMode.OFF) lay(rules)
    }

    private fun lay(rules: LevelRules) {
        desk.lay(
            around.mapIndexedNotNull { i, it ->
                if (!it.song.isSong) return@mapIndexedNotNull null
                val album = SongLevels.inAlbum(around.getOrNull(i - 1)?.song, it.song, around.getOrNull(i + 1)?.song, shuffled)
                it.row to SongLevels.db(keyOf(it)?.let(::loudnessOf), rules, album)
            }.toMap(),
        )
    }

    private fun loudnessOf(key: String): SongLoudness? =
        known[key] ?: runCatching { kept.getString(key, null)?.let { json.decodeFromString(SongLoudness.serializer(), it) } }.getOrNull()?.also { known[key] = it }

    private fun keep(key: String, song: SongLoudness) {
        val text = json.encodeToString(SongLoudness.serializer(), song)
        if (kept.getString(key, null) == text) return
        val edit = kept.edit()
        // it's a shelf, not a library: past a few thousand it starts over with what's played
        if (kept.all.size >= MOST_KEPT) edit.clear().putString(HOME, kept.getString(HOME, null))
        edit.putString(key, text).apply()
    }

    companion object {
        const val FILE = "soulsync_song_loudness"
        private const val HOME = "home"
        private const val BEHIND = 3
        private const val AHEAD = 40
        private const val MOST_KEPT = 4000
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

        fun rowOf(item: MediaItem): Row {
            val url = item.localConfiguration?.uri?.toString()
            // a friend's song has that server's number, a song nobody has yet has none
            val id = item.mediaId.toIntOrNull()?.takeIf { VisitPaths.friendId(url) == null && MissingSong.read(url) == null }
            return Row(MusicQueue.rowOf(item), item.albumSong(), id, url?.let(SongPlaysClient::baseOf))
        }

        /** {"reference_lufs": -18.0, "tracks": {"12": {...}, "13": null}} */
        fun parse(body: String): Map<Int, SongLoudness?> {
            val said = json.decodeFromString(Answer.serializer(), body)
            return said.tracks.entries.mapNotNull { (id, song) ->
                id.toIntOrNull()?.let { it to song?.copy(reference = song.reference ?: said.reference) }
            }.toMap()
        }

        @kotlinx.serialization.Serializable
        private data class Answer(
            @kotlinx.serialization.SerialName("reference_lufs") val reference: Float? = null,
            val tracks: Map<String, SongLoudness?> = emptyMap(),
        )
    }
}
