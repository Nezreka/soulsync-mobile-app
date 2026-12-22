package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** what a fire tv says it plays follows what its sound output takes right now */
class FireTvSoundTest {
    private val known = listOf("aac", "mp3", "pcm", "opus", "flac", "ac3", "eac3", "dts")

    @Test fun aSoundbarsFormatsAreDeclared() {
        assertEquals(
            listOf("aac", "mp3", "pcm", "opus", "flac", "ac3", "eac3"),
            DeviceCaps.fireTvSound(known, decoded = emptySet(), takes = setOf("ac3", "eac3")),
        )
    }

    @Test fun dtsNothingWouldPlayIsNotDeclared() {
        assertEquals(false, "dts" in DeviceCaps.fireTvSound(known, decoded = setOf("ac3", "eac3"), takes = setOf("ac3")))
    }

    @Test fun oneTheBoxDecodesItselfStaysOnHeadphones() {
        // bluetooth takes no surround at all: dolby is decoded on the box
        assertEquals(
            listOf("aac", "mp3", "pcm", "opus", "flac", "ac3", "eac3"),
            DeviceCaps.fireTvSound(known, decoded = setOf("ac3", "eac3"), takes = emptySet()),
        )
    }

    @Test fun oneTheDeviceListMissedIsAdded() {
        assertEquals(listOf("aac", "truehd"), DeviceCaps.fireTvSound(listOf("aac"), decoded = emptySet(), takes = setOf("truehd")))
    }
}
