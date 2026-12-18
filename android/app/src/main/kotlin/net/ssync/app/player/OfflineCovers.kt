package net.ssync.app.player

import net.ssync.player.OfflineApiClient
import net.ssync.player.OfflineTrackMeta
import okhttp3.Request
import java.io.File

/** covers saved beside the downloads, small, so they show with no connection */
internal object OfflineCovers {
    /** how wide a saved cover is: enough for a row and the player, small on disk */
    const val WIDTH = 342

    /**
     * the cover at a server [path] saved in [dir] as [name] (an existing copy
     * is used as it is). server paths only: the pinned client can't fetch
     * elsewhere. blocking: call it off the main thread
     */
    fun save(api: OfflineApiClient, path: String, dir: File, name: String = OfflineTrackMeta.artFileName(path)): File? {
        if (!path.startsWith("/api/")) return null
        val out = File(dir, name)
        if (out.exists() && out.length() > 0) return out
        return runCatching {
            val sep = if ('?' in path) "&" else "?"
            api.http.newCall(Request.Builder().url(api.absolute(path + sep + "w=$WIDTH")).get().build()).execute().use { r ->
                if (!r.isSuccessful) return null
                val bytes = r.body?.bytes() ?: return null
                if (bytes.isEmpty()) return null
                val tmp = File(dir, "$name.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(out)) {
                    out.writeBytes(bytes)
                    tmp.delete()
                }
            }
            out
        }.getOrNull()
    }
}
