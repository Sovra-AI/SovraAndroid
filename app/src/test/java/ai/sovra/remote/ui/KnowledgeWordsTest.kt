package ai.sovra.remote.ui

import ai.sovra.remote.data.KnowledgeList
import ai.sovra.remote.data.KnowledgeSearch
import ai.sovra.remote.data.KnowledgeState
import ai.sovra.remote.data.NEW
import ai.sovra.remote.data.NOT_READ_AGAIN
import ai.sovra.remote.data.OpenedItem
import ai.sovra.remote.data.Sent
import ai.sovra.remote.data.Standing
import ai.sovra.remote.data.SavedAsNew
import ai.sovra.remote.data.UnsavedWords
import ai.sovra.remote.protocol.DetailSource
import ai.sovra.remote.protocol.FolderState
import ai.sovra.remote.protocol.HitGroup
import ai.sovra.remote.protocol.HitTarget
import ai.sovra.remote.protocol.KnowledgeFound
import ai.sovra.remote.protocol.KnowledgeHit
import ai.sovra.remote.protocol.KnowledgeHome
import ai.sovra.remote.protocol.KnowledgePart
import ai.sovra.remote.protocol.KnowledgePeek
import ai.sovra.remote.protocol.KnowledgeRef
import ai.sovra.remote.protocol.KnownFolder
import ai.sovra.remote.protocol.KnownPerson
import ai.sovra.remote.protocol.LibraryKind
import ai.sovra.remote.protocol.MAX_DETAIL_BYTES
import ai.sovra.remote.protocol.MAX_KNOWLEDGE_QUERY
import ai.sovra.remote.protocol.OpenDetail
import ai.sovra.remote.protocol.SavedDetail
import ai.sovra.remote.protocol.Way
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val NOW = 1_800_000_000_000L

private fun detail(id: String, text: String = "Drinks tea without milk") = SavedDetail(id, text, NOW, from = "From the chat “Dinner”")
private fun folder(id: String) = KnownFolder(id, "Recipes", "/home/me/Recipes", FolderState.Read, "128 files read", needsYou = false, keepsUp = true)
private fun person(id: String, name: String = "Mia Ito") = KnownPerson(id, name, "MI", emptyList())

/** What the Knowledge pages show, and in which words. */
class KnowledgeWordsTest {
    private val full = KnowledgeHome(
        remembering = null, waiting = 2,
        aboutYou = KnowledgePeek(14, listOf(detail("tea"), detail("car"), detail("sister"))),
        folders = KnowledgePeek(1, listOf(folder("recipes"))),
        people = KnowledgePeek(38, listOf(person("mia"), person("sam"))),
        links = KnowledgePeek(41),
    )
    private val nothing = KnowledgeHome(null, 0, KnowledgePeek(0), KnowledgePeek(0), KnowledgePeek(0), KnowledgePeek(0))

    private fun keys(state: KnowledgeState, connected: Boolean = true) = knowledgeLines(state, connected).map { it.key }

    // ---- The home page ----

    @Test fun thePartsStandInTheirOrder() {
        val lines = knowledgeLines(KnowledgeState(home = full))
        assertEquals(
            listOf(
                "waiting", "title-about_you", "about_you-tea", "about_you-car", "about_you-sister", "title-folders", "folders-recipes",
                "title-people", "faces", "title-links", "map",
            ),
            lines.map { it.key },
        )
        assertEquals(listOf("See all 14", "See all", "See all 38", null), lines.filterIsInstance<KnowledgeLine.Title>().map(::seeAll))
        assertEquals(listOf("About you", "Folders", "People", "Map"), lines.filterIsInstance<KnowledgeLine.Title>().map { it.part.heading })
    }

    @Test fun aPartWithNothingInItKeepsItsPlace() {
        val lines = knowledgeLines(KnowledgeState(home = nothing))
        assertEquals(
            listOf("title-about_you", "empty-about_you", "title-folders", "empty-folders", "title-people", "empty-people", "title-links", "empty-links"),
            lines.map { it.key },
        )
        assertTrue("nothing leads to an empty list", lines.filterIsInstance<KnowledgeLine.Title>().all { seeAll(it) == null })
    }

    @Test fun aPartThatCannotBeReadSaysSoAndTheOthersStay() {
        val home = full.copy(folders = KnowledgePeek(problem = "Sovra could not read your folders just now. Try again."), links = KnowledgePeek(problem = "Not now."))
        assertEquals(
            listOf("title-folders", "failed-folders", "title-people", "faces", "title-links", "failed-links"),
            keys(KnowledgeState(home = home)).dropWhile { it != "title-folders" },
        )
    }

    @Test fun whatIsNotCountedIsNotNone() {
        val home = nothing.copy(waiting = null, aboutYou = KnowledgePeek(null, listOf(detail("tea"))), links = KnowledgePeek(null))
        val lines = knowledgeLines(KnowledgeState(home = home))
        assertEquals("See all", seeAll(lines.filterIsInstance<KnowledgeLine.Title>().first()))
        assertEquals(KnowledgeLine.Map(null), lines.last())
        assertNull(linksLine(null))
        assertFalse(lines.any { it is KnowledgeLine.Waiting })
    }

    @Test fun beforeTheFirstAnswerItLoadsOrSaysWhyNot() {
        assertEquals(listOf("loading"), keys(KnowledgeState(reading = true)))
        assertEquals(listOf("failed"), keys(KnowledgeState(problem = "Reconnect to your computer and try again.")))
        assertEquals("what was read stays", "failed", keys(KnowledgeState(home = full, problem = "No.")).first())
        assertTrue(keys(KnowledgeState(home = full, problem = "No.")).size > 5)
    }

    @Test fun whileTheComputerIsAwayThePageSaysWhatComesAndRepeatsNoFailure() {
        val away = "Reconnect to your computer and try again."
        assertEquals(listOf("not-yet"), keys(KnowledgeState(problem = away), connected = false))
        assertEquals(listOf("not-yet"), keys(KnowledgeState(), connected = false))
        assertEquals("it is being reached", listOf("loading"), keys(KnowledgeState(reading = true), connected = false))
        val writing = mapOf(NEW to UnsavedWords(text = "Likes jazz"))
        assertEquals(listOf("unsaved-", "not-yet"), keys(KnowledgeState(problem = away, writing = writing), connected = false))
        // What was read stays as it was.
        assertEquals(keys(KnowledgeState(home = full)), keys(KnowledgeState(home = full, problem = away), connected = false))
    }

    @Test fun thatWordsAreKeptIsSaidOnce() {
        val words = UnsavedWords(detail("tea"), "Drinks no tea", standing = Standing.Changed)
        assertTrue(saysKept(words))
        assertFalse("the note says it already", saysKept(words.copy(problem = NOT_READ_AGAIN)))
        assertFalse(saysKept(words.copy(reading = true)))
        assertFalse("nothing was written", saysKept(UnsavedWords(detail("tea"))))
    }

    @Test fun wordsOnlyThisPhoneHasStandAboveEverything() {
        val writing = mapOf("tea" to UnsavedWords(detail("tea"), "Drinks tea with lemon"), NEW to UnsavedWords(text = "Likes jazz"), "car" to UnsavedWords(detail("car")))
        assertEquals(listOf("unsaved-", "unsaved-tea", "waiting"), keys(KnowledgeState(home = full, writing = writing)).take(3))
        assertEquals("also while nothing could be read", listOf("failed", "unsaved-", "unsaved-tea"), keys(KnowledgeState(problem = "No.", writing = writing)))
    }

    @Test fun aLineOfUnsavedWordsAlwaysHasAName() {
        assertEquals("Drinks tea", nameOf(UnsavedWords(detail("tea"), "\n  Drinks tea \nwith lemon")))
        // The box was emptied: what is to be corrected is said instead.
        for (empty in listOf("", " \n ")) assertEquals(detail("tea").text, nameOf(UnsavedWords(detail("tea"), empty)))
        val line = knowledgeLines(KnowledgeState(home = full, writing = mapOf("tea" to UnsavedWords(detail("tea"), "")))).first()
        assertEquals(KnowledgeLine.Unsaved("tea", detail("tea").text), line)
    }

    @Test fun removingIsSaidToStopTheUseAndToDeleteNothing() {
        assertEquals("Sovra stops using it. The words and the chat it came from stay on your computer.", REMOVE_SAYS)
    }

    @Test fun whatNeedsSovrasWindowRestsAndSaysWhy() {
        assertNull(whyNotThere(connected = true, windowClosed = false))
        assertEquals(WINDOW_NEEDED, whyNotThere(connected = false, windowClosed = true))
        assertEquals(NOT_REACHED, whyNotThere(connected = false, windowClosed = false))
    }

    // ---- Results ----

    private fun hit(group: HitGroup, title: String = "A $group") = KnowledgeHit(group, title, "Somewhere", "some words", null)
    private fun found(vararg hits: KnowledgeHit) = KnowledgeSearch("mia", "mia", KnowledgeFound("mia", hits.toList(), null))

    @Test fun theBestMatchStandsFirstAndTheRestIsGatheredByKind() {
        val files = List(5) { hit(HitGroup.Files, "file $it") }
        val lines = foundLines(found(files[0], hit(HitGroup.People), files[1], files[2], files[3], files[4], hit(HitGroup.AboutYou)))
        assertEquals(
            listOf("count", "title-Best match", "hit-0", "title-People", "hit-1", "title-Files", "hit-2", "hit-3", "hit-4", "title-About you", "hit-6"),
            lines.map { it.key },
        )
        // The one on top belongs to them too, so that the number is the one the filter shows.
        assertEquals(FoundLine.Title("Files", HitGroup.Files, 5), lines.first { it.key == "title-Files" })
        assertEquals(FoundLine.Title("People", null, 1), lines.first { it.key == "title-People" })
        assertEquals(FoundLine.Count(7), lines.first())
    }

    @Test fun oneKindIsShownInTheComputersOrder() {
        val search = found(hit(HitGroup.Files, "a"), hit(HitGroup.People), hit(HitGroup.Files, "b"))
        assertEquals(listOf("count", "hit-0", "hit-2"), foundLines(search.copy(group = HitGroup.Files)).map { it.key })
        assertEquals(listOf(FoundLine.NoMatch("mia", HitGroup.Projects)), foundLines(search.copy(group = HitGroup.Projects)))
    }

    @Test fun lookingNoMatchAndFailedAreThreeThings() {
        assertEquals(listOf(FoundLine.Looking), foundLines(KnowledgeSearch("mia", "mia", looking = true)))
        assertEquals(listOf(FoundLine.NoMatch("mia", null)), foundLines(found()))
        assertEquals(listOf(FoundLine.Failed("No.")), foundLines(KnowledgeSearch("mia", "mia", problem = "No.")))
        val note = "Some folders are not fully read, so something may be missing."
        assertEquals(
            listOf(FoundLine.NoMatch("mia", null), FoundLine.Told(note)),
            foundLines(KnowledgeSearch("mia", "mia", KnowledgeFound("mia", emptyList(), note))),
        )
        assertFalse("no match is not nothing saved", noMatch("mia").contains("saved"))
        assertEquals("No match for “mia” in Files.", noMatch("mia", HitGroup.Files))
    }

    @Test fun olderResultsStayWhileNewerWordsAreLookedFor() {
        val search = found(hit(HitGroup.People)).copy(typed = "mia i", words = "mia i", looking = true)
        assertEquals(listOf("count", "title-Best match", "hit-0"), foundLines(search).map { it.key })
    }

    @Test fun aResultOpensAsWhatItIsOrShowsItsWordingFirst() {
        val detail = KnowledgeRef(KnowledgePart.AboutYou, "tea")
        val folder = KnowledgeRef(KnowledgePart.Folders, "recipes")
        assertEquals(KnowledgeOpen.Item(detail), opens(hit(HitGroup.AboutYou).copy(open = detail)))
        val file = hit(HitGroup.Files).copy(open = folder)
        assertEquals("the folder is not what was found", KnowledgeOpen.Result(file), opens(file))
        val work = hit(HitGroup.SavedWork, "Birthday plan").copy(open = HitTarget.SavedWork("plan-1", 5))
        assertEquals(KnowledgeOpen.Result(work), opens(work))
        workOf(work)!!.run { assertEquals(listOf("plan-1", "Birthday plan", LibraryKind.Saved, 5L), listOf(id, title, kind, updated)) }
        assertNull(workOf(file))
    }

    @Test fun aTaskOpensItsProjectUnderTheNameOfTheProject() {
        val task = hit(HitGroup.Projects, "Buy chairs")
        fun title(open: HitTarget.Project) = projectOf(task.copy(open = open), open).run { assertEquals("garden", id); name }
        assertEquals("Garden party", title(HitTarget.Project("garden", "Garden party")))
        assertEquals("a computer that does not say it", "Buy chairs", title(HitTarget.Project("garden")))
    }

    @Test fun theWordingIsNotSaidTwice() {
        assertEquals("Recipes\n“Mia started last week.”", hitLine(KnowledgeHit(HitGroup.Files, "contacts.md", "Recipes", " Mia started last week. ", null)))
        assertEquals("About you", hitLine(KnowledgeHit(HitGroup.AboutYou, "Drinks tea", "About you", "drinks tea", null)))
        assertEquals("", hitLine(KnowledgeHit(HitGroup.People, "Mia", "", "", null)))
    }

    // ---- Lists and rows ----

    @Test fun anEmptyListIsNotALookThatFoundNothing() {
        assertNull("not read yet", nothingIn(KnowledgePart.People, KnowledgeList(reading = true)))
        assertEquals(nothingYet(KnowledgePart.People), nothingIn(KnowledgePart.People, KnowledgeList(asked = "")))
        assertEquals(noMatch("zz"), nothingIn(KnowledgePart.People, KnowledgeList("zz", "zz", asked = "zz")))
        assertNull(nothingIn(KnowledgePart.People, KnowledgeList("zz", "zz", asked = "")))
        assertNull(nothingIn(KnowledgePart.People, KnowledgeList(asked = "", problem = "No.")))
    }

    @Test fun aShortListHasNoSearch() {
        assertFalse(searchesList(KnowledgeList(total = 8, asked = "")))
        assertTrue(searchesList(KnowledgeList(total = 9, asked = "")))
        assertTrue(searchesList(KnowledgeList(next = "x", asked = "")))
        assertTrue(searchesList(KnowledgeList(typed = "z", total = 0)))
    }

    @Test fun aRowSaysWhereItIsFromAndWhen() {
        assertEquals("From the chat “Dinner” · Today", detailLine(detail("tea"), NOW))
        assertEquals("No longer used · Yesterday", detailLine(SavedDetail("a", "b", NOW - 86_400_000, current = false), NOW))
        assertEquals("WhatsApp, email", waysLine(listOf(Way("whatsapp", "+44 1"), Way("whatsapp", "+44 2"), Way("email", "m@example.org"))))
        assertEquals("Phone", waysLine(listOf(Way("phone", "+44 1"))))
        assertEquals("Carrier pigeon", waysLine(listOf(Way("carrier_pigeon", "x"))))
        assertNull(waysLine(emptyList()))
        assertEquals(listOf("1 thing Sovra noticed", "2 things Sovra noticed"), listOf(1L, 2L).map(::noticed))
        assertEquals(listOf("1 link", "41 links"), listOf(1L, 41L).map(::linksLine))
    }

    @Test fun somebodyHasAFaceOfTheirOwn() {
        assertEquals("MI", initialsOf(person("a")))
        assertEquals("ÉL", initialsOf(person("a", "élodie  laurent marie").copy(initials = "")))
        assertEquals("🌷", initialsOf(person("a", "🌷").copy(initials = " ")))
        val tones = List(200) { toneOf("person-$it", 7) }
        assertEquals("the neutral one stays free", (0..5).toSet(), tones.toSet())
        assertEquals(toneOf("mia", 7), toneOf("mia", 7))
    }

    @Test fun facesStandInRowsOfAboutTheSameLength() {
        assertEquals(6, facesBeside(6, 8))
        assertEquals("three and three, not four and two", 3, facesBeside(6, 4))
        assertEquals(3, facesBeside(5, 4))
        assertEquals(4, facesBeside(4, 4))
        assertEquals(1, facesBeside(3, 0))
        assertEquals(1, facesBeside(0, 4))
    }

    @Test fun theBoxTakesOneLineAndNoMoreThanIsLookedFor() {
        assertEquals("one two ", searchable("one\ntwo\t"))
        val long = "🌷".repeat(MAX_KNOWLEDGE_QUERY + 1)
        assertEquals("🌷".repeat(MAX_KNOWLEDGE_QUERY), searchable(long))
    }

    @Test fun whatIsKnownOfAThingIsThereBeforeTheAnswer() {
        val ref = KnowledgeRef(KnowledgePart.AboutYou, "tea")
        assertNull(KnowledgeState().rowOf(ref))
        assertEquals("tea", KnowledgeState(home = full).rowOf(ref)?.id)
        val newest = detail("tea", "Drinks tea with lemon")
        val opened = KnowledgeState(home = full, opened = mapOf(ref to OpenedItem(OpenDetail(newest, null, emptyList(), null, true))))
        assertEquals(newest, opened.rowOf(ref))
        assertEquals("zoe", KnowledgeState(lists = mapOf(KnowledgePart.People to KnowledgeList(items = listOf(person("zoe"))))).rowOf(KnowledgeRef(KnowledgePart.People, "zoe"))?.id)
    }

    @Test fun aDetailSaysWhyItCannotBeChangedAndItsSourceOnlyWhereThatSaysMore() {
        val row = detail("tea")
        val open = OpenDetail(row, DetailSource("I drink tea without milk, always have.", NOW), emptyList(), null, canChange = true)
        assertNull(fixedFor(open))
        assertTrue(fixedFor(open.copy(canChange = false))!!.startsWith("You said this in a chat."))
        val old = open.copy(row = row.copy(current = false), canChange = false)
        assertTrue(fixedFor(old)!!.startsWith("This was corrected or removed."))
        assertTrue(fixedFor(old.copy(now = "tea+"))!!.startsWith("This was corrected since."))
        assertEquals(open.source, sourceOf(open))
        assertNull(sourceOf(open.copy(source = DetailSource(" Drinks tea\nwithout milk ", NOW))))
        assertNull(sourceOf(open.copy(source = null)))
    }

    @Test fun whatWasOnlySaidOpensAsAPageThatSaysWhyItStays() {
        val said = KnowledgeRef(KnowledgePart.AboutYou, "said:episode:9")
        val hit = KnowledgeHit(HitGroup.AboutYou, "You said", "About you", "Mia turns 30 on 4 May.", said)
        assertEquals(KnowledgeOpen.Item(said), opens(hit))
        val open = OpenDetail(detail(said.id, hit.words), DetailSource(hit.words, NOW), emptyList(), null, canChange = false)
        assertEquals("You said this in a chat. It is not a saved detail, so there is nothing to correct or remove here.", fixedFor(open))
        assertNull("its own words are not shown twice", sourceOf(open))
        assertEquals("You said", openedTitle(said))
        assertEquals("Saved detail", openedTitle(said.copy(id = "fact:b")))
    }

    @Test fun whatCameOfSomethingSaidMayBeGoneWhileASavedDetailSaysSoOfItself() {
        fun gone(id: String) = fixedFor(OpenDetail(detail(id).copy(current = false), null, emptyList(), null, canChange = false))
        assertEquals("You said this in a chat. What Sovra learned from it was corrected or removed since.", gone("said:episode:9"))
        assertEquals("This was corrected or removed. It is kept so that you can see what it said.", gone("fact:b"))
    }

    // ---- What became of written words ----

    @Test fun everythingThatCanHappenToWordsHasItsSentenceAndItsWayOut() {
        val words = UnsavedWords(detail("tea"), "Drinks tea with lemon")
        assertNull(noteOn(words))
        assertNull("an empty box is no mistake", noteOn(UnsavedWords()))
        assertTrue(noteOn(words.copy(sent = Sent.OnItsWay)) is WordsNote.Busy)
        assertTrue(noteOn(words.copy(sent = Sent.Looking)) is WordsNote.Busy)
        assertTrue(noteOn(words.copy(sent = Sent.Unsure)) is WordsNote.LookUp)
        assertTrue(noteOn(words.copy(sent = Sent.NotThere)) is WordsNote.SendAgain)
        assertTrue(noteOn(words.copy(standing = Standing.Changed)) is WordsNote.ReadAgain)
        assertTrue(noteOn(words.copy(standing = Standing.Changed, reading = true)) is WordsNote.Busy)
        assertTrue(noteOn(words.copy(standing = Standing.Gone)) is WordsNote.Gone)
        assertEquals(WordsNote.Problem("No."), noteOn(words.copy(problem = "No.")))
        // A grey button alone would not say why.
        assertTrue(noteOn(UnsavedWords(text = "a".repeat(MAX_DETAIL_BYTES + 1))) is WordsNote.Problem)
    }

    // ---- Where the person is ----

    private val tea = KnowledgeOpen.Item(KnowledgeRef(KnowledgePart.AboutYou, "tea"))
    private val mia = KnowledgeOpen.Item(KnowledgeRef(KnowledgePart.People, "mia"))

    @Test fun backGoesOneStepAtATimeAndThenOut() {
        val places = KnowledgePlaces()
        places.start()
        var searching = true
        fun back() = places.back(searching) { searching = false }
        places.choose(mia)
        places.further(KnowledgeOpen.Item(KnowledgeRef(KnowledgePart.People, "mia-work")))
        assertEquals("Back", places.backFromItem(searching))
        assertTrue(back())
        assertEquals(mia, places.front)
        assertEquals("Back to the results", places.backFromItem(searching))
        assertTrue(back())
        assertNull(places.front)
        assertTrue("the results make way for the page", searching && back() && !searching)
        places.showAll(KnowledgePart.People)
        places.choose(mia)
        assertEquals("Back to People", places.backFromItem(searching))
        assertTrue(back() && back())
        assertNull(places.part)
        assertEquals("Back to Knowledge", places.backFromItem(searching))
        assertFalse("out of Knowledge", back())
        assertTrue("which is for the screen to do", places.open)
    }

    @Test fun choosingInTheListTakesThePlaceOfWhatIsOpen() {
        val places = KnowledgePlaces()
        places.choose(tea)
        places.further(mia)
        places.choose(tea)
        places.choose(KnowledgeOpen.Result(hit(HitGroup.Files)))
        places.further(tea)
        assertEquals("Back to the result", places.backFromItem(searching = false))
        places.choose(tea)
        assertTrue(places.back(searching = false) {})
        assertNull("one step, as it was chosen in the list", places.front)
    }

    @Test fun savedWorkStartsAtItsBeginningAndKeepsItsPlaceWhileItIsOpen() {
        val places = KnowledgePlaces()
        val work = KnowledgeOpen.Work(workOf(hit(HitGroup.SavedWork).copy(open = HitTarget.SavedWork("plan-1", 5)))!!)
        places.further(work)
        places.readerOffsets = listOf(0L, 4096L)
        places.further(work)
        assertEquals(listOf(0L, 4096L), places.readerOffsets)
        places.close()
        places.further(work)
        assertEquals(listOf(0L), places.readerOffsets)
    }

    @Test fun aListIsNewAndKeepsItsPlaceWhileItIsTheSame() {
        val places = KnowledgePlaces()
        places.showAll(KnowledgePart.People)
        places.list.list.requestScrollToItem(7, 3)
        places.letGo()
        assertEquals("a screen that was made anew", 7 to 3, places.list.list.run { firstVisibleItemIndex to firstVisibleItemScrollOffset })
        places.showAll(KnowledgePart.Folders)
        assertEquals(0, places.list.list.firstVisibleItemIndex)
    }

    @Test fun whatWasRemovedIsNotOpenAnyMoreAndACorrectionStays() {
        val places = KnowledgePlaces()
        places.choose(mia)
        places.further(tea)
        places.forget(KnowledgeState(removed = setOf("mia")))
        assertEquals("a person with the same name is somebody else", tea, places.front)
        places.forget(KnowledgeState(removed = setOf("tea")))
        assertEquals(mia, places.front)
        places.choose(tea)
        val corrected = KnowledgeState(newer = mapOf("tea" to "tea+"))
        assertTrue(places.shows(corrected, opens(KnowledgePart.AboutYou, detail("tea+"))))
        assertFalse(places.shows(corrected, opens(KnowledgePart.AboutYou, detail("car"))))
        // Corrected and then removed on the same page: what was removed has the new name.
        places.forget(corrected.copy(removed = setOf("tea+")))
        assertNull(places.front)
    }

    @Test fun whatIsNoLongerUsedCanStillBeReadWhereItWasChosen() {
        val places = KnowledgePlaces()
        val removed = opens(KnowledgePart.AboutYou, detail("tea").copy(current = false))
        places.choose(removed)
        places.forget(KnowledgeState(removed = setOf("tea")))
        assertEquals(removed, places.front)
    }

    @Test fun whatWasSavedAsSomethingNewIsOpenedInPlaceOfWhatIsGone() {
        val places = KnowledgePlaces()
        places.showAll(KnowledgePart.AboutYou)
        places.choose(mia)
        places.further(tea)
        assertFalse(places.toNew(KnowledgeState(), SavedAsNew("tea", "d5")))
        assertEquals(KnowledgeOpen.Item(KnowledgeRef(KnowledgePart.AboutYou, "d5")), places.front)
        places.close()
        assertEquals("Back does not lead to what is gone", mia, places.front)
        // It was opened under the name it had before a correction, or chosen among what is no longer used.
        for (open in listOf(tea, tea.copy(old = true))) {
            places.choose(open)
            places.toNew(KnowledgeState(newer = mapOf("tea" to "tea+")), SavedAsNew(if (open.old) "tea" else "tea+", "d5"))
            assertEquals("d5", (places.front as KnowledgeOpen.Item).ref.id)
        }
    }

    @Test fun whereTheComputerDoesNotNameTheNewDetailTheListShowsIt() {
        val places = KnowledgePlaces()
        places.choose(tea)
        assertTrue("it is to be read", places.toNew(KnowledgeState(), SavedAsNew("tea", null)))
        assertEquals(KnowledgePart.AboutYou to null, places.part to places.front)
        // Whoever went on meanwhile stays where they are.
        places.toHome()
        places.choose(mia)
        assertFalse(places.toNew(KnowledgeState(), SavedAsNew("tea", null)))
        assertFalse(places.toNew(KnowledgeState(), SavedAsNew("tea", "d5")))
        assertEquals(null to mia, places.part to places.front)
    }

    @Test fun anOldVersionThatWasChosenItselfIsTheOneThatIsShown() {
        val corrected = KnowledgeState(newer = mapOf("tea" to "tea+"))
        val old = opens(KnowledgePart.AboutYou, detail("tea").copy(current = false))
        val now = opens(KnowledgePart.AboutYou, detail("tea+"))
        assertEquals("tea", corrected.shown(old).id)
        assertEquals("tea+", corrected.shown(tea).id)
        val places = KnowledgePlaces()
        places.choose(old)
        assertTrue(places.shows(corrected, old))
        assertFalse("only one line of the list is the open one", places.shows(corrected, now))
        places.further(now)
        places.close()
        assertEquals("back to the old version", old, places.front)
    }

    @Test fun unsavedWordsLeadToWhereTheyAreWritten() {
        val places = KnowledgePlaces()
        places.goOn("tea")
        assertEquals(tea, places.front)
        places.goOn(NEW)
        assertEquals(KnowledgePart.AboutYou, places.part)
        assertTrue(places.writes)
        assertNull(places.front)
    }

    @Test fun aChatThatWasReachedFromHereLeadsBackOnce() {
        val places = KnowledgePlaces()
        places.start()
        places.choose(tea)
        places.toChat()
        assertTrue(places.inChat && places.open)
        places.forgetWay()
        assertFalse(places.inChat)
        assertEquals("as it was left", tea, places.front)
        places.leave()
        places.comeBack()
        assertEquals(tea, places.front)
        places.start()
        assertNull("from the list in More it starts at its top", places.front)
    }
}
