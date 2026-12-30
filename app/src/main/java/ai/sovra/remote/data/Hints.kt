/*
 * What Sovra says first in an empty chat: one thing it can really do, in its own words, and
 * the start of a message that does it. Pure, so the words and the order are tested without a
 * screen. The iPhone app has the same hints in the same order; change both together.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.Skill

/** One thing Sovra can do that a person may not know of. In the order they are said. */
enum class Hint(
    /** What Sovra says. */
    val says: String,
    /**
     * What **Try it** puts in the message box. Never sent for the person: most end with a
     * space, where their own words go on.
     */
    val draft: String,
    /** The skill on the computer that does it, by the name the desktop's tips use. Null for what any chat can do. */
    val skill: String?,
) {
    Letter("Take a photo of a letter and I’ll tell you what it says in plain words.", "Explain this letter in plain words: ", "read-files"),
    Quotes("Give me a few quotes and I’ll read them all, then put them side by side.", "Compare these quotes in a table: ", "table"),
    Research("Ask a hard question. I’ll look into it and bring back a report with its sources.", "Research this and show me your sources: ", "deep-research"),
    Remember("Tell me something once, like a birthday, and I’ll remember it.", "Remember that ", "knowledge"),
    Write("I can write the letter you keep putting off. Tell me who it’s to and what you want.", "Write a polite letter to ", "document-author"),
    Schedule("I can do a job on my own every week, at a time you choose.", "Every Monday at 9, remind me to ", "scheduler"),
    Message("Once WhatsApp or Telegram is linked, I can text someone for you at a set time.", "Every Sunday at 10, text Mum good morning", "communications"),
    Budget("Tell me what comes in and what goes out, and I’ll lay out your month.", "Make a simple monthly budget from this: ", "spreadsheet"),
    Order("Too much on? Tell me everything and I’ll put it in order.", "Put these in order for tomorrow: ", "todos"),
    Website("Describe a website and I’ll build it.", "Build a website for ", "coding"),
    Differences("Got two contracts? I’ll list every difference between them.", "List every difference between these two documents: ", "document-reader"),
    Explain("Stuck on something? I’ll explain it simply, as if it’s new to you.", "Explain this to me simply, like I'm new to it: ", null),
}

/** A quiet way to begin, under what Sovra says. Like a hint it only fills the message box. */
enum class Starter(val label: String, val draft: String) {
    Week("Plan my week", "Help me plan my week. Here's what I need to get done: "),
    Email("Write an email", "Help me write a short, friendly email about "),
    Document("Sum up a document", "Summarize this in a few bullet points: "),
}

/**
 * The hints that work with this computer. An older one takes no photos from the phone, and a
 * hint that cannot be followed is never said.
 *
 * @param skillsOn every skill that is switched on there, so one that is missing is off. Null
 *   while that is not known: then nothing is left out for it.
 */
fun hintsFor(takesPhotos: Boolean, skillsOn: List<Skill>?): List<Hint> = Hint.entries.filter { hint ->
    (takesPhotos || hint != Hint.Letter) &&
        (hint.skill == null || skillsOn == null || skillsOn.any { it.name == hint.skill || hint.skill in it.aliases })
}

/** The one after [last], round again after the last one, so none is said twice before all were. Null when none may be said. */
fun hintAfter(last: Hint?, offered: List<Hint>): Hint? {
    val from = last?.ordinal ?: -1
    return offered.firstOrNull { it.ordinal > from } ?: offered.firstOrNull()
}

/** The hint that was said last, and the empty chat it was said in. */
data class SaidHint(val hint: Hint, val chat: String) {
    fun encode() = "${hint.name} $chat"

    companion object {
        /** Null when nothing, or nothing readable, was kept. */
        fun decode(text: String?): SaidHint? {
            val parts = text?.split(' ', limit = 2)?.takeIf { it.size == 2 } ?: return null
            return Hint.entries.firstOrNull { it.name == parts[0] }?.let { SaidHint(it, parts[1]) }
        }
    }
}

/**
 * Which hint an empty chat says. Every new empty chat starts on the next one, also after the
 * app was closed; the same chat keeps its hint until the person asks for another.
 */
class HintTurns(private var last: SaidHint?, private val keep: (SaidHint) -> Unit) {
    fun inChat(chat: String, offered: List<Hint>): Hint? =
        last?.takeIf { it.chat == chat && it.hint in offered }?.hint ?: next(chat, offered)

    fun next(chat: String, offered: List<Hint>): Hint? =
        hintAfter(last?.hint, offered)?.also { hint ->
            SaidHint(hint, chat).let { last = it; keep(it) }
        }
}

/** [hour] on the phone's own clock, 0 to 23. The phone does not know the person's name and never makes one up. */
fun greeting(hour: Int): String = when (hour) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}
