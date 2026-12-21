package ai.sovra.remote.protocol

private val spaces = Regex("\\s+")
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
private val channels = listOf("whatsapp", "whats app", "telegram", "signal", "facebook", "messenger",
    "slack", "discord", "teams", "email", "messages", "group chat", "imessage", "wechat")

private fun asksAboutGroups(key: String): Boolean {
    val words = key.removePrefix("please ").replace("sovra ", "")
    if (words in groupWords || words in groupQuestions) return true
    val prefix = groupPrefixes.firstOrNull { words.startsWith(it) } ?: return false
    if (channels.any { it in words }) return false
    val subject = listOf("all ", "a ", "the ", "my ", "our ", "any ", "new ")
        .fold(words.removePrefix(prefix)) { text, article -> text.removePrefix(article) }
    if (subject in listOf("group", "groups", "groups here", "groups on this computer")) return true
    if (!subject.startsWith("group ") && !subject.startsWith("groups ")) return false
    val detail = subject.substringAfter(" ").removePrefix("that ").replace("i just ", "i ")
    return listOf("i created", "i creat", "i made", "i joined", "i started", "called", "named")
        .any { detail == it || detail.startsWith("$it ") }
}

/** Whole phrases only. A command with arguments or a message about a chat app belongs to chat. */
fun skillHelpName(draft: String, skills: List<Skill>): String? {
    if (draft.length > 512 || '\n' in draft.trim()) return null
    val text = draft.trim().lowercase().trimEnd('?', '.', '!').replace(spaces, " ")
    val key = when {
        text.startsWith("/help ") || text.startsWith("help ") ->
            text.substringAfter(' ').removePrefix("with ").removePrefix("/")
        text.endsWith(" help") -> text.removeSuffix(" help").removePrefix("/")
        text.startsWith("/") -> return null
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

/** The paired computer can disable the destination of a related example independently. */
fun Skill.availableExamples(skills: List<Skill>): List<String> {
    val drafts = if (name == "groups") (listOf("/groups") + examples).distinct() else examples
    return drafts.filter { !it.startsWith('/') || skillDraft(it, skills).skill != null }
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
            "helpers" -> "Share a helper"
            "borrow-ai" -> "Use another computer’s AI"
            "departments" -> "Manage departments"
            "history" -> "See sharing history"
            else -> choice.text
        }
    }
}
