package net.ssync.app.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** the Kids tab: the same rule as the web guide (channels.ts isKidsChannel) */
class KidsChannelsTest {
    private fun ch(name: String, kind: ChannelKind = ChannelKind.LIVE_TV, blurb: String = "", groups: List<String> = emptyList()) =
        EpgChannel(
            id = name, number = 1, name = name, kind = kind, blurb = blurb, isMusic = false,
            mosaicArt = emptyList(), programs = emptyList(), groups = groups,
        )

    @Test fun keepsTheKidsChannelsAndKidsOnlyRules() {
        assertTrue(isKidsChannel(ch("Cartoons", ChannelKind.KIDS)))
        assertTrue(isKidsChannel(ch("Mine", ChannelKind.RULE, blurb = "kids · shows")))
    }

    @Test fun showsLiveStationsMadeForKids() {
        for (name in listOf("Nickelodeon East HD", "NICK JR", "Disney Channel", "Disney Junior", "Disney XD",
            "Cartoon Network", "Boomerang", "PBS Kids", "Nicktoons")) {
            assertTrue(name, isKidsChannel(ch(name)))
        }
    }

    @Test fun showsAStationItsLineupFilesUnderKids() {
        assertTrue(isKidsChannel(ch("WXYZ Toons", groups = listOf("Kids & Family"))))
        assertFalse(isKidsChannel(ch("Hallmark", groups = listOf("Family"))))
    }

    @Test fun leavesOutGrownUpBlocksAndLookAlikes() {
        for (name in listOf("Nick at Nite", "Adult Swim", "Disney+", "ESPN", "HBO")) {
            assertFalse(name, isKidsChannel(ch(name)))
        }
    }

    @Test fun countsNetworksAndTheKidsGenre() {
        assertTrue(isKidsChannel(ch("Nickelodeon", ChannelKind.NETWORK)))
        assertFalse(isKidsChannel(ch("HBO", ChannelKind.NETWORK)))
        assertTrue(isKidsChannel(ch("Kids", ChannelKind.GENRE)))
        assertFalse(isKidsChannel(ch("Animation", ChannelKind.GENRE)))
        // a holiday's channels: only the one made for kids
        assertTrue(isKidsChannel(ch("Christmas for kids", ChannelKind.SEASON).copy(id = "season-christmas-kids")))
        assertFalse(isKidsChannel(ch("Christmas movies", ChannelKind.SEASON).copy(id = "season-christmas-movies")))
    }
}
