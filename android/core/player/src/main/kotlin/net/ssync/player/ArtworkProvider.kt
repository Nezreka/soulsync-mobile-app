package net.ssync.player

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import net.ssync.network.CertPinningOkHttp
import net.ssync.storage.KeystoreServerVault
import net.ssync.storage.PairedServerRecord
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * covers for android auto's menus. the car fetches a list's artwork itself,
 * without the device's sign-in, so a server address got it nothing. this
 * hands it content://<app>.artwork/<kind>/<what>: fetched once over the
 * paired, pinned client into the cache, then read from there.
 *
 * not exported: the car reads only the addresses it was granted
 * ([grantToCar]).
 */
class ArtworkProvider : ContentProvider() {

    override fun onCreate(): Boolean {
        // android makes this before anything else in the app's process
        context?.let(net.ssync.player.demo.DemoPlace::wake)
        return true
    }

    override fun getType(uri: Uri): String = "image/jpeg"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        val seg = uri.pathSegments
        if (mode != "r" || seg.size != 2) return null
        val file = if (seg[0] == "file") CarArt.kept(ctx.filesDir, seg[1]) else CarArt.source(seg[0], seg[1])?.let { fetched(ctx, it) }
        return file?.takeIf { it.isFile && it.length() > 0 }?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
    }

    /** the copy here, a fresh one when that's old. no answer: the old one is still the best there is */
    private fun fetched(ctx: Context, from: String): File? {
        val record = runCatching { runBlocking { KeystoreServerVault(ctx).load() } }.getOrNull() ?: return null
        val dir = File(ctx.cacheDir, "car_art").apply { mkdirs() }
        val file = File(dir, CarArt.name(record.certFingerprintSha256, from))
        if (file.length() > 0 && System.currentTimeMillis() - file.lastModified() < CarArt.FRESH_MS) return file
        if (from.startsWith("https://")) {
            // a store's own cover: its address, and nothing of the server's sign-in
            save(OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build(), from, file)
            return file
        }
        save(client(record), record.lastWorkingBaseUrl.trimEnd('/') + from, file)
        return file
    }

    /** one for all of them: a page of covers looks for the server once */
    private fun client(record: PairedServerRecord): OkHttpClient = synchronized(this) {
        made?.takeIf { it.first == record }?.second ?: run {
            val pinned = CertPinningOkHttp.createPinnedClient(
                expectedCertFingerprintSha256 = record.certFingerprintSha256,
                deviceTokenProvider = { record.deviceToken },
            )
            pinned.newBuilder().callTimeout(15, TimeUnit.SECONDS).addInterceptor(ServerReach.of(record, pinned)).build().also { made = record to it }
        }
    }

    private var made: Pair<PairedServerRecord, OkHttpClient>? = null

    private fun save(client: OkHttpClient, url: String, into: File): Boolean = runCatching {
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            val body = resp.body
            if (!resp.isSuccessful || body == null || body.contentLength() > CarArt.MOST_BYTES) return@use false
            // two rows of one album ask at the same moment: each writes its own
            val part = File.createTempFile(into.name, ".part", into.parentFile)
            val size = part.outputStream().use { out -> body.byteStream().copyTo(out) }
            (size in 1..CarArt.MOST_BYTES && part.renameTo(into)).also { part.delete() }
        }
    }.getOrDefault(false)

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        /** the car apps that draw a media app's menus */
        private val CAR_PACKAGES = listOf(
            "com.google.android.projection.gearhead",
            "com.google.android.wearable.app",
            "com.google.android.autosimulator",
        )

        /** [art]: "album/12", "artist/7", "cover/<address>", "file/<path>" */
        fun uri(context: Context, art: String): Uri = Uri.Builder().scheme("content").authority("${context.packageName}.artwork")
            .appendPath(art.substringBefore('/')).appendPath(art.substringAfter('/')).build()

        /** let the car read this cover (and only this one) */
        fun grantToCar(context: Context, uri: Uri) {
            for (pkg in CAR_PACKAGES) {
                runCatching { context.grantUriPermission(pkg, uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
        }
    }
}

/** where a cover in the car's menus comes from. no android in here, so the tests reach it */
internal object CarArt {
    const val FRESH_MS = 7 * 24 * 3600_000L
    const val MOST_BYTES = 4L * 1024 * 1024

    /** a path on the server, or a store's https address. null: neither */
    fun source(kind: String, what: String): String? = when (kind) {
        "album", "artist" -> what.toIntOrNull()?.let { "/api/library/v2/artwork/$kind/$it?size=thumb" }
        "cover" -> what.takeIf { (it.startsWith("/api/") && ".." !in it) || it.startsWith("https://") }
            ?.let { if (it.startsWith("https://")) PlayerArtwork.storeCover(it) else it }
        else -> null
    }

    /** a cover saved beside a download, and nothing else of the app's files */
    fun kept(filesDir: File, path: String): File? {
        val dir = File(filesDir, "soulsync_offline").canonicalFile
        return File(path).canonicalFile.takeIf { it.path.startsWith(dir.path + File.separator) && it.extension.lowercase() != "json" }
    }

    /** its name in the cache. another server's album 12 is another album */
    fun name(server: String, from: String): String =
        MessageDigest.getInstance("SHA-256").digest("$server|$from".toByteArray()).joinToString("") { "%02x".format(it) }.take(40) + ".img"
}
