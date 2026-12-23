package net.ssync.app.games

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import net.ssync.app.player.DeviceDisplayPrefs
import net.ssync.app.player.PlayerDevicePrefs

/**
 * The touch pad a game gets on this phone right now: the planner's pad for
 * the window with the console's extras you turned on ([base]), and your own
 * layout over it ([plan]). Kept out of the game screen's big composable (the
 * Shield's ART register limit).
 */
internal class PadSetup(
    val full: PadLayout,
    val base: PadPlan,
    val plan: PadPlan,
    val custom: PadCustom,
    val key: String,
)

/** layouts changed and not written yet, by their key: a drag is sixty changes a second, one write */
private val unsaved = HashMap<String, PadCustom>()

private fun saveLayouts() {
    for ((key, c) in unsaved) PlayerDevicePrefs.setPadLayout(key, if (c.isDefault) null else c.toJson())
    unsaved.clear()
}

/** [version] moves when a layout is saved, so the saved one is read again */
@Composable
internal fun rememberPadSetup(space: PadSpace, system: String, touchOn: Boolean, version: Int): PadSetup {
    val full = remember(system) { fullPadLayout(system) }
    val mode = remember(space) { planPad(space, null).mode }
    val key = PadCustom.key(system, mode)
    val custom = remember(key, version) { unsaved[key] ?: PadCustom.fromJson(PlayerDevicePrefs.padLayout(key)) }
    val base = remember(space, full, custom.shown, touchOn) { planPad(space, if (touchOn) full.withOptional(custom.shown) else null) }
    val plan = remember(base, custom, touchOn) { if (touchOn) base.customized(custom) else base }
    return PadSetup(full, base, plan, custom, key)
}

internal fun DeviceDisplayPrefs.padFeel() = PadFeel(
    opacity = touchPadOpacity,
    haptics = touchPadHaptics,
    floatingSticks = touchPadFloatingSticks,
    dpadDiagonals = touchPadDiagonals,
)

/** the editor over the game: a change shows at once, and is saved when the finger rests */
@Composable
internal fun PadEditorLayer(setup: PadSetup, consoleName: String, prefs: DeviceDisplayPrefs, onSaved: () -> Unit, onDone: () -> Unit) {
    var feel by remember { mutableStateOf(prefs.padFeel()) }
    fun saveFeel() {
        val f = feel
        if (f != PlayerDevicePrefs.state.value.padFeel()) PlayerDevicePrefs.update {
            it.copy(
                touchPadOpacity = f.opacity,
                touchPadHaptics = f.haptics,
                touchPadFloatingSticks = f.floatingSticks,
                touchPadDiagonals = f.dpadDiagonals,
            )
        }
    }
    LaunchedEffect(setup.custom, feel) {
        delay(400)
        saveLayouts()
        saveFeel()
    }
    DisposableEffect(Unit) {
        onDispose {
            saveLayouts()
            saveFeel()
        }
    }
    PadEditor(
        base = setup.base,
        full = setup.full,
        consoleName = consoleName,
        custom = setup.custom,
        feel = feel,
        onCustom = { next ->
            unsaved[setup.key] = next
            onSaved()
        },
        onFeel = { feel = it },
        onDone = onDone,
    )
}
