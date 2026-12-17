package net.ssync.app.player.city

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** the native city is wired into the screensaver host without losing what the web view saver did */
class CityWiringTest {
    private fun src(path: String): String = File("src/main/kotlin/net/ssync/app/player/$path").readText().replace("\r\n", "\n")

    @Test
    fun theHostPicksNativeOrTheWebPage() {
        val host = src("ScreensaverHost.kt")
        assertTrue(Regex("""val path = net\.ssync\.app\.player\.city\.SaverPath\.choose\(\n\s+sceneId, if \(held\) net\.ssync\.app\.player\.city\.SaverPath\.Pack\.PRESENT else cityPack,""").containsMatchIn(host))
        // the web view is still the path for every other scene and an older server
        assertTrue(Regex("""SaverPath\.Path\.WEB -> androidx\.compose\.runtime\.key\(url\) \{\n\s+ScreensaverWebView\(url, saverClient, onDrawn = \{ drawn = true \}\)""").containsMatchIn(host))
        assertTrue(Regex("""SaverPath\.Path\.NATIVE -> net\.ssync\.app\.player\.city\.CityPacks\.pack\(baseUrl\)\?\.let""").containsMatchIn(host))
    }

    @Test
    fun theCityIsSilentOverMusicAndATapWakes() {
        val host = src("ScreensaverHost.kt")
        assertTrue(host.contains("val sound = Screensaver.audio(context) && !musicPlaying"))
        assertTrue(host.contains("onTouch = { Screensaver.open = false; Screensaver.noteActivity() }"))
        assertTrue(src("city/CitySaver.kt").contains("if (sound && pack.audio != null) key(serverUrl, pack.version, pack.audio) {"))
    }

    @Test
    fun watchingAVideoKeepsTheIdleClockFromRunning() {
        val host = src("ScreensaverHost.kt")
        // each tick while a video plays counts as activity, so a buffer or the
        // gap to the next video can't open the saver mid-watch
        assertTrue(host.contains("if (isBlocked) Screensaver.noteActivity()\n            val minutes = Screensaver.idleMinutes(context, isTv)"))
        assertTrue(Regex("""LaunchedEffect\(blocked\) \{\n\s+if \(blocked\) Screensaver\.open = false\n(\s+//.*\n)*\s+Screensaver\.noteActivity\(\)""").containsMatchIn(host))
    }

    @Test
    fun theTvsOwnSaverStaysHeldOffWhileOursShows() {
        val host = src("ScreensaverHost.kt")
        assertTrue(host.contains("view.keepScreenOn = isTv && minutes > 0 && !tooLong && !didntStart"))
        assertTrue(host.contains("const val HOLD_MS = 2 * 60 * 60_000L"))
    }

    @Test
    fun theMarqueeShowsWhatsPlaying() {
        val shell = src("PlayerShell.kt")
        assertTrue(shell.contains("marqueeTitle = saverItem?.takeIf { coordinator.isPlaying }?.title.orEmpty(),"))
        assertTrue(src("city/CitySaver.kt").contains("LaunchedEffect(marquee) { driver.scene.marquee = marquee }"))
    }

    @Test
    fun theCityNeverTakesFocus() {
        // any key wakes the app through MainActivity; the views must not take the remote's focus
        val view = src("city/CityView.kt")
        assertTrue(Regex("""class CitySurfaceView[\s\S]*?isFocusable = false\n\s+isFocusableInTouchMode = false""").containsMatchIn(view))
    }
}
