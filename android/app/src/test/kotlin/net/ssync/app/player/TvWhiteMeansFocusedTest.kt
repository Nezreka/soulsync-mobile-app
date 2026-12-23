package net.ssync.app.player

import androidx.compose.ui.graphics.Color
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** on a tv white means focused: only the focused control is white, nothing rests white */
class TvWhiteMeansFocusedTest {

    private val dir = File("src/main/kotlin/net/ssync/app/player")

    private fun src(name: String) = File(dir, name).readText().replace("\r\n", "\n")

    @Test
    fun aWhiteRestBecomesTheAccentAndOtherRestsStay() {
        assertTrue(TvFocusLook.isLight(Color.White))
        assertTrue(TvFocusLook.isLight(Color.White.copy(alpha = 0.92f)))
        assertFalse(TvFocusLook.isLight(Color.White.copy(alpha = 0.12f)))
        assertFalse(TvFocusLook.isLight(Color.Transparent))
        assertEquals(TvFocusLook.PrimaryRest, TvFocusLook.rest(Color.White))
        val quiet = Color.Black.copy(alpha = 0.4f)
        assertEquals(quiet, TvFocusLook.rest(quiet))
    }

    @Test
    fun everyTvReachableMaterialButtonIsTvAware() {
        // a material button with dpadFocusable is one a tv reaches: it must use the tv-aware wrapper
        val call = Regex("""(?<![\w.])(OutlinedButton|TextButton|Button)\(""")
        val misses = mutableListOf<String>()
        dir.listFiles { f -> f.name.endsWith(".kt") && f.name != "TvFocusFill.kt" }!!.forEach { f ->
            val s = f.readText()
            for (m in call.findAll(s)) {
                var i = m.range.last + 1
                var depth = 1
                var inStr = false
                while (i < s.length && depth > 0) {
                    val ch = s[i]
                    if (ch == '"' && s[i - 1] != '\\') inStr = !inStr
                    else if (!inStr) {
                        if (ch == '(') depth++ else if (ch == ')') depth--
                    }
                    i++
                }
                if ("dpadFocusable" in s.substring(m.range.last + 1, i)) {
                    misses += "${f.name}:${s.substring(0, m.range.first).count { it == '\n' } + 1}"
                }
            }
        }
        assertEquals(emptyList<String>(), misses)
    }

    /** what draws a picture inside a focusable: those get the art focus (a ring), never the white fill */
    private val art = Regex(
        """\b(?:AlbumListRow|AlbumStack|ArtistCircleTile|ArtistListRow|ArtistMixCard|CalendarVisualCard|ChannelMosaicLogo|""" +
            """CinemaWatchingCard|CollaboratorCard|CollectionRowCard|CompactMediaListRow|CreditPosterCard|FilmographyListCard|""" +
            """GroupCard|HomeThumb|ImageTile|MosaicArtwork|MusicTrackRow|MyRatingRow|NotificationRow|PendingRow|PosterCard|""" +
            """ProfileAvatarCircle|RemoteDeviceCard|ReviewedCard|SearchSongRow|SentCard|ShowEpisodeCard|SimpleTrackRow|""" +
            """SoulSyncArtwork|SquareMediaCard|TvBrowsePosterTile|TvCinemaCalendarCard|TvCinemaPosterTile|TvSeasonEpisodeCard|""" +
            """UpNextThumb|ViewerAvatarDot|WatchPartyCinemaCard|WideMediaCard|AsyncImage|Image|SubcomposeAsyncImage|""" +
            """rememberAsyncImagePainter|Artwork|Avatar|Poster|Thumb|Cover|Logo)\w*\(|painter\s*=|artworkUrl|imageUrl|thumbnail""",
        RegexOption.IGNORE_CASE,
    )

    private fun close(s: String, from: Int, open: Char, shut: Char): Int {
        var i = from
        var d = 1
        while (i < s.length && d > 0) {
            if (s[i] == open) d++ else if (s[i] == shut) d--
            i++
        }
        return i
    }

    @Test
    fun aTvFocusPointWithArtGetsTheRingNotTheFill() {
        val misses = mutableListOf<String>()
        dir.listFiles { f -> f.name.endsWith(".kt") }!!.forEach { f ->
            val s = f.readText()
            Regex("""\.dpadFocusable\(""").findAll(s).forEach { m ->
                val argsEnd = close(s, m.range.last + 1, '(', ')')
                val args = s.substring(m.range.last + 1, argsEnd - 1)
                if ("scaleOnFocus = true" in args || "onLightSurface = true" in args) return@forEach
                // the call this modifier belongs to, and the content it draws
                var i = m.range.first
                var depth = 0
                while (i > 0) {
                    i--
                    val c = s[i]
                    if (c == ')') depth++ else if (c == '(') { if (depth == 0) break; depth-- }
                }
                var k = i - 1
                while (k >= 0 && (s[k].isLetterOrDigit() || s[k] == '_')) k--
                val callee = s.substring(k + 1, i)
                val callEnd = close(s, i + 1, '(', ')')
                var b = callEnd
                while (b < s.length && (s[b] == ' ' || s[b] == '\t')) b++
                val body = if (b < s.length && s[b] == '{') s.substring(b, close(s, b + 1, '{', '}')) else ""
                if (art.containsMatchIn(body) || art.containsMatchIn("$callee(")) {
                    misses += "${f.name}:${s.substring(0, m.range.first).count { it == '\n' } + 1}"
                }
            }
        }
        // use tvArtFocus(shape) for these: a white ring and a lift
        assertEquals(emptyList<String>(), misses)
    }

    @Test
    fun theDefaultTvFocusIsWhiteWithDarkWordsAndNeverGreen() {
        val dpad = File("../feature/pairing/src/main/kotlin/net/ssync/pairing/ui/DpadFocusable.kt").readText().replace("\r\n", "\n")
        val draw = dpad.substringAfter("private class DpadFocusNode(").substringAfter("override fun ContentDrawScope.draw() {").substringBefore("\n    }\n")
        assertTrue(draw.contains("if (isTv && !scaleOnFocus && !onLightSurface) {"))
        assertTrue(draw.contains("drawOutline(outline = outline, color = Color.White.copy(alpha = a))"))
        assertTrue(draw.contains("canvas.saveLayer(Rect(Offset.Zero, size), focusPaint)"))
        // the old accent wash on a tv is gone; the phone keeps its own
        assertFalse(draw.contains("Accent.copy(alpha = 0.34f * a)"))
        assertTrue(dpad.contains("fun Modifier.tvArtFocus(shape: Shape = RoundedCornerShape(10.dp)): Modifier = dpadCardFocusable(shape)"))
    }

    @Test
    fun theFocusLookComesBeforeTheClick() {
        // a focus look placed after .clickable never hears the focus (the search pill,
        // the profile button and 19 others showed no focus at all)
        val after = Regex(
            """\.(?:clickable|combinedClickable)(?:\((?:[^()]|\((?:[^()]|\([^()]*\))*\))*\))?(?:\s*\{[^{}]*\})?\s*\.(?:dpadFocusable|tvArtFocus|dpadCardFocusable|tvFocusFill)\(""",
        )
        val misses = mutableListOf<String>()
        dir.listFiles { f -> f.name.endsWith(".kt") }!!.forEach { f ->
            val s = f.readText()
            after.findAll(s).forEach { m -> misses += "${f.name}:${s.substring(0, m.range.first).count { it == '\n' } + 1}" }
        }
        assertEquals(emptyList<String>(), misses)
    }

    @Test
    fun thePickedPillIsWhiteOnAPhoneOnly() {
        assertEquals(Color.White, ChoicePillLook.of(on = true, tv = false).fill)
        assertFalse(TvFocusLook.isLight(ChoicePillLook.of(on = true, tv = true).fill))
        // still told from the ones that aren't picked
        assertTrue(ChoicePillLook.of(on = true, tv = true) != ChoicePillLook.of(on = false, tv = true))
        // the playlists', the watchlist's and the adventure's own copies rested white on a tv
        val copies = dir.listFiles { f -> f.name.endsWith(".kt") }!!.filter { "onLightSurface = on)" in it.readText() }
        assertEquals(emptyList<String>(), copies.map { it.name })
    }

    @Test
    fun theTopPlaylistsBadgeLeavesTheCardItsRing() {
        // a tvFocusFill inside a card tells the card "i paint the focus": no ring at all
        val badge = src("PlaylistsHub.kt").substringAfter("private fun PlaylistHeroOpen() {").substringBefore("\n}\n")
        assertFalse(badge.contains(".tvFocusFill("))
        assertTrue(badge.contains("if (tv) TvFocusLook.PrimaryRest else Color.White"))
    }

    @Test
    fun aMusicCardsRingIsOutsideItsClip() {
        // drawn inside the clip, the ring and the lift are cut off at the edge: only a grey wash was left
        val ring = Regex("""\.(?:tvArtFocus|tvRowArtFocus)\(""")
        val misses = mutableListOf<String>()
        for (name in listOf("PlaylistsHub.kt", "SonicAdventureUi.kt", "MusicScreens.kt", "AudioNowPlayingSheet.kt")) {
            val s = src(name)
            for (m in ring.findAll(s)) {
                val before = s.substring(0, m.range.first)
                val chain = before.substring(Regex("""\b[mM]odifier\s*\.|\b[mM]odifier\n""").findAll(before).last().range.first)
                if (".clip(" in chain) misses += "$name:${before.count { it == '\n' } + 1}"
            }
        }
        assertEquals(emptyList<String>(), misses)
    }

    @Test
    fun theSharedTvButtonsNeverRestWhite() {
        val hero = src("TvDetailParts.kt").substringAfter("internal fun TvHeroButton(").substringBefore("\n}\n")
        assertFalse(hero.contains("primary -> Color.White.copy(alpha = 0.92f)"))
        val action = src("TvCinemaDetailScreens.kt").substringAfter("private fun TvDetailActionButton(").substringBefore("\n}\n")
        assertFalse(action.contains("primary -> Color.White\n"))
        assertTrue(action.contains("focused -> TvFocusLook.Focus"))
        assertTrue(action.contains("primary -> TvFocusLook.PrimaryRest"))
        val still = src("StillWatchingPrompt.kt")
        assertTrue(still.contains("primary && isTv -> TvFocusLook.PrimaryRest"))
    }

    @Test
    fun thePlayButtonsRestInTheAccentOnATv() {
        val hud = src("VideoPlayerOverlay.kt")
        // play, the big play, leave party; back 10 and forward 10 (start over has its own)
        assertEquals(3, Regex("""\.hudPlayFill\(\)""").findAll(hud).count())
        assertEquals(2, Regex("""\.hudRoundFill\(\)""").findAll(hud).count())
        assertTrue(src("ResumeControls.kt").contains(".hudRoundFill()"))
        assertFalse(Regex("""\.background\(Color\.White\)\n\s+\.focusRequester\(playPauseFocus\)""").containsMatchIn(hud))
        assertFalse(hud.contains(".background(Color.White.copy(alpha = 0.14f))\n"))
        assertTrue(hud.contains(".tvFocusFill(CircleShape, HudPillRest, HudPillRest)"))
        // phone layout in the sheet, tv layout in TvMusicNowPlaying: each big play rests in the accent
        val playFill = Regex("""\.tvFocusFill\(CircleShape, Color\.White, TvFocusLook\.PrimaryRest, Color\.White\)""")
        assertEquals(1, playFill.findAll(src("AudioNowPlayingSheet.kt")).count())
        assertEquals(1, playFill.findAll(src("TvMusicNowPlaying.kt")).count())
    }

    @Test
    fun aSelfPaintedControlTurnsTheWashOff() {
        val dpad = File("../feature/pairing/src/main/kotlin/net/ssync/pairing/ui/DpadFocusable.kt").readText()
        // dpadFocusable leaves its wash off over a self-painted control (the local, or a tvFocusFill below it)
        assertTrue(dpad.contains("if (currentValueOf(LocalTvSolidFocus) || paintsOwnFocus()) {"))
        assertTrue(dpad.contains("if (isTv && (currentValueOf(LocalTvSolidFocus) || paintsOwnFocus())) return"))
        // the tv-wide click indication too (a tvFocusFill above it)
        assertTrue(dpad.contains("if (currentValueOf(LocalTvSolidFocus) || findNearestAncestor(TV_SOLID_FOCUS_KEY) != null) return"))
        assertTrue(src("TvFocusFill.kt").contains("override val traverseKey: Any = TV_SOLID_FOCUS_KEY"))
        val fill = src("TvFocusFill.kt")
        assertEquals(3, Regex("""CompositionLocalProvider\(LocalTvSolidFocus provides true, LocalRippleConfiguration provides null\)""").findAll(fill).count())
    }

    @Test
    fun aLongPressCardNeverPaintsTheDefaultHighlightOnATv() {
        // combinedClickable's default highlight filled a grey box behind a focused
        // card's title on the shield (the Flow mix): every one says what it shows
        val misses = mutableListOf<String>()
        dir.listFiles { f -> f.name.endsWith(".kt") }!!.forEach { f ->
            val s = f.readText()
            Regex("""\.combinedClickable\(""").findAll(s).forEach { m ->
                val args = s.substring(m.range.last + 1, close(s, m.range.last + 1, '(', ')') - 1)
                if ("indication" !in args) misses += "${f.name}:${s.substring(0, m.range.first).count { it == '\n' } + 1}"
            }
        }
        assertEquals(emptyList<String>(), misses)
    }
}
