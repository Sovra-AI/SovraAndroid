package ai.sovra.remote.protocol

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A chat payload with a waiting prompt shows the desktop card's buttons, and choosing
 * one submits that choice for that card.
 */
class ChatApprovalTest {
    @Test
    fun completedReportReplacesTheShortVisibleExcerpt() {
        val page = Json.parseToJsonElement("""
          {"chat":"chat-1","messages":[{"from":"sovra","id":"research-12-closing","text":"Full report with sources"}]}
        """)
        val saved = requireNotNull(parseChatUpdate("chat-1", page))
        val seen = Transcript(listOf(Message("research-12-closing", false, "Full…")), false, null)
        assertEquals("Full report with sources", saved.complete(seen).messages.single().text)
        assertNull(parseChatUpdate("another", page))
    }

    @Test
    fun renewingADraftAndSendingAreSeparateChoices() {
        val page = Json.parseToJsonElement("""
          {"approvals":[
            {"id":"renew:a","command":"WhatsApp message","reason":"Tea?","choices":[{"id":"allow_once","label":"Review again"}]},
            {"id":"send:b","command":"WhatsApp message","reason":"Tea?","choices":[{"id":"allow_once","label":"Send"},{"id":"deny","label":"Cancel"}]}
          ]}
        """)
        val cards = requireNotNull(parseApprovals(page))
        assertEquals(listOf("Review again"), cards.first().choices.map { it.label })
        assertEquals(listOf("Send", "Cancel"), cards.last().choices.map { it.label })
        assertEquals("Tea?", cards.last().reason)
    }

    @Test
    fun aWaitingPromptRendersTheDesktopChoicesAndSubmitsThatChoice() = runTest {
        val page = parseApprovals(Json.parseToJsonElement(PAYLOAD))
        val cards = approvalCards(checkNotNull(page))
        assertEquals(listOf("Allow once", "Don't allow"), cards[0].choices.map { it.label })
        assertEquals(listOf("primary", "ghost"), cards[0].choices.map { approvalVariant(it.id) })
        assertEquals(listOf("Allow once", "Always allow “touch”", "Don't allow"), cards[1].choices.map { it.label })
        assertEquals(listOf("primary", "secondary", "ghost"), cards[1].choices.map { approvalVariant(it.id) })

        val allow = cards[1].choices.first { it.id == CHOICE_ALLOW_ONCE }
        assertEquals(
            """{"kind":"approval","chat":"chat-1","id":"touch-1","choice":"allow_once"}""",
            approvalQuery("chat-1", cards[1].id, allow.id).toString(),
        )
        assertEquals(emptyList<ChatApproval>(), parseApprovals(Json.parseToJsonElement("""{"chat":"chat-1","messages":[]}""")))
        assertEquals(emptyList<ChatApproval>(), parseApprovals(Json.parseToJsonElement("""{"chat":"chat-1","approvals":null}""")))
        assertNull(parseApprovals(Json.parseToJsonElement("""{"approvals":{"id":"x"}}""")))

        val waiting = mutableSetOf("touch-1")
        val desktop = FakeDesktop()
        desktop.onRead = { query ->
            when (query.textField("kind")) {
                "messages" -> Json.parseToJsonElement(PAYLOAD).jsonObject
                "approval" -> {
                    val offered = query.textField("chat") == "chat-1" &&
                        query.textField("id") == "touch-1" &&
                        query.textField("choice") == CHOICE_ALLOW_ONCE &&
                        waiting.remove(query.textField("id"))
                    buildJsonObject { put("applied", offered) }
                }
                else -> null
            }
        }
        val client = desktop.client()
        val live = (client.messages("chat-1") as Outcome.Ok).value.approvals
        assertEquals(listOf("rm notes.txt", "touch made.txt"), approvalCards(live).map { it.command })
        assertFalse(approvalCards(live)[0].choices.any { it.id == CHOICE_ALWAYS_ALLOW })
        assertTrue((client.answerApproval("chat-1", "touch-1", CHOICE_ALLOW_ONCE) as Outcome.Ok).value)
        assertFalse((client.answerApproval("chat-1", "touch-1", CHOICE_ALLOW_ONCE) as Outcome.Ok).value)
        assertFalse((client.answerApproval("other", "touch-1", CHOICE_ALWAYS_ALLOW) as Outcome.Ok).value)
        assertEquals(3, desktop.requests.count { it == "data:approval" })
        desktop.dropReplyFor = "approval"
        val lost = client.answerApproval("chat-1", "touch-1", CHOICE_DENY)
        assertEquals(ErrorCode.OutcomeUnknown, (lost as Outcome.Failed).code)
        assertEquals(4, desktop.requests.count { it == "data:approval" })
    }
}

private const val PAYLOAD = """
{"chat":"chat-1","title":"Notes","messages":[],"total":0,"approvals":[
  {"id":"rm-1","command":"rm notes.txt","reason":"Remove the notes","choices":[
    {"id":"allow_once","label":"Allow once"},
    {"id":"deny","label":"Don't allow"}
  ]},
  {"id":"touch-1","command":"touch made.txt","reason":"Create the marker file","choices":[
    {"id":"allow_once","label":"Allow once"},
    {"id":"always_allow","label":"Always allow “touch”"},
    {"id":"deny","label":"Don't allow"},
    {"id":"run","label":"Run it"}
  ]}
]}
"""
