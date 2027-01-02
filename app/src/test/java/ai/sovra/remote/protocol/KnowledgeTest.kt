package ai.sovra.remote.protocol

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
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

    private val mia = KnownPerson("person-1", "Mia Ito", "MI", listOf(Way("whatsapp", "+44 7700 900123"), Way("email", "mia@example.com")))

    @Test fun theHomePageIsRead() {
        val home = checkNotNull(parseKnowledgeHome(fixture("home-response")))
        assertEquals(Remembering(on = true, canChange = true, words = "Ready to remember useful details."), home.remembering)
        assertEquals(1L, home.waiting)
        assertEquals(1L, home.aboutYou.total)
        assertEquals(listOf(SavedDetail("fact:c", "Mia's birthday is 4 May", 1_800_000_000_000, from = "From the chat “Birthday plans”")), home.aboutYou.items)
        assertEquals(listOf(FolderState.Failed to true, FolderState.Read to false), home.folders.items.map { it.state to it.needsYou })
        assertEquals(listOf(mia), home.people.items)
        assertEquals(41L, home.links.total)
    }

    @Test fun aPartThatCannotBeReadKeepsItsPlaceAndLeavesTheOthers() {
        val home = checkNotNull(parseKnowledgeHome(fixture("home-problem-response")))
        assertEquals("Sovra could not read your saved details just now. Try again.", home.aboutYou.problem)
        assertFalse(home.aboutYou.empty)
        assertEquals(2, home.folders.items.size)
        val none = Json.parseToJsonElement("""{"total": 0, "items": []}""")
        val some = checkNotNull(parseKnowledgeHome(fixture("home-response").with("people", none).with("links", Json.parseToJsonElement("""{"total": null}"""))))
        assertTrue(some.people.empty)
        // Not known is not none.
        assertNull(some.links.total)
        assertNull(some.links.problem)
        val torn = checkNotNull(parseKnowledgeHome(fixture("home-response").with("people", JsonPrimitive("?")).with("links", null)))
        assertNotNull(torn.people.problem)
        assertNotNull(torn.links.problem)
        assertEquals(1, torn.aboutYou.items.size)
        assertNull(parseKnowledgeHome(JsonObject(emptyMap())))
    }

    @Test fun aFolderInAStateOfANewerComputerStillSaysItsWords() {
        val folders = fixture("list-folders-response")
        val rows = folders["items"]!!.jsonArray.map { it.jsonObject.with("state", JsonPrimitive("resting")) }
        val page = checkNotNull(parseKnowledgePage(folders.with("items", JsonArray(rows)), KnowledgeListQuery(KnowledgePart.Folders)))
        assertNull((page.items.first() as KnownFolder).state)
        assertEquals("128 files read", (page.items.first() as KnownFolder).words)
    }

    @Test fun everyListIsReadAsItsOwnKind() {
        val pages = KnowledgePart.entries.associateWith { part ->
            checkNotNull(parseKnowledgePage(fixture("list-${part.wire.replace('_', '-')}-response"), KnowledgeListQuery(part))) { part.wire }
        }
        pages.forEach { (part, page) -> assertEquals(part, page.part) }
        assertEquals(listOf(KnownLink("relation-1-0", "Mia", "works at", "The Print Room", "contacts.md")), pages.getValue(KnowledgePart.Links).items)
        assertEquals(listOf(mia), pages.getValue(KnowledgePart.People).items)
        assertEquals(
            listOf(WaitingDetail("4", "Mia works at The Print Room", "contacts.md", "Mia Ito, The Print Room, since May.")),
            pages.getValue(KnowledgePart.Waiting).items,
        )
        // How many there are is not known while the earlier ones are among them.
        val details = pages.getValue(KnowledgePart.AboutYou)
        assertEquals(null to "1798000000000:fact:a", details.total to details.next)
        assertEquals(listOf(true, false), details.items.map { (it as SavedDetail).current })
    }

    @Test fun aListThatIsNotTheOneAskedForIsNone() {
        val details = fixture("list-about-you-response")
        assertNull(parseKnowledgePage(details, KnowledgeListQuery(KnowledgePart.People)))
        // The same place again would be read for ever.
        assertNull(parseKnowledgePage(details, KnowledgeListQuery(KnowledgePart.AboutYou, after = "1798000000000:fact:a")))
        val twice = details["items"]!!.jsonArray.let { JsonArray(it + it.first()) }
        assertNull(parseKnowledgePage(details.with("items", twice), KnowledgeListQuery(KnowledgePart.AboutYou)))
    }

    @Test fun oneThingIsReadWithAllThereIsAboutIt() {
        val detail = parseKnowledgeItem(fixture("item-about-you-response"), KnowledgeRef(KnowledgePart.AboutYou, "fact:c")) as OpenDetail
        assertEquals(DetailSource("By the way, Mia turns 30 on 4 May.", 1_799_999_000_000), detail.source)
        assertEquals(listOf("Mia's birthday is 3 May"), detail.earlier.map { it.text })
        assertEquals(DetailChat("chat-1", "Birthday plans"), detail.chat)
        assertTrue(detail.canChange)
        // A computer that does not say it, and one that says there is none, mean the same.
        assertNull(detail.now)
        val folder = parseKnowledgeItem(fixture("item-folder-response"), KnowledgeRef(KnowledgePart.Folders, "root-2")) as OpenFolder
        assertEquals(FolderState.Stopped, folder.row.state)
        assertEquals(listOf("letters.pdf: this file is locked with a password"), folder.problems)
        // How many files were read is not known. That is not none.
        assertNull(folder.filesRead)
        assertEquals(1_800_000_000_000, folder.lastRead)
        val person = parseKnowledgeItem(fixture("item-person-response"), KnowledgeRef(KnowledgePart.People, "person-1")) as OpenPerson
        assertEquals(mia to "person-2", person.row to person.maybeSame.single().id)
        // Another folder than the one that was opened.
        assertNull(parseKnowledgeItem(fixture("item-folder-response"), KnowledgeRef(KnowledgePart.Folders, "root-1")))
    }

    private val corrected = fixture("item-corrected-response")
    private val before = KnowledgeRef(KnowledgePart.AboutYou, "fact:b")

    @Test fun theChatOfADetailNamesItsProject() {
        fun read(chat: JsonObject) = parseKnowledgeItem(corrected.with("chat", chat), before) as OpenDetail?
        val chat = corrected["chat"]!!.jsonObject
        assertEquals(DetailChat("chat-2", "Garden party", "garden"), read(chat)?.chat)
        // An ordinary chat, and a computer that does not say it.
        for (none in listOf(JsonNull, null)) assertEquals(DetailChat("chat-2", "Garden party"), read(chat.with("project", none))?.chat)
        for (torn in listOf(JsonPrimitive(7), JsonPrimitive(""), JsonPrimitive("../garden"))) assertNull(read(chat.with("project", torn)))
    }

    @Test fun anOldVersionSaysWhatStandsInItsPlace() {
        val old = parseKnowledgeItem(corrected, before) as OpenDetail
        assertEquals("fact:b" to "fact:c", old.row.id to old.now)
        assertEquals("Mia's birthday is 3 May", old.row.text)
        assertFalse(old.row.current || old.canChange)
        // It was removed, or the computer does not say.
        for (none in listOf(JsonNull, null)) assertNull((parseKnowledgeItem(corrected.with("now", none), before) as OpenDetail).now)
        for (torn in listOf(JsonPrimitive(7), JsonPrimitive(""))) assertNull(parseKnowledgeItem(corrected.with("now", torn), before))
    }

    @Test fun resultsKeepTheirOrderAndSayWhereTheyLead() {
        val found = checkNotNull(parseKnowledgeFound(fixture("search-response"), "Mia birthday"))
        assertEquals("Some folders are not fully read, so something may be missing.", found.note)
        assertEquals(
            listOf(
                KnowledgeRef(KnowledgePart.AboutYou, "fact:c"), KnowledgeRef(KnowledgePart.Folders, "root-1"), KnowledgeRef(KnowledgePart.People, "person-1"),
                HitTarget.Project("garden", "Garden party"), HitTarget.SavedWork("artifact-1", 1_800_000_000_000), KnowledgeRef(KnowledgePart.AboutYou, "said:episode:9"),
            ),
            found.items.map { it.open },
        )
        // A result may lead nowhere. Its wording is there all the same.
        val first = fixture("search-response").let { all -> all.with("items", JsonArray(listOf(all["items"]!!.jsonArray.first().jsonObject.with("open", JsonNull)))) }
        assertNull(parseKnowledgeFound(first, "Mia birthday")!!.items.single().open)
        // Nothing of one search is ever shown for another.
        assertNull(parseKnowledgeFound(fixture("search-response"), "Mia"))
    }

    @Test fun aResultInsideAProjectNamesTheProject() {
        val all = fixture("search-response")
        fun opens(target: JsonObject): HitTarget? {
            val task = all["items"]!!.jsonArray.first().jsonObject.with("group", JsonPrimitive("projects")).with("title", JsonPrimitive("Buy chairs"))
            return parseKnowledgeFound(all.with("items", JsonArray(listOf(task.with("open", target)))), "Mia birthday")!!.items.single().open
        }
        val garden = buildJsonObject { put("project", "garden"); put("project_name", "Garden party") }
        assertEquals(HitTarget.Project("garden", "Garden party"), opens(garden))
        // A computer that does not say it, or has nothing to say.
        assertEquals(HitTarget.Project("garden", null), opens(JsonObject(garden - "project_name")))
        for (none in listOf(JsonNull, JsonPrimitive(" "))) assertEquals(HitTarget.Project("garden", null), opens(garden.with("project_name", none)))
    }

    @Test fun onlyAConfirmedChangeIsOne() {
        val reply = fixture("change-response")
        assertEquals(KnowledgeChanged("Saved as a new version.", "fact:d"), parseKnowledgeChanged(reply))
        assertEquals(KnowledgeChanged("Sovra no longer uses this. The words and the chat stay on your computer.", null), parseKnowledgeChanged(fixture("change-done-response")))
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

    /** The result of the computer's own example leads to something that was said and never saved. */
    @Test fun whatWasOnlySaidOpensFromAResultAndCannotBeChanged() = runTest {
        computer.said += KnowledgeComputer.Detail("said:episode:9", "Mia turns 30 on 4 May.", 1_799_999_000_000)
        desktop.onRead = { if (it.textField("kind") == "knowledge_search") fixture("search-response") else computer.answer(it) }
        val hit = (client.knowledgeSearch("Mia birthday") as Outcome.Ok).value.items.last()
        val ref = hit.open as KnowledgeRef
        assertEquals(KnowledgeRef(KnowledgePart.AboutYou, "said:episode:9"), ref)
        val opened = (client.knowledgeItem(ref) as Outcome.Ok).value as OpenDetail
        assertEquals("said:episode:9", computer.asked.last().textField("id"))
        assertEquals(ref.id to hit.words, opened.row.id to opened.row.text)
        assertTrue(opened.row.current)
        assertFalse(opened.canChange)
        assertNull(opened.now)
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
        assertEquals(ok(KnowledgeChanged("Saved.", "d5")), client.changeKnowledge(KnowledgeChange.Remember("Likes jazz")))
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
