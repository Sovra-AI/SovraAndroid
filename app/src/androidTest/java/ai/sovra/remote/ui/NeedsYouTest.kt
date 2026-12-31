package ai.sovra.remote.ui

import ai.sovra.remote.MainActivity
import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.notify.PhoneNotifier
import ai.sovra.remote.protocol.Bounds
import ai.sovra.remote.protocol.CODE_CONVERSATION
import ai.sovra.remote.protocol.CODE_WORKSPACE
import ai.sovra.remote.protocol.CodeFixtures
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.REVIEW_BAR_LABEL
import ai.sovra.remote.protocol.REVIEW_CHANGES
import ai.sovra.remote.protocol.REVIEW_CLOSE
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.desktopAddress
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

/** Opening the app with one, several or no things waiting, the one notifications switch, and choosing a folder. */
@RunWith(AndroidJUnit4::class)
class NeedsYouTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    /** Agents that wait for an OK; answering one takes it off both lists, as on the computer. */
    private val waiting = CopyOnWriteArrayList<String>()
    private val asked = CopyOnWriteArrayList<JsonObject>()

    /** The computer accepts a new agent and then cannot start it. */
    @Volatile private var startFails = false
    @Volatile private var couldNotStart: String? = null
    private val prefs = "needs-you-" + UUID.randomUUID()
    private val look = if (InstrumentationRegistry.getArguments().getString("look") == "dark") Appearance.Dark else Appearance.Light

    /** With `-e permission ask`, after `adb shell pm revoke`: Android puts its own question. */
    private val asksAndroid = InstrumentationRegistry.getArguments().getString("permission") == "ask"
    private lateinit var context: Context
    private lateinit var storage: Storage
    private lateinit var store: RemoteStore
    private lateinit var notifier: PhoneNotifier

    private fun agent(id: String, needs: Boolean) = """{"id":"$id","title":"Shop $id","project":"shop","helper":"Claude","state":"${if (needs) "needs_you" else "working"}","label":"${if (needs) "Needs you" else "Working"}","since_ms":1,"doing":"Working on it","asks":[${if (needs) """{"kind":"step","call":"c-$id","summary":"Edit $id.md"}""" else ""}]}"""
    private fun notice(id: String) = """{"key":"agent:$id","kind":"agent","priority":"high","title":"Shop $id needs your OK","body":"Edit $id.md","at_ms":$toldAt,"read":false,"count":1,"action":{"label":"Open","detail":{"type":"open_agent","session_id":"$id"}}}"""

    /** When the computer told of those that wait. The same session's next question comes later, under the same key. */
    @Volatile private var toldAt = 5
    private var readyHelpers = """[{"id":null,"name":"Sovra"}]"""
    private val desktop = FakeDesktop().apply {
        paired = true
        element("w", "Workspace", "Group")
        onRead = { query ->
            when (query["kind"]?.jsonPrimitive?.content) {
                // Enough others that the one that waits is not simply the only card.
                "agents" -> json("""{"agents":[${(waiting.map { agent(it, true) } + List(6) { agent("busy$it", false) }).joinToString(",")}],"total":${waiting.size + 6},"needs_you":${waiting.size},"working":6,"projects":[{"folder":"/home/me/code","name":"code","busy":false}],"helpers":$readyHelpers,"loading":false}""")
                "notifications" -> json("""{"notifications":[${(waiting.map { notice(it) } + listOfNotNull(couldNotStart)).joinToString(",")}],"unread":${waiting.size},"total":${waiting.size},"update":null}""")
                "folders" -> if (query["path"]?.jsonPrimitive?.content == "/home/me/shop") json("""{"path":"/home/me/shop","name":"shop","parent":"/home/me","repository":true,"folders":[],"more":false,"places":[{"path":"/home/me","name":"Home"}]}""")
                else json("""{"path":"/home/me","name":"me","parent":"/home","repository":false,"folders":[{"path":"/home/me/shop","name":"shop","repository":true}],"more":false,"places":[{"path":"/home/me","name":"Home"}]}""")
                else -> null
            }
        }
        onAgent = { request ->
            asked += request
            if (request["act"]!!.jsonPrimitive.content == "answer") waiting.remove(request["agent"]!!.jsonPrimitive.content)
            if (request["act"]!!.jsonPrimitive.content == "start" && startFails) {
                couldNotStart = """{"key":"agent-start","kind":"agent","priority":"high","title":"${request["text"]!!.jsonPrimitive.content} couldn’t start","body":"This folder has nothing saved to copy yet.","at_ms":9,"read":false,"count":1,"action":null}"""
            }
            null
        }
    }

    @Before
    fun setUp() {
        if (!asksAndroid) InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(compose.activity.packageName, "android.permission.POST_NOTIFICATIONS")
        context = object : ContextWrapper(compose.activity) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(prefs, mode)
        }
        storage = Storage(context)
        assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Studio", 1)))
    }

    @After
    fun tearDown() {
        if (!::store.isInitialized) return
        compose.runOnUiThread { compose.activity.setContent {}; store.stopLive(); notifier.clear() }
        context.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().clear().commit()
    }

    /** The app as it opens, with what it remembers from before. */
    private fun open(tab: Tab = Tab.Chats) {
        compose.runOnUiThread { compose.activity.setContent {} }
        compose.waitForIdle() // the screen that was open is gone before the next one starts
        notifier = PhoneNotifier(context, storage)
        store = runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() } }
        store.agents.onInbox = notifier::sync
        compose.runOnUiThread {
            compose.activity.setContent { SovraTheme(look) { RemoteScreen(store, onSettings = {}, onUnpaired = {}, startTab = tab, notifier = notifier) } }
        }
        compose.waitUntil(15_000) { store.agents.state.value.inbox != null }
        compose.waitForIdle()
    }

    /** With `-e gallery true`, keep a picture for review. */
    private fun picture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("gallery") != "true") return
        compose.waitForIdle()
        Thread.sleep(500) // until the last frame is on the screen
        val out = File(compose.activity.getExternalFilesDir(null), "gallery").apply { mkdirs() }
        val image = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        File(out, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    /** Notifications, Sessions and the rest that is not about a page: one tap on the bird, and one on the row. */
    private fun behindTheBird(place: String) {
        compose.onNodeWithContentDescription("Opens notifications, sessions and settings", substring = true).performClick()
        appears(place)
        compose.onNodeWithText(place).performClick()
        // The sheet has slid away again.
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Add a computer").fetchSemanticsNodes().isEmpty() }
    }
    private fun appears(text: String) = compose.waitUntil(15_000) { shown(text) }

    /** The real Chat page, with setup and its progress supplied only by the test computer. */
    @Test
    fun setupInSkillHelpPreservesTheEmptyDraftUntilTyping() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("connector-mcp") == "true")
        val folder = File(context.filesDir, "history-mcp").apply { mkdirs() }
        val started = AtomicBoolean()
        val finished = AtomicBoolean()
        val calls = CopyOnWriteArrayList<String>()
        fun connector(phase: String) = """{
            "id":"chrome","skill":"browse-the-web","title":"Chrome helper","phase":"$phase",
            "can_install_in_chat":true,"action_label":"Install Chrome helper","percent":55
        }"""
        desktop.element("composer", "Message Sovra", "MultilineTextInput", 600.0)
        val fallback = desktop.onRead
        desktop.onRead = { query ->
            when (val kind = query["kind"]?.jsonPrimitive?.content) {
                "skills" -> json("""{"skills":[{
                    "name":"browse-the-web","title":"Browse the web","description":"Read a website.",
                    "argument_hint":"<question>","placeholder":"Find the opening hours",
                    "highlights":["Check a public page"],"connector":${connector("not_connected")}
                }]}""")
                "connector_status", "install_connector" -> {
                    calls += checkNotNull(kind)
                    if (kind == "install_connector") started.set(true)
                    val phase = when {
                        finished.get() -> "connected"
                        started.get() -> "installing"
                        else -> "not_connected"
                    }
                    json("""{"connector":${connector(phase)}}""")
                }
                else -> fallback?.invoke(query)
            }
        }
        open(Tab.Chat)
        try {
            compose.waitUntil(15_000) { store.state.value.skills != null }
            File(folder, "ready").writeText("")
            compose.waitUntil(90_000) { File(folder, "progress-seen").exists() }
            assertTrue(started.get())
            finished.set(true)
            compose.waitUntil(90_000) { File(folder, "finished").exists() }
            compose.onNodeWithContentDescription("Message to Sovra").assertTextEquals("Check the cafe")
            compose.onNodeWithText("Find the opening hours").assertDoesNotExist()
            assertEquals(1, calls.count { it == "install_connector" })
            assertTrue(desktop.delivered.isEmpty())
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun groupsHelpAndAnExampleLeaveTheComputerUntouchedUntilSend() {
        desktop.element("composer", "Message Sovra", "MultilineTextInput", 600.0)
        desktop.records = mapOf(
            "skills" to json("""{"skills":[{"name":"groups","title":"Groups","description":"Share with your family","argument_hint":"","desktop_action":true,"help":"Share notes, invite someone or ask your group.","examples":["/groups","/groups invite","/groups ask","/disabled-action"]}]}"""),
            "groups" to json("""{"summary":"Your Sovra groups: Family"}"""),
        )
        open(Tab.Chat)
        compose.waitUntil(15_000) { store.state.value.skills != null }
        assertFalse("data:groups" in desktop.requests)
        val field = compose.onNodeWithContentDescription("Message to Sovra")
        val mcp = InstrumentationRegistry.getArguments().getString("mcpGroups") == "true"
        if (!mcp) {
            field.performTextInput("groujp")
            field.performImeAction()
        }
        compose.waitUntil(60_000) { shown("Your Sovra groups: Family") }
        compose.onNodeWithText("Ask the group").assertExists()
        compose.onNodeWithText("/disabled-action").assertDoesNotExist()
        compose.onNodeWithContentDescription("Send").assertIsNotEnabled()
        if (!mcp) compose.onNodeWithText("Invite someone").performScrollTo().performClick()
        compose.waitUntil(60_000) { shown("invite") }
        field.assertTextEquals("invite")
        assertTrue(desktop.delivered.isEmpty())
        compose.onNodeWithContentDescription("Send").performClick()
        compose.waitUntil(15_000) { desktop.delivered.any { it.action == "send_chat" } }
        assertEquals(listOf("/groups invite"), desktop.delivered.mapNotNull { it.text })
    }

    @Test
    fun openingAHelpDestinationCannotSendTheAttachedDraft() {
        desktop.chatSession = "draft"
        desktop.element("composer", "Message Sovra", "MultilineTextInput", 600.0)
        val remove = desktop.element("remove", "Remove file", "Button", 500.0)
        desktop.replace(remove, remove.copy(composerAction = "remove"))
        desktop.records = mapOf(
            "skills" to json("""{"skills":[{"name":"groups","title":"Groups","description":"Share with your family","argument_hint":"","desktop_action":true}]}"""),
        )
        open(Tab.Chat)
        compose.waitUntil(15_000) { store.state.value.skills != null }
        val field = compose.onNodeWithContentDescription("Message to Sovra")
        if (InstrumentationRegistry.getArguments().getString("attachments-mcp") == "true") {
            val folder = File(context.filesDir, "history-mcp").apply { mkdirs() }
            try {
                File(folder, "ready").writeText("")
                compose.waitUntil(60_000) { File(folder, "finished").exists() }
            } finally {
                folder.deleteRecursively()
            }
        } else {
            field.performTextInput("/groups")
            field.performImeAction()
        }
        appears("Open Groups")
        compose.onNodeWithText("Open Groups").assertIsNotEnabled()
        compose.onNodeWithText("Send or remove the attached files before opening a page.").assertExists()
        assertTrue(desktop.delivered.isEmpty())
    }

    @Test
    fun closingOrTypingAfterDiscoveryNeverAddsACommandToTheNextMessage() {
        desktop.element("composer", "Message Sovra", "MultilineTextInput", 600.0)
        desktop.records = mapOf(
            "skills" to json("""{"skills":[{"name":"install-plugin","title":"Install a plugin","description":"Add a plugin","argument_hint":"","desktop_action":true,"help":"Read before installing","examples":["/install-plugin"]}]}"""),
        )
        open(Tab.Chat)
        compose.waitUntil(15_000) { store.state.value.skills != null }
        val field = compose.onNodeWithContentDescription("Message to Sovra")
        val send = compose.onNodeWithContentDescription("Send")
        for (query in listOf("install-plugin", "/help install-plugin")) {
            field.performTextInput(query)
            field.assertTextEquals(query)
            field.performImeAction()
            compose.onNodeWithText("Read before installing").assertExists()
            send.assertIsNotEnabled()
            if (query == "install-plugin") {
                compose.onNodeWithContentDescription("Close skill help").performClick()
                send.assertIsNotEnabled()
            }
        }
        field.performTextInput("What day is it?")
        field.assertTextEquals("What day is it?")
        send.performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(15_000) { desktop.delivered.any { it.action == "send_chat" } }
        assertEquals(listOf("What day is it?"), desktop.delivered.mapNotNull { it.text })
    }

    @Test
    fun oneLandsOnItsStepAndGoesOnceAnswered() {
        waiting += "a"
        open()
        appears("Shop a needs your OK")
        picture("needs-one")
        compose.onNodeWithText("Open").performClick()
        appears("Allow")
        picture("needs-step")
        compose.onNodeWithText("Edit a.md").assertIsDisplayed()
        compose.onNodeWithText("Allow").assertIsDisplayed()
        compose.onNodeWithText("Don’t allow").assertIsDisplayed()
        compose.onNodeWithText("Allow").performClick()
        compose.waitUntil(15_000) { asked.isNotEmpty() && !shown("Allow") }
        assertEquals("c-a", asked.single()["call"]!!.jsonPrimitive.content)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        assertFalse(shown("Shop a needs your OK"))
    }

    /** What waits comes before any hint, and Later puts it off for this chat only. */
    @Test
    fun theEmptyChatSaysWhatWaitsFirst() {
        waiting += "a"
        desktop.chatSession = "new"
        desktop.element("composer", "Message Sovra", "MultilineTextInput", 600.0)
        open(Tab.Chat)
        appears("Shop a needs your OK to go on.")
        assertFalse(shown("Something else"))
        compose.onNodeWithText("Later").performClick()
        appears("Something else")
        assertFalse(shown("Shop a needs your OK to go on."))
        assertTrue(desktop.delivered.isEmpty() && asked.isEmpty())
    }

    /** Settings are another screen: this one is gone meanwhile. */
    @Test
    fun laterIsStillPutOffOnTheWayBackFromSettingsButNotForTheNextQuestion() {
        waiting += "a"
        desktop.chatSession = "new"
        desktop.element("composer", "Message Sovra", "MultilineTextInput", 600.0)
        open(Tab.Chat)
        appears("Shop a needs your OK to go on.")
        compose.onNodeWithText("Later").performClick()
        appears("Something else")
        compose.runOnUiThread { compose.activity.setContent { SovraTheme(look) { SettingsScreen(store, storage, onDone = {}, onForgotten = {}, onTour = {}, notifier = notifier) } } }
        compose.waitUntil(15_000) { !shown("Something else") }
        compose.runOnUiThread { compose.activity.setContent { SovraTheme(look) { RemoteScreen(store, onSettings = {}, onUnpaired = {}, startTab = Tab.Chat, notifier = notifier) } } }
        appears("Something else")
        assertFalse(shown("Shop a needs your OK to go on."))
        toldAt = 6
        appears("Shop a needs your OK to go on.")
        assertTrue(desktop.delivered.isEmpty() && asked.isEmpty())
    }

    /** Chat has room for a few words about it only. All of them, and the way to it, are one tap away. */
    @Test
    fun behindTheBirdInChatIsAllOfWhatWaits() {
        waiting += "a"
        desktop.chatSession = "new"
        desktop.element("composer", "Message Sovra", "MultilineTextInput", 600.0)
        open(Tab.Chat)
        appears("Shop a needs your OK to go on.")
        assertFalse(shown("Edit a.md"))
        compose.onNodeWithContentDescription("1 needs you", substring = true).performClick()
        appears("Edit a.md")
        compose.onNodeWithText("Shop a needs your OK").assertIsDisplayed()
        compose.onNodeWithText("Open").performClick()
        appears("Allow")
        assertTrue(desktop.delivered.isEmpty() && asked.isEmpty())
    }

    @Test
    fun severalAreCountedAndLeadToTheList() {
        waiting += listOf("a", "b", "c")
        open(Tab.Skills)
        appears("3 things need you")
        picture("needs-several")
        compose.onNodeWithText("Open").performClick()
        appears("Needs you · 3")
    }

    @Test
    fun nothingWaitingShowsNothing() {
        open()
        assertFalse(shown("Open"))
    }

    @Test
    fun whatWasPutAsideStaysAsideAfterOpeningAgain() {
        waiting += "a"
        open()
        appears("Shop a needs your OK")
        compose.onNodeWithContentDescription("Hide this").performClick()
        compose.waitUntil(15_000) { !shown("Shop a needs your OK") }
        compose.runOnUiThread { store.stopLive() }
        open()
        assertFalse(shown("Shop a needs your OK"))
        compose.runOnUiThread { store.stopLive() }
        waiting += "b"
        open()
        appears("Shop b needs your OK")
    }

    @Test
    fun onePermissionGivenEarlierDoesNotTurnTheSwitchOn() {
        open()
        assertFalse(store.state.value.preferences.keepConnected)
        compose.runOnUiThread {
            compose.activity.setContent { SovraTheme(look) { SettingsScreen(store, storage, onDone = {}, onForgotten = {}, onTour = {}, notifier = notifier) } }
        }
        appears("Now only while Sovra is open.")
        val switch = compose.onNodeWithContentDescription("Notifications")
        switch.performScrollTo().assertIsOff()
        switch.performClick()
        appears("On, also when Sovra is closed.")
        picture("switch-on")
        switch.assertIsOn()
        assertTrue(storage.loadPreferences().keepConnected)
        switch.performClick()
        appears("Now only while Sovra is open.")
        assertFalse(storage.loadPreferences().keepConnected)
    }

    @Test
    fun oneButtonAsksAndroidAndKeepsThePhoneConnected() {
        assumeTrue(asksAndroid)
        waiting += "a"
        open()
        // What needs the person shows without any permission.
        appears("Shop a needs your OK")
        behindTheBird("Notifications")
        appears("Turn on notifications")
        picture("offer")
        assertFalse(store.state.value.preferences.keepConnected)
        compose.onNodeWithText("Turn on notifications").performClick()
        val android = InstrumentationRegistry.getInstrumentation().uiAutomation
        val until = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < until) {
            val yes = android.rootInActiveWindow?.findAccessibilityNodeInfosByViewId("com.android.permissioncontroller:id/permission_allow_button")?.firstOrNull()
            if (yes != null && yes.performAction(AccessibilityNodeInfo.ACTION_CLICK)) break
            Thread.sleep(200)
        }
        compose.waitUntil(15_000) { notifier.allowed && store.state.value.preferences.keepConnected }
        compose.waitUntil(15_000) { !shown("Turn on notifications") }
    }

    @Test
    fun startsAnAgentWithAntigravityById() {
        readyHelpers = """[{"id":null,"name":"Sovra"},{"id":"antigravity","name":"Antigravity"}]"""
        open()
        behindTheBird("Sessions")
        appears("New session")
        compose.onNodeWithText("New session").performClick()
        compose.onNodeWithContentDescription("What should the helper do?").performTextInput("Add a search box")
        compose.onNodeWithText("Antigravity").performScrollTo().performClick()
        compose.onNodeWithText("Antigravity").assertIsSelected()
        compose.onNodeWithText("Start").performScrollTo().performClick()
        compose.waitUntil(15_000) { asked.isNotEmpty() }
        assertEquals("""{"act":"start","project":"/home/me/code","text":"Add a search box","helper":"antigravity","own_copy":false}""", asked.single().toString())
    }

    /** On a phone More is in the sheet with everything in the project; in a wide window it is in the switcher. */
    private fun openCodeMore() {
        val everything = compose.onAllNodesWithContentDescription("Everything in this project")
        val more = SemanticsMatcher("opens More") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open More" }
        if (everything.fetchSemanticsNodes().isNotEmpty()) {
            everything.onFirst().performClick()
            compose.waitUntil(15_000) { compose.onAllNodes(more).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(more).performScrollTo()
        }
        compose.onNode(more).assertIsDisplayed().performClick()
    }

    @Test
    fun choosesAntigravityInCodeWithoutTyping() {
        readyHelpers = """[{"id":null,"name":"Sovra"},{"id":"antigravity","name":"Antigravity"}]"""
        desktop.show(CodeFixtures.observed(CodeFixtures.MORE))
        val picker = desktop.elements.single { it.label == "Who does the coding: Sovra" }
        desktop.codeSession = "garden"
        val expected = json("""{"act":"set_helper","agent":"garden","helper":"antigravity"}""")
        desktop.onAgent = { request ->
            asked += request
            if (request == expected) {
                desktop.replace(picker, picker.copy(label = "Who does the coding: Antigravity"))
                desktop.revision += 1
                null
            } else "Unexpected request"
        }
        open(Tab.Code)
        if (InstrumentationRegistry.getArguments().getString("helper-mcp") == "true") {
            val folder = File(context.filesDir, "history-mcp")
            folder.mkdirs()
            File(folder, "ready").writeText("")
            compose.waitUntil(120_000) { File(folder, "finished").exists() }
        } else {
            openCodeMore()
            appears("Who does the coding")
            compose.onNodeWithText("Who does the coding").performClick()
            appears("Antigravity")
            assertTrue(desktop.delivered.isEmpty())
            compose.onNodeWithText("Antigravity").performScrollTo().performClick()
        }
        compose.waitUntil(15_000) { shown("Antigravity") && !shown("Sovra") }
        assertEquals(listOf(expected), asked.toList())
        assertTrue(desktop.delivered.isEmpty())
    }

    @Test
    fun codeMoreShowsTheWorkingFolder() {
        desktop.show(CodeFixtures.observed(CodeFixtures.MORE))
        open(Tab.Code)
        if (InstrumentationRegistry.getArguments().getString("location-mcp") == "true") {
            val folder = File(context.filesDir, "history-mcp")
            folder.mkdirs()
            File(folder, "ready").writeText("")
            compose.waitUntil(120_000) { File(folder, "finished").exists() }
        } else {
            openCodeMore()
        }
        appears("Project folder\n/Users/sam/Projects/garden-site")
        compose.onNodeWithText("How it works").assertIsDisplayed()
        assertTrue(desktop.delivered.isEmpty())
    }

    @Test
    fun reviewingChoicesSendsNoApproval() {
        val clicks = CopyOnWriteArrayList<String>()
        fun show(name: String) {
            desktop.show(CodeFixtures.observed(name))
        }
        show(CodeFixtures.APPROVAL)
        desktop.onDeliver = { input ->
            val label = desktop.elements.firstOrNull { it.target == input.target }?.label
            if (input.action == "click" && label != null) {
                clicks += label
                when (label) {
                    "More choices" -> show(CodeFixtures.APPROVAL_MORE)
                    "Fewer choices" -> show(CodeFixtures.APPROVAL)
                    "Decline" -> show(CodeFixtures.DONE)
                }
            }
        }
        open(Tab.Code)
        appears("More choices")
        assertFalse(shown("Always allow"))
        val mcp = InstrumentationRegistry.getArguments().getString("approval-mcp") == "true"
        val folder = File(context.filesDir, "history-mcp")
        if (mcp) {
            folder.mkdirs()
            File(folder, "ready").writeText("")
            compose.waitUntil(120_000) { File(folder, "finished").exists() }
        } else {
            // Actions stay pinned unless the full set needs to scroll.
            fun choice(label: String) = compose.onNodeWithText(label).apply {
                if (!isDisplayed()) performScrollTo()
                assertIsDisplayed()
            }
            choice("More choices").performClick()
            appears("Always allow")
            choice("Allow all edits")
            choice("Fewer choices").performClick()
            appears("More choices")
            choice("Don’t allow").performClick()
        }
        compose.waitUntil(15_000) { !shown("More choices") && !shown("Fewer choices") }
        assertEquals(listOf("More choices", "Fewer choices", "Decline"), clicks.toList())
    }

    /** A computer whose list names no project of its own, so the folders of its board are the choice. */
    @Test
    fun codeShowsTheAgentsOfTheChosenFolder() {
        val rail = CodeFixtures.observed(CodeFixtures.PROJECTS)
        desktop.show(rail.copy(elements = rail.elements.filterNot { it.label.orEmpty().startsWith("Show project ") || it.label == "Project garden-site, showing" }))
        open(Tab.Code)
        appears("Choose one of your projects")
        compose.onNodeWithText("Choose one of your projects").performScrollTo().performClick()
        appears("code")
        compose.onNodeWithText("code").performClick()
        appears("No sessions here yet")
        assertTrue(asked.isEmpty())
        assertTrue(desktop.delivered.isEmpty())
        assertEquals("/home/me/code", store.agents.drafts.value.project)
    }

    /** A computer that names its projects: they are the choice, and a tap opens that one there. */
    @Test
    fun codeOpensTheChosenProjectOfTheComputer() {
        val rail = CodeFixtures.observed(CodeFixtures.PROJECTS)
        desktop.show(rail)
        open(Tab.Code)
        appears("Choose one of your projects")
        compose.onNodeWithText("Choose one of your projects").performScrollTo().performClick()
        appears("recipe-box")
        compose.onNodeWithText("garden-site").assertExists()
        compose.onNodeWithText("code").assertDoesNotExist()
        val button = rail.elements.single { it.label == "Show project old-blog" }
        // As on a current computer: the sessions of the project show, and the old one is still called the open one.
        desktop.onDeliver = { input -> if (input.target == button.target) desktop.show(codePage(allSessions)) }
        desktop.codeSession = "garden"
        compose.onNodeWithText("old-blog").performClick()
        appears("Your computer is showing your sessions.")
        compose.waitForIdle()
        assertEquals(listOf(button.target), desktop.delivered.map { it.target })
        assertTrue("The session that was open is of another project", asked.isEmpty())
    }

    /** The phone knows this one, so its sessions open here and the computer's window is left alone. */
    @Test
    fun codeOpensTheSessionsOfAProjectThatItKnows() {
        desktop.show(codePage(*inSession, el("list", "Projects", "List", 256.0, 90.0, 250.0, 700.0), el("code", "Show project code, 1 needs you, 3 saved", "Button", 260.0, 200.0, 220.0, 40.0)))
        desktop.codeSession = "garden"
        open(Tab.Code)
        compose.waitUntil(15_000) { shown("Hello from the garden") }
        compose.onNodeWithContentDescription("Choose another project", substring = true).performClick()
        appears("Needs you")
        compose.onNodeWithText("3 saved").assertExists()
        compose.onNodeWithText("code").performClick()
        appears("No sessions here yet")
        assertEquals("/home/me/code", store.agents.drafts.value.project)
        assertTrue(asked.isEmpty())
        assertTrue(desktop.delivered.isEmpty())
    }

    /** Review changes covers the conversation there, so it is closed for whatever comes next. */
    @Test
    fun codeClosesTheReviewThatItLeavesForAnotherPart() {
        desktop.show(codePage(*inSession))
        desktop.codeSession = "garden"
        desktop.onDeliver = { input ->
            when (input.target) {
                "review" -> desktop.show(codePage(*inSession, el("panel", REVIEW_CHANGES, "Group", 800.0, 90.0, 480.0, 700.0), el("shut", REVIEW_CLOSE, "Button", 1240.0, 94.0, 30.0, 30.0)))
                "shut" -> desktop.show(codePage(*inSession))
                "files" -> desktop.show(codePage(*inSession, el("tree", "Files", "Group", 900.0, 90.0, 380.0, 700.0), el("app", "Open app.js", "Button", 910.0, 160.0, 200.0, 30.0)))
            }
        }
        open(Tab.Code)
        compose.waitUntil(15_000) { shown("Hello from the garden") }

        fun part(name: String) {
            val opens = SemanticsMatcher("opens $name") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open $name" }
            // On a phone the parts are behind the button on top, and in a wide window they stand there.
            if (compose.onAllNodes(opens).fetchSemanticsNodes().isEmpty()) compose.onNodeWithContentDescription("Everything in this project").performClick()
            compose.waitUntil(15_000) { compose.onAllNodes(opens).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodes(opens).onFirst().performClick()
        }
        part("Review changes")
        appears("No changed files to review.")
        part("Files")
        appears("app.js")
        assertEquals(listOf("review", "shut", "files"), desktop.delivered.map { it.target })
        assertTrue(asked.isEmpty())
    }

    private fun el(target: String, label: String, role: String, x: Double, y: Double, width: Double, height: Double) =
        UiElement(target, label, role, true, null, null, null, null, Bounds(x, y, width, height))
    private val allSessions = el("all", "All sessions", "Group", 256.0, 90.0, 1024.0, 700.0)
    private val inSession = arrayOf(
        el("name", "Project garden-site. Copy its folder path", "Button", 420.0, 42.0, 120.0, 36.0),
        el("files", "Files", "Button", 700.0, 42.0, 60.0, 36.0),
        el("review", REVIEW_BAR_LABEL, "Button", 770.0, 42.0, 120.0, 36.0),
        el("log", CODE_CONVERSATION, "Log", 512.0, 90.0, 768.0, 560.0),
        el("words", "Hello from the garden", "Article", 530.0, 120.0, 500.0, 30.0),
    )
    private fun codePage(vararg elements: UiElement) = InspectResult(
        listOf(el("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0), el("agents", "Sessions", "Button", 300.0, 42.0, 80.0, 36.0)) + elements,
        elements.size + 2, false, "dark", 100, "r1",
    )

    @Test
    fun codeStagesTheBrowsedPathBeforeStarting() {
        desktop.show(CodeFixtures.observed(CodeFixtures.START_REQUEST))
        open(Tab.Code)
        appears("Choose another folder…")
        compose.onNodeWithText("Choose another folder…").performScrollTo().performClick()
        appears("shop")
        compose.onNodeWithText("shop").performClick()
        appears("There are no folders in here.")
        compose.onNodeWithText("Open this folder").performClick()
        appears("It will be saved in /home/me/shop")
        assertTrue(asked.isEmpty())
        assertTrue(desktop.delivered.isEmpty())
    }

    @Test
    fun choosingAFolderKeepsWhatWasWritten() {
        waiting += "a"
        open()
        appears("Open")
        compose.onNodeWithText("Open").performClick()
        appears("New session")
        compose.onNodeWithText("New session").performClick()
        compose.onNodeWithContentDescription("What should the helper do?").performTextInput("Add a search box")
        compose.onNodeWithText("Choose a folder…").performScrollTo().performClick()
        appears("shop")
        compose.onNodeWithText("Project").assertIsDisplayed()
        picture("folders")
        compose.onNodeWithText("shop").performClick()
        appears("There are no folders in here.")
        compose.onNodeWithText("Open this folder").performClick()
        appears("Add a search box")
        compose.onNodeWithContentDescription("Give it its own copy of the project").performScrollTo().assertIsOff()
        // A new project has nothing to copy yet.
        compose.onNodeWithText("Choose a folder…").performScrollTo().performClick()
        appears("New project here")
        compose.onNodeWithText("New project here").performClick()
        compose.onNodeWithContentDescription("Name of the new project").performTextInput("a/b")
        compose.waitForIdle()
        assertTrue(shown("A name can’t contain / \\ : * ? \" < > or |"))
        picture("folder-name")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Open this folder").performClick()
        appears("Add a search box")
        compose.waitForIdle()
        assertFalse(shown("Give it its own copy of the project"))
        compose.onNodeWithText("Start").performScrollTo().performClick()
        compose.waitUntil(15_000) { asked.isNotEmpty() }
        assertEquals("""{"act":"start","project":"/home/me","text":"Add a search box","own_copy":false}""", asked.single().toString())
    }

    @Test
    fun buttonsSayWhichAgentTheyActOn() {
        waiting += "a"
        open()
        appears("Shop a needs your OK")
        compose.onNodeWithText("Open").performClick()
        appears("Allow")
        compose.onNodeWithContentDescription("Allow, Shop a").assertIsDisplayed()
        compose.onNodeWithContentDescription("Don’t allow, Shop a").assertIsDisplayed()
        compose.onNodeWithContentDescription("Stop Shop a").assertIsDisplayed()
    }

    @Test
    fun aSentMessageKeepsItsLineAfterLeavingThePage() {
        open()
        behindTheBird("Sessions")
        appears("Working · 6")
        compose.onAllNodesWithText("Message")[0].performClick()
        compose.onNodeWithContentDescription("Message to Shop busy0").performTextInput("also add tests")
        compose.onNodeWithContentDescription("Send to Shop busy0").performClick()
        val line = "Sent: “also add tests”. It reads this when its current step ends."
        appears(line)
        assertEquals("""{"act":"send","agent":"busy0","text":"also add tests"}""", asked.single().toString())
        // Half a message to another agent, then away and back: both are still there.
        compose.onAllNodesWithText("Message")[1].performClick()
        compose.onNodeWithContentDescription("Message to Shop busy1").performTextInput("and the")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        assertFalse(shown(line))
        behindTheBird("Sessions")
        appears(line)
        assertTrue(shown("and the"))
    }

    @Test
    fun aStartThatFailsLaterBringsEverythingBack() {
        startFails = true
        open()
        behindTheBird("Sessions")
        appears("Working · 6")
        appears("New session")
        compose.onNodeWithText("New session").performClick()
        compose.onNodeWithContentDescription("What should the helper do?").performTextInput("Add a search box")
        // Not the first project, and not the switch as it stands by itself.
        compose.onNodeWithText("Choose a folder…").performScrollTo().performClick()
        appears("shop")
        compose.onNodeWithText("shop").performClick()
        appears("There are no folders in here.")
        compose.onNodeWithText("Open this folder").performClick()
        appears("Add a search box")
        compose.onNodeWithContentDescription("Give it its own copy of the project").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Give it its own copy of the project").assertIsOn()
        compose.onNodeWithText("Start").performScrollTo().performClick()
        compose.waitUntil(15_000) { asked.isNotEmpty() }
        val sent = """{"act":"start","project":"/home/me/shop","text":"Add a search box","own_copy":true}"""
        assertEquals(sent, asked.single().toString())
        // The new session opened its folder. The six running sessions belong elsewhere.
        appears("No sessions here yet")
        assertEquals("/home/me/shop", store.agents.drafts.value.project)
        assertFalse(shown("Working · 6"))
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitUntil(15_000) { store.agents.drafts.value.failed.isNotEmpty() }
        behindTheBird("Sessions")
        appears("Try again")
        picture("start-failed")
        assertTrue(shown("Add a search box couldn’t start"))
        compose.onNodeWithText("Try again").performClick()
        appears("The session did not start. This folder has nothing saved to copy yet.")
        assertTrue(shown("Add a search box"))
        compose.onNodeWithText("shop").performScrollTo().assertIsSelected()
        compose.onNodeWithContentDescription("Give it its own copy of the project").performScrollTo().assertIsOn()
        compose.onNodeWithText("Start").performScrollTo().performClick()
        compose.waitUntil(15_000) { asked.size == 2 }
        assertEquals(sent, asked[1].toString())
    }

    @Test
    fun whatIsWrittenForANewAgentIsKeptAfterLeavingThePage() {
        open()
        behindTheBird("Sessions")
        appears("New session")
        compose.onNodeWithText("New session").performClick()
        compose.onNodeWithContentDescription("What should the helper do?").performTextInput("Add a search box")
        compose.onNodeWithContentDescription("Back to sessions").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        behindTheBird("Sessions")
        appears("New session")
        compose.onNodeWithText("New session").performClick()
        appears("Add a search box")
    }

    @Test
    fun settingsSearchRevealsAdvancedMatchesWithoutChangingPreferences() {
        open()
        val original = storage.loadPreferences()
        compose.runOnUiThread {
            compose.activity.setContent {
                SovraTheme(look) { SettingsScreen(store, storage, onDone = {}, onForgotten = {}, onTour = {}) }
            }
        }
        val search = compose.onNodeWithContentDescription("Find a setting")
        search.performTextInput("wifi")
        compose.onNodeWithText("Same Wi-Fi only").performScrollTo().assertIsDisplayed()
        assertFalse(shown("Appearance"))
        assertFalse(shown("Developer mode"))
        assertFalse(shown("Encrypted relay only"))
        val clear = compose.onNodeWithContentDescription("Clear search")
        if (!clear.isDisplayed()) clear.performScrollTo()
        clear.performClick()
        assertFalse(shown("Same Wi-Fi only"))
        search.performTextInput("unfindable")
        compose.onNodeWithText("No settings found").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Show all settings").performScrollTo().performClick()
        compose.onNodeWithText("Advanced settings").performScrollTo().assertIsDisplayed()
        assertEquals(original, storage.loadPreferences())
        assertNotNull(storage.loadDesktop())
    }

    @Test
    fun disconnectAsksFirstAndCancelKeepsTheComputer() {
        open()
        compose.runOnUiThread {
            compose.activity.setContent { SovraTheme(look) { SettingsScreen(store, storage, onDone = {}, onForgotten = {}, onTour = {}, notifier = notifier) } }
        }
        appears("Disconnect")
        compose.onNodeWithText("Disconnect").performScrollTo().performClick()
        appears("Disconnect from Studio?")
        picture("disconnect-question")
        assertTrue(shown(disconnectWarning("Studio")))
        compose.onNodeWithContentDescription("Cancel, stay connected to Studio").performClick()
        compose.waitUntil(15_000) { !shown("Disconnect from Studio?") }
        assertNotNull(store.state.value.desktop)
        assertNotNull(storage.loadDesktop())
    }
}
