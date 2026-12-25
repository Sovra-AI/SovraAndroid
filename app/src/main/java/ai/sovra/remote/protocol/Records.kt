/* The computer's records, independent of which sidebar rows its window draws.
 * Mirrors SovraHarness/crates/sovra-core/src/remote_control/data.rs and iOS Records.swift.
 */
package ai.sovra.remote.protocol

import java.text.Normalizer
import java.util.Locale
import kotlinx.serialization.json.*

const val MAX_DATA_PAGE = 200

sealed interface DataQuery {
    data class Chats(val limit: Int? = null) : DataQuery
    data class Messages(val chat: String, val before: Int? = null, val limit: Int? = null) : DataQuery
    data object Schedules : DataQuery
    data object Skills : DataQuery

    val isPlain: Boolean get() = this !is Messages

    fun toJson(): JsonObject = buildJsonObject {
        when (val query = this@DataQuery) {
            is Chats -> { put("kind", "chats"); query.limit?.let { put("limit", it) } }
            is Messages -> {
                put("kind", "messages"); put("chat", query.chat)
                query.before?.let { put("before", it) }; query.limit?.let { put("limit", it) }
            }
            Schedules -> put("kind", "schedules")
            Skills -> put("kind", "skills")
        }
    }
}

fun validateDataQuery(query: DataQuery): String? {
    val limit = when (query) {
        is DataQuery.Chats -> query.limit
        is DataQuery.Messages -> query.limit
        DataQuery.Schedules, DataQuery.Skills -> null
    }
    if (limit != null && limit !in 1..MAX_DATA_PAGE) return "Ask for between 1 and $MAX_DATA_PAGE items."
    if (query is DataQuery.Messages) {
        if (query.chat.isEmpty() || utf8Length(query.chat) > 128 || query.chat.any { it.isISOControl() }) return "Choose a chat first."
        if (query.before != null && query.before < 0) return "Choose a valid position in the chat."
    }
    return null
}

data class ChatSummary(val id: String, val title: String, val scheduled: Boolean, val pinned: Boolean,
                       val updatedAtMs: Long, val preview: String, val messages: Int, val project: String? = null)
data class ChatList(val chats: List<ChatSummary>, val total: Int, val open: String?, val saysWhichIsOpen: Boolean)

/** A malformed reply is not an empty history. Unknown future kinds are omitted. */
fun parseChats(value: JsonElement): ChatList? {
    val root = value as? JsonObject ?: return null
    fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
    fun JsonObject.number(key: String) = (get(key) as? JsonPrimitive)?.takeUnless { it.isString }
    val total = root.number("total")?.intOrNull?.takeIf { it >= 0 } ?: return null
    val items = root["chats"] as? JsonArray ?: return null
    val chats = mutableListOf<ChatSummary>()
    val seen = mutableSetOf<String>()
    for (item in items) {
        val row = item as? JsonObject ?: return null
        val id = row.text("id")?.takeIf { it.isNotEmpty() } ?: return null
        val title = row.text("title") ?: return null
        val kind = row.text("kind") ?: return null
        val pinned = row.number("pinned")?.booleanOrNull ?: return null
        val updated = row.number("updated_at_ms")?.longOrNull ?: return null
        val preview = row.text("preview") ?: return null
        val messages = row.number("messages")?.intOrNull?.takeIf { it >= 0 } ?: return null
        if (kind != "chat" && kind != "scheduled") continue
        if (!seen.add(id)) return null
        val project = when (row["project"]) {
            null, JsonNull -> null
            else -> row.text("project")?.takeIf(::isValidId) ?: return null
        }
        chats += ChatSummary(id, title, kind == "scheduled", pinned, updated, preview, messages, project)
    }
    val open = root.text("open")
    if (open == null && root["open"] != null && root["open"] != JsonNull) return null
    return ChatList(chats, total, open?.takeIf { it.isNotEmpty() }, "open" in root)
}

/** Same local title/preview search as iOS; it never changes the computer's search box. */
fun matchChats(chats: List<ChatSummary>, query: String): List<ChatSummary> {
    fun folded(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)
    val words = folded(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return chats
    return chats.filter { chat ->
        val title = folded(chat.title)
        val preview = folded(chat.preview)
        words.all { it in title || it in preview }
    }
}
