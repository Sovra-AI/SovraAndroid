/*
 * Typed phone models, strict JSON parsers and safe change builders for native Connections.
 * Mirrors `SovraHarness/crates/sovra-core/src/remote_control/connections.rs`.
 * Fixtures copied into `src/test/resources/fixtures/connections-*.json` are verified by
 * `ConnectionsTest`.
 *
 * Security boundary: a paired phone never enters API keys/tokens/passwords/URLs/commands,
 * starts browser OAuth or grants new Google/Microsoft services, shows/scans WhatsApp QR codes,
 * approves local MCP programs, installs local databases, or disconnects/removes anything.
 */
package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val MAX_CONNECTION_QUERY_CHARS = 200
internal const val MAX_CONNECTION_ID_BYTES = 256
private const val MAX_CONNECTION_ITEMS = 200
private const val MAX_CONNECTION_TOOLS = 256

internal val CONNECTION_KINDS = setOf(
    "online-ai",
    "local-ai",
    "compatible",
    "whatsapp",
    "telegram",
    "google",
    "github",
    "microsoft",
    "notebooklm",
    "storage",
    "web-address",
)

internal val CONNECTION_CHANNELS = setOf("whatsapp", "telegram")
internal val WHATSAPP_SETTINGS = setOf("only_self_chat", "auto_reply_enabled")
internal val TELEGRAM_SETTINGS = setOf("only_owner", "auto_reply_enabled")
internal val GOOGLE_SERVICES = setOf("mail", "calendar", "files", "contacts", "tasks")
internal val MICROSOFT_SERVICES = setOf(
    "mail", "calendar", "files", "contacts", "tasks",
    "notes", "share_point", "chats", "channels", "planner",
)

internal data class ConnectionsSummary(
    val linked: Int,
    val needsYou: Int,
    val working: Int,
    val available: Int,
)

internal data class ConnectionCard(
    val kind: String,
    val group: String,
    val title: String,
    val sentence: String,
    val action: String,
    val phase: String,
    val phaseLabel: String,
)

internal data class ConnectionUpcoming(
    val slug: String,
    val group: String,
    val title: String,
    val sentence: String,
    val status: String,
)

internal data class ConnectionGroup(
    val slug: String,
    val title: String,
    val sentence: String,
    val items: List<ConnectionCard>,
    val upcoming: List<ConnectionUpcoming>,
)

internal data class ConnectionsHome(
    val summary: ConnectionsSummary,
    val needsYou: List<ConnectionCard>,
    val linked: List<ConnectionCard>,
    val groups: List<ConnectionGroup>,
)

internal data class ConnectionSearchHit(
    val card: ConnectionCard,
    val becauseOf: String?,
    val app: String?,
)

internal data class ConnectionsSearchResult(
    val query: String,
    val matches: List<ConnectionSearchHit>,
    val upcoming: List<ConnectionUpcoming>,
)

internal data class ProviderConnectionRow(
    val id: String,
    val name: String,
    val ready: Boolean,
    val modelCount: Int,
    val loading: Boolean,
    val error: String?,
)

internal data class AccountServiceRow(
    val id: String,
    val label: String,
    val product: String? = null,
    val explanation: String,
    val organizationOnly: Boolean = false,
    val adminConsent: Boolean = false,
    val granted: Boolean,
    val on: Boolean,
    val canToggle: Boolean,
)

internal data class LocalDatabaseRow(
    val id: String,
    val slug: String,
    val name: String,
    val description: String,
    val available: Boolean,
    val installed: Boolean,
    val enabled: Boolean,
    val phase: String,
    val phaseLabel: String,
    val canToggle: Boolean,
)

internal data class StoragePlaceRow(
    val id: String,
    val name: String,
    val serviceLabel: String,
    val summary: String,
    val allowSaving: Boolean,
    val hasSecret: Boolean,
    val status: String,
    val statusLabel: String,
    val problem: String?,
    val canCheck: Boolean,
)

internal data class McpSummary(
    val working: Int,
    val needsYou: Int,
    val paused: Int,
    val total: Int,
)

internal data class McpToolRow(
    val name: String,
    val title: String,
    val description: String,
    val enabled: Boolean,
)

internal data class McpServiceRow(
    val id: String,
    val name: String,
    val transport: String,
    val enabled: Boolean,
    val phase: String,
    val phaseLabel: String,
    val message: String?,
    val canToggle: Boolean,
    val canReconnect: Boolean,
    val toolsOn: Int,
    val toolsTotal: Int,
    val tools: List<McpToolRow>,
    val usedByActiveWorkflows: List<String>,
)

internal sealed interface ConnectionDetailPayload {
    data class AiProviders(val providers: List<ProviderConnectionRow>) : ConnectionDetailPayload
    data class LocalAi(val providers: List<ProviderConnectionRow>) : ConnectionDetailPayload
    data class WhatsApp(
        val status: String,
        val statusLabel: String,
        val online: Boolean,
        val waitingForReconnect: Boolean,
        val canReconnect: Boolean,
        val deviceName: String?,
        val onlySelfChat: Boolean,
        val autoReplyEnabled: Boolean,
        val canToggleSettings: Boolean,
        val error: String?,
    ) : ConnectionDetailPayload

    data class Telegram(
        val status: String,
        val statusLabel: String,
        val online: Boolean,
        val waitingForReconnect: Boolean,
        val canReconnect: Boolean,
        val botUsername: String?,
        val ownerName: String?,
        val onlyOwner: Boolean,
        val autoReplyEnabled: Boolean,
        val canToggleSettings: Boolean,
        val error: String?,
    ) : ConnectionDetailPayload

    data class Google(
        val status: String,
        val statusLabel: String,
        val accountName: String?,
        val accountEmail: String?,
        val identityOnly: Boolean,
        val services: List<AccountServiceRow>,
    ) : ConnectionDetailPayload

    data class Microsoft(
        val status: String,
        val statusLabel: String,
        val accountName: String?,
        val accountEmail: String?,
        val services: List<AccountServiceRow>,
    ) : ConnectionDetailPayload

    data class GitHub(
        val status: String,
        val statusLabel: String,
        val accountName: String?,
        val accountLogin: String?,
    ) : ConnectionDetailPayload

    data class NotebookLmDetail(
        val status: String,
        val statusLabel: String,
        val mode: String,
        val modeLabel: String,
        val location: String,
        val locationLabel: String,
        val readOnly: Boolean,
        val includeDrive: Boolean,
        val paused: Boolean,
        val canTogglePause: Boolean,
        val accountName: String?,
        val accountEmail: String?,
        val capabilities: List<String>,
    ) : ConnectionDetailPayload

    data class Storage(
        val loaded: Boolean,
        val localDatabases: List<LocalDatabaseRow>,
        val places: List<StoragePlaceRow>,
    ) : ConnectionDetailPayload

    data class Mcp(
        val summary: McpSummary,
        val services: List<McpServiceRow>,
    ) : ConnectionDetailPayload
}

internal data class ConnectionDetail(
    val kind: String,
    val title: String,
    val sentence: String,
    val phase: String,
    val phaseLabel: String,
    val notice: String?,
    val computerOnlyNote: String,
    val detail: ConnectionDetailPayload,
)

internal data class ConnectionChangeResult(
    val ok: Boolean,
    val message: String,
)

/** Every safe connection mutation allowed from a paired phone (`PhoneConnectionChange`). */
internal sealed interface ConnectionChange {
    data object CheckLinks : ConnectionChange
    data class ReconnectChannel(val channel: String) : ConnectionChange
    data class SetWhatsAppSetting(val setting: String, val on: Boolean) : ConnectionChange
    data class SetTelegramSetting(val setting: String, val on: Boolean) : ConnectionChange
    data class SetGoogleService(val service: String, val on: Boolean) : ConnectionChange
    data class SetMicrosoftService(val service: String, val on: Boolean) : ConnectionChange
    data class SetNotebookLmPaused(val paused: Boolean) : ConnectionChange
    data class CheckStoragePlace(val id: String) : ConnectionChange
    data class SetMcpEnabled(val id: String, val enabled: Boolean) : ConnectionChange
    data class ReconnectMcp(val id: String) : ConnectionChange
    data class SetMcpToolEnabled(val id: String, val tool: String, val enabled: Boolean) : ConnectionChange

    fun validate(): String? = when (val c = this) {
        CheckLinks -> null
        is ReconnectChannel -> if (c.channel in CONNECTION_CHANNELS) null else "That chat app is not supported here."
        is SetWhatsAppSetting -> if (c.setting in WHATSAPP_SETTINGS) null else "That WhatsApp setting can’t be changed here."
        is SetTelegramSetting -> if (c.setting in TELEGRAM_SETTINGS) null else "That Telegram setting can’t be changed here."
        is SetGoogleService -> if (c.service in GOOGLE_SERVICES) null else "That Google service is not supported here."
        is SetMicrosoftService -> if (c.service in MICROSOFT_SERVICES) null else "That Microsoft service is not supported here."
        is SetNotebookLmPaused -> null
        is CheckStoragePlace -> if (isConnectionId(c.id)) null else "Refresh storage and try again."
        is SetMcpEnabled -> if (isConnectionId(c.id)) null else "Refresh your apps and try again."
        is ReconnectMcp -> if (isConnectionId(c.id)) null else "Refresh your apps and try again."
        is SetMcpToolEnabled -> if (isConnectionId(c.id) && isConnectionId(c.tool)) null else "Refresh this app’s tools and try again."
    }

    /** Alphabetical keys match the desktop fixture JSON byte-for-byte. */
    fun toJson(): JsonObject = buildJsonObject {
        when (val c = this@ConnectionChange) {
            CheckLinks -> put("do", "check_links")
            is ReconnectChannel -> {
                put("channel", c.channel)
                put("do", "reconnect_channel")
            }
            is SetWhatsAppSetting -> {
                put("do", "set_whats_app_setting")
                put("on", c.on)
                put("setting", c.setting)
            }
            is SetTelegramSetting -> {
                put("do", "set_telegram_setting")
                put("on", c.on)
                put("setting", c.setting)
            }
            is SetGoogleService -> {
                put("do", "set_google_service")
                put("on", c.on)
                put("service", c.service)
            }
            is SetMicrosoftService -> {
                put("do", "set_microsoft_service")
                put("on", c.on)
                put("service", c.service)
            }
            is SetNotebookLmPaused -> {
                put("do", "set_notebook_lm_paused")
                put("paused", c.paused)
            }
            is CheckStoragePlace -> {
                put("do", "check_storage_place")
                put("id", c.id)
            }
            is SetMcpEnabled -> {
                put("do", "set_mcp_enabled")
                put("enabled", c.enabled)
                put("id", c.id)
            }
            is ReconnectMcp -> {
                put("do", "reconnect_mcp")
                put("id", c.id)
            }
            is SetMcpToolEnabled -> {
                put("do", "set_mcp_tool_enabled")
                put("enabled", c.enabled)
                put("id", c.id)
                put("tool", c.tool)
            }
        }
    }
}

internal fun isConnectionId(value: String): Boolean =
    value.isNotBlank() && utf8Length(value) <= MAX_CONNECTION_ID_BYTES && value.none(Char::isISOControl)

internal fun validateConnectionSearchQuery(query: String): String? = when {
    query.codePointCount(0, query.length) > MAX_CONNECTION_QUERY_CHARS ->
        "Keep your search under $MAX_CONNECTION_QUERY_CHARS characters."
    query.any(Char::isISOControl) -> "Remove unsupported characters from your search."
    else -> null
}

internal fun connectionsHomeQuery(): JsonObject = buildJsonObject {
    put("kind", "connections")
}

internal fun connectionsSearchQuery(query: String): JsonObject = buildJsonObject {
    put("kind", "connections_search")
    put("query", query)
}

internal fun connectionDetailQuery(connection: String): JsonObject = buildJsonObject {
    put("connection", connection)
    put("kind", "connection_detail")
}

internal fun connectionChangeQuery(change: ConnectionChange): JsonObject = buildJsonObject {
    put("change", change.toJson())
    put("kind", "connection_change")
}

internal fun isUnsupportedConnectionsError(failure: Outcome.Failed, isHomeRead: Boolean = false): Boolean {
    if (failure.code != ErrorCode.InvalidRequest) return false
    if (isHomeRead) return true
    val msg = failure.message.lowercase()
    return msg == "malformed remote request." ||
        "unknown variant" in msg ||
        "unknown kind" in msg ||
        "unknown data" in msg ||
        "unsupported" in msg ||
        "too old" in msg
}

private fun JsonObject.optionalText(key: String): String? = when (val value = this[key]) {
    null, JsonNull -> null
    else -> (value as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content
}

private fun JsonObject.nonNegativeInt(key: String): Int? =
    numberField(key)?.takeIf { it in 0..Int.MAX_VALUE.toLong() }?.toInt()

private fun parseCard(value: JsonElement): ConnectionCard? {
    val obj = value as? JsonObject ?: return null
    val kind = obj.textField("kind")?.takeIf { it.isNotBlank() } ?: return null
    val group = obj.textField("group")?.takeIf { it.isNotBlank() } ?: return null
    val title = obj.textField("title") ?: return null
    val sentence = obj.textField("sentence") ?: return null
    val action = obj.textField("action") ?: return null
    val phase = obj.textField("phase") ?: return null
    val phaseLabel = obj.textField("phase_label") ?: return null
    return ConnectionCard(kind, group, title, sentence, action, phase, phaseLabel)
}

private fun parseUpcoming(value: JsonElement): ConnectionUpcoming? {
    val obj = value as? JsonObject ?: return null
    val slug = obj.textField("slug")?.takeIf { it.isNotBlank() } ?: return null
    val group = obj.textField("group")?.takeIf { it.isNotBlank() } ?: return null
    val title = obj.textField("title") ?: return null
    val sentence = obj.textField("sentence") ?: return null
    val status = obj.textField("status") ?: return null
    return ConnectionUpcoming(slug, group, title, sentence, status)
}

internal fun parseConnectionsHome(value: JsonElement): ConnectionsHome? {
    val root = value as? JsonObject ?: return null
    val summaryObj = root["summary"] as? JsonObject ?: return null
    val summary = ConnectionsSummary(
        linked = summaryObj.nonNegativeInt("linked") ?: return null,
        needsYou = summaryObj.nonNegativeInt("needs_you") ?: return null,
        working = summaryObj.nonNegativeInt("working") ?: return null,
        available = summaryObj.nonNegativeInt("available") ?: return null,
    )
    val needsYouArr = root["needs_you"] as? JsonArray ?: return null
    val linkedArr = root["linked"] as? JsonArray ?: return null
    val groupsArr = root["groups"] as? JsonArray ?: return null
    if (needsYouArr.size > MAX_CONNECTION_ITEMS || linkedArr.size > MAX_CONNECTION_ITEMS || groupsArr.size > MAX_CONNECTION_ITEMS) {
        return null
    }
    val needsYou = needsYouArr.map { parseCard(it) ?: return null }
    val linked = linkedArr.map { parseCard(it) ?: return null }
    val groups = groupsArr.map { element ->
        val obj = element as? JsonObject ?: return null
        val slug = obj.textField("slug")?.takeIf { it.isNotBlank() } ?: return null
        val title = obj.textField("title") ?: return null
        val sentence = obj.textField("sentence") ?: return null
        val itemsArr = obj["items"] as? JsonArray ?: return null
        val upcomingArr = obj["upcoming"] as? JsonArray ?: return null
        if (itemsArr.size > MAX_CONNECTION_ITEMS || upcomingArr.size > MAX_CONNECTION_ITEMS) return null
        ConnectionGroup(
            slug = slug,
            title = title,
            sentence = sentence,
            items = itemsArr.map { parseCard(it) ?: return null },
            upcoming = upcomingArr.map { parseUpcoming(it) ?: return null },
        )
    }
    return ConnectionsHome(summary, needsYou, linked, groups)
}

internal fun parseConnectionsSearch(value: JsonElement): ConnectionsSearchResult? {
    val root = value as? JsonObject ?: return null
    val query = root.textField("query") ?: return null
    val matchesArr = root["matches"] as? JsonArray ?: return null
    val upcomingArr = root["upcoming"] as? JsonArray ?: return null
    if (matchesArr.size > MAX_CONNECTION_ITEMS || upcomingArr.size > MAX_CONNECTION_ITEMS) return null
    val matches = matchesArr.map { element ->
        val obj = element as? JsonObject ?: return null
        val card = parseCard(element) ?: return null
        ConnectionSearchHit(
            card = card,
            becauseOf = obj.optionalText("because_of"),
            app = obj.optionalText("app"),
        )
    }
    val upcoming = upcomingArr.map { parseUpcoming(it) ?: return null }
    return ConnectionsSearchResult(query, matches, upcoming)
}

private fun parseProviderRows(value: JsonElement?): List<ProviderConnectionRow>? {
    val arr = value as? JsonArray ?: return null
    if (arr.size > MAX_CONNECTION_ITEMS) return null
    return arr.map { element ->
        val obj = element as? JsonObject ?: return null
        ProviderConnectionRow(
            id = obj.textField("id")?.takeIf { it.isNotBlank() } ?: return null,
            name = obj.textField("name") ?: return null,
            ready = obj.flag("ready") ?: return null,
            modelCount = obj.nonNegativeInt("model_count") ?: return null,
            loading = obj.flag("loading") ?: return null,
            error = obj.optionalText("error"),
        )
    }
}

private fun parseAccountServices(value: JsonElement?, includeProduct: Boolean): List<AccountServiceRow>? {
    val arr = value as? JsonArray ?: return null
    if (arr.size > MAX_CONNECTION_ITEMS) return null
    return arr.map { element ->
        val obj = element as? JsonObject ?: return null
        AccountServiceRow(
            id = obj.textField("id")?.takeIf { it.isNotBlank() } ?: return null,
            label = obj.textField("label") ?: return null,
            product = if (includeProduct) obj.optionalText("product") else null,
            explanation = obj.textField("explanation") ?: return null,
            organizationOnly = obj.flag("organization_only") ?: false,
            adminConsent = obj.flag("admin_consent") ?: false,
            granted = obj.flag("granted") ?: return null,
            on = obj.flag("on") ?: return null,
            canToggle = obj.flag("can_toggle") ?: return null,
        )
    }
}

internal fun parseConnectionDetail(value: JsonElement): ConnectionDetail? {
    val root = value as? JsonObject ?: return null
    val kind = root.textField("kind")?.takeIf { it.isNotBlank() } ?: return null
    val title = root.textField("title") ?: return null
    val sentence = root.textField("sentence") ?: return null
    val phase = root.textField("phase") ?: return null
    val phaseLabel = root.textField("phase_label") ?: return null
    val notice = root.optionalText("notice")
    val computerOnlyNote = root.textField("computer_only_note") ?: return null
    val detailObj = root["detail"] as? JsonObject ?: return null
    val detail: ConnectionDetailPayload = when (detailObj.textField("type")) {
        "ai_providers" -> ConnectionDetailPayload.AiProviders(
            providers = parseProviderRows(detailObj["providers"]) ?: return null,
        )
        "local_ai" -> ConnectionDetailPayload.LocalAi(
            providers = parseProviderRows(detailObj["providers"]) ?: return null,
        )
        "whatsapp" -> ConnectionDetailPayload.WhatsApp(
            status = detailObj.textField("status") ?: return null,
            statusLabel = detailObj.textField("status_label") ?: return null,
            online = detailObj.flag("online") ?: return null,
            waitingForReconnect = detailObj.flag("waiting_for_reconnect") ?: return null,
            canReconnect = detailObj.flag("can_reconnect") ?: return null,
            deviceName = detailObj.optionalText("device_name"),
            onlySelfChat = detailObj.flag("only_self_chat") ?: return null,
            autoReplyEnabled = detailObj.flag("auto_reply_enabled") ?: return null,
            canToggleSettings = detailObj.flag("can_toggle_settings") ?: return null,
            error = detailObj.optionalText("error"),
        )
        "telegram" -> ConnectionDetailPayload.Telegram(
            status = detailObj.textField("status") ?: return null,
            statusLabel = detailObj.textField("status_label") ?: return null,
            online = detailObj.flag("online") ?: return null,
            waitingForReconnect = detailObj.flag("waiting_for_reconnect") ?: return null,
            canReconnect = detailObj.flag("can_reconnect") ?: return null,
            botUsername = detailObj.optionalText("bot_username"),
            ownerName = detailObj.optionalText("owner_name"),
            onlyOwner = detailObj.flag("only_owner") ?: return null,
            autoReplyEnabled = detailObj.flag("auto_reply_enabled") ?: return null,
            canToggleSettings = detailObj.flag("can_toggle_settings") ?: return null,
            error = detailObj.optionalText("error"),
        )
        "google" -> ConnectionDetailPayload.Google(
            status = detailObj.textField("status") ?: return null,
            statusLabel = detailObj.textField("status_label") ?: return null,
            accountName = detailObj.optionalText("account_name"),
            accountEmail = detailObj.optionalText("account_email"),
            identityOnly = detailObj.flag("identity_only") ?: return null,
            services = parseAccountServices(detailObj["services"], includeProduct = true) ?: return null,
        )
        "microsoft" -> ConnectionDetailPayload.Microsoft(
            status = detailObj.textField("status") ?: return null,
            statusLabel = detailObj.textField("status_label") ?: return null,
            accountName = detailObj.optionalText("account_name"),
            accountEmail = detailObj.optionalText("account_email"),
            services = parseAccountServices(detailObj["services"], includeProduct = false) ?: return null,
        )
        "github" -> ConnectionDetailPayload.GitHub(
            status = detailObj.textField("status") ?: return null,
            statusLabel = detailObj.textField("status_label") ?: return null,
            accountName = detailObj.optionalText("account_name"),
            accountLogin = detailObj.optionalText("account_login"),
        )
        "notebooklm" -> {
            val capabilitiesArr = detailObj["capabilities"] as? JsonArray ?: return null
            if (capabilitiesArr.size > MAX_CONNECTION_ITEMS) return null
            val capabilities = capabilitiesArr.map { cap ->
                (cap as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content ?: return null
            }
            ConnectionDetailPayload.NotebookLmDetail(
                status = detailObj.textField("status") ?: return null,
                statusLabel = detailObj.textField("status_label") ?: return null,
                mode = detailObj.textField("mode") ?: return null,
                modeLabel = detailObj.textField("mode_label") ?: return null,
                location = detailObj.textField("location") ?: return null,
                locationLabel = detailObj.textField("location_label") ?: return null,
                readOnly = detailObj.flag("read_only") ?: return null,
                includeDrive = detailObj.flag("include_drive") ?: return null,
                paused = detailObj.flag("paused") ?: return null,
                canTogglePause = detailObj.flag("can_toggle_pause") ?: return null,
                accountName = detailObj.optionalText("account_name"),
                accountEmail = detailObj.optionalText("account_email"),
                capabilities = capabilities,
            )
        }
        "storage" -> {
            val loaded = detailObj.flag("loaded") ?: return null
            val dbsArr = detailObj["local_databases"] as? JsonArray ?: return null
            val placesArr = detailObj["places"] as? JsonArray ?: return null
            if (dbsArr.size > MAX_CONNECTION_ITEMS || placesArr.size > MAX_CONNECTION_ITEMS) return null
            val localDatabases = dbsArr.map { element ->
                val obj = element as? JsonObject ?: return null
                LocalDatabaseRow(
                    id = obj.textField("id")?.takeIf { it.isNotBlank() } ?: return null,
                    slug = obj.textField("slug") ?: return null,
                    name = obj.textField("name") ?: return null,
                    description = obj.textField("description") ?: return null,
                    available = obj.flag("available") ?: return null,
                    installed = obj.flag("installed") ?: return null,
                    enabled = obj.flag("enabled") ?: return null,
                    phase = obj.textField("phase") ?: return null,
                    phaseLabel = obj.textField("phase_label") ?: return null,
                    canToggle = obj.flag("can_toggle") ?: return null,
                )
            }
            val places = placesArr.map { element ->
                val obj = element as? JsonObject ?: return null
                StoragePlaceRow(
                    id = obj.textField("id")?.takeIf { it.isNotBlank() } ?: return null,
                    name = obj.textField("name") ?: return null,
                    serviceLabel = obj.textField("service_label") ?: return null,
                    summary = obj.textField("summary") ?: return null,
                    allowSaving = obj.flag("allow_saving") ?: return null,
                    hasSecret = obj.flag("has_secret") ?: return null,
                    status = obj.textField("status") ?: return null,
                    statusLabel = obj.textField("status_label") ?: return null,
                    problem = obj.optionalText("problem"),
                    canCheck = obj.flag("can_check") ?: return null,
                )
            }
            ConnectionDetailPayload.Storage(loaded, localDatabases, places)
        }
        "mcp" -> {
            val summaryObj = detailObj["summary"] as? JsonObject ?: return null
            val summary = McpSummary(
                working = summaryObj.nonNegativeInt("working") ?: return null,
                needsYou = summaryObj.nonNegativeInt("needs_you") ?: return null,
                paused = summaryObj.nonNegativeInt("paused") ?: return null,
                total = summaryObj.nonNegativeInt("total") ?: return null,
            )
            val servicesArr = detailObj["services"] as? JsonArray ?: return null
            if (servicesArr.size > MAX_CONNECTION_ITEMS) return null
            val services = servicesArr.map { element ->
                val obj = element as? JsonObject ?: return null
                val toolsArr = obj["tools"] as? JsonArray ?: return null
                if (toolsArr.size > MAX_CONNECTION_TOOLS) return null
                val tools = toolsArr.map { toolEl ->
                    val toolObj = toolEl as? JsonObject ?: return null
                    McpToolRow(
                        name = toolObj.textField("name")?.takeIf { it.isNotBlank() } ?: return null,
                        title = toolObj.textField("title") ?: return null,
                        description = toolObj.textField("description") ?: return null,
                        enabled = toolObj.flag("enabled") ?: return null,
                    )
                }
                val workflowsArr = obj["used_by_active_workflows"] as? JsonArray ?: return null
                if (workflowsArr.size > MAX_CONNECTION_ITEMS) return null
                val usedByActiveWorkflows = workflowsArr.map { wf ->
                    (wf as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content ?: return null
                }
                McpServiceRow(
                    id = obj.textField("id")?.takeIf { it.isNotBlank() } ?: return null,
                    name = obj.textField("name") ?: return null,
                    transport = obj.textField("transport") ?: return null,
                    enabled = obj.flag("enabled") ?: return null,
                    phase = obj.textField("phase") ?: return null,
                    phaseLabel = obj.textField("phase_label") ?: return null,
                    message = obj.optionalText("message"),
                    canToggle = obj.flag("can_toggle") ?: return null,
                    canReconnect = obj.flag("can_reconnect") ?: return null,
                    toolsOn = obj.nonNegativeInt("tools_on") ?: return null,
                    toolsTotal = obj.nonNegativeInt("tools_total") ?: return null,
                    tools = tools,
                    usedByActiveWorkflows = usedByActiveWorkflows,
                )
            }
            ConnectionDetailPayload.Mcp(summary, services)
        }
        else -> return null
    }
    return ConnectionDetail(
        kind = kind,
        title = title,
        sentence = sentence,
        phase = phase,
        phaseLabel = phaseLabel,
        notice = notice,
        computerOnlyNote = computerOnlyNote,
        detail = detail,
    )
}

internal fun parseConnectionChangeResult(value: JsonElement): ConnectionChangeResult? {
    val obj = value as? JsonObject ?: return null
    val ok = obj.flag("ok") ?: return null
    val message = obj.textField("message") ?: return null
    return ConnectionChangeResult(ok, message)
}
