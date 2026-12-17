package net.ssync.app.player.city

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * a pack change never mixes the old city.json with the new art. dec 16: the
 * shield kept an hour-old city.json while the server's pack changed, and drew
 * the new world-night-29 (y 528, h 552) into the old box (y 450, h 630):
 * stretched and up to 78 px off
 */
class CityPackFreshnessTest {
    private fun src(path: String): String = File("src/main/kotlin/net/ssync/app/player/$path").readText().replace("\r\n", "\n")

    private fun pack(version: String, h: Double = 552.0) = CityPack(
        version = version, tile = 1080, tiles = 36, seed = 7, plan = CityLogic.Plan(),
        layers = mapOf(
            "world-night-29" to CityPack.Entry("tiles/world-night-29.png", 0.0, 528.0, 1080.0, h),
            "water-day-3" to CityPack.Entry("tiles/water-day-3.png", 0.0, 900.0, 1080.0, 180.0),
        ),
        sprites = mapOf(
            "find-6" to CityPack.Sprite("sprites/find-6.png", 34.0, 32.0),
            // one file, two shapes: no box to check it against
            "a" to CityPack.Sprite("sprites/odd.png", 40.0, 20.0),
            "b" to CityPack.Sprite("sprites/odd.png", 20.0, 40.0),
        ),
        herd = null, audio = "audio/city-pad.wav",
    )

    // ------------------------------------------------------------ the server's answer

    @Test
    fun aConflictIsAStalePack() {
        assertTrue(PackFreshness.staleAnswer(409))
        assertTrue(PackFreshness.staleAnswer(410))
        for (code in listOf(200, 304, 404, 503)) assertFalse(PackFreshness.staleAnswer(code))
        assertEquals("2db8feed8519fb4f", PackFreshness.servedVersion("""{"status": "stale", "version": "2db8feed8519fb4f"}"""))
        assertNull(PackFreshness.servedVersion("""{"status": "downloading"}"""))
        assertNull(PackFreshness.servedVersion(null))
    }

    @Test
    fun everyFileOfThePackCarriesItsVersion() {
        assertEquals("http://s/static/screensaver/roku/fhd/tiles/a.png?v=abc", CityPack.artUrl("http://s/", "fhd", "tiles/a.png", "abc"))
        assertEquals("http://s/static/screensaver/roku/audio/city-pad.wav?v=abc", CityPack.audioUrl("http://s", "audio/city-pad.wav", "abc"))
        assertEquals("http://s/static/screensaver/roku/audio/city-pad.wav", CityPack.audioUrl("http://s", "audio/city-pad.wav"))
    }

    // ------------------------------------------------------------ the image's shape

    @Test
    fun theOldBoxRefusesTheNewTile() {
        // the shield's case: the new tile (1080 x 552) in the old box (1080 x 630)
        assertFalse(PackFreshness.shapeAgrees(1080, 552, 1080.0, 630.0))
        assertFalse(PackFreshness.shapeAgrees(720, 368, 1080.0, 630.0))
        assertTrue(PackFreshness.shapeAgrees(1080, 552, 1080.0, 552.0))
        // the 2/3 cut rounds each side: never a false alarm (the live pack's worst is 48% of the slack)
        assertTrue(PackFreshness.shapeAgrees(720, 368, 1080.0, 552.0))
        assertTrue(PackFreshness.shapeAgrees(23, 21, 34.0, 32.0))
        assertTrue(PackFreshness.shapeAgrees(31, 17, 46.0, 26.0))
        assertTrue(PackFreshness.shapeAgrees(19, 37, 28.0, 56.0))
        // 2% off on a big tile is another image
        assertFalse(PackFreshness.shapeAgrees(1080, 541, 1080.0, 552.0))
    }

    @Test
    fun theBoxesComeFromTheIndex() {
        val boxes = PackFreshness.boxes(pack("v1"))
        assertEquals(1080.0 to 552.0, boxes["tiles/world-night-29.png"])
        assertEquals(34.0 to 32.0, boxes["sprites/find-6.png"])
        assertFalse(boxes.containsKey("sprites/odd.png"))
    }

    // ------------------------------------------------------------ reading city.json again

    @Test
    fun aStaleAnswerReadsCityJsonAgainAtOnce() {
        CityPacks.seed("http://s", pack("v1"), now = 0)
        assertEquals(SaverPath.Pack.PRESENT, CityPacks.stateAt("http://s", 1_000))
        val before = CityPacks.stale.value
        assertTrue(CityPacks.markStale("http://s", "v1", "v2", now = 1_000))
        assertEquals(SaverPath.Pack.UNKNOWN, CityPacks.stateAt("http://s", 1_000))
        assertEquals(before + 1, CityPacks.stale.value)
        // the pack held meanwhile is still there to draw from (its own art only)
        assertEquals("v1", CityPacks.pack("http://s")?.version)
    }

    @Test
    fun aLateAnswerForAPackAlreadyReplacedChangesNothing() {
        CityPacks.seed("http://s", pack("v2"), now = 0)
        val before = CityPacks.stale.value
        // the old view's last tile, after the new pack is in
        assertFalse(CityPacks.markStale("http://s", "v1", "v2", now = 1_000))
        assertFalse(CityPacks.markStale("http://s", "v2", "v2", now = 1_000))
        assertFalse(CityPacks.markStale("http://other", "v2", "v3", now = 1_000))
        assertEquals(SaverPath.Pack.PRESENT, CityPacks.stateAt("http://s", 1_000))
        assertEquals(before, CityPacks.stale.value)
    }

    @Test
    fun aBadShapeReadsCityJsonAgainButNeverInALoop() {
        CityPacks.seed("http://s", pack("v1"), now = 0)
        assertTrue(CityPacks.markStale("http://s", "v1", null, now = 1_000))
        // city.json read again: the same pack (the file is just cut oddly)
        CityPacks.seed("http://s", pack("v1"), now = 2_000)
        assertTrue(CityPacks.markStale("http://s", "v1", null, now = 3_000))
        assertFalse(CityPacks.markStale("http://s", "v1", null, now = 3_000 + CityPacks.SHAPE_RECHECK_MS - 1))
        assertTrue(CityPacks.markStale("http://s", "v1", null, now = 3_000 + CityPacks.SHAPE_RECHECK_MS))
        // the server saying so is never held back
        assertTrue(CityPacks.markStale("http://s", "v1", "v2", now = 3_001 + CityPacks.SHAPE_RECHECK_MS))
    }

    // ------------------------------------------------------------ the wiring

    @Test
    fun theArtNeverDrawsAnotherPacksImage() {
        val art = src("city/CityArt.kt")
        val fetch = art.substringAfter("private fun fetch(").substringBefore("private fun staleNow(")
        // the 409 is read before a success, and the shape before the bitmap is handed back
        assertTrue(fetch.indexOf("PackFreshness.staleAnswer(res.code)") in 0 until fetch.indexOf("res.isSuccessful"))
        assertTrue(fetch.contains("PackFreshness.shapeAgrees(bmp.width, bmp.height, box.first, box.second)"))
        assertTrue(art.contains("if (closed.get() || stale.get() ||"))
        val view = src("city/CityView.kt")
        assertTrue(view.contains("PackFreshness.boxes(pack)"))
        assertTrue(view.contains("CityPacks.markStale(serverUrl, pack.version, served)"))
        val saver = src("city/CitySaver.kt")
        assertTrue(saver.contains("CityPack.audioUrl(serverUrl, audio, version)"))
        val host = src("ScreensaverHost.kt")
        assertTrue(host.contains("LaunchedEffect(baseUrl, sceneId, stalePack)"))
    }
}
