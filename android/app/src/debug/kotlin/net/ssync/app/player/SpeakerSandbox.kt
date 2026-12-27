package net.ssync.app.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import net.ssync.app.player.speakers.SpeakerPanel
import net.ssync.player.PlayerApiClient
import net.ssync.player.speakers.OnSpeaker
import net.ssync.player.speakers.Speaker

/** debug only: speakers that aren't there. [how]: list, asking, on, muted, fixed, trouble, none, looking */
internal object SpeakerSandbox {
    private val kitchen = Speaker("1", "Kitchen", "Sonos One", with = listOf("Bath", "Den"))
    private val all = listOf(kitchen, Speaker("2", "Living Room", "Denon AVR-X1700H"), Speaker("3", "The one behind the couch in the winter garden", "WiiM Mini"))

    fun on(how: String?): OnSpeaker? = when (how) {
        "on", "player" -> OnSpeaker(kitchen, ready = true, volume = 34)
        "muted" -> OnSpeaker(kitchen, ready = true, volume = 34, muted = true)
        "fixed" -> OnSpeaker(all[2], ready = true)
        "asking" -> OnSpeaker(all[1], ready = false)
        else -> null
    }

    @Composable
    fun Show(how: String, api: PlayerApiClient, coordinator: PlaybackCoordinator) {
        if (how == "player") return
        var on by remember { mutableStateOf(on(how)) }
        CastDeviceSheet(
            castController = rememberCastController(), api = api, baseUrl = "http://sandbox.invalid", activeItem = coordinator.activeItem, currentPositionMs = 0L,
            onCastStarted = {}, onDismiss = {}, onRemoteTarget = {},
            speakers = SpeakerPanel(
                found = if (how == "none" || how == "looking") emptyList() else all, looking = how == "looking", on = on,
                trouble = "Living Room doesn't take the sound from this phone".takeIf { how == "trouble" }, testing = "2".takeIf { how == "list" },
                connect = { on = OnSpeaker(it, ready = true, volume = 34) }, leave = { on = null }, volume = { v -> on = on?.copy(volume = v, muted = false) }, mute = { m -> on = on?.copy(muted = m) },
            ),
        )
    }
}
