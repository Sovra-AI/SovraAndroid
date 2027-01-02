package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * What Sovra knows, as a computer answers about it. Its own checks are kept apart from what the
 * phone checks itself. All of it is made up.
 */
class KnowledgeComputer(private val rows: Int = 40) {
    class Detail(val id: String, val text: String, val saved: Long, val current: Boolean = true, val from: String? = "About a chat", val before: String? = null)
    class Folder(val id: String, val name: String, val state: String = "read", val words: String = "128 files read", val needsYou: Boolean = false, val problems: List<String> = emptyList())
    class Person(val id: String, val name: String, val initials: String, val ways: List<Pair<String, String>> = emptyList(), val maybeSame: List<String> = emptyList())
    class Link(val id: String, val from: String, val words: String, val to: String, val where: String = "contacts.md")
    class Waiting(val id: String, val sentence: String, val where: String = "contacts.md", val wording: String = sentence)
    class Hit(val group: String, val title: String, val where: String, val words: String, val open: JsonObject? = null)

    /** Oldest first. A correction adds one and keeps the one before it. */
    val details = mutableListOf<Detail>()
    /** What the person said and no saved detail came from. It is opened from a result only. */
    val said = mutableListOf<Detail>()
    val folders = mutableListOf<Folder>()
    val people = mutableListOf<Person>()
    val links = mutableListOf<Link>()
    val waiting = mutableListOf<Waiting>()
    val hits = mutableListOf<Hit>()
    var remembering = true
    var canSwitch = true
    var note: String? = null
    /** It says which version stands today in place of an old one. */
    var namesNow = true
    /** It says which detail came of something new. */
    var namesNew = true
    /** So many questions are handed out at a time. The others follow once these are answered. */
    var mostAsked = 8
    /** The project that the chat behind every detail belongs to. */
    var chatProject: String? = null
    /** So often the place to go on from in a list is gone when it is asked for. */
    var moved = 0
    /** Parts of the home page that cannot be read, and why. */
    val broken = mutableMapOf<String, String>()
    var time = 1_798_700_000_000L

    /** Every question but the changes, in order, and every change that was asked for, done or not. */
    val asked = mutableListOf<JsonObject>()
    val changes = mutableListOf<JsonObject>()
    val done get() = changes.map { it.textField("do") }
    val searched get() = asked.filter { it.textField("kind") == "knowledge_search" }.map { it.textField("query") }

    fun detail(id: String, text: String, from: String? = "About a chat") {
        details += Detail(id, text, ++time, from = from)
    }

    /** Somebody removes a detail on the computer itself. Nothing is deleted: it is no longer used. */
    fun remove(id: String) {
        val at = details.indexOfFirst { it.id == id && it.current }
        if (at >= 0) details[at] = details[at].let { Detail(it.id, it.text, it.saved, current = false, it.from, it.before) }
    }

    /** Somebody corrects a detail on the computer itself. */
    fun correct(id: String, text: String): String {
        val at = details.indexOfFirst { it.id == id && it.current }
        check(at >= 0) { "No such detail: $id" }
        val old = details[at]
        details[at] = Detail(old.id, old.text, old.saved, current = false, old.from, old.before)
        val next = "$id+"
        details += Detail(next, text, ++time, from = old.from, before = old.id)
        return next
    }

    fun answer(query: JsonObject): JsonObject? {
        val kind = query.textField("kind")
        if (kind == "knowledge_change") {
            val change = checkNotNull(query["change"]).jsonObject
            changes += change
            return change(change)
        }
        if (kind?.startsWith("knowledge") != true) return null
        asked += query
        return when (kind) {
            "knowledge" -> home()
            "knowledge_list" -> list(query)
            "knowledge_item" -> item(query)
            "knowledge_search" -> buildJsonObject {
                val words = checkNotNull(query.textField("query"))
                put("query", words)
                put("items", JsonArray(hits.mapNotNull(::asItIsNow).filter { words.lowercase() in "${it.title} ${it.words}".lowercase() }.take(40).map(::hit)))
                put("note", note?.let(::JsonPrimitive) ?: JsonNull)
            }
            else -> null
        }
    }

    private fun current() = details.filter { it.current }.sortedByDescending { it.saved }
    private fun last(it: Detail) = generateSequence(it) { old -> details.firstOrNull { next -> next.before == old.id } }.last()

    /** A detail is found by what it says today. One that is no longer used is not found. */
    private fun asItIsNow(hit: Hit): Hit? {
        val detail = hit.open?.takeIf { it.textField("part") == "about_you" }?.let { open -> details.firstOrNull { it.id == open.textField("id") } } ?: return hit
        val now = last(detail).takeIf { it.current } ?: return null
        return Hit(hit.group, now.text, hit.where, now.text, buildJsonObject { put("part", "about_you"); put("id", now.id) })
    }
    private fun refuse(words: String): Nothing = throw FakeDesktop.Refusal("invalid_request", words)
    private fun stale(): Nothing = throw FakeDesktop.Refusal("stale_observation", "This detail changed.")

    private fun home() = buildJsonObject {
        put("remembering", buildJsonObject {
            put("on", remembering); put("can_change", canSwitch)
            put("words", if (remembering) "Ready to remember useful details." else "Sovra does not remember anything from your chats.")
        })
        put("waiting", minOf(waiting.size, mostAsked))
        fun part(key: String, items: List<JsonElement>, most: Int) = put(key, broken[key]?.let { why -> buildJsonObject { put("problem", why) } } ?: buildJsonObject {
            put("total", items.size)
            if (most > 0) put("items", JsonArray(items.take(most)))
        })
        part("about_you", current().map(::detail), 3)
        part("folders", folders.sortedByDescending { it.needsYou }.map(::folder), 3)
        part("people", people.map(::person), 6)
        part("links", links.map(::link), 0)
    }

    private fun list(query: JsonObject): JsonObject {
        val part = checkNotNull(query.textField("part"))
        val words = query.textField("query").orEmpty().lowercase()
        val all = when (part) {
            "about_you" -> (if (query.flag("past") == true) details.sortedByDescending { it.saved } else current()).filter { words in it.text.lowercase() }.map(::detail)
            "folders" -> folders.filter { words in it.name.lowercase() }.map(::folder)
            "people" -> people.filter { words in it.name.lowercase() }.map(::person)
            "links" -> links.filter { words in "${it.from} ${it.words} ${it.to}".lowercase() }.map(::link)
            "waiting" -> waiting.take(mostAsked).map { buildJsonObject { put("id", it.id); put("sentence", it.sentence); put("where", it.where); put("wording", it.wording) } }
            else -> refuse("Unknown part.")
        }
        if ("after" in query && moved > 0) {
            moved--
            throw FakeDesktop.Refusal("stale_observation", "This list changed. Read it again.")
        }
        val from = query.textField("after")?.let { it.removePrefix("from ").toIntOrNull() ?: refuse("Unknown place.") } ?: 0
        val next = from + rows
        return buildJsonObject {
            put("part", part)
            put("total", all.size)
            put("items", JsonArray(all.drop(from).take(rows)))
            put("next", if (next < all.size) JsonPrimitive("from $next") else JsonNull)
        }
    }

    private fun item(query: JsonObject): JsonObject {
        val id = checkNotNull(query.textField("id"))
        return when (query.textField("part")) {
            "about_you" -> {
                val it = (details + said).firstOrNull { it.id == id } ?: refuse("That detail is no longer here.")
                JsonObject(detail(it) + buildJsonObject {
                    put("source", buildJsonObject { put("words", "You said: ${it.text}"); put("saved_ms", it.saved) })
                    put("earlier", JsonArray(generateSequence(it) { now -> details.firstOrNull { old -> old.id == now.before } }.drop(1).map(::detail).toList()))
                    put("chat", if (it.from == null) JsonNull else buildJsonObject {
                        put("id", "chat-1"); put("title", "Dinner on Friday"); put("project", chatProject?.let(::JsonPrimitive) ?: JsonNull)
                    })
                    put("can_change", it.current && it !in said)
                    if (namesNow) put("now", last(it).takeIf { last -> last.current && last !== it }?.let { last -> JsonPrimitive(last.id) } ?: JsonNull)
                })
            }
            "folders" -> {
                val it = folders.firstOrNull { it.id == id } ?: refuse("That folder is no longer here.")
                JsonObject(folder(it) + buildJsonObject {
                    put("problems", JsonArray(it.problems.map(::JsonPrimitive))); put("files_read", 128); put("last_read_ms", time)
                })
            }
            "people" -> {
                val it = people.firstOrNull { it.id == id } ?: refuse("That person is no longer here.")
                JsonObject(person(it) + buildJsonObject { put("maybe_same", JsonArray(people.filter { other -> other.id in it.maybeSame }.map(::person))) })
            }
            else -> refuse("Unknown part.")
        }
    }

    private fun change(change: JsonObject): JsonObject {
        fun words(key: String) = checkNotNull(change.textField(key)) { "$key is missing in $change" }
        fun answer(message: String, id: String? = null) = buildJsonObject {
            put("ok", true); put("message", message); put("id", id?.let(::JsonPrimitive) ?: JsonNull)
        }
        fun read(state: String): JsonObject {
            val at = folders.indexOfFirst { it.id == words("id") }.takeIf { it >= 0 } ?: refuse("That folder is no longer here.")
            folders[at] = folders[at].let { Folder(it.id, it.name, state, if (state == "reading") "Reading now" else it.words) }
            return answer(if (state == "reading") "Reading ${folders[at].name} again." else "Stopped reading ${folders[at].name}.")
        }
        return when (val what = words("do")) {
            "remember" -> {
                val id = "d${details.size + 1}"
                detail(id, words("text"), from = null)
                answer("Saved.", id.takeIf { namesNew })
            }
            "correct" -> {
                if (details.none { it.id == words("id") && it.current }) stale()
                answer("Saved as a new version.", correct(words("id"), words("text")))
            }
            "remove" -> {
                remove(words("id"))
                answer("Sovra no longer uses this. The words and the chat stay on your computer.")
            }
            "remembering" -> {
                remembering = checkNotNull(change.flag("on"))
                answer(if (remembering) "Sovra remembers things from your chats." else "Sovra no longer remembers things from your chats.")
            }
            "decide" -> {
                val one = waiting.firstOrNull { it.id == words("id") }
                waiting.remove(one)
                if (one != null && change.flag("yes") == true) detail("from-${one.id}", one.sentence)
                answer(if (change.flag("yes") == true) "Saved." else "Left out.")
            }
            "read_again" -> read("reading")
            "stop_reading" -> read("stopped")
            else -> refuse("Unknown change: $what")
        }
    }

    private fun detail(it: Detail) = buildJsonObject {
        put("id", it.id); put("text", it.text); put("saved_ms", it.saved); put("current", it.current); put("from", it.from?.let(::JsonPrimitive) ?: JsonNull)
    }

    private fun folder(it: Folder) = buildJsonObject {
        put("id", it.id); put("name", it.name); put("place", "/home/me/${it.name}"); put("state", it.state); put("words", it.words)
        put("needs_you", it.needsYou); put("keeps_up", true)
    }

    private fun person(it: Person) = buildJsonObject {
        put("id", it.id); put("name", it.name); put("initials", it.initials)
        put("ways", JsonArray(it.ways.map { (kind, label) -> buildJsonObject { put("kind", kind); put("label", label) } }))
    }

    private fun link(it: Link) = buildJsonObject {
        put("id", it.id); put("from", it.from); put("words", it.words); put("to", it.to); put("where", it.where)
    }

    private fun hit(it: Hit) = buildJsonObject {
        put("group", it.group); put("title", it.title); put("where", it.where); put("words", it.words); put("open", it.open ?: JsonNull)
    }

    companion object {
        /** A computer that has a little of everything. */
        fun lived() = KnowledgeComputer().apply {
            detail("tea", "Drinks tea without milk")
            detail("sister", "Your sister Mia was born on 4 May")
            detail("car", "The car is serviced in March")
            detail("dentist", "The dentist is Dr Lowe")
            folders += Folder("recipes", "Recipes")
            folders += Folder("receipts", "Receipts", "reading", "63 of 180 files read")
            folders += Folder("letters", "Letters", "failed", "2 files could not be read", needsYou = true, problems = listOf("scan-4.pdf has no words in it."))
            people += Person("mia", "Mia Ito", "MI", listOf("whatsapp" to "+44 20 7946 0000"), maybeSame = listOf("mia-work"))
            people += Person("mia-work", "Mia I.", "MI", listOf("email" to "mia@example.org"))
            people += Person("sam", "Sam Okoro", "SO")
            links += Link("l1", "Mia", "works at", "The Print Room")
            links += Link("l2", "Sam", "lives in", "Leeds")
            waiting += Waiting("w1", "Mia works at The Print Room", wording = "Mia started at The Print Room last week.")
            waiting += Waiting("w2", "Sam moved to Leeds")
            fun at(part: String, id: String) = buildJsonObject { put("part", part); put("id", id) }
            hits += Hit("about_you", "Your sister Mia was born on 4 May", "About you", "Your sister Mia was born on 4 May", at("about_you", "sister"))
            hits += Hit("people", "Mia Ito", "People", "+44 20 7946 0000", at("people", "mia"))
            hits += Hit("files", "contacts.md", "Recipes", "Mia started at The Print Room last week.", at("folders", "recipes"))
            hits += Hit("projects", "Kitchen", "Project", "Ask Mia about the tiles", buildJsonObject { put("project", "kitchen"); put("project_name", "Kitchen") })
            hits += Hit("saved_work", "Birthday plan", "Saved work", "A plan for Mia’s birthday", buildJsonObject { put("saved_work", "plan-1"); put("updated_at_ms", 1_798_000_000_000L) })
            hits += Hit("files", "mia-letter.txt", "A folder that is no longer read", "Dear Mia,")
        }
    }
}
