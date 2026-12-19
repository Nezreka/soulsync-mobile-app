package net.ssync.app.games

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * debug only. the touch pad over a stand-in picture, for screenshots on a phone or an emulator:
 * `adb shell am start -n net.ssync.app/.games.PadSandboxActivity --es system snes`
 * extras: `system` (a console code), `edit` (true: Customize controls), `press` (ids drawn pressed,
 * comma separated: b8,dpad), `opacity` (0.15..1), `shown` (optional controls on: lstick,rstick).
 * nothing is saved; the layout you make in edit lives until the activity closes.
 */
class PadSandboxActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val system = intent.getStringExtra("system") ?: "snes"
        val edit = intent.getBooleanExtra("edit", false)
        val press = intent.getStringExtra("press").orEmpty().split(',').filter { it.isNotBlank() }.toSet()
        val opacity = intent.getStringExtra("opacity")?.toFloatOrNull() ?: 0.55f
        val shown = intent.getStringExtra("shown").orEmpty().split(',').filter { it.isNotBlank() }.toSet()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var custom by remember { mutableStateOf(PadCustom(shown = shown)) }
                var feel by remember { mutableStateOf(PadFeel(opacity = opacity)) }
                val input = remember { GameInput() }
                BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
                    val space = PadSpace(maxWidth.value, maxHeight.value, PadInsets(bottom = 16f), frameAspect = 4f / 3f)
                    val full = remember(system) { fullPadLayout(system) }
                    val base = remember(space, custom.shown) { planPad(space, full.withOptional(custom.shown)) }
                    val plan = remember(base, custom) { base.customized(custom) }
                    // the stand-in picture, where the game's would be
                    Box(
                        Modifier
                            .offset(plan.video.left.dp, plan.video.top.dp)
                            .size(plan.video.width.dp, plan.video.height.dp)
                            .background(Brush.linearGradient(listOf(Color(0xFF3E7BD6), Color(0xFF7FC36B), Color(0xFFF2D06B)))),
                        contentAlignment = Alignment.Center,
                    ) { Text(system.uppercase(), color = Color.White.copy(alpha = 0.6f), fontSize = 28.sp) }
                    when {
                        edit -> PadEditor(
                            base = base, full = full, consoleName = system.uppercase(), custom = custom, feel = feel,
                            onCustom = { custom = it }, onFeel = { feel = it }, onDone = { finish() },
                        )
                        press.isNotEmpty() -> {
                            val density = LocalDensity.current.density
                            val ink = remember(density) { PadInk(density) }
                            Canvas(Modifier.fillMaxSize()) {
                                val regs = plan.regions.map { it.scaled(density) }
                                val held = regs.filter { it.id in press }.toSet()
                                val dpadBits = if (ID_DPAD in press) (1 shl GameInput.RETRO_UP) or (1 shl GameInput.RETRO_RIGHT) else 0
                                drawPadControls(regs, plan.style, PadPressed(held, dpadBits), feel.opacity, ink, custom.turbo)
                            }
                        }
                        else -> TouchPad(plan, input, feel = feel, turbo = custom.turbo)
                    }
                }
            }
        }
    }
}
