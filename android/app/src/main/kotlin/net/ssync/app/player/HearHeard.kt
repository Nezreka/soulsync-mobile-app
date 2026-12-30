package net.ssync.app.player

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ssync.player.HearResult
import net.ssync.player.HeardSong
import net.ssync.player.HeardSongs
import net.ssync.storage.KeystoreServerVault

/**
 * the songs Hear found. they're only on this phone, one list for each profile.
 * the server isn't told, and a locked phone never shows them.
 */
internal class HearHeard(private val prefs: SharedPreferences, private val key: String) {
    var songs by mutableStateOf(HeardSongs.read(prefs.getString(key, null)))
        private set

    fun add(song: HearResult) = keep(HeardSongs.with(songs, song, System.currentTimeMillis()))

    fun learned(song: HearResult) = keep(HeardSongs.learned(songs, song))

    fun clear() = keep(emptyList())

    private fun keep(now: List<HeardSong>) {
        if (now == songs) return
        songs = now
        prefs.edit().putString(key, HeardSongs.write(now)).apply()
    }

    companion object {
        private val open = mutableMapOf<String, HearHeard>()

        /** the list of whoever uses the app right now, the same one for both pages. null: nobody does */
        suspend fun mine(context: Context): HearHeard? = withContext(Dispatchers.IO) {
            val who = runCatching { KeystoreServerVault(context.applicationContext).load() }.getOrNull() ?: return@withContext null
            val key = "${who.lookupId.take(16)}:${who.profileId}"
            synchronized(open) {
                open.getOrPut(key) { HearHeard(context.applicationContext.getSharedPreferences("hear_heard", Context.MODE_PRIVATE), key) }
            }
        }
    }
}
