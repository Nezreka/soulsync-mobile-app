package net.ssync.app.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import java.io.ByteArrayOutputStream
import net.ssync.app.player.social.AddFriendSheet
import net.ssync.app.player.social.CatalogByScreen
import net.ssync.app.player.social.CatalogPlaylistScreen
import net.ssync.app.player.social.EditPageScreen
import net.ssync.app.player.social.FollowedPlaylistScreen
import net.ssync.app.player.social.MessagesWaiting
import net.ssync.app.player.social.ProfileScreen
import net.ssync.app.player.social.RulesHost
import net.ssync.app.player.social.SocialScreen
import net.ssync.app.player.social.TalkScreen
import net.ssync.app.player.social.rememberSocialPeople
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.PlayerApiClient
import net.ssync.player.social.CatalogEntry
import net.ssync.player.social.OwnPage
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * debug only: the Social pages with made-up people, answered in here.
 * `adb shell am start -n <package>/net.ssync.app.player.FriendsSandboxActivity
 * --es page edit|social|messages|talk|catalog|following|profile|playlist|by|followed|add
 * [--es who mara] [--es state nopage|alone|trouble|away|off|ended|failed|empty|rules] [--ez tv true]`
 */
class FriendsSandboxActivity : ComponentActivity() {
    private class Who(val handle: String, val name: String, val bio: String, val look: String, val accent: String, val color: String, val match: Double?, val face: Int?, val song: Pair<String, String>? = null, val paused: Boolean = false)

    private val people = listOf(
        Who("mara", "Mara Lindqvist", "Records before breakfast. Mostly slow, mostly loud.", "midnight", "green", "#1d6f5a", 87.4, 1, "Paper Lanterns" to "The Quiet Harbour"),
        Who("junovale", "Juno Vale", "Crate digger. Soul, dub and anything on 45.", "sunset_vinyl", "", "#b45309", 64.0, 2, "Everything We Said When the Lights Went Out" to "Marlow & the Long Way Home"),
        Who("kitsune", "Kitsune", "Synths at 2 am", "neon_nights", "", "#7c3aed", 41.6, null, "Green Room" to "Ada Fields", paused = true),
        Who("theo", "Theo Abara", "Liner notes and long walks.", "paper", "", "#92400e", 58.2, 4),
        Who("ida", "Ida Brandt", "", "clean_light", "blue", "#2563eb", 22.9, 5),
        Who("noor", "Noor", "black / white / drone", "mono", "", "#374151", null, 6),
    )
    private val home = Who("sam", "Sam", "The one who owns the good speakers.", "midnight", "purple", "#6d28d9", 91.0, 3)
    private val you = Who("you", "Robin", "Whatever is playing in the kitchen.", "neon_nights", "pink", "#be185d", null, 7)

    private val artists = listOf("The Quiet Harbour", "Ada Fields", "Marlow & the Long Way Home", "Nordlicht", "Город", "Blue Hour", "Tessellate", "The Paper Kites Club")
    private val songs = listOf("Paper Lanterns", "Green Room", "Weiß", "Ночь", "Everything We Said When the Lights Went Out in September", "Low Tide", "Lamplighter", "Second Sleep", "Halfway Home", "Glasshouse")

    private val state by lazy { intent.getStringExtra("state") ?: "" }

    private fun card(w: Who) = JSONObject().put("handle", w.handle).put("display_name", w.name).put("bio", w.bio).put("avatar_color", w.color)
        .put("template_id", w.look).put("accent", w.accent).put("taste_match", w.match ?: JSONObject.NULL)
        .put("enc_public_key", if (w.handle in listOf("kitsune", "ida")) JSONObject.NULL else "made up")
        .put("avatar_data_url", w.face?.let { "data:image/webp;base64," + Base64.encodeToString(picture(it, 160, webp = true), Base64.NO_WRAP) }.orEmpty())
        .apply {
            w.song?.let { (title, artist) ->
                put("presence", JSONObject().put("track_title", title).put("artist_name", artist).put("album_name", "Low Tide").put("paused", w.paused)
                    .put("duration_ms", 252_000).put("position_ms", 71_000).put("updated_at", System.currentTimeMillis() / 1000.0)
                    .put("song", JSONObject().put("title", title).put("artist", artist).put("track_id", 3).put("album_id", 1)))
            }
        }

    private fun list(vararg w: Who) = JSONArray(w.map(::card))
    private fun pending(id: String, w: Who) = JSONObject().put("friendship_id", id).put("profile", card(w))

    /** your own page, as it was saved last */
    private var mine: JSONObject? = null
        set(value) {
            field = value
            gone = false
        }
    private var gone = false
    private fun own(): JSONObject? = mine?.takeIf { !gone } ?: if (gone || state == "nopage") null else card(you).put("enabled", true).put("friend_code", "SS-7KQ2-M9XD").put("visibility", "code_only").put("show_now_playing", true)

    private fun keep(body: String): JSONObject {
        mine = JSONObject(body).put("friend_code", own()?.optString("friend_code") ?: "SS-4TRV-8WQC")
        return JSONObject().put("ok", true).put("sent", state != "alone").put("code", if (state == "alone") "metasync_not_configured" else JSONObject.NULL).put("profile", mine)
    }

    /** somebody who didn't say yes to the rules yet has friends all the same */
    private val busy by lazy { state == "" || state == "rules" }
    private var agreed = false
    private val blocked = ArrayList<String>()

    private val reasons = listOf(
        "spam" to "Spam or a scam", "harassment" to "Harassment or threats", "hate" to "Hate", "sexual" to "Sexual content", "violence" to "Violence", "child_safety" to "Harms a child",
        "impersonation" to "Pretends to be somebody else", "copyright" to "It isn't theirs to share", "other" to "Something else",
    )
    private fun rules() = JSONObject().put("ok", true).put("accepted", agreed).put("version", 1).put("title", "Before you share")
        .put("intro", "Your profile, your playlists and your messages reach people on other servers. Going on means you agree to these rules.")
        .put("rules", JSONArray(listOf("Be kind. No harassment, no threats, no hate.", "Nothing sexual, nothing violent, and nothing that harms a child.", "Be yourself. Don't pretend to be somebody else, and no spam or scams.", "Only share what's yours to share.")))
        .put("outro", "You can report or block anybody. The people who run MetaSync read every report, and breaking the rules can cost you your profile or your playlist.")
        .put("terms_url", "https://ssync.net/terms/").put("note_max", 500).put("messages_max", 10)
        .put("reasons", JSONArray(reasons.map { (id, words) -> JSONObject().put("id", id).put("words", words) }))

    private fun waits(path: String) = state == "rules" && !agreed && listOf("/social/profile/save", "/social/friends/request", "/social/messages/send").any(path::endsWith)

    private fun overview() = JSONObject().put("configured", true)
        .put("profile", own() ?: JSONObject.NULL)
        .put("household", if (busy) list(home) else JSONArray())
        .put("friends", if (busy) list(*people.take(5).filter { it.handle !in blocked }.toTypedArray()) else JSONArray())
        .put("blocked", JSONArray(people.filter { it.handle in blocked }.map { pending("x${it.handle}", it) }))
        .put("incoming", if (state == "") JSONArray().put(pending("a", people[5])) else JSONArray())
        .put("outgoing", if (state == "") JSONArray().put(pending("b", Who("orla", "Orla Finch", "", "midnight", "", "#0f766e", null, null))) else JSONArray())
        .put("trouble", if (state == "trouble") "MetaSync didn't answer" else JSONObject.NULL)

    private fun played(some: Int) = JSONObject().put("minutes", 5423 / some).put("play_count", 1284 / some).put("unique_artists", 143 / some)
        .put("top_artists", JSONArray(artists.mapIndexed { i, a -> JSONObject().put("name", a).put("play_count", 212 / some - i * 11 / some).put("artist_id", if (i % 3 == 2) JSONObject.NULL else i + 1).put("image_url", "/art/${i + 8}.png") }))
        .put("top_tracks", JSONArray(songs.mapIndexed { i, s -> JSONObject().put("title", s).put("artist", artists[i % artists.size]).put("album", "Low Tide").put("play_count", 48 / some - i).put("track_id", if (i == 3) JSONObject.NULL else i + 1).put("album_id", i).put("duration_ms", 214_000 + i * 9_000).put("unplayable", if (i == 3) "missing" else JSONObject.NULL) }))
        .put("top_genres", JSONArray(listOf("dream pop" to 0.31, "slowcore" to 0.22, "ambient" to 0.17, "synthpop" to 0.12, "soul" to 0.08).map { (g, s) -> JSONObject().put("name", g).put("share", s) }))

    private fun page(handle: String): JSONObject {
        val w = (people + home + you).firstOrNull { it.handle == handle } ?: people[0]
        val own = w == you
        val shows = w.handle != "noor"
        return JSONObject().put("profile", card(w).put("stats_snapshot", if (!shows) JSONObject.NULL else JSONObject().put("period_30d", played(3)).put("period_6m", played(1))
            .put("top_albums", JSONArray(listOf("Low Tide", "Letters, Vol. 2", "Weiß", "Green Room", "Окна").mapIndexed { i, a -> JSONObject().put("title", a).put("artist", artists[i]).put("play_count", 97 - i * 12).put("album_id", if (i == 4) JSONObject.NULL else i).put("image_url", "/art/$i.png") }))))
            .put("taste_match", w.match ?: JSONObject.NULL)
            .put("taste_breakdown", if (own || !shows) JSONObject.NULL else JSONObject("""{"score":87.4,"per_period":{"period_30d":{"artist_overlap":0.42,"genre_similarity":0.88},"period_6m":{"artist_overlap":0.61,"genre_similarity":0.93}}}"""))
            .put("shared", if (own || !shows) JSONArray() else JSONArray(artists.mapIndexed { i, a -> JSONObject().put("name", a).put("mine", 140 - i * 13).put("theirs", 212 - i * 22).put("artist_id", i + 1).put("image_url", "/art/${i + 8}.png") }))
            .put("shared_genres", if (own || !shows) JSONArray() else JSONArray(listOf("dream pop", "slowcore", "ambient")))
            .put("in_their_rotation", if (own || !shows) JSONArray() else JSONArray(listOf("Glass Animals Society", "Velvet Static", "Moth & Lamp").mapIndexed { i, a -> JSONObject().put("name", a).put("image_url", "/art/${i + 20}.png") }))
            .put("playlists", JSONArray(entries().take(3))).put("since", "2026-12")
            .apply { if (own) put("own", JSONObject("""{"on_metasync":true,"look_waits":false,"visibility":"friends_only","show_top_plays":true}""")) }
    }

    private fun entries(): List<JSONObject> = listOf(
        Triple("Lamplight", "Mara Lindqvist", "slowcore"), Triple("Sunday, late", "Juno Vale", "soul"), Triple("2 am on the ring road", "Kitsune", "synthpop"),
        Triple("Rain on the skylight", "Theo Abara", "ambient"), Triple("Kitchen dancing with the lights off", "Orla Finch", "disco"), Triple("Long way round", "Marek", "indie folk"),
        Triple("Dub plates", "Juno Vale", "dub"), Triple("First snow", "Ida Brandt", "ambient"),
    ).mapIndexed { i, (name, owner, genre) ->
        JSONObject().put("key", "k$i").put("catalog_id", "pl_$i").put("name", name).put("owner_name", owner).put("server_name", "Harbour House").put("mode", if (i == 6) "stream" else "mirror")
            .put("description", if (i % 2 == 0) "Songs for when the last bus has gone. Added to most weekends, never in a hurry." else "")
            .put("genres", JSONArray(listOf(genre))).put("user_tags", JSONArray(if (i % 3 == 0) listOf("evening") else listOf<String>())).put("track_count", 24 + i * 7)
            .put("cover", if (i == 3 || i == 5) JSONObject.NULL else "/art/${i + 30}.png").put("artists", 18).put("artists_here", listOf(14, 9, 3, 18, 0, 6, 2, 11)[i])
            .put("share_url", "https://b.invalid/s/$i").put("updated_at", 1_766_900_000 + i * 90_000).put("from_here", false).put("already_followed", i == 1)
            .apply { if (i == 1) put("follow", JSONObject("""{"id":4,"mode":"mirror","playlist_id":12}""")) }
            .put("tracks", JSONArray(songs.mapIndexed { n, s -> JSONObject().put("title", s).put("artist", artists[n % artists.size]).put("album", "Low Tide").put("duration_ms", 214_000 + n * 9_000) }))
    }

    // ── messages ──

    private val began = System.currentTimeMillis() / 1000.0
    private val sent = ArrayList<JSONObject>()
    private fun message(n: Int, mine: Boolean, text: String, ago: Double, got: String = "read") = JSONObject().put("id", "m$n").put("n", n).put("mine", mine).put("kind", "text")
        .put("text", text).put("at", began - ago).put("state", if (mine) got else JSONObject.NULL).put("why_not", JSONObject.NULL).put("unread", false)

    private val day = 86_400.0
    private val talk by lazy {
        List(28) { i -> message(10 + i, i % 5 < 2, listOf("have you heard this one?", "not yet", "it's the kind that needs a whole evening", "ok, tomorrow then", "good")[i % 5], 9 * day - i * 4000.0) } + listOf(
            message(41, false, "that record you put on last night", 1 * day + 3000), message(42, false, "the one with the harbour on the sleeve?", 1 * day + 2980),
            message(43, true, "Low Tide! it's from 1994. I only have it because my aunt left it in the car", 1 * day + 2800), message(44, false, "😍", 1 * day + 2700),
            message(45, false, "Is this the same people? https://quiet-harbour.invalid/records/low-tide", 1 * day + 2650),
            message(46, true, "Yes, that's them. Side B is the better one, start with Paper Lanterns and don't skip the noise at the end, it belongs there.", 5400.0),
            message(47, false, "ok it's on now", 1500.0), message(48, false, "oh", 1440.0), message(49, false, "OH", 1430.0),
            message(50, true, "told you", 1200.0, "read"), message(51, true, "do you want to come over on Saturday? I'll bring the rest of the box", 1180.0, if (state == "failed") "sent" else "delivered"),
        ) + if (state != "failed") emptyList() else listOf(message(52, true, "around seven?", 60.0, "failed").put("why_not", "MetaSync couldn't be reached for a day."))
    }

    private fun other(w: Who) = JSONObject().put("profile_id", w.handle).put("handle", w.handle).put("display_name", w.name).put("avatar_color", w.color).put("avatar_data_url", card(w).getString("avatar_data_url"))
        .put("why_not", if (w.handle in listOf("kitsune", "ida")) "They have not turned on messaging yet." else JSONObject.NULL)

    private fun standing() = JSONObject().put("state", if (state in listOf("off", "nopage")) (if (state == "off") "off" else "no_profile") else "on").put("words", if (state == "off") "Messages are off for you." else JSONObject.NULL)
        .put("read_receipts", true).put("text_max", 4000)

    private fun conversations() = standing().put("unread", 3).put("friends", JSONArray(if (state == "alone") emptyList<JSONObject>() else people.take(5).map(::other)))
        .put("conversations", JSONArray(if (state in listOf("alone", "off", "nopage", "empty")) emptyList<JSONObject>() else listOf(
            other(people[1]).put("unread", 2).put("last", message(9, false, "I found the other half of that set, it was in the wrong sleeve the whole time", 240.0)),
            other(people[0]).put("unread", 0).put("last", talk.last()),
            other(people[3]).put("unread", 1).put("last", message(4, false, "Письмо пришло!", 1 * day)),
            other(people[4]).put("unread", 0).put("last", message(3, false, "ha", 4 * day)),
            other(people[5]).put("unread", 0).put("last", message(2, true, "thank you for the drone tape", 40 * day)),
        )))

    private fun conversation(who: String): JSONObject = standing().put("person", other(people.firstOrNull { it.handle == who } ?: people[0]).apply { if (state == "ended") put("why_not", "You are no longer friends.") })
        .put("messages", JSONArray(if (state == "empty") sent.toList() else talk + sent)).put("more", false).put("safety_code", "04417 92835 11870 56620 73391 20948 66105 38274 90513 47782 15036 82649")
        .put("key_changed_at", if (state == "ended") began - 1300 else JSONObject.NULL)

    private fun take(body: String): JSONObject {
        val said = JSONObject(body)
        val one = message(100 + sent.size, true, said.getString("text"), began - System.currentTimeMillis() / 1000.0, "sent").put("id", said.getString("id"))
        sent += one
        return JSONObject().put("ok", true).put("message", one)
    }

    /** what was typed is in one of these, or nothing was */
    private fun asked(query: String, vararg of: String): Boolean {
        val words = android.net.Uri.parse("?$query").getQueryParameter("q").orEmpty().trim()
        return words.isEmpty() || of.any { it.contains(words, ignoreCase = true) }
    }

    private fun answer(path: String, query: String, body: String = ""): JSONObject? = when {
        state == "away" -> null
        waits(path) -> JSONObject().put("code", "rules").put("message", "Sharing has a few rules to agree to first.")
        path.endsWith("/social/rules") -> rules()
        path.endsWith("/social/rules/accept") -> rules().also { agreed = true }
        path.endsWith("/report") -> JSONObject().put("ok", true)
        path.endsWith("/social/friends/block") -> JSONObject().put("ok", true).also { blocked += JSONObject(body).getString("target_handle") }
        path.endsWith("/social/friends/remove") -> JSONObject().put("ok", true).also { blocked.clear() }
        path.endsWith("/social/messages/unread") -> JSONObject().put("on", state !in listOf("off", "nopage")).put("unread", 3)
        path.endsWith("/social/messages/send") -> take(body)
        "/social/messages/with/" in path -> conversation(path.substringAfterLast('/'))
        path.endsWith("/social/messages") -> conversations()
        "/social/messages/" in path -> standing().put("ok", true)
        path.endsWith("/social/overview") -> overview()
        path.endsWith("/social/profile/save") -> keep(body)
        path.endsWith("/social/profile/delete") -> when (state) {
            "older" -> JSONObject().put("code", "refused").put("message", "Paired devices can't use this.")
            "broken" -> JSONObject().put("code", "broken").put("message", "MetaSync didn't answer")
            else -> JSONObject().put("ok", true).also { gone = true }
        }
        path.endsWith("/social/profile/rotate-code") -> JSONObject().put("ok", true).also { mine = own()?.put("friend_code", "SS-2NXB-5JHP") }
        "/social/view/" in path -> page(path.substringAfterLast('/'))
        path.endsWith("/social/search") -> JSONObject().put("results", JSONArray((people + Who("ormond", "Ormond Reyes", "vinyl only", "paper", "", "#4d7c0f", null, null)).filter { asked(query, it.name, it.handle) }.map(::card)))
        path.endsWith("/social/blend") -> JSONObject("""{"playlist_id":5,"name":"You & Mara","track_count":40,"owned_count":31}""")
        "/social/friends/" in path -> JSONObject("""{"success":true}""")
        path.endsWith("/playlist-catalog/search") -> JSONObject().put("configured", true)
            .put("results", if ("offset=0" in query) JSONArray(entries().filter { asked(query, it.getString("name"), it.getString("owner_name")) }) else JSONArray()).put("more", false)
        "/playlist-catalog/entries/" in path -> JSONObject().put("entry", entries()[path.substringAfterLast("/k").toIntOrNull() ?: 0]).put("have", JSONArray(songs.indices.map { it != 3 && it != 6 }))
        path.endsWith("/songs") -> JSONObject().put("follow", follows()[1]).put("description", "Heavy ones only.").put("songs", JSONArray(songs.mapIndexed { n, s -> JSONObject().put("id", if (n == 6) JSONObject.NULL else "$n").put("title", s).put("artist", artists[n % artists.size]).put("album", "Low Tide").put("duration_ms", 214_000 + n * 9_000) }))
        path.endsWith("/playlist-follows") -> JSONObject().put("follows", JSONArray(if (state == "alone") emptyList<JSONObject>() else follows()))
        path.endsWith("/playlist-follows/copy") -> JSONObject("""{"success":true,"playlist":{"id":9,"name":"Lamplight","track_count":24}}""")
        else -> null
    }

    private fun follows() = listOf(
        JSONObject("""{"id":4,"name":"Sunday, late","mode":"mirror","origin":"https://harbour.invalid","playlist_id":12,"state":"ok","track_count":31,"cover":"/art/31.png"}"""),
        JSONObject("""{"id":5,"name":"Dub plates","mode":"stream","origin":"https://junos-records.invalid","state":"ok","track_count":66,"cover":"/art/36.png"}"""),
        JSONObject("""{"id":6,"name":"First snow","mode":"mirror","origin":"https://ida.invalid","playlist_id":13,"state":"unreachable","track_count":73}"""),
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            val made = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("sandbox")
            val art = Regex("/art/(\\d+)").find(url.encodedPath)?.groupValues?.get(1) ?: Regex("/artwork/album/(\\d+)").find(url.encodedPath)?.groupValues?.get(1)
            if (art != null) return@addInterceptor made.code(200).body(picture(art.toInt(), 500, webp = false).toResponseBody("image/png".toMediaType())).build()
            val body = chain.request().body?.let { b -> okio.Buffer().also { b.writeTo(it) }.readUtf8() }.orEmpty()
            val said = answer(url.encodedPath, url.query.orEmpty(), body)
            made.code(if (said == null) 404 else mapOf("rules" to 409, "refused" to 403, "broken" to 502)[said.optString("code")] ?: 200).body((said ?: JSONObject()).toString().toResponseBody("application/json".toMediaType())).build()
        }.build()
        val api = PlayerApiClient("http://sandbox.invalid", http)
        val coordinator = PlaybackCoordinator(api, lifecycleScope, { null })
        val tv = intent.getBooleanExtra("tv", false)
        val what = intent.getStringExtra("page") ?: "social"
        val who = intent.getStringExtra("who") ?: "mara"
        val entry = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(CatalogEntry.serializer(), entries()[intent.getIntExtra("n", 0)].toString())
        val start: PlayerDestination = when (what) {
            "edit" -> PlayerDestination.SocialEdit
            "profile" -> PlayerDestination.SocialProfile(who)
            "talk" -> PlayerDestination.SocialTalk(who)
            "playlist" -> PlayerDestination.CatalogPlaylist(entry)
            "by" -> PlayerDestination.CatalogBy("Juno Vale")
            "followed" -> PlayerDestination.FollowedPlaylist(5, "Dub plates", "/art/36.png")
            else -> PlayerDestination.Social
        }
        PlayerNavPrefs.social.value = true
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalIsTv provides tv, LocalSoulSyncImageLoader provides remember { coil.ImageLoader.Builder(this).okHttpClient(http).build() }) {
                    var stack by remember { mutableStateOf(listOf(start)) }
                    val memory = remember { PageMemory(null) }
                    val go: (PlayerDestination) -> Unit = { stack = stack + it }
                    BackHandler(stack.size > 1) { stack = stack.dropLast(1) }
                    Box(Modifier.fillMaxSize().background(SoulSyncColors.BgPrimary)) {
                        val now = stack.last()
                        val bare = tv || now is PlayerDestination.SocialProfile || now is PlayerDestination.SocialTalk
                        MessagesWaiting(api)
                        Box(if (bare) Modifier.fillMaxSize() else Modifier.fillMaxSize().statusBarsPadding().padding(top = 60.dp)) {
                            key(now) {
                                memory.Page(now) {
                                    when (now) {
                                        is PlayerDestination.SocialProfile -> ProfileScreen(now.handle, now.seed, api, coordinator, go) { }
                                        PlayerDestination.SocialEdit -> EditPageScreen(api, go)
                                        is PlayerDestination.SocialTalk -> TalkScreen(now.handle, now.seed, api, go)
                                        is PlayerDestination.CatalogPlaylist -> CatalogPlaylistScreen(now.entry, api, go)
                                        is PlayerDestination.CatalogBy -> CatalogByScreen(now.owner, api, go)
                                        is PlayerDestination.FollowedPlaylist -> FollowedPlaylistScreen(now.followId, now.name, now.cover, api, coordinator)
                                        else -> SocialScreen(api, go, start = what)
                                    }
                                }
                            }
                        }
                        RulesHost(api)
                        if (what == "add") {
                            val list = rememberSocialPeople(api, again = false)
                            AddFriendSheet(api, list, OwnPage("you", "Robin", enabled = true, code = "SS-7KQ2-M9XD"), onDismiss = {}) { }
                        }
                    }
                }
            }
        }
    }

    /** a made-up cover or face: two colours, a shape or two */
    private fun picture(n: Int, side: Int, webp: Boolean): ByteArray {
        fun hue(h: Float, s: Float, v: Float) = android.graphics.Color.HSVToColor(floatArrayOf((h % 360 + 360) % 360, s, v))
        val base = n * 67f + 12f
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val f = side.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, 0f, f * 0.7f, f, hue(base, 0.62f, 0.82f), hue(base + 70, 0.7f, 0.30f), Shader.TileMode.CLAMP) }
        canvas.drawRect(0f, 0f, f, f, paint)
        paint.shader = null
        paint.color = hue(base + 160, 0.45f, 0.95f)
        when (n % 4) {
            0 -> canvas.drawCircle(f * 0.66f, f * 0.36f, f * 0.2f, paint)
            1 -> for (i in 0 until 5) canvas.drawRect(0f, f * (0.52f + i * 0.09f), f, f * (0.545f + i * 0.095f), paint)
            2 -> { canvas.drawCircle(f * 0.5f, f * 0.42f, f * 0.19f, paint); canvas.drawCircle(f * 0.5f, f * 1.02f, f * 0.36f, paint) }
            else -> { canvas.rotate(35f, f / 2, f / 2); canvas.drawRect(f * 0.42f, -f, f * 0.58f, f * 2, paint) }
        }
        val out = ByteArrayOutputStream()
        @Suppress("DEPRECATION")
        bitmap.compress(if (webp) Bitmap.CompressFormat.WEBP else Bitmap.CompressFormat.PNG, 85, out)
        return out.toByteArray()
    }
}
