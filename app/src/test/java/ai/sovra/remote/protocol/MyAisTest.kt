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
 * My AIs as a phone reads and presses it, from real observations written by SovraHarness
 * (`crates/sovra-ui/tests/styling/my_ais_phone.rs`) and copied here unchanged into
 * `app/src/sharedTest/resources/fixtures/my-ais/`. Mirrors SovraiOS's `MyAisTest.swift`.
 */
private fun observed(name: String): InspectResult {
    val text = checkNotNull(MyAisTest::class.java.getResource("/fixtures/my-ais/$name.json")) { "$name.json is missing" }.readText()
    return checkNotNull(parseInspect(Json.parseToJsonElement(text))) { "$name.json is not an observation" }
}

private fun pickers(page: SovraPage): Map<String, String?> =
    page.items.filterIsInstance<PageItem.Picker>().associate { it.name to it.value }

private fun actions(page: SovraPage): List<String> = page.items.filterIsInstance<PageItem.Action>().map { it.element.describe() }

private fun choices(page: SovraPage): List<Pair<String, Boolean>> =
    page.items.filterIsInstance<PageItem.Choice>().map { it.element.describe() to it.chosen }

private fun element(view: InspectResult, role: String, label: String): UiElement =
    checkNotNull(view.elements.firstOrNull { it.role == role && it.label == label }) { "no $role $label" }

private const val LAYA = "Laya, on this computer. A small sorting AI built into Sovra. Reads 100+ languages. Nothing leaves your computer."
private const val QUICK = "Quick rules. Instant. Looks at length, code and words such as \"prove\" or \"quickly\"."
private const val QUESTION = "Type a question to see how it is sorted"

class MyAisTest {
    @Test
    fun readsEveryControlOnMyAisWithWhatItIsSetTo() {
        val page = openPage(observed("my-ais"))
        assertEquals("My AIs", page.title)
        assertEquals(
            mapOf(
                "Chat AI thinking" to "AI decides",
                "AI for simple questions" to "Use my chat AI",
                "AI for medium questions" to "Use my chat AI",
                "AI for complex questions" to "Use my chat AI",
                "Thinking for simple questions" to "No thinking",
                "Thinking for medium questions" to "AI decides",
                "Thinking for complex questions" to "Think hard",
            ),
            pickers(page),
        )
        assertTrue(actions(page).contains("Chat"))
        assertTrue(actions(page).contains("Change AI"))
        val toggle = page.items.filterIsInstance<PageItem.Toggle>()
        assertEquals("Choose an AI by how hard the question is", toggle.first().element.describe())
        assertFalse(toggle.first().on)
        // Words people read on the computer are read on the phone too.
        assertEquals(
            listOf("How long your chat AI thinks", "Simple questions", "Medium questions", "Complex questions"),
            page.items.filterIsInstance<PageItem.Heading>().map { it.text },
        )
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
    fun theSortingPageListsWhatIsUnderTheWindowEdge() {
        val page = openPage(observed("my-ais-sorting"))
        assertEquals(listOf(QUICK to true, LAYA to false), choices(page))
        assertTrue(actions(page).contains("Download Laya"))
        assertTrue(actions(page).contains("Sort it"))
        assertTrue(page.items.filterIsInstance<PageItem.Field>().any { it.element.label == QUESTION })
        assertTrue(page.items.filterIsInstance<PageItem.Text>().any { it.text.startsWith("Laya: ") })
        assertEquals(listOf("How questions are sorted", "Try a question"), page.items.filterIsInstance<PageItem.Heading>().map { it.text }.takeLast(2))
        // In reading order: the switch comes before the tiers, and Sort it last of all.
        assertEquals("Sort it", actions(page).last { it != "Garden writer" })
    }

    @Test
    fun theSortedQuestionIsReadOut() {
        val page = openPage(observed("my-ais-tested"))
        assertTrue(
            page.items.filterIsInstance<PageItem.Text>().any {
                it.text.contains("is a complex question") && it.text.endsWith("It goes to Deep thinker · Think hard.")
            },
        )
        assertEquals(listOf(LAYA), choices(page).filter { it.second }.map { it.first })
    }

    @Test
    fun aControlUnderTheWindowEdgeIsScrolledIntoViewThenPressed() = runTest {
        val desktop = FakeDesktop()
        val view = observed("my-ais-sorting")
        desktop.show(view)
        val frame = element(view, "ScrollView", "My AIs")
        val sort = element(view, "Button", "Sort it")
        assertFalse(sort.visible)
        desktop.onDeliver = { input ->
            // The page moves up by what was scrolled; what comes inside the frame shows.
            if (input.action == "scroll" && input.target == frame.target) {
                val shift = (input.lines ?: 0) * 20.0
                for (one in desktop.elements.toList()) {
                    if (one.target == frame.target || one.bounds.x < frame.bounds.x) continue
                    val y = one.bounds.y + shift
                    val inside = y >= frame.bounds.y && y + one.bounds.height <= frame.bounds.y + frame.bounds.height
                    desktop.replace(one, one.copy(visible = inside, bounds = one.bounds.copy(y = y)))
                }
            }
        }
        val result = pressOnPage(desktop.client(), sort.ref())
        assertTrue(result.toString(), result is Outcome.Ok)
        assertEquals("scroll", desktop.delivered.first().action)
        assertEquals(frame.target, desktop.delivered.first().target)
        assertTrue(desktop.delivered.first().lines!! < 0)
        assertEquals(Input("click", sort.target), desktop.delivered.last())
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

    @Test
    fun aChoiceCanBeTypedIntoAPickerThatDoesNotNameItsChoices() = runTest {
        val desktop = FakeDesktop()
        val view = observed("my-ais-picker-open")
        desktop.show(view.copy(elements = view.elements.filter { it.role != "ListBoxOption" }))
        val chooser = checkNotNull(openChooser(desktop.snapshot()))
        assertTrue(chooser.options.isEmpty())
        val search = checkNotNull(chooser.search)
        assertTrue(typeChoice(desktop.client(), "think hard") is Outcome.Ok)
        assertEquals(
            listOf(Input("click", search.target), Input("type", text = "think hard"), Input("key", key = "enter")),
            desktop.delivered,
        )
        // Nothing is typed when no list is open.
        val closed = FakeDesktop()
        closed.show(observed("my-ais"))
        assertFalse(typeChoice(closed.client(), "think hard") is Outcome.Ok)
        assertEquals(emptyList<Input>(), closed.delivered)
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
