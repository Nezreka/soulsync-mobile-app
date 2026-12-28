package net.ssync.app.player

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.delay
import net.ssync.app.player.together.ListenTogether
import net.ssync.app.player.together.ListenTogetherHost
import net.ssync.app.player.together.ListenTogetherSheets
import net.ssync.app.player.together.OpenRoom
import net.ssync.player.PlayerApiClient
import net.ssync.player.SoulSyncPlaybackService
import net.ssync.player.together.ListeningParty
import net.ssync.player.together.ListeningRooms
import net.ssync.player.together.RoomReply

/** debug only: a listening party made up here, for [PhonePlayerSandboxActivity]'s "room": start, list, host, guest, quiet, song, queue */
internal object RoomSandbox {
    private val people = listOf("Ana" to "#aa3355", "Marlow" to "#2f7fd6", "Jo" to "#1b998b", "Grandma Rose" to "#f59e0b", "Dev" to "#8b5cf6")

    fun people() = """{"success":true,"people":[${people.drop(1).mapIndexed { i, (n, c) -> """{"id":${i + 2},"name":"$n","avatar_color":"$c"}""" }.joinToString()}]}"""

    private fun who(i: Int) = """{"name":"${people[i].first}","avatar_color":"${people[i].second}"}"""

    private fun song(id: Int, title: String, artist: String, by: Int, play: Boolean = true) =
        """{"id":$id,"track_id":$id,${if (play) """"title":"$title","artist":"$artist","artwork":"/api/art/${id % 5}.png",""" else ""}"duration_ms":252000,"added_by":${by + 1},"profile":${who(by)},"may_play":$play}"""

    const val LINK = """{"success":true,"link":{"id":7,"kind":"party","title":"Friday kitchen","state":"live"},"url":"https://soulsync.example.net/share/3fKq9sVd2LhXw8RzTb6NpYcM0aGe5uJi","reach":"anywhere","no_login":false}"""

    /** [kind] host: yours, with suggestions waiting and Mia by link. guest: Ana's. quiet: her song isn't for you */
    fun party(kind: String): String {
        val now = System.currentTimeMillis() / 1000.0
        val host = kind != "guest" && kind != "quiet"
        val me = if (host) 0 else 1
        val songs = listOf(song(1, "Paper Lanterns", "The Quiet Harbour", 0, kind != "quiet"), song(2, "Green Room", "Ada Fields", 2), song(3, "Weiß", "Nordlicht", 1), song(4, "Ночь", "Город", 0, false), song(5, "Low Tide", "The Quiet Harbour", 0))
        val asked = listOf(song(11, "Everything We Said When the Lights Went Out in September", "Marlow & the Long Way Home", 1), song(12, "Green Room", "Ada Fields", 3))
        val said = listOf(Triple(0, "system", "started listening"), Triple(1, "system", "joined"), Triple(1, "chat", "this one takes me back"), Triple(0, "chat", "wait for the last chorus"), Triple(3, "chat", "Turn it up!"))
        return """{"id":"demo","title":"Friday kitchen","item_type":"track","status":"playing","position":96.0,"position_at":$now,"server_now":$now,
            "is_host":$host,"guest_link":"off","is_member":true,"control_mode":"host","host_profile":${who(0)},
            "members":[${(0..3).joinToString { """{"profile_id":${it + 1},"is_host":${it == 0},"you":${it == me},"seen_at":${now - 1},"profile":${who(it)}}""" }},{"profile_id":-1000000012,"seen_at":${now - 1},"profile":{"name":"Mia (guest)","avatar_color":"#d9480f","guest":true,"guest_id":12}}],
            "messages":[${said.mapIndexed { i, (p, k, b) -> """{"id":${i + 1},"kind":"$k","body":"$b","you":${p == me},"profile":${who(p)}}""" }.joinToString()}],
            "music":{"song_id":1,"adds":"suggest","can_add":"${if (host) "yes" else "suggest"}","finished":false,"rev":1,"song":${songs[0]},
                "songs":[${songs.joinToString()}],"suggestions":[${asked.joinToString()}]}}"""
    }

    @Composable
    fun Show(kind: String, activity: ComponentActivity, coordinator: PlaybackCoordinator, api: PlayerApiClient) {
        val rooms = remember { mutableStateOf(emptyList<ListeningParty>()) }
        ListenTogetherHost(coordinator, api, casting = false)
        ListenTogetherSheets(api, casting = false)
        LaunchedEffect(kind) {
            if (kind == "start") {
                ListenTogether.asking = ListenTogether.ofNow(coordinator)
                return@LaunchedEffect
            }
            if (kind == "list") {
                rooms.value = (ListeningRooms.list() as? RoomReply.Ok)?.data.orEmpty()
                return@LaunchedEffect
            }
            // the service has the room: it's made when somebody asks for its player
            MediaController.Builder(activity, SessionToken(activity, ComponentName(activity, SoulSyncPlaybackService::class.java))).buildAsync()
            while (!ListeningRooms.join("demo")) delay(200)
            ListenTogether.open = kind != "song"
        }
        if (kind == "list") {
            Column(Modifier.padding(16.dp).padding(top = 48.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { rooms.value.forEach { OpenRoom(it, api) } }
        }
    }
}
