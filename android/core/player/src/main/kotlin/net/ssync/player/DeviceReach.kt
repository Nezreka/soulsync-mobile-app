package net.ssync.player

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** where /api/devices/me says the server can be reached */
data class DeviceReach(val addresses: List<String>, val publicUrl: String?)

private val reachJson = Json { ignoreUnknownKeys = true }

fun parseDeviceReach(body: String): DeviceReach {
    val root = reachJson.parseToJsonElement(body).jsonObject
    val urls = (root["addresses"] as? JsonArray).orEmpty().mapNotNull { el ->
        (el as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.takeIf { it.startsWith("https://") }
    }
    val public = (root["public_url"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
        ?.takeIf { it.startsWith("https://") }
    return DeviceReach(urls, public)
}
