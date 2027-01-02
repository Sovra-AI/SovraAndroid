/*
 * In-memory desktop that enforces the same rules as the Rust runtime: pairing allowlist,
 * Hello sessions, exact sequences consumed even on error, revisions required for
 * mutations. Mirrors the Expo app's `fake-desktop.ts`.
 */
package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

val DESKTOP = "01".repeat(32)
val SECRET = "02".repeat(32)
val desktopAddress = PeerAddress(DESKTOP, null, listOf("127.0.0.1:1"))

private var nonceCounter = 0
private fun nonce() = (++nonceCounter).toString(16).padStart(64, '0')

/** One input the desktop received: click/scroll target, typed text or key. */
data class Input(val action: String, val target: String? = null, val text: String? = null, val key: String? = null, val lines: Int? = null)

/** It was taken, and this is what the computer says of it. */
fun told(words: String) = JsonObject(mapOf("told" to JsonPrimitive(words)))

/** It was not sent, or nothing was started. */
fun notice(words: String) = JsonObject(mapOf("notice" to JsonPrimitive(words)))

class FakeDesktop {
    var enabled = true
    var paired = false
    var invitation: String? = SECRET
    /** What Hello reports as the computer's current address; null is an older computer. */
    var address: PeerAddress? = null
    var computerName: String? = null
    /** What Hello says it answers; null leaves the field out, as an older computer does. */
    var features: Set<String>? = null
    /** Answers one press about workflows with its result. Unset is an older computer. */
    var onWorkflow: ((JsonObject) -> JsonObject)? = null

    /** Thrown by a scripted answer to refuse the request with an error code instead. */
    class Refusal(val code: String, val words: String = code, val windowClosed: Boolean = false) : Exception(words)
    /** A computer that names each view and answers "unchanged"; false is an older one. */
    var namesViews = false
    /** Supports atomic `send_chat` / `send_code`; false mimics older desktops (`invalid_request`, no sequence consumed). */
    var supportsAtomicSend = true
    var unchangedReplies = 0
    var generation = nonce()
    /** Null models a desktop predating records; otherwise replies by query kind. */
    var records: Map<String, JsonElement>? = null
    val elements = mutableListOf<UiElement>()
    var codeSession: String? = null
    var chatSession: String? = null
    var chatProject: String? = null
    var attachmentNotice: String? = null
    var liveTeam: JsonObject? = null
    var activeTab: String? = null
    var activeTabTitle: String? = null
    var navTabs: List<NavTabEntry>? = null
    var activeWorkspacePlugin: String? = null
    var revision = 1
    val delivered = mutableListOf<Input>()
    /** Delay after the desktop has already applied the request. */
    var replyDelayMs: suspend (String) -> Long = { 0 }
    /** Execute the next request with this action, then lose its reply. */
    var dropReplyFor: String? = null
    /** Why a project's chat is not opened. */
    var refusesProjectChat: String? = null
    /** Change the window between inspect and the next mutation this many times. */
    var churn = 0
    var unreachable = false
    /** How often a phone tried to reach it, whether or not it could. */
    var tries = 0
    /** Sovra runs but its window is closed: looks at the window are refused, everything else answers. */
    var windowClosed = false
    /** A computer that says its window is closed; false is an older one, which only answers `disabled`. */
    var saysWindowClosed = true
    /**
     * Refuse the next request that needs the window as plain `disabled`, and end the session, as
     * Sovra does when one request waited too long or phone control was switched off and on.
     */
    var refuseScreenOnce = false
    /** Every request received, as `op` or `control:action`. */
    val requests = mutableListOf<String>()
    /** Sequence numbers of control requests, in order. */
    val sequences = mutableListOf<Int>()
    private val connections = mutableListOf<Connection>()

    fun revokePhone() {
        paired = false
        connections.forEach { it.revoked = true; it.close() }
    }

    /** The desktop closes idle connections; the phone must Hello again. */
    fun closeConnections() = connections.forEach { it.close() }
    var onRead: ((JsonObject) -> JsonObject?)? = null
    /** Before the window is looked at, for something that changes there meanwhile. */
    var onInspect: (() -> Unit)? = null
    var onDeliver: ((Input) -> Unit)? = null
    /** What atomic `send_chat` / `send_code` adds to its answer, such as [told] or [notice]. Null when the message simply went out. */
    var onSendChat: ((JsonObject) -> JsonObject?)? = null
    var onSendCode: ((JsonObject) -> JsonObject?)? = null
    /** Optional error code returned from atomic `send_chat` / `send_code` instead of delivering. */
    var atomicSendError: String? = null
    var confirmDelivery = true
    /** Answers one coding agent request: null takes it, words refuse it. Unset is an older computer. */
    var onAgent: ((JsonObject) -> String?)? = null
    /** The code an agent request is refused with, when `onAgent` gives a reason. */
    var agentRefusal = "stale_observation"
    /** Answers one research request: null accepts it, words refuse it. Unset is an older computer. */
    var onResearch: ((JsonObject) -> String?)? = null
    /** The code a research request is refused with, when `onResearch` gives a reason. */
    var researchRefusal = "invalid_request"

    fun element(target: String, label: String?, role: String?, y: Double = 0.0, visible: Boolean = true): UiElement {
        val element = UiElement(target, label, role, visible, false, null, null, null, Bounds(0.0, y, 100.0, 20.0))
        elements += element
        return element
    }

    /** The Send button of Sovra's own message box. It can be pressed only while words are left in the box. */
    fun messageBox(holdsWords: Boolean) {
        elements.removeAll { it.composerAction == "send" }
        val send = element("composer-send", "Send", "Button", 700.0)
        replace(send, send.copy(disabled = !holdsWords, composerAction = "send"))
    }

    fun replace(old: UiElement, new: UiElement) {
        elements[elements.indexOf(old)] = new
    }

    /** Show exactly what Sovra showed in a real observation. */
    fun show(view: InspectResult) {
        elements.clear()
        elements += view.elements
        activeTab = view.activeTab
        activeTabTitle = view.activeTabTitle
        navTabs = view.navTabs
        activeWorkspacePlugin = view.activeWorkspacePlugin
    }

    fun snapshot() = InspectResult(
        elements.toList(), elements.size, false, "dark", 100, "r$revision",
        activeTab = activeTab, activeTabTitle = activeTabTitle,
        navTabs = navTabs, activeWorkspacePlugin = activeWorkspacePlugin,
    )

    fun transport(): PhoneTransport = object : PhoneTransport {
        override fun deviceId() = "ab".repeat(32)
        override suspend fun connect(address: PeerAddress): DesktopConnection {
            tries += 1
            if (unreachable || address.device != DESKTOP) throw TransportFailure(TransportFailureKind.Unreachable, "offline")
            return Connection().also { connections += it }
        }
        override suspend fun close() = Unit
    }

    fun client(): RemoteClient {
        paired = true
        return RemoteClient(transport(), desktopAddress)
    }

    private fun elementJson(element: UiElement) = buildJsonObject {
        put("target", element.target)
        element.label?.let { put("label", it) }
        element.messageId?.let { put("message_id", it) }
        element.chatMessageIndex?.let { put("chat_message_index", it) }
        element.role?.let { put("role", it) }
        element.composerAction?.let { put("composer_action", it) }
        put("visible", element.visible)
        put("disabled", element.disabled)
        element.checked?.let { put("checked", it) }
        element.selected?.let { put("selected", it) }
        element.expanded?.let { put("expanded", it) }
        put("bounds", buildJsonObject {
            put("x", element.bounds.x); put("y", element.bounds.y); put("width", element.bounds.width); put("height", element.bounds.height)
        })
    }

    private inner class Connection : DesktopConnection {
        var closed = false
        var revoked = false
        override fun wasRevoked() = revoked
        var session: Triple<String, String, Int>? = null

        override fun peer() = DESKTOP
        override fun isClosed() = closed
        override fun close() {
            closed = true
        }

        override suspend fun request(json: String, replyWaitSeconds: UInt): String {
            if (closed) throw TransportFailure(TransportFailureKind.Closed, "closed")
            val request = kotlinx.serialization.json.Json.parseToJsonElement(json).jsonObject
            val operation = request["operation"]!!.jsonObject
            val op = operation["op"]!!.jsonPrimitive.content
            val action = (operation["request"] as? JsonObject)?.get("action")?.jsonPrimitive?.content
                ?: (operation["query"] as? JsonObject)?.get("kind")?.jsonPrimitive?.content
                ?: (operation["request"] as? JsonObject)?.takeIf { op == "workflow" }?.get("act")?.jsonPrimitive?.content
            requests += if (action != null) "$op:$action" else op
            if (action != null) sequences += operation["sequence"]!!.jsonPrimitive.int
            if (operation["op"]!!.jsonPrimitive.content == "disconnect" && paired) {
                paired = false
                revoked = true
                closed = true
                throw TransportFailure(TransportFailureKind.Closed, "revoked")
            }
            val reply = try {
                handle(request)
            } catch (refusal: Refusal) {
                val closed = refusal.windowClosed || refusal.code == "disabled" && windowClosed
                JsonObject(error(refusal.code, refusal.words) + if (closed) mapOf("detail" to buildJsonObject { put("window_closed", true) }) else emptyMap())
            }
            val waitMs = replyWaitSeconds.toLong() * 1000L
            val latency = replyDelayMs(op)
            kotlinx.coroutines.delay(minOf(latency, waitMs))
            if (latency > waitMs) throw TransportFailure(TransportFailureKind.Timeout, "stalled")
            val queryKind = (operation["query"] as? JsonObject)?.get("kind")
                ?.let { it as? JsonPrimitive }
                ?.takeIf { it.isString }
                ?.content
            if (dropReplyFor != null && (action ?: queryKind ?: operation["op"]!!.jsonPrimitive.content) == dropReplyFor) {
                dropReplyFor = null
                closed = true
                throw TransportFailure(TransportFailureKind.Timeout, "lost")
            }
            return reply.toString()
        }

        private fun error(code: String, message: String = code) = buildJsonObject {
            put("status", "error"); put("code", code); put("message", message)
        }

        private fun handle(request: JsonObject): JsonObject {
            if (request["version"]!!.jsonPrimitive.int != 1) return error("unsupported_version")
            if (!enabled) return error("disabled")
            val op = request["operation"]!!.jsonObject
            when (op["op"]!!.jsonPrimitive.content) {
                "pair" -> {
                    if (op["secret"]!!.jsonPrimitive.content != invitation) return error("invalid_invitation")
                    invitation = null
                    paired = true
                    return buildJsonObject { put("status", "paired") }
                }
            }
            if (!paired) return error("not_paired")
            if (op["op"]!!.jsonPrimitive.content == "hello") {
                val next = Triple(generation, nonce(), 1)
                session = next
                return buildJsonObject {
                    put("status", "ready"); put("version", 1); put("generation", next.first); put("session", next.second)
                    put("max_request_bytes", 262144); put("max_response_bytes", 8388608)
                    address?.let { put("address", it.toJson()) }
                    computerName?.let { put("computer_name", it) }
                    features?.let { put("features", JsonArray(it.map(::JsonPrimitive))) }
                }
            }
            // A server predating `data` cannot decode it and never consumes a sequence.
            if (op["op"]!!.jsonPrimitive.content == "data" && records == null && onRead == null) return error("invalid_request")
            // An older server cannot decode `send_chat` / `send_code` and never consumes a sequence.
            val controlAction = (op["request"] as? JsonObject)?.get("action")?.jsonPrimitive?.content
            if (op["op"]!!.jsonPrimitive.content == "control" && !supportsAtomicSend &&
                (controlAction == "send_chat" || controlAction == "send_code")
            ) return error("invalid_request", "Malformed remote request.")
            val current = session
            val sequence = op["sequence"]!!.jsonPrimitive.int
            if (current == null || op["generation"]!!.jsonPrimitive.content != current.first ||
                op["session"]!!.jsonPrimitive.content != current.second || sequence != current.third
            ) return error("stale_session")
            session = current.copy(third = current.third + 1)
            if (op["op"]!!.jsonPrimitive.content == "data") {
                val kind = op["query"]!!.jsonObject["kind"]!!.jsonPrimitive.content
                val value = onRead?.invoke(op["query"]!!.jsonObject) ?: records?.get(kind) ?: return error("invalid_request")
                return buildJsonObject { put("status", "result"); put("value", value) }
            }
            if (op["op"]!!.jsonPrimitive.content == "agent") {
                val answer = onAgent ?: return error("invalid_request")
                answer(op["request"]!!.jsonObject)?.let { return error(agentRefusal, it) }
                return buildJsonObject { put("status", "result"); put("value", buildJsonObject { put("accepted", true) }) }
            }
            if (op["op"]!!.jsonPrimitive.content == "workflow") {
                val answer = onWorkflow ?: return error("invalid_request")
                return buildJsonObject { put("status", "result"); put("value", answer(op)) }
            }
            if (op["op"]!!.jsonPrimitive.content == "research") {
                val answer = onResearch ?: return error("invalid_request")
                answer(op["request"]!!.jsonObject)?.let { return error(researchRefusal, it) }
                return buildJsonObject { put("status", "result"); put("value", buildJsonObject { put("accepted", true) }) }
            }
            // Everything from here on needs the window. The request was counted.
            if (refuseScreenOnce) {
                refuseScreenOnce = false
                session = null
                return error("disabled", "Phone access was revoked or the request expired.")
            }
            if (windowClosed) return buildJsonObject {
                put("status", "error"); put("code", "disabled")
                put("message", "Sovra's window is closed on the computer. Open Sovra there to see and use its screen.")
                if (saysWindowClosed) put("detail", buildJsonObject { put("window_closed", true) })
            }
            val action = op["request"]!!.jsonObject
            return when (action["action"]!!.jsonPrimitive.content) {
                "inspect" -> buildJsonObject {
                    onInspect?.invoke()
                    put("status", "result")
                    val held = (op["revision"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    if (namesViews && held == "v$revision") {
                        unchangedReplies += 1
                        put("value", buildJsonObject { put("unchanged", true); put("view", "v$revision") })
                    } else {
                        put("value", buildJsonObject {
                            put("elements", JsonArray(elements.map(::elementJson)))
                            put("total", elements.size); put("truncated", false); put("appearance", "dark")
                            put("interface_scale_percent", 100); put("revision", "r$revision")
                            codeSession?.let { put("code_session", it) }
                            chatSession?.let { put("chat_session", it) }
                            chatProject?.let { put("chat_project", it); put("chat_project_name", "Kitchen") }
                            attachmentNotice?.let { put("attachment_notice", it) }
                            liveTeam?.let { put("live_team", it) }
                            activeTab?.let { put("active_tab", it) }
                            activeTabTitle?.let { put("active_tab_title", it) }
                            navTabs?.let { tabs ->
                                put("nav_tabs", JsonArray(tabs.map { tab ->
                                    buildJsonObject {
                                        put("id", tab.id)
                                        put("label", tab.label)
                                        put("active", tab.active)
                                        tab.badge?.let { put("badge", it) }
                                    }
                                }))
                            }
                            activeWorkspacePlugin?.let { put("active_workspace_plugin", it) }
                            if (namesViews) put("view", "v$revision")
                        })
                    }
                }
                "screenshot" -> buildJsonObject { put("status", "result"); put("value", buildJsonObject { put("png", "iVBORw0KGgo=") }) }
                "open_project_chat" -> {
                    if ((op["revision"] as? JsonPrimitive)?.content != "r$revision") return error("stale_observation")
                    refusesProjectChat?.let { return error("invalid_request", it) }
                    val project = action.textField("project") ?: return error("invalid_request")
                    chatProject = project
                    activeTab = "Projects"
                    chatSession = action.textField("chat") ?: "new-$revision"
                    revision++
                    delivered += Input("open_project_chat", chatSession)
                    buildJsonObject {
                        put("status", "result")
                        put("value", buildJsonObject { put("project", project); put("chat_session", chatSession) })
                    }
                }
                "send_chat", "send_code" -> {
                    if (churn > 0) {
                        churn -= 1
                        revision += 1
                    }
                    if ((op["revision"] as? JsonPrimitive)?.content != "r$revision") return error("stale_observation")
                    atomicSendError?.let { code ->
                        atomicSendError = null
                        return error(code, code)
                    }
                    val kind = action["action"]!!.jsonPrimitive.content
                    val text = (action["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                        ?: return error("invalid_request", "Missing text.")
                    val targetId = if (kind == "send_chat") {
                        (action["chat"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    } else {
                        (action["session"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    }
                    if (text.isBlank() || text.contains('\u0000') || utf8Length(text) > MAX_SEND_TEXT_BYTES) {
                        return error("invalid_request", "Invalid message text.")
                    }
                    val input = Input(kind, targetId, text)
                    delivered += input
                    onDeliver?.invoke(input)
                    val said = if (kind == "send_chat") onSendChat?.invoke(action) else onSendCode?.invoke(action)
                    revision += 1
                    buildJsonObject {
                        put("status", "result")
                        put("value", buildJsonObject {
                            if (confirmDelivery) put("delivered", true)
                            if (kind == "send_chat") chatSession?.let { put("chat_session", it) }
                            else codeSession?.let { put("code_session", it) }
                            said?.forEach { (field, value) -> put(field, value) }
                        })
                    }
                }
                else -> {
                    if (churn > 0) {
                        churn -= 1
                        revision += 1
                    }
                    if ((op["revision"] as? JsonPrimitive)?.content != "r$revision") return error("stale_observation")
                    val kind = action["action"]!!.jsonPrimitive.content
                    val target = action["target"]?.jsonPrimitive?.content
                    if (target != null && elements.none { it.target == target }) return error("outcome_unknown", "Target not found")
                    val input = Input(
                        kind, target, action["text"]?.jsonPrimitive?.content, action["key"]?.jsonPrimitive?.content,
                        action["lines"]?.jsonPrimitive?.int,
                    )
                    delivered += input
                    onDeliver?.invoke(input)
                    revision += 1
                    buildJsonObject {
                        put("status", "result")
                        put("value", buildJsonObject { put("input_delivered", true); put("next", "Inspect to verify the result.") })
                    }
                }
            }
        }
    }
}
