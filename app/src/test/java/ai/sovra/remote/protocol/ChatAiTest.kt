package ai.sovra.remote.protocol

import kotlinx.serialization.json.Json
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/*
 * Your chat AI, the first part of Models, as a phone reads and presses it, from real
 * observations written by SovraHarness (`crates/sovra-ui/tests/styling/chat_ai_phone.rs`)
 * and copied here unchanged into `app/src/sharedTest/resources/fixtures/my-ais/`. The
 * harness kept the files' names from when this was a page of its own, so the phone apps
 * find them where they did. SovraiOS tests the same observations.
 */
private fun observed(name: String): InspectResult {
    val text = checkNotNull(ChatAiTest::class.java.getResource("/fixtures/my-ais/$name.json")) { "$name.json is missing" }.readText()
    return checkNotNull(parseInspect(Json.parseToJsonElement(text))) { "$name.json is not an observation" }
}

/**
 * An older computer's page of its own for this (Chat, Change AI and the same pickers),
 * kept from before it moved into Models so the phone keeps working with it. Not rewritten
 * by the harness.
 */
private const val OLDER = "my-ais-older"

private fun pickers(page: SovraPage): Map<String, String?> =
    page.items.filterIsInstance<PageItem.Picker>().associate { it.name to it.value }

private fun actions(page: SovraPage): List<String> = page.items.filterIsInstance<PageItem.Action>().map { it.element.describe() }

private fun choices(page: SovraPage): List<Pair<String, Boolean>> =
    page.items.filterIsInstance<PageItem.Choice>().map { it.element.describe() to it.chosen }

private fun headings(page: SovraPage): List<String> = page.items.filterIsInstance<PageItem.Heading>().map { it.text }

private fun texts(page: SovraPage): List<String> = page.items.filterIsInstance<PageItem.Text>().map { it.text }

private fun element(view: InspectResult, role: String, label: String): UiElement =
    checkNotNull(view.elements.firstOrNull { it.role == role && it.label == label }) { "no $role $label" }

private const val LAYA = "Laya, on this computer. A small sorting AI built into Sovra. Reads 100+ languages. Nothing leaves your computer."
private const val QUICK = "Quick rules. Instant. Looks at length, code and words such as \"prove\" or \"quickly\"."
private const val QUESTION = "Type a question to see how it is sorted"
private const val CHANGE = "Change the selected AI"
private const val FILES = "Models for files (optional)"
private const val USE_DEEP = "Use Deep thinker. Price not listed. What it is good for is not listed."
private const val USE_QUICK = "Use Quick helper. Price not listed. What it is good for is not listed."

private val THINKING = mapOf(
    "Chat AI thinking" to "AI decides",
    "AI for simple questions" to "Use my chat AI",
    "AI for medium questions" to "Use my chat AI",
    "AI for complex questions" to "Use my chat AI",
    "Thinking for simple questions" to "No thinking",
    "Thinking for medium questions" to "AI decides",
    "Thinking for complex questions" to "Think hard",
)

/**
 * The page with **Change the selected AI** pressed, as the computer shows it: the button
 * says it is `checked` and the other AIs are listed under it, each a button named
 * `Use <name>. <cost>. <good for>`. The harness keeps no observation of this state, so it
 * is the real page with those buttons added and everything below moved down to make room.
 */
private fun withTheOtherAisListed(view: InspectResult): InspectResult {
    val change = element(view, "Button", CHANGE)
    val under = change.bounds.y + change.bounds.height
    val rows = listOf(USE_DEEP, USE_QUICK).mapIndexed { at, label ->
        UiElement(
            target = "use-$at", label = label, role = "Button", visible = true, disabled = null,
            checked = null, selected = null, expanded = null,
            bounds = Bounds(401.0, under + 8.0 + at * 44.0, 734.0, 36.0),
        )
    }
    val room = rows.size * 44.0
    val moved = view.elements.map {
        when {
            it.target == change.target -> it.copy(checked = true)
            it.bounds.x >= 384.0 && it.bounds.y >= under -> it.copy(bounds = it.bounds.copy(y = it.bounds.y + room))
            else -> it
        }
    }
    return view.copy(elements = moved + rows, total = moved.size + rows.size)
}

/** The page moves by what was scrolled; what comes inside its frame shows. */
private fun FakeDesktop.scrollsLikeThePage(frame: UiElement) {
    onDeliver = { input ->
        if (input.action == "scroll" && input.target == frame.target) {
            val shift = (input.lines ?: 0) * 20.0
            for (one in elements.toList()) {
                if (one.target == frame.target || one.bounds.x < frame.bounds.x) continue
                val y = one.bounds.y + shift
                val inside = y >= frame.bounds.y && y + one.bounds.height <= frame.bounds.y + frame.bounds.height
                replace(one, one.copy(visible = inside, bounds = one.bounds.copy(y = y)))
            }
        }
    }
}

class ChatAiTest {
    @Test
    fun moreListsModelsAndNoPageOfItsOwnForTheChatAi() {
        for (name in listOf("my-ais", "my-ais-picker-open", "my-ais-sorting", "my-ais-tested")) {
            val view = observed(name)
            val listed = directoryEntries(view)
            assertTrue(name, listed.any { it.id == "Models" && it.active })
            assertTrue(name, listed.none { it.id.startsWith("My AI") || it.label.startsWith("My AI") })
            assertTrue(name, pages(view).none { it.label?.startsWith("My AI") == true })
            assertEquals(name, "Models", view.activeTab)
            assertEquals(name, "Models", openPage(view).title)
        }
    }

    @Test
    fun readsYourChatAiAtTheTopOfModelsWithWhatEachControlIsSetTo() {
        val view = observed("my-ais")
        val page = openPage(view)
        assertEquals("Models", page.title)
        // The page names the part that scrolls, so it is read whole.
        assertEquals("Models", pageScroller(view)?.label)
        assertEquals(THINKING, pickers(page))
        // Words people read on the computer are read on the phone too.
        assertEquals(
            listOf(
                "Your chat AI", "How long your chat AI thinks", "Simple questions", "Medium questions", "Complex questions",
                "Browse all models",
            ),
            headings(page),
        )
        // The chat AI: that it is ready, its name, its cost and what it is good for.
        val said = texts(page)
        val ready = said.indexOf("Ready to answer in Chat")
        assertTrue(ready >= 0)
        assertEquals(
            listOf("Garden writer", "Price not listed", "What it is good for is not listed."),
            said.subList(ready + 1, ready + 4),
        )
        // Go to chat is a button to press. Change the selected AI says whether its list is
        // open, so it is a row that can show a tick; it is pressed like any other.
        assertTrue(actions(page).contains("Go to chat"))
        assertEquals(listOf(CHANGE to false, FILES to false), choices(page))
        assertTrue(actions(page).containsAll(listOf("API keys", "Open the full list of models")))
        // Browse all models names a button at the top and a heading at the end: both are read.
        assertTrue(actions(page).contains("Browse all models"))
        assertEquals("Browse all models", headings(page).last())
        // The older page's names for these are gone.
        assertFalse(actions(page).contains("Chat"))
        assertFalse(actions(page).contains("Change AI"))
        val toggle = page.items.filterIsInstance<PageItem.Toggle>()
        assertEquals("Choose an AI by how hard the question is", toggle.first().element.describe())
        assertFalse(toggle.first().on)
        // In reading order: the chat AI first, then how long it thinks, then each difficulty.
        val order = page.items.map { it.key }
        fun at(role: String, label: String) = order.indexOf(element(view, role, label).target).also { assertTrue(label, it >= 0) }
        assertTrue(at("Heading", "Your chat AI") < at("Button", "Go to chat"))
        assertTrue(at("Button", "Go to chat") < at("Button", CHANGE))
        assertTrue(at("Button", CHANGE) < at("Heading", "How long your chat AI thinks"))
        assertTrue(at("ComboBox", "Chat AI thinking: AI decides") < at("Switch", "Choose an AI by how hard the question is"))
        assertTrue(at("Switch", "Choose an AI by how hard the question is") < at("Button", FILES))
        assertTrue(at("Button", FILES) < at("Heading", "Browse all models"))
        assertTrue(at("Heading", "Browse all models") < at("Button", "Open the full list of models"))
        // A picker is never a box to type into.
        assertTrue(page.items.none { it is PageItem.Field })
        assertNull(page.chooser)
        // The page is read whole, so there is nothing to "Show more" of.
        assertNull(page.scroll)
    }

    @Test
    fun anOpenPickerListsItsChoicesWithTheCurrentOneMarked() {
        val page = openPage(observed("my-ais-picker-open"))
        val chooser = checkNotNull(page.chooser)
        assertEquals("Chat AI thinking", chooser.name)
        assertEquals("AI decides", chooser.value)
        assertEquals(listOf("AI decides", "No thinking", "Think a little", "Think", "Think hard", "Think deeply"), chooser.options.map { it.label })
        assertEquals(listOf("AI decides"), chooser.options.filter { it.chosen }.map { it.label })
        assertNotNull(chooser.search)
        // The choices and the picker's search box are the chooser's, not rows of the page.
        assertTrue(page.items.filterIsInstance<PageItem.Field>().none { it.element.label == PICKER_SEARCH_LABEL })
        assertFalse(actions(page).contains("Think hard"))
    }

    @Test
    fun changingTheChatAiListsTheOthersToUse() = runTest {
        val view = withTheOtherAisListed(observed("my-ais"))
        val page = openPage(view)
        // The row says its list is open, and each other AI is a button under it.
        assertEquals(listOf(CHANGE to true, FILES to false), choices(page))
        assertEquals(listOf(USE_DEEP, USE_QUICK), actions(page).filter { it.startsWith("Use ") })
        val order = page.items.map { it.key }
        assertTrue(order.indexOf(element(view, "Button", CHANGE).target) < order.indexOf("use-0"))
        assertTrue(order.indexOf("use-1") < order.indexOf(element(view, "Heading", "How long your chat AI thinks").target))
        // These are buttons on the page, not a picker's choices.
        assertNull(page.chooser)
        assertEquals(THINKING, pickers(page))

        val desktop = FakeDesktop()
        desktop.show(view)
        val use = element(view, "Button", USE_DEEP)
        val result = pressOnPage(desktop.client(), use.ref())
        assertTrue(result.toString(), result is Outcome.Ok)
        assertEquals(listOf(Input("click", use.target)), desktop.delivered)
    }

    @Test
    fun goToChatAndChangeTheSelectedAiArePressedAtOnce() = runTest {
        val view = observed("my-ais")
        for (label in listOf("Go to chat", CHANGE)) {
            val desktop = FakeDesktop()
            desktop.show(view)
            val button = element(view, "Button", label)
            val result = pressOnPage(desktop.client(), button.ref())
            assertTrue(result.toString(), result is Outcome.Ok)
            assertEquals(label, listOf(Input("click", button.target)), desktop.delivered)
        }
    }

    @Test
    fun theSortingPageListsWhatIsUnderTheWindowEdge() {
        val page = openPage(observed("my-ais-sorting"))
        assertEquals(listOf(CHANGE to false, QUICK to true, LAYA to false, FILES to false), choices(page))
        assertTrue(page.items.filterIsInstance<PageItem.Toggle>().first().on)
        assertTrue(actions(page).contains("Download Laya"))
        assertTrue(actions(page).contains("Sort it"))
        assertTrue(page.items.filterIsInstance<PageItem.Field>().any { it.element.label == QUESTION })
        assertTrue(texts(page).any { it.startsWith("Laya: ") })
        assertEquals(listOf("How questions are sorted", "Try a question", "Browse all models"), headings(page).takeLast(3))
        // In reading order: the switch comes before the tiers, Sort it after them, and the
        // model list actions last of all.
        val last = actions(page).filter { it != "Garden writer" }.takeLast(3)
        assertEquals(
            listOf("Sort it", "Open the full list of models", "Browse and download Ollama models that fit this computer"),
            last,
        )
    }

    @Test
    fun theSortedQuestionIsReadOut() {
        val page = openPage(observed("my-ais-tested"))
        assertTrue(
            texts(page).any {
                it.contains("is a complex question") && it.endsWith("It goes to Deep thinker · Think hard.")
            },
        )
        assertEquals(listOf(LAYA), choices(page).filter { it.second }.map { it.first })
        assertEquals("Deep thinker", pickers(page)["AI for complex questions"])
        assertEquals("Think a little", pickers(page)["Thinking for simple questions"])
        assertTrue(actions(page).contains("Stop download"))
        // The top of the page has scrolled above the window; it is still read, and first.
        assertEquals("Your chat AI", headings(page).first())
        assertTrue(actions(page).contains("Go to chat"))
    }

    @Test
    fun aControlUnderTheWindowEdgeIsScrolledIntoViewThenPressed() = runTest {
        val desktop = FakeDesktop()
        val view = observed("my-ais-sorting")
        desktop.show(view)
        val frame = element(view, "ScrollView", "Models")
        val sort = element(view, "Button", "Sort it")
        assertFalse(sort.visible)
        desktop.scrollsLikeThePage(frame)
        val result = pressOnPage(desktop.client(), sort.ref())
        assertTrue(result.toString(), result is Outcome.Ok)
        assertEquals("scroll", desktop.delivered.first().action)
        assertEquals(frame.target, desktop.delivered.first().target)
        assertTrue(desktop.delivered.first().lines!! < 0)
        assertEquals(Input("click", sort.target), desktop.delivered.last())
        assertEquals(1, desktop.delivered.count { it.action == "click" })
    }

    @Test
    fun goToChatAboveTheWindowIsScrolledBackIntoViewThenPressed() = runTest {
        val desktop = FakeDesktop()
        val view = observed("my-ais-tested")
        desktop.show(view)
        val frame = element(view, "ScrollView", "Models")
        val chat = element(view, "Button", "Go to chat")
        assertFalse(chat.visible)
        assertTrue(chat.bounds.y < frame.bounds.y)
        desktop.scrollsLikeThePage(frame)
        val result = pressOnPage(desktop.client(), chat.ref())
        assertTrue(result.toString(), result is Outcome.Ok)
        assertEquals("scroll", desktop.delivered.first().action)
        assertEquals(frame.target, desktop.delivered.first().target)
        assertTrue(desktop.delivered.first().lines!! > 0)
        assertEquals(Input("click", chat.target), desktop.delivered.last())
        assertEquals(1, desktop.delivered.count { it.action == "click" })
    }

    @Test
    fun aControlInTheWindowIsPressedAtOnce() = runTest {
        val desktop = FakeDesktop()
        val view = observed("my-ais")
        desktop.show(view)
        val picker = element(view, "ComboBox", "Chat AI thinking: AI decides")
        val result = pressOnPage(desktop.client(), picker.ref())
        assertTrue(result.toString(), result is Outcome.Ok)
        assertEquals(listOf(Input("click", picker.target)), desktop.delivered)
    }

    @Test
    fun choosingPressesTheNamedChoice() = runTest {
        val desktop = FakeDesktop()
        val view = observed("my-ais-picker-open")
        desktop.show(view)
        val option = checkNotNull(openPage(view).chooser?.options?.firstOrNull { it.label == "Think hard" })
        val result = pressOnPage(desktop.client(), option.element.ref())
        assertTrue(result.toString(), result is Outcome.Ok)
        assertEquals(listOf(Input("click", option.element.target)), desktop.delivered)
    }

    @Test
    fun cancelClosesAnOpenPickerAndNothingElse() = runTest {
        val open = FakeDesktop()
        open.show(observed("my-ais-picker-open"))
        assertTrue(closeChooser(open.client()) is Outcome.Ok)
        assertEquals(listOf(Input("key", key = "escape")), open.delivered)

        val closed = FakeDesktop()
        closed.show(observed("my-ais"))
        assertTrue(closeChooser(closed.client()) is Outcome.Ok)
        assertEquals(emptyList<Input>(), closed.delivered)
    }

    /** An open list that names no choices to the phone. As on the computer it closes only for a name with the typed words in it. */
    private class TypedList(vararg names: String) {
        val desktop = FakeDesktop()
        var chosen: String? = null
        private var typed = ""
        private var all = false

        init {
            val view = observed("my-ais-picker-open")
            desktop.show(view.copy(elements = view.elements.filter { it.role != "ListBoxOption" }))
            desktop.onDeliver = { input ->
                when {
                    input.text != null -> typed += input.text
                    input.key == "secondary-a" -> all = true
                    input.key == "backspace" && all -> { typed = ""; all = false }
                    input.key == "enter" -> names.firstOrNull { it.contains(typed, ignoreCase = true) }?.let { chosen = it; desktop.show(observed("my-ais")) }
                }
            }
        }
    }

    @Test
    fun aNameTheComputerDoesNotHaveIsSaidAndTheListStaysOpenForTheNextTry() = runTest {
        val list = TypedList("Think a little", "Think hard")
        val missing = typeChoice(list.desktop.client(), "think harder")
        assertEquals("Your computer has no choice with that name. Check the spelling, or choose it on your computer.", (missing as Outcome.Failed).message)
        assertNull(list.chosen)
        // The page here still shows that list, and its Cancel closes it.
        assertNotNull(openChooser(list.desktop.snapshot()))
        assertTrue(list.desktop.delivered.none { it.key == "escape" })
        // The next try is not typed behind those words.
        assertTrue(typeChoice(list.desktop.client(), "think hard") is Outcome.Ok)
        assertEquals("Think hard", list.chosen)
    }

    @Test
    fun aChoiceCanBeTypedIntoAPickerThatDoesNotNameItsChoices() = runTest {
        val desktop = TypedList("Think hard").desktop
        val chooser = checkNotNull(openChooser(desktop.snapshot()))
        assertTrue(chooser.options.isEmpty())
        val search = checkNotNull(chooser.search)
        assertTrue(typeChoice(desktop.client(), "think hard") is Outcome.Ok)
        assertEquals(
            listOf(
                Input("click", search.target), Input("key", key = "secondary-a"), Input("key", key = "backspace"),
                Input("type", text = "think hard"), Input("key", key = "enter"),
            ),
            desktop.delivered,
        )
        // Nothing is typed when no list is open.
        val closed = FakeDesktop()
        closed.show(observed("my-ais"))
        assertFalse(typeChoice(closed.client(), "think hard") is Outcome.Ok)
        assertEquals(emptyList<Input>(), closed.delivered)
    }

    @Test
    fun anOlderComputersOwnPageForTheChatAiStillWorks() = runTest {
        val view = observed(OLDER)
        // More lists the page the older computer has, with its own words under it.
        val listed = checkNotNull(directoryEntries(view).firstOrNull { it.id == "My AIs" })
        assertTrue(listed.active)
        assertEquals("Configure question sorting, tiers and thinking.", listed.subtitle)
        assertNotNull(listed.element)
        assertTrue(directoryEntries(view).any { it.id == "Models" && !it.active })

        val page = openPage(view)
        assertEquals("My AIs", page.title)
        assertEquals("My AIs", pageScroller(view)?.label)
        assertEquals(THINKING, pickers(page))
        assertTrue(actions(page).containsAll(listOf("Chat", "Change AI")))
        assertEquals(
            listOf("How long your chat AI thinks", "Simple questions", "Medium questions", "Complex questions"),
            headings(page),
        )
        val toggle = page.items.filterIsInstance<PageItem.Toggle>()
        assertEquals("Choose an AI by how hard the question is", toggle.first().element.describe())
        assertFalse(toggle.first().on)
        assertTrue(page.items.none { it is PageItem.Field })
        assertNull(page.chooser)
        assertNull(page.scroll)

        // Its Chat button is the one on the page, not the sidebar's Chat.
        val chat = checkNotNull(page.items.filterIsInstance<PageItem.Action>().firstOrNull { it.element.label == "Chat" }).element
        for (button in listOf(chat, element(view, "Button", "Change AI"), element(view, "ComboBox", "Chat AI thinking: AI decides"))) {
            val desktop = FakeDesktop()
            desktop.show(view)
            val result = pressOnPage(desktop.client(), button.ref())
            assertTrue(result.toString(), result is Outcome.Ok)
            assertEquals(listOf(Input("click", button.target)), desktop.delivered)
        }
    }

    @Test
    fun otherPagesAreReadAsBefore() {
        // Code's own settings still treat a picker as a button that asks for typed words.
        val more = CodeFixtures.observed(CodeFixtures.MORE)
        val frame = checkNotNull(codeScreen(more)?.more)
        val page = codePanel(more, frame, "Project settings")
        assertTrue(page.items.none { it is PageItem.Picker })
        assertNull(page.chooser)
    }
}
