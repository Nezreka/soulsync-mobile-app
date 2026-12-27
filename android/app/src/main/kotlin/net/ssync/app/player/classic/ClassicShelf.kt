package net.ssync.app.player.classic

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ssync.player.classic.ClassicSkin
import net.ssync.player.classic.Sheet

/** a skin ready to draw */
@Stable
internal class ClassicLook(skin: ClassicSkin) {
    val sheets: Map<Sheet, ImageBitmap> = skin.sheets.mapValues { (_, p) -> Bitmap.createBitmap(p.pixels, p.width, p.height, Bitmap.Config.ARGB_8888).asImageBitmap() }
    val colors: List<Color> = skin.colors.map { Color(it) }
    val ink = Color(skin.ink)
    /** the newer sheet of digits has a whole minus of its own */
    val wholeMinus = (skin.sheets[Sheet.NUMBERS]?.width ?: 0) >= 108
}

/** one skin on the shelf. ours has no file */
internal class ClassicEntry(val id: String, val name: String, val file: File?)

/** the skins you added, as files in the app's own folder, and ours in front */
internal object ClassicShelf {
    const val OURS = ""
    private const val MOST = 20_000_000L
    private val seen = LruCache<String, ClassicLook>(14)
    @Volatile private var ours: ClassicSkin? = null

    /** goes up when a skin came or went, so a list on screen reads again */
    var changed by mutableStateOf(0)
        private set

    private fun folder(context: Context) = File(context.filesDir, "classic")

    fun all(context: Context): List<ClassicEntry> =
        listOf(ClassicEntry(OURS, "SoulSync", null)) + folder(context).listFiles { f -> f.name.endsWith(".wsz") }.orEmpty()
            .sortedByDescending { it.lastModified() }.map { ClassicEntry(it.name, it.name.removeSuffix(".wsz"), it) }

    /** one that's gone or broken is ours */
    suspend fun look(context: Context, id: String): ClassicLook = seen[id] ?: withContext(Dispatchers.IO) {
        val own = ours ?: context.assets.open("classic/soulsync.wsz").use { ClassicSkin.read(it).getOrThrow() }.also { ours = it }
        val file = id.takeIf { it != OURS }?.let { File(folder(context), File(it).name) }
        val skin = file?.takeIf { it.isFile }?.inputStream()?.use { ClassicSkin.read(it).getOrNull() }
        ClassicLook(skin?.over(own) ?: own).also { seen.put(id, it) }
    }

    /** reads it through before it's kept. the answer is its id, or why it can't be used */
    suspend fun add(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val name = clean(nameOf(context, uri))
            val folder = folder(context).apply { mkdirs() }
            val part = File(folder, "new.part")
            try {
                context.contentResolver.openInputStream(uri).use { from ->
                    from ?: error("That file can't be opened.")
                    part.outputStream().use { to ->
                        val buffer = ByteArray(32_768)
                        var all = 0L
                        while (true) {
                            val n = from.read(buffer)
                            if (n < 0) break
                            all += n
                            if (all > MOST) error("That skin is too big.")
                            to.write(buffer, 0, n)
                        }
                    }
                }
                part.inputStream().use { ClassicSkin.read(it).getOrThrow() }
                val to = File(folder, "$name.wsz")
                to.delete()
                if (!part.renameTo(to)) error("There's no room to keep that skin.")
                seen.remove(to.name)
                changed++
                to.name
            } finally {
                part.delete()
            }
        }
    }

    fun drop(context: Context, id: String) {
        if (id == OURS) return
        File(folder(context), File(id).name).delete()
        seen.remove(id)
        changed++
    }

    private fun nameOf(context: Context, uri: Uri): String =
        runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty()

    /** a name that's a file's name on any phone: "Winamp5_Classified_v5.5.wsz" is "Winamp5 Classified v5.5" */
    internal fun clean(name: String): String = name.substringAfterLast('/').replace(Regex("""\.(wsz|zip)$""", RegexOption.IGNORE_CASE), "")
        .replace('_', ' ').replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ").replace(Regex(" +"), " ").trim().trimStart('.').take(60).trim().ifEmpty { "Skin" }
}
