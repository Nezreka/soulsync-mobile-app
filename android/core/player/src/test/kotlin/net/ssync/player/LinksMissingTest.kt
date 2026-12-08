package net.ssync.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** a server from before links reads as "update to use links", not as a refusal */
class LinksMissingTest {
    @Test
    fun olderServersAnswers() {
        assertTrue(linksMissing("Server returned HTTP 404"))
        assertTrue(linksMissing("Paired devices can't use this."))
        assertFalse(linksMissing("Server returned HTTP 500"))
        assertFalse(linksMissing("You don't have music on this profile."))
    }
}
