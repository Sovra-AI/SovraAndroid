package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One private project. Model the desktop's revision checks separately from the phone. */
class MeetingComputer {
    var revision = 0L
    var id = ""
    var title = ""
    var notes = ""
    val actions = mutableListOf<String>()
    val writes = mutableListOf<JsonObject>()

    fun answer(query: JsonObject): JsonObject? {
        val kind = query.textField("kind")
        if (kind == "meeting_projects") return buildJsonObject {
            put("projects", buildJsonArray {
                add(buildJsonObject {
                    put("id", "kitchen")
                    put("name", "Kitchen")
                    put("meeting_count", if (revision == 0L) 0 else 1)
                })
            })
        }
        if (query.textField("project") != "kitchen") return null
        if (kind == "meetings") return buildJsonObject {
            put("project", "kitchen")
            put("name", "Kitchen")
            put("meetings", buildJsonArray { if (revision > 0) add(summary()) })
        }
        if (kind !in listOf("meeting", "save_meeting")) return null
        val previous = actions.size
        if (kind == "save_meeting") {
            writes += query
            if (revision != query.numberField("revision")) return null
            if (revision == 0L) id = checkNotNull(query.textField("id"))
            if (id != query.textField("id")) return null
            revision++
            title = checkNotNull(query.textField("title"))
            notes = checkNotNull(query.textField("notes"))
            if (query.flag("add_actions") == true && "Action: Call Malik" in notes && actions.isEmpty()) actions.add("Call Malik")
        }
        if (revision == 0L || query.textField("id") != id) return null
        return buildJsonObject {
            put("project", "kitchen")
            put("meeting", buildJsonObject {
                for ((k, v) in summary()) put(k, v)
                put("notes", notes)
                put("actions", buildJsonArray {
                    for (task in actions) add(buildJsonObject {
                        put("title", task)
                        put("card_id", 1)
                        put("card_title", task)
                        put("column", "to_do")
                        put("archived", false)
                    })
                })
            })
            put("added", actions.size - previous)
        }
    }

    private fun summary() = buildJsonObject {
        put("id", id)
        put("title", title)
        put("revision", revision)
        put("created_at_ms", 1800000000000L)
        put("updated_at_ms", 1800000000000L)
        put("action_count", actions.size)
    }
}
