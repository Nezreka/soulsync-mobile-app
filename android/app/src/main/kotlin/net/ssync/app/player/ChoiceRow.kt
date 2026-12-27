package net.ssync.app.player

import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties

/** the list on the left of a tv settings page. null: there is none (a phone) */
internal val LocalSettingsRail = staticCompositionLocalOf<FocusRequester?> { null }

/**
 * One setting's row on a remote: Right stops at its end, Left at its start
 * goes to the list. On its own the focus went to the nearest choice of
 * another setting, one OK away from changing it (Dec 26, on a shield).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.choiceRow(): Modifier {
    val rail = LocalSettingsRail.current
    return focusProperties {
        exit = { way ->
            when (way) {
                FocusDirection.Right -> FocusRequester.Cancel
                FocusDirection.Left -> rail ?: FocusRequester.Default
                else -> FocusRequester.Default
            }
        }
    }.focusGroup()
}
