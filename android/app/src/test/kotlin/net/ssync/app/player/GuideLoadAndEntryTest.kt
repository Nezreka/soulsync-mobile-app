package net.ssync.app.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** the guide builds once per open, paints from the cache, preloads, and lets you into the grid on a channel */
class GuideLoadAndEntryTest {

    private fun src(name: String): String =
        File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")

    @Test
    fun entryIsTheFirstChannelRowOnScreen() {
        val visible = listOf<Pair<Any, Int>>("hdr-favorites" to -40, "favorites:a" to -10, "favorites:b" to 60, "hdr-all" to 120)
        // a row half off the top is skipped for the next one
        assertEquals("favorites:b", GuideGridEntry.pick(visible))
        assertEquals("all:x", GuideGridEntry.pick(listOf("hdr-all" to 0, "all:x" to 30)))
        assertNull(GuideGridEntry.pick(listOf("hdr-all" to 0)))
        // only rows above the top: the first one still beats nothing
        assertEquals("all:y", GuideGridEntry.pick(listOf("all:y" to -5)))
    }

    @Test
    fun theWindowEffectLeavesTheFirstBuildToTheLoader() {
        val guide = src("GuideScreen.kt")
        val eff = guide.substringAfter("LaunchedEffect(windowStartSec, builtWindow) {").substringBefore("LaunchedEffect(api) {")
        assertTrue(eff.contains("if (builtWindow == -1L || builtWindow == windowStartSec) return@LaunchedEffect"))
    }

    @Test
    fun liveTvAsksAgainForAnotherWindow() {
        // it kept the first window's shows: after Later the rows were empty
        val guide = src("GuideScreen.kt")
        val eff = guide.substringAfter("LaunchedEffect(windowStartSec, builtWindow) {").substringBefore("LaunchedEffect(api) {")
        assertTrue(eff.contains("GuidePreload.liveTvFor(api, windowStartSec, windowEndSec)"))
        assertTrue(eff.indexOf("takeLive()\n            val rebuilt") > 0)
        assertTrue(eff.contains("} else if (liveTvEpgChannels.isNotEmpty()) {"))
    }

    @Test
    fun aFreshGuideFetchesNothingAndTheFetchIsShared() {
        val guide = src("GuideScreen.kt")
        val loader = guide.substringAfter("    LaunchedEffect(api) {\n        val (ws0, we0) = latestWindow.value")
        assertTrue(loader.contains("if (builtWindow == ws0 && GuideWarmCache.settled && GuideWarmCache.isFresh(api.baseUrl)) {"))
        assertTrue(loader.contains("GuidePreload.fetch(api, "))
        // the fetch takes the same lock the preload holds
        assertTrue(guide.contains("): GuideFetch? = lock.withLock {"))
    }

    @Test
    fun theShellPreloadsTheGuideAfterHome() {
        val shell = src("PlayerShell.kt")
        assertTrue(shell.contains("if (\"/player/guide\" !in PlayerNavPrefs.hidden.value) runCatching { GuidePreload.warm(api) }"))
    }

    @Test
    fun theGridEntersOnAChannel() {
        val guide = src("GuideScreen.kt")
        // coming back from a show's panel the remote goes to that show instead
        assertTrue(guide.contains("enter = { if (gridEntryKey != null && !goingBack[0]) gridEntryFocus else FocusRequester.Default }"))
        assertTrue(guide.contains("Modifier.focusRequester(gridEntryFocus)"))
    }
}
