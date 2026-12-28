package ai.sovra.remote.protocol

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

private fun groupFixture(name: String): JsonObject =
    Json.parseToJsonElement(
        checkNotNull(GroupsProtocolTest::class.java.getResource("/fixtures/$name")).readText(),
    ).jsonObject

class GroupsProtocolTest {
    private val groupHex = "aa".repeat(32)
    private val personHex = "11".repeat(32)
    private val otherPersonHex = "22".repeat(32)
    private val deviceHex = "d1".repeat(32)
    private val opHex = "ee".repeat(32)
    private val circleHex = "cc".repeat(32)

    @Test
    fun groupsOverviewFixtureMatchesByteForByte() {
        val doc = groupFixture("groups-overview.json")
        val request = encodeRequest(
            RemoteOperation.Data("01".repeat(32), "03".repeat(32), 8, groupsOverviewQuery()),
        )
        assertEquals(doc["request"].toString(), request)

        val response = doc["response"]!!
        val overview = checkNotNull(parseGroupsOverview(response))
        assertEquals("anywhere", overview.reachability)
        assertEquals("Works anywhere with internet", overview.reachabilityTitle)
        assertEquals("Last checked a moment ago.", overview.checkedLabel)
        assertNull(overview.unavailable)
        val group = overview.groups.single()
        assertEquals(groupHex, group.group)
        assertEquals("Family", group.name)
        assertEquals(2, group.people)
        assertEquals("Mum", group.you)
        assertEquals("admin", group.role)
        assertTrue(group.canShare)
        assertTrue(group.shown)
        assertEquals(1, group.newCount)
        assertEquals(1, group.onlinePeers)
        assertEquals(1, group.totalPeers)
        assertEquals(listOf(GroupCircleRef(circleHex, "Household")), group.circles)
        assertEquals(listOf(GroupOtherPerson(otherPersonHex, "Dad")), group.others)
    }

    @Test
    fun groupDetailFixtureMatchesByteForByte() {
        val doc = groupFixture("group-detail.json")
        val request = encodeRequest(
            RemoteOperation.Data("01".repeat(32), "03".repeat(32), 9, groupDetailQuery(groupHex, "all", 20)),
        )
        assertEquals(doc["request"].toString(), request)

        val response = doc["response"]!!
        val detail = checkNotNull(parseGroupDetail(response, groupHex))
        assertEquals(groupHex, detail.group)
        assertEquals("Family", detail.name)
        assertEquals("admin", detail.myRole)
        assertTrue(detail.canManage)
        assertTrue(detail.canShare)
        assertEquals("all", detail.filter)
        assertEquals(2, detail.total)
        assertNull(detail.before)
        assertEquals(2, detail.items.size)
        assertEquals("file", detail.items[0].kind)
        assertEquals("boiler-receipt.pdf", detail.items[0].title)
        assertEquals(100, detail.items[0].fileProgress)
        assertEquals(GroupSpace.Group, detail.items[0].space)
        assertEquals("note", detail.items[1].kind)
        assertEquals(1, detail.items[1].agreedCount)
        assertNull(detail.items[1].fileProgress)
        assertEquals(2, detail.people.size)
        assertTrue(detail.people[0].computers.single().isThisComputer)
        assertFalse(detail.people[0].computers.single().online)
        assertNull(detail.people[0].computers.single().lastSeenMs)
        assertTrue(detail.people[1].computers.single().online)
        assertEquals(1765399990000L, detail.people[1].computers.single().lastSeenMs)
        assertTrue(detail.circles.isEmpty())
        assertTrue(detail.pendingInvites.isEmpty())
        assertTrue(detail.ai.answerQuestions)
        assertFalse(detail.ai.askGroup)
        assertEquals(2, detail.audit.records)
        assertTrue(detail.audit.checked)
        assertEquals("abcd1234", detail.audit.fingerprint)
        assertEquals("2 records, all checked · fingerprint abcd1234", detail.audit.headline)
    }

    @Test
    fun groupMutateFixtureMatchesByteForByte() {
        val doc = groupFixture("group-mutate.json")
        val action = PhoneGroupAction.ShareNote(
            group = groupHex,
            text = "The plumber is Sam, 01234 567890.",
        )
        assertNull(action.validate())
        val request = encodeRequest(
            RemoteOperation.Data("01".repeat(32), "03".repeat(32), 10, groupMutateQuery(action)),
        )
        assertEquals(doc["request"].toString(), request)

        val result = checkNotNull(parseGroupMutateResult(doc["response"]!!))
        assertTrue(result.ok)
        assertEquals(groupHex, result.group)
        assertEquals("Shared with Family.", result.message)
        assertEquals(opHex, result.id)
        assertNull(result.inviteLink)
        assertNull(result.shortCode)
        assertNull(result.sas)
        assertTrue(result.answers.isEmpty())
    }

    @Test
    fun parsesOptionalMutateFieldsAndFileChunks() {
        val extended = Json.parseToJsonElement(
            """
            {
              "ok": true,
              "group": "$groupHex",
              "message": "Invite created.",
              "id": "$opHex",
              "invite_link": "sovra://join/abc123",
              "short_code": "123 456",
              "expires_at_ms": 1765403600000,
              "sas": "🦊🌲🔑🌙",
              "answers": [
                {"statement": "Boiler service is on 12 March.", "from": "Dad", "computer": "Dad's PC"}
              ]
            }
            """.trimIndent(),
        )
        val parsed = checkNotNull(parseGroupMutateResult(extended))
        assertEquals("sovra://join/abc123", parsed.inviteLink)
        assertEquals("123 456", parsed.shortCode)
        assertEquals(1765403600000L, parsed.expiresAtMs)
        assertEquals("🦊🌲🔑🌙", parsed.sas)
        assertEquals(listOf(GroupAnswer("Boiler service is on 12 March.", "Dad", "Dad's PC")), parsed.answers)

        val payload = byteArrayOf(1, 2, 3, -1)
        val chunkJson = Json.parseToJsonElement(
            """
            {
              "op": "$opHex",
              "name": "receipt.pdf",
              "offset": 0,
              "next": null,
              "data": "${Base64.getEncoder().encodeToString(payload)}"
            }
            """.trimIndent(),
        )
        val chunk = checkNotNull(parseGroupFileChunk(chunkJson, opHex, 0L))
        assertEquals("receipt.pdf", chunk.name)
        assertNull(chunk.next)
        assertArrayEquals(payload, chunk.data)
        assertNull(parseGroupFileChunk(chunkJson, opHex, 4L))
        assertNull(parseGroupFileChunk(chunkJson, circleHex, 0L))
    }

    @Test
    fun rejectsInvalidJsonAndUnsafeActions() {
        val overviewRaw = groupFixture("groups-overview.json")["response"].toString()
        assertNull(parseGroupsOverview(Json.parseToJsonElement(overviewRaw.replace("\"admin\"", "\"boss\""))))
        assertNull(parseGroupsOverview(Json.parseToJsonElement(overviewRaw.replace("\"anywhere\"", "\"mars\""))))
        assertNull(parseGroupsOverview(Json.parseToJsonElement(overviewRaw.replace("\"unavailable\":null", "\"unavailable\":42"))))

        val detailRaw = groupFixture("group-detail.json")["response"].toString()
        assertNull(parseGroupDetail(Json.parseToJsonElement(detailRaw), circleHex))
        assertNull(parseGroupDetail(Json.parseToJsonElement(detailRaw.replace("\"file_progress\":100", "\"file_progress\":101"))))
        assertNull(parseGroupDetail(Json.parseToJsonElement(detailRaw.replace("\"kind\":\"group\"", "\"kind\":\"unknown\""))))
        assertNull(parseGroupDetail(Json.parseToJsonElement(detailRaw.replace("\"checked\":true", "\"checked\":\"yes\""))))

        val mutateRaw = groupFixture("group-mutate.json")["response"].toString()
        assertNull(parseGroupMutateResult(Json.parseToJsonElement(mutateRaw.replace("\"ok\":true", "\"ok\":\"yes\""))))
        assertNull(parseGroupMutateResult(Json.parseToJsonElement("""{"ok":true,"group":"bad","message":"x","id":null}""")))
        assertNull(parseGroupMutateResult(Json.parseToJsonElement("""{"ok":true,"group":null,"message":"x","id":null,"answers":[{"bad":1}]}""")))

        val badActions = listOf(
            PhoneGroupAction.Create("Bad\nName", "Mum", "Laptop"),
            PhoneGroupAction.JoinLink("sovra://remote-control?ticket=abc", "Phone"),
            PhoneGroupAction.JoinCode("12345", "Phone"),
            PhoneGroupAction.UploadFileChunk(
                group = groupHex,
                uploadId = "u1",
                fileName = "../secret.txt",
                mimeType = "text/plain",
                totalBytes = 10,
                chunkIndex = 0,
                dataBase64 = "AAAA",
                finalChunk = true,
            ),
            PhoneGroupAction.UploadFileChunk(
                group = groupHex,
                uploadId = "u1",
                fileName = "ok.bin",
                mimeType = "application/octet-stream",
                totalBytes = 10,
                chunkIndex = 0,
                dataBase64 = "A".repeat(MAX_GROUP_UPLOAD_CHUNK_BASE64_BYTES + 4),
                finalChunk = false,
            ),
            PhoneGroupAction.RemoveMember(group = groupHex, person = personHex, device = deviceHex),
            PhoneGroupAction.RemoveMember(group = groupHex, person = null, device = null),
            PhoneGroupAction.ShareNote(group = groupHex, text = "Hi", with = personHex, department = circleHex),
            PhoneGroupAction.AskGroup(group = groupHex, question = "   "),
            PhoneGroupAction.ChangeRole(group = groupHex, person = personHex, role = "owner"),
        )
        badActions.forEach { action ->
            assertNotNull("Expected invalid action: $action", action.validate())
        }
    }

    @Test
    fun validatesNamesNotesCodesAndInviteLinks() {
        assertNull(validateGroupName("Family"))
        assertNotNull(validateGroupName("   "))
        assertNotNull(validateGroupName("a".repeat(MAX_GROUP_NAME_CHARS + 1)))
        assertNotNull(validateGroupName("Bad\nLine"))

        assertNull(validateShareNote("Boiler service on 12 March."))
        assertNotNull(validateShareNote("  "))
        assertNotNull(validateShareNote("a".repeat(MAX_GROUP_NOTE_CHARS + 1)))
        assertNotNull(validateShareNote("Note", about = List(MAX_GROUP_TOPICS + 1) { "t$it" }))

        assertEquals("123456", normalizeJoinCode("123 456"))
        assertEquals("123456", normalizeJoinCode("123-456"))
        assertNull(normalizeJoinCode("12a456"))
        assertNull(normalizeJoinCode("12345"))

        assertTrue(isGroupInviteLink("sovra://join/abc123"))
        assertTrue(isGroupInviteLink("  SOVRA://JOIN/abc123  "))
        assertFalse(isGroupInviteLink("sovra://join/"))
        assertFalse(isGroupInviteLink("sovra://join/   "))
        assertFalse(isGroupInviteLink("sovra://join/abc def"))
        assertFalse(isGroupInviteLink("sovra://join/abc\ndef"))
        assertFalse(isGroupInviteLink("sovra://remote-control?ticket=abc"))
        assertFalse(isGroupInviteLink("sovra://join/" + "a".repeat(MAX_GROUP_JOIN_LINK_CHARS)))
    }

    @Test
    fun skillHelpLabelsMatchDesktopAndIos() {
        val groupsSkill = Skill("groups", "Groups", "Invite people", "")
        val skills = listOf(groupsSkill)
        assertEquals("See shared helpers, skills and schedules", exampleLabel("/groups helpers", skills))
        assertEquals("Borrow an AI", exampleLabel("/groups borrow-ai", skills))
        assertEquals("Smaller circles", exampleLabel("/groups departments", skills))
        assertEquals("Open Groups", exampleLabel("/groups", skills))
    }

    @Test
    fun groupMutateIsNotAutoRetriedWhenConnectionDrops() = runTest {
        val desktop = FakeDesktop()
        val queries = mutableListOf<String>()
        desktop.onRead = { query ->
            val kind = query.textField("kind").orEmpty()
            if (kind == "groups_overview") {
                groupFixture("groups-overview.json")["response"]!!.jsonObject
            } else {
                queries += kind
                groupFixture("group-mutate.json")["response"]!!.jsonObject
            }
        }
        val client = desktop.client()
        assertTrue(client.groupsOverview() is Outcome.Ok)
        desktop.dropReplyFor = "group_mutate"
        val result = client.groupMutate(PhoneGroupAction.ShareNote(groupHex, "Hello"))
        assertEquals(ErrorCode.OutcomeUnknown, (result as Outcome.Failed).code)
        assertEquals(listOf("group_mutate"), queries)
        assertTrue(desktop.delivered.isEmpty())
    }
}
