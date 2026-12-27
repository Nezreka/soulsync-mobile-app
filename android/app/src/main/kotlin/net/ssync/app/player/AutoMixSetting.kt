package net.ssync.app.player

import androidx.compose.runtime.Composable
import net.ssync.player.AutoMix

/** what now playing says about the way into the next song. null: straight on, no fade */
fun mixLabel(prefs: DeviceDisplayPrefs): String? = when {
    prefs.autoMix == AutoMix.DJ -> "DJ mix"
    prefs.autoMix == AutoMix.SMART -> "Smart Fades"
    prefs.crossfadeSeconds > 0 -> "Crossfade ${prefs.crossfadeSeconds}s"
    else -> null
}

private fun whatItDoes(mode: AutoMix) = when (mode) {
    AutoMix.OFF -> "Songs only use the crossfade above."
    AutoMix.SMART -> "Skips the silence and the long quiet endings, then blends for the crossfade time above."
    AutoMix.DJ -> "Your server lays the next song's beats on this one's. It picks its own length, by the beat."
}

/** Settings, "Music & home": the same three modes as the web player's AutoMix */
@Composable
fun AutoMixSetting(mode: AutoMix, onPick: (AutoMix) -> Unit) {
    SettingBlock(
        "AutoMix",
        whatItDoes(mode) + if (mode == AutoMix.OFF) "" else " Songs your server hasn't listened to yet crossfade as usual, and albums play straight through.",
    ) {
        SettingChoices(AutoMix.entries.map { it to it.label }, mode, onPick = onPick)
    }
}
