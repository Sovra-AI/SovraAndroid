package ai.sovra.remote.protocol

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun boardFixture(name: String): String =
    checkNotNull(ProjectBoardsTest::class.java.getResource("/fixtures/$name")).readText().trim()

private fun boardFixtureJson(name: String): JsonObject =
    Json.parseToJsonElement(boardFixture(name)).jsonObject

private fun boardFixtureQuery(name: String): JsonObject =
    boardFixtureJson(name)["operation"]!!.jsonObject["query"]!!.jsonObject

private fun compactQuery(query: JsonObject): String = query.toString()

class ProjectBoardsTest {
    @Test
    fun requestFixturesMatchByteForByte() {
        val cases = listOf(
            "project-boards-request.json" to projectBoardsQuery("kitchen"),
            "project-board-create-request.json" to projectBoardMutateQuery(
                "kitchen",
                BoardAction.CreateBoard(boardId = "design", name = "Design", colorIndex = 1),
            ),
            "project-board-rename-request.json" to projectBoardMutateQuery(
                "kitchen",
                BoardAction.RenameBoard(boardId = "design", name = "Visual Design", colorIndex = 2),
            ),
            "project-board-delete-request.json" to projectBoardMutateQuery(
                "kitchen",
                BoardAction.DeleteBoard(boardId = "design"),
            ),
            "project-board-add-card-request.json" to projectBoardMutateQuery(
                "kitchen",
                BoardAction.AddCard(
                    boardId = "design",
                    revision = 0,
                    title = "Review layout",
                    details = "Check island spacing",
                    column = BoardColumn.ToDo,
                    reminder = "2030-05-14T09:00",
                ),
            ),
            "project-board-edit-card-request.json" to projectBoardMutateQuery(
                "kitchen",
                BoardAction.EditCard(
                    boardId = "design",
                    revision = 1,
                    cardId = 2,
                    title = "Review final layout",
                    details = "Confirm island spacing with Alex",
                    reminder = null,
                ),
            ),
            "project-board-move-card-request.json" to projectBoardMutateQuery(
                "kitchen",
                BoardAction.MoveCard(
                    boardId = "design",
                    revision = 2,
                    cardId = 2,
                    column = BoardColumn.InProgress,
                ),
            ),
            "project-board-move-to-board-request.json" to projectBoardMutateQuery(
                "kitchen",
                BoardAction.MoveCardToBoard(
                    fromBoard = "main",
                    revision = 1,
                    cardId = 1,
                    toBoard = "design",
                    column = BoardColumn.InProgress,
                ),
            ),
            "project-board-archive-card-request.json" to projectBoardMutateQuery(
                "kitchen",
                BoardAction.ArchiveCard(
                    boardId = "design",
                    revision = 3,
                    cardId = 2,
                    archived = true,
                ),
            ),
        )

        for ((file, actualQuery) in cases) {
            val expectedQuery = boardFixtureQuery(file)
            assertEquals("Query mismatch for $file", compactQuery(expectedQuery), compactQuery(actualQuery))
            assertEquals("Structural mismatch for $file", expectedQuery, actualQuery)
        }
    }

    @Test
    fun saveMeetingWithBoardMatchesFixtureByteForByte() {
        val draft = MeetingDraft(
            project = "kitchen",
            id = "visit-1",
            revision = 0,
            title = "Site visit",
            notes = "Measurements agreed.\nAction: Call Malik",
            addActions = true,
            boardId = "design",
        )
        assertNull(draft.problem())
        val expected = boardFixtureQuery("save-meeting-board-request.json")
        assertEquals(compactQuery(expected), compactQuery(draft.query()))
        assertEquals("design", draft.query().textField("board_id"))

        val withoutBoard = draft.copy(boardId = null)
        assertNull(withoutBoard.query()["board_id"])
    }

    @Test
    fun meetingResponseFixtureParsesBoardsAndCardBoardMetadata() {
        val value = boardFixtureJson("meeting-response.json")
        val meeting = checkNotNull(meetingDetail(value, "kitchen", "visit-1"))
        assertEquals(listOf(BoardSummary("main", "Main board", 0)), meeting.boards)
        val card = meeting.cards.single()
        assertEquals("main", card.boardId)
        assertEquals("Main board", card.boardName)
        assertEquals("Call Malik", card.title)
        assertEquals("To do", card.status)
        assertFalse(card.archived)

        // Older desktops omit `boards`, `board_id`, and `board_name`.
        val legacyJson = Json.parseToJsonElement(
            """
            {
              "project": "kitchen",
              "meeting": {
                "id": "visit-1",
                "title": "Site visit",
                "revision": 1,
                "created_at_ms": 1800000000000,
                "updated_at_ms": 1800000000000,
                "action_count": 1,
                "notes": "Measurements agreed.",
                "actions": [
                  {
                    "title": "Call Malik",
                    "card_id": 1,
                    "card_title": "Call Malik",
                    "column": "to_do",
                    "archived": false
                  }
                ]
              },
              "added": 1
            }
            """.trimIndent(),
        )
        val legacy = checkNotNull(meetingDetail(legacyJson, "kitchen", "visit-1"))
        assertTrue(legacy.boards.isEmpty())
        assertNull(legacy.cards.single().boardId)
        assertNull(legacy.cards.single().boardName)

        // Malformed board list or invalid board_id rejects cleanly.
        val badBoards = Json.parseToJsonElement(value.toString().replace("\"color_index\":0", "\"color_index\":9"))
        assertNull(meetingDetail(badBoards, "kitchen", "visit-1"))
        val badBoardId = Json.parseToJsonElement(value.toString().replace("\"board_id\":\"main\"", "\"board_id\":\"bad/id\""))
        assertNull(meetingDetail(badBoardId, "kitchen", "visit-1"))
    }

    @Test
    fun meetingListParsesOptionalBoards() {
        val withBoards = Json.parseToJsonElement(
            """
            {
              "project": "kitchen",
              "name": "Kitchen",
              "boards": [
                {"id": "main", "name": "Main board", "color_index": 0},
                {"id": "design", "name": "Design", "color_index": 1}
              ],
              "meetings": []
            }
            """.trimIndent(),
        )
        val parsed = checkNotNull(meetingList(withBoards, "kitchen"))
        assertEquals(2, parsed.boards.size)
        assertEquals("design", parsed.boards[1].id)

        val withoutBoards = Json.parseToJsonElement("""{"project":"kitchen","name":"Kitchen","meetings":[]}""")
        assertTrue(checkNotNull(meetingList(withoutBoards, "kitchen")).boards.isEmpty())
    }

    @Test
    fun projectBoardsResponseFixtureParsesStrictly() {
        val value: JsonElement = boardFixtureJson("project-boards-response.json")
        val snapshot = checkNotNull(parseProjectBoards(value, "kitchen"))
        assertEquals("kitchen", snapshot.project)
        assertEquals("Kitchen", snapshot.name)
        assertEquals(20, snapshot.maxBoards)
        assertEquals(6, snapshot.colorCount)
        assertEquals(2, snapshot.boards.size)

        val main = snapshot.boards[0]
        assertEquals("main", main.id)
        assertEquals("Main board", main.name)
        assertEquals(0, main.colorIndex)
        assertEquals(1L, main.revision)
        assertEquals(1, main.activeCount)
        assertEquals(0, main.doneCount)
        assertEquals("Call Malik", main.cards.single().title)
        assertNull(main.cards.single().reminder)

        val design = snapshot.boards[1]
        assertEquals("design", design.id)
        assertEquals("Design", design.name)
        assertEquals(1, design.colorIndex)
        assertEquals("2030-05-14T09:00", design.cards.single().reminder)
        assertEquals(BoardColumn.InProgress, design.cards.single().column)

        // Wrong project rejected.
        assertNull(parseProjectBoards(value, "other"))

        // Bad column / duplicate id / bad color / bad reminder rejected.
        for ((old, new) in listOf(
            "\"in_progress\"" to "\"unknown\"",
            "\"color_index\":1" to "\"color_index\":6",
            "\"id\":\"design\"" to "\"id\":\"main\"",
            "\"id\":2" to "\"id\":1",
            "\"2030-05-14T09:00\"" to "\"not-a-date\"",
            "\"max_boards\":20" to "\"max_boards\":0",
        )) {
            val mutated = Json.parseToJsonElement(value.toString().replace(old, new))
            assertNull("Expected null for replacement $old -> $new", parseProjectBoards(mutated, "kitchen"))
        }
    }

    @Test
    fun clientSideValidationMirrorsDesktopRules() {
        assertNull(BoardAction.CreateBoard("design", "Design", 0).validate())
        assertNull(BoardAction.CreateBoard("sprint_1-a", "A".repeat(MAX_BOARD_NAME), BOARD_COLOR_COUNT - 1).validate())
        assertNotNull(BoardAction.CreateBoard("bad/id", "Design", 0).validate())
        assertNotNull(BoardAction.CreateBoard("", "Design", 0).validate())
        assertNotNull(BoardAction.CreateBoard("design", "   ", 0).validate())
        assertNotNull(BoardAction.CreateBoard("design", "Line1\nLine2", 0).validate())
        assertNotNull(BoardAction.CreateBoard("design", "X".repeat(MAX_BOARD_NAME + 1), 0).validate())
        assertNotNull(BoardAction.CreateBoard("design", "Design", -1).validate())
        assertNotNull(BoardAction.CreateBoard("design", "Design", BOARD_COLOR_COUNT).validate())

        assertNull(BoardAction.AddCard("main", 0, "Title", "Details", BoardColumn.ToDo, "2030-05-14T09:00").validate())
        assertNotNull(BoardAction.AddCard("main", -1, "Title").validate())
        assertNotNull(BoardAction.AddCard("main", 0, "").validate())
        assertNotNull(BoardAction.AddCard("main", 0, "Bad\tTitle").validate())
        assertNotNull(BoardAction.AddCard("main", 0, "X".repeat(MAX_CARD_TITLE + 1)).validate())
        assertNotNull(BoardAction.AddCard("main", 0, "Ok", "X".repeat(MAX_CARD_DETAILS + 1)).validate())
        assertNotNull(BoardAction.AddCard("main", 0, "Ok", "Null\u0000byte").validate())
        assertNotNull(BoardAction.AddCard("main", 0, "Ok", reminder = "2030-02-30T09:00").validate())
        assertNotNull(BoardAction.AddCard("main", 0, "Ok", reminder = "2030-13-01T09:00").validate())

        assertNotNull(BoardAction.EditCard("main", 1, 0, "Title").validate())
        assertNotNull(BoardAction.MoveCard("main", 1, 0, BoardColumn.Done).validate())
        assertNotNull(BoardAction.ArchiveCard("main", 1, 0, true).validate())
        assertNotNull(BoardAction.MoveCardToBoard("main", 1, 0, "design", BoardColumn.ToDo).validate())
        assertNotNull(BoardAction.MoveCardToBoard("main", 1, 1, "bad id", BoardColumn.ToDo).validate())
        assertNotNull(MeetingDraft("kitchen", "visit-1", 0, "Title", "Notes", boardId = "bad/id").problem())
    }

    @Test
    fun aNewBoardsIdIsValidAndNeverTheSame() {
        val ids = List(50) { newBoardId() }
        assertEquals(50, ids.toSet().size)
        for (id in ids) assertNull(id, BoardAction.CreateBoard(id, "Visual design", 0).validate())
    }

    /** It ends the connection over a question it cannot read, so it is asked once. After an update it is asked again. */
    @Test
    fun anOlderComputerIsAskedOncePerStart() = runTest {
        val desktop = FakeDesktop().apply {
            onRead = { query ->
                if (query.textField("kind") == "project_boards") throw FakeDesktop.Refusal("invalid_request", "Malformed remote request.")
                MeetingComputer().answer(query)
            }
        }
        val client = desktop.client()
        assertNull(client.readsBoards)
        repeat(2) { assertEquals(BOARDS_UNSUPPORTED, (client.projectBoards("kitchen") as Outcome.Failed).message) }
        assertEquals(false, client.readsBoards)
        assertEquals(1, desktop.requests.count { it == "data:project_boards" })
        // What else the project has is read as before.
        assertTrue(client.meetings("kitchen") is Outcome.Ok)
        assertEquals(false, client.readsBoards)

        desktop.closeConnections()
        desktop.generation = "cd".repeat(32)
        desktop.onRead = { boardFixtureJson("project-boards-response.json") as JsonObject }
        assertTrue(client.meetings("kitchen") is Outcome.Failed)
        assertNull("it was started again and may be a newer one", client.readsBoards)
        assertTrue(client.projectBoards("kitchen") is Outcome.Ok)
        assertEquals(true, client.readsBoards)
    }

    @Test
    fun boardMutationsNeverReplayOnDroppedReply() = runTest {
        val desktop = FakeDesktop()
        var mutationCalls = 0
        desktop.onRead = { query ->
            when (query.textField("kind")) {
                "project_boards" -> boardFixtureJson("project-boards-response.json")
                "project_board_mutate" -> {
                    mutationCalls++
                    boardFixtureJson("project-boards-response.json")
                }
                else -> null
            }
        }
        val client = desktop.client()
        val initial = client.projectBoards("kitchen")
        assertTrue(initial is Outcome.Ok)

        desktop.dropReplyFor = "project_board_mutate"
        val mutated = client.mutateProjectBoard(
            "kitchen",
            BoardAction.CreateBoard("launch", "Launch", 2),
        )
        assertTrue(mutated is Outcome.Failed)
        assertEquals(ErrorCode.OutcomeUnknown, (mutated as Outcome.Failed).code)
        assertEquals(1, mutationCalls)
    }
}
