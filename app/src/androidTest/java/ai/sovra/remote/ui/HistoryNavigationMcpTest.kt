package ai.sovra.remote.ui

import ai.sovra.remote.MainActivity
import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.Phase
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.Bounds
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.MeetingComputer
import ai.sovra.remote.protocol.desktopAddress
import android.content.ClipboardManager
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertTextEquals
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The external MCP driver operates the phone; only its paired computer is fake. */
@RunWith(AndroidJUnit4::class)
class HistoryNavigationMcpTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun opensRememberedHistoryAndShowsFailures() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("history-mcp") == "true")
        val reviews = InstrumentationRegistry.getArguments().getString("reviews") == "true"
        val references = InstrumentationRegistry.getArguments().getString("references") == "true"
        val meetings = InstrumentationRegistry.getArguments().getString("meetings") == "true"
        val projectChat = InstrumentationRegistry.getArguments().getString("project-chat") == "true"
        val noteSubmitted = CompletableDeferred<Unit>()
        val noteEdited = CompletableDeferred<Unit>()
        val project = MeetingComputer()
        val answer = "July 22 [1]. Check [2].\n\n**Document references**\n\n- [1] `adgm/policy.pdf` · lines 12–15\n- [2] `rules.md` · line 7"
        val adaptive = InstrumentationRegistry.getArguments().getString("adaptive-history") == "true"
        val research = InstrumentationRegistry.getArguments().getString("research") == "true"
        val activity = compose.activity
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = File(context.filesDir, "history-mcp").apply { mkdirs() }
        val storage = Storage(context)
        storage.saveDesktop(SavedDesktop(desktopAddress, "History test computer", 1))
        val desktop = FakeDesktop().apply { paired = true }
        fun records(open: String) {
            desktop.chatSession = open
            desktop.records = mapOf("chats" to Json.parseToJsonElement("""{"chats":[{"id":"launch","title":"Plan the launch","kind":"chat","pinned":false,"updated_at_ms":2,"preview":"","messages":2},{"id":"cafe","title":"Quiet café","kind":"chat","pinned":false,"updated_at_ms":1,"preview":"","messages":2}],"total":2,"open":"$open"}"""))
        }
        fun showRows(reply: String = "The current conversation.") {
            desktop.elements.clear()
            desktop.element("search", "Search chats", "TextInput", 100.0)
            desktop.element("c1", "Open conversation Plan the launch", "Button", 300.0)
            val log = desktop.element("log", "Conversation", "Log", 80.0)
            desktop.replace(log, log.copy(bounds = Bounds(200.0, 80.0, 800.0, 600.0)))
            val answer = desktop.element("reply", reply, "Article", 400.0)
            desktop.replace(answer, answer.copy(bounds = Bounds(250.0, 400.0, 600.0, 60.0)))
            desktop.element("composer", "Message Sovra", "MultilineTextInput", 700.0)
        }
        val opened = mutableListOf<String>()
        val browser = object : UriHandler {
            override fun openUri(uri: String) {
                opened.add(uri)
                File(folder, "source-opened").writeText("")
            }
        }
        fun researchCard(step: Int): String {
            val phase = when (step) { 1 -> "researching"; 2 -> "writing"; else -> "done" }
            val status = when (step) { 1 -> "Reading project notes"; 2 -> "Reviewed 12 estimates"; else -> "Report ready in chat" }
            return """{"kind":"research","phase":"$phase","finished":${step == 3},"title":"Launch research","status":"$status","rows":[
                    {"title":"Review launch costs","state":"Done","detail":"The estimates match.","sources":[
                      {"title":"Lab study","url":"https://example.test/study","read":true},
                      {"title":"Field trials","url":"https://example.test/trials","read":false}]},
                    {"title":"Compare options","state":"${if (step == 3) "Done" else "Working"}","detail":"**Comparing plans**"}]}"""
        }
        fun showResearch(step: Int) {
            showRows(if (step == 0) "Starting the launch review." else "The team is comparing the launch options.")
            desktop.element("stop", "Stop generating", "Button", 710.0)
            if (step == 0) return // Stop arrived before the first status.
            val status = desktop.element("progress", if (step == 1) "Checking sources…" else "Comparing estimates…", "Status", 500.0)
            desktop.replace(status, status.copy(bounds = Bounds(250.0, 500.0, 600.0, 60.0)))
            desktop.liveTeam = Json.parseToJsonElement(
                """{"message_id":"research-12-research","activity_cards":[${researchCard(step)}]}"""
            ).jsonObject
        }
        val decisions = mutableListOf<String>()
        runBlocking(Dispatchers.Main) {
            showRows()
            if (references) {
                records("launch")
                showRows("July 22 [1]. Check [2]…")
                val article = desktop.elements.single { it.target == "reply" }
                desktop.replace(article, article.copy(messageId = "cited-answer", chatMessageIndex = 7))
                desktop.onRead = { query ->
                    if (query["kind"]?.jsonPrimitive?.content == "messages" && query["before"]?.jsonPrimitive?.content == "8") {
                        buildJsonObject {
                            put("chat", "launch")
                            put("messages", buildJsonArray {
                                add(buildJsonObject {
                                    put("from", "sovra")
                                    put("id", "cited-answer")
                                    put("text", answer)
                                })
                            })
                        }
                    } else desktop.records?.get(query["kind"]?.jsonPrimitive?.content)?.jsonObject
                }
            }
            if (reviews) {
                records("launch")
                desktop.element("new", "Start a fresh conversation", "Button", 20.0)
                desktop.onRead = { query ->
                    when (query["kind"]?.jsonPrimitive?.content) {
                        "messages" -> if (desktop.chatSession == "fresh") {
                            Json.parseToJsonElement("""{"chat":"fresh","messages":[],"approvals":[]}""").jsonObject
                        } else {
                            val cards = when (decisions.size) {
                                0 -> """{"id":"renew:a","command":"WhatsApp message","reason":"Meet at noon?","choices":[{"id":"allow_once","label":"Review again"}]}"""
                                1 -> """{"id":"send:b","command":"WhatsApp message","reason":"Meet at noon?","choices":[{"id":"allow_once","label":"Send"},{"id":"deny","label":"Cancel"}]}"""
                                else -> ""
                            }
                            Json.parseToJsonElement("""{"chat":"launch","messages":[{"id":"research-12-closing","from":"sovra","text":"Report with sources"}],"approvals":[$cards]}""").jsonObject
                        }
                        "approval" -> {
                            decisions.add(listOf("chat","id","choice").joinToString("/") { query.getValue(it).jsonPrimitive.content })
                            Json.parseToJsonElement("""{"applied":true}""").jsonObject
                        }
                        else -> desktop.records?.get(query["kind"]?.jsonPrimitive?.content)?.jsonObject
                    }
                }
            }
            if (meetings) {
                records("launch")
                desktop.onRead = { query -> project.answer(query) ?: desktop.records?.get(query["kind"]?.jsonPrimitive?.content)?.jsonObject }
            }
            if (adaptive || projectChat) records("current")
            if (research) desktop.chatSession = "launch"
            desktop.onDeliver = { input ->
                if (input.action == "type" && input.text == "/" && desktop.elements.none { it.target == "find" }) {
                    repeat(8) { desktop.element("match$it", "/match-$it. Find a matching item.", "Button") }
                    desktop.element("find", "/find-and-open. Read a connected file. <filename>", "Button")
                }
                if (reviews && input.target == "new") {
                    records("fresh")
                    desktop.elements.removeAll { it.target == "reply" }
                }
                if (projectChat && input.key == "enter") {
                    desktop.element("warning", "Choose a project before saving this note.", "Alert", 450.0)
                    // Keep the response in flight until MCP has edited the phone draft.
                    desktop.replyDelayMs = {
                        desktop.replyDelayMs = { 0L }
                        noteSubmitted.complete(Unit)
                        noteEdited.await()
                        0L
                    }
                }
                if (research && input.key == "enter") showResearch(0)
                if (input.target == "expand") showRows()
                if (input.target == "c1") {
                    // A slow relay acknowledges the click after the old eight-second deadline.
                    desktop.replyDelayMs = { desktop.replyDelayMs = { 0L }; 10_000L }
                    showRows("A reply from the older chat.")
                    if (adaptive) records("launch")
                }
            }
        }
        val store = runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() } }
        fun signal(name: String) { File(folder, name).writeText("") }
        fun waitFor(name: String) { compose.waitUntil(90_000) { File(folder, name).exists() } }
        try {
            compose.runOnUiThread {
                activity.setContent {
                    SovraTheme(if ((meetings || references) && activity.resources.configuration.fontScale > 1f) Appearance.Dark else Appearance.Light) {
                        CompositionLocalProvider(LocalUriHandler provides browser) {
                            RemoteScreen(store, onSettings = {}, onUnpaired = {}, startTab = if (adaptive || reviews || references || meetings || projectChat) Tab.Chat else Tab.Chats)
                        }
                    }
                }
            }
            compose.waitUntil(15_000) { store.state.value.snapshot != null }
            if (projectChat) {
                signal("ready")
                try {
                    compose.waitUntil(30_000) { noteSubmitted.isCompleted }
                    signal("note-submitted")
                    waitFor("note-edited")
                } finally {
                    noteEdited.complete(Unit)
                }
                waitFor("finished")
                compose.onNodeWithContentDescription("Message to Sovra").assertTextEquals("/note @missing Budget: Keep the quote today")
                assertEquals(listOf("/note @missing Budget: Keep the quote"), desktop.delivered.mapNotNull { it.text })
                assertEquals(1, desktop.delivered.count { it.key == "enter" })
                return
            }
            if (meetings) {
                signal("ready")
                compose.waitUntil(180_000) { File(folder, "finished").exists() }
                assertEquals(2, project.writes.size)
                assertEquals(2L, project.revision)
                assertEquals("Site visit", project.title)
                assertEquals("Measured the room.\nAction: Call Malik\nDone.", project.notes)
                assertEquals(listOf("Call Malik"), project.actions)
                assertTrue("Meetings don't type through the desktop UI", desktop.delivered.isEmpty())
                return
            }
            if (references) {
                signal("ready")
                waitFor("finished")
                compose.runOnUiThread {
                    val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
                    assertEquals(answer, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
                    assertTrue(clipboard.primaryClipDescription?.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true)
                }
                assertTrue("Copy stays on the phone", desktop.delivered.isEmpty())
                return
            }
            if (reviews) {
                signal("ready")
                waitFor("finished")
                assertEquals(1, desktop.delivered.count { it.target == "new" })
                assertEquals("fresh", desktop.chatSession)
                assertEquals(listOf("launch/renew:a/allow_once", "launch/send:b/allow_once"), decisions)
                compose.onNodeWithText("Meet at noon?").assertDoesNotExist()
                return
            }
            compose.waitUntil(15_000) { store.state.value.hasReadChats }
            compose.onNodeWithText("Plan the launch").assertIsDisplayed()
            runBlocking(Dispatchers.Main) {
                desktop.elements.clear()
                desktop.element("expand", "Expand sidebar and chat history", "Button", 10.0)
                desktop.element("composer", "Message Sovra", "MultilineTextInput", 700.0)
                store.refresh()
            }
            signal("ready")
            if (adaptive) {
                waitFor("searched")
                compose.onNodeWithText("Quiet café").assertIsDisplayed()
                compose.onNodeWithText("Plan the launch").assertDoesNotExist()
                assertTrue("Local history search must not type into the computer", desktop.delivered.isEmpty())
                signal("search-checked")
                for ((stage, wide) in listOf("narrow" to false, "wide-again" to true)) {
                    waitFor(stage)
                    compose.waitUntil(15_000) { (activity.resources.configuration.screenWidthDp >= 1200) == wide }
                    compose.waitForIdle()
                    assertSame("Resizing retains the Activity", activity, compose.activity)
                    val composer = compose.onNodeWithContentDescription("Message to Sovra")
                    composer.assertTextEquals("Keep this unfinished chat request")
                    if (wide) compose.onNodeWithText("Your chats").assertIsDisplayed()
                    else compose.onNodeWithText("Your chats").assertDoesNotExist()
                    val bounds = composer.fetchSemanticsNode().boundsInWindow
                    assertTrue("Composer stays inside the resized window", bounds.width > 0 && bounds.height > 0 && bounds.left >= 0 && bounds.right <= activity.window.decorView.width + 1)
                    assertTrue("Resizing must not send input", desktop.delivered.isEmpty())
                    signal("$stage-checked")
                }
            }
            fun interruptLink(stage: String, update: () -> Unit) {
                waitFor("drop-$stage")
                compose.runOnUiThread {
                    desktop.unreachable = true
                    desktop.closeConnections()
                }
                compose.waitUntil(15_000) { store.state.value.phase == Phase.Unreachable }
                signal("offline-$stage")
                waitFor("restore-$stage")
                compose.runOnUiThread {
                    update()
                    desktop.unreachable = false
                }
                compose.waitUntil(45_000) { store.state.value.phase == Phase.Connected }
            }
            interruptLink("connection") { showRows("The answer finished while the phone was offline.") }
            compose.onNodeWithText("The answer finished while the phone was offline.").assertIsDisplayed()
            if (research) {
                waitFor("thinking")
                compose.onNodeWithText("Sovra is thinking…").assertIsDisplayed()
                compose.runOnUiThread { showResearch(1) }
                val composer = compose.onNodeWithContentDescription("Message to Sovra")
                interruptLink("sources") { showResearch(2) }
                composer.assertTextEquals("Keep this follow-up for later")
                interruptLink("estimates") {
                    desktop.liveTeam = null
                    showRows("Report excerpt")
                    desktop.elements.removeAll { it.target == "reply" }
                    val report = (1..48).joinToString("\n\n") { "Option $it has been checked against the research notes." }
                    desktop.onRead = { query ->
                        if (query["kind"]?.jsonPrimitive?.content == "messages") {
                            val previous = if (query["limit"]?.jsonPrimitive?.content == "2")
                                """{"id":"research-12-research","from":"sovra","activity_cards":[${researchCard(3)}]},""" else ""
                            val closing = JsonPrimitive("$report\n\nReview complete. All 48 options checked.")
                            Json.parseToJsonElement("""{"chat":"launch","messages":[${previous}{"id":"research-12-closing","from":"sovra","text":$closing}]}""").jsonObject
                        } else null
                    }
                }
                composer.assertTextEquals("Keep this follow-up for later")
                assertEquals(listOf("https://example.test/study"), opened)
                assertEquals(1, desktop.delivered.count { it.key == "enter" })
                assertEquals(listOf("Research our launch options"), desktop.delivered.mapNotNull { it.text })
            }
            assertEquals(1, desktop.delivered.count { it.target == "c1" })
            waitFor("opened")
            assertEquals(1, desktop.delivered.count { it.target == "expand" })
            runBlocking(Dispatchers.Main) {
                if (research) {
                    desktop.chatSession = null
                    desktop.onRead = null
                }
                showRows("A reply from the older chat.")
                store.refresh()
            }
            signal("browse-ready")
            waitFor("list-ready")
            runBlocking(Dispatchers.Main) {
                desktop.elements.clear()
                desktop.element("composer", "Message Sovra", "MultilineTextInput", 700.0)
                desktop.onDeliver = null
                store.refresh()
            }
            signal("error-ready")
            waitFor("finished")
            compose.onNodeWithText("Plan the launch").assertIsDisplayed()
            compose.onNodeWithText("Could not open that chat from your computer’s current screen. Show its chat history and try again.").assertIsDisplayed()
        } finally {
            compose.runOnUiThread { activity.setContent {}; store.stopLive() }
            folder.deleteRecursively()
        }
    }
}
