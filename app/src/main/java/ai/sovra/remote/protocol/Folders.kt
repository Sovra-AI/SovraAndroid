/*
 * Folders of the computer (the `folders` read), mirrored from the desktop's
 * `crates/sovra-core/src/remote_control/folders.rs`. Paths are the computer's own words and
 * may be Windows ones: the phone sends back what it was given and never builds or splits one.
 */
package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val MAX_PATH_BYTES = 4096
private const val MAX_FOLDER_NAME = 80
private const val NOT_IN_NAMES = "/\\:*?\"<>|"
private val RESERVED_NAME = Regex("(?i)(con|prn|aux|nul|com[0-9¹²³]|lpt[0-9¹²³]|conin\\$|conout\\$)")

/** @property repository agents can each work in their own copy of it. */
data class Folder(val path: String, val name: String, val repository: Boolean)

/** A shortcut: the person's own folder, where their projects are, another disk. */
data class Place(val path: String, val name: String)

data class FolderListing(
    val here: Folder,
    /** Null at the top. */
    val parent: String?,
    val folders: List<Folder>,
    /** There are more than the computer lists. */
    val more: Boolean,
    val places: List<Place>,
)

/** @param path null starts where the computer thinks best: the person's own folder. */
fun foldersQuery(path: String?): JsonObject = buildJsonObject { put("kind", "folders"); path?.let { put("path", it) } }

/** Null when the reply is not a list of folders. */
fun parseFolders(value: JsonElement): FolderListing? {
    val root = value as? JsonObject ?: return null
    fun folder(row: JsonObject): Folder? {
        val path = row.textField("path")?.takeIf { it.isNotEmpty() } ?: return null
        return Folder(path, row.textField("name")?.ifBlank { null } ?: path, row.flag("repository") == true)
    }
    return FolderListing(
        here = folder(root) ?: return null,
        parent = root.textField("parent")?.takeIf { it.isNotEmpty() },
        folders = (root["folders"] as? JsonArray ?: return null).map { folder(it as? JsonObject ?: return null) ?: return null },
        more = root.flag("more") == true,
        places = (root["places"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull(::folder).map { Place(it.path, it.name) },
    )
}

fun isFolderPath(path: String) = path.isNotEmpty() && utf8Length(path) <= MAX_PATH_BYTES && path.none { it.isISOControl() }

/** Why a new folder cannot have this name, in plain words; null when it can. Same rules as the computer's. */
fun folderNameProblem(name: String): String? = when {
    name.isBlank() -> "Give the project a name."
    name.codePointCount(0, name.length) > MAX_FOLDER_NAME -> "That name is too long. Use at most $MAX_FOLDER_NAME characters."
    name.any { it in NOT_IN_NAMES || it.isISOControl() } -> "A name can’t contain / \\ : * ? \" < > or |"
    name.trim() != name -> "A name can’t start or end with a space."
    name.startsWith('.') || name.endsWith('.') -> "A name can’t start or end with a dot."
    RESERVED_NAME.matches(name.substringBefore('.').trim()) -> "Windows keeps that name for itself. Choose another."
    else -> null
}
