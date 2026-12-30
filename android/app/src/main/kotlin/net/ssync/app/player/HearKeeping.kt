package net.ssync.app.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.ssync.player.HearResult
import net.ssync.player.HearWish
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient

/**
 * keep a found song: like it, or wish for it when it isn't here. the same two
 * buttons over the lock screen and on the Hear page.
 *
 * the phone only says which song. the server looks up the rest, and when it
 * isn't sure it says no: its words are the note under the buttons.
 */
internal class HearKeeping(
    private val scope: CoroutineScope,
    private val song: HearResult,
    private val onLike: suspend (HearResult, Boolean) -> MusicApiResult<Boolean>,
    private val onWish: suspend (HearResult) -> MusicApiResult<HearWish>,
    private val onDeviceRevoked: () -> Unit,
    private val onHeart: (Boolean) -> Unit = {},
) {
    constructor(
        scope: CoroutineScope, song: HearResult, api: PlayerApiClient, onDeviceRevoked: () -> Unit, onHeart: (Boolean) -> Unit = {},
    ) : this(scope, song, api.hear::like, api.hear::wish, onDeviceRevoked, onHeart)

    enum class Doing { LIKE, WISH }

    /** null: this server has no such button */
    var liked by mutableStateOf(song.liked)
        private set
    var wanted by mutableStateOf(song.wanted.takeIf { !song.inLibrary })
        private set
    var doing by mutableStateOf<Doing?>(null)
        private set
    var note by mutableStateOf<String?>(null)
        private set

    val any: Boolean get() = liked != null || wanted != null

    /** the song with what was done to it, for the next page that shows it */
    val now: HearResult get() = song.copy(liked = liked, wanted = wanted ?: song.wanted)

    fun like() {
        val on = !(liked ?: return)
        ask(Doing.LIKE, { onLike(song, on) }) {
            liked = it
            onHeart(it)
        }
    }

    fun wish() {
        if (wanted != false) return
        ask(Doing.WISH, { onWish(song) }) {
            wanted = !it.owned
            note = it.says()
        }
    }

    private fun <T> ask(what: Doing, send: suspend () -> MusicApiResult<T>, done: (T) -> Unit) {
        // one at a time: a second tap is impatience, not another wish
        if (doing != null) return
        doing = what
        note = null
        scope.launch {
            val said = send()
            doing = null
            when (said) {
                is MusicApiResult.Success -> done(said.data)
                is MusicApiResult.Error -> note = said.message
                MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            }
        }
    }
}
