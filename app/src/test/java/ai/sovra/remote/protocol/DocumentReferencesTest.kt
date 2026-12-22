package ai.sovra.remote.protocol

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val REFERENCES = "\n\n**Document references**\n\n- [1] `adgm/policy.pdf` · lines 12–15\n- [2] `rules.md` · line 7"
private const val ANSWER = "The deadline is July 22 [1]. Check the exception [2]."

class DocumentReferencesTest {
    private fun record(id: String, text: String, from: String = "sovra") = buildJsonObject {
        put("from", from)
        put("id", id)
        put("text", text)
    }

    @Test
    fun keepsTheFooterWhenTheComputerShowsOnlyAnExcerpt() {
        val longAnswer = ANSWER + "x".repeat(12_000) + REFERENCES
        val page = buildJsonObject {
            put("chat", "project-chat")
            put("messages", buildJsonArray { add(record("answer", longAnswer)) })
        }
        val seen = Transcript(listOf(Message("answer", false, longAnswer.take(12_000) + "…")), false, null)
        val update = requireNotNull(parseChatUpdate("project-chat", page))
        assertEquals(longAnswer, update.complete(seen).messages.single().text)
    }

    @Test
    fun readsOnlyTheClippedWindowOfTheCurrentChat() {
        val desktop = FakeDesktop()
        val item = desktop.element("article", "July…", "Article")
        val clipped = item.copy(messageId = "reply", chatMessageIndex = 31)
        val view = desktop.snapshot().copy(chatSession = "test", elements = listOf(
            clipped, clipped.copy(messageId = "other", chatMessageIndex = 28),
            clipped.copy(visible = false, chatMessageIndex = 3), clipped.copy(role = "Comment", chatMessageIndex = 4),
            clipped.copy(label = "Done", chatMessageIndex = 42),
        ))
        assertEquals(DataQuery.Messages("test", before = 32, limit = 4), chatUpdateQuery("test", view))
        assertEquals(DataQuery.Messages("other", limit = 1), chatUpdateQuery("other", view))
        assertEquals(DataQuery.Messages("test", limit = 1), chatUpdateQuery("test", null))
    }

    @Test
    fun neverAddsAnUnseenReplyOrOverwritesAnotherChatOrNewerText() {
        val page = buildJsonObject {
            put("chat", "project-chat")
            put("messages", buildJsonArray {
                add(record("answer", ANSWER + REFERENCES))
                add(record("user", ANSWER + REFERENCES, "you"))
                add(record("other", "Unrelated" + REFERENCES))
            })
        }
        assertNull(parseChatUpdate("another", page))
        val update = requireNotNull(parseChatUpdate("project-chat", page))
        val seen = Transcript(listOf(
            Message("answer", false, ANSWER + " more recent words"),
            Message("user", false, ANSWER),
            Message("other", true, "Unrelated"),
        ), false, "Writing")
        assertEquals(seen, update.complete(seen))
        val empty = Transcript(emptyList(), false, null)
        assertEquals(empty, update.complete(empty))
        val partial = Transcript(listOf(Message("answer", false, "The deadline")), false, "Writing")
        assertEquals(ANSWER + REFERENCES, update.complete(partial).messages.single().text)
    }

    @Test
    fun keepsNumbersPathsAndLineRanges() {
        val answer = requireNotNull(documentAnswer(ANSWER + REFERENCES))
        assertEquals(ANSWER, answer.body)
        assertEquals(listOf(
            DocumentReference(1, "adgm/policy.pdf", "lines 12–15"),
            DocumentReference(2, "rules.md", "line 7"),
        ), answer.references)
        assertNull(answer.note)
        val path = "資料 [v2]/" + "very_long_".repeat(30) + "rules**.pdf"
        val unusual = ANSWER + REFERENCES.replace("rules.md", path)
        assertEquals(path, documentAnswer(unusual)?.references?.last()?.path)
    }

    @Test
    fun keepsUnconfirmedSourceNoteAndNumberGaps() {
        val note = "These passages were provided to the AI. Check them against the answer."
        val text = "The deadline is July 22." + REFERENCES.replace("[2]", "[19]") + "\n\n$note"
        val answer = requireNotNull(documentAnswer(text))
        assertEquals(note, answer.note)
        assertEquals(listOf(1, 19), answer.references.map { it.number })
    }

    @Test
    fun rejectsMalformedAndPartialFooters() {
        val text = ANSWER + REFERENCES
        listOf(
            ANSWER, text.dropLast(2), text + "\nMore text", "```md\n$text", text.replace("12–15", "15–12"),
            text.replace("[2]", "[1]"), text.replace("rules.md", "../outside.txt"),
            text.replace("rules.md", "/home/copied.txt"), text.replace("rules.md", "https://example.test"),
        ).forEach { assertNull(documentAnswer(it)) }
    }
}
