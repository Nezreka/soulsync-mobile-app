package net.ssync.app.player

import androidx.compose.runtime.Composable
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.SongSize

private fun label(kbps: Int) = if (kbps == SongSize.ORIGINAL) "Original" else "$kbps kbps"

/** Settings, "Music & home": the size songs are streamed in on this device. [made]: the server's sizes; none, no rows */
@Composable
internal fun SongSizeRows(prefs: DeviceDisplayPrefs, made: List<Int>, onChange: ((DeviceDisplayPrefs) -> DeviceDisplayPrefs) -> Unit) {
    if (made.isEmpty()) return
    val sizes = (listOf(SongSize.ORIGINAL) + made).map { it to label(it) }
    val tv = LocalIsTv.current
    SettingBlock(
        if (tv) "Music quality" else "Music quality on Wi-Fi",
        "Original is the file as it is in your library. A smaller size is made by your server, from the next song on.",
    ) {
        SettingChoices(sizes, prefs.songKbpsWifi) { size -> onChange { it.copy(songKbpsWifi = size) } }
    }
    SettingsDivider()
    // a tv has no mobile data
    if (tv) return
    SettingBlock(
        "Music quality on mobile data",
        "An hour of music is about ${perHour(prefs.songKbpsMobile)}. A song that's already on this phone is played as it is.",
    ) {
        SettingChoices(sizes, prefs.songKbpsMobile) { size -> onChange { it.copy(songKbpsMobile = size) } }
    }
    SettingsDivider()
}

/** a lossless cd rip is around 900 kbps */
internal fun perHour(kbps: Int): String = when (kbps) {
    SongSize.ORIGINAL -> "400 MB in lossless, more in hi-res"
    else -> "${(kbps * 3600 / 8 / 1000 + 5) / 10 * 10} MB"
}
