package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

data class SavedOutput(val id: String, val title: String, val kind: String, val fileName: String, val version: Long) {
    val isWebsite get() = kind == "webpage" || kind == "static_website"
}

internal fun JsonObject.textField(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
internal fun JsonObject.numberField(key: String) = (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull

internal fun parseOutputs(value: JsonElement): List<SavedOutput>? {
    val rows = (value as? JsonObject)?.get("outputs") as? JsonArray ?: return null
    return rows.map {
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
