/*
 * What Sovra knows, asked and changed over `data`: the home page, the long lists behind it, one
 * opened thing, one search for everything, and the changes a phone may make. The desktop's
 * fixtures decide the names. What a phone may not do has no message here.
 */
package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val KNOWLEDGE_UNSUPPORTED = "Update Sovra on your computer to see Knowledge here."

/** One text a phone sends: what it remembers, or what a detail should say. */
internal const val MAX_DETAIL_BYTES = 2048
internal const val MAX_KNOWLEDGE_QUERY = 200
internal const val MAX_KNOWLEDGE_ROWS = 40
private const val MAX_KNOWLEDGE_ID_BYTES = 1024
private const val MAX_CURSOR_BYTES = 4096

internal enum class KnowledgePart(val wire: String) {
    AboutYou("about_you"), Folders("folders"), People("people"), Links("links"), Waiting("waiting");

    /** One of its things can be opened by itself. */
    val opens get() = this == AboutYou || this == Folders || this == People
}

/** One line of any of the lists. */
internal sealed interface KnowledgeRow {
    val id: String
}

/** @property current false for an earlier version, and for a detail that was removed. */
internal data class SavedDetail(
    override val id: String, val text: String, val saved: Long, val current: Boolean = true, val from: String? = null,
) : KnowledgeRow

internal enum class FolderState(val wire: String) {
    Read("read"), Reading("reading"), Waiting("waiting"), Paused("paused"), Stopped("stopped"), Failed("failed"),
}

/**
 * @property state null for one a newer computer has added. Its [words] say what is going on.
 * @property keepsUp Sovra reads what changes in it by itself.
 */
internal data class KnownFolder(
    override val id: String, val name: String, val place: String, val state: FolderState?, val words: String,
    val needsYou: Boolean, val keepsUp: Boolean,
) : KnowledgeRow {
    /** Reading goes on or is about to, so it can be stopped. Otherwise the folder can be read again. */
    val beingRead get() = state == FolderState.Reading || state == FolderState.Waiting
}

internal data class Way(val kind: String, val label: String)

internal data class KnownPerson(
    override val id: String, val name: String, val initials: String, val ways: List<Way>,
) : KnowledgeRow

/** How one thing goes together with another, and where that was read. */
internal data class KnownLink(
    override val id: String, val from: String, val words: String, val to: String, val where: String,
) : KnowledgeRow

/** Something Sovra noticed and has not kept. Only the person's yes does that. */
internal data class WaitingDetail(
    override val id: String, val sentence: String, val where: String, val wording: String,
) : KnowledgeRow

/**
 * One part of the home page.
 *
 * @property total null when the computer does not know it. That is not none.
 * @property problem why it could not be read. The other parts are there all the same.
 */
internal data class KnowledgePeek<out T : KnowledgeRow>(
    val total: Long? = null, val items: List<T> = emptyList(), val problem: String? = null,
) {
    /** It was read and nothing is in it. */
    val empty get() = problem == null && items.isEmpty() && (total ?: 0L) == 0L
}

internal data class Remembering(val on: Boolean, val canChange: Boolean, val words: String)

internal data class KnowledgeHome(
    val remembering: Remembering?,
    val waiting: Long?,
    val aboutYou: KnowledgePeek<SavedDetail>,
    val folders: KnowledgePeek<KnownFolder>,
    val people: KnowledgePeek<KnownPerson>,
    val links: KnowledgePeek<KnownLink>,
)

internal data class KnowledgePage(
    val part: KnowledgePart, val total: Long?, val items: List<KnowledgeRow>, val next: String?,
)

/** One opened thing, with everything there is about it. */
internal sealed interface KnowledgeItem {
    val row: KnowledgeRow
}

internal data class DetailSource(val words: String, val saved: Long)

/** @property project the project that the chat belongs to. Null for any other chat, and from a computer that does not say it. */
internal data class DetailChat(val id: String, val title: String, val project: String? = null)

/**
 * @property now the version that stands today, when this one was corrected since. Null for one that
 *   still stands, for one that was removed, and from a computer that does not say it.
 */
internal data class OpenDetail(
    override val row: SavedDetail,
    val source: DetailSource?,
    val earlier: List<SavedDetail>,
    val chat: DetailChat?,
    val canChange: Boolean,
    val now: String? = null,
) : KnowledgeItem

internal data class OpenFolder(
    override val row: KnownFolder, val problems: List<String>, val filesRead: Long?, val lastRead: Long?,
) : KnowledgeItem

internal data class OpenPerson(override val row: KnownPerson, val maybeSame: List<KnownPerson>) : KnowledgeItem

internal enum class HitGroup(val wire: String) {
    AboutYou("about_you"), Files("files"), People("people"), Projects("projects"), SavedWork("saved_work"),
}

/** Where a result leads. */
internal sealed interface HitTarget {
    /** @property name null when the computer does not say it. The result may be a task or a meeting in the project. */
    data class Project(val id: String, val name: String? = null) : HitTarget
    data class SavedWork(val id: String, val updated: Long) : HitTarget
}

/** One thing that can be opened by itself. */
internal data class KnowledgeRef(val part: KnowledgePart, val id: String) : HitTarget

internal data class KnowledgeHit(val group: HitGroup, val title: String, val where: String, val words: String, val open: HitTarget?)

/** @property note what the computer could not look through, in its own words. */
internal data class KnowledgeFound(val query: String, val items: List<KnowledgeHit>, val note: String?)

internal sealed interface KnowledgeChange {
    data class Remember(val text: String) : KnowledgeChange
    data class Correct(val id: String, val text: String) : KnowledgeChange
    data class Remove(val id: String) : KnowledgeChange
    data class SetRemembering(val on: Boolean) : KnowledgeChange
    data class Decide(val id: String, val yes: Boolean) : KnowledgeChange
    data class ReadAgain(val id: String) : KnowledgeChange
    data class StopReading(val id: String) : KnowledgeChange

    /** Doing it a second time would leave something twice: nobody but the person sends it again. */
    val addsWords get() = this is Remember || this is Correct

    fun problem(): String? {
        val (id, text) = when (this) {
            is Remember -> null to text
            is Correct -> id to text
            is Remove -> id to null
            is Decide -> id to null
            is ReadAgain -> id to null
            is StopReading -> id to null
            is SetRemembering -> null to null
        }
        return when {
            id != null && !knowledgeId(id) -> "Open it again and try once more."
            text != null -> detailProblem(text)
            else -> null
        }
    }

    fun json() = buildJsonObject {
        when (this@KnowledgeChange) {
            is Remember -> { put("do", "remember"); put("text", text.trim()) }
            is Correct -> { put("do", "correct"); put("id", id); put("text", text.trim()) }
            is Remove -> { put("do", "remove"); put("id", id) }
            is SetRemembering -> { put("do", "remembering"); put("on", on) }
            is Decide -> { put("do", "decide"); put("id", id); put("yes", yes) }
            is ReadAgain -> { put("do", "read_again"); put("id", id) }
            is StopReading -> { put("do", "stop_reading"); put("id", id) }
        }
    }
}

/** @property id the new version of a corrected detail. */
internal data class KnowledgeChanged(val message: String, val id: String?)

/** Why these words cannot be saved as they are. Null when they can. */
internal fun detailProblem(text: String): String? = when {
    text.isBlank() -> "Write something first."
    utf8Length(text.trim()) > MAX_DETAIL_BYTES -> "That is too long for one detail. Shorten it, or save it as two."
    else -> null
}

// ---- What is asked ----

/** The words as they are sent: no ends, no line breaks, and not more than a computer reads. */
internal fun knowledgeWords(typed: String): String {
    val line = typed.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim()
    if (line.codePointCount(0, line.length) <= MAX_KNOWLEDGE_QUERY) return line
    return line.substring(0, line.offsetByCodePoints(0, MAX_KNOWLEDGE_QUERY)).trim()
}

internal fun knowledgeQuery() = buildJsonObject { put("kind", "knowledge") }

/** @param past also what was corrected and removed. Only [KnowledgePart.AboutYou] has that. */
internal data class KnowledgeListQuery(
    val part: KnowledgePart, val words: String = "", val after: String? = null, val past: Boolean = false,
) {
    fun json() = buildJsonObject {
        put("kind", "knowledge_list")
        put("part", part.wire)
        if (words.isNotEmpty()) put("query", words)
        after?.let { put("after", it) }
        if (past && part == KnowledgePart.AboutYou) put("past", true)
    }
}

internal fun knowledgeItemQuery(ref: KnowledgeRef) = buildJsonObject {
    put("kind", "knowledge_item")
    put("part", ref.part.wire)
    put("id", ref.id)
}

internal fun knowledgeSearchQuery(words: String) = buildJsonObject {
    put("kind", "knowledge_search")
    put("query", words)
}

internal fun knowledgeChangeQuery(change: KnowledgeChange) = buildJsonObject {
    put("kind", "knowledge_change")
    put("change", change.json())
}

// ---- What is answered ----

/** An id is the computer's own business. It only has to be one that can be sent back. */
internal fun knowledgeId(id: String) = id.isNotEmpty() && utf8Length(id) <= MAX_KNOWLEDGE_ID_BYTES && id.none(Char::isISOControl)

/** The person said it, and no saved detail stands for it. Only the computer's results lead there. */
internal val SavedDetail.onlySaid get() = onlySaid(id)
internal fun onlySaid(id: String) = id.startsWith("said:")

private fun JsonObject.knownId() = textField("id")?.takeIf(::knowledgeId)
private fun JsonObject.sentence(key: String) = textField(key)?.takeIf(String::isNotBlank)
private fun JsonObject.isNull(key: String) = get(key).let { it == null || it == JsonNull }

/** A count, which the computer may not know. [Count.ok] is false for anything that is not one. */
private class Count(val ok: Boolean, val value: Long?)

private fun JsonObject.count(key: String): Count {
    if (isNull(key)) return Count(true, null)
    val number = numberField(key)?.takeIf { it >= 0 }
    return Count(number != null, number)
}

private fun <T> JsonArray.allOf(read: (JsonObject) -> T?): List<T>? = map { read(it as? JsonObject ?: return null) ?: return null }
private fun JsonObject.rows(key: String) = get(key) as? JsonArray

private fun detail(row: JsonObject): SavedDetail? = SavedDetail(
    row.knownId() ?: return null, row.sentence("text") ?: return null, row.numberField("saved_ms") ?: return null,
    row.flag("current") ?: return null, row.sentence("from"),
)

private fun folder(row: JsonObject): KnownFolder? {
    val state = row.textField("state") ?: return null
    return KnownFolder(
        row.knownId() ?: return null, row.sentence("name") ?: return null, row.textField("place") ?: return null,
        FolderState.entries.find { it.wire == state }, row.textField("words") ?: return null,
        row.flag("needs_you") ?: return null, row.flag("keeps_up") ?: return null,
    )
}

private fun person(row: JsonObject): KnownPerson? = KnownPerson(
    row.knownId() ?: return null, row.sentence("name") ?: return null, row.textField("initials") ?: return null,
    row.rows("ways")?.allOf { way -> Way(way.textField("kind") ?: return@allOf null, way.sentence("label") ?: return@allOf null) } ?: return null,
)

private fun link(row: JsonObject): KnownLink? = KnownLink(
    row.knownId() ?: return null, row.sentence("from") ?: return null, row.sentence("words") ?: return null,
    row.sentence("to") ?: return null, row.textField("where") ?: return null,
)

private fun waiting(row: JsonObject): WaitingDetail? = WaitingDetail(
    row.knownId() ?: return null, row.sentence("sentence") ?: return null, row.textField("where") ?: return null,
    row.textField("wording") ?: return null,
)

private fun KnowledgePart.reader(): (JsonObject) -> KnowledgeRow? = when (this) {
    KnowledgePart.AboutYou -> ::detail
    KnowledgePart.Folders -> ::folder
    KnowledgePart.People -> ::person
    KnowledgePart.Links -> ::link
    KnowledgePart.Waiting -> ::waiting
}

private const val PART_UNREADABLE = "Couldn’t read this part."

/** One part that cannot be read never takes the others with it. */
private fun <T : KnowledgeRow> JsonObject.peek(key: String, most: Int, read: (JsonObject) -> T?): KnowledgePeek<T> {
    val part = get(key) as? JsonObject ?: return KnowledgePeek(problem = PART_UNREADABLE)
    part.sentence("problem")?.let { return KnowledgePeek(problem = it) }
    val total = part.count("total")
    val items = if (part.isNull("items")) emptyList() else part.rows("items")?.allOf(read)
    if (!total.ok || items == null || items.distinctBy { it.id }.size != items.size) return KnowledgePeek(problem = PART_UNREADABLE)
    return KnowledgePeek(total.value, items.take(most))
}

internal fun parseKnowledgeHome(value: JsonElement): KnowledgeHome? {
    val root = value as? JsonObject ?: return null
    // What is no home page at all. A part of one may be missing.
    if (listOf("about_you", "folders", "people", "links").none { it in root }) return null
    val switch = root["remembering"] as? JsonObject
    val remembering = switch?.let {
        Remembering(it.flag("on") ?: return@let null, it.flag("can_change") ?: return@let null, it.textField("words").orEmpty())
    }
    return KnowledgeHome(
        remembering, root.count("waiting").value,
        root.peek("about_you", 3, ::detail), root.peek("folders", 3, ::folder),
        root.peek("people", 6, ::person), root.peek("links", 0, ::link),
    )
}

internal fun parseKnowledgePage(value: JsonElement, request: KnowledgeListQuery): KnowledgePage? {
    val root = value as? JsonObject ?: return null
    if (root.textField("part") != request.part.wire) return null
    val rows = root.rows("items")?.takeIf { it.size <= MAX_KNOWLEDGE_ROWS } ?: return null
    val items = rows.allOf(request.part.reader()) ?: return null
    if (items.distinctBy { it.id }.size != items.size) return null
    val total = root.count("total").takeIf { it.ok } ?: return null
    val next = if (root.isNull("next")) null
    // The same place again would be read for ever.
    else root.textField("next")?.takeIf { it.isNotEmpty() && utf8Length(it) <= MAX_CURSOR_BYTES && it != request.after } ?: return null
    return KnowledgePage(request.part, total.value, items, next)
}

/** A detail may answer with the version that took its place. Of anything else only the one that was asked for is right. */
internal fun parseKnowledgeItem(value: JsonElement, ref: KnowledgeRef): KnowledgeItem? {
    val root = value as? JsonObject ?: return null
    val item: KnowledgeItem = when (ref.part) {
        KnowledgePart.AboutYou -> OpenDetail(
            detail(root) ?: return null,
            source = if (root.isNull("source")) null else {
                val row = root["source"] as? JsonObject ?: return null
                DetailSource(row.textField("words") ?: return null, row.numberField("saved_ms") ?: return null)
            },
            earlier = root.rows("earlier")?.allOf(::detail) ?: return null,
            chat = if (root.isNull("chat")) null else {
                val row = root["chat"] as? JsonObject ?: return null
                DetailChat(
                    row.knownId() ?: return null, row.textField("title") ?: return null,
                    project = if (row.isNull("project")) null else row.textField("project")?.takeIf(::validProjectId) ?: return null,
                )
            },
            canChange = root.flag("can_change") ?: return null,
            now = if (root.isNull("now")) null else root.textField("now")?.takeIf(::knowledgeId) ?: return null,
        )
        KnowledgePart.Folders -> {
            val files = root.count("files_read").takeIf { it.ok } ?: return null
            val last = root.count("last_read_ms").takeIf { it.ok } ?: return null
            val problems = root.rows("problems")?.map { (it as? JsonPrimitive)?.takeIf { text -> text.isString }?.content ?: return null }
            OpenFolder(folder(root) ?: return null, problems ?: return null, files.value, last.value)
        }
        KnowledgePart.People -> OpenPerson(person(root) ?: return null, root.rows("maybe_same")?.allOf(::person) ?: return null)
        KnowledgePart.Links, KnowledgePart.Waiting -> return null
    }
    return item.takeIf { it.row.id == ref.id || ref.part == KnowledgePart.AboutYou }
}

private fun target(value: JsonElement?): Pair<Boolean, HitTarget?> {
    if (value == null || value == JsonNull) return true to null
    val row = value as? JsonObject ?: return false to null
    val target = when {
        "part" in row -> {
            val part = KnowledgePart.entries.find { it.wire == row.textField("part") && it.opens }
            val id = row.knownId()
            if (part == null || id == null) null else KnowledgeRef(part, id)
        }
        "project" in row -> row.textField("project")?.takeIf(::validProjectId)?.let { id ->
            HitTarget.Project(id, row.textField("project_name")?.trim()?.takeIf(String::isNotEmpty))
        }
        "saved_work" in row -> row.textField("saved_work")?.takeIf(::isValidId)?.let { id ->
            row.numberField("updated_at_ms")?.let { HitTarget.SavedWork(id, it) }
        }
        // A newer computer leads somewhere this app does not know. The wording is there all the same.
        else -> return true to null
    }
    return (target != null) to target
}

private fun hit(row: JsonObject): KnowledgeHit? {
    val group = HitGroup.entries.find { it.wire == row.textField("group") } ?: return null
    val (readable, open) = target(row["open"])
    if (!readable) return null
    return KnowledgeHit(group, row.textField("title") ?: return null, row.textField("where") ?: return null, row.textField("words") ?: return null, open)
}

/** @param words what was asked. An answer about other words is none. */
internal fun parseKnowledgeFound(value: JsonElement, words: String): KnowledgeFound? {
    val root = value as? JsonObject ?: return null
    if (root.textField("query")?.trim() != words) return null
    val rows = root.rows("items")?.takeIf { it.size <= MAX_KNOWLEDGE_ROWS } ?: return null
    return KnowledgeFound(words, rows.allOf(::hit) ?: return null, root.sentence("note"))
}

/** @return null for an answer that confirms nothing. */
internal fun parseKnowledgeChanged(value: JsonElement): KnowledgeChanged? {
    val root = value as? JsonObject ?: return null
    if (root.flag("ok") != true) return null
    return KnowledgeChanged(root.textField("message") ?: return null, if (root.isNull("id")) null else root.knownId() ?: return null)
}
