/*
 * Deep research models and phone controls for the desktop's Plan Review card,
 * mirrored from `crates/sovra-core/src/remote_control/wire.rs` (`ResearchOperation`)
 * and `crates/sovra-core/src/research/team.rs` (`ResearchLaunchConfig`).
 */
package ai.sovra.remote.protocol

import java.net.URI
import java.net.URISyntaxException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

const val RESEARCH_FEATURE = "research"
private const val MAX_RESEARCH_ID_BYTES = 160

/** Only the computer's structured research records get buttons. Model-written Markdown stays text. */
data class ResearchSource(val title: String, val url: String, val host: String, val read: Boolean)

private val localNames = listOf("localhost", "local", "lan", "home.arpa", "internal", "intranet")
private val numericLabel = Regex("(?:[0-9]+|0x[0-9a-f]*)")

/**
 * Validates that [url] is a plain public HTTP(S) web destination and returns its
 * normalized host, or null if the URL must not be turned into a clickable link.
 */
internal fun researchHost(url: String): String? {
    if (url.length > 2000 || url.toByteArray().size > 2000 ||
        url.any { it.isWhitespace() || it.isISOControl() || it == '\\' }
    ) return null
    val uri = try { URI(url) } catch (_: URISyntaxException) { return null }
    if (uri.scheme != "https" && uri.scheme != "http") return null
    if (uri.rawUserInfo != null || uri.port !in -1..65535) return null
    val host = uri.host?.lowercase()?.trimEnd('.') ?: return null
    // Browsers also interpret short and hexadecimal number forms as IPv4.
    if ('.' !in host || ':' in host || numericLabel.matches(host.substringAfterLast('.'))) return null
    return host.takeUnless { localNames.any { name -> host == name || host.endsWith(".$name") } }
}

/** True when [raw] is a safe public HTTP(S) destination allowed on research cards. */
fun safeResearchSourceUrl(raw: String): Boolean = researchHost(raw) != null

internal fun String.researchBoardId(): String? =
    if (startsWith("research-") && endsWith("-closing")) removeSuffix("-closing") + "-research" else null

/** How long the saved research report should be. */
enum class ResearchDepth(val wire: String, val label: String) {
    Short("short", "Short"),
    Detailed("detailed", "Detailed"),
    VeryDetailed("very_detailed", "Very detailed");

    companion object {
        fun fromWire(value: String?): ResearchDepth =
            entries.firstOrNull { it.wire == value } ?: Detailed
    }
}

/** How many parallel research helpers to run. Serializes as `"auto"` or `{"fixed": N}` in config. */
sealed interface ResearchTeamSize {
    data object Auto : ResearchTeamSize
    data class Fixed(val count: Int) : ResearchTeamSize

    val normalized: ResearchTeamSize
        get() = when (this) {
            Auto -> Auto
            is Fixed -> Fixed(count.coerceIn(1, 6))
        }

    val shortLabel: String
        get() = when (this) {
            Auto -> "Auto"
            is Fixed -> count.coerceIn(1, 6).toString()
        }

    val summaryHint: String
        get() = when (val size = normalized) {
            Auto -> "Auto · picks 2–5 helpers to fit the report length"
            is Fixed -> when (size.count) {
                1 -> "1 helper · fast & light"
                2 -> "2 helpers · quick side-by-side look"
                3 -> "3 helpers · balanced speed & depth"
                4 -> "4 helpers · thorough · checks more sites"
                5 -> "5 helpers · deep · uses more AI credits"
                else -> "6 helpers · widest coverage · uses more AI credits"
            }
        }

    fun toConfigJson(): JsonElement = when (val size = normalized) {
        Auto -> JsonPrimitive("auto")
        is Fixed -> buildJsonObject { put("fixed", size.count) }
    }

    companion object {
        val PRESETS: List<ResearchTeamSize> = listOf(Auto, Fixed(1), Fixed(2), Fixed(3), Fixed(4), Fixed(6))

        fun fromCardLabel(value: String?): ResearchTeamSize {
            val trimmed = value?.trim()?.lowercase() ?: return Auto
            if (trimmed == "auto") return Auto
            val number = trimmed.toIntOrNull() ?: return Auto
            return Fixed(number.coerceIn(1, 6))
        }
    }
}

/** Whether Sovra picks helpers automatically or uses the person's picks. */
enum class ResearchHelperMode(val wire: String, val label: String) {
    Auto("auto", "Auto-match"),
    Selected("selected", "Choose helpers");

    companion object {
        fun fromWire(value: String?): ResearchHelperMode =
            entries.firstOrNull { it.wire == value } ?: Auto
    }
}

/** Auto-start countdown presets for the Plan Review card. */
data class ResearchCountdownOption(val seconds: Int?, val label: String)

val RESEARCH_COUNTDOWN_OPTIONS: List<ResearchCountdownOption> = listOf(
    ResearchCountdownOption(null, "Always pause"),
    ResearchCountdownOption(5, "5s"),
    ResearchCountdownOption(10, "10s"),
    ResearchCountdownOption(20, "20s"),
    ResearchCountdownOption(0, "Start immediately"),
)

/** Exact mirror of `sovra_core::ResearchLaunchConfig`. */
data class ResearchLaunchConfig(
    val depth: ResearchDepth = ResearchDepth.Detailed,
    val teamSize: ResearchTeamSize = ResearchTeamSize.Auto,
    val helperMode: ResearchHelperMode = ResearchHelperMode.Auto,
    val selectedHelpers: List<String> = emptyList(),
    val enabledGoalIds: List<String> = emptyList(),
    val focusNote: String = "",
    val countdownSecs: Int? = 10,
    val saveAsDefault: Boolean = false,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("depth", depth.wire)
        put("team_size", teamSize.toConfigJson())
        put("helper_mode", helperMode.wire)
        put("selected_helpers", JsonArray(selectedHelpers.distinct().map(::JsonPrimitive)))
        put("enabled_goal_ids", JsonArray(enabledGoalIds.distinct().map(::JsonPrimitive)))
        put("focus_note", focusNote.trim())
        put("countdown_secs", countdownSecs?.let { secs -> JsonPrimitive(if (secs == 0) 0 else secs.coerceIn(3, 60)) } ?: JsonNull)
        put("save_as_default", saveAsDefault)
    }
}

/** One phone-initiated action on a deep-research Plan Review card. */
sealed interface ResearchRequest {
    val sessionId: String
    val runId: String

    data class Pause(override val sessionId: String, override val runId: String) : ResearchRequest
    data class Start(override val sessionId: String, override val runId: String, val config: ResearchLaunchConfig) : ResearchRequest
    data class Regenerate(override val sessionId: String, override val runId: String, val config: ResearchLaunchConfig) : ResearchRequest
    data class Cancel(override val sessionId: String, override val runId: String) : ResearchRequest

    fun toJson(): JsonObject = buildJsonObject {
        when (val req = this@ResearchRequest) {
            is Pause -> {
                put("act", "pause")
                put("session_id", req.sessionId)
                put("run_id", req.runId)
            }
            is Start -> {
                put("act", "start")
                put("session_id", req.sessionId)
                put("run_id", req.runId)
                put("config", req.config.toJson())
            }
            is Regenerate -> {
                put("act", "regenerate")
                put("session_id", req.sessionId)
                put("run_id", req.runId)
                put("config", req.config.toJson())
            }
            is Cancel -> {
                put("act", "cancel")
                put("session_id", req.sessionId)
                put("run_id", req.runId)
            }
        }
    }
}

data class ResearchReply(val accepted: Boolean = true) {
    companion object {
        fun from(value: JsonElement): ResearchReply =
            ResearchReply(((value as? JsonObject)?.get("accepted") as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: true)
    }
}

/** Mirrors `ResearchOperation::validate` on the desktop. Null when valid. */
fun validateResearchRequest(request: ResearchRequest): String? {
    fun validId(id: String) = id.isNotBlank() && utf8Length(id) <= MAX_RESEARCH_ID_BYTES && id.none { it.isISOControl() }
    return if (validId(request.sessionId) && validId(request.runId)) null
    else "Open the research card again before updating it."
}
