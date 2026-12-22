package ai.sovra.remote.protocol

import java.security.MessageDigest
import kotlinx.serialization.json.*

/** Installed assets only; the computer remains the authority for storage and tools. */
data class PluginWorkspace(val id: Long, val plugin: String, val packageHash: String, val title: String, val entry: String, val assets: Map<String, String>, val bridge: String)

fun validWorkspacePlugin(id: String): Boolean = id.length <= 128 && id.split('.').size >= 3 && id.split('.').all { it.length in 1..64 && !it.startsWith('-') && !it.endsWith('-') && !it.contains("--") && it.matches(Regex("[a-z0-9-]+")) }
private fun hash(value: String) = value.matches(Regex("[a-f0-9]{64}"))

fun workspaceMime(path: String): String? {
    if (path.length > 200 || !path.startsWith("workspace/") || !path.matches(Regex("[A-Za-z0-9/_.-]+"))) return null
    if (path.split('/').any { part ->
        val stem = part.substringBefore('.').lowercase()
        part.isEmpty() || part.startsWith('.') || part.endsWith('.') || stem in setOf("con", "prn", "aux", "nul") || (1..9).any { stem == "com$it" || stem == "lpt$it" }
    }) return null
    return when (path.substringAfterLast('.')) {
        "html" -> "text/html"
        "css" -> "text/css"
        "js", "mjs" -> "text/javascript"
        "json" -> "application/json"
        "txt" -> "text/plain"
        "svg" -> "image/svg+xml"
        else -> null
    }
}

fun parseWorkspace(value: JsonElement): PluginWorkspace? {
    val root = value as? JsonObject ?: return null
    fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
    val id = (root["workspace"] as? JsonPrimitive)?.longOrNull?.takeIf { it in 1..9_007_199_254_740_990 } ?: return null
    val plugin = root.text("plugin_id")?.takeIf(::validWorkspacePlugin) ?: return null
    val packageHash = root.text("package_sha256")?.takeIf(::hash) ?: return null
    val pack = root["package"] as? JsonObject ?: return null
    val manifest = pack["manifest"] as? JsonObject ?: return null
    if ((manifest["api_version"] as? JsonPrimitive)?.intOrNull != 3 || ((manifest["state_version"] as? JsonPrimitive)?.longOrNull ?: 0) !in 1..4_294_967_295) return null
    val title = manifest.text("title")?.takeIf { it.isNotEmpty() && utf8Length(it) <= 120 } ?: return null
    val entry = manifest.text("entry")?.takeIf { workspaceMime(it) == "text/html" } ?: return null
    val hashes = manifest["assets"] as? JsonObject ?: return null
    val files = pack["assets"] as? JsonObject ?: return null
    val bridge = root.text("bridge")?.takeIf { it.isNotEmpty() && utf8Length(it) <= 32 * 1024 } ?: return null
    if (files.size !in 1..64 || files.keys != hashes.keys || entry !in files) return null
    val assets = mutableMapOf<String, String>()
    val names = mutableSetOf<String>()
    var total = 0
    for (path in files.keys) {
        if (workspaceMime(path) == null || !names.add(path.lowercase())) return null
        val text = files.text(path) ?: return null
        val expected = hashes.text(path)?.takeIf(::hash) ?: return null
        val bytes = text.toByteArray(Charsets.UTF_8)
        total += bytes.size
        if (bytes.size > 512 * 1024 || total > 2 * 1024 * 1024) return null
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        if (actual != expected) return null
        assets[path] = text
    }
    return PluginWorkspace(id, plugin, packageHash, title, entry, assets, bridge)
}

sealed interface WorkspaceOperation {
    data class Open(val plugin: String): WorkspaceOperation
    data class Inspect(val id: Long): WorkspaceOperation
    data class Message(val id: Long, val revision: String, val message: String): WorkspaceOperation
    data class Close(val id: Long): WorkspaceOperation
    fun toJson(): JsonObject = buildJsonObject {
        when (val op = this@WorkspaceOperation) {
            is Open -> { put("action", "open"); put("plugin_id", op.plugin) }
            is Inspect -> { put("action", "inspect"); put("workspace", op.id) }
            is Close -> { put("action", "close"); put("workspace", op.id) }
            is Message -> { put("action", "message"); put("workspace", op.id); put("revision", op.revision); put("message", op.message) }
        }
    }
}

private fun JsonObject.stringField(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.boolField(key: String): Boolean? =
    (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull

private fun JsonObject.intField(key: String): Int? =
    (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull

internal fun parseSkillCapabilities(value: JsonElement?): List<SkillCapability> =
    (value as? JsonArray).orEmpty().mapNotNull { item ->
        val row = item as? JsonObject ?: return@mapNotNull null
        val label = row.stringField("label")?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val draft = row.stringField("draft")?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val detail = row.stringField("detail")?.trim().orEmpty()
        SkillCapability(label = label, detail = detail, draft = draft)
    }

fun parseConnectorSetup(value: JsonElement?): ConnectorSetup? {
    val row = value as? JsonObject ?: return null
    val id = row.stringField("id")?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val skill = row.stringField("skill")?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val title = row.stringField("title")?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val phase = ConnectorPhase.fromWire(row.stringField("phase")) ?: return null
    val ready = row.boolField("ready") ?: (phase == ConnectorPhase.Connected)
    val canInstallInChat = row.boolField("can_install_in_chat") ?: false
    val percent = row.intField("percent")?.coerceIn(0, 100)
    val error = row.stringField("error")?.trim()?.takeIf(String::isNotEmpty)
    val fallbackTab = row.stringField("fallback_tab")?.trim()?.takeIf(String::isNotEmpty)
    val steps = (row["steps"] as? JsonArray).orEmpty().mapNotNull { item ->
        val step = item as? JsonObject ?: return@mapNotNull null
        val label = step.stringField("label")?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
        val state = ConnectorStepState.fromWire(step.stringField("state")) ?: return@mapNotNull null
        val detail = step.stringField("detail")?.trim().orEmpty()
        ConnectorStep(label = label, state = state, detail = detail)
    }
    return ConnectorSetup(
        id = id,
        skill = skill,
        title = title,
        kind = row.stringField("kind")?.trim().orEmpty(),
        phase = phase,
        ready = ready,
        canInstallInChat = canInstallInChat,
        summary = row.stringField("summary")?.trim().orEmpty(),
        actionLabel = row.stringField("action_label")?.trim().orEmpty(),
        fallbackTab = fallbackTab,
        fallbackLabel = row.stringField("fallback_label")?.trim().orEmpty(),
        percent = percent,
        error = error,
        steps = steps,
    )
}

fun connectorStatusQuery(connector: String, skill: String): JsonObject = buildJsonObject {
    put("kind", "connector_status")
    put("connector", connector)
    put("skill", skill)
}

fun installConnectorQuery(connector: String, skill: String): JsonObject = buildJsonObject {
    put("kind", "install_connector")
    put("connector", connector)
    put("skill", skill)
}

fun parseConnectorResponse(value: JsonElement): ConnectorSetup? =
    parseConnectorSetup((value as? JsonObject)?.get("connector"))

fun parseWorkspaceSkills(value: JsonElement): List<Skill>? {
    val items = (value as? JsonObject)?.get("skills") as? JsonArray ?: return null
    val result = mutableListOf<Skill>()
    val seen = mutableSetOf<String>()
    for (item in items) {
        val row = item as? JsonObject ?: return null
        val name = row.stringField("name")?.takeIf { it.isNotEmpty() } ?: return null
        val title = row.stringField("title") ?: return null
        val description = row.stringField("description") ?: return null
        val hint = row.stringField("argument_hint") ?: return null
        fun strings(key: String) = (row[key] as? JsonArray).orEmpty().mapNotNull {
            (it as? JsonPrimitive)?.takeIf { value -> value.isString }?.content?.trim()?.takeIf(String::isNotEmpty)
        }.distinct()
        if (seen.add(name)) result += Skill(
            name, title.ifBlank { titleOf(name) }, description, hint,
            workspace = row.stringField("workspace")?.takeIf(::validWorkspacePlugin),
            aliases = strings("aliases"), help = row.stringField("help").orEmpty(), examples = strings("examples"),
            desktopAction = row.boolField("desktop_action") == true,
            highlights = strings("highlights"),
            placeholder = row.stringField("placeholder")?.trim()?.takeIf(String::isNotEmpty),
            capabilities = parseSkillCapabilities(row["capabilities"]),
            connector = parseConnectorSetup(row["connector"])?.takeIf { it.skill == name },
        )
    }
    return result
}
