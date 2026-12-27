package net.ssync.app.player.together

import net.ssync.player.SocialProfileRef
import net.ssync.player.together.ListeningParty
import net.ssync.player.together.ListeningRoom
import net.ssync.player.together.PartyMusic
import net.ssync.player.together.PartySong
import net.ssync.player.together.RoomMember
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoomTextTest {
    private fun song(id: Int, by: Int = 1, mayPlay: Boolean = true) =
        PartySong(id, trackId = id, title = "Kyoto", artist = "Phoebe", addedBy = by, profile = SocialProfileRef("Ben"), mayPlay = mayPlay)

    private val party = ListeningParty(
        id = "r",
        host = SocialProfileRef("Ana"),
        serverNow = 1_000.0,
        members = listOf(RoomMember(1, isHost = true, seenAt = 990.0), RoomMember(2, you = true, seenAt = 999.0), RoomMember(3, seenAt = 900.0)),
        music = PartyMusic(),
    )

    @Test
    fun theGuestLinksButtonSaysWhatItDoes() {
        assertEquals("Make a link", RoomText.guestLink(made = false, busy = false, link = "off"))
        assertEquals("Show the link", RoomText.guestLink(made = false, busy = false, link = "on"))
        assertEquals("Turn the link off", RoomText.guestLink(made = true, busy = false, link = "on"))
    }

    @Test
    fun theLineSaysWhatsNotAsItShouldBeFirst() {
        val room = ListeningRoom(party)
        assertEquals("2 listening together", RoomText.line(room))
        assertEquals("Paused here. Play joins the others", RoomText.line(room.copy(away = true)))
        assertEquals(RoomText.QUIET, RoomText.line(room.copy(away = true, quiet = 4)))
        assertEquals("The queue is done. Add something", RoomText.line(room.copy(party = party.copy(music = PartyMusic(finished = true)))))
        assertEquals("Only you so far", RoomText.who(1))
    }

    @Test
    fun aSongSaysWhoAddedItUnlessItWasTheHost() {
        assertEquals("Phoebe", RoomText.under(song(1, by = 1), party))
        assertEquals("Phoebe · added by Ben", RoomText.under(song(1, by = 2), party))
        assertEquals("Phoebe · from you", RoomText.suggested(song(1, by = 2), party))
        assertEquals("Phoebe · from Ben", RoomText.suggested(song(1, by = 3), party))
        assertEquals(RoomText.NOT_YOURS, RoomText.title(song(1, mayPlay = false)))
        assertEquals(RoomText.QUIET, RoomText.under(song(1, mayPlay = false), party))
    }

    @Test
    fun theQueueSaysWhoseItIs() {
        assertEquals("Everyone here hears this queue", RoomText.queue(party.copy(isHost = true)))
        assertEquals("Ana's queue. Songs you add are suggested", RoomText.queue(party.copy(music = PartyMusic(canAdd = "suggest"))))
        assertEquals("Everyone here hears this queue. Add songs from anywhere", RoomText.queue(party.copy(music = PartyMusic(canAdd = "yes"))))
        assertEquals("Ana's queue", RoomText.queue(party.copy(music = PartyMusic(canAdd = "no"))))
    }

    @Test
    fun anInvitesLinkNamesItsRoom() {
        assertEquals("ab12", RoomText.invited("/player/watching?party=ab12"))
        assertEquals("ab12", RoomText.invited("https://x.example/player/watching?from=mail&party=ab12#top"))
        assertNull(RoomText.invited("/player/watching"))
        assertNull(RoomText.invited("/player/music/album/3?track=9"))
        assertNull(RoomText.invited(null))
    }

    @Test
    fun aDraggedSongGoesBeforeTheOneAfterItsNewPlace() {
        val songs = listOf(song(1), song(2), song(3), song(4))
        assertEquals(3, RoomQueue.behind(songs, song = 4, above = 2))
        assertEquals(4, RoomQueue.behind(songs, song = 2, above = 3))
        assertNull(RoomQueue.behind(songs, song = 2, above = 4))
        assertEquals(1, RoomQueue.behind(songs, song = 3, above = null))
    }

    @Test
    fun whatWasLeftOut() {
        assertEquals("1 song left out: it isn't in the library", RoomText.leftOut(1))
        assertEquals("3 songs left out: they aren't in the library", RoomText.leftOut(3))
    }
}
