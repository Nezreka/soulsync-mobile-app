package net.ssync.player

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * "play on": a phone drives another SoulSync screen (a TV) through the
 * server. the TV waits on its inbox; the phone sends commands and reads what
 * the TV is doing from the targets list (the server's presence beats).
 */
@Serializable
data class RemoteTarget(
    @SerialName("device_id") val deviceId: String,
    val name: String = "",
    val platform: String? = null,
    @SerialName("is_tv") val isTv: Boolean = false,
    val online: Boolean = false,
    val now: RemoteNow? = null,
)

@Serializable
data class RemoteNow(
    @SerialName("item_type") val itemType: String = "",
    @SerialName("item_id") val itemId: String = "",
    val title: String = "",
    val subtitle: String? = null,
    val artwork: String? = null,
    @SerialName("parent_id") val parentId: String? = null,
    val position: Double = 0.0,
    val duration: Double? = null,
    val playing: Boolean = false,
)

@Serializable
data class RemoteCommand(
    val id: String = "",
    val action: String = "",
    val args: JsonObject = JsonObject(emptyMap()),
)

@Serializable
internal data class RemoteTargetsEnvelope(val targets: List<RemoteTarget> = emptyList())

@Serializable
internal data class RemoteInboxEnvelope(val commands: List<RemoteCommand> = emptyList())
