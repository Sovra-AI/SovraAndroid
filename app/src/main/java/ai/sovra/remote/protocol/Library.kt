package ai.sovra.remote.protocol

import kotlinx.serialization.json.*

internal fun validProjectId(id: String) = id.length in 1..128 && id.all {
    it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_'
}

internal enum class LibraryKind(val wire: String, val label: String) {
    Saved("saved", "Saved work"), Note("note", "Notes"), File("file", "Files"),
    Folder("folder", "Folders"), Meeting("meeting", "Meetings"), Recording("recording", "Recordings"),
}

internal data class LibraryProject(val id: String, val name: String, val revision: Long)
internal data class LibraryQuery(
    val project: String? = null,
    val filter: LibraryKind? = null,
    val search: String = "",
    val offset: Long = 0,
) {
    fun json() = buildJsonObject {
        put("kind", "library")
        project?.let { put("project", it) }
        filter?.let { put("filter", it.wire) }
        if (search.isNotBlank()) put("query", search.trim())
        put("offset", offset)
    }
}

internal data class LibraryItem(
    val id: String, val title: String, val kind: LibraryKind, val updated: Long,
    val projects: List<String>, val origin: String?, val detail: String,
) {
    val key get() = Triple(kind, id, origin)

    fun reader(offset: Long, scope: String? = null): JsonObject? {
        if (kind == LibraryKind.Recording || offset < 0) return null
        return buildJsonObject {
            put("kind", "library_item")
            if (kind != LibraryKind.Saved) put("project", projects.singleOrNull() ?: return null)
            else scope?.let { put("project", it) }
            put("item_kind", kind.wire)
            put("id", id)
            put("updated_at_ms", updated)
            put("offset", offset)
        }
    }

    fun link(project: LibraryProject, linked: Boolean): JsonObject? {
        if (kind != LibraryKind.Saved || project.id == origin || linked == (project.id in projects)) return null
        return buildJsonObject {
            put("kind", "library_link")
            put("project", project.id)
            put("id", id)
            put("revision", project.revision)
            put("updated_at_ms", updated)
            put("linked", linked)
        }
    }
}

internal data class LibraryPage(
    val projects: List<LibraryProject>,
    val items: List<LibraryItem>,
    val next: Long?,
    val notice: String? = null,
)
internal data class LibraryText(val text: String, val next: Long?)

private fun JsonObject.id() = textField("id")?.takeIf(::isValidId)
private fun JsonObject.next(offset: Long): Long? =
    numberField("next_offset")?.takeIf { it > offset }

internal fun libraryPage(value: JsonElement, request: LibraryQuery): LibraryPage? {
    val root = value as? JsonObject ?: return null
    val entries = root["projects"] as? JsonArray ?: return null
    val rows = root["items"] as? JsonArray ?: return null
    if (entries.size > 500 || rows.size > 40) return null
    val projects = entries.map {
        val row = it as? JsonObject ?: return null
        LibraryProject(row.id()?.takeIf(::validProjectId) ?: return null, row.textField("name")?.takeIf(String::isNotBlank) ?: return null,
            row.numberField("revision")?.takeIf { revision -> revision > 0 } ?: return null)
    }
    val known = projects.mapTo(mutableSetOf()) { it.id }
    if (known.size != projects.size || request.project != null && request.project !in known) return null
    val items = rows.map {
        val row = it as? JsonObject ?: return null
        val kind = LibraryKind.entries.find { type -> type.wire == row.textField("kind") } ?: return null
        if (request.filter != null && kind != request.filter) return null
        val memberships = (row["projects"] as? JsonArray ?: return null).map { entry ->
            (entry as? JsonPrimitive)?.takeIf { id -> id.isString && id.content in known }?.content ?: return null
        }
        if (memberships.distinct().size != memberships.size || request.project != null && request.project !in memberships) return null
        if (kind != LibraryKind.Saved && memberships.size != 1) return null
        val origin = when (row["origin"]) {
            null, JsonNull -> null
            else -> row.textField("origin")?.takeIf { id -> id in memberships } ?: return null
        }
        if (kind != LibraryKind.Saved && origin == null) return null
        LibraryItem(row.id() ?: return null, row.textField("title") ?: return null, kind,
            row.numberField("updated_at_ms") ?: return null, memberships, origin, row.textField("detail") ?: return null)
    }
    if (items.distinctBy { it.key }.size != items.size) return null
    val next = if (root["next_offset"] == null || root["next_offset"] == JsonNull) null else root.next(request.offset) ?: return null
    val notice = root.textField("notice")?.takeIf(String::isNotBlank)
    return LibraryPage(projects, items, next, notice)
}

internal fun libraryText(value: JsonElement, offset: Long): LibraryText? {
    val root = value as? JsonObject ?: return null
    val text = root.textField("text")?.takeIf { utf8Length(it) <= 32 * 1024 } ?: return null
    val next = if (root["next_offset"] == null || root["next_offset"] == JsonNull) null else root.next(offset) ?: return null
    return LibraryText(text, next)
}

internal fun projectChatsQuery(project: String) = buildJsonObject {
    put("kind", "project_chats")
    put("project", project)
}
