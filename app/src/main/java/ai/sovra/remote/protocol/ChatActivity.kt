package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class ActivityRow(
    val title: String, val state: String, val detail: String,
    val sources: List<ResearchSource> = emptyList(),
)
data class ActivityCard(
    val title: String, val status: String, val rows: List<ActivityRow>,
    /** Only research has a phase. Older computers keep the ordinary activity card. */
    val phase: String? = null,
    val finished: Boolean = false,
) {
    val interrupted get() = status == "Stopped" || status == "Research could not finish"
    val partial get() = finished && !interrupted && (
        status.startsWith("Partial report") || rows.any { it.state == "Couldn’t finish" }
    )
    val sources = rows.flatMap { it.sources }.sortedByDescending { it.read }.distinctBy { it.url }
}
data class ChatSpeaker(val name: String, val role: String)

internal fun chatActivityCards(value: JsonElement?): List<ActivityCard> =
    (value as? JsonArray).orEmpty().mapNotNull { item ->
        val card = item as? JsonObject ?: return@mapNotNull null
        val title = card.label("title") ?: return@mapNotNull null
        val research = card.label("kind") == "research"
        val rows = (card["rows"] as? JsonArray).orEmpty().mapNotNull row@{ entry ->
            val row = entry as? JsonObject ?: return@row null
            val name = row.label("title") ?: return@row null
            val sources = if (!research) emptyList() else (row["sources"] as? JsonArray).orEmpty().mapNotNull source@{ raw ->
                val item = raw as? JsonObject ?: return@source null
                val url = item.label("url") ?: return@source null
                val host = researchHost(url) ?: return@source null
                ResearchSource(item.label("title").orEmpty().ifBlank { host }, url, host, item["read"] == JsonPrimitive(true))
            }
            ActivityRow(name, row.label("state").orEmpty(), row.label("detail").orEmpty(), sources)
        }
        ActivityCard(
            title, card.label("status").orEmpty(), rows,
            phase = if (research) card.label("phase").orEmpty() else null,
            finished = card["finished"] == JsonPrimitive(true),
        )
    }

internal fun chatSpeaker(value: JsonElement?): ChatSpeaker? {
    val speaker = value as? JsonObject ?: return null
    return ChatSpeaker(speaker.label("name") ?: return null, speaker.label("role").orEmpty())
}

private fun JsonObject.label(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
