package net.ssync.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvBackTest {
    private val press = BackPress()
    private var backs = 0
    private fun down() = press.key(isDown = true, canceled = false) { backs++ }
    private fun up(canceled: Boolean = false) = press.key(isDown = false, canceled = canceled) { backs++ }

    @Test
    fun `one press, one back, as it's let go`() {
        assertTrue(down())
        assertTrue("held", down())
        assertEquals(0, backs)
        assertTrue(up())
        assertEquals(1, backs)
        down()
        up()
        assertEquals(2, backs)
    }

    @Test
    fun `a press something else used isn't a back`() {
        assertFalse(up())
        assertEquals(0, backs)
    }

    @Test
    fun `a canceled one goes nowhere`() {
        down()
        assertTrue(up(canceled = true))
        assertEquals(0, backs)
    }

    @Test
    fun `it's on the app's outermost box`() {
        assertTrue(File("src/main/kotlin/net/ssync/app/MainActivity.kt").readText().contains("Box(modifier = Modifier.fillMaxSize().tvBack()) {"))
    }
}
