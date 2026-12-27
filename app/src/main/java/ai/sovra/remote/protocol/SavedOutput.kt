package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

data class ChatAttachment(val id: String, val name: String, val mime: String)

internal fun chatAttachments(value: JsonElement?): List<ChatAttachment> =
    (value as? JsonArray).orEmpty().mapNotNull {
        val row = it as? JsonObject ?: return@mapNotNull null
        ChatAttachment(row.textField("id") ?: return@mapNotNull null,
            row.textField("name") ?: return@mapNotNull null, row.textField("mime") ?: return@mapNotNull null)
    }

data class SavedOutput(val id: String, val title: String, val kind: String, val fileName: String, val version: Long) {
    val isProgressPreview get() = kind == "preview_png" || kind == "preview_html" || kind == "preview_website"
    val isWebsite get() = kind == "webpage" || kind == "static_website"
    val mime: String
        get() = when (kind) {
            "webpage", "static_website", "preview_html", "preview_website" -> "text/html"
            "preview_png" -> "image/png"
            "picture" -> inferMimeFromName(fileName, "image/svg+xml")
            "document", "note", "checklist" -> inferMimeFromName(fileName, "text/markdown")
            "table" -> inferMimeFromName(fileName, "text/csv")
            else -> inferMimeFromName(fileName)
        }
}

internal fun JsonObject.textField(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
internal fun JsonObject.numberField(key: String) = (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull

internal fun parseOutputs(value: JsonElement): List<SavedOutput>? {
    val page = value as? JsonObject ?: return null
    val rows = page["outputs"] as? JsonArray ?: return null
    val previews = page["previews"] ?: JsonArray(emptyList())
    if (previews !is JsonArray) return null
    return (rows + previews).map {
        val row = it as? JsonObject ?: return null
        SavedOutput(
            row.textField("id")?.takeIf(String::isNotEmpty) ?: return null,
            row.textField("title") ?: return null,
            row.textField("kind") ?: return null,
            row.textField("file_name") ?: return null,
            row.numberField("updated_at_ms") ?: return null,
        )
    }
}

internal data class FileRequest(val session: String, val text: String, val previous: Set<String>) {
    fun result(messages: List<Message>, current: String?): ChatAttachment? {
        if (current != session) return null
        val last = messages.lastOrNull { it.fromYou } ?: return null
        if (last.text.trim() != text) return null
        return last.attachments.firstOrNull { it.id.startsWith("found-file-") && it.id !in previous }
    }
}
