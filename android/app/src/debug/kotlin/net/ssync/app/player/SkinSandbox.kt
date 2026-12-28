package net.ssync.app.player

import okhttp3.Request
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject

/** debug only: the looks people share, as the server hands them out. what's shared here stays shared until the app ends */
internal object SkinSandbox {
    private val skins = mutableListOf(
        row("Ana", """{"id":"night-train","name":"Night Train","v":1,"stage":"cassette","back":{"kind":"fade","colors":["#1B2A49","#05070D"],"dim":0.62,"grain":true},
            "ink":"#F4EBD0","accent":"#F6AE2D","seek":"ticks","font":"condensed","corner":22,"parts":{"shell":"#20304F","label":"#F4EBD0","lines":"#F26419","pen":"#1B2A49","window":"#05070D","reel":"#F6AE2D"}}"""),
        row("Marlow with the long name", """{"id":"glow","name":"Raspberry afternoon in the garden","v":1,"stage":"vinyl","back":{"kind":"glow","colors":["#2B0718","#E63974","#FF9F6B"],"dim":0.62,"grain":false},
            "ink":"#FFFFFF","accent":"#FFD1DC","seek":"wave","font":"script","corner":22,"parts":{"plate":"#FFFFFF@0.08","record":"#E63974@0.7","arm":"#FFFFFF"}}"""),
        row("Ben", """{"id":"holo","name":"From a newer app","v":1,"stage":"hologram","back":{"kind":"flat","colors":["#000000"]}}"""),
    )

    private fun row(who: String, skin: String, yours: Boolean = false) =
        JSONObject().put("yours", yours).put("profile", JSONObject().put("name", who)).put("skin", JSONObject(skin))

    fun answer(request: Request): Pair<Int, String> = synchronized(skins) {
        val id = request.url.pathSegments.last()
        when (request.method) {
            "PUT" -> {
                skins.removeAll { it.getBoolean("yours") && it.getJSONObject("skin").getString("id") == id }
                skins.add(0, row("Dev", Buffer().also { request.body?.writeTo(it) }.readUtf8(), yours = true))
                200 to """{"success":true}"""
            }
            "DELETE" -> 200 to """{"success":true,"deleted":${skins.removeAll { it.getBoolean("yours") && it.getJSONObject("skin").getString("id") == id }}}"""
            else -> 200 to JSONObject().put("success", true).put("skins", JSONArray(skins)).toString()
        }
    }
}
