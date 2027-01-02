package ai.sovra.remote.ui

import ai.sovra.remote.data.Appearance
import ai.sovra.remote.protocol.CHECKPOINT_INPUT
import ai.sovra.remote.protocol.CodeFixtures
import ai.sovra.remote.protocol.CodeWindow
import ai.sovra.remote.protocol.CodeWindow.Page
import ai.sovra.remote.protocol.GIT_MAP_GROUP
import ai.sovra.remote.protocol.GIT_SEARCH_LABEL
import ai.sovra.remote.protocol.Input
import ai.sovra.remote.protocol.MORE_SAVING
import ai.sovra.remote.protocol.PICKER_SEARCH_LABEL
import ai.sovra.remote.protocol.REVIEW_BASE_LABEL
import ai.sovra.remote.protocol.REVIEW_CHANGES
import ai.sovra.remote.protocol.REVIEW_CLOSE
import ai.sovra.remote.protocol.REVIEW_COMPARE
import ai.sovra.remote.protocol.SAVE_CHECKPOINT_SUBMIT
import ai.sovra.remote.protocol.SAVE_NAME
import ai.sovra.remote.protocol.SESSION_NAME
import ai.sovra.remote.protocol.SessionPage
import ai.sovra.remote.protocol.WINDOW_SESSION
import ai.sovra.remote.protocol.placed
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val INSTEAD = "Tell it what to do instead"
private const val OTHER = "session-9"
private const val THINKS = "How much the helper thinks: Think a little"
private val message = says("Request for the coding helper") and SemanticsMatcher.keyIsDefined(SemanticsActions.SetText)
private val answer = SemanticsMatcher("the box for the answer") {
    SemanticsActions.SetText in it.config && it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Request for the coding helper") != true
}

/** What is written in the box, without its hint. */
private fun holds(words: String) = SemanticsMatcher("holds “$words”") { it.config.getOrNull(SemanticsProperties.EditableText)?.text == words }

/**
 * Whose words these are. What was typed in Code belongs to a session, a step or a request. Another one can have
 * its place on the page by the time the person comes back, or the same one under a new name after a new connection.
 */
class CodeWordsTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var code: CodeHost

    @After
    fun forget() = code.close()

    private fun app(window: CodeWindow) = CodeHost(compose, window).also {
        code = it
        it.showApp()
    }

    /** The page of Code alone, [height] tall. */
    private fun page(window: CodeWindow, height: Dp) = CodeHost(compose, window).also {
        code = it
        compose.setContent { Page(height) }
        it.look()
    }

    @Composable
    private fun Page(height: Dp) = SovraTheme(Appearance.Light) {
        val store = code.store
        val state by store.state.collectAsState()
        Box(Modifier.requiredSize(360.dp, height)) { state.snapshot?.let { CodePanel(store, it, live = true, onScroll = { _, _ -> }) } }
    }

    /** To what waits for the person. Without the room for it the page has only the way there. */
    private fun CodeHost.toTheCard() {
        val way = button("Review request")
        wait(button(INSTEAD) or answer or way)
        if (shows(way)) tap(way)
    }

    /** To the message box, where the card has its place. */
    private fun CodeHost.toTheMessage() {
        val later = says("Answer later")
        wait(message or later)
        if (shows(later)) tap(later)
        wait(message)
    }

    private fun CodeHost.answers(words: String) {
        toTheCard()
        tap(button(INSTEAD))
        write(answer, words)
    }

    private enum class Away(val go: CodeHost.() -> Unit, val back: CodeHost.() -> Unit) {
        InChat({ tab("Chat") }, { tab("Code") }),
        InAPart({ part("Files") }, { leavePart() }),
    }

    /** The person is elsewhere while [meanwhile] happens at the computer. */
    private fun CodeHost.away(where: Away, meanwhile: () -> Unit) {
        where.go(this)
        meanwhile()
        look()
        where.back(this)
        look()
    }

    private fun aMessageStaysWithItsSession(where: Away) {
        val window = CodeWindow(Page.Session)
        val code = app(window)
        code.write(message, "Make the logo larger")
        code.away(where) { window.openedHere(OTHER) }
        code.wait(message)
        assertTrue("The words of one session are in the box of another", code.shows(message and holds("")))
        code.write(message, "Fix the login")
        code.away(where) { window.openedHere(WINDOW_SESSION) }
        code.wait(message and holds("Make the logo larger"))
        code.away(where) { window.openedHere(OTHER) }
        code.wait(message and holds("Fix the login"))
    }

    @Test
    fun aMessageStaysWithItsSessionAfterAVisitToChat() = aMessageStaysWithItsSession(Away.InChat)

    @Test
    fun aMessageStaysWithItsSessionAfterAPart() = aMessageStaysWithItsSession(Away.InAPart)

    /** The same step waits in both, so that nothing but the session tells them apart. */
    private fun anAnswerStaysWithItsSession(where: Away) {
        val window = CodeWindow(Page.Session).apply { asks = "Edit index.html"; draw() }
        val code = app(window)
        code.answers("Keep the old hours too")
        code.away(where) { window.openedHere(OTHER) }
        code.toTheCard()
        code.wait(button(INSTEAD))
        assertFalse("The answer of one session is in the card of another", code.shows(hasText("Keep the old hours too")))
        code.away(where) { window.openedHere(WINDOW_SESSION) }
        code.toTheCard()
        code.wait(answer and holds("Keep the old hours too"))
    }

    @Test
    fun anAnswerStaysWithItsSessionAfterAVisitToChat() = anAnswerStaysWithItsSession(Away.InChat)

    @Test
    fun anAnswerStaysWithItsSessionAfterAPart() = anAnswerStaysWithItsSession(Away.InAPart)

    /** Its step is gone, so it goes where the person can still send it: to the message box, not to the next step. */
    private fun anAnswerIsNotForTheNextStep(where: Away) {
        val window = CodeWindow(Page.Session).apply { asks = "Edit index.html"; draw() }
        val code = app(window)
        code.answers("Keep the old hours too")
        code.away(where) {
            window.asks = "Run npm test"
            window.draw()
        }
        code.wait(message and holds("Keep the old hours too"))
        code.toTheCard()
        code.wait(button(INSTEAD))
        assertFalse("The box is open for a step that nobody answered", code.shows(answer))
    }

    @Test
    fun anAnswerIsNotForTheNextStepAfterAVisitToChat() = anAnswerIsNotForTheNextStep(Away.InChat)

    @Test
    fun anAnswerIsNotForTheNextStepAfterAPart() = anAnswerIsNotForTheNextStep(Away.InAPart)

    private val folder = SemanticsMatcher.keyIsDefined(SemanticsActions.SetText)

    private fun aFolderStaysWithItsRequest(go: CodeHost.() -> Unit, back: CodeHost.() -> Unit) {
        val window = CodeWindow(Page.Start, request = "A shop for bulbs")
        val code = app(window)
        fun meanwhile(what: () -> Unit) {
            code.go()
            what()
            code.look()
            code.back()
            code.look()
        }
        code.write(folder, "/home/sam/bulbs")
        meanwhile { window.carry("A game") }
        code.wait(hasText("A game"))
        code.wait(folder)
        assertFalse("The folder of one request is there for another", code.shows(folder and holds("/home/sam/bulbs")))
        meanwhile { window.carry("A shop for bulbs") }
        code.wait(folder and holds("/home/sam/bulbs"))
    }

    @Test
    fun aFolderStaysWithItsRequestAfterAVisitToChat() = aFolderStaysWithItsRequest({ tab("Chat") }, { tab("Code") })

    @Test
    fun aFolderStaysWithItsRequestAfterAPart() = aFolderStaysWithItsRequest({ tap(does("Choose a project")) }, { leavePart() })

    /** The computer calls the step by another name then. It is still the one that the person was answering. */
    @Test
    fun anAnswerStaysOverANewConnection() {
        val window = CodeWindow(Page.Session).apply { asks = "Edit index.html"; draw() }
        val code = app(window)
        code.answers("Keep the old hours too")
        compose.onNode(answer).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNode(answer).performSemanticsAction(SemanticsActions.SetSelection) { it(4, 4, false) }
        window.connectsAnew()
        code.look()
        assertTrue("The words left the step that still waits", code.shows(answer and holds("Keep the old hours too")))
        assertFalse("They are in the message box as well", code.shows(message and holds("Keep the old hours too")))
        assertTrue("The cursor is still there", code.shows(answer and isFocused() and SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(4))))
        // The next one asks something else. That is another step now.
        window.asks = "Run npm test"
        window.draw()
        code.look()
        code.wait(message and holds("Keep the old hours too"))
        assertFalse(code.shows(answer))
    }

    @Test
    fun anAnswerIsThereAfterAVisitToChatOverANewConnection() {
        val window = CodeWindow(Page.Session).apply { asks = "Edit index.html"; draw() }
        val code = app(window)
        code.answers("Keep the old hours too")
        code.away(Away.InChat) { window.connectsAnew() }
        code.wait(answer and holds("Keep the old hours too"))
        assertFalse("They are in the message box as well", code.shows(message and holds("Keep the old hours too")))
    }

    /** In a low window the card has the place of the message box, because the person asked for it. */
    @Test
    fun theCardKeepsItsPlaceOverANewConnection() {
        val window = CodeWindow(Page.Session).apply { asks = "Edit index.html"; draw() }
        val code = page(window, 190.dp)
        code.tap(hasText("Review request"))
        code.wait(says("Answer later"))
        window.connectsAnew()
        code.look()
        assertTrue("The card went away", code.shows(says("Answer later")))
        // It does not open by itself for another step.
        window.step = "step-2"
        window.asks = "Run npm test"
        window.draw()
        code.look()
        code.wait(hasText("Review request"))
        assertFalse(code.shows(says("Answer later")))
    }

    @Test
    fun anotherStepAfterANewConnectionDoesNotGetTheAnswer() {
        val window = CodeWindow(Page.Session).apply { asks = "Edit index.html"; draw() }
        val code = app(window)
        code.answers("Keep the old hours too")
        window.asks = "Run npm test"
        window.connectsAnew()
        code.look()
        code.wait(message and holds("Keep the old hours too"))
        assertFalse(code.shows(answer))
    }

    /** The one before was answered at the computer while the phone was away, and the helper asks for the same again. */
    @Test
    fun anEqualStepAfterANewConnectionDoesNotGetTheAnswer() {
        val window = CodeWindow(Page.Session).apply { asks = "Edit index.html"; done = 1; draw() }
        val code = app(window)
        code.answers("Keep the old hours too")
        window.connectsAnew()
        code.look()
        assertTrue("It is still the same one", code.shows(answer and holds("Keep the old hours too")))
        window.step = "step-2"
        window.done = 2
        window.connectsAnew()
        code.look()
        code.wait(message and holds("Keep the old hours too"))
        assertFalse(code.shows(answer))
    }

    /** Two steps in a row can ask for the same thing, and the second is a question of its own. */
    @Test
    fun anEqualStepWithinOneConnectionDoesNotGetTheAnswer() {
        val window = CodeWindow(Page.Session).apply { asks = "Edit index.html"; draw() }
        val code = app(window)
        window.connectsAnew()
        code.look()
        code.answers("Keep the old hours too")
        window.step = "step-2"
        window.draw()
        code.look()
        code.wait(message and holds("Keep the old hours too"))
        assertFalse(code.shows(answer))
    }

    @Test
    fun anotherSessionAfterANewConnectionDoesNotGetTheAnswer() {
        val window = CodeWindow(Page.Session).apply { asks = "Edit index.html"; draw() }
        val code = app(window)
        code.answers("Keep the old hours too")
        window.openedHere(OTHER)
        window.connectsAnew()
        code.look()
        code.wait(button(INSTEAD))
        assertFalse(code.shows(answer))
        assertFalse("They are in the message box as well", code.shows(message and holds("Keep the old hours too")))
        // They wait in their own session, also over one more connection.
        window.openedHere(WINDOW_SESSION)
        window.connectsAnew()
        code.look()
        code.wait(answer and holds("Keep the old hours too"))
    }

    /** Android closed the app. Then only what was saved is left, and the connection is a new one. */
    private fun CodeHost.afterAndroidClosedIt(window: CodeWindow, meanwhile: () -> Unit = {}) {
        meanwhile()
        window.connectsAnew()
        startsAfresh()
    }

    @Test
    fun whatWasTypedIsThereAfterAndroidPutTheAppAway() {
        val window = CodeWindow(Page.Session).apply { asks = "Edit index.html"; draw() }
        val code = app(window)
        code.answers("Keep the old hours too")
        code.toTheMessage()
        code.write(message, "And make the logo larger")
        code.afterAndroidClosedIt(window)
        code.toTheCard()
        code.wait(answer and holds("Keep the old hours too"))
        code.toTheMessage()
        code.wait(message and holds("And make the logo larger"))

        // Another session shows by the time the app is back. These are not its words, and they are not gone.
        code.afterAndroidClosedIt(window) { window.openedHere(OTHER) }
        code.toTheMessage()
        code.wait(message and holds(""))
        code.toTheCard()
        code.wait(button(INSTEAD))
        assertFalse(code.shows(answer))
        window.openedHere(WINDOW_SESSION)
        code.look()
        code.toTheMessage()
        code.wait(message and holds("And make the logo larger"))
        code.toTheCard()
        code.wait(answer and holds("Keep the old hours too"))
        assertEquals(emptyList<String?>(), window.pressed.filterNotNull())
    }

    /** The answer has lost its question by then, and the person finds it where the next message is written. */
    @Test
    fun anAnswerIsNotGoneWhenItsStepIsAnsweredWhileTheAppIsClosed() {
        val window = CodeWindow(Page.Session).apply { asks = "Edit index.html"; draw() }
        val code = app(window)
        code.answers("Keep the old hours too")
        code.toTheMessage()
        code.write(message, "And make the logo larger")
        code.afterAndroidClosedIt(window) { window.asks = null }
        code.wait(message and holds("And make the logo larger\nKeep the old hours too"))
    }

    @Test
    fun aFolderIsThereForItsRequestAfterAndroidPutTheAppAway() {
        val window = CodeWindow(Page.Start, request = "A shop for bulbs")
        val code = app(window)
        code.write(folder, "/home/sam/bulbs")
        code.afterAndroidClosedIt(window) { window.carry("A game") }
        code.wait(hasText("A game"))
        code.wait(folder)
        assertFalse("The folder of one request is there for another", code.shows(folder and holds("/home/sam/bulbs")))
        window.carry("A shop for bulbs")
        code.look()
        code.wait(folder and holds("/home/sam/bulbs"))
    }

    /** Its words come back while Code is not on the page, and Android closes the app before the person looks. */
    @Test
    fun whatDidNotArriveIsNotGoneWhenAndroidClosesTheAppOnAnotherTab() {
        val window = CodeWindow(Page.Session)
        val code = app(window)
        val answered = CompletableDeferred<Unit>()
        // The computer refuses it, and forgets that then.
        window.fake.atomicSendError = "busy"
        window.fake.replyDelayMs = {
            if (window.fake.atomicSendError == null) answered.await()
            0
        }
        code.write(message, "And the menu")
        code.tap(button("Send"))
        compose.waitUntil("the request at the computer", 20_000) { window.fake.atomicSendError == null }
        code.tab("Chats", waits = false)
        code.waitGone(message)
        answered.complete(Unit)
        code.idle()
        code.afterAndroidClosedIt(window)
        code.tab("Code")
        code.wait(message and holds("And the menu"))
    }

    private fun page() = SessionPage("Bakery").asked("Add our opening hours").box()

    /**
     * A box in a part of the project. Its words outlive a new connection, and the next session of the project,
     * whose page has the same place, does not find them there.
     *
     * @param empty what is in it before anything is typed.
     */
    private fun aBoxKeepsItsWords(page: SessionPage, part: CodePart, box: SemanticsMatcher, empty: String = "", opens: CodeHost.() -> Unit = {}) {
        val code = CodeHost(compose, page.view()).also { this.code = it }
        code.show(pane = part.pane)
        code.opens()
        code.wait(box and holds(empty))
        code.write(box, "Autumn")
        code.connectsAnew()
        code.look()
        assertTrue("A new connection took the words away", code.shows(box and holds("Autumn")))
        code.leavePart()
        code.turnsTo(page.view(open = OTHER))
        code.look()
        code.part(part.title)
        code.opens()
        code.wait(box and holds(empty))
    }

    private fun typesInto(label: String) = says(label) and SemanticsMatcher.keyIsDefined(SemanticsActions.SetText)

    @Test
    fun whatChangedStaysInItsBox() =
        aBoxKeepsItsWords(page().more(MORE_SAVING to "Heading", CHECKPOINT_INPUT to "TextInput", SAVE_CHECKPOINT_SUBMIT to "Button"), CodePart.More, typesInto(CHECKPOINT_INPUT))

    @Test
    fun aNewNameStaysInItsBox() =
        aBoxKeepsItsWords(page().more("Spring menu" to "Heading", SESSION_NAME to "TextInput", SAVE_NAME to "Button", "Cancel" to "Button"), CodePart.More, typesInto("A name for this session"), empty = "Spring menu")

    @Test
    fun aChoiceStaysInItsBox() =
        aBoxKeepsItsWords(page().more(THINKS to "ComboBox"), CodePart.More, typesInto("For example: Think a little")) { tap(does("Change How much it thinks")) }

    @Test
    fun whatIsComparedStaysInItsBox() = aBoxKeepsItsWords(
        page().add(
            placed("review", REVIEW_CHANGES, "Group", 0.0, 600.0, 1200.0, 100.0), placed("base", REVIEW_BASE_LABEL, "TextInput", 10.0, 610.0, 300.0, 30.0),
            placed("compare", REVIEW_COMPARE, "Button", 320.0, 610.0, 80.0, 30.0), placed("review-close", REVIEW_CLOSE, "Button", 1100.0, 610.0, 30.0, 30.0),
        ),
        CodePart.Review, typesInto("Branch or commit"),
    )

    @Test
    fun aSearchInGitStaysInItsBox() = aBoxKeepsItsWords(
        page().add(placed("git", GIT_MAP_GROUP, "ScrollView", 0.0, 600.0, 1200.0, 100.0), placed("git-search", GIT_SEARCH_LABEL, "TextInput", 10.0, 610.0, 300.0, 30.0), placed("git-btn", "Git", "Button", 450.0, 10.0, 40.0, 30.0)),
        CodePart.Git, typesInto(GIT_SEARCH_LABEL),
    )

    /** The computer lists only names that contain what was typed. Otherwise the person corrects it here. */
    @Test
    fun aChoiceThatTheComputerDoesNotKnowStaysInItsBox() {
        val code = CodeHost(compose, page().more(THINKS to "ComboBox").view()).also { this.code = it }
        var typed = ""
        code.desktop.onDeliver = { input ->
            when {
                input.target == THINKS -> code.desktop.elements += placed("search", PICKER_SEARCH_LABEL, "TextInput", 830.0, 300.0, 200.0, 20.0)
                input.key == "backspace" -> typed = ""
                input.action == "type" -> typed += input.text
                input.key == "escape" || input.key == "enter" && "Think hard".contains(typed, ignoreCase = true) -> code.desktop.elements.removeAll { it.target == "search" }
            }
        }
        code.show(pane = CodePane.More)
        code.tap(does("Change How much it thinks"))
        code.wait(hasText("Type the choice you want, or the start of it."))
        val box = typesInto("For example: Think a little")
        code.write(box, "Think slowly")
        code.tap(button("Choose"))
        compose.waitUntil("why not", 20_000) { code.store.state.value.notice?.text == "Your computer has no choice with that name. Check the spelling, or choose it on your computer." }
        code.idle()
        assertTrue(code.shows(box and holds("Think slowly")))
        code.write(box, "hard")
        code.tap(button("Choose"))
        code.waitGone(box)
        code.idle()
        assertNull("that is put right", code.store.state.value.notice)
    }

    /** Cancel closes the list with Escape. Late, that would close what is under the list instead. */
    private fun cannotBeCancelledWhileItIsChosen(code: CodeHost) {
        val cancel = button("Cancel")
        assertFalse(code.shows(cancel and cannotBePressed))
        val answered = CompletableDeferred<Unit>()
        code.desktop.replyDelayMs = {
            if (code.desktop.delivered.any { input -> input.key == "enter" }) answered.await()
            0
        }
        code.tap(button("Choose"))
        compose.waitUntil("Enter on the computer", 20_000) { code.desktop.delivered.any { it.key == "enter" } }
        code.wait(cancel and cannotBePressed)
        answered.complete(Unit)
        code.waitGone(cancel)
        assertTrue("${code.desktop.delivered}", code.desktop.delivered.none { it.key == "escape" })
    }

    @Test
    fun aChoiceIsNotCancelledWhileTheComputerTakesIt() {
        val code = CodeHost(compose, page().more(THINKS to "ComboBox").view()).also { this.code = it }
        code.desktop.onDeliver = { input ->
            if (input.target == THINKS) code.desktop.elements += placed("search", PICKER_SEARCH_LABEL, "TextInput", 830.0, 300.0, 200.0, 20.0)
            if (input.key == "enter") code.desktop.elements.removeAll { it.target == "search" }
        }
        code.show(pane = CodePane.More)
        code.tap(does("Change How much it thinks"))
        code.write(typesInto("For example: Think a little"), "Think hard")
        cannotBeCancelledWhileItIsChosen(code)
    }

    @Test
    fun aBoardIsNotCancelledWhileTheComputerTakesIt() {
        val window = aBoard()
        val code = app(window)
        code.whereItRuns()
        code.tap(does("Change where this project runs"))
        code.write(board, "Arduino")
        cannotBeCancelledWhileItIsChosen(code)
        assertEquals("Arduino", window.board)
    }

    /** The Search key of the keyboard cannot be greyed out. Pressed again before the computer has answered, it does nothing. */
    private fun searchedTwiceIsAskedOnce(code: CodeHost, box: SemanticsMatcher, last: (Input) -> Boolean) {
        val answered = CompletableDeferred<Unit>()
        code.desktop.delivered.clear()
        code.desktop.replyDelayMs = {
            if (code.desktop.delivered.isNotEmpty()) answered.await()
            0
        }
        code.search(box)
        compose.waitUntil("the first press", 20_000) { code.desktop.delivered.isNotEmpty() }
        code.search(box)
        answered.complete(Unit)
        compose.waitUntil("the end of it", 20_000) { code.desktop.delivered.any(last) }
        code.look()
        code.look()
        assertEquals("${code.desktop.delivered}", 1, code.desktop.delivered.count(last))
    }

    @Test
    fun aBoardIsChosenOnceHoweverOftenSearchIsPressed() {
        val window = aBoard()
        val code = app(window)
        code.whereItRuns()
        code.tap(does("Change where this project runs"))
        code.write(board, "Arduino")
        searchedTwiceIsAskedOnce(code, board) { it.key == "enter" }
        assertEquals("Arduino", window.board)
        assertFalse(code.shows(board))
    }

    @Test
    fun aFolderIsOpenedOnceHoweverOftenSearchIsPressed() {
        val window = CodeWindow(Page.Start, request = "A shop for bulbs")
        val code = app(window)
        code.write(folder, "/home/sam/bulbs")
        searchedTwiceIsAskedOnce(code, folder) { it.key == "enter" }
    }

    @Test
    fun aFileIsLookedForOnceHoweverOftenSearchIsPressed() {
        val code = CodeHost(compose, CodeFixtures.observed("code-files")).also { this.code = it }
        code.show(pane = CodePane.Files)
        val box = typesInto("Find a file by name")
        code.write(box, "menu")
        searchedTwiceIsAskedOnce(code, box) { it.action == "type" }
    }

    @Test
    fun aChoiceIsMadeOnceHoweverOftenSearchIsPressed() {
        val code = CodeHost(compose, page().more(THINKS to "ComboBox").view()).also { this.code = it }
        code.desktop.onDeliver = { input ->
            if (input.target == THINKS) code.desktop.elements += placed("search", PICKER_SEARCH_LABEL, "TextInput", 830.0, 300.0, 200.0, 20.0)
            if (input.key == "enter") code.desktop.elements.removeAll { it.target == "search" }
        }
        code.show(pane = CodePane.More)
        code.tap(does("Change How much it thinks"))
        val box = typesInto("For example: Think a little")
        code.write(box, "Think hard")
        searchedTwiceIsAskedOnce(code, box) { it.key == "enter" }
    }

    @Test
    fun aRequestOnItsWayShowsOnlyInItsSession() {
        val code = CodeHost(compose, page().view()).also { this.code = it }
        var session by mutableStateOf<String?>(null)
        compose.setContent {
            SovraTheme(Appearance.Light) {
                val state by code.store.state.collectAsState()
                state.snapshot?.let { view -> CodePanel(code.store, session?.let { view.copy(codeSession = it) } ?: view, live = true, onScroll = { _, _ -> }) }
            }
        }
        code.look()
        val answered = CompletableDeferred<Unit>()
        code.desktop.replyDelayMs = {
            if (code.desktop.delivered.any { input -> input.action == "send_code" }) answered.await()
            0
        }
        code.write(message, "And the menu")
        code.tap(button("Send"))
        val onItsWay = says("Sending: And the menu")
        code.wait(onItsWay)
        // The computer shows another session before it has answered.
        compose.runOnUiThread { session = OTHER }
        compose.waitForIdle()
        assertFalse("It was not sent to this one", code.shows(onItsWay))
        compose.runOnUiThread { session = null }
        code.wait(onItsWay)
        answered.complete(Unit)
        code.waitGone(onItsWay)
    }

    private fun aBoard() = CodeWindow(Page.Session).apply { board = "Pi 5 · pi@kitchen.local"; draw() }
    private val board = typesInto("Board name")

    /** The page about the board, from the sheet of everything. */
    private fun CodeHost.whereItRuns() {
        wait(message)
        tap(says("Everything in this project"))
        tap(SemanticsMatcher("where it runs") { it.config.getOrNull(SemanticsActions.OnClick)?.label?.startsWith("Runs on ") == true })
        wait(does("Change where this project runs"))
    }

    @Test
    fun aBoardThatTheComputerDoesNotKnowStaysInItsBox() {
        val window = aBoard()
        val code = app(window)
        code.whereItRuns()
        code.tap(does("Change where this project runs"))
        code.wait(hasText("For example Raspberry Pi, Arduino or NVIDIA Jetson. Write No board to use only your computer."))
        code.write(board, "Raspberry Pi 5")
        code.tap(button("Choose"))
        code.wait(hasText("Your computer has no choice with that name. Check the spelling, or choose it on your computer.", substring = true))
        code.idle()
        assertTrue("What was typed is still there", code.shows(board and holds("Raspberry Pi 5")))
        assertEquals("Nothing was chosen", "Pi 5 · pi@kitchen.local", window.board)
        window.connectsAnew()
        code.look()
        assertTrue(code.shows(board and holds("Raspberry Pi 5")))
        code.write(board, "Raspberry Pi")
        code.tap(button("Choose"))
        code.waitGone(board)
        assertEquals("Raspberry Pi", window.board)
    }

    @Test
    fun aBoardAndItsAddressAreNotForAnotherSession() {
        val window = aBoard()
        val code = app(window)
        val address = typesInto("pi@raspberrypi.local")
        code.whereItRuns()
        code.tap(does("Change where this project runs"))
        code.write(board, "Arduino")
        code.write(address, "pi@garden.local")
        // Left first: with the page still there, its boxes go as soon as the computer shows something else.
        code.leavePart()
        window.openedHere(OTHER)
        window.board = "Jetson · nano@shed.local"
        window.draw()
        code.look()
        code.whereItRuns()
        assertFalse("The box is open for a board that nobody chose there", code.shows(board))
        assertTrue(code.shows(address and holds("")))
    }

    @Test
    fun anOpenFoldStaysOpenOverANewConnection() {
        val steps = page().step("Read hours.txt", "Done").step("Read menu.txt", "Done").replied("I know the hours.")
            .step("Read hours.txt", "Done").step("Edit menu.html", "Done").replied("The hours are in.")
        val code = CodeHost(compose, steps.view()).also { this.code = it }
        code.show()
        val second = hasText("Changed menu.html and read hours.txt")
        code.reach(second)
        compose.onNode(second and isOpen(false)).performSemanticsAction(SemanticsActions.OnClick)
        code.wait(second and isOpen(true))
        code.connectsAnew()
        code.look()
        assertTrue("It closed", code.shows(second and isOpen(true)))
        assertEquals("Only the one that was opened", 1, code.count(isOpen(true)))
    }
}
