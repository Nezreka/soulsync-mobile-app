package net.ssync.app.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** a new profile, or a friend's place, starts with nothing of the last one's */
class WarmCacheForgetTest {
    private fun src(): String =
        listOf("src/main/kotlin", "app/src/main/kotlin").map { File("$it/net/ssync/app/player/HomeScreen.kt") }
            .first { it.exists() }.readText()

    @Test
    fun `everything kept warm is forgotten`() {
        val cache = src().substringAfter("internal object HomeWarmCache {").substringBefore("\n}")
        val forget = cache.substringAfter("fun forgetProfile() {").substringBefore("\n    }")
        val kept = Regex("""(?m)^ {4}va[lr] (\w+)""").findAll(cache).map { it.groupValues[1] }.toSet()
        // logos go by tmdb id, the same for everyone; the own-page libraries follow the catalogue
        val left = kept.filter { !Regex("""\b$it( = |\.clear)""").containsMatchIn(forget) } - setOf("resolvedLogos", "ownPageLibraries")
        assertTrue(kept.size > 25)
        assertEquals(emptyList<String>(), left)
    }

    @Test
    fun `a friend's home has only rows of what they share`() {
        assertTrue(listOf("live-guide", "discovery-playlists", "youtube", "podcasts").all(VisitNav::hidesRow))
        assertFalse(listOf("continue", "recent-movies", "new-episodes", "recent-music", "collections").any(VisitNav::hidesRow))
    }
}
