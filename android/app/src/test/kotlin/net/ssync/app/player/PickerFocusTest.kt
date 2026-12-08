package net.ssync.app.player

import net.ssync.player.DeviceProfileInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Who's watching" shows the last-here profile focused the moment it appears:
 * cold start, resume, waking from the screensaver, a profile switch. after a
 * wake the old single request landed before the window had focus and was
 * lost, so nothing was ringed until a direction key.
 */
class PickerFocusTest {
    private val kids = DeviceProfileInfo(id = 2, name = "Kids", active = true)
    private val dad = DeviceProfileInfo(id = 1, name = "Dad")
    private val annie = DeviceProfileInfo(id = 3, name = "Annie")

    @Test
    fun theLastHereProfileIsTheOneFocused() {
        assertEquals(kids, PickerFocus.target(listOf(dad, kids, annie)))
    }

    @Test
    fun withNobodyLastHereTheFirstIs() {
        assertEquals(dad, PickerFocus.target(listOf(dad, annie)))
        assertNull(PickerFocus.target(emptyList()))
    }

    @Test
    fun itAsksOnlyOnceTheWindowHasFocus() {
        // waking from the screensaver: the window comes back after the picker shows
        assertFalse(PickerFocus.shouldRequest(windowFocused = false, tileFocused = false, hasTarget = true))
        assertTrue(PickerFocus.shouldRequest(windowFocused = true, tileFocused = false, hasTarget = true))
    }

    @Test
    fun itNeverTakesFocusBackFromAMove() {
        assertFalse(PickerFocus.shouldRequest(windowFocused = true, tileFocused = true, hasTarget = true))
    }

    @Test
    fun noProfilesNothingToAsk() {
        assertFalse(PickerFocus.shouldRequest(windowFocused = true, tileFocused = false, hasTarget = false))
    }

    @Test
    fun thePickerKeepsAskingAcrossFramesAndReasksWhenTheWindowComesBack() {
        val src = listOf(
            java.io.File("src/main/kotlin/net/ssync/app/player/ProfilePicker.kt"),
            java.io.File("app/src/main/kotlin/net/ssync/app/player/ProfilePicker.kt"),
        ).first { it.isFile }.readText()
        // keyed on the window's focus, so a wake asks again; frames, not one fixed delay
        assertTrue(src.contains("LaunchedEffect(list, windowFocused)"))
        assertTrue(src.contains("repeat(PickerFocus.MAX_FRAMES)"))
        assertFalse(src.contains("delay(80L)\n                    runCatching { first.requestFocus() }"))
    }
}
