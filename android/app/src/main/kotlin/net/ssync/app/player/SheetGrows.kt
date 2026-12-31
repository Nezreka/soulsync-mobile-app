package net.ssync.app.player

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged

/**
 * most sheets open with a heading and get the rest from the server. when that
 * came in the moment the sheet had finished sliding up, nobody moved it any
 * further: it stood still at the height of its heading, with the buttons
 * under the edge of the screen
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SheetState.growsWithItsPage(): Modifier {
    var height by remember(this) { mutableIntStateOf(0) }
    LaunchedEffect(this, height) {
        // on its way out, or not shown yet: it isn't called back
        if (height > 0 && targetValue == SheetValue.Expanded) expand()
    }
    return Modifier.onSizeChanged { height = it.height }
}
