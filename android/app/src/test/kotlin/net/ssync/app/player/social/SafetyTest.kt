package net.ssync.app.player.social

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.ssync.player.social.ChatMessage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** what a report is about, and the one question before sharing */
@OptIn(ExperimentalCoroutinesApi::class)
class SafetyTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `the newest message is on top, and only words can be sent along`() {
        val said = listOf(ChatMessage("a", text = "first"), ChatMessage("b", kind = "sticker", text = "?"), ChatMessage("c", text = " "), ChatMessage("d", mine = true, text = "last"))
        val about = reportOf("ada", said) as Reported.Messages
        assertEquals("ada", about.handle)
        assertEquals(listOf("d", "a"), about.said.map { it.id })
    }

    @Test
    fun `with nothing written it's about the person`() {
        assertEquals(Reported.Somebody("ada"), reportOf("ada", emptyList()))
        assertEquals(Reported.Somebody("ada"), reportOf("ada", listOf(ChatMessage("b", kind = "sticker"))))
    }

    @Test
    fun `two pages that share at once wait on one question`() = runTest {
        val one = async(start = CoroutineStart.UNDISPATCHED) { RulesQuestion.ask() }
        val two = async(start = CoroutineStart.UNDISPATCHED) { RulesQuestion.ask() }
        assertNotNull(RulesQuestion.open)
        RulesQuestion.answer(true)
        assertTrue(one.await() && two.await())
        assertNull(RulesQuestion.open)
        val later = async(start = CoroutineStart.UNDISPATCHED) { RulesQuestion.ask() }
        RulesQuestion.answer(false)
        assertFalse(later.await())
        RulesQuestion.answer(true)
        assertNull("nobody asked", RulesQuestion.open)
    }
}
