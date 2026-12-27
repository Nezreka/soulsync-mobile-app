package net.ssync.player

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import net.ssync.network.VisitPaths

/** a song of the queue, written down. [marks]: its extras (QueueMarks) */
data class SavedSong(
    val id: String,
    val uri: String,
    val key: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val cover: String? = null,
    val marks: Map<String, Any> = emptyMap(),
) {
    val row: String get() = marks[QueueMarks.ROW] as? String ?: ""
}

/** a queue as it's kept for the next time. [order]: the places as they play, null when it isn't shuffled */
data class SavedQueue(val songs: List<SavedSong>, val order: List<Int>? = null) {

    /** the song that was on, by its [row]. gone: from the top */
    fun at(row: String): Int = songs.indexOfFirst { it.row == row && row.isNotEmpty() }

    /** a queue without an end is kept around the song that's on */
    fun cut(now: String): SavedQueue {
        if (songs.size <= MOST) return this
        val plays = order ?: songs.indices.toList()
        val from = (plays.indexOf(at(now)) - BEFORE).coerceIn(0, plays.size - MOST)
        val kept = plays.subList(from, from + MOST)
        val places = kept.sorted()
        val moved = places.withIndex().associate { (new, old) -> old to new }
        return SavedQueue(places.map(songs::get), order?.let { kept.map(moved::getValue) })
    }

    /** rows of this run, counted as the old ones were: a later one has a bigger number (QueueRows) */
    fun renewed(): SavedQueue {
        val new = songs.map { it.row }.distinct().sortedBy(QueueRows::number).associateWith { QueueRows.next() }
        return copy(songs = songs.map { it.copy(marks = it.marks + (QueueMarks.ROW to new.getValue(it.row))) })
    }

    /** what this queue's rows are called now, and what they were called in [was] */
    fun namesIn(was: SavedQueue): Map<String, String> = songs.zip(was.songs).associate { (now, then) -> now.row to then.row }

    /**
     * the home addresses go: the server may have another one the next time, and
     * the song is at that one then
     */
    fun write(bases: List<String>): String = buildJsonObject {
        put("songs", buildJsonArray { songs.forEach { add(it.json(bases)) } })
        order?.let { places -> put("order", buildJsonArray { places.forEach { add(JsonPrimitive(it)) } }) }
    }.toString()

    companion object {
        const val MOST = 2_000
        const val BEFORE = 200
        private const val HERE = "~/"
        private val json = Json { ignoreUnknownKeys = true }

        /** [base]: where the server is now. null: nothing in it, or nothing that can be read */
        fun read(text: String, base: String): SavedQueue? = runCatching {
            val root = json.parseToJsonElement(text).jsonObject
            val songs = root.getValue("songs").jsonArray.map { song(it.jsonObject, base) }
            val order = (root["order"] as? JsonArray)?.map { it.jsonPrimitive.int }
            SavedQueue(songs, order?.takeIf { it.sorted() == songs.indices.toList() })
        }.getOrNull()?.takeIf { it.songs.isNotEmpty() }

        /**
         * your own songs only. a book or a podcast goes on from where the server
         * says, a channel and a party belong to others, and so do a friend's songs
         */
        fun worth(songs: List<SavedSong>): Boolean = songs.isNotEmpty() && songs.all {
            (it.marks[QueueMarks.TYPE] ?: "track") == "track" && it.marks[QueueMarks.CLOSED] != true &&
                QueueMarks.ROOM !in it.marks && VisitPaths.friendId(it.uri) == null
        }

        /** a book or episodes of your own shows */
        fun spoken(songs: List<SavedSong>): Boolean = songs.isNotEmpty() &&
            songs.all { it.marks[QueueMarks.TYPE] in SpokenPlaces.TYPES && VisitPaths.friendId(it.uri) == null }

        private fun away(address: String, bases: List<String>): String =
            bases.firstOrNull { it.isNotEmpty() && address.startsWith("$it/") }?.let { HERE + address.drop(it.length + 1) } ?: address

        private fun here(address: String, base: String): String =
            if (address.startsWith(HERE)) base + "/" + address.drop(HERE.length)
            else MissingSong.read(address)?.second?.uri(base) ?: address

        private fun SavedSong.json(bases: List<String>): JsonElement = buildJsonObject {
            put("id", id)
            put("uri", away(uri, bases))
            key?.let { put("key", it) }
            title?.let { put("title", it) }
            artist?.let { put("artist", it) }
            cover?.let { put("cover", away(it, bases)) }
            // each kind apart: a number that comes back as text isn't found again
            put("s", JsonObject(marks.filterValues { it is String }.mapValues { JsonPrimitive(away(it.value as String, bases)) }))
            put("i", JsonObject(marks.filterValues { it is Int }.mapValues { JsonPrimitive(it.value as Int) }))
            put("l", JsonObject(marks.filterValues { it is Long }.mapValues { JsonPrimitive(it.value as Long) }))
            put("b", JsonObject(marks.filterValues { it is Boolean }.mapValues { JsonPrimitive(it.value as Boolean) }))
        }

        private fun song(o: JsonObject, base: String): SavedSong {
            fun text(name: String) = (o[name] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
            fun marks(name: String, value: (String) -> Any) = (o[name] as? JsonObject).orEmpty().mapValues { value(it.value.jsonPrimitive.content) }
            return SavedSong(
                id = text("id")!!,
                uri = here(text("uri")!!, base),
                key = text("key"),
                title = text("title"),
                artist = text("artist"),
                cover = text("cover")?.let { here(it, base) },
                marks = marks("s") { here(it, base) } + marks("i", String::toInt) + marks("l", String::toLong) + marks("b", String::toBoolean),
            )
        }
    }
}

/** where in the queue it was. on its own, because it changes all the time and the songs don't */
data class SavedSpot(val row: String, val positionMs: Long, val durationMs: Long, val repeat: Int) {
    fun write(): String = "$row\t$positionMs\t$durationMs\t$repeat"

    companion object {
        fun read(text: String): SavedSpot? = text.split('\t').takeIf { it.size == 4 }?.let {
            SavedSpot(it[0], it[1].toLongOrNull() ?: return null, it[2].toLongOrNull() ?: return null, it[3].toIntOrNull() ?: return null)
        }
    }
}

/** the queues on this phone, one for each profile */
internal class QueueShelf(private val dir: File) {
    fun songs(profile: String): String? = read("${name(profile)}.json")
    fun spot(profile: String): String? = read("${name(profile)}.at")
    fun putSongs(profile: String, text: String) = write("${name(profile)}.json", text)
    fun putSpot(profile: String, text: String) = write("${name(profile)}.at", text)

    /** the book that was on after the music, or null when music was */
    fun spoken(profile: String): String? = read("${name(profile)}.spoken")
    fun putSpoken(profile: String, text: String?) {
        if (text != null) write("${name(profile)}.spoken", text) else File(dir, "${name(profile)}.spoken").delete()
    }

    fun clear(profile: String) {
        File(dir, "${name(profile)}.json").delete()
        File(dir, "${name(profile)}.at").delete()
    }

    fun clear() {
        dir.deleteRecursively()
    }

    private fun name(profile: String) = profile.filter { it.isLetterOrDigit() }.ifEmpty { "0" }

    private fun read(name: String): String? = File(dir, name).takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }

    /** whole or not at all: the phone can go off in the middle of it */
    private fun write(name: String, text: String) {
        dir.mkdirs()
        val new = File(dir, "$name.new")
        new.writeText(text)
        Files.move(new.toPath(), File(dir, name).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    companion object {
        const val DIR = "last_queue"
    }
}
