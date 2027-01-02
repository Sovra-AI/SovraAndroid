/*
 * What the person wrote for Knowledge and the computer does not have yet: something new to
 * remember, and a correction for each detail they began to correct. It is kept while the app is
 * closed, so that a phone that runs out of power loses a second of typing and no more.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.KnowledgeChange
import ai.sovra.remote.protocol.SavedDetail
import ai.sovra.remote.protocol.detailProblem
import ai.sovra.remote.protocol.flag
import ai.sovra.remote.protocol.numberField
import ai.sovra.remote.protocol.textField
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** How far words that were sent have come. They are never sent a second time but by the person. */
internal enum class Sent {
    No,
    OnItsWay,

    /** No answer came, and what the computer has could not be looked up either. */
    Unsure,

    /** No answer came. What the computer has is being looked up. */
    Looking,

    /** No answer came, and the computer does not have the words. The person sends them again, or writes on. */
    NotThere,
}

/** What became of the detail that is being corrected. */
internal enum class Standing { AsItWas, Changed, Gone }

/**
 * @property of the detail these words correct, as it was read. Null for something new.
 * @property problem why they were not saved.
 * @property compared [of] came to say something else while they were written. Both wordings are shown.
 * @property reading what the computer says now is being read.
 */
internal data class UnsavedWords(
    val of: SavedDetail? = null,
    val text: String = of?.text.orEmpty(),
    val sent: Sent = Sent.No,
    val standing: Standing = Standing.AsItWas,
    val problem: String? = null,
    val compared: Boolean = false,
    val reading: Boolean = false,
) {
    /** Nobody has these words but this phone, as far as it knows. */
    val unsaved get() = sent != Sent.No || (if (of == null) text.isNotBlank() else !sameWords(text, of.text))

    /** What the computer says now stands over these words until they are saved. */
    val compares get() = compared && standing == Standing.AsItWas

    /** On their way, or perhaps arrived: what stands there is what is being decided about. */
    val still get() = sent != Sent.No && sent != Sent.NotThere

    val canSave get() = !still && standing != Standing.Changed && unsaved && detailProblem(text) == null

    /** As they are put away. Whoever takes them up again was not there when the answer came. */
    fun atRest() = copy(sent = if (still) Sent.Unsure else sent, reading = false)

    /** A detail that is gone has nothing to correct. The words can still become a new one. */
    fun change(): KnowledgeChange =
        if (of == null || standing == Standing.Gone) KnowledgeChange.Remember(text) else KnowledgeChange.Correct(of.id, text)
}

/** The same words, whatever a computer does to the spaces between them. */
internal fun sameWords(one: String, other: String) = one.trim().split(SPACES) == other.trim().split(SPACES)
private val SPACES = Regex("\\s+")

/** By the detail they correct, and under [NEW] what is new. */
internal typealias Writing = Map<String, UnsavedWords>
internal const val NEW = ""

/** Where unsaved words are kept while the app is closed. */
internal interface KnowledgeShelf {
    fun read(): Writing
    fun write(unsaved: Writing)
}

internal fun encodeWriting(unsaved: Writing): String = buildJsonObject {
    put("words", JsonArray(unsaved.values.map { words ->
        buildJsonObject {
            words.of?.let {
                put("id", it.id)
                put("was", it.text)
                put("saved", it.saved)
                it.from?.let { from -> put("from", from) }
            }
            put("text", words.text)
            put("unsure", words.still)
            put("standing", words.standing.name)
            put("compared", words.compared)
        }
    }))
}.toString()

/** @return null for anything that is not such a record. */
internal fun decodeWriting(text: String): Writing? = runCatching {
    (Json.parseToJsonElement(text) as JsonObject).let { root ->
        (root["words"] as JsonArray).associate {
            val row = it as JsonObject
            val of = row.textField("id")?.let { id -> SavedDetail(id, row.textField("was")!!, row.numberField("saved")!!, from = row.textField("from")) }
            (of?.id ?: NEW) to UnsavedWords(
                of, row.textField("text")!!, if (row.flag("unsure")!!) Sent.Unsure else Sent.No, Standing.valueOf(row.textField("standing")!!),
                compared = row.flag("compared") == true,
            )
        }
    }
}.getOrNull()
