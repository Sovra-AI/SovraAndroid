package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class ActivityRow(val title: String, val state: String, val detail: String)
data class ActivityCard(val title: String, val status: String, val rows: List<ActivityRow>)
data class ChatSpeaker(val name: String, val role: String)

internal fun chatActivityCards(value: JsonElement?): List<ActivityCard> =
    (value as? JsonArray).orEmpty().mapNotNull { item ->
        val card = item as? JsonObject ?: return@mapNotNull null
        val title = card.label("title") ?: return@mapNotNull null
        val rows = (card["rows"] as? JsonArray).orEmpty().mapNotNull row@{ entry ->
            val row = entry as? JsonObject ?: return@row null
            val name = row.label("title") ?: return@row null
            ActivityRow(name, row.label("state").orEmpty(), row.label("detail").orEmpty())
        }
        ActivityCard(title, card.label("status").orEmpty(), rows)
    }

internal fun chatSpeaker(value: JsonElement?): ChatSpeaker? {
    val speaker = value as? JsonObject ?: return null
    return ChatSpeaker(speaker.label("name") ?: return null, speaker.label("role").orEmpty())
}

private fun JsonObject.label(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
