package net.ssync.app.player

import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics

/**
 * a button its own press turns off for a while (added, sent, busy, at the end).
 * clickable(enabled = false) stops being a place for a tv remote: standing on
 * it, the remote falls somewhere else on the page. this one only does nothing.
 */
internal fun Modifier.clickableWhile(can: Boolean, label: String? = null, role: Role? = null, onClick: () -> Unit): Modifier =
    then(if (can) Modifier else Modifier.semantics { disabled() })
        .clickable(onClickLabel = label, role = role) { if (can) onClick() }
