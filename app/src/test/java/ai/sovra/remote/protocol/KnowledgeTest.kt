package ai.sovra.remote.protocol

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is asked about Knowledge, what comes back, and that a change is never sent twice. */
class KnowledgeTest {
    private fun fixture(name: String): JsonObject =
        Json.parseToJsonElement(checkNotNull(javaClass.getResource("/fixtures/knowledge-$name.json")) { name }.readText()).jsonObject

    private fun JsonObject.with(key: String, value: JsonElement?) = JsonObject(if (value == null) this - key else this + (key to value))

    private val changes = mapOf(
        "remember" to KnowledgeChange.Remember("I do not eat nuts."),
        "correct" to KnowledgeChange.Correct("fact:c", "Mia's birthday is 5 May"),
        "remove" to KnowledgeChange.Remove("fact:c"),
        "remembering" to KnowledgeChange.SetRemembering(false),
        "decide" to KnowledgeChange.Decide("4", yes = true),
        "read-again" to KnowledgeChange.ReadAgain("root-1"),
        "stop-reading" to KnowledgeChange.StopReading("root-1"),
    )

    // ---- What is asked ----

    @Test fun everyQuestionIsTheOneTheComputerKnows() {
        val questions = mapOf(
            "home-request" to knowledgeQuery(),
            "list-request" to KnowledgeListQuery(KnowledgePart.AboutYou, "birthday", "1799000000000:fact:b", past = true).json(),
            "list-people-request" to KnowledgeListQuery(KnowledgePart.People).json(),
            "item-request" to knowledgeItemQuery(KnowledgeRef(KnowledgePart.AboutYou, "fact:c")),
            "search-request" to knowledgeSearchQuery("Mia birthday"),
        ) + changes.map { (name, change) -> "change-$name-request" to knowledgeChangeQuery(change) }
        for ((name, query) in questions) {
            val example = fixture(name)
            // Only its place in the conversation is taken from the example. All else is made here.
            val sequence = example["operation"]!!.jsonObject["sequence"]!!.jsonPrimitive.int
            val sent = encodeRequest(RemoteOperation.Data("01".repeat(32), "03".repeat(32), sequence, query))
            assertEquals(name, example, Json.parseToJsonElement(sent))
        }
    }

    @Test fun whatWasNotAskedForIsLeftOut() {
        assertEquals(setOf("kind", "part"), KnowledgeListQuery(KnowledgePart.People).json().keys)
        // Only the details have a past.
        assertFalse("past" in KnowledgeListQuery(KnowledgePart.Folders, past = true).json())
    }

    @Test fun aSearchIsOneLineAndNoLongerThanTheComputerReads() {
        assertEquals("print room", knowledgeWords("  print\nroom "))
        assertEquals("", knowledgeWords(" \n "))
        assertEquals(200, knowledgeWords("🙂".repeat(300)).let { it.codePointCount(0, it.length) })
    }

    // ---- What comes back ----

    @Test fun theHomePageIsRead() {
        val home = checkNotNull(parseKnowledgeHome(fixture("home-response")))
        assertEquals(Remembering(on = true, canChange = true, words = "Ready to remember useful details."), home.remembering)
        assertEquals(2L, home.waiting)
        assertEquals(14L, home.aboutYou.total)
        assertEquals(SavedDetail("detail-1", "Mia works at The Print Room", 1_798_700_000_000, from = "About a chat"), home.aboutYou.items.first())
        assertEquals(FolderState.Reading, home.folders.items.first().state)
        assertEquals(listOf(Way("whatsapp", "+44 20 7946 0000"), Way("email", "mia@example.org")), home.people.items.first().ways)
        assertEquals(41L, home.links.total)
    }

    @Test fun aPartThatCannotBeReadKeepsItsPlaceAndLeavesTheOthers() {
        val home = checkNotNull(parseKnowledgeHome(fixture("home-problem-response")))
        assertEquals("Sovra could not open the list of folders.", home.folders.problem)
        assertFalse(home.folders.empty)
        assertTrue(home.people.empty)
        // Not known is not none.
        assertNull(home.links.total)
        val torn = checkNotNull(parseKnowledgeHome(fixture("home-response").with("people", JsonPrimitive("?")).with("links", null)))
        assertNotNull(torn.people.problem)
        assertNotNull(torn.links.problem)
        assertEquals(2, torn.aboutYou.items.size)
        assertNull(parseKnowledgeHome(JsonObject(emptyMap())))
    }

    @Test fun aFolderInAStateOfANewerComputerStillSaysItsWords() {
        val folders = fixture("list-folders-response")
        val rows = folders["items"]!!.jsonArray.map { it.jsonObject.with("state", JsonPrimitive("resting")) }
        val page = checkNotNull(parseKnowledgePage(folders.with("items", JsonArray(rows)), KnowledgeListQuery(KnowledgePart.Folders)))
        assertNull((page.items.first() as KnownFolder).state)
        assertEquals("63 of 180 files read", (page.items.first() as KnownFolder).words)
    }

    @Test fun everyListIsReadAsItsOwnKind() {
        for (part in KnowledgePart.entries) {
            val page = checkNotNull(parseKnowledgePage(fixture("list-${part.wire.replace('_', '-')}-response"), KnowledgeListQuery(part))) { part.wire }
            assertEquals(part, page.part)
            assertTrue(page.items.isNotEmpty())
        }
        val links = parseKnowledgePage(fixture("list-links-response"), KnowledgeListQuery(KnowledgePart.Links))!!
        assertEquals(KnownLink("link-1", "Mia", "works at", "The Print Room", "contacts.md"), links.items.single())
        assertEquals("page-2", links.next)
        assertNull(parseKnowledgePage(fixture("list-people-response"), KnowledgeListQuery(KnowledgePart.People))!!.total)
    }

    @Test fun aListThatIsNotTheOneAskedForIsNone() {
        val details = fixture("list-about-you-response")
        assertNull(parseKnowledgePage(details, KnowledgeListQuery(KnowledgePart.People)))
        // The same place again would be read for ever.
        assertNull(parseKnowledgePage(details, KnowledgeListQuery(KnowledgePart.AboutYou, after = "page-3")))
        val twice = details["items"]!!.jsonArray.let { JsonArray(it + it.first()) }
        assertNull(parseKnowledgePage(details.with("items", twice), KnowledgeListQuery(KnowledgePart.AboutYou)))
    }

    @Test fun oneThingIsReadWithAllThereIsAboutIt() {
        val detail = parseKnowledgeItem(fixture("item-about-you-response"), KnowledgeRef(KnowledgePart.AboutYou, "detail-1")) as OpenDetail
        assertEquals("Mia started at The Print Room last week.", detail.source?.words)
        assertEquals(listOf("Mia works at the library"), detail.earlier.map { it.text })
        assertEquals(DetailChat("chat-1", "Dinner on Friday"), detail.chat)
        assertTrue(detail.canChange)
        val folder = parseKnowledgeItem(fixture("item-folder-response"), KnowledgeRef(KnowledgePart.Folders, "folder-2")) as OpenFolder
        assertEquals(63L, folder.filesRead)
        assertNull(folder.lastRead)
        val person = parseKnowledgeItem(fixture("item-person-response"), KnowledgeRef(KnowledgePart.People, "person-1")) as OpenPerson
        assertEquals("person-2", person.maybeSame.single().id)
        // Another folder than the one that was opened.
        assertNull(parseKnowledgeItem(fixture("item-folder-response"), KnowledgeRef(KnowledgePart.Folders, "folder-1")))
        // A detail answers with the version that took its place.
        assertEquals("detail-1", parseKnowledgeItem(fixture("item-about-you-response"), KnowledgeRef(KnowledgePart.AboutYou, "detail-0"))?.row?.id)
    }

    @Test fun resultsKeepTheirOrderAndSayWhereTheyLead() {
        val found = checkNotNull(parseKnowledgeFound(fixture("search-response"), "print room"))
        assertEquals("Some files are still being read.", found.note)
        assertEquals(
            listOf(
                KnowledgeRef(KnowledgePart.AboutYou, "detail-1"), KnowledgeRef(KnowledgePart.Folders, "folder-1"), KnowledgeRef(KnowledgePart.People, "person-1"),
                HitTarget.Project("kitchen"), HitTarget.SavedWork("work-1", 1_798_000_000_000), null,
            ),
            found.items.map { it.open },
        )
        // Nothing of one search is ever shown for another.
        assertNull(parseKnowledgeFound(fixture("search-response"), "print"))
    }

    @Test fun onlyAConfirmedChangeIsOne() {
        val reply = fixture("change-response")
        assertEquals(KnowledgeChanged("Saved as a new version.", "detail-3"), parseKnowledgeChanged(reply))
        assertNull(parseKnowledgeChanged(reply.with("id", JsonNull))?.id)
        assertNull(parseKnowledgeChanged(reply.with("ok", JsonPrimitive(false))))
        assertNull(parseKnowledgeChanged(JsonObject(emptyMap())))
    }

    @Test fun whatCannotBeSavedIsSaidBeforeItIsSent() {
        assertNotNull(KnowledgeChange.Remember("  ").problem())
        assertNull(KnowledgeChange.Remember("é".repeat(1024)).problem())
        assertNotNull(KnowledgeChange.Remember("é".repeat(1025)).problem())
        assertNotNull(KnowledgeChange.Correct("", "Tea").problem())
        changes.values.forEach { assertNull(it.toString(), it.problem()) }
        assertEquals(setOf("remember", "correct"), changes.filterValues { it.addsWords }.keys)
    }

    // ---- The client ----

    private val computer = KnowledgeComputer.lived()
    private val desktop = FakeDesktop().apply { onRead = computer::answer }
    private val client = desktop.client()

    private fun sent(kind: String) = desktop.requests.count { it == "data:$kind" }

    @Test fun anOlderComputerIsAskedForAnUpdateAndKeepsAnsweringTheRest() = runTest {
        desktop.onRead = null
        for (words in listOf("invalid_request", "Malformed remote request.")) {
            desktop.onRead = if (words == "invalid_request") null else ({ throw FakeDesktop.Refusal("invalid_request", words) })
            val reply = client.knowledge() as Outcome.Failed
            assertEquals(ErrorCode.InvalidRequest to KNOWLEDGE_UNSUPPORTED, reply.code to reply.message)
            assertTrue(client.inspect() is Outcome.Ok)
        }
    }

    @Test fun aRefusalOfOneThingIsTheComputersOwn() = runTest {
        val reply = client.knowledgeItem(KnowledgeRef(KnowledgePart.Folders, "gone")) as Outcome.Failed
        assertEquals("That folder is no longer here.", reply.message)
    }

    @Test fun aLookIsAskedAgainAfterALostAnswerAndAChangeNever() = runTest {
        desktop.dropReplyFor = "knowledge"
        assertTrue(client.knowledge() is Outcome.Ok)
        assertEquals(2, sent("knowledge"))
        for ((name, change) in changes) {
            desktop.requests.clear()
            desktop.dropReplyFor = "knowledge_change"
            val reply = client.changeKnowledge(change)
            assertEquals(name, 1, sent("knowledge_change"))
            assertEquals(name, ErrorCode.OutcomeUnknown, (reply as Outcome.Failed).code)
        }
    }

    @Test fun aChangeMayConnectFirstAndWorksWithTheWindowClosed() = runTest {
        desktop.windowClosed = true
        assertEquals(ok(KnowledgeChanged("Saved.", null)), client.changeKnowledge(KnowledgeChange.Remember("Likes jazz")))
        desktop.closeConnections()
        assertTrue(client.changeKnowledge(KnowledgeChange.Remove("tea")) is Outcome.Ok)
        assertEquals(listOf("remember", "remove"), computer.done)
        // Nothing left the phone: this is not a lost answer.
        desktop.closeConnections()
        desktop.unreachable = true
        assertEquals(ErrorCode.Unreachable, (client.changeKnowledge(KnowledgeChange.Remember("Likes tea")) as Outcome.Failed).code)
        assertEquals(2, computer.changes.size)
    }

    @Test fun aDetailThatChangedMeanwhileIsNotCorrected() = runTest {
        computer.correct("tea", "Drinks tea with milk")
        val reply = client.changeKnowledge(KnowledgeChange.Correct("tea", "Drinks no tea")) as Outcome.Failed
        assertEquals(ErrorCode.StaleObservation, reply.code)
        assertEquals(1, sent("knowledge_change"))
    }
}
