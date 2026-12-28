package net.ssync.player.demo

import android.content.Context
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import net.ssync.storage.PairedServerRecord
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * "Try the demo" on the pairing screen: SoulSync without a server of your own,
 * and what the app stores' testers look at. the app is paired with a small
 * server inside it (DemoServer), so every page works as it always does.
 */
object DemoPlace {
    private const val LOOKUP = "demo"
    private const val KEPT = "demo_on"
    @Volatile private var server: DemoServer? = null

    /** the app is in the demo right now */
    val on: Boolean get() = server != null

    fun isDemo(record: PairedServerRecord?): Boolean = record?.lookupId == LOOKUP

    /** starts it, for good: it's there again when the app is, until [leave] */
    fun enter(context: Context): PairedServerRecord {
        File(context.filesDir, KEPT).writeText("1")
        return record(start(context))
    }

    /** the pairing as it is now: the door may be another one than last time */
    fun back(context: Context, kept: PairedServerRecord): PairedServerRecord {
        val base = start(context)
        return if (kept.lastWorkingBaseUrl == base) kept else record(base)
    }

    /** when it began, 0 while it's off: what the phone kept since then is the demo's */
    fun since(context: Context): Long = File(context.filesDir, KEPT).lastModified()

    fun leave(context: Context) {
        File(context.filesDir, KEPT).delete()
        synchronized(this) {
            server?.close()
            server = null
        }
        File(context.cacheDir, KEPT).deleteRecursively()
    }

    /**
     * the app's process starts (ArtworkProvider, before anything else in it):
     * the music service or a widget may ask the demo before any page is open
     */
    fun wake(context: Context) {
        if (!File(context.filesDir, KEPT).exists()) return
        val up = CountDownLatch(1)
        Thread({
            runCatching { start(context) }
            up.countDown()
        }, "demo-start").start()
        up.await(1, TimeUnit.SECONDS)
    }

    private fun start(context: Context): String = synchronized(this) {
        val app = context.applicationContext ?: context
        val running = server ?: DemoServer(::library, File(app.cacheDir, KEPT)).also {
            it.open()
            server = it
        }
        running.base
    }

    /** the newest list, but nobody waits long for it */
    private fun library(): DemoLibrary? = runCatching {
        OkHttpClient.Builder().callTimeout(2500, TimeUnit.MILLISECONDS).build()
            .newCall(Request.Builder().url(DemoLibrary.ADDRESS + "catalog.json").build()).execute()
            .use { r -> if (r.isSuccessful) DemoLibrary.read(r.body?.string().orEmpty()) else null }
    }.getOrNull() ?: DemoLibrary.packed()

    private fun record(base: String) = PairedServerRecord(
        lookupId = LOOKUP,
        serverPubkey = "",
        certFingerprintSha256 = "0".repeat(64),
        candidateAddresses = emptyList(),
        lastWorkingBaseUrl = base,
        deviceToken = LOOKUP,
        serverName = DemoAnswers.NAME,
        profileId = "1",
        profileName = "Demo",
    )
}
