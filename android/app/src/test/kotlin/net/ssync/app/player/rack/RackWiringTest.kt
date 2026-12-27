package net.ssync.app.player.rack

import java.io.File
import net.ssync.player.fx.Effect
import net.ssync.player.skins.Skin
import net.ssync.player.skins.SkinShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RackWiringTest {
    private fun src(name: String) = File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")
    private val units = src("rack/RackUnits.kt")

    @Test
    fun `every key and knob is a real one`() {
        for (action in listOf("c.toggleShuffle()", "c.skipPrevious()", "c.togglePlayPause()", "c.skipNext()", "c.cycleRepeatMode()", "c.startOverAudio()", "c.cycleSpeed()", "p.onDismiss", "p.onLike", "p.onCast", "eq.slide(", "eq.preset(", "audio.turn(v)"))
            assertTrue(action, units.contains(action))
        for (e in Effect.entries) assertTrue(e.name, units.contains("Effect.${e.name}"))
        assertTrue(units.contains("balance = "))
        assertTrue("More has the rest", src("PhoneNowPlaying.kt").contains("RackPlayer(s.coordinator, s.p, s.scene, s.held, s.clock, ways, s.onMore,"))
    }

    @Test
    fun `a slider or a knob is kept once, when it's let go`() {
        // each step is heard at once, the file is written at the end
        assertTrue(units.contains("eq.slide(i, v, kept = false)"))
        assertEquals("the sliders by finger and by remote, five effects by one, and the balance", 4, Regex("eq\\.keep\\(\\)").findAll(units).count())
        assertTrue(Regex("eq\\.set\\(false\\)").findAll(units).count() == 2)
    }

    @Test
    fun `whole players come with a small picture and a place of their own`() {
        val scene = src("skins/SkinScene.kt")
        val phone = src("PhoneNowPlaying.kt")
        for (stage in Skin.WHOLE) {
            assertTrue(stage, scene.contains("\"$stage\" -> net.ssync.app.player.$stage."))
            if (stage != "desktop") assertTrue(stage, phone.contains("skin.stage == \"$stage\""))
            assertTrue(stage, SkinShelf.ALL.count { it.stage == stage } >= 5)
        }
    }
}
