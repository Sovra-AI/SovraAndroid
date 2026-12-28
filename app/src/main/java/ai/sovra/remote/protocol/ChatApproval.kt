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

/** The desktop marks a cut reading label with … and includes its position in this chat. */
internal fun chatUpdateQuery(chat: String, view: InspectResult?): DataQuery.Messages {
    val clipped = view?.takeIf { it.chatSession == chat }?.elements.orEmpty().mapNotNull {
        if (it.visible && it.role == "Article" && !it.messageId.isNullOrEmpty() && it.label?.endsWith('…') == true) {
            it.chatMessageIndex
        } else null
    }
    val before = clipped.maxOrNull()?.plus(1) ?: return DataQuery.Messages(chat, limit = 1)
    return DataQuery.Messages(chat, before, (before - clipped.min()).coerceAtMost(MAX_DATA_PAGE))
}

/** Only expand a matching visible assistant reply. Never insert citations from an off-screen turn. */
data class ChatUpdate(
    val approvals: List<ChatApproval> = emptyList(),
    val report: Message? = null,
    val documentAnswers: Map<String, String> = emptyMap(),
    val mediaItemsByMessage: Map<String, List<ChatMediaItem>> = emptyMap(),
) {
    fun complete(seen: Transcript): Transcript {
        if (report == null && documentAnswers.isEmpty() && mediaItemsByMessage.isEmpty()) return seen
        val messages = seen.messages.map { message ->
            val extraMedia = mediaItemsByMessage[message.id].orEmpty()
            val mergedMedia = if (extraMedia.isEmpty()) message.mediaItems
            else {
                val byId = LinkedHashMap<String, ChatMediaItem>()
                message.mediaItems.forEach { byId[it.id] = it }
                extraMedia.forEach { byId[it.id] = it }
                byId.values.toList()
            }
            val body = documentAnswers[message.id]
            when {
                message.fromYou -> if (mergedMedia !== message.mediaItems) message.copy(mediaItems = mergedMedia) else message
                message.id == report?.id -> message.copy(text = report.text, mediaItems = mergedMedia)
                body != null && body.startsWith(message.text.removeSuffix("…")) -> message.copy(text = body, mediaItems = mergedMedia)
                mergedMedia !== message.mediaItems -> message.copy(mediaItems = mergedMedia)
                else -> message
            }
        }
        if (report != null && seen.working == null && messages.none { it.fromYou || it.id == report.id }) {
            return seen.copy(messages = messages + report)
        }
        return seen.copy(messages = messages)
    }
}

fun parseChatUpdate(chat: String, value: JsonElement): ChatUpdate? {
    val page = value as? JsonObject ?: return null
    if (page.textField("chat") != chat) return null
    val approvals = parseApprovals(page) ?: return null
    val rows = page["messages"] as? JsonArray
    val last = rows?.lastOrNull() as? JsonObject
    val id = last?.textField("id")
    val body = last?.textField("text")
    val lastMedia = parseMediaItems(last?.get("media_items"))
    val report = if (id != null && id.startsWith("research-") && id.endsWith("-closing") &&
        last.textField("from") == "sovra" && !body.isNullOrBlank()) Message(id, false, body, mediaItems = lastMedia) else null
    val answers = buildMap {
        for (value in rows.orEmpty()) {
            val row = value as? JsonObject ?: continue
            if (row.textField("from") != "sovra") continue
            val key = row.textField("id")?.takeIf { it.isNotBlank() } ?: continue
            val text = row.textField("text") ?: continue
            if (documentAnswer(text) != null) put(key, text)
        }
    }
    val mediaItemsByMessage = buildMap {
        for (value in rows.orEmpty()) {
            val row = value as? JsonObject ?: continue
            val key = row.textField("id")?.takeIf { it.isNotBlank() } ?: continue
            val items = parseMediaItems(row["media_items"])
            if (items.isNotEmpty()) put(key, items)
        }
    }
    return ChatUpdate(approvals, report, answers, mediaItemsByMessage)
}
