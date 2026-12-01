package net.ssync.player

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import net.ssync.network.CertPinningOkHttp
import net.ssync.storage.KeystoreServerVault

/**
 * covers for android auto's menus. the car fetches a list's artwork itself,
 * without the device's sign-in, so a server address got it nothing. this
 * hands it content://<app>.artwork/album/<id>: fetched once over the
 * paired, pinned client into the cache, then read from there.
 *
 * not exported: the car reads only the addresses it was granted
 * ([grantToCar]).
 */
class ArtworkProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = "image/jpeg"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        val seg = uri.pathSegments
        if (seg.size != 2 || seg[0] != "album") return null
        val id = seg[1].toIntOrNull() ?: return null
        val dir = File(ctx.cacheDir, "car_art").apply { mkdirs() }
        val file = File(dir, "album_$id.jpg")
        if (!file.isFile || file.length() == 0L) fetch(ctx, id, file)
        if (!file.isFile || file.length() == 0L) return null
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun fetch(ctx: Context, albumId: Int, into: File) {
        val record = runCatching { runBlocking { KeystoreServerVault(ctx).load() } }.getOrNull() ?: return
        val client = CertPinningOkHttp.createPinnedClient(
            expectedCertFingerprintSha256 = record.certFingerprintSha256,
            deviceTokenProvider = { record.deviceToken },
        ).newBuilder().callTimeout(8, TimeUnit.SECONDS).build()
        val bases = (listOf(record.lastWorkingBaseUrl) + record.candidateAddresses.map { it.url })
            .map { it.trimEnd('/') }.filter { it.isNotBlank() }.distinct()
        for (base in bases) {
            val ok = runCatching {
                val req = okhttp3.Request.Builder().url("$base/api/library/v2/artwork/album/$albumId?size=thumb").build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val tmp = File(into.parentFile, into.name + ".part")
                    tmp.outputStream().use { out -> resp.body?.byteStream()?.copyTo(out) }
                    tmp.length() > 0 && tmp.renameTo(into)
                }
            }.getOrDefault(false)
            if (ok) return
        }
    }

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

        fun albumUri(context: Context, albumId: Int): Uri =
            Uri.parse("content://${context.packageName}.artwork/album/$albumId")

        /** let the car read this cover (and only this one) */
        fun grantToCar(context: Context, uri: Uri) {
            for (pkg in CAR_PACKAGES) {
                runCatching { context.grantUriPermission(pkg, uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
        }
    }
}
