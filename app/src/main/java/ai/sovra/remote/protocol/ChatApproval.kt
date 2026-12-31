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
 * @param includeResearch when true, also include the preceding research board message.
 */
internal fun chatUpdateQuery(
    chat: String,
    view: InspectResult?,
    held: ChatUpdate? = null,
    includeResearch: Boolean = false,
): DataQuery.Messages {
    val replies = view?.takeIf { it.chatSession == chat }?.elements.orEmpty()
        .filter { it.visible && it.role == "Article" && !it.messageId.isNullOrEmpty() && it.chatMessageIndex != null }
    val clipped = replies.filter { it.label?.endsWith('…') == true }.mapNotNull { it.chatMessageIndex }
    val plans = if (held == null) emptyList() else replies.filter { held.asksForPlans(it.messageId!!) }.mapNotNull { it.chatMessageIndex }
    // Read the preceding card too, even if the closing message pushed it off screen.
    val closing = replies.filter { it.messageId?.researchBoardId() != null }
    val reportIndex = closing.mapNotNull { it.chatMessageIndex }.maxOrNull()
    val indices = clipped + plans + listOfNotNull(reportIndex)
    val limit = if (includeResearch || closing.isNotEmpty()) 2 else 1
    if (indices.isEmpty()) return DataQuery.Messages(chat, limit = limit)
    val first = minOf(indices.min(), reportIndex?.minus(1) ?: Int.MAX_VALUE)
    // With plans, up to the last reply on screen: a newer one there may just have gained one.
    val last = if (plans.isEmpty()) indices.max() else replies.maxOf { it.chatMessageIndex!! }
    return DataQuery.Messages(chat, last + 1, (last + 1 - first).coerceAtMost(MAX_DATA_PAGE))
}

/** Only expand a matching visible assistant reply. Never insert citations from an off-screen turn. */
data class ChatUpdate(
    val approvals: List<ChatApproval> = emptyList(),
    val report: Message? = null,
    val documentAnswers: Map<String, String> = emptyMap(),
    val board: Message? = null,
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
        if (report == null && board == null && documentAnswers.isEmpty() && plans.isEmpty() && placesByMessageId.isEmpty() && mediaItemsByMessage.isEmpty()) return seen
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
                body != null && body.startsWith(message.text.removeSuffix("…")) -> body
                else -> message.text
            }
            val nextPlans = planned?.plans ?: message.plans
            val nextPlaces = placesByMessageId[message.id]?.takeIf { it.isNotEmpty() } ?: message.places
            if (nextText == message.text && nextPlans == message.plans && nextPlaces == message.places && mergedMedia === message.mediaItems) message
            else message.copy(text = nextText, plans = nextPlans, places = nextPlaces, mediaItems = mergedMedia)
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
        val fullPlaces = placesByMessageId[full.id]?.takeIf { it.isNotEmpty() } ?: full.places
        val fullMedia = mediaItemsByMessage[full.id] ?: full.mediaItems
        var index = messages.indexOfFirst { it.id == full.id && !it.fromYou }
        if (index >= 0) {
            val existing = messages[index]
            messages[index] = existing.copy(
                text = full.text,
                places = if (fullPlaces.isNotEmpty()) fullPlaces else existing.places,
                mediaItems = if (fullMedia.isNotEmpty()) fullMedia else existing.mediaItems,
            )
        } else {
            if (working != null || messages.any { it.fromYou } && messages.last().id != full.id.researchBoardId()) return current
            index = messages.size
            messages.add(full.copy(places = fullPlaces, mediaItems = fullMedia))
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
    val lastMedia = parseMediaItems(last?.get("media_items"))
    val report = if (id != null && id.researchBoardId() != null &&
        last.textField("from") == "sovra" && !body.isNullOrBlank()) {
        Message(id, false, body, places = chatPlaces(last["places"]), mediaItems = lastMedia)
    } else null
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
    val replies = messages.mapNotNull { row ->
        (row as? JsonObject)?.let { message -> message.textField("id")?.takeIf { it.isNotBlank() }?.let { it to message } }
    }
    val plans = buildMap { for ((key, message) in replies) parseMessagePlans(message)?.let { put(key, it) } }
    val places = buildMap {
        for (value in messages) {
            val row = value as? JsonObject ?: continue
            if (row.textField("from") != "sovra") continue
            val key = row.textField("id")?.takeIf { it.isNotBlank() } ?: continue
            val parsed = chatPlaces(row["places"])
            if (parsed.isNotEmpty()) put(key, parsed)
        }
    }
    val mediaItemsByMessage = buildMap {
        for (value in messages) {
            val row = value as? JsonObject ?: continue
            val key = row.textField("id")?.takeIf { it.isNotBlank() } ?: continue
            val items = parseMediaItems(row["media_items"])
            if (items.isNotEmpty()) put(key, items)
        }
    }
    return ChatUpdate(approvals, report, answers, board, plans, replies.map { it.first }.toSet(), places, mediaItemsByMessage)
}
