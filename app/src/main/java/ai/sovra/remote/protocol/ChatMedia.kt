/*
 * Inline chat media models and pure JSON wire codecs.
 * Mirrors `SovraHarness/crates/sovra-core/src/chat_media.rs` and
 * `crates/sovra-core/src/remote_control/data.rs` (`DataQuery::Media` and `media_items`).
 *
 * Pure Kotlin: zero Android or IO imports.
 */
package ai.sovra.remote.protocol

import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

const val MAX_MEDIA_FULL_BYTES = 256L * 1024L * 1024L
const val MAX_MEDIA_THUMBNAIL_BYTES = 512L * 1024L
const val MAX_MEDIA_CHUNK_BASE64_CHARS = 1024 * 1024

private val SAFE_EXT = Regex("^[a-z0-9]{1,8}$")

enum class ChatMediaKind(val wire: String) {
    Audio("audio"),
    Video("video"),
    Image("image"),
    Pdf("pdf"),
    Document("document"),
    Code("code"),
    Table("table"),
    Webpage("webpage"),
    Diagram("diagram"),
    Screen("screen"),
    File("file");

    companion object {
        fun fromWire(value: String?): ChatMediaKind? {
            val clean = value?.trim()?.lowercase(Locale.ROOT) ?: return null
            return entries.firstOrNull { it.wire == clean }
        }

        fun fromMimeAndName(mime: String, name: String): ChatMediaKind {
            val m = mime.trim().lowercase(Locale.ROOT).substringBefore(';').trim()
            val ext = name.substringAfterLast('.', "").trim().lowercase(Locale.ROOT)

            return when {
                m.startsWith("audio/") -> Audio
                m.startsWith("video/") -> Video
                m == "image/svg+xml" || ext == "svg" -> Diagram
                m.startsWith("image/") -> Image
                m == "application/pdf" || ext == "pdf" -> Pdf
                m == "text/html" || m == "application/xhtml+xml" || ext in setOf("html", "htm", "xhtml") -> Webpage
                m == "text/csv" || m == "text/tab-separated-values" || ext in setOf("csv", "tsv") -> Table
                ext in setOf("mmd", "mermaid", "drawio") -> Diagram
                ext in setOf("wav", "mp3", "m4a", "aac", "ogg", "opus", "flac", "weba") -> Audio
                ext in setOf("mp4", "mov", "webm", "mkv", "avi", "m4v") -> Video
                ext in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif", "avif") -> Image
                m == "text/markdown" || m == "text/plain" || ext in setOf("md", "markdown", "txt", "rtf") -> Document
                ext in setOf("rs", "kt", "kts", "java", "swift", "js", "mjs", "cjs", "ts", "tsx", "jsx", "py", "go", "c", "cc", "cpp", "h", "hpp", "cs", "rb", "php", "sh", "bash", "zsh", "sql", "css", "scss", "json", "yaml", "yml", "toml", "xml", "ini", "cfg", "gradle") -> Code
                m == "application/json" || m == "application/xml" || m == "text/xml" || m == "text/javascript" || m == "application/javascript" || m == "text/css" || m == "text/x-python" || m == "text/x-rust" || m == "text/x-kotlin" || m == "text/x-java-source" -> Code
                else -> File
            }
        }
    }
}

fun inferMimeFromName(name: String, fallback: String = "application/octet-stream"): String {
    val ext = name.substringAfterLast('.', "").trim().lowercase(Locale.ROOT)
    return when (ext) {
        "wav" -> "audio/wav"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "ogg", "oga" -> "audio/ogg"
        "opus" -> "audio/opus"
        "flac" -> "audio/flac"
        "mp4", "m4v" -> "video/mp4"
        "mov" -> "video/quicktime"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "avi" -> "video/x-msvideo"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "svg" -> "image/svg+xml"
        "heic" -> "image/heic"
        "heif" -> "image/heif"
        "pdf" -> "application/pdf"
        "md", "markdown" -> "text/markdown"
        "txt", "log" -> "text/plain"
        "csv" -> "text/csv"
        "tsv" -> "text/tab-separated-values"
        "html", "htm" -> "text/html"
        "css" -> "text/css"
        "js", "mjs" -> "text/javascript"
        "ts", "tsx" -> "text/typescript"
        "json" -> "application/json"
        "xml" -> "application/xml"
        "yaml", "yml" -> "application/yaml"
        "toml" -> "application/toml"
        "sql" -> "application/sql"
        "py" -> "text/x-python"
        "rs" -> "text/x-rust"
        "kt", "kts" -> "text/x-kotlin"
        "java" -> "text/x-java-source"
        "swift" -> "text/x-swift"
        "go" -> "text/x-go"
        "sh", "bash" -> "text/x-shellscript"
        "zip" -> "application/zip"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xls" -> "application/vnd.ms-excel"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "ppt" -> "application/vnd.ms-powerpoint"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "mmd", "mermaid" -> "text/vnd.mermaid"
        else -> fallback
    }
}

sealed class ChatMediaSource {
    abstract val sourceKind: String
    abstract val scopeId: String?
    abstract val itemId: String
    abstract val versionMs: Long?

    data class Recording(
        val projectId: String,
        val name: String,
        val recordedAtMs: Long? = null,
    ) : ChatMediaSource() {
        override val sourceKind: String get() = "recording"
        override val scopeId: String get() = projectId
        override val itemId: String get() = name
        override val versionMs: Long? get() = recordedAtMs
    }

    data class Artifact(
        val artifactId: String,
        val artifactKind: String? = null,
        val updatedAtMs: Long? = null,
    ) : ChatMediaSource() {
        override val sourceKind: String get() = "artifact"
        override val scopeId: String? get() = null
        override val itemId: String get() = artifactId
        override val versionMs: Long? get() = updatedAtMs
    }

    data class ProjectSource(
        val projectId: String,
        val sourceId: String,
        val updatedAtMs: Long? = null,
    ) : ChatMediaSource() {
        override val sourceKind: String get() = "project_source"
        override val scopeId: String get() = projectId
        override val itemId: String get() = sourceId
        override val versionMs: Long? get() = updatedAtMs
    }

    data class Attachment(
        val chatId: String,
        val attachmentId: String,
    ) : ChatMediaSource() {
        override val sourceKind: String get() = "attachment"
        override val scopeId: String get() = chatId
        override val itemId: String get() = attachmentId
        override val versionMs: Long? get() = null
    }
}

data class ChatMediaItem(
    val id: String,
    val title: String,
    val fileName: String,
    val mime: String,
    val mediaKind: ChatMediaKind,
    val source: ChatMediaSource,
    val sizeBytes: Long? = null,
    val durationMs: Long? = null,
    val language: String? = null,
    val previewText: String? = null,
) {
    val effectiveMime: String
        get() = mime.trim().takeIf { it.isNotEmpty() && it != "application/octet-stream" }
            ?: inferMimeFromName(fileName)

    val safeExtension: String
        get() {
            val fromName = fileName.substringAfterLast('.', "").trim().lowercase(Locale.ROOT)
            if (SAFE_EXT.matches(fromName)) return fromName
            return when (effectiveMime.substringBefore(';').trim().lowercase(Locale.ROOT)) {
                "audio/wav", "audio/x-wav" -> "wav"
                "audio/mpeg" -> "mp3"
                "audio/mp4" -> "m4a"
                "audio/aac" -> "aac"
                "audio/ogg" -> "ogg"
                "audio/opus" -> "opus"
                "audio/flac" -> "flac"
                "video/mp4" -> "mp4"
                "video/webm" -> "webm"
                "video/quicktime" -> "mov"
                "video/x-matroska" -> "mkv"
                "image/png" -> "png"
                "image/jpeg" -> "jpg"
                "image/webp" -> "webp"
                "image/gif" -> "gif"
                "image/svg+xml" -> "svg"
                "application/pdf" -> "pdf"
                "text/markdown" -> "md"
                "text/csv" -> "csv"
                "text/tab-separated-values" -> "tsv"
                "text/html" -> "html"
                "application/json" -> "json"
                "text/plain" -> "txt"
                else -> when (mediaKind) {
                    ChatMediaKind.Audio -> "wav"
                    ChatMediaKind.Video -> "mp4"
                    ChatMediaKind.Image -> "png"
                    ChatMediaKind.Pdf -> "pdf"
                    ChatMediaKind.Document -> "md"
                    ChatMediaKind.Table -> "csv"
                    ChatMediaKind.Webpage -> "html"
                    ChatMediaKind.Diagram -> "svg"
                    else -> "bin"
                }
            }
        }
}

/** Header metadata returned with a `DataQuery.Media` download stream. */
data class MediaMeta(
    val sourceKind: String,
    val id: String,
    val fileName: String,
    val mime: String,
    val mediaKind: ChatMediaKind,
    val totalBytes: Long,
    val durationMs: Long?,
)

/** One decoded chunk from a `DataQuery.Media` response. */
data class MediaChunk(
    val sourceKind: String,
    val id: String,
    val fileName: String,
    val mime: String,
    val mediaKind: ChatMediaKind,
    val totalBytes: Long,
    val durationMs: Long?,
    val offset: Long,
    val dataBase64: String,
    val next: Long?,
)

/** Recording metadata carried by `DataQuery.Library` rows. */
data class RecordingMeta(
    val name: String,
    val recordedAtMs: Long? = null,
    val mime: String,
    val mediaKind: ChatMediaKind,
    val sizeBytes: Long? = null,
) {
    fun toMediaItem(projectId: String, title: String? = null, id: String? = null): ChatMediaItem = ChatMediaItem(
        id = id?.takeIf { it.isNotBlank() } ?: "$projectId:$name",
        title = title?.takeIf { it.isNotBlank() } ?: name,
        fileName = name,
        mime = mime.ifBlank { inferMimeFromName(name) },
        mediaKind = mediaKind,
        source = ChatMediaSource.Recording(projectId = projectId, name = name, recordedAtMs = recordedAtMs),
        sizeBytes = sizeBytes,
    )
}

data class MediaLibraryRow(
    val kind: String,
    val id: String,
    val title: String,
    val detail: String,
    val projects: List<String> = emptyList(),
    val origin: String? = null,
    val updatedAtMs: Long? = null,
    val recording: RecordingMeta? = null,
)

private fun parseMediaSource(obj: JsonObject): ChatMediaSource? = when (obj.textField("type")) {
    "recording" -> {
        val projectId = obj.textField("project_id")?.takeIf { it.isNotEmpty() } ?: return null
        val name = obj.textField("name")?.takeIf { it.isNotEmpty() } ?: return null
        ChatMediaSource.Recording(
            projectId = projectId,
            name = name,
            recordedAtMs = obj.numberField("recorded_at_ms"),
        )
    }
    "artifact" -> {
        val artifactId = obj.textField("artifact_id")?.takeIf { it.isNotEmpty() } ?: return null
        ChatMediaSource.Artifact(
            artifactId = artifactId,
            artifactKind = obj.textField("artifact_kind"),
            updatedAtMs = obj.numberField("updated_at_ms"),
        )
    }
    "project_source" -> {
        val projectId = obj.textField("project_id")?.takeIf { it.isNotEmpty() } ?: return null
        val sourceId = obj.textField("source_id")?.takeIf { it.isNotEmpty() } ?: return null
        ChatMediaSource.ProjectSource(
            projectId = projectId,
            sourceId = sourceId,
            updatedAtMs = obj.numberField("updated_at_ms"),
        )
    }
    "attachment" -> {
        val chatId = obj.textField("chat_id")?.takeIf { it.isNotEmpty() } ?: return null
        val attachmentId = obj.textField("attachment_id")?.takeIf { it.isNotEmpty() } ?: return null
        ChatMediaSource.Attachment(
            chatId = chatId,
            attachmentId = attachmentId,
        )
    }
    else -> null
}

/** Parse a `media_items` array; skips malformed entries instead of failing the whole view. */
fun parseMediaItems(value: JsonElement?): List<ChatMediaItem> =
    (value as? JsonArray).orEmpty().mapNotNull { entry ->
        val obj = entry as? JsonObject ?: return@mapNotNull null
        val id = obj.textField("id")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val sourceObj = obj["source"] as? JsonObject ?: return@mapNotNull null
        val source = parseMediaSource(sourceObj) ?: return@mapNotNull null
        val fileName = obj.textField("file_name")?.takeIf { it.isNotEmpty() } ?: id
        val rawMime = obj.textField("mime").orEmpty()
        val mime = if (rawMime.isBlank() || rawMime == "application/octet-stream") {
            inferMimeFromName(fileName, rawMime.ifBlank { "application/octet-stream" })
        } else rawMime
        val mediaKind = ChatMediaKind.fromWire(obj.textField("media_kind"))
            ?: ChatMediaKind.fromMimeAndName(mime, fileName)
        val title = obj.textField("title")?.takeIf { it.isNotBlank() } ?: fileName
        ChatMediaItem(
            id = id,
            title = title,
            fileName = fileName,
            mime = mime,
            mediaKind = mediaKind,
            source = source,
            sizeBytes = obj.numberField("size_bytes")?.takeIf { it >= 0L },
            durationMs = obj.numberField("duration_ms")?.takeIf { it >= 0L },
            language = obj.textField("language")?.takeIf { it.isNotBlank() },
            previewText = obj.textField("preview_text")?.takeIf { it.isNotEmpty() },
        )
    }

/** Exact JSON query object for `DataQuery::Media` (key order matches `media-request.json`). */
fun mediaChunkRequest(
    source: ChatMediaSource,
    offset: Int,
    thumbnail: Boolean = false,
): JsonObject = mediaChunkRequest(
    sourceKind = source.sourceKind,
    scopeId = source.scopeId,
    id = source.itemId,
    versionMs = source.versionMs,
    offset = offset,
    thumbnail = thumbnail,
)

fun mediaChunkRequest(
    sourceKind: String,
    scopeId: String? = null,
    id: String,
    versionMs: Long? = null,
    offset: Int,
    thumbnail: Boolean = false,
): JsonObject = buildJsonObject {
    put("kind", "media")
    put("source_kind", sourceKind)
    if (scopeId != null) put("scope_id", scopeId)
    put("id", id)
    if (versionMs != null) put("version_ms", versionMs)
    put("offset", offset)
    if (thumbnail) put("thumbnail", true)
}

/** Parse one chunk reply from `DataQuery::Media`. */
fun parseMediaChunk(value: JsonElement): MediaChunk? {
    val row = value as? JsonObject ?: return null
    val sourceKind = row.textField("source_kind")?.takeIf { it.isNotEmpty() } ?: return null
    val id = row.textField("id")?.takeIf { it.isNotEmpty() } ?: return null
    val fileName = row.textField("file_name")?.takeIf { it.isNotEmpty() } ?: return null
    val rawMime = row.textField("mime").orEmpty()
    val mime = if (rawMime.isBlank() || rawMime == "application/octet-stream") {
        inferMimeFromName(fileName, rawMime.ifBlank { "application/octet-stream" })
    } else rawMime
    val mediaKind = ChatMediaKind.fromWire(row.textField("media_kind"))
        ?: ChatMediaKind.fromMimeAndName(mime, fileName)
    val totalBytes = row.numberField("total_bytes")?.takeIf { it >= 0L } ?: return null
    val durationMs = row.numberField("duration_ms")?.takeIf { it >= 0L }
    val offset = row.numberField("offset")?.takeIf { it >= 0L } ?: return null
    val data = row.textField("data") ?: return null
    val nextElement = row["next"]
    val next = when {
        nextElement == null || nextElement is JsonNull -> null
        nextElement is JsonPrimitive && !nextElement.isString -> nextElement.longOrNull?.takeIf { it >= 0L } ?: return null
        else -> return null
    }
    return MediaChunk(
        sourceKind = sourceKind,
        id = id,
        fileName = fileName,
        mime = mime,
        mediaKind = mediaKind,
        totalBytes = totalBytes,
        durationMs = durationMs,
        offset = offset,
        dataBase64 = data,
        next = next,
    )
}

/** Parse `DataQuery::Library` rows, including recording metadata added in inline-chat-media. */
fun parseLibraryItems(value: JsonElement): List<MediaLibraryRow>? {
    val root = value as? JsonObject ?: return null
    val rawItems = root["items"] as? JsonArray ?: return null
    return rawItems.mapNotNull { entry ->
        val obj = entry as? JsonObject ?: return@mapNotNull null
        val kind = obj.textField("kind")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val id = obj.textField("id")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val title = obj.textField("title") ?: id
        val detail = obj.textField("detail").orEmpty()
        val projects = (obj["projects"] as? JsonArray).orEmpty().mapNotNull {
            (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.takeIf(String::isNotEmpty)
        }
        val origin = obj.textField("origin")?.takeIf { it.isNotEmpty() }
        val updatedAtMs = obj.numberField("updated_at_ms")
        val recordingName = obj.textField("recording_name")?.takeIf { it.isNotEmpty() }
        val recording = recordingName?.let { name ->
            val recMime = obj.textField("mime")?.takeIf { it.isNotBlank() } ?: inferMimeFromName(name)
            val recKind = ChatMediaKind.fromWire(obj.textField("media_kind"))
                ?: ChatMediaKind.fromMimeAndName(recMime, name)
            RecordingMeta(
                name = name,
                recordedAtMs = obj.numberField("recorded_at_ms"),
                mime = recMime,
                mediaKind = recKind,
                sizeBytes = obj.numberField("size_bytes")?.takeIf { it >= 0L },
            )
        }
        MediaLibraryRow(
            kind = kind,
            id = id,
            title = title,
            detail = detail,
            projects = projects,
            origin = origin,
            updatedAtMs = updatedAtMs,
            recording = recording,
        )
    }
}

/** Format byte count cleanly for UI badges (e.g. `123 KB`, `4.2 MB`). */
fun formatMediaSize(bytes: Long): String = when {
    bytes < 0L -> ""
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
}

/** Format elapsed/duration milliseconds as `m:ss` or `h:mm:ss`. */
fun formatMediaDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    else String.format(Locale.US, "%d:%02d", minutes, seconds)
}

/**
 * Resolve a `ChatAttachment` from an older message or `SavedOutput` into a `ChatMediaItem`
 * so the UI can render rich inline media cards uniformly.
 */
fun ChatAttachment.toMediaItem(chatId: String): ChatMediaItem {
    val resolvedMime = if (mime.isBlank() || mime == "application/octet-stream") inferMimeFromName(name) else mime
    return ChatMediaItem(
        id = id,
        title = name,
        fileName = name,
        mime = resolvedMime,
        mediaKind = ChatMediaKind.fromMimeAndName(resolvedMime, name),
        source = ChatMediaSource.Attachment(chatId = chatId, attachmentId = id),
    )
}

fun SavedOutput.toMediaItem(chatId: String): ChatMediaItem {
    val resolvedMime = when (kind) {
        "webpage", "static_website", "preview_html", "preview_website" -> "text/html"
        "preview_png" -> "image/png"
        "picture" -> inferMimeFromName(fileName, "image/svg+xml")
        "document", "note", "checklist" -> inferMimeFromName(fileName, "text/markdown")
        "table" -> inferMimeFromName(fileName, "text/csv")
        else -> inferMimeFromName(fileName)
    }
    val resolvedKind = when (kind) {
        "webpage", "static_website", "preview_html", "preview_website" -> ChatMediaKind.Webpage
        "preview_png" -> ChatMediaKind.Image
        "picture" -> if (resolvedMime == "image/svg+xml") ChatMediaKind.Diagram else ChatMediaKind.Image
        "document", "note", "checklist" -> ChatMediaKind.Document
        "table" -> ChatMediaKind.Table
        "screen" -> ChatMediaKind.Screen
        else -> ChatMediaKind.fromMimeAndName(resolvedMime, fileName)
    }
    return ChatMediaItem(
        id = id,
        title = title,
        fileName = fileName,
        mime = resolvedMime,
        mediaKind = resolvedKind,
        source = if (kind == "file") {
            ChatMediaSource.Attachment(chatId = chatId, attachmentId = id)
        } else {
            ChatMediaSource.Artifact(artifactId = id, artifactKind = kind, updatedAtMs = version)
        },
    )
}
