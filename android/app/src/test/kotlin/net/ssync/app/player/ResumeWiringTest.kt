package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * resume and start over are wired where they act, not just written.
 * the rules themselves are in core's ResumeRulesTest; these fail when a call
 * site loses them (the patterns can't match the definitions)
 */
class ResumeWiringTest {
    private fun src(name: String): String =
        File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")

    /** the body of [signature] up to the next function at the same depth */
    private fun body(text: String, signature: String): String {
        val at = text.indexOf(signature)
        assertTrue("missing $signature", at >= 0)
        val end = Regex("\n    (private |internal )?(suspend )?fun ").find(text, at + signature.length)?.range?.first ?: text.length
        return text.substring(at, end)
    }

    @Test
    fun `every saved position goes through the start-over hold`() {
        val save = body(src("PlaybackCoordinator.kt"), "private suspend fun saveOrQueue(")
        val hold = save.indexOf("if (!holds.allows(holdKey(item), positionMs, finished || markWatched)) return")
        assertTrue("saveOrQueue lost the hold", hold > 0)
        assertTrue("the hold must come before anything is saved", hold < save.indexOf("OfflineSync.noteLocal(") && hold < save.indexOf("api.saveProgress("))
    }

    @Test
    fun `plays go through the resume plan, a party and the guide don't`() {
        val coord = src("PlaybackCoordinator.kt")
        val video = body(coord, "fun playVideo(")
        assertTrue(Regex("""\n\s+startResumable\(item, upcoming, audio = false\)""").containsMatchIn(video))
        assertTrue(video.contains("!item.partyId.isNullOrBlank() || item.isLiveGuide"))
        val audio = body(coord, "fun playAudio(")
        assertTrue(Regex("""\n\s+startResumable\(item, upcoming, audio = true\)""").containsMatchIn(audio))
        val begin = body(coord, "private fun begin(")
        assertTrue(begin.contains("ResumeRules.plan(item.startIntent, savedMs, askResume)"))
        assertTrue(begin.contains("pendingAsk = ResumeAsk("))
        assertTrue(begin.contains("holds.hold(holdKey(item), savedMs)"))
        // a download's own position never undoes a start over
        assertTrue(body(coord, "private fun resolveOffline(").contains("item.startIntent != StartIntent.START_OVER"))
    }

    @Test
    fun `the player shows the chip and the start over controls`() {
        val overlay = src("VideoPlayerOverlay.kt")
        assertTrue(Regex("""\n\s+resumeChip\.onRootKey\(code, showHud\)\?\.let \{ return@onPreviewKeyEvent it \}""").containsMatchIn(overlay))
        assertTrue(Regex("""\n\s+if \(!minimized && item\.resumedFromMs > 0L\) ResumedChip\(""").containsMatchIn(overlay))
        // the tv's start over steps aside when previous is there (previous starts it over past a few seconds)
        assertTrue(Regex("""\n\s+if \(canStartOver && !showPrevButton\) StartOverHudButton\(onStartOverClick\)""").containsMatchIn(overlay))
        assertTrue(overlay.contains("if (canStartOver && net.ssync.player.VideoPrevious.restartsInstead(effectivePositionMs())) {\n            onStartOverClick()"))
        assertTrue(Regex("""\n\s+if \(canStartOver\) item \{ StartOverPill\(onStartOverClick\) \}""").containsMatchIn(overlay))
        // a seek on this player, never a reload, and the coordinator hears of it
        assertTrue(overlay.contains("        seekOrTranscode(0L)\n        latestOnStartedOver?.invoke(from)\n"))
        val shell = src("PlayerShell.kt")
        assertTrue(shell.contains("onStartedOver = { from -> coordinator.noteStartedOver(videoItem, from) },"))
        assertTrue(Regex("""\n\s+ResumeAskHost\(coordinator\)\n""").containsMatchIn(shell))
        assertTrue(shell.contains("coordinator.askResume = playerSettings.asksToResume"))
    }

    @Test
    fun `cards, menus and title pages ask for the right start`() {
        val menu = src("MediaContextMenu.kt")
        assertTrue(menu.contains("ResumeRules.offersPlayFromBeginning(item.itemType, item.owned && fromStartUrl != null, menuResumeMs)"))
        assertTrue(menu.contains("label = \"Play from beginning\""))
        assertTrue(menu.contains(").startOverFrom(menuResumeMs)"))
        // continue watching cards resume like a poster (the chip, or the ask)
        for (f in listOf("HomeScreen.kt", "TvSpotlightHome.kt")) {
            assertTrue(f, Regex("""resumePositionMs = \(item\.positionSeconds \* 1000\.0\)\.toLong\(\),\n\s+startIntent = net\.ssync\.player\.StartIntent\.SAVED,""").containsMatchIn(src(f)))
        }
        val movies = src("MoviesAndTvScreens.kt")
        assertTrue(movies.contains("onPlay = { coordinator.playVideo(moviePlayable().resumeAt(movieResumeMs)) },"))
        assertTrue(movies.contains("{ coordinator.playVideo(moviePlayable().startOverFrom(movieResumeMs)) }"))
    }

    @Test
    fun `autoplay resumes a partly watched next one, and its ask never stalls`() {
        val coord = src("PlaybackCoordinator.kt")
        // the queue path (a guide channel moves on by its clock first, then falls back here)
        val next = body(coord, "private fun playNextVideoFromQueue(")
        assertTrue("autoplay lost the lookup", next.contains("val savedMs = ResumeRules.savedPointOrZero {"))
        assertTrue(next.contains("val plan = ResumeRules.plan(StartIntent.SAVED, savedMs, askResume)"))
        assertTrue(next.contains("resumedFromMs = plan.chipFromMs"))
        assertTrue("autoplay's ask lost its timeout", Regex("""ResumeRules\.askTimeoutMs\(autoplay\)\?\.let \{ kotlinx\.coroutines\.delay\(it\) \} \?: return@launch\n\s+if \(pendingAsk === ask\) answerResumeAsk\(resume = true\)""").containsMatchIn(next))
        assertTrue("a closed player must not start the next one", next.contains("if (activeItem !== finished) return@launch"))
        val answer = body(coord, "fun answerResumeAsk(")
        assertTrue(answer.contains("if (!resume) holds.hold(holdKey(a.item), a.atMs)"))
        // a person's Next waits for them (music has none on the cast sheet)
        assertTrue(src("PlayerShell.kt").contains("onPlayNext = if (coordinator.activeItem?.isVideo == false) null else ({ coordinator.playNextVideo(autoplay = false) }),"))
    }

    @Test
    fun `the now playing sheet has the chip and start over, through the hold`() {
        // the phone's layout and the tv's: one of each per layout
        val phone = src("PhoneNowPlaying.kt")
        val tv = src("TvMusicNowPlaying.kt")
        assertEquals(1, Regex("""\bAudioResumedChip\(s\.coordinator\)""").findAll(phone).count())
        assertEquals(1, Regex("""if \(spoken\) \{\n\s+RoundButton\(Icons\.Default\.Replay, "Start over", [^\n]+\{ c\.startOverAudio\(\) }""").findAll(phone).count())
        assertEquals(1, Regex("""\n\s+AudioResumedChip\(coordinator""").findAll(tv).count())
        assertEquals(1, Regex("""\n\s+AudioStartOverButton\(coordinator""").findAll(tv).count())
        assertTrue(src("AudioNowPlayingSheet.kt").contains("TvMusicNowPlaying("))
        assertTrue(src("AudioNowPlayingSheet.kt").contains("PhoneNowPlaying("))
        val over = body(src("PlaybackCoordinator.kt"), "fun startOverAudio(")
        val hold = over.indexOf("holds.hold(holdKey(item), positionMs)")
        assertTrue(hold > 0 && hold < over.indexOf("seekTo(0L)"))
        val controls = src("ResumeControls.kt")
        assertTrue(controls.contains("val live = ResumeRules.chipLive(item.resumedFromMs, coordinator.positionMs)"))
        assertTrue(controls.contains("AnimatedVisibility(visible = live || focused"))
    }

    @Test
    fun `listening heroes wrap their buttons, so a phone never runs six off the edge`() {
        val screens = src("ListeningScreens.kt")
        val row = body(screens, "internal fun HeroButtons(")
        assertTrue(row.contains("FlowRow("))
        // every hero's buttons go through it
        assertEquals(Regex("""\bListenHero\(""").findAll(screens).count() - 1, Regex("""\n\s+HeroButtons \{""").findAll(screens).count())
    }
}
