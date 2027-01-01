package net.ssync.app

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.File
import java.util.zip.InflaterInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FireTvTileTest {
    /**
     * fire tv never reads the banner of an app that isn't from amazon's store. it squeezes the icon
     * into a square on a grey card, so a tv gets one of its own: the middle of the banner, square, with round corners
     */
    @Test
    fun `a tv has an icon that sits on fire tv's grey card`() {
        val png = DataInputStream(File("src/main/res/mipmap-television-xhdpi/ic_launcher.png").inputStream().buffered())
        png.skipBytes(8)
        var corner = -1
        while (corner < 0) {
            val size = png.readInt()
            val name = String(ByteArray(4).also { png.readFully(it) }, Charsets.US_ASCII)
            val data = ByteArray(size).also { png.readFully(it) }
            png.readInt()
            if (name == "IHDR") {
                val head = DataInputStream(ByteArrayInputStream(data))
                assertEquals("square, or it's squeezed", head.readInt(), head.readInt())
                assertEquals("8 bits a colour", 8, head.readByte().toInt())
                assertEquals("colours with see-through", 6, head.readByte().toInt())
            }
            // the first pixel stands there as it is: how the row is packed, red, green, blue, see-through
            if (name == "IDAT") {
                val row = DataInputStream(InflaterInputStream(ByteArrayInputStream(data)))
                corner = ByteArray(5).also { row.readFully(it) }[4].toInt() and 0xff
            }
        }
        assertEquals("the corners are round", 0, corner)
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:icon=\"@mipmap/ic_launcher\""))
        assertTrue("the shield shows this one", manifest.contains("android:banner=\"@drawable/tv_banner\""))
    }

    /** a store hides the app from a device that lacks what it needs, and a permission can need a thing without saying so */
    @Test
    fun `no box is left out for what it doesn't have`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val asked = Regex("<uses-feature\\s+android:name=\"([^\"]+)\"\\s+android:required=\"(true|false)\"").findAll(manifest)
            .associate { it.groupValues[1] to it.groupValues[2] }
        assertEquals("each one says whether it's a must", Regex("<uses-feature").findAll(manifest).count(), asked.size)
        assertEquals(emptyList<String>(), asked.filterValues { it == "true" }.keys.toList())
        for (name in listOf("wifi", "microphone", "location", "location.network", "touchscreen")) {
            assertTrue("$name isn't a must", "android.hardware.$name" in asked)
        }
    }
}
