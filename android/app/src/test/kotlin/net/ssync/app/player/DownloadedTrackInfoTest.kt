package net.ssync.app.player

import net.ssync.player.DownloadTask
import net.ssync.player.OfflineCodec
import net.ssync.player.OfflineTrackMeta
import net.ssync.player.TaskState
import net.ssync.player.TrackMeta
import net.ssync.player.TrackMetaLookup
import net.ssync.player.offlineKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** a playlist's downloaded songs keep their own artist, album and cover, and get the app's track menu */
class DownloadedTrackInfoTest {
    private fun src(path: String): String = File("src/main/kotlin/net/ssync/app/player/$path").readText().replace("\r\n", "\n")

    private val playlistArt = "/api/player/playlists/5/cover"

    /** what a 1.0.2 playlist download left on the phone: the playlist's cover, no artist or album */
    private fun oldSong(id: String, state: TaskState = TaskState.DOWNLOADED) = DownloadTask(
        key = offlineKey("track", id), itemType = "track", itemId = id, title = "Song $id",
        artwork = playlistArt, groupType = "playlist", groupId = "user:5", groupTitle = "Road trip",
        groupArtwork = playlistArt, parentId = "user:5", state = state, quality = "original",
        localPath = "/data/track_$id.flac", bytesDone = 9_000_000, totalBytes = 9_000_000,
        completedAtMs = 42L, localArtwork = "/data/track_$id-original.art",
    )

    @Test
    fun aSongsOwnCoverNeverThePlaylists() {
        val old = oldSong("7")
        assertNull(OfflineTrackMeta.ownArtwork(old))
        assertTrue(OfflineTrackMeta.needsMeta(old))
        val withOwn = old.copy(artwork = "/api/library/v2/artwork/album/31?size=thumb")
        assertEquals("/api/library/v2/artwork/album/31?size=thumb", OfflineTrackMeta.ownArtwork(withOwn))
        assertEquals("31", OfflineTrackMeta.albumIdOf(withOwn))
        // an album download's songs share the album's cover: that is their own
        val albumSong = old.copy(groupType = "album", groupId = "31", artwork = "/x", groupArtwork = "/x")
        assertEquals("/x", OfflineTrackMeta.ownArtwork(albumSong))
        // a playlist key is never read as an album id
        assertNull(OfflineTrackMeta.albumIdOf(old))
    }

    @Test
    fun theEnqueueKeepsEachSongsOwnCoverAndAlbum() {
        val ui = src("OfflineDownloadsUi.kt")
        assertTrue(ui.contains("artwork = relativeArt(item.artwork ?: if (item.itemType == \"track\") null else p.artwork ?: target.artwork),"))
        val dl = src("OfflineDownloads.kt")
        assertTrue(dl.contains("albumId = r.albumId.ifBlank { if (track) OfflineTrackMeta.albumIdFromArt(r.artwork).orEmpty() else \"\" },"))
        assertTrue(dl.contains("artist = r.artist,\n                    album = r.album,"))
        assertTrue(dl.contains("OfflineSync.requestTrackInfo()"))
        assertEquals("31", OfflineTrackMeta.albumIdFromArt("/api/library/v2/artwork/album/31?size=thumb"))
        assertNull(OfflineTrackMeta.albumIdFromArt(playlistArt))
    }

    @Test
    fun theBackfillFillsDetailsAndNeverTouchesTheAudio() {
        val done = oldSong("7")
        val queued = oldSong("8", TaskState.QUEUED).copy(localPath = "", bytesDone = 0, totalBytes = 0, localArtwork = "")
        val other = oldSong("9")
        val found = mapOf(
            "7" to TrackMeta("Bowie", "Low", "31"),
            "8" to TrackMeta("Eno", "Another Green World", "44"),
        )
        val out = OfflineTrackMeta.apply(listOf(done, queued, other), found)
        val a = out[0]
        assertEquals("Bowie", a.artist)
        assertEquals("Low", a.album)
        assertEquals("31", a.albumId)
        assertEquals(OfflineTrackMeta.albumArt("31"), a.artwork)
        assertEquals("Bowie · Low", a.subtitle)
        // the audio stays exactly where it is: no state, file or byte changes
        assertEquals(done.copy(artist = a.artist, album = a.album, albumId = a.albumId, artwork = a.artwork, subtitle = a.subtitle), a)
        assertEquals(TaskState.DOWNLOADED, a.state)
        assertEquals(TaskState.QUEUED, out[1].state)
        assertEquals("44", out[1].albumId)
        // a song the server didn't name is left alone
        assertEquals(other, out[2])
        // filled songs aren't asked about again
        assertFalse(OfflineTrackMeta.needsMeta(a))
        assertEquals(listOf(TrackMetaLookup.Playlist("user:9").key), OfflineTrackMeta.lookups(listOf(a, other.copy(groupId = "user:9"))).map { (it as TrackMetaLookup.Playlist).key })
    }

    @Test
    fun coversAreFetchedOncePerAlbumAndTheOldCopyGoes() {
        val filled = OfflineTrackMeta.apply(
            listOf(oldSong("7"), oldSong("8"), oldSong("9", TaskState.QUEUED)),
            mapOf("7" to TrackMeta("Bowie", "Low", "31"), "8" to TrackMeta("Bowie", "Low", "31"), "9" to TrackMeta("Bowie", "Low", "31")),
        )
        // the queued one saves its cover when it finishes; the two done share one fetch
        assertEquals(listOf(OfflineTrackMeta.albumArt("31")), OfflineTrackMeta.artNeeded(filled))
        val (next, orphans) = OfflineTrackMeta.withArt(filled, OfflineTrackMeta.albumArt("31"), "/data/cover-a.art")
        assertEquals(listOf("/data/cover-a.art", "/data/cover-a.art"), next.take(2).map { it.localArtwork })
        assertEquals(setOf("/data/track_7-original.art", "/data/track_8-original.art"), orphans.toSet())
        assertTrue(OfflineTrackMeta.artNeeded(next).isEmpty())
        // still not a byte of audio
        assertEquals(filled.map { it.localPath to it.state }, next.map { it.localPath to it.state })
    }

    @Test
    fun oldSavedDownloadsStillRead() {
        val json = """[{"key":"track:7","item_type":"track","itemType":"track","itemId":"7","title":"t","state":"DOWNLOADED"}]"""
        val t = OfflineCodec.decodeTasks(json).single()
        assertEquals("", t.artist)
        assertEquals("", t.localArtFor)
        val round = OfflineCodec.decodeTasks(OfflineCodec.encodeTasks(listOf(oldSong("7").copy(artist = "Bowie", albumId = "31")))).single()
        assertEquals("Bowie", round.artist)
        assertEquals("31", round.albumId)
    }

    @Test
    fun playlistKeysReadRight() {
        assertEquals(false to "12", OfflineTrackMeta.playlistRef("user:12"))
        assertEquals(false to "12", OfflineTrackMeta.playlistRef("mirror:12"))
        assertEquals(false to "12", OfflineTrackMeta.playlistRef("12"))
        assertEquals(true to "daily-1", OfflineTrackMeta.playlistRef("discover:daily-1"))
        assertNull(OfflineTrackMeta.playlistRef("user:abc"))
    }

    @Test
    fun theRowShowsArtistAlbumAndQuality() {
        val t = oldSong("7").copy(artist = "Bowie", album = "Low")
        assertEquals("Bowie · Low · Original", downloadedRowLine(t))
        // before the backfill, the server's own "artist · album" words
        assertEquals("Eno · Here Come · Original", downloadedRowLine(oldSong("7").copy(subtitle = "Eno · Here Come")))
        // anything still on its way keeps its progress words
        assertEquals("Waiting", downloadedRowLine(oldSong("7", TaskState.QUEUED).copy(bytesDone = 0)))
        val screen = src("OfflineDownloadsScreen.kt")
        assertTrue(screen.contains("Text(downloadedRowLine(t), color = DlColors.Muted"))
        assertTrue(screen.contains("url = artModel(api, t),\n                contentDescription = null,"))
    }

    @Test
    fun playbackUsesTheSongsOwnCover() {
        val ui = src("OfflineDownloadsUi.kt")
        assertTrue(ui.contains("val own = OfflineTrackMeta.ownArtwork(t)\n    val saved = if (own != null && t.localArtFor == own) localArt(t) else null\n    return saved ?: api.artwork.resolve(own)"))
        val screen = src("OfflineDownloadsScreen.kt")
        assertTrue(screen.contains("fun toPlayable(t: DownloadTask) = downloadedPlayable(api, t)"))
        assertTrue(screen.contains("parentId = if (t.itemType == \"track\") OfflineTrackMeta.albumIdOf(t) ?: t.parentId else t.parentId,"))
        val svc = src("DownloadService.kt")
        assertTrue(svc.contains("val path = (if (t.itemType == \"track\") OfflineTrackMeta.ownArtwork(t) else t.groupArtwork ?: t.artwork) ?: return null"))
    }

    @Test
    fun theRowOpensTheAppsTrackMenuOnTapOfMoreAndOnHold() {
        val screen = src("OfflineDownloadsScreen.kt")
        // tap plays, hold opens the menu (with the tv's ring, not the default highlight)
        assertTrue(screen.contains("                onClick = onPlay,\n                onLongClick = onMenu,\n            )"))
        assertTrue(screen.contains("CircleIcon(Icons.Default.MoreHoriz, \"More for \${t.title}\", onMenu)"))
        assertTrue(screen.contains("onMenu = { openMenu(t) },"))
        // online: the shared track menu; offline: the downloads menu, which only does what works offline
        assertTrue(
            screen.contains(
                "if (online && t.itemType == \"track\" && t.state == TaskState.DOWNLOADED) {\n" +
                    "            openContext(downloadedTrackItem(api, t) { playDownloaded(coordinator, api, t, group.tasks) })\n" +
                    "        } else {\n            menuTask = t\n        }",
            ),
        )
        assertTrue(screen.contains("val openContext = LocalMediaContextMenu.current"))
        // add to playlist needs the song's ref; go to artist reads the album id
        assertTrue(screen.contains("lib2TrackId = id,"))
        assertTrue(screen.contains("parentId = OfflineTrackMeta.albumIdOf(t),\n    onPlayOverride = onPlay,"))
        val ui = src("OfflineDownloadsUi.kt")
        assertTrue(ui.contains("DownloadedAudioRows(t, onPlayNext, onAddToQueue, onDismiss)"))
    }

    @Test
    fun theBackfillRunsAfterEachSyncAndOnlyOnline() {
        val sync = src("OfflineSync.kt")
        assertTrue(sync.contains("            _lastSync.value = lastReconcileMs\n        }\n        fillTrackInfo(context)\n    }"))
        assertTrue(sync.contains("if (!infoLock.tryLock()) return\n        try {\n            if (!_online.value) return"))
        // details and covers only: nothing in it starts a download
        val fill = sync.substring(sync.indexOf("suspend fun fillTrackInfo"), sync.indexOf("private fun flushEvents").takeIf { it > 0 } ?: sync.length)
        assertFalse(fill.contains("DownloadService.start"))
        assertFalse(fill.contains("enqueue("))
        assertFalse(fill.contains("state ="))
    }
}
