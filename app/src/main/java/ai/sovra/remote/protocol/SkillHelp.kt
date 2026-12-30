package ai.sovra.remote.protocol

private val spaces = Regex("\\s+")
private val bareCommand = Regex("^/[a-z0-9][a-z0-9-]*$")
internal val groupWords = setOf("group", "groups", "groujp", "groujps", "grop", "grops", "gruop", "gruops")
private val groupQuestions = setOf(
    "my group", "my groups", "what can i do with groups", "what can groups do",
    "how do groups work", "how do i use groups", "how do i create a group", "how do i join a group",
    "what groups am i in", "which groups am i in", "what groups do i have", "what are my groups",
    "which groups can you see", "what groups can you see",
)
private val groupPrefixes = listOf(
    "can you see ", "do you see ", "can you find ", "can you access ", "can you show me ",
    "show me ", "show ", "list ", "find ", "where is ", "where are ",
)
private val groupAskedLeadIns = listOf(
    "i just asked if ", "i asked if ", "i just asked whether ", "i asked whether ",
)
private val groupAskedPrefixes = listOf(
    "can see ", "could see ", "see ", "can find ", "could find ", "can access ", "could access ",
)
private val channels = listOf("whatsapp", "whats app", "telegram", "signal", "facebook", "messenger",
    "slack", "discord", "teams", "email", "messages", "group chat", "imessage", "wechat")

private fun asksAboutGroups(key: String): Boolean {
    val words = key.removePrefix("please ").replace("sovra ", "")
    if (channels.any { it in words }) return false
    if (words in groupWords || words in groupQuestions) return true
    val asked = groupAskedLeadIns.firstOrNull { words.startsWith(it) }
    val remainder = if (asked != null) {
        val body = words.removePrefix(asked).removePrefix("you ").removePrefix("it ")
        val prefix = groupAskedPrefixes.firstOrNull { body.startsWith(it) } ?: return false
        body.removePrefix(prefix)
    } else {
        val prefix = groupPrefixes.firstOrNull { words.startsWith(it) } ?: return false
        words.removePrefix(prefix)
    }
    val subject = listOf("all ", "a ", "the ", "my ", "our ", "any ", "new ")
        .fold(remainder) { text, article -> text.removePrefix(article) }
    if (subject in listOf("group", "groups", "groups here", "groups on this computer")) return true
    if (!subject.startsWith("group ") && !subject.startsWith("groups ")) return false
    val detail = subject.substringAfter(" ").removePrefix("that ").replace("i just ", "i ")
    return listOf("i created", "i creat", "i made", "i joined", "i started", "called", "named")
        .any { detail == it || detail.startsWith("$it ") }
}

/** Whole phrases and bare `/<skill>` commands. Commands with arguments or paths belong to chat. */
fun skillHelpName(draft: String, skills: List<Skill>): String? {
    if (draft.length > 512 || '\n' in draft.trim()) return null
    val text = draft.trim().lowercase().trimEnd('?', '.', '!').replace(spaces, " ")
    val key = when {
        text.startsWith("/help ") || text.startsWith("help ") ->
            text.substringAfter(' ').removePrefix("with ").removePrefix("/")
        text.endsWith(" help") -> text.removeSuffix(" help").removePrefix("/")
        text.startsWith("/") -> {
            val bare = draft.trim().lowercase()
            if (!bareCommand.matches(bare)) return null
            bare.removePrefix("/")
        }
        else -> text
    }
    if (asksAboutGroups(key)) return "groups"
    if (key.isBlank()) return null
    return skills.firstOrNull { it.name == key }?.name
        ?: skills.firstOrNull { key in it.aliases || it.title.equals(key, ignoreCase = true) }?.name
}

/** Keep all slash arguments editable and resolve cross-skill examples against the enabled catalogue. */
data class SkillDraft(val skill: Skill?, val text: String)

fun skillDraft(example: String, skills: List<Skill>): SkillDraft {
    if (example.startsWith('/')) {
        val name = example.substringBefore(" ").removePrefix("/")
        val skill = skills.firstOrNull { it.name == name || name in it.aliases }
        if (skill != null) return SkillDraft(skill, example.substringAfter(" ", ""))
    }
    return SkillDraft(null, example)
}

/** Skills that arm the composer chip and wait for the person's own words (or Send). */
fun Skill.takesSkillInput(): Boolean =
    !placeholder.isNullOrBlank() || !desktopAction || hint.isNotEmpty()

/** Pure no-input desktop screen actions that run `/<name>` directly when "Use skill" is tapped. */
fun Skill.opensDesktopDirectly(): Boolean =
    desktopAction && placeholder.isNullOrBlank() && hint.isEmpty() && name != "groups"

/** True when a capability draft opens a desktop screen or sub-page directly without extra text. */
fun opensCapabilityDirectly(draft: String, skills: List<Skill>): Boolean {
    val trimmed = draft.trim()
    if (!trimmed.startsWith('/')) return false
    val target = skillDraft(trimmed, skills).skill ?: return false
    return target.desktopAction && !target.needsText()
}

/** The paired computer can disable the destination of a related capability independently. */
fun Skill.availableCapabilities(skills: List<Skill>): List<SkillCapability> =
    capabilities.filter { !it.draft.startsWith('/') || skillDraft(it.draft, skills).skill != null }

/** Enabled sub-pages for skill help, excluding bare `/groups` which has its own Open Groups action. */
fun Skill.visibleCapabilities(skills: List<Skill>): List<SkillCapability> =
    availableCapabilities(skills).filterNot { name == "groups" && it.draft.trim() == "/groups" }

/** The paired computer can disable the destination of a related example independently. */
fun Skill.availableExamples(skills: List<Skill>): List<String> {
    val drafts = if (name == "groups") (listOf("/groups") + examples).distinct() else examples
    return drafts.filter { !it.startsWith('/') || skillDraft(it, skills).skill != null }
}

/**
 * Older computers sent no `capabilities` or `highlights` for Sovra Groups.
 * Ordinary single-purpose skills never fall back to rendering `examples` as buttons.
 */
fun Skill.legacyGroupExamples(skills: List<Skill>): List<String> {
    if (name != "groups" || capabilities.isNotEmpty() || highlights.isNotEmpty()) return emptyList()
    return availableExamples(skills).filter { it.trim() != "/groups" }
}

fun exampleLabel(draft: String, skills: List<Skill>): String {
    val choice = skillDraft(draft, skills)
    val target = choice.skill ?: return draft
    return when {
        choice.text.isEmpty() -> if (target.name == "groups") "Open Groups" else target.title
        target.name != "groups" -> choice.text
        else -> when (choice.text) {
            "invite" -> "Invite someone"
            "notes" -> "See shared notes"
            "people" -> "See members and roles"
            "ask" -> "Ask the group"
            "helpers" -> "See shared helpers, skills and schedules"
            "borrow-ai" -> "Borrow an AI"
            "departments" -> "Smaller circles"
            "history" -> "See sharing history"
            else -> choice.text
        }
    }
}
