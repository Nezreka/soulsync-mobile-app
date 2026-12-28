package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Dec 28: watched on another tv, the newest card sat half under the sidebar and the remote was on the second */
class RowTurnTest {
    private val had = listOf("florida", "big brother", "hocus pocus")

    private fun turn(after: List<String>, card: String?, atStart: Boolean = true, rests: Boolean = true, untouched: Boolean = false) =
        rowTurn(had, after, card, atStart, rests, untouched)

    @Test
    fun theNewestCardHasTheRemoteWhenNobodyTouchedIt() {
        assertEquals(RowTurn(true, "seth"), turn(listOf("seth") + had, "florida", untouched = true))
        // the list turned round, the same cards
        assertEquals(RowTurn(true, "big brother"), turn(listOf("big brother", "florida", "hocus pocus"), "florida", untouched = true))
    }

    @Test
    fun onceTouchedTheNewCardIsOnlyInView() {
        assertEquals(RowTurn(true, null), turn(listOf("seth") + had, "florida"))
        // the remote is in another row, or on the bell
        assertEquals(RowTurn(true, null), turn(listOf("seth") + had, "a film", rests = false))
        assertEquals(RowTurn(true, null), turn(listOf("seth") + had, null))
    }

    @Test
    fun furtherAlongNothingMoves() {
        assertNull(turn(listOf("seth") + had, "big brother"))
        assertNull(turn(listOf("seth") + had, "a film", atStart = false))
        assertNull(turn(had + "seth", "florida"))
        assertNull(turn(had, "florida", untouched = true))
    }

    @Test
    fun theOneYouWatchedComesFirstAndIsInView() {
        assertEquals(RowTurn(true, null), turn(listOf("hocus pocus", "florida", "big brother"), "hocus pocus", atStart = false))
    }

    @Test
    fun aCardThatGoesHandsTheRemoteOn() {
        assertEquals(RowTurn(true, "big brother"), turn(had.drop(1), "florida"))
        assertEquals(RowTurn(false, "big brother"), turn(had.dropLast(1), "hocus pocus", atStart = false))
        // the next episode in its place
        assertEquals(RowTurn(false, "big brother 9"), turn(listOf("florida", "big brother 9", "hocus pocus"), "big brother"))
        // the sidebar is open: it isn't pulled out of there
        assertEquals(RowTurn(true, null), turn(had.drop(1), "florida", rests = false))
        assertNull(rowTurn(had, emptyList(), "florida", true, true, true))
    }
}
