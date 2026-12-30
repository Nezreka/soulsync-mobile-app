package net.ssync.app

import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FireTvTileTest {
    /**
     * fire tv never reads the banner of an app that isn't from amazon's store. it squeezes the icon
     * into a square on a grey card, so a tv gets one of its own: square, and see-through around the logo
     */
    @Test
    fun `a tv has an icon that sits on fire tv's grey card`() {
        val icon = ImageIO.read(File("src/main/res/mipmap-television-xhdpi/ic_launcher.png"))
        assertEquals(icon.width, icon.height)
        for ((x, y) in listOf(0 to 0, icon.width - 1 to 0, 0 to icon.height - 1, icon.width - 1 to icon.height / 2)) {
            assertEquals("a corner would show as a box", 0, icon.getRGB(x, y) ushr 24)
        }
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:icon=\"@mipmap/ic_launcher\""))
        assertTrue("the shield shows this one", manifest.contains("android:banner=\"@drawable/tv_banner\""))
    }
}
