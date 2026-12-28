package net.ssync.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** the queue's rules are the ones the playback service plays by */
class QueueWiringTest {
    private fun src(name: String) = File("src/main/kotlin/net/ssync/player/$name.kt").readText().replace("\r\n", "\n")
    private val service = src("SoulSyncPlaybackService")

    @Test
    fun theEditorIsThereAsLongAsThePlayerIs() {
        val made = service.substringAfter("override fun onCreate() {").substringBefore("\n    }\n")
        // the deck hears of a change before the crossfade, the pre-cache and the keeper do
        val deck = made.indexOf("val deck = MusicDeck(player) { keeper }.also { player.addListener(it) }")
        assertTrue(deck >= 0)
        assertEquals(deck, made.indexOf("player.addListener").let { made.lastIndexOf("val deck", it) })
        assertTrue(made.contains("MusicQueue.open(QueueEditor(deck, ::libraryNumber) { it.addedItself() })"))
        assertTrue(service.substringAfter("override fun onDestroy() {").contains("MusicQueue.close()"))
    }

    @Test
    fun everySongThatComesInHasARow() {
        val add = service.substringAfter("override fun onAddMediaItems(").substringBefore("\n        }\n")
        assertEquals(2, add.split(".withRows()").size - 1)
        assertTrue(service.contains("MediaItemsWithStartPosition(pick?.items.orEmpty().withRows(), pick?.start ?: 0, pick?.startMs ?: C.TIME_UNSET)"))
        assertTrue(src("MusicKeeper").contains("putString(QueueMarks.ROW, QueueRows.next())"))
    }

    @Test
    fun whatsLoadedAheadIsWhatPlaysNext() {
        val ahead = service.substringAfter("private fun triggerLookaheadPrefetch(").substringBefore("\n    }\n")
        assertTrue(ahead.contains("player.placesAhead(count).map(player::getMediaItemAt)"))
        assertTrue(ahead.contains("&& !it.isSpoken()"))
        // the old songs stop loading even when nothing comes next any more
        assertTrue(ahead.indexOf("prefetchJob?.cancel()") in 0 until ahead.indexOf("return"))
    }

    @Test
    fun theCrossfadeLooksAtTheNextSongAsItIsNow() {
        val fade = service.substringAfter("private fun startCrossfadeMonitor(").substringBefore("\n    }\n")
        val loop = fade.substringAfter("while (isActive) {")
        assertTrue(loop.contains("val nextIdx = player.nextMediaItemIndex"))
        assertTrue(loop.contains("CrossfadeRules.fades("))
        assertTrue(loop.contains("repeatOne = player.repeatMode == Player.REPEAT_MODE_ONE"))
        // a place in the list changes with an edit, a row doesn't
        assertTrue(loop.contains("val fadeKey = MusicQueue.rowOf(curr)"))
    }

    @Test
    fun aCarPlaysDownloadsWithNoAppOpenAndSaysWhatItHeard() {
        val made = service.substringAfter("override fun onCreate() {").substringBefore("\n    }\n")
        assertTrue(made.indexOf("SongFiles.open(applicationContext)") in 0 until made.indexOf("ExoPlayer"))
        val set = service.substringAfter("override fun onSetMediaItems(").substringBefore("\n        }\n")
        assertTrue(set.contains("car.asked(net.ssync.player.car.CarSearch.heard(query)"))
        // both files have to mean the same folder
        val app = File("../../app/src/main/kotlin/net/ssync/app/player/OfflineDownloads.kt").readText()
        assertTrue(app.contains("File(app.filesDir, \"soulsync_offline\")") && app.contains("File(d, \"downloads.json\")"))
        assertTrue(src("CarLibrary").contains("const val KEPT_DIR = \"soulsync_offline\""))
        assertTrue(src("car/KeptSongs").contains("File(dir, \"downloads.json\")"))
    }

    @Test
    fun songsTheKeeperAddsPlayLastWithoutAShuffleOfItsOwn() {
        assertFalse(src("MusicKeeper").contains("DefaultShuffleOrder"))
        assertTrue(src("MusicQueue").contains("player.setShuffleOrder(QueueOrder(emptyList()))"))
    }
}
