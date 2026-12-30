package net.ssync.app.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import net.ssync.pairing.PairingScreen
import net.ssync.pairing.PairingViewModel
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.storage.PairedServerRecord
import net.ssync.storage.ServerVault

/**
 * debug only. `adb shell am start -n net.ssync.app/.player.PairingSandboxActivity --ez tv false --es code ABCD...`:
 * the real first pairing screen as a phone (or tv) at whatever size the screen is,
 * for checking it on handheld sizes (`wm size`). nothing is saved.
 */
class PairingSandboxActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tv = intent.getBooleanExtra("tv", false)
        val code = intent.getStringExtra("code").orEmpty()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalIsTv provides tv) {
                    val vm = remember {
                        PairingViewModel(vault = object : ServerVault {
                            override suspend fun load(): PairedServerRecord? = null
                            override suspend fun save(record: PairedServerRecord) = Unit
                            override suspend fun clear() = Unit
                        }).also { if (code.isNotBlank()) it.onCodeChanged(code) }
                    }
                    PairingScreen(viewModel = vm, onPaired = {}, onTryDemo = {})
                }
            }
        }
    }
}
