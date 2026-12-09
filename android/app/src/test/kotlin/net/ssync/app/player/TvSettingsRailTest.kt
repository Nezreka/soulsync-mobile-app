package net.ssync.app.player

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Boulder: "the very last tab on the settings page in tv mode ... doesnt show any
 * text ... last one is just like a slim button". the rail was a column that
 * couldn't scroll; six pills and the header overran a tv's 540 dp, so the last
 * pill got the height that was left and its words were cut off.
 */
class TvSettingsRailTest {
    private val src = listOf(
        java.io.File("src/main/kotlin/net/ssync/app/player/SettingsScreen.kt"),
        java.io.File("app/src/main/kotlin/net/ssync/app/player/SettingsScreen.kt"),
    ).first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun everyCategoryHasALabelAndASubtitle() {
        SettingsCategory.entries.forEach {
            assertTrue("${it.name} has a label", it.label.isNotBlank())
            assertTrue("${it.name} has a subtitle", it.subtitle.isNotBlank())
        }
    }

    @Test
    fun theTvPillShowsTheLabel() {
        val pill = src.substringAfter("private fun CinemaSettingsCategoryPill(").substringBefore("    } else {")
        assertTrue("the tv pill draws category.label", pill.contains("text = category.label"))
    }

    @Test
    fun theTvRailScrollsSoNoPillIsSqueezed() {
        val rail = src.substringAfter("// Left Category Rail on TV").substringBefore("SettingsCategory.entries.forEach")
        assertTrue("the rail scrolls", rail.contains(".verticalScroll("))
        assertTrue("every category is in the rail", src.contains("SettingsCategory.entries.forEach { cat ->"))
    }
}
