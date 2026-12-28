package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

const val MAX_CHAT_PLACES = 24

/** Read-only place metadata attached to an assistant chat reply. */
data class ChatPlace(
    val name: String,
    val area: String = "",
    val description: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
) {
    val hasCoordinates: Boolean get() = latitude != null && longitude != null
}

/**
 * Parses `places` from inspect elements or `data(messages)` rows.
 * Drops entries without a non-empty string `name`, keeps coordinates only when both
 * `latitude` and `longitude` are strict finite JSON numbers in valid degree ranges,
 * and caps the list at [MAX_CHAT_PLACES].
 */
internal fun chatPlaces(value: JsonElement?): List<ChatPlace> {
    val items = value as? JsonArray ?: return emptyList()
    return items.mapNotNull { item ->
        val obj = item as? JsonObject ?: return@mapNotNull null
        val name = obj.plainString("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val area = obj.plainString("area")?.trim().orEmpty()
        val description = obj.plainString("description")?.trim().orEmpty()
        val lat = obj.strictNumber("latitude")
        val lon = obj.strictNumber("longitude")
        val validCoords = lat != null && lon != null &&
            lat.isFinite() && lon.isFinite() &&
            lat in -90.0..90.0 && lon in -180.0..180.0
        ChatPlace(
            name = name,
            area = area,
            description = description,
            latitude = if (validCoords) lat else null,
            longitude = if (validCoords) lon else null,
        )
    }.take(MAX_CHAT_PLACES)
}

private fun JsonObject.plainString(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.strictNumber(key: String): Double? =
    (get(key) as? JsonPrimitive)?.takeIf { !it.isString && it.booleanOrNull == null }?.doubleOrNull
