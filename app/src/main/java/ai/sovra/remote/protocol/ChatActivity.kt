package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

data class ResearchHelperBadge(
    val id: String,
    val name: String,
    val icon: String,
    val role: String,
    val origin: String = "research_angle",
) {
    val isResearchAngle: Boolean get() = origin == "research_angle"
    val isTeamHelper: Boolean get() = origin == "team_helper"
    val displayLabel: String
        get() = if (role.isBlank() || role.equals(name, ignoreCase = true)) name else "$name · $role"
}

data class ResearchCountdown(
    val remainingSecs: Int,
    val totalSecs: Int,
    val paused: Boolean,
)

/** Desktop sends zero for Always pause. Only a missing countdown uses the default. */
internal fun ResearchCountdown?.reviewSeconds(): Int? =
    if (this == null) 10 else totalSecs.takeIf { it > 0 }

data class ResearchDomain(val domain: String, val read: Boolean)

data class ResearchTelemetry(
    val sitesFound: Int = 0,
    val pagesRead: Int = 0,
    val domainsCount: Int = 0,
    val searchesRun: Int = 0,
    val factsCount: Int = 0,
) {
    val hasAny: Boolean
        get() = sitesFound > 0 || pagesRead > 0 || domainsCount > 0 || searchesRun > 0 || factsCount > 0
}

data class ActivityRow(
    val title: String,
    val state: String,
    val detail: String,
    val sources: List<ResearchSource> = emptyList(),
    val id: String? = null,
    val kind: String? = null,
    val helper: ResearchHelperBadge? = null,
    val skipped: Boolean = false,
    val activeSite: String? = null,
    val searchesRun: Int = 0,
    val factsNoted: Int = 0,
) {
    val isDeliverable: Boolean get() = kind == "deliverable"
}

data class ActivityCard(
    val title: String,
    val status: String,
    val rows: List<ActivityRow>,
    /** Only research has a phase. Older computers keep the ordinary activity card. */
    val phase: String? = null,
    val finished: Boolean = false,
    val kind: String? = null,
    val runId: String? = null,
    val depth: String? = null,
    val teamSize: String? = null,
    val helperMode: String? = null,
    val selectedHelpers: List<String> = emptyList(),
    val availableHelpers: List<ResearchHelperBadge> = emptyList(),
    val countdown: ResearchCountdown? = null,
    val focusNote: String = "",
    val activeSites: List<String> = emptyList(),
    val domains: List<ResearchDomain> = emptyList(),
    val telemetry: ResearchTelemetry? = null,
) {
    val isResearch: Boolean get() = kind == "research" || phase != null
    val interrupted get() = status == "Stopped" || status == "Research could not finish"
    val partial get() = finished && !interrupted && (
        status.startsWith("Partial report") || rows.any { it.state == "Couldn’t finish" }
    )
    val sources get() = rows.flatMap { it.sources }.sortedByDescending { it.read }.distinctBy { it.url }
}

data class ChatSpeaker(val name: String, val role: String)

internal fun chatActivityCards(value: JsonElement?): List<ActivityCard> =
    (value as? JsonArray).orEmpty().mapNotNull { item ->
        val card = item as? JsonObject ?: return@mapNotNull null
        val title = card.label("title") ?: return@mapNotNull null
        val kind = card.label("kind")?.takeIf { it.isNotBlank() }
        val research = kind == "research"
        val rows = (card["rows"] as? JsonArray).orEmpty().mapNotNull row@{ entry ->
            val row = entry as? JsonObject ?: return@row null
            val name = row.label("title") ?: return@row null
            val sources = if (!research) emptyList() else (row["sources"] as? JsonArray).orEmpty().mapNotNull source@{ raw ->
                val obj = raw as? JsonObject ?: return@source null
                val url = obj.label("url") ?: return@source null
                val host = researchHost(url) ?: return@source null
                ResearchSource(obj.label("title").orEmpty().ifBlank { host }, url, host, obj.boolValue("read") == true)
            }
            ActivityRow(
                title = name,
                state = row.label("state").orEmpty(),
                detail = row.label("detail").orEmpty(),
                sources = sources,
                id = row.label("id")?.takeIf { it.isNotBlank() },
                kind = row.label("kind")?.takeIf { it.isNotBlank() },
                helper = parseHelperBadge(row["helper"]),
                skipped = row.boolValue("skipped") == true,
                activeSite = row.label("active_site")?.takeIf { it.isNotBlank() },
                searchesRun = (row.intValue("searches_run") ?: 0).coerceAtLeast(0),
                factsNoted = (row.intValue("facts_noted") ?: 0).coerceAtLeast(0),
            )
        }
        val countdown = (card["countdown"] as? JsonObject)?.let { obj ->
            val remaining = obj.intValue("remaining_secs") ?: return@let null
            val total = obj.intValue("total_secs") ?: return@let null
            ResearchCountdown(remaining.coerceAtLeast(0), total.coerceAtLeast(0), obj.boolValue("paused") == true)
        }
        val telemetry = (card["telemetry"] as? JsonObject)?.let { obj ->
            ResearchTelemetry(
                sitesFound = (obj.intValue("sites_found") ?: 0).coerceAtLeast(0),
                pagesRead = (obj.intValue("pages_read") ?: 0).coerceAtLeast(0),
                domainsCount = (obj.intValue("domains_count") ?: 0).coerceAtLeast(0),
                searchesRun = (obj.intValue("searches_run") ?: 0).coerceAtLeast(0),
                factsCount = (obj.intValue("facts_count") ?: 0).coerceAtLeast(0),
            )
        }
        val availableHelpers = (card["available_helpers"] as? JsonArray).orEmpty().mapNotNull(::parseHelperBadge)
        val domains = (card["domains"] as? JsonArray).orEmpty().mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            val domain = obj.label("domain")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ResearchDomain(domain, obj.boolValue("read") == true)
        }
        ActivityCard(
            title = title,
            status = card.label("status").orEmpty(),
            rows = rows,
            phase = if (research) card.label("phase").orEmpty() else null,
            finished = card.boolValue("finished") == true,
            kind = kind,
            runId = card.label("run_id")?.takeIf { it.isNotBlank() },
            depth = card.label("depth")?.takeIf { it.isNotBlank() },
            teamSize = card.label("team_size")?.takeIf { it.isNotBlank() },
            helperMode = card.label("helper_mode")?.takeIf { it.isNotBlank() },
            selectedHelpers = card.stringList("selected_helpers"),
            availableHelpers = availableHelpers,
            countdown = countdown,
            focusNote = card.label("focus_note").orEmpty(),
            activeSites = card.stringList("active_sites"),
            domains = domains,
            telemetry = telemetry,
        )
    }

private fun parseHelperBadge(value: JsonElement?): ResearchHelperBadge? {
    val obj = value as? JsonObject ?: return null
    val id = obj.label("id")?.takeIf { it.isNotBlank() } ?: return null
    val name = obj.label("name")?.takeIf { it.isNotBlank() } ?: return null
    val origin = obj.label("origin")?.takeIf { it.isNotBlank() } ?: "research_angle"
    return ResearchHelperBadge(
        id = id,
        name = name,
        icon = obj.label("icon").orEmpty(),
        role = obj.label("role").orEmpty(),
        origin = origin,
    )
}

internal fun chatSpeaker(value: JsonElement?): ChatSpeaker? {
    val speaker = value as? JsonObject ?: return null
    return ChatSpeaker(speaker.label("name") ?: return null, speaker.label("role").orEmpty())
}

private fun JsonObject.label(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.boolValue(key: String): Boolean? =
    (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull

private fun JsonObject.intValue(key: String): Int? =
    (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull

private fun JsonObject.stringList(key: String): List<String> =
    (get(key) as? JsonArray).orEmpty().mapNotNull {
        (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.takeIf(String::isNotBlank)
    }
