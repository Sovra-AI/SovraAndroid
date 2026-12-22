package ai.sovra.remote.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Snapshots from the desktop's crates/sovra-core/tests/fixtures/git-operations.json. */
object GitFixtures {
    const val PROJECT = "/projects/garden"
    const val BRANCH = "feature/alerts"

    private val fixtures = Json.parseToJsonElement(
        checkNotNull(javaClass.getResource("/fixtures/git-operations.json")).readText()
    ).jsonObject

    fun report(name: String, id: String? = null): JsonObject {
        val row = fixtures.getValue(name).jsonObject
        return if (id == null) row else JsonObject(row + ("request" to JsonPrimitive(id)))
    }

    fun board(snapshot: JsonObject? = null) = Json.parseToJsonElement("""{
        "agents":[{"id":"alerts","title":"Add alerts","state":"finished","label":"Finished","since_ms":1,
          "project":"garden","project_folder":"$PROJECT","own_copy":true,"worktree":"/projects/alerts","branch":"$BRANCH"}],
        "total":1,"needs_you":0,"working":0,"projects":[{"folder":"$PROJECT","name":"garden","busy":false}],
        "helpers":[{"id":null,"name":"Sovra"}],"git_available":true,"git":${snapshot ?: JsonNull}
    }""").jsonObject
}
