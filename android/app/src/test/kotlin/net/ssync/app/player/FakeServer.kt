package net.ssync.app.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import net.ssync.player.PlayerApiClient
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/** a server for the player's logic, with no network: [answer] gets the path with
 *  its query and gives the code and body; what it doesn't know is a 404 */
internal class FakeServer(private val answer: (String) -> Pair<Int, String>?) {
    val asked = mutableListOf<String>()

    private val client = OkHttpClient.Builder().addInterceptor(
        Interceptor { chain ->
            val url = chain.request().url
            val path = url.encodedPath + (url.encodedQuery?.let { "?$it" } ?: "")
            synchronized(asked) { asked += "${chain.request().method} $path" }
            val (code, body) = answer(path) ?: (404 to """{"error": "not_found"}""")
            Response.Builder()
                .request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        },
    ).build()

    val api = PlayerApiClient("https://box", client)

    /** a coordinator with no player behind it: its queue is what would play */
    val coordinator = PlaybackCoordinator(api, CoroutineScope(Dispatchers.Unconfined), controllerProvider = { null })

    val queued: List<String> get() = coordinator.queue.map { it.itemId }
    fun askedFor(part: String) = synchronized(asked) { asked.filter { part in it } }
}
