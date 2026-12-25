package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RatingsLogicTest {

    @Test
    fun aTouchLandsOnHalfStars() {
        // a 100 wide row: each star is 20, each half 10
        assertEquals(0.5, StarMath.pointToStars(0f, 100f), 0.0)
        assertEquals(0.5, StarMath.pointToStars(9f, 100f), 0.0)
        assertEquals(1.0, StarMath.pointToStars(11f, 100f), 0.0)
        assertEquals(3.5, StarMath.pointToStars(65f, 100f), 0.0)
        assertEquals(5.0, StarMath.pointToStars(100f, 100f), 0.0)
        // off the ends stays on the row
        assertEquals(0.5, StarMath.pointToStars(-40f, 100f), 0.0)
        assertEquals(5.0, StarMath.pointToStars(400f, 100f), 0.0)
        assertEquals(0.5, StarMath.pointToStars(50f, 0f), 0.0)
    }

    @Test
    fun eachStarFillsWholeHalfOrNot() {
        assertEquals(1.0, StarMath.fill(3.5, 2), 0.0)
        assertEquals(0.5, StarMath.fill(3.5, 3), 0.0)
        assertEquals(0.0, StarMath.fill(3.5, 4), 0.0)
        assertEquals(0.0, StarMath.fill(null, 0), 0.0)
    }

    @Test
    fun tappingYourOwnRatingTakesItBack() {
        assertNull(StarMath.tap(4.0, 4.0))
        assertEquals(4.5, StarMath.tap(4.0, 4.5)!!, 0.0)
        assertEquals(2.0, StarMath.tap(null, 2.0)!!, 0.0)
    }

    @Test
    fun dpadRightAndLeftMoveHalfStars() {
        assertEquals(StarMath.KeyResult(true, 0.5), StarMath.key(null, right = true))
        assertEquals(StarMath.KeyResult(true, 4.5), StarMath.key(4.0, right = true))
        // stops at five, still ours so focus doesn't jump off the row
        assertEquals(StarMath.KeyResult(true, 5.0), StarMath.key(5.0, right = true))
        assertEquals(StarMath.KeyResult(true, 3.5), StarMath.key(4.0, right = false))
        // a half star and left clears it
        assertEquals(StarMath.KeyResult(true, null), StarMath.key(0.5, right = false))
    }

    @Test
    fun leftOnAnEmptyRowLetsFocusOut() {
        // the sidebar is to the left: an empty row must not trap focus
        assertFalse(StarMath.key(null, right = false).consumed)
        assertFalse(StarMath.key(0.0, right = false).consumed)
    }

    @Test
    fun snapsServerValuesToTheGrid() {
        assertEquals(4.5, StarMath.snap(4.26)!!, 0.0)
        assertEquals(3.0, StarMath.snap(3.0)!!, 0.0)
        assertNull(StarMath.snap(0.0))
        assertNull(StarMath.snap(null))
        assertEquals(5.0, StarMath.snap(7.0)!!, 0.0)
    }

    @Test
    fun starsReadAsWords() {
        assertEquals("4.5", StarMath.text(4.5))
        assertEquals("4", StarMath.text(4.0))
        assertEquals("", StarMath.text(null))
        assertEquals("1 star", StarMath.label(1.0))
        assertEquals("3.5 stars", StarMath.label(3.5))
        assertEquals("Not rated", StarMath.label(null))
        assertEquals("½★", StarMath.halfStars("0.5"))
        assertEquals("4★", StarMath.halfStars("4"))
        assertEquals("4½★", StarMath.halfStars("4.5"))
    }

    @Test
    fun theChartCaptionSaysWhatsTrue() {
        // nobody
        assertEquals("", StarMath.restingWords(List(10) { 0 }))
        // one rating
        assertEquals("1 person gave 4★", StarMath.caption(mapOf("4" to 1), null))
        // a clear most
        assertEquals("Most gave 4½★", StarMath.caption(mapOf("4" to 1, "4.5" to 3, "5" to 1), null))
        // a tie is never called "most": it's a range
        assertEquals("From 2★ to 5★", StarMath.caption(mapOf("2" to 2, "5" to 2), null))
        // a picked bar reads its own count, even an empty one
        assertEquals("12 people gave 3½★", StarMath.caption(mapOf("3.5" to 12), 6))
        assertEquals("Nobody gave ½★", StarMath.caption(mapOf("3.5" to 12), 0))
    }

    @Test
    fun barsAreSharesOfTheBiggest() {
        val h = StarMath.barHeights(mapOf("4" to 2, "5" to 4))
        assertEquals(10, h.size)
        assertEquals(50, h[7])
        assertEquals(100, h[9])
        assertEquals(0, h[0])
        assertTrue(StarMath.barHeights(emptyMap()).all { it == 0 })
    }

    @Test
    fun averageAndCountsRead() {
        assertEquals("4.3", StarMath.average(ServerScore(4.25, 4)))
        assertEquals("", StarMath.average(ServerScore(null, 0)))
        assertEquals("", StarMath.average(ServerScore(4.0, 0)))
        assertEquals("1 person on this server rated it", StarMath.whoRated(1))
        assertEquals("3 ratings", StarMath.ratingsCount(3))
    }

    private fun review(mine: Boolean = false, shared: Boolean = true) =
        Review(id = 1, mine = mine, shared = shared)

    @Test
    fun theGuestOnlyReads() {
        val p = ReviewPowers.from(RateCan(rate = false, review = false, words = false, moderate = false))
        assertFalse(p.showStars)
        assertFalse(p.canWrite)
        assertFalse(p.helpful(review(), social = true))
        assertFalse(p.react(review(), social = true))
        assertFalse(p.reply(review(), social = true))
        assertFalse(p.remove(review()))
    }

    @Test
    fun aKidRatesButWritesNoWords() {
        val p = ReviewPowers.from(RateCan(rate = true, review = true, words = false, moderate = false))
        assertTrue(p.showStars)
        assertTrue(p.canWrite)
        assertFalse(p.canWriteWords)
        assertTrue(p.react(review(), social = true))
        assertFalse(p.reply(review(), social = true))
    }

    @Test
    fun anAdminTakesDownOthersButOnlyShared() {
        val p = ReviewPowers.from(RateCan(rate = true, review = true, words = true, moderate = true))
        assertTrue(p.remove(review()))
        assertFalse(p.remove(review(shared = false)))
        assertTrue(p.remove(review(mine = true)))
        val plain = ReviewPowers.from(RateCan(rate = true, review = true, words = true, moderate = false))
        assertFalse(plain.remove(review()))
        assertTrue(plain.remove(review(mine = true)))
    }

    @Test
    fun yourOwnReviewIsNeverHelpedAndPrivateOnesTakeNoReactions() {
        val p = ReviewPowers.from(RateCan(rate = true, review = true, words = true))
        assertFalse(p.helpful(review(mine = true), social = true))
        assertTrue(p.helpful(review(), social = true))
        assertFalse(p.react(review(mine = true, shared = false), social = true))
        // social off (the profile turned it off): nothing to tap
        assertFalse(p.helpful(review(), social = false))
        assertTrue(p.edit(review(mine = true)))
        assertFalse(p.edit(review()))
    }

    @Test
    fun noCanMeansNoPowers() {
        val p = ReviewPowers.from(null)
        assertFalse(p.showStars || p.canWrite || p.canWriteWords || p.canModerate)
    }

    @Test
    fun theGuestWithNothingToReadGetsNoSection() {
        val guest = RateCan()
        assertFalse(ReviewPowers.showSection(ReviewsPage(can = guest)))
        assertTrue(ReviewPowers.showSection(ReviewsPage(can = guest, server = ServerScore(4.0, 1))))
        assertTrue(ReviewPowers.showSection(ReviewsPage(can = RateCan(rate = true, review = true))))
    }

    private fun s(id: String, album: String? = "A") = AlbumListen.Song(id, album)

    @Test
    fun anAlbumHeardThroughIsFinished() {
        val q = listOf(s("1"), s("2"), s("3"), s("4"))
        assertEquals("A", AlbumListen.finished(setOf("1", "2", "3", "4"), s("4"), q))
        // 3 of 4 is past 70%
        assertEquals("A", AlbumListen.finished(setOf("2", "3", "4"), s("4"), q))
    }

    @Test
    fun skippingThroughOrStoppingEarlyIsNot() {
        val q = listOf(s("1"), s("2"), s("3"), s("4"))
        assertNull(AlbumListen.finished(setOf("4"), s("4"), q))
        // not the album's last song yet
        assertNull(AlbumListen.finished(setOf("1", "2", "3"), s("3"), q))
        // two songs aren't an album listen
        assertNull(AlbumListen.finished(setOf("1", "2"), s("2"), listOf(s("1"), s("2"))))
        // a song with no album
        assertNull(AlbumListen.finished(setOf("x"), s("x", null), listOf(s("x", null))))
    }

    @Test
    fun anAlbumsSongsSpreadOverAQueueAreNoAlbumListen() {
        val heard = setOf("1", "2", "3")
        val spread = listOf(s("1"), s("x", "B"), s("y", "C"), s("2"), s("z", "D"), s("3"))
        assertNull(AlbumListen.finished(heard, s("3"), spread))
        // one song put in between with "Play next" is still the album
        assertEquals("A", AlbumListen.finished(heard, s("3"), listOf(s("1"), s("x", "B"), s("2"), s("3"))))
    }

    @Test
    fun aYoutubeRatingOpensItsChannelOnThatVideo() {
        assertEquals("/player/youtube/UC1?video=abc", RateLinks.youtubeHref("abc", "UC1"))
        assertNull(RateLinks.youtubeHref("abc", null))
        assertNull(RateLinks.youtubeHref("abc", ""))
        val m = RateLinks.meta("youtube", "abc", "Live", "KEXP", null, "UC1")
        assertEquals("/player/youtube/UC1?video=abc", m.href)
        assertEquals("UC1", m.parentId)
        // other kinds send no page: the server names those itself
        val movie = RateLinks.meta("movie", "7", "Heat", null, null, "x")
        assertNull(movie.href)
        assertNull(movie.parentId)
    }

    @Test
    fun yourRatingsBuildsAYoutubeRowsLinkFromItsChannel() {
        val bare = MyRating(itemType = "youtube", itemId = "abc", href = "/player/youtube", parentId = "UC1")
        assertEquals("/player/youtube/UC1?video=abc", RateLinks.hrefFor(bare))
        val linked = MyRating(itemType = "youtube", itemId = "abc", href = "/player/youtube/UC9?video=abc", parentId = "UC1")
        assertEquals("/player/youtube/UC9?video=abc", RateLinks.hrefFor(linked))
        assertEquals("/player/youtube", RateLinks.hrefFor(bare.copy(parentId = null)))
        assertEquals("/player/movies/7", RateLinks.hrefFor(MyRating(itemType = "movie", itemId = "7", href = "/player/movies/7")))
    }

    private val rates = TitleRating(can = RateCan(rate = true, review = true, words = true))

    @Test
    fun aStarRowNeverInvitesKeysItWillIgnore() {
        // the shield bug: the server had no ratings routes, the row stayed dead and still said "◀ ▶ to rate"
        val gone = StarRowState.of(RateAvailability.UNAVAILABLE, null, isTv = true)
        assertFalse(gone.enabled)
        assertFalse(gone.hint.contains("◀"))
        val loading = StarRowState.of(RateAvailability.LOADING, null, isTv = true)
        assertFalse(loading.enabled)
        assertFalse(loading.hint.contains("◀"))
        val guest = StarRowState.of(RateAvailability.READY, TitleRating(), isTv = true)
        assertFalse(guest.enabled)
        assertFalse(guest.hint.contains("◀"))
    }

    @Test
    fun aRowThatRatesSaysHow() {
        assertEquals(StarRowState(true, "◀ ▶ to rate"), StarRowState.of(RateAvailability.READY, rates, isTv = true))
        assertEquals(StarRowState(true, "Tap a star"), StarRowState.of(RateAvailability.READY, rates, isTv = false))
        assertEquals(StarRowState(true, "4.5 stars"), StarRowState.of(RateAvailability.READY, rates.copy(rating = 4.5), isTv = true))
    }

    @Test
    fun theRateButtonShowsYourStars() {
        assertEquals("Rate", StarMath.buttonLabel(null))
        assertEquals("★ 4½", StarMath.buttonLabel(4.5))
        assertEquals("★ 4", StarMath.buttonLabel(4.0))
        assertEquals("★ ½", StarMath.buttonLabel(0.5))
    }
}
