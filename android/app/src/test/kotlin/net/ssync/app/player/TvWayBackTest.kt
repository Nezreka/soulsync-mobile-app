package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Back on a tv comes to the card you left. a page that opens on play took the focus back to the top (Dec 26, audiobooks) */
class TvWayBackTest {
    private val dir = File("src/main/kotlin/net/ssync/app/player")
    private fun file(name: String) = File(dir, name).readText().replace("\r\n", "\n")

    @Test
    fun aPagesOwnStartWaitsForTheCard() {
        val body = file("TvDetailParts.kt").substringAfter("internal fun FocusOnOpen(").substringBefore("target.requestFocus()")
        assertTrue(body.contains("cards?.back != null && cards.focus !== target"))
        assertTrue(body.contains("if (cards.isBack || cards.acted || userActed()) return@LaunchedEffect"))
    }

    @Test
    fun everyPageWithCardsToOpenKnowsThem() {
        val marked = mapOf(
            "ListeningScreens.kt" to 1, // every card of it is a ListenCard
            "TvCinemaDetailScreens.kt" to 3,
            "CinemaMusicDetailScreens.kt" to 2,
            "PersonScreen.kt" to 5,
        )
        for ((name, cards) in marked) {
            val text = file(name)
            assertEquals(name, cards, Regex("\\.keptCard\\(").findAll(text).count())
            // a card off the screen can't take the focus: its list comes back with it
            assertTrue("$name keeps no list", text.contains("keptList("))
        }
    }

    @Test
    fun noTwoShelvesOfAPageShareAList() {
        for (name in listOf("ListeningScreens.kt", "TvCinemaDetailScreens.kt", "CinemaMusicDetailScreens.kt", "PersonScreen.kt")) {
            for (screen in file(name).split("\n@Composable\n")) {
                val names = Regex("keptList\\(\"([^\"]+)\"\\)").findAll(screen).map { it.groupValues[1] }.toList()
                assertEquals(name, names.distinct(), names)
            }
        }
    }
}
