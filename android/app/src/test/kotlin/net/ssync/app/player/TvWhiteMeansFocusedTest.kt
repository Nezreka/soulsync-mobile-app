package net.ssync.app.player

import androidx.compose.ui.graphics.Color
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** on a tv white means focused: only the focused control is white, nothing rests white */
class TvWhiteMeansFocusedTest {

    private val dir = File("src/main/kotlin/net/ssync/app/player")

    private fun src(name: String) = File(dir, name).readText().replace("\r\n", "\n")

    @Test
    fun aWhiteRestBecomesTheAccentAndOtherRestsStay() {
        assertTrue(TvFocusLook.isLight(Color.White))
        assertTrue(TvFocusLook.isLight(Color.White.copy(alpha = 0.92f)))
        assertFalse(TvFocusLook.isLight(Color.White.copy(alpha = 0.12f)))
        assertFalse(TvFocusLook.isLight(Color.Transparent))
        assertEquals(TvFocusLook.PrimaryRest, TvFocusLook.rest(Color.White))
        val quiet = Color.Black.copy(alpha = 0.4f)
        assertEquals(quiet, TvFocusLook.rest(quiet))
    }

    @Test
    fun everyTvReachableMaterialButtonIsTvAware() {
        // a material button with dpadFocusable is one a tv reaches: it must use the tv-aware wrapper
        val call = Regex("""(?<![\w.])(OutlinedButton|TextButton|Button)\(""")
        val misses = mutableListOf<String>()
        dir.listFiles { f -> f.name.endsWith(".kt") && f.name != "TvFocusFill.kt" }!!.forEach { f ->
            val s = f.readText()
            for (m in call.findAll(s)) {
                var i = m.range.last + 1
                var depth = 1
                var inStr = false
                while (i < s.length && depth > 0) {
                    val ch = s[i]
                    if (ch == '"' && s[i - 1] != '\\') inStr = !inStr
                    else if (!inStr) {
                        if (ch == '(') depth++ else if (ch == ')') depth--
                    }
                    i++
                }
                if ("dpadFocusable" in s.substring(m.range.last + 1, i)) {
                    misses += "${f.name}:${s.substring(0, m.range.first).count { it == '\n' } + 1}"
                }
            }
        }
        assertEquals(emptyList<String>(), misses)
    }

    @Test
    fun theSharedTvButtonsNeverRestWhite() {
        val hero = src("TvDetailParts.kt").substringAfter("internal fun TvHeroButton(").substringBefore("\n}\n")
        assertFalse(hero.contains("primary -> Color.White.copy(alpha = 0.92f)"))
        val action = src("TvCinemaDetailScreens.kt").substringAfter("private fun TvDetailActionButton(").substringBefore("\n}\n")
        assertFalse(action.contains("primary -> Color.White\n"))
        assertTrue(action.contains("focused -> TvFocusLook.Focus"))
        assertTrue(action.contains("primary -> TvFocusLook.PrimaryRest"))
        val still = src("StillWatchingPrompt.kt")
        assertTrue(still.contains("primary && isTv -> TvFocusLook.PrimaryRest"))
    }

    @Test
    fun thePlayButtonsRestInTheAccentOnATv() {
        val hud = src("VideoPlayerOverlay.kt")
        // play, the big play, leave party; back 10 and forward 10 (start over has its own)
        assertEquals(3, Regex("""\.hudPlayFill\(\)""").findAll(hud).count())
        assertEquals(2, Regex("""\.hudRoundFill\(\)""").findAll(hud).count())
        assertTrue(src("ResumeControls.kt").contains(".hudRoundFill()"))
        assertFalse(Regex("""\.background\(Color\.White\)\n\s+\.focusRequester\(playPauseFocus\)""").containsMatchIn(hud))
        assertFalse(hud.contains(".background(Color.White.copy(alpha = 0.14f))\n"))
        assertTrue(hud.contains(".tvFocusFill(CircleShape, HudPillRest, HudPillRest)"))
        val sheet = src("AudioNowPlayingSheet.kt")
        assertEquals(2, Regex("""\.tvFocusFill\(CircleShape, Color\.White, TvFocusLook\.PrimaryRest, Color\.White\)""").findAll(sheet).count())
    }

    @Test
    fun aSelfPaintedControlTurnsTheWashOff() {
        val dpad = File("../feature/pairing/src/main/kotlin/net/ssync/pairing/ui/DpadFocusable.kt").readText()
        // dpadFocusable leaves its wash off over a self-painted control (the local, or a tvFocusFill below it)
        assertTrue(dpad.contains("if (!scaleOnFocus && (currentValueOf(LocalTvSolidFocus) || paintsOwnFocus())) return"))
        // the tv-wide click indication too (a tvFocusFill above it)
        assertTrue(dpad.contains("if (currentValueOf(LocalTvSolidFocus) || findNearestAncestor(TV_SOLID_FOCUS_KEY) != null) return"))
        assertTrue(src("TvFocusFill.kt").contains("override val traverseKey: Any = TV_SOLID_FOCUS_KEY"))
        val fill = src("TvFocusFill.kt")
        assertEquals(3, Regex("""CompositionLocalProvider\(LocalTvSolidFocus provides true, LocalRippleConfiguration provides null\)""").findAll(fill).count())
    }
}
