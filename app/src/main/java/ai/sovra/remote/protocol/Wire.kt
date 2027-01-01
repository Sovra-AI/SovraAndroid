/*
 * Version 1 phone wire contract, mirrored from the desktop:
 * `SovraHarness/crates/sovra-core/src/remote_control/wire.rs` and
 * `crates/sovra-core/src/development.rs` (`UiRequest`).
 *
 * The fixtures in `src/test/resources/fixtures` are copied byte-for-byte from the
 * harness; `WireTest` fails if these types drift from them.
 */
package ai.sovra.remote.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

const val PROTOCOL_VERSION = 1
const val MAX_REQUEST_BYTES = 256 * 1024
const val MAX_RESPONSE_BYTES = 8 * 1024 * 1024

/** `sovra_core::remote_control::MAX_SESSION_REQUESTS`: renew with Hello after this. */
const val MAX_SESSION_REQUESTS = 4096
const val MAX_TEXT_BYTES = 4096
const val MAX_SEND_TEXT_BYTES = 32 * 1024
const val MAX_TARGET_BYTES = 2048
const val MAX_SCROLL_LINES = 100
const val MAX_PHONE_NAME_BYTES = 80

private val HEX32 = Regex("^[0-9a-f]{64}$")

/** 64 lowercase hex digits (a 32-byte key, secret or nonce). */
fun isHex32(value: String?): Boolean = value != null && HEX32.matches(value)

fun utf8Length(text: String): Int = text.toByteArray(Charsets.UTF_8).size

/** `sovra_core::group::PeerAddress`: public routing information, not a credential. */
data class PeerAddress(val device: String, val relay: String?, val addrs: List<String>) {
    fun toJson(): JsonObject = buildJsonObject {
        put("device", device)
        put("relay", relay?.let(::JsonPrimitive) ?: JsonNull)
        put("addrs", JsonArray(addrs.map(::JsonPrimitive)))
    }
}

sealed interface UiRequest {
    data object Inspect : UiRequest
    data object Screenshot : UiRequest
    data class Click(val target: String) : UiRequest
    class AttachPhoto(val chat: String, val jpeg: String) : UiRequest
    data class Type(val text: String) : UiRequest
    data class Key(val key: String) : UiRequest
    data class Scroll(val target: String, val lines: Int) : UiRequest
    data class OpenProjectChat(val project: String, val chat: String? = null) : UiRequest
    data class SendChat(
        val chat: String? = null,
        val text: String,
        val expectAttachments: Boolean = false,
    ) : UiRequest
    data class SendCode(
        val session: String? = null,
        val text: String,
    ) : UiRequest

    val isMutation: Boolean get() = this !is Inspect && this !is Screenshot

    fun toJson(): JsonObject = buildJsonObject {
        when (val request = this@UiRequest) {
            Inspect -> put("action", "inspect")
            Screenshot -> put("action", "screenshot")
            is Click -> { put("action", "click"); put("target", request.target) }
            is AttachPhoto -> { put("action", "attach_photo"); put("chat", request.chat); put("jpeg", request.jpeg) }
            is Type -> { put("action", "type"); put("text", request.text) }
            is Key -> { put("action", "key"); put("key", request.key) }
            is Scroll -> { put("action", "scroll"); put("target", request.target); put("lines", request.lines) }
            is OpenProjectChat -> {
                put("action", "open_project_chat")
                put("project", request.project)
                request.chat?.let { put("chat", it) }
            }
            is SendChat -> {
                put("action", "send_chat")
                request.chat?.let { put("chat", it) }
                put("text", request.text)
                put("expect_attachments", request.expectAttachments)
            }
            is SendCode -> {
                put("action", "send_code")
                request.session?.let { put("session", it) }
                put("text", request.text)
            }
        }
    }
}

/** A chat, code session, or card id the desktop accepts: non-empty, no controls, at most 128 UTF-8 bytes. */
internal fun isValidId(id: String): Boolean =
    id.isNotEmpty() && utf8Length(id) <= 128 && id.none { it.code < 0x20 || it.code == 0x7F }

/** Same rules as `UiRequest::validate` on the desktop, so bad input never costs a sequence. */
fun validateUiRequest(request: UiRequest): String? = when (request) {
    UiRequest.Inspect, UiRequest.Screenshot -> null
    is UiRequest.Click -> validateTarget(request.target)
    is UiRequest.Scroll -> validateTarget(request.target)
        ?: if (kotlin.math.abs(request.lines) > MAX_SCROLL_LINES) "Scroll between -100 and 100 lines." else null
    is UiRequest.AttachPhoto -> if (request.chat.isBlank() || request.jpeg.isEmpty() || request.jpeg.length > 224 * 1024) "Choose a smaller photo." else null
    is UiRequest.Type ->
        if (utf8Length(request.text) > MAX_TEXT_BYTES || request.text.contains('\u0000')) {
            "That text is too long to send in one go (4096 bytes)."
        } else null
    is UiRequest.Key -> if (request.key.isEmpty() || utf8Length(request.key) > 80) "That key is not supported." else null
    is UiRequest.OpenProjectChat ->
        if (!validProjectId(request.project) || request.chat?.let { !isValidId(it) } == true) "Choose a project chat." else null
    is UiRequest.SendChat ->
        validateSendText(request.text, "Write a message first.")
            ?: request.chat?.takeUnless(::isValidId)?.let { "Pick a chat from the list first." }
            ?: if (request.expectAttachments && request.chat == null) "The attachments changed. Check the draft before sending." else null
    is UiRequest.SendCode ->
        validateSendText(request.text, "Write what you want first.")
            ?: request.session?.takeUnless(::isValidId)?.let { "Open a project first." }
}

private fun validateSendText(text: String, emptyMessage: String): String? = when {
    text.contains('\u0000') -> "That message contains unsupported characters."
    text.isBlank() -> emptyMessage
    utf8Length(text) > MAX_SEND_TEXT_BYTES -> "That message is too long to send in one go (32768 bytes)."
    else -> null
}

private fun validateTarget(target: String): String? {
    val length = utf8Length(target)
    return if (length == 0 || length > MAX_TARGET_BYTES) "Pick a control from the latest view first." else null
}

sealed interface RemoteOperation {
    data class Pair(val secret: String, val name: String) : RemoteOperation
    data object Hello : RemoteOperation
    data object Disconnect : RemoteOperation
    data class Workspace(val generation: String, val session: String, val sequence: Int, val request: WorkspaceOperation): RemoteOperation
    data class Data(val generation: String, val session: String, val sequence: Int, val query: JsonObject): RemoteOperation
    /** One request to one coding agent. It names the agent and the step, so it carries no view revision. */
    data class Agent(val generation: String, val session: String, val sequence: Int, val request: AgentRequest) : RemoteOperation
    /** One press of the person about workflows. [press] is the same only when the person presses Try again. */
    data class Workflow(val generation: String, val session: String, val sequence: Int, val press: String, val request: WorkflowRequest) : RemoteOperation
    /** Controls for a deep-research run while its Plan Review card is open. Never replayed. */
    data class Research(val generation: String, val session: String, val sequence: Int, val request: ResearchRequest) : RemoteOperation
    data class Control(
        val generation: String,
        val session: String,
        val sequence: Int,
        val revision: String?,
        val request: UiRequest,
    ) : RemoteOperation

    fun toJson(): JsonObject = buildJsonObject {
        when (val operation = this@RemoteOperation) {
            is Pair -> { put("op", "pair"); put("secret", operation.secret); put("name", operation.name) }
            Disconnect -> put("op", "disconnect")
            Hello -> put("op", "hello")
            is Workspace -> {
                put("op", "workspace"); put("generation", operation.generation); put("session", operation.session)
                put("sequence", operation.sequence); put("request", operation.request.toJson())
            }
            is Data -> {
                put("op", "data"); put("generation", operation.generation); put("session", operation.session)
                put("sequence", operation.sequence); put("query", operation.query)
            }
            is Agent -> {
                put("op", "agent"); put("generation", operation.generation); put("session", operation.session)
                put("sequence", operation.sequence); put("request", operation.request.toJson())
            }
            is Workflow -> {
                put("op", "workflow"); put("generation", operation.generation); put("session", operation.session)
                put("sequence", operation.sequence); put("press", operation.press); put("request", operation.request.toJson())
            }
            is Research -> {
                put("op", "research"); put("generation", operation.generation); put("session", operation.session)
                put("sequence", operation.sequence); put("request", operation.request.toJson())
            }
            is Control -> {
                put("op", "control")
                put("generation", operation.generation)
                put("session", operation.session)
                put("sequence", operation.sequence)
                put("revision", operation.revision?.let(::JsonPrimitive) ?: JsonNull)
                put("request", operation.request.toJson())
            }
        }
    }
}

/** The request envelope, serialized with the desktop's key order. */
fun encodeRequest(operation: RemoteOperation): String = buildJsonObject {
    put("version", PROTOCOL_VERSION)
    put("operation", operation.toJson())
}.toString()

enum class ErrorCode(val wire: String) {
    Disabled("disabled"),
    UnsupportedVersion("unsupported_version"),
    NotPaired("not_paired"),
    InvalidInvitation("invalid_invitation"),
    InvalidRequest("invalid_request"),
    StaleSession("stale_session"),
    StaleObservation("stale_observation"),
    Busy("busy"),
    StorageUnavailable("storage_unavailable"),
    OutcomeUnknown("outcome_unknown"),

    /** Phone-side only: the computer could not be reached. Never means "revoked". */
    Unreachable("unreachable");

    companion object {
        /** Desktop codes only; `unreachable` never comes over the wire. */
        fun fromWire(code: String?): ErrorCode? = entries.firstOrNull { it.wire == code && it != Unreachable }
    }
}

sealed interface RemoteResponse {
    data object Paired : RemoteResponse
    data class Ready(
        val version: Int,
        val generation: String,
        val session: String,
        val maxRequestBytes: Int,
        val maxResponseBytes: Int,
        /**
         * Where the computer is right now (its key, relay and direct addresses). Older
         * computers do not send it, and one that fails the pairing-code checks is dropped
         * rather than failing Hello: it is a routing hint, never a credential.
         */
        val address: PeerAddress? = null,
        /** Missing keeps the saved label. An explicit empty string clears it. */
        val computerName: String? = null,
        /** What this computer answers beyond the first contract. Names not known here are kept and ignored. */
        val features: Set<String> = emptySet(),
    ) : RemoteResponse

    data class Result(val value: JsonElement) : RemoteResponse
    /**
     * @property windowClosed the request needed Sovra's window and the window is closed, while
     * Sovra and its agents are still running. Only ever true with `disabled`; without it,
     * `disabled` means access was switched off. A computer from before the flag never sends it.
     */
    data class Error(val code: ErrorCode, val message: String, val windowClosed: Boolean = false) : RemoteResponse
}

internal val json = Json { ignoreUnknownKeys = true }

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull

/** Strict decode of a desktop reply. Anything unexpected is a protocol error, not data. */
fun decodeResponse(text: String): RemoteResponse? {
    val value = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
    return when (value.string("status")) {
        "paired" -> RemoteResponse.Paired
        "ready" -> {
            val version = value.int("version")
            val generation = value.string("generation")
            val session = value.string("session")
            val maxRequest = value.int("max_request_bytes")
            val maxResponse = value.int("max_response_bytes")
            if (version != null && isHex32(generation) && isHex32(session) && maxRequest != null && maxResponse != null) {
                val name = value.string("computer_name")?.takeIf {
                    it.isEmpty() || (it.isNotBlank() && utf8Length(it) <= 80 && it.none(Char::isISOControl))
                }?.trim()
                val features = (value["features"] as? JsonArray).orEmpty()
                    .mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.takeIf(String::isNotBlank) }
                    .toSet()
                RemoteResponse.Ready(version, generation!!, session!!, maxRequest, maxResponse, parseAddress(value["address"]), name, features)
            } else null
        }
        "result" -> value["value"]?.let(RemoteResponse::Result)
        "error" -> {
            val code = ErrorCode.fromWire(value.string("code"))
            val message = value.string("message")
            // `detail` is optional and may grow: only a JSON `true` beside `disabled` counts.
            val closed = code == ErrorCode.Disabled && (value["detail"] as? JsonObject)?.bool("window_closed") == true
            if (code != null && message != null) RemoteResponse.Error(code, message, closed) else null
        }
        else -> null
    }
}

data class Bounds(val x: Double, val y: Double, val width: Double, val height: Double)

/** One native control from Inspect. Never parse or construct `target`. */
data class UiElement(
    val target: String,
    val label: String?,
    val role: String?,
    val visible: Boolean,
    val disabled: Boolean?,
    val checked: Boolean?,
    val selected: Boolean?,
    val expanded: Boolean?,
    val bounds: Bounds,
    val composerAction: String? = null,
    val attachments: List<ChatAttachment> = emptyList(),
    val messageId: String? = null,
    val chatMessageIndex: Int? = null,
    val activityCards: List<ActivityCard> = emptyList(),
    val speaker: ChatSpeaker? = null,
    val places: List<ChatPlace> = emptyList(),
    val mediaItems: List<ChatMediaItem> = emptyList(),
)

/** One sidebar navigation entry reported by newer desktops. */
data class NavTabEntry(
    val id: String,
    val label: String,
    val active: Boolean = false,
    val badge: String? = null,
)

data class InspectResult(
    val elements: List<UiElement>,
    val total: Int,
    val truncated: Boolean,
    val appearance: String,
    val interfaceScalePercent: Int,
    val revision: String,
    /**
     * The computer's name for everything in this view, words and positions included.
     * Sent back with the next Inspect so an unchanged window costs a few bytes. Older
     * computers send none.
     */
    val view: String? = null,
    val codeSession: String? = null,
    val chatSession: String? = null,
    val photoInput: Boolean = false,
    val attachmentNotice: String? = null,
    val liveTeam: Message? = null,
    /** Optional navigation metadata sent by newer desktops; older desktops omit these. */
    val activeTab: String? = null,
    val activeTabTitle: String? = null,
    val navTabs: List<NavTabEntry>? = null,
    val activeWorkspacePlugin: String? = null,
    val chatProject: String? = null,
    val chatProjectName: String? = null,
)

private fun bounds(value: JsonElement?): Bounds? {
    val box = value as? JsonObject ?: return null
    return Bounds(box.number("x") ?: return null, box.number("y") ?: return null, box.number("width") ?: return null, box.number("height") ?: return null)
}

/** Parse an Inspect `result.value`; drops malformed elements rather than trusting them. */
fun parseInspect(value: JsonElement): InspectResult? {
    val view = value as? JsonObject ?: return null
    val raw = view["elements"] as? JsonArray ?: return null
    val revision = view.string("revision") ?: return null
    val elements = raw.mapNotNull { item ->
        val element = item as? JsonObject ?: return@mapNotNull null
        UiElement(
            attachments = chatAttachments(element["attachments"]),
            messageId = element.string("message_id"),
            chatMessageIndex = element.int("chat_message_index")?.takeIf { it in 0 until Int.MAX_VALUE },
            activityCards = chatActivityCards(element["activity_cards"]),
            speaker = chatSpeaker(element["speaker"]),
            places = chatPlaces(element["places"]),
            mediaItems = parseMediaItems(element["media_items"]),
            composerAction = element.string("composer_action"),
            target = element.string("target") ?: return@mapNotNull null,
            label = element.string("label"),
            role = element.string("role"),
            visible = element.bool("visible") == true,
            disabled = element.bool("disabled"),
            checked = element.bool("checked"),
            selected = element.bool("selected"),
            expanded = element.bool("expanded"),
            bounds = bounds(element["bounds"]) ?: return@mapNotNull null,
        )
    }
    val liveTeam = (view["live_team"] as? JsonObject)?.let { team ->
        val id = team.string("message_id") ?: return@let null
        val cards = chatActivityCards(team["activity_cards"]).takeIf { it.isNotEmpty() } ?: return@let null
        Message(id, fromYou = false, text = "", activityCards = cards)
    }
    val navTabs = (view["nav_tabs"] as? JsonArray)?.mapNotNull { item ->
        val obj = item as? JsonObject ?: return@mapNotNull null
        val id = obj.string("id")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val label = obj.string("label")?.trim()?.takeIf { it.isNotEmpty() } ?: id
        val badge = obj.string("badge")?.trim()?.takeIf { it.isNotEmpty() }
        NavTabEntry(id = id, label = label, active = obj.bool("active") == true, badge = badge)
    }
    return InspectResult(
        elements = elements,
        total = view.int("total") ?: elements.size,
        truncated = view.bool("truncated") == true,
        appearance = if (view.string("appearance") == "light") "light" else "dark",
        interfaceScalePercent = view.int("interface_scale_percent") ?: 100,
        revision = revision,
        view = view.string("view")?.takeIf(::isViewName),
        liveTeam = liveTeam,
        photoInput = view.bool("photo_input") == true, attachmentNotice = view.string("attachment_notice"),
        codeSession = view.string("code_session"), chatSession = view.string("chat_session"),
        activeTab = view.string("active_tab")?.trim()?.takeIf { it.isNotEmpty() },
        activeTabTitle = view.string("active_tab_title")?.trim()?.takeIf { it.isNotEmpty() },
        navTabs = navTabs,
        chatProject = view.string("chat_project")?.takeIf(::validProjectId),
        chatProjectName = view.string("chat_project_name")?.takeIf(String::isNotBlank),
        activeWorkspacePlugin = view.string("active_workspace_plugin")?.trim()?.takeIf { it.isNotEmpty() },
    )
}

/** A view name goes back to the computer in a request: keep it short and plain. */
private fun isViewName(text: String) = text.isNotEmpty() && text.length <= 128 && text.all { it.code in 0x21..0x7E }

/** The computer's short answer to an Inspect that named the view the phone holds. */
fun isUnchanged(value: JsonElement, held: InspectResult): Boolean {
    val reply = value as? JsonObject ?: return false
    val view = held.view ?: return false
    return reply.bool("unchanged") == true && reply.string("view") == view
}

fun parseScreenshot(value: JsonElement): String? = (value as? JsonObject)?.string("png")
