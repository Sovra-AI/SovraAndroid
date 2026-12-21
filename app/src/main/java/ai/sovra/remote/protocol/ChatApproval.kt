package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

const val CHOICE_ALLOW_ONCE = "allow_once"
const val CHOICE_ALWAYS_ALLOW = "always_allow"
const val CHOICE_DENY = "deny"

/** One button on a waiting review card. `id` is what the phone sends back. */
data class ApprovalChoice(val id: String, val label: String)

/** A command or draft awaiting review. The words match the desktop card. */
data class ChatApproval(
    val id: String,
    val command: String,
    val reason: String,
    val choices: List<ApprovalChoice>,
)

/**
 * Cards to show. Always allow is present only when the desktop card offered it.
 * An empty list is a chat with nothing waiting.
 */
fun approvalCards(approvals: List<ChatApproval>): List<ChatApproval> =
    approvals.filter { card -> card.id.isNotEmpty() && card.choices.isNotEmpty() }

/** The data query a button sends for that card's choice. */
fun approvalQuery(chat: String, id: String, choice: String): JsonObject = buildJsonObject {
    put("kind", "approval")
    put("chat", chat)
    put("id", id)
    put("choice", choice)
}

/** Which button style matches the desktop card. Allow once is the primary action. */
fun approvalVariant(choiceId: String): String = when (choiceId) {
    CHOICE_ALLOW_ONCE -> "primary"
    CHOICE_ALWAYS_ALLOW -> "secondary"
    else -> "ghost"
}

/**
 * Waiting cards on a messages page. A missing key is an older computer: no cards.
 * A card that is not a card fails the page (`null`).
 */
fun parseApprovals(value: JsonElement): List<ChatApproval>? {
    val page = value as? JsonObject ?: return null
    val raw = page["approvals"] ?: return emptyList()
    if (raw is JsonNull) return emptyList()
    val rows = raw as? JsonArray ?: return null
    return rows.map { item ->
        val row = item as? JsonObject ?: return null
        val id = row.textField("id")?.takeIf { it.isNotEmpty() } ?: return null
        val command = row.textField("command") ?: return null
        val reason = row.textField("reason") ?: return null
        val choiceRows = row["choices"] as? JsonArray ?: return null
        val choices = choiceRows.mapNotNull { choiceItem ->
            val choice = choiceItem as? JsonObject ?: return null
            val choiceId = choice.textField("id") ?: return null
            val label = choice.textField("label")?.takeIf { it.isNotEmpty() } ?: return null
            if (choiceId != CHOICE_ALLOW_ONCE && choiceId != CHOICE_ALWAYS_ALLOW && choiceId != CHOICE_DENY) {
                return@mapNotNull null
            }
            ApprovalChoice(choiceId, label)
        }
        if (choices.isEmpty()) return null
        ChatApproval(id, command, reason, choices)
    }
}

/** The accessibility snapshot can show only part of a long answer. */
data class ChatUpdate(val approvals: List<ChatApproval> = emptyList(), val report: Message? = null) {
    fun complete(seen: Transcript): Transcript {
        val full = report ?: return seen
        val messages = seen.messages.map { if (it.id == full.id) it.copy(text = full.text) else it }
        if (messages.any { it.id == full.id }) return seen.copy(messages = messages)
        return if (seen.working == null && messages.none { it.fromYou }) {
            seen.copy(messages = messages + full)
        } else seen
    }
}

fun parseChatUpdate(chat: String, value: JsonElement): ChatUpdate? {
    val page = value as? JsonObject ?: return null
    if (page.textField("chat") != chat) return null
    val approvals = parseApprovals(page) ?: return null
    val last = (page["messages"] as? JsonArray)?.lastOrNull() as? JsonObject
    val id = last?.textField("id")
    val body = last?.textField("text")
    val report = if (id != null && id.startsWith("research-") && id.endsWith("-closing") &&
        last.textField("from") == "sovra" && !body.isNullOrBlank()) Message(id, false, body) else null
    return ChatUpdate(approvals, report)
}
