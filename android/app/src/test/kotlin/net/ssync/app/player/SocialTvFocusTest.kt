package net.ssync.app.player

import net.ssync.player.SocialReaction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * React and Send on a tv (Dec 16): the Send sheet couldn't be moved through
 * with the remote, and the React tray let the focus wander into the controls
 * behind it. these hold the rules and the wiring that fixed them
 */
class SocialTvFocusTest {
    private fun src(name: String) =
        File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")

    private val day = 86_400_000L
    private val now = 400 * day

    // ── the order: yours most used first ──

    @Test
    fun `reactions you use come first, the rest keep the server order`() {
        val uses = mapOf(
            "skull" to ReactionUsage.Use(5, now - day),
            "fire" to ReactionUsage.Use(2, now - day),
        )
        val ids = ReactionUsage.order(SocialEmojis.ALL, uses, now).map { it.id }
        assertEquals(listOf("skull", "fire"), ids.take(2))
        assertEquals(SocialEmojis.ALL.map { it.id }.filter { it != "skull" && it != "fire" }, ids.drop(2))
        assertEquals(SocialEmojis.ALL.size, ids.size)
    }

    @Test
    fun `an old favourite fades behind what you use now`() {
        val uses = mapOf(
            "joy" to ReactionUsage.Use(10, now - 120 * day),
            "clap" to ReactionUsage.Use(3, now - day),
        )
        assertEquals("clap", ReactionUsage.order(SocialEmojis.ALL, uses, now).first().id)
    }

    @Test
    fun `a tie goes to the latest`() {
        val uses = mapOf(
            "joy" to ReactionUsage.Use(1, now - 2 * day),
            "wow" to ReactionUsage.Use(1, now - 2 * day + 1),
        )
        assertEquals(listOf("wow", "joy"), ReactionUsage.order(SocialEmojis.ALL, uses, now).take(2).map { it.id })
    }

    @Test
    fun `nothing used is the server order`() {
        assertEquals(SocialEmojis.ALL, ReactionUsage.order(SocialEmojis.ALL, emptyMap(), now))
    }

    @Test
    fun `use is kept and read back, junk is skipped`() {
        val uses = ReactionUsage.bump(ReactionUsage.bump(emptyMap(), "fire", 5L), "fire", 9L)
        assertEquals(ReactionUsage.Use(2, 9L), uses["fire"])
        assertEquals(uses, ReactionUsage.parse(ReactionUsage.format(uses)))
        assertEquals(mapOf("joy" to ReactionUsage.Use(1, 2L)), ReactionUsage.parse("joy:1:2;bad;x:y:z;:1:1"))
        assertTrue(ReactionUsage.parse(null).isEmpty())
    }

    // ── the set: the server's list is the judge ──

    @Test
    fun `no list from the server offers the bundled eighteen`() {
        assertEquals(SocialEmojis.ALL, SocialEmojis.offered(null))
        assertEquals(SocialEmojis.ALL, SocialEmojis.offered(emptyList()))
    }

    @Test
    fun `only what the server takes is offered, in its order, plus any it added`() {
        val server = listOf(
            SocialReaction("fire", "1f525", "🔥", "Fire"),
            SocialReaction("joy", "1f602", "😂", "Funny"),
            SocialReaction("salute", "1fae1", "🫡", "Respect"),
        )
        val got = SocialEmojis.offered(server)
        assertEquals(listOf("fire", "joy", "salute"), got.map { it.id })
        // a known one keeps its bundled animation's name; a new one shows as itself
        assertEquals("Fire", got[0].label)
        assertEquals("🫡", got[2].char)
    }

    // ── the Send sheet's first focus ──

    @Test
    fun `the first person takes the focus unless the remote moved on`() {
        assertTrue(ShareFocus.shouldTakeFirst(sheetHasFocus = false, closeHasFocus = false))
        // waiting on Close while the list loaded
        assertTrue(ShareFocus.shouldTakeFirst(sheetHasFocus = true, closeHasFocus = true))
        // already on the moment chips or the note: left alone
        assertFalse(ShareFocus.shouldTakeFirst(sheetHasFocus = true, closeHasFocus = false))
    }

    // ── the wiring ──

    @Test
    fun `the send sheet's backdrop and card never take the remote`() {
        val sheet = src("Social.kt").substringAfter("fun ShareSheet(").substringBefore("private fun MomentChoice(")
        // each tap-catcher is clickable for a finger, never focusable for the remote
        assertEquals(2, Regex("""\.focusProperties \{ canFocus = false \}\s*\n\s*\.clickable\(interactionSource""").findAll(sheet).count())
        assertTrue(sheet.contains("focusWhenAttached(target)"))
        assertTrue(sheet.contains("PersonChoice(api, p, p.id in picked, if (i == 0) firstPerson else null)"))
    }

    @Test
    fun `the note opens the keyboard only on OK on a tv`() {
        val note = src("Social.kt").substringAfter("private fun NoteField(").substringBefore("private fun SendButton(")
        assertTrue(note.contains("mutableStateOf(!isTv)"))
        assertTrue(note.contains(".focusProperties { canFocus = editing }"))
    }

    @Test
    fun `the tv react panel holds the remote and starts on the first`() {
        val panel = src("TvReactionPanel.kt")
        assertTrue(panel.contains(".focusProperties { exit = { FocusRequester.Cancel } }\n            .focusGroup()"))
        assertTrue(panel.contains("focusWhenAttached(first) { panelHasFocus }"))
        val layer = src("VideoOverlayLayers.kt").substringAfter("fun VideoReactionLayer(").substringBefore("/** sending this moment to someone */")
        assertTrue(layer.contains("if (isTv) {\n                TvReactionPanel("))
        // drawn after the panel, so the one you sent is seen rising over it
        assertTrue(layer.trimEnd().endsWith("if (isTv) ReactionBurstLayer(sp.bursts)\n}"))
        assertTrue(layer.contains("usage.record(e.id)"))
    }

    @Test
    fun `closing react or send goes back to its pill, and the controls wait for both`() {
        val o = src("VideoPlayerOverlay.kt")
        val close = o.substringAfter("val closeReactionTray: () -> Unit = {").substringBefore("}\n")
        assertTrue(close.contains("socialFocus.restore(socialFocus.react, playPauseFocus, rootFocus)"))
        val dismiss = o.substringAfter("val onDismissShare: () -> Unit = {").substringBefore("shareMomentAt = null")
        assertTrue(dismiss.contains("socialFocus.restore(socialFocus.send, playPauseFocus, rootFocus)"))
        assertTrue(o.contains("!reactOpen && shareMomentAt == null && !showMorePanel"))
        assertTrue(o.contains("focusRequester = focus?.react"))
        assertTrue(o.contains("focusRequester = focus?.send"))
        assertTrue(o.contains("social = socialFocus,"))
    }
}
