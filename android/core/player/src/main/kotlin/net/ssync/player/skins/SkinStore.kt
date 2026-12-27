package net.ssync.player.skins

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray

/** the skins of your own, as one text in the device's settings */
object SkinStore {
    /** more than this and the list is slow to look through */
    const val MOST = 60
    private val json = Json { ignoreUnknownKeys = true }

    /** one broken entry costs that one, not all of them */
    fun read(text: String?): List<Skin> {
        val rows = runCatching { json.parseToJsonElement(text.orEmpty()) as? JsonArray }.getOrNull() ?: return emptyList()
        return rows.mapNotNull { row -> runCatching { json.decodeFromJsonElement(Skin.serializer(), row) }.getOrNull()?.takeIf { it.problem() == null } }
            .distinctBy { it.id }.take(MOST)
    }

    fun write(own: List<Skin>): String = json.encodeToString(ListSerializer(Skin.serializer()), own)

    /** [skin] as one of your own. an id the shelf or another of yours has gets a new one */
    fun add(own: List<Skin>, skin: Skin): Pair<List<Skin>, Skin> {
        val taken = (SkinShelf.ALL + own).map { it.id }
        val mine = if (skin.id in taken) skin.copy(id = SkinShelf.idFor(skin.name, taken)) else skin
        return (listOf(mine) + own).take(MOST) to mine
    }

    /** a change to the skin that's on. one from the shelf stays as it is: the change makes a copy of yours */
    fun change(own: List<Skin>, on: Skin, by: (Skin) -> Skin): Pair<List<Skin>, Skin> {
        val next = by(on)
        if (own.any { it.id == on.id }) return own.map { if (it.id == on.id) next.copy(id = on.id) else it } to next.copy(id = on.id)
        val name = "My ${on.name}".take(40)
        return add(own, next.copy(id = SkinShelf.idFor(name, (SkinShelf.ALL + own).map { it.id }), name = name, by = "You"))
    }

    fun remove(own: List<Skin>, id: String): List<Skin> = own.filterNot { it.id == id }
}
