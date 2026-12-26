/*
 * The computer's notification list (the `notifications` read), mirrored from the
 * desktop's `crates/sovra-core/src/notifications.rs` and `remote_control/data.rs`.
 */
package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class NoticePriority { Low, Normal, High }

data class DesktopNotice(
    /** Stable: the same key again is the same item, updated. */
    val key: String,
    val kind: String,
    val priority: NoticePriority,
    val title: String,
    val body: String,
    val atMs: Long,
    val read: Boolean,
    val count: Long,
    /** The coding agent this is about, if it is about one. */
    val agent: String?,
    /** The open question of a workflow this is about, if it is about one. Pressing it reads the question. */
    val question: String? = null,
)

data class DesktopInbox(
    val items: List<DesktopNotice>,
    val unread: Long,
    val total: Long,
)

fun notificationsQuery(limit: Int = BOARD_PAGE): JsonObject = buildJsonObject { put("kind", "notifications"); put("limit", limit) }

/** Null when the reply is not a notification list. */
fun parseNotifications(value: JsonElement): DesktopInbox? {
    val root = value as? JsonObject ?: return null
    val rows = root["notifications"] as? JsonArray ?: return null
    return DesktopInbox(
        items = rows.map { element ->
            val row = element as? JsonObject ?: return null
            val detail = (row["action"] as? JsonObject)?.get("detail") as? JsonObject
            DesktopNotice(
                key = row.textField("key")?.takeIf { it.isNotEmpty() } ?: return null,
                kind = row.textField("kind") ?: return null,
                priority = when (row.textField("priority")) {
                    "low" -> NoticePriority.Low
                    "high" -> NoticePriority.High
                    else -> NoticePriority.Normal
                },
                title = row.textField("title") ?: return null,
                body = row.textField("body").orEmpty(),
                atMs = row.numberField("at_ms") ?: return null,
                read = row.flag("read") ?: return null,
                count = row.numberField("count") ?: 1,
                agent = detail?.takeIf { it.textField("type") == "open_agent" }?.textField("session_id")?.takeIf { it.isNotEmpty() },
                question = row.textField("question")?.takeIf { row.textField("kind") == "workflow" && isOpaqueName(it) },
            )
        },
        unread = root.numberField("unread") ?: return null,
        total = root.numberField("total") ?: return null,
    )
}
