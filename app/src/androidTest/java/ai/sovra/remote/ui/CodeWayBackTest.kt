package ai.sovra.remote.ui

import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.CodeVisits
import ai.sovra.remote.data.Phase
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.CodeFixtures
import ai.sovra.remote.protocol.CodeVisit
import ai.sovra.remote.protocol.CodeWindow
import ai.sovra.remote.protocol.CodeWindow.Live
import ai.sovra.remote.protocol.CodeWindow.Page
import ai.sovra.remote.protocol.CodeWire
import ai.sovra.remote.protocol.NOT_BACK
import ai.sovra.remote.protocol.PLACE_FIRST
import ai.sovra.remote.protocol.PhoneTransport
import ai.sovra.remote.protocol.codeScreen
import ai.sovra.remote.protocol.desktopAddress
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val BOX = "Request for the coding helper"
private const val RUNS_ON = "Runs on Pi 5 · pi@kitchen.local"

/** When Code turns the page on the computer, and when it only says what the computer shows. */
class CodeWayBackTest {
    @get:Rule val compose = createComposeRule()

    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = "code-way-back-${UUID.randomUUID()}"
    private var store: RemoteStore? = null

    @After
    fun forget() {
        compose.runOnUiThread { store?.stopLive() }
        base.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun open(
        window: CodeWindow, tab: Tab = Tab.Code, wire: PhoneTransport = window.fake.transport(),
        page: @Composable (RemoteStore) -> Unit = { RemoteScreen(it, onSettings = {}, onUnpaired = {}, startTab = tab) },
    ): CodeWindow {
        window.fake.paired = true
        window.fake.onRead = { query ->
            if (query["kind"]?.jsonPrimitive?.content != "agents") null
            else Json.parseToJsonElement(
                """{"agents":[{"id":"session-7","title":"Opening hours","project":"Shop","project_folder":"/shop","helper":"Claude","state":"quiet","label":"Quiet","since_ms":1,"doing":"","asks":[]}],
                "total":1,"needs_you":0,"working":0,"projects":[{"folder":"/shop","name":"Shop","busy":false}],"helpers":[],"loading":false,"git_available":true}""",
            ).jsonObject
        }
        val storage = Storage(object : ContextWrapper(base) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(prefs, mode)
        })
        assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Home desktop", 1)))
        val store = runBlocking(Dispatchers.Main) { RemoteStore(storage) { wire } }.also { this.store = it }
        compose.setContent { SovraTheme(Appearance.Light) { page(store) } }
        return window
    }

    private fun shows(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    private fun wait(what: String, matcher: SemanticsMatcher) = compose.waitUntil(what, 20_000) { shows(matcher) }
    private fun tap(matcher: SemanticsMatcher) {
        wait("something to tap", matcher)
        compose.onAllNodes(matcher).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }
    private fun tab(name: String) = tap(SemanticsMatcher("the tab $name") {
        it.config.getOrNull(SemanticsProperties.Role) == Role.Tab &&
            (it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text }).any { said -> said.startsWith(name) }
    })

    /** Open on a session. With large text on a small phone it is further down the list. */
    private fun opensASession() {
        val opens = hasText("Open") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)
        wait("the sessions", hasScrollToNodeAction())
        if (!shows(opens)) compose.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(opens)
        tap(opens)
    }

    /** The next look at the computer, and what comes of it. */
    private fun look() {
        val store = checkNotNull(store)
        compose.waitUntil("the phone to be done", 20_000) { !store.state.value.working }
        // Not blocking: what the page itself reads just now goes on only while the page does.
        val looked = AtomicBoolean()
        store.launch {
            store.refresh()
            looked.set(true)
        }
        compose.waitUntil("a look at the computer", 20_000) { looked.get() && !store.state.value.working }
        compose.waitForIdle()
    }

    @Test
    fun codeComesBackOnceForEachTimeThePersonGoesThere() {
        val window = open(CodeWindow(Page.Git, small = true), Tab.Chat)
        look()
        assertTrue("Nothing is pressed for a page that nobody opened: ${window.pressed}", window.pressed.isEmpty())
        tab("Code")
        wait("the conversation", hasText("The opening hours are on the page now."))
        assertEquals(listOf("projects", "new", "projects", "new"), window.pressed)

        // Somebody at the computer opens Git: that is said, and not taken away.
        window.fake.delivered.clear()
        window.show(Page.Git)
        look()
        wait("what the computer shows", hasText("Your computer is showing Git history."))
        look()
        assertTrue("${window.pressed}", window.pressed.isEmpty())
        tap(hasText("Show the conversation"))
        wait("the conversation again", hasText("The opening hours are on the page now."))
        assertEquals(listOf("projects", "new", "projects", "new"), window.pressed)

        // The person comes back to Code.
        window.show(Page.Sessions)
        look()
        tab("Chat")
        window.fake.delivered.clear()
        tab("Code")
        wait("the conversation once more", hasText("The opening hours are on the page now."))
        assertEquals(listOf("projects", "new", "projects", "new"), window.pressed)
    }

    @Test
    fun aProjectThatWasChosenIsNotTakenAwayAgain() {
        val window = open(CodeWindow(Page.Session))
        tap(hasContentDescription("Choose another project", substring = true))
        tap(SemanticsMatcher("Garden") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open Garden" })
        wait("whose sessions show", hasText("Your computer is showing the sessions of Garden."))
        assertEquals(listOf("projects", "garden"), window.pressed)
        look()
        tab("Chat")
        tab("Code")
        look()
        wait("the same after a visit to Chat", hasText("Your computer is showing the sessions of Garden."))
        assertEquals(listOf("projects", "garden"), window.pressed)
        assertTrue(shows(hasText("See its sessions")))
        assertEquals(0, window.asked)
    }

    @Test
    fun testG1TheSessionsOfAnotherProjectAreSaidAndNotLeftForTheOldSession() {
        val window = open(CodeWindow(Page.Git, small = true, front = "Garden"), Tab.Chat)
        tab("Code")
        wait("whose sessions show", hasText("Your computer is showing the sessions of Garden."))
        assertTrue(shows(hasText("See its sessions")))
        assertTrue("No failure is said", !shows(hasText(NOT_BACK)) && !shows(hasText("Try again")))
        window.fake.delivered.clear()
        tab("Chat")
        tab("Code")
        look()
        wait("the same after a visit to Chat", hasText("Your computer is showing the sessions of Garden."))
        assertTrue("${window.pressed}", window.pressed.isEmpty())
    }

    @Test
    fun testH3OpenGoesOnWithARequestThatWaits() {
        val window = open(CodeWindow(Page.Start, small = true, request = "A shop for bulbs"))
        tap(hasText("Choose one of your projects"))
        tap(SemanticsMatcher("Shop") { it.config.getOrNull(SemanticsActions.OnClick)?.label?.contains("Shop") == true })
        tap(hasText("See its sessions"))
        opensASession()
        wait("the conversation", hasText("The opening hours are on the page now."))
        wait("where the request is", hasText("Your request waits in the message box on your computer."))
        assertEquals(mapOf("session-7" to "A shop for bulbs"), window.boxes.toMap())
        assertTrue(window.sent.isEmpty())
    }

    /** As SovraHarness 0.78.2 does: the conversation shows by the time the phone looks, and so nothing is left to press. */
    @Test
    fun openPressesNothingWhereTheComputerBringsTheSessionInFront() {
        val window = open(CodeWindow(Page.Git, small = true).apply { bringsOpened = true }, Tab.Chat)
        look()
        tap(hasContentDescription("Opens notifications, sessions and settings", substring = true))
        tap(hasText("Sessions"))
        opensASession()
        wait("the conversation", hasText("The opening hours are on the page now."))
        repeat(3) { look() }
        assertEquals("It was asked to open the session", 1, window.asked)
        assertTrue("${window.pressed}", window.pressed.isEmpty())
        assertEquals(Page.Session, window.page)
    }

    @Test
    fun testH4ANewProjectWithoutWordsStaysOnTheStartPage() {
        val window = open(CodeWindow(Page.Start, small = true, carried = CodeWindow.Carried("", board = true)))
        wait("the board", hasText("For your Raspberry Pi 5 at pi@kitchen.local"))
        wait("what comes after", hasText("Once it is saved, tell the helper what you want to make."))
        tap(hasText("Choose one of your projects"))
        tap(hasText("New project"))
        wait("the page again", hasText("For your Raspberry Pi 5 at pi@kitchen.local"))
        assertTrue("${window.pressed}", "new" !in window.pressed)
        tab("Chat")
        tab("Code")
        look()
        assertEquals(Page.Start, window.page)

        // Open on a session would change the board of that one.
        tap(hasText("Choose one of your projects"))
        tap(SemanticsMatcher("Shop") { it.config.getOrNull(SemanticsActions.OnClick)?.label?.contains("Shop") == true })
        tap(hasText("See its sessions"))
        opensASession()
        wait("what comes first", hasText(PLACE_FIRST))
        wait("the page once more", hasText("For your Raspberry Pi 5 at pi@kitchen.local"))
        assertEquals(Page.Start, window.page)
        assertTrue(window.boards.isEmpty())
    }

    @Test
    fun testI1AWayThatWasCutIsGoneOnWithWhenTheConnectionIsBack() {
        val window = CodeWindow(Page.Git, small = true)
        val wire = CodeWire(window)
        val press = window.fake.onDeliver
        window.fake.onDeliver = { input ->
            press?.invoke(input)
            // The Start page is open there now, and nobody asked for it.
            if (window.pressed == listOf("projects", "new")) wire.dies = wire.count
        }
        open(window, Tab.Chat, wire)
        look()
        tab("Code")
        compose.waitUntil("the connection to go", 20_000) { wire.dies != null && checkNotNull(store).state.value.phase != Phase.Connected }
        assertEquals(Page.Start, window.page)
        assertTrue(!shows(hasText("What do you want to build?")))
        wire.dies = null
        wait("the conversation", hasText("The opening hours are on the page now."))
        assertEquals(listOf("projects", "new", "projects", "new"), window.pressed)
    }

    @Test
    fun testI2LaterItIsSaidWithTryAgain() {
        val visits = CodeVisits(CodeVisit(startedFor = "session-7"))
        val window = open(CodeWindow(Page.Start, small = true)) { store ->
            store.state.collectAsState().value.snapshot?.let { CodePanel(store, it, live = true, onScroll = { _, _ -> }, visits = visits) }
        }
        compose.runOnUiThread { checkNotNull(store).startLive() }
        wait("that it did not come", hasText(NOT_BACK))
        assertTrue(!shows(hasText("What do you want to build?")))
        assertTrue(window.pressed.isEmpty())
        tap(hasText("Try again"))
        wait("the conversation", hasText("The opening hours are on the page now."))
        assertEquals(listOf("projects", "new"), window.pressed)
    }

    @Test
    fun testJWhatStartsAtOnceAndWhatWaits() {
        val window = open(CodeWindow(Page.Start, request = "A shop for bulbs").apply { asksToCreate = true })
        wait("what Keep working does", hasText("Your request starts there right away."))
        wait("what choosing a project does", hasText(REQUEST_WAITS_ON))
        // After Cancel the typed folder is still there.
        val folder = SemanticsMatcher("the box for the folder") { it.config.contains(SemanticsActions.SetText) }
        wait("the box for the folder", folder)
        compose.onAllNodes(folder).onFirst().performTextReplacement("/home/sam/bulbs")
        tap(hasText("Start here"))
        wait("the question", hasText("Create the folder"))
        val asks = SemanticsMatcher("asks whether to create it") { node ->
            (node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).any { "exist. Create it?" in it }
        }
        assertEquals("It is asked once, and is no problem", 1, compose.onAllNodes(asks).fetchSemanticsNodes().size)
        tap(hasText("Cancel"))
        wait("the typed folder", hasText("/home/sam/bulbs"))
        assertEquals("A shop for bulbs", window.request)
    }

    @Test
    fun testK1TheCursorInTheCardsOwnBoxKeepsTheCard() {
        var height by mutableStateOf(520.dp)
        open(CodeWindow(Page.Session).apply {
            asks = "Edit index.html"
            draw()
        }) { InABox(it, height) }
        compose.runOnUiThread { checkNotNull(store).startLive() }
        tap(hasText("Tell it what to do instead"))
        val box = SemanticsMatcher("the box for the answer") { it.config.contains(SemanticsActions.SetText) && it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(BOX) != true }
        wait("the box", box)
        compose.onAllNodes(box).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        assertTrue("There is room for both", !shows(hasContentDescription("Answer later")))
        // As the keyboard does.
        height = 190.dp
        wait("the way back to the message box", hasContentDescription("Answer later"))
        assertTrue(shows(box and isFocused()))
        assertTrue(!shows(hasText("Review request")))
    }

    @Test
    fun testK2AndK3TheNextQuestionOfTheStepIsThereWithStopInReach() {
        val first = CodeFixtures.observed(CodeFixtures.QUESTION)
        val question = checkNotNull(codeScreen(first)?.conversation?.waiting?.question).text
        val window = CodeWindow(Page.Session)
        window.fake.onInspect = null
        window.fake.show(first)
        open(window) { InABox(it, 190.dp) }
        compose.runOnUiThread { checkNotNull(store).startLive() }
        tap(hasText("Review request"))
        wait("the first question", hasText(question))
        assertTrue(shows(hasContentDescription("Stop the helper")) && shows(hasContentDescription("Answer later")))
        window.fake.show(first.copy(elements = first.elements.map { if (it.label?.contains(question) == true) it.copy(label = it.label.replace(question, "Which colour?")) else it }))
        window.fake.revision += 1
        look()
        wait("the next question", hasText("Which colour?"))
        assertTrue(shows(hasContentDescription("Stop the helper")) && shows(hasContentDescription("Answer later")))
    }

    @Composable
    private fun InABox(store: RemoteStore, height: Dp) = Box(Modifier.requiredSize(360.dp, height)) {
        store.state.collectAsState().value.snapshot?.let { CodePanel(store, it, live = true, onScroll = { _, _ -> }) }
    }

    @Test
    fun testLCodeIsShownThereAgainOnlyWhileItIsInViewHere() {
        // The app opens on the tab it had. That is not an ask.
        val window = open(CodeWindow(Page.Session).apply {
            away = true
            draw()
        })
        wait("what shows there", hasText("Your computer is showing another page of Sovra."))
        look()
        assertTrue("${window.pressed}", window.pressed.isEmpty())
        tap(hasText("Show Code there"))
        wait("the conversation", hasText("The opening hours are on the page now."))
        // Somebody there goes to another tab.
        window.away = true
        window.draw()
        look()
        wait("the conversation again", hasText("The opening hours are on the page now."))
        assertEquals(listOf("code-tab", "code-tab"), window.pressed)
        tab("Chat")
        window.away = true
        window.draw()
        look()
        assertEquals("Not from another tab here", 2, window.pressed.count { it == "code-tab" })
    }

    @Test
    fun aRequestThatWaitsIsNotDroppedByNewProject() {
        val window = open(CodeWindow(Page.Start, small = true, request = "A shop for bulbs"))
        tap(hasText("Choose one of your projects"))
        wait("the projects", hasText(REQUEST_STAYS, substring = true))
        window.fake.delivered.clear()
        tap(hasText("New project"))
        assertEquals("A shop for bulbs", window.request)
        assertTrue("${window.pressed}", "new" !in window.pressed)
        wait("the request", hasText("A shop for bulbs", substring = true))
    }

    @Test
    fun aFolderThatWasOpenedShowsItsNewSession() {
        val window = open(CodeWindow(Page.Start))
        val folder = SemanticsMatcher("the box for the folder") { it.config.contains(SemanticsActions.SetText) }
        wait("the box for the folder", folder)
        compose.onAllNodes(folder).onFirst().performTextReplacement("~/Projects/pottery")
        tap(hasText("Open this folder"))
        wait("its project", hasContentDescription("Project pottery", substring = true))
        wait("the conversation", hasText("The opening hours are on the page now."))
        assertEquals(CodeWindow.NEW_SESSION, window.fake.codeSession)
        window.fake.delivered.clear()
        tab("Chat")
        tab("Code")
        look()
        wait("the same after a visit to Chat", hasContentDescription("Project pottery", substring = true))
        assertEquals(CodeWindow.NEW_SESSION, window.fake.codeSession)
        assertTrue("${window.pressed}", window.pressed.isEmpty())
    }

    @Test
    fun test8LeavingTheRunningPageBringsTheConversationBack() {
        val window = open(CodeWindow(Page.Session).apply {
            live = Live.Beside
            runs = "localhost:5173"
            draw()
        })
        part("See it running")
        tap(hasText("Give the page all the room"))
        look()
        assertEquals(Live.Full, window.live)
        back()
        wait("the conversation", hasText("The opening hours are on the page now."))
        assertEquals(Live.Beside, window.live)

        // Somebody there gives it all the room again: that is said, and not taken away.
        window.fake.delivered.clear()
        window.press("live-full")
        look()
        wait("what the computer shows", hasText("Your computer is showing your project running."))
        assertTrue("${window.pressed}", window.pressed.isEmpty())
        tap(hasText("Show the conversation"))
        wait("the conversation again", hasText("The opening hours are on the page now."))
        assertEquals(listOf("live-full"), window.pressed)
    }

    @Test
    fun test9WhatAnswersOnlyThereIsNoButton() {
        val window = open(CodeWindow(Page.Session).apply {
            live = Live.Beside
            runs = "localhost:5173"
            draw()
        })
        part("See it running")
        val browser = hasText("Open this page in your own browser")
        wait("its name", browser)
        assertTrue(shows(hasText("On your computer")) && shows(hasText("This answers only at your computer.")))
        assertTrue(!shows(browser and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)))
        assertTrue(shows(SemanticsMatcher("a row to press") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Load the page again" }))

        // It goes on running when its page is closed there, and the phone can not open that again.
        window.press("live-close")
        look()
        wait("that it runs", hasText("Your project is running on your computer."))
        assertTrue(shows(hasText("localhost:5173")) && !shows(hasText("Not running right now")))
        assertTrue(!shows(hasText("See it running") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick) and !SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)))

        window.press("live-stop")
        window.starts = "Run"
        window.draw()
        look()
        wait("how to start it", hasText("To start it, tap + in the message box, then “Run the project”. The helper starts it and asks first if it has to."))
        assertTrue(window.declined.isEmpty())
    }

    @Test
    fun testH5ARequestForABoardStaysOnTheStartPage() {
        val window = open(CodeWindow(Page.Start, small = true, carried = CodeWindow.Carried("A garden light", board = true)))
        wait("what Keep working does", hasText("Your request starts there right away. That session then works for your Raspberry Pi 5."))
        assertTrue("An Open does not take it along", !shows(hasText(REQUEST_WAITS_ON)))
        tap(hasText("Choose one of your projects"))
        tap(SemanticsMatcher("Shop") { it.config.getOrNull(SemanticsActions.OnClick)?.label?.contains("Shop") == true })
        tap(hasText("See its sessions"))
        opensASession()
        wait("what comes first", hasText(PLACE_FIRST))
        assertEquals(Page.Start, window.page)
        assertTrue(window.boards.isEmpty() && window.boxes.isEmpty() && window.sent.isEmpty())
    }

    @Test
    fun test11AWayThatWasCutIsKnownAfterAVisitToSettings() {
        val window = CodeWindow(Page.Git, small = true)
        val wire = CodeWire(window)
        val press = window.fake.onDeliver
        window.fake.onDeliver = { input ->
            press?.invoke(input)
            // The Start page is open there now, and nobody asked for it.
            if (window.pressed == listOf("projects", "new")) wire.dies = wire.count
        }
        var settings by mutableStateOf(false)
        open(window, wire = wire) { if (settings) Box(Modifier) else RemoteScreen(it, onSettings = {}, onUnpaired = {}, startTab = Tab.Chat) }
        look()
        tab("Code")
        compose.waitUntil("the connection to go", 20_000) { wire.dies != null && checkNotNull(store).state.value.phase != Phase.Connected }
        assertEquals(Page.Start, window.page)
        settings = true
        compose.waitForIdle()
        settings = false
        compose.waitForIdle()
        wire.dies = null
        wait("the tabs", hasText("Code"))
        tab("Code")
        wait("the conversation", hasText("The opening hours are on the page now."))
        assertEquals(listOf("projects", "new", "projects", "new"), window.pressed)
    }

    /** Opens a part of the project, from the sheet or from the row of parts. */
    private fun part(title: String) {
        wait("the conversation", hasText("The opening hours are on the page now."))
        if (shows(hasContentDescription("Everything in this project"))) tap(hasContentDescription("Everything in this project"))
        tap(SemanticsMatcher("Open $title") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open $title" })
    }

    /** The way back from a part, on a phone or in a wide window. */
    private fun back() = tap(SemanticsMatcher("the way back") {
        val label = it.config.getOrNull(SemanticsActions.OnClick)?.label.orEmpty()
        label == BACK_TO_TALK || CodePart.entries.any { part -> label == "Close ${part.title}" }
    } or hasContentDescription("Close Where this project runs"))

    @Test
    fun wordsThatWereNotSentAreThereAfterAVisitToChat() {
        val window = open(CodeWindow(Page.Session).apply {
            asks = "Edit index.html"
            draw()
        })
        tap(hasContentDescription("Tell it what to do instead") or hasText("Tell it what to do instead"))
        val answer = SemanticsMatcher("the box for the answer") { it.config.contains(SemanticsActions.SetText) && it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(BOX) != true }
        wait("the box", answer)
        compose.onAllNodes(answer).onFirst().performTextReplacement("Keep the old hours too")
        compose.onNodeWithContentDescription(BOX).performTextReplacement("And make the logo larger")
        tab("Chat")
        tab("Code")
        wait("the answer again", hasText("Keep the old hours too"))
        // With large text on a small phone the card has the place of the message box.
        val later = hasContentDescription("Answer later")
        if (shows(later)) tap(later)
        compose.onNodeWithContentDescription(BOX).assertTextContains("And make the logo larger")

        // Somebody answers it at the computer: the words go under the message, on a line of their own.
        window.asks = null
        window.draw()
        look()
        compose.waitUntil("the words under the message", 20_000) { shows(hasText("And make the logo larger\nKeep the old hours too")) }
        assertTrue(window.pressed.isEmpty())
    }

    /** The computer shows late that More was closed. The person has opened it again by then, and it stays open for them. */
    @Test
    fun aPartThatIsOpenedAgainAtOnceStaysOpen() {
        val window = open(CodeWindow(Page.Session))
        part("More")
        look()
        assertEquals("more-btn", window.strip)
        window.slow = 4
        back()
        part("More")
        repeat(12) { look() }
        assertEquals("${window.pressed}", "more-btn", window.strip)
        assertTrue("More is in front here", !shows(hasText("The opening hours are on the page now.")))

        // Somebody at the computer closes it: then it closes here too, and is not opened again.
        window.slow = 0
        window.fake.delivered.clear()
        window.press("more-btn")
        look()
        wait("the conversation", hasText("The opening hours are on the page now."))
        assertEquals(null, window.strip)
    }

    /** What lies over the running page closes, and the page that was asked for stays. */
    @Test
    fun seeItRunningStopsAtTheRunningPage() {
        val window = open(CodeWindow(Page.Session, small = true).apply {
            live = Live.Beside
            runs = "localhost:5173"
            pane = CodeWindow.Pane.File
            files = true
            draw()
        })
        tap(hasContentDescription("Everything in this project"))
        tap(SemanticsMatcher("Open See it running") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open See it running" })
        wait("the page", hasText("Load the page again"))
        repeat(3) { look() }
        assertTrue(shows(hasText("Load the page again")))
        assertEquals(Live.Beside, window.live)
        assertTrue("${window.pressed}", "live-back" !in window.pressed)
    }

    /** The line about the board, in the sheet of everything, or its button over the conversation of a wide window. */
    private fun whereItRuns() {
        wait("the conversation", hasText("The opening hours are on the page now."))
        if (shows(hasContentDescription("Everything in this project"))) tap(hasContentDescription("Everything in this project"))
        tap(SemanticsMatcher("where it runs") { it.config.getOrNull(SemanticsActions.OnClick)?.label == RUNS_ON } or (hasContentDescription("$RUNS_ON. Change where it runs") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)))
    }

    private val address = SemanticsMatcher("the box for the address") { it.config.contains(SemanticsActions.SetText) && it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("pi@raspberrypi.local") == true }

    @Test
    fun whereTheProjectRunsHasAPageOfItsOwn() {
        val window = open(CodeWindow(Page.Session).apply {
            board = "Pi 5 · pi@kitchen.local"
            draw()
        })
        whereItRuns()
        wait("the board", hasText("Board or computer") and hasText("Pi 5 · pi@kitchen.local"))
        assertTrue(shows(hasText("Where this project runs") or hasContentDescription("Where this project runs", substring = true)))
        repeat(3) { look() }
        assertEquals("It is brought forward once", listOf("runs-on"), window.pressed)
        assertEquals("runs-on", window.strip)
        wait("the box", address)
        compose.onAllNodes(address).onFirst().performTextReplacement("pi@garden.local")
        tap(hasText("Set the address"))
        look()
        assertEquals("Pi 5 · pi@garden.local", window.board)
        wait("the new address", hasText("Board or computer") and hasText("Pi 5 · pi@garden.local"))
        tap(hasText("Board or computer"))
        tap(hasText("Cancel"))
        assertTrue("Nothing is chosen", window.pressed.none { it == "device" })

        // Back leads to the conversation, and it closes there.
        back()
        wait("the conversation", hasText("The opening hours are on the page now."))
        look()
        assertEquals(null, window.strip)
    }

    @Test
    fun whereItRunsIsReachedFromMoreAndLeadsToTheConversation() {
        val window = open(CodeWindow(Page.Session).apply {
            board = "Pi 5 · pi@kitchen.local"
            draw()
        })
        part("More")
        look()
        assertEquals("more-btn", window.strip)
        tap(SemanticsMatcher("its row in More") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Change where this project runs" })
        wait("the board", hasText("Board or computer"))
        look()
        assertEquals("runs-on", window.strip)
        back()
        wait("the conversation", hasText("The opening hours are on the page now."))
        look()
        assertEquals(null, window.strip)

        // The computer shows late that it was closed. The person has opened it again by then.
        window.slow = 4
        whereItRuns()
        back()
        whereItRuns()
        repeat(12) { look() }
        assertEquals("${window.pressed}", "runs-on", window.strip)
        assertTrue("It is in front here", shows(hasText("Board or computer")))
        // Somebody closes it there.
        window.slow = 0
        window.fake.delivered.clear()
        window.press("runs-on")
        look()
        wait("the conversation again", hasText("The opening hours are on the page now."))
        assertTrue("${window.pressed}", window.pressed.isEmpty())
    }

    @Test
    fun reviewChangesIsFoundInMoreWhereTheBarHasNoRoomForIt() {
        val window = open(CodeWindow(Page.Session, small = true, tiny = true))
        part("Review changes")
        wait("the review", hasText("No changed files to review."))
        assertEquals(listOf("more-btn", "more-review"), window.pressed)
        back()
        wait("the conversation", hasText("The opening hours are on the page now."))
        look()
        assertEquals(null, window.strip)
    }

    @Test
    fun aNameIsWrittenOverThePage() {
        val window = open(CodeWindow(Page.Session).apply {
            name = "Opening hours"
            draw()
        })
        fun rename() {
            wait("the conversation", hasText("The opening hours are on the page now."))
            if (shows(hasContentDescription("Everything in this project"))) tap(hasContentDescription("Everything in this project"))
            tap(hasContentDescription("Rename Opening hours"))
            wait("the dialog", hasText("Rename session"))
        }
        val box = SemanticsMatcher("the box for the name") { it.config.contains(SemanticsActions.SetText) && it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Session name") == true }
        rename()
        tap(hasText("Cancel"))
        assertTrue("The page stays", shows(hasText("The opening hours are on the page now.")))
        assertTrue("${window.pressed}", window.pressed.isEmpty())
        rename()
        compose.onAllNodes(box).onFirst().performTextReplacement("Winter hours")
        tap(hasText("Save name"))
        look()
        assertEquals("Winter hours", window.name)
        assertEquals(null, window.strip)
        assertTrue(shows(hasText("The opening hours are on the page now.")) && !shows(hasText("Rename session")))
    }

    @Test
    fun aPrivatePageIsLeftAtTheComputer() {
        val window = open(CodeWindow(Page.Session))
        wait("the conversation", hasText("The opening hours are on the page now."))
        window.private = true
        look()
        wait("who can leave it", hasText("Leave that page there", substring = true))
        tap(hasText("Look again"))
        look()
        assertTrue(window.pressed.isEmpty())
        // It is left there on the page Git, and that is what the phone says then.
        window.private = false
        window.show(Page.Git)
        look()
        wait("what the computer shows", hasText("Your computer is showing Git history."))
        assertTrue("${window.pressed}", window.pressed.isEmpty())
    }
}
