package net.ssync.app.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WeatherHereWiringTest {

    private fun read(path: String) = File(path).readText().replace("\r\n", "\n")

    @Test
    fun `asking for location never makes a tv ineligible`() {
        // the permission implies location hardware is required: on the play store
        // that hides the app from a tv with none, unless said otherwise
        val manifest = read("src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("android.permission.ACCESS_COARSE_LOCATION"))
        assertFalse("never fine location: the town is all it needs", manifest.contains("ACCESS_FINE_LOCATION"))
        for (feature in listOf("android.hardware.location", "android.hardware.location.network")) {
            val at = manifest.indexOf("android:name=\"$feature\"")
            assertTrue("$feature declared", at > 0)
            assertTrue("$feature not required", manifest.substring(at, at + 120).contains("android:required=\"false\""))
        }
    }

    @Test
    fun `a tv never asks where it is`() {
        val sky = read("src/main/kotlin/net/ssync/app/player/SidebarSky.kt")
        assertTrue(sky.contains("val followPhone = !isTv && WeatherHere.on.value"))
        // the tv's settings have no switch for it, the phone's do
        assertFalse(read("src/main/kotlin/net/ssync/app/player/SettingsScreen.kt").contains("WeatherCard("))
        assertTrue(read("src/main/kotlin/net/ssync/app/player/PhoneSettings.kt").contains("WeatherCard()"))
    }
}
