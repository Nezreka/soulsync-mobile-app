package net.ssync.app.player.skins

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import net.ssync.app.player.PlayerDevicePrefs
import net.ssync.player.Reply
import net.ssync.player.orNull
import net.ssync.player.skins.SharedSkin
import net.ssync.player.skins.Skin
import net.ssync.player.skins.SkinClient
import net.ssync.player.skins.SkinStore

/**
 * the looks people on this server share. a tap puts one on to see how it is
 * with your song, and it's only copied here when you leave with it on.
 */
internal class SkinGallery(private val server: SkinClient) {
    /** null: an older server, or none to reach */
    private var all by mutableStateOf<List<SharedSkin>?>(null)

    /** somebody's look that's on for now */
    var trying by mutableStateOf<SharedSkin?>(null)

    val open: Boolean get() = all != null

    suspend fun load() {
        server.shared().orNull()?.let { all = it }
    }

    /** the ones you don't have */
    fun offered(own: List<Skin>): List<SharedSkin> = SkinStore.offered(own, all.orEmpty())

    /** the shared one that [on] is, if it's yours */
    fun yours(on: Skin): SharedSkin? = trying.let { now -> if (now != null) now.takeIf { it.yours } else all?.firstOrNull { it.yours && it.id == on.id } }

    /** the look that's on becomes one of your own */
    fun keep() {
        val now = trying ?: return
        trying = null
        PlayerDevicePrefs.update {
            val (own, mine) = SkinStore.add(SkinStore.read(it.ownSkins), now.skin)
            it.copy(ownSkins = SkinStore.write(own), skin = mine.id)
        }
    }

    /** [on] for everyone here, called [name]. what to say about it */
    suspend fun share(own: List<Skin>, on: Skin, name: String): String = withContext(NonCancellable) {
        // whoever closes the picker right after still gets the new name here
        val again = yours(on) != null
        val (next, named) = if (again) own to on else SkinStore.name(own, on, name, all.orEmpty().filter { it.yours }.map { it.id })
        when (val said = server.share(named)) {
            is Reply.Ok -> {
                if (!again) PlayerDevicePrefs.update { it.copy(ownSkins = SkinStore.write(next), skin = named.id) }
                load()
                if (again) "Everyone gets the new ${named.name} now" else "Everyone on this server can use ${named.name} now"
            }
            else -> words(said, "Couldn't share it. Try again in a moment.")
        }
    }

    suspend fun unshare(one: SharedSkin): String = when (val said = server.unshare(one.id)) {
        is Reply.Ok -> {
            if (trying == one) trying = null
            load()
            "${one.skin.name} isn't shared any more"
        }
        else -> words(said, "Couldn't take it back. Try again in a moment.")
    }

    private fun words(said: Reply<*>, or: String): String =
        (said as? Reply.Refused)?.error?.takeIf { it.isNotBlank() }?.replaceFirstChar { it.uppercase() } ?: or
}
