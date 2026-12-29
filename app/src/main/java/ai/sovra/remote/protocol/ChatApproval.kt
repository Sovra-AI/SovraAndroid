package ai.sovra.remote.protocol

import java.util.LinkedHashMap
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

/** How many of a chat's newest messages are searched for a waiting plan while the window is closed. */
internal const val PLAN_PAGE = 20

/**
 * The desktop marks a cut reading label with … and includes its position in this chat.
 *
 * @param held what is known of this chat's plans, on a computer that sends them. A message
 * that was not looked at yet, or whose plan may still change, is read as well.
 */
internal fun chatUpdateQuery(chat: String, view: InspectResult?, held: ChatUpdate? = null): DataQuery.Messages {
    val replies = view?.takeIf { it.chatSession == chat }?.elements.orEmpty()
        .filter { it.visible && it.role == "Article" && !it.messageId.isNullOrEmpty() && it.chatMessageIndex != null }
    val clipped = replies.filter { it.label?.endsWith('…') == true }.mapNotNull { it.chatMessageIndex }
    val plans = if (held == null) emptyList() else replies.filter { held.asksForPlans(it.messageId!!) }.mapNotNull { it.chatMessageIndex }
    val first = (clipped + plans).minOrNull() ?: return DataQuery.Messages(chat, limit = 1)
    // With plans, up to the last reply on screen: a newer one there may just have gained one.
    val last = if (plans.isEmpty()) clipped.max() else replies.maxOf { it.chatMessageIndex!! }
    return DataQuery.Messages(chat, last + 1, (last + 1 - first).coerceAtMost(MAX_DATA_PAGE))
}

/** Only expand a matching visible assistant reply. Never insert citations from an off-screen turn. */
data class ChatUpdate(
    val approvals: List<ChatApproval> = emptyList(),
    val report: Message? = null,
    val documentAnswers: Map<String, String> = emptyMap(),
    /** The workflow plans on this chat's messages, by message. */
    val plans: Map<String, MessagePlans> = emptyMap(),
    /** Messages that were read, with a plan or without one. */
    val looked: Set<String> = emptySet(),
    val placesByMessageId: Map<String, List<ChatPlace>> = emptyMap(),
    val mediaItemsByMessage: Map<String, List<ChatMediaItem>> = emptyMap(),
) {
    internal fun asksForPlans(message: String) =
        message !in looked || plans[message]?.plans?.items?.any(WorkflowPlan::open) == true

    /** This read, with what an earlier one of the same chat found on messages it did not cover. */
    internal fun keeping(held: ChatUpdate?): ChatUpdate =
        if (held == null) this else copy(plans = (held.plans - looked) + plans, looked = held.looked + looked)

    fun complete(seen: Transcript): Transcript {
        if (report == null && documentAnswers.isEmpty() && plans.isEmpty() && placesByMessageId.isEmpty() && mediaItemsByMessage.isEmpty()) return seen
        val messages = seen.messages.map { message ->
            val extraMedia = mediaItemsByMessage[message.id].orEmpty()
            val mergedMedia = if (extraMedia.isEmpty()) message.mediaItems
            else {
                val byId = LinkedHashMap<String, ChatMediaItem>()
                message.mediaItems.forEach { byId[it.id] = it }
                extraMedia.forEach { byId[it.id] = it }
                byId.values.toList()
            }
            if (message.fromYou) {
                return@map if (mergedMedia !== message.mediaItems) message.copy(mediaItems = mergedMedia) else message
            }
            val body = documentAnswers[message.id]
            val planned = plans[message.id]
            val nextText = when {
                // The message's own text repeats the plan in words, for a phone that draws no card.
                planned != null -> planned.reply
                message.id == report?.id -> report.text
                body != null && body.startsWith(message.text.removeSuffix("…")) -> body
                else -> message.text
            }
            val nextPlans = planned?.plans ?: message.plans
            val nextPlaces = placesByMessageId[message.id]?.takeIf { it.isNotEmpty() } ?: message.places
            if (nextText == message.text && nextPlans == message.plans && nextPlaces == message.places && mergedMedia === message.mediaItems) message
            else message.copy(text = nextText, plans = nextPlans, places = nextPlaces, mediaItems = mergedMedia)
        }
        if (report != null && seen.working == null && messages.none { it.fromYou || it.id == report.id }) {
            val reportPlaces = placesByMessageId[report.id]?.takeIf { it.isNotEmpty() } ?: report.places
            val reportMedia = mediaItemsByMessage[report.id] ?: report.mediaItems
            return seen.copy(messages = messages + report.copy(places = reportPlaces, mediaItems = reportMedia))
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
        last.textField("from") == "sovra" && !body.isNullOrBlank()) {
        Message(id, false, body, places = chatPlaces(last["places"]), mediaItems = lastMedia)
    } else null
    val answers = buildMap {
        for (value in rows.orEmpty()) {
            val row = value as? JsonObject ?: continue
            if (row.textField("from") != "sovra") continue
            val key = row.textField("id")?.takeIf { it.isNotBlank() } ?: continue
            val text = row.textField("text") ?: continue
            if (documentAnswer(text) != null) put(key, text)
        }
    }
    val replies = rows.orEmpty().mapNotNull { row ->
        (row as? JsonObject)?.let { message -> message.textField("id")?.takeIf { it.isNotBlank() }?.let { it to message } }
    }
    val plans = buildMap { for ((key, message) in replies) parseMessagePlans(message)?.let { put(key, it) } }
    val places = buildMap {
        for (value in rows.orEmpty()) {
            val row = value as? JsonObject ?: continue
            if (row.textField("from") != "sovra") continue
            val key = row.textField("id")?.takeIf { it.isNotBlank() } ?: continue
            val parsed = chatPlaces(row["places"])
            if (parsed.isNotEmpty()) put(key, parsed)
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
    return ChatUpdate(approvals, report, answers, plans, replies.map { it.first }.toSet(), places, mediaItemsByMessage)
}
