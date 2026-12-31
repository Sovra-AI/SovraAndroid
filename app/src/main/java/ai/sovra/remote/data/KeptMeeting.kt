/*
 * A meeting that is not saved yet, as this phone keeps it for one computer: while the app is
 * closed, and while another computer is chosen. It goes when the person saves or discards it.
 * With a pairing link in it, it is kept only while the app is open.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.Meeting
import ai.sovra.remote.protocol.MeetingDraft
import ai.sovra.remote.protocol.flag
import ai.sovra.remote.protocol.meetingDetail
import ai.sovra.remote.protocol.numberField
import ai.sovra.remote.protocol.textField
import ai.sovra.remote.protocol.toJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Where the notebook of one computer keeps the meeting that is not saved. */
internal interface MeetingShelf {
    fun read(): KeptMeeting?

    /** @param kept null when there is nothing left to keep. */
    fun write(kept: KeptMeeting?)
}

/**
 * @property name what the project is called.
 * @property saved the meeting as the computer sent it last; null when it never had one.
 * @property unsure a save was on its way, or nobody knows how it ended. The person looks it up; it is never sent again by itself.
 * @property error every word is saved, and this is why the cards were not added.
 */
internal data class KeptMeeting(
    val draft: MeetingDraft,
    val name: String? = null,
    val saved: Meeting? = null,
    val unsure: Boolean = false,
    val error: String? = null,
) {
    fun encode(): String = buildJsonObject {
        put("project", draft.project)
        put("id", draft.id)
        put("revision", draft.revision)
        put("title", draft.title)
        put("notes", draft.notes)
        put("add_actions", draft.addActions)
        draft.boardId?.let { put("board", it) }
        put("unsure", unsure)
        name?.let { put("name", it) }
        error?.let { put("error", it) }
        saved?.let { put("saved", it.toJson(draft.project)) }
    }.toString()

    companion object {
        /** Null for what cannot be read, such as something another version of the app wrote. */
        fun decode(text: String): KeptMeeting? {
            val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
            val draft = MeetingDraft(
                root.textField("project") ?: return null, root.textField("id") ?: return null,
                root.numberField("revision") ?: return null,
                root.textField("title") ?: return null, root.textField("notes") ?: return null,
                root.flag("add_actions") ?: return null, root.textField("board"),
            )
            if (!draft.named) return null
            return KeptMeeting(
                draft, root.textField("name"), root["saved"]?.let { meetingDetail(it, draft.project, draft.id) },
                root.flag("unsure") ?: false, root.textField("error"),
            )
        }
    }
}
