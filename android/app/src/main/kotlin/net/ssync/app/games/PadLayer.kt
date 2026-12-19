package net.ssync.app.games

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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

/** [version] moves when a layout is saved, so the saved one is read again */
@Composable
internal fun rememberPadSetup(space: PadSpace, system: String, touchOn: Boolean, version: Int): PadSetup {
    val full = remember(system) { fullPadLayout(system) }
    val mode = remember(space) { planPad(space, null).mode }
    val key = PadCustom.key(system, mode)
    val custom = remember(key, version) { PadCustom.fromJson(PlayerDevicePrefs.padLayout(key)) }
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

/** the editor over the game, saving each change as it's made */
@Composable
internal fun PadEditorLayer(setup: PadSetup, consoleName: String, prefs: DeviceDisplayPrefs, onSaved: () -> Unit, onDone: () -> Unit) {
    PadEditor(
        base = setup.base,
        full = setup.full,
        consoleName = consoleName,
        custom = setup.custom,
        feel = prefs.padFeel(),
        onCustom = { next ->
            PlayerDevicePrefs.setPadLayout(setup.key, if (next.isDefault) null else next.toJson())
            onSaved()
        },
        onFeel = { f ->
            PlayerDevicePrefs.update {
                it.copy(
                    touchPadOpacity = f.opacity,
                    touchPadHaptics = f.haptics,
                    touchPadFloatingSticks = f.floatingSticks,
                    touchPadDiagonals = f.dpadDiagonals,
                )
            }
        },
        onDone = onDone,
    )
}
