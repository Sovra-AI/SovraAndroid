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
internal fun chatUpdateQuery(chat: String, view: InspectResult?, includeResearch: Boolean = false): DataQuery.Messages {
    val articles = view?.takeIf { it.chatSession == chat }?.elements.orEmpty().filter {
        it.visible && it.role == "Article" && !it.messageId.isNullOrEmpty()
    }
    val clipped = articles.filter { it.label?.endsWith('…') == true }.mapNotNull { it.chatMessageIndex }
    // Read the preceding card too, even if the closing message pushed it off screen.
    val closing = articles.filter { it.messageId?.researchBoardId() != null }
    val reportIndex = closing.mapNotNull { it.chatMessageIndex }.maxOrNull()
    val indices = clipped + listOfNotNull(reportIndex)
    val limit = if (includeResearch || closing.isNotEmpty()) 2 else 1
    val before = indices.maxOrNull()?.plus(1) ?: return DataQuery.Messages(chat, limit = limit)
    val first = minOf(indices.min(), reportIndex?.minus(1) ?: before)
    return DataQuery.Messages(chat, before, (before - first).coerceAtMost(MAX_DATA_PAGE))
}

/** Only expand a matching visible assistant reply. Never insert citations from an off-screen turn. */
data class ChatUpdate(
    val approvals: List<ChatApproval> = emptyList(),
    val report: Message? = null,
    val documentAnswers: Map<String, String> = emptyMap(),
    val board: Message? = null,
) {
    fun complete(seen: Transcript): Transcript {
        if (report == null && board == null && documentAnswers.isEmpty()) return seen
        val messages = seen.messages.map { message ->
            val body = documentAnswers[message.id]
            when {
                message.fromYou -> message
                body != null && body.startsWith(message.text.removeSuffix("…")) -> message.copy(text = body)
                else -> message
            }
        }.toMutableList()
        var working = seen.working
        // A Stop can be saved after inspection but before the next messages read.
        // Only the same run may replace a visible card or clear its status.
        val prior = board?.let { saved -> messages.indexOfFirst { !it.fromYou && it.id == saved.id } } ?: -1
        if (board != null && prior >= 0 && board.activityCards.any { it.finished }) {
            val active = messages[prior]
            if (active.activityCards.any { it.status == working }) working = null
            messages[prior] = active.copy(activityCards = board.activityCards)
        }
        val current = seen.copy(messages = messages, working = working)
        val full = report ?: return current
        var index = messages.indexOfFirst { it.id == full.id && !it.fromYou }
        if (index >= 0) {
            messages[index] = messages[index].copy(text = full.text)
        } else {
            if (working != null || messages.any { it.fromYou } && messages.last().id != full.id.researchBoardId()) return current
            index = messages.size
            messages.add(full)
        }
        // A long report pushes its research card outside the visible desktop window.
        if (board != null && prior < 0) messages.add(index, board)
        return current.copy(messages = messages)
    }
}

fun parseChatUpdate(chat: String, value: JsonElement): ChatUpdate? {
    val page = value as? JsonObject ?: return null
    if (page.textField("chat") != chat) return null
    val approvals = parseApprovals(page) ?: return null
    val messages = (page["messages"] as? JsonArray).orEmpty()
    val last = messages.lastOrNull() as? JsonObject
    val id = last?.textField("id")
    val body = last?.textField("text")
    val report = if (id != null && id.researchBoardId() != null &&
        last.textField("from") == "sovra" && !body.isNullOrBlank()) Message(id, false, body) else null
    val answers = buildMap {
        for (value in messages) {
            val row = value as? JsonObject ?: continue
            if (row.textField("from") != "sovra") continue
            val key = row.textField("id")?.takeIf { it.isNotBlank() } ?: continue
            val text = row.textField("text") ?: continue
            if (documentAnswer(text) != null) put(key, text)
        }
    }
    val board = messages.asReversed().firstNotNullOfOrNull { raw ->
        val row = raw as? JsonObject ?: return@firstNotNullOfOrNull null
        val key = row.textField("id") ?: return@firstNotNullOfOrNull null
        if (row.textField("from") != "sovra" || !key.startsWith("research-") || !key.endsWith("-research") ||
            (report != null && key != report.id.researchBoardId())) return@firstNotNullOfOrNull null
        val cards = chatActivityCards(row["activity_cards"]).filter { it.phase != null && it.finished }
        if (cards.isEmpty()) null else Message(key, false, "", activityCards = cards)
    }
    return ChatUpdate(approvals, report, answers, board)
}
