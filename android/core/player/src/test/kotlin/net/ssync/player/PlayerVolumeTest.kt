package net.ssync.player

import androidx.media3.common.Format
import androidx.media3.exoplayer.audio.AudioSink
import net.ssync.player.VolumeRoute.Do
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class PlayerVolumeTest {
    private var saved: Int? = null
    private fun volume() = PlayerVolume({ saved }, { saved = it })

    @Test fun `a press is five percent, from 0 to 150`() {
        assertEquals(105, VolumeRules.next(100, up = true))
        assertEquals(95, VolumeRules.next(100, up = false))
        assertEquals(150, VolumeRules.next(150, up = true))
        assertEquals(0, VolumeRules.next(0, up = false))
        // one that isn't on a step (a slider's, an older version's) lands on the next
        assertEquals(75, VolumeRules.next(73, up = true))
        assertEquals(70, VolumeRules.next(73, up = false))
    }

    @Test fun `a held key stops at the original, from either side`() {
        var v = 80
        repeat(20) { v = VolumeRules.next(v, up = true, held = true) }
        assertEquals(100, v)
        assertEquals("the next press goes on", 105, VolumeRules.next(v, up = true))
        v = 130
        repeat(20) { v = VolumeRules.next(v, up = false, held = true) }
        assertEquals(100, v)
        v = 95
        repeat(30) { v = VolumeRules.next(v, up = false, held = true) }
        assertEquals("down from there it runs to silence", 0, v)
    }

    @Test fun `the slider finds 100 by itself`() {
        assertEquals(100, VolumeRules.snap(97.4f))
        assertEquals(100, VolumeRules.snap(102.9f))
        assertEquals(95, VolumeRules.snap(96f))
        assertEquals(150, VolumeRules.snap(149f))
        assertEquals(0, VolumeRules.snap(1f))
    }

    @Test fun `a volume is kept, a mute isn't`() {
        val v = volume()
        v.set(80)
        v.toggleMute()
        assertEquals(0, v.percent.value)
        assertEquals("the stream stays made for the volume it comes back at", 80, v.made)
        assertEquals(80, saved)
        assertEquals("a new start has its sound", 80, volume().percent.value)
        v.toggleMute()
        assertEquals(80, v.percent.value)
        v.step(up = false)
        assertEquals(75, saved)
    }

    @Test fun `somebody picking something else ends a mute, and nothing but a mute`() {
        val v = volume()
        v.set(120)
        v.newPick()
        assertEquals(120, v.percent.value)
        v.set(0)
        v.newPick()
        assertEquals(120, v.percent.value)
    }

    @Test fun `what's kept can't be silence or louder than there is`() {
        saved = 0
        assertEquals(100, volume().percent.value)
        saved = 900
        assertEquals(150, volume().percent.value)
    }

    @Test fun `sound this device makes needs no other stream at any volume`() {
        for (made in listOf(5, 95, 100, 105, 150)) {
            assertEquals(Do.Nothing, VolumeRoute.after(made == 100, encoded = false, decodesHere = false, serverHelps = true, convertedForVolume = false))
        }
    }

    @Test fun `dolby for the receiver is decoded here, else converted, and at 100 it's the original`() {
        assertEquals(Do.OpenAgain, VolumeRoute.after(asItIs = false, encoded = true, decodesHere = true, serverHelps = true, convertedForVolume = false))
        assertEquals(Do.FromServer, VolumeRoute.after(asItIs = false, encoded = true, decodesHere = false, serverHelps = true, convertedForVolume = false))
        // a downloaded film: nobody could convert it
        assertEquals(Do.Nothing, VolumeRoute.after(asItIs = false, encoded = true, decodesHere = false, serverHelps = false, convertedForVolume = false))
        assertEquals(Do.Nothing, VolumeRoute.after(asItIs = true, encoded = true, decodesHere = false, serverHelps = true, convertedForVolume = false))
        assertEquals(Do.Original, VolumeRoute.after(asItIs = true, encoded = false, decodesHere = false, serverHelps = true, convertedForVolume = true))
        // from one volume to another the converted sound is turned here
        assertEquals(Do.Nothing, VolumeRoute.after(asItIs = false, encoded = false, decodesHere = false, serverHelps = true, convertedForVolume = true))
    }

    @Test fun `a receiver has its sound as it is only while nothing is done to it here`() {
        val v = volume()
        assertTrue(v.asItIs)
        v.shaped(true)
        assertFalse("evened out, at 100", v.asItIs)
        v.shaped(false)
        v.set(80)
        assertFalse(v.asItIs)
        v.toggleMute()
        assertFalse("it comes back at 80", v.asItIs)
    }

    @Test fun `a film evened out by itself is unpacked here or not at all`() {
        val v = volume()
        // an output that takes everything as it is, on a device that only decodes dolby
        val takesAll = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(AudioSink::class.java)) { _, m, _ -> if (m.name == "supportsFormat") true else null } as AudioSink
        val sink = VolumeSink(takesAll, v, decodes = { it.startsWith("audio/eac3") })
        fun sent(mime: String) = sink.supportsFormat(Format.Builder().setSampleMimeType(mime).build())
        assertTrue(sent("audio/eac3"))
        v.evenedByItself = true
        assertFalse(sent("audio/eac3"))
        v.serverHelps = true
        assertTrue("dts stays: nobody asked the server to convert it", sent("audio/vnd.dts"))
        assertTrue(sent("audio/raw"))
        v.shaped(true)
        assertFalse("somebody did", sent("audio/vnd.dts"))
    }

    @Test fun `it says what a volume does, and when a receiver has the last word`() {
        assertNull(VolumeRules.chip(100))
        assertEquals("Muted", VolumeRules.chip(0))
        assertEquals("Volume 130%", VolumeRules.chip(130))
        assertTrue(VolumeRules.note(80, untouched = true, tv = true).contains("receiver"))
        assertFalse(VolumeRules.note(100, untouched = true, tv = true).contains("receiver"))
        assertTrue(VolumeRules.note(0, untouched = false, tv = false).contains("speaker"))
    }

    @Test fun `the server hears of the sound this device decodes itself, and of nothing else`() {
        val shield = DeviceCaps(2160, 2160, listOf("h264"), true, listOf("h264"), listOf("aac", "flac", "ac3", "eac3", "dts", "truehd"), listOf("mkv"))
        assertEquals(listOf("aac", "flac"), shield.decodedOnly(emptySet()).acodecs)
        assertEquals(listOf("aac", "flac", "ac3"), shield.decodedOnly(setOf("ac3")).acodecs)
        assertEquals(shield.vcodecs, shield.decodedOnly(emptySet()).vcodecs)
        assertEquals("eac3", DeviceCaps.surroundName("audio/eac3-joc"))
        assertEquals("dts", DeviceCaps.surroundName("audio/vnd.dts.hd"))
        assertNull(DeviceCaps.surroundName("audio/mp4a-latm"))
    }
}
