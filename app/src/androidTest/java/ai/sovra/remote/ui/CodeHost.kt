package ai.sovra.remote.ui

import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.CodeWindow
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.desktopAddress
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasContentDescriptionExactly
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTextExactly
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal val PHONE = DpSize(400.dp, 800.dp) to 1f

/** The smallest phone with the largest text that Code is made for. */
internal val SMALL = DpSize(320.dp, 568.dp) to 2f

/** Something that can be pressed, by what a screen reader says of it. */
internal fun button(says: String) = (hasContentDescriptionExactly(says) or hasTextExactly(says)) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)

/** Something that can be pressed, by what a screen reader says that a press does. */
internal fun does(what: String) = SemanticsMatcher("does: $what") { it.config.getOrNull(SemanticsActions.OnClick)?.label == what }

internal fun says(words: String) = hasContentDescriptionExactly(words)

internal fun isOpen(open: Boolean) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, if (open) "Open" else "Closed")

internal val cannotBePressed = SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled)

internal fun FakeDesktop.turnTo(page: InspectResult) {
    show(page)
    codeSession = page.codeSession
    revision += 1
}

/** Answers the phone when it asks for the sessions, and leaves every other question to the computer. */
private fun sessionsOf(query: JsonObject) = if (query["kind"]?.jsonPrimitive?.content != "agents") null else Json.parseToJsonElement(
    """{"agents":[{"id":"session-7","title":"Opening hours","project":"Shop","project_folder":"/shop","helper":"Claude","state":"quiet","label":"Quiet","since_ms":1,"doing":"","asks":[]}],
    "total":1,"needs_you":0,"working":0,"projects":[{"folder":"/shop","name":"Shop","busy":false}],"helpers":[],"loading":false,"git_available":true}""",
).jsonObject

/**
 * The page of Code, paired with a computer that shows one page of it. Only that computer is made up:
 * what is tapped and typed goes through the store, the client and the wire format as on a phone, and
 * the computer writes down what it was asked to press.
 */
internal class CodeHost(private val compose: ComposeContentTestRule, val desktop: FakeDesktop) {
    constructor(compose: ComposeContentTestRule, page: InspectResult) : this(
        compose,
        FakeDesktop().apply {
            // It knows the question and has nothing to say. A computer that cannot read it at all would not
            // count it either, and then refuse whatever the phone asks next.
            onRead = { null }
            turnTo(page)
        },
    )

    /** With a computer whose pages turn, and whose list of sessions has the open one. */
    constructor(compose: ComposeContentTestRule, window: CodeWindow) : this(compose, window.fake.apply { onRead = ::sessionsOf })

    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = "code-host-${UUID.randomUUID()}"
    var store by mutableStateOf(started())
        private set
    private var frame by mutableStateOf<Pair<DpSize, Float>?>(null)

    private fun started(): RemoteStore {
        desktop.paired = true
        val storage = Storage(object : ContextWrapper(base) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(prefs, mode)
        })
        check(storage.saveDesktop(SavedDesktop(desktopAddress, "Home desktop", 1)))
        return runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() }.also { it.startLive() } }
    }

    /** What Android saves of the page. Null while there is no page. */
    private var saved by mutableStateOf<SaveableStateRegistry?>(SaveableStateRegistry(null) { true })
    private var keyboard: SoftwareKeyboardController? = null

    /** The page as Android keeps it, which can only save what fits in a bundle. */
    @Composable
    private fun Kept(page: @Composable () -> Unit) {
        val android = LocalSaveableStateRegistry.current
        keyboard = LocalSoftwareKeyboardController.current
        saved?.let { registry ->
            val whole = remember(registry) { object : SaveableStateRegistry by registry { override fun canBeSaved(value: Any) = android?.canBeSaved(value) != false } }
            CompositionLocalProvider(LocalSaveableStateRegistry provides whole, content = page)
        }
    }

    /**
     * Android ended the app and starts it again: only what was saved is left. The page is gone before the new
     * app starts. Otherwise it would write its words into the new one, and nobody would see that they were lost.
     */
    fun startsAfresh() = isMadeAnew(ended = true)

    /**
     * Android took the page away and makes it again from what it saved.
     *
     * @param ended the whole app ended too. Otherwise it still ran and knows what happened [meanwhile].
     */
    fun isMadeAnew(ended: Boolean, meanwhile: () -> Unit = {}) {
        idle()
        var left: Map<String, List<Any?>> = emptyMap()
        compose.runOnUiThread {
            left = checkNotNull(saved).performSave()
            saved = null
        }
        compose.waitForIdle()
        compose.runOnUiThread {
            if (ended) {
                store.stopLive()
                store = started()
            }
            meanwhile()
            saved = SaveableStateRegistry(left) { true }
        }
        look()
    }

    /** What the computer was asked to press, by the names of its buttons. */
    val pressed get() = desktop.delivered.filter { it.action == "click" }.map { it.target?.replace(Regex("^(\\w+:)+"), "") }

    /** The computer shows another page from now on. The phone sees it with its next look. */
    fun turnsTo(page: InspectResult) = desktop.turnTo(page)

    /** The connection went, and the next look makes a new one. The computer calls every control by another name then. */
    fun connectsAnew() {
        desktop.closeConnections()
        desktop.elements.replaceAll { it.copy(target = "anew:${it.target}") }
        desktop.revision += 1
    }

    /**
     * The page of Code alone, without the tabs.
     *
     * @param look its size and how large the text is. Null for the whole window and the phone's own text.
     * @param round what the page gets from around it, such as another clipboard.
     */
    fun show(look: Pair<DpSize, Float>? = null, pane: CodePane = CodePane.Talk, agent: String? = null, round: @Composable (@Composable () -> Unit) -> Unit = { it() }) {
        frame = look
        compose.setContent { Kept {
            val (size, text) = frame ?: (null to LocalDensity.current.fontScale)
            // A page that is larger than this device is drawn smaller, so that all of it is there.
            val window = LocalWindowInfo.current.containerSize
            val density = LocalDensity.current.density
            val fits = if (size == null) density else minOf(density, window.width / size.width.value, window.height / size.height.value)
            CompositionLocalProvider(LocalDensity provides Density(fits, text)) {
                SovraTheme(Appearance.Light) {
                    val state by store.state.collectAsState()
                    round {
                        Box(if (size == null) Modifier.fillMaxSize() else Modifier.requiredSize(size)) {
                            state.snapshot?.let { CodePanel(store, it, live = true, onScroll = { _, _ -> }, startPane = pane, agent = agent) }
                        }
                    }
                }
            }
        } }
        look()
    }

    /** Another screen is in the place of the app's tabs, as Settings and adding a computer are. */
    var elsewhere by mutableStateOf(false)

    /** The whole app with the tab Code, or [tab]. */
    fun showApp(tab: Tab = Tab.Code) {
        compose.setContent { Kept { SovraTheme(Appearance.Light) {
            // As in MainActivity.
            KeepUnsentWords(store)
            if (!elsewhere) RemoteScreen(store, onSettings = { elsewhere = true }, onUnpaired = {}, startTab = tab)
        } } }
        look()
    }

    fun turnTo(look: Pair<DpSize, Float>) {
        compose.runOnUiThread { frame = look }
        compose.waitForIdle()
    }

    /** The next look at the computer, and what comes of it. */
    fun look() {
        idle()
        // Not blocking: what the page itself reads just now goes on only while the page does.
        val looked = AtomicBoolean()
        store.launch {
            store.refresh()
            looked.set(true)
        }
        compose.waitUntil("a look at the computer", 20_000) { looked.get() }
        idle()
    }

    /** What the phone was asked to do is done, or was refused. */
    fun idle() {
        compose.waitUntil("the phone to be done", 20_000) { !store.state.value.working }
        compose.waitForIdle()
    }

    /** @param inside also what is only a part of something that is read as one. */
    fun shows(matcher: SemanticsMatcher, inside: Boolean = false) = compose.onAllNodes(matcher, useUnmergedTree = inside).fetchSemanticsNodes().isNotEmpty()

    fun count(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().size

    fun wait(matcher: SemanticsMatcher) = try {
        compose.waitUntil(matcher.description, 20_000) { shows(matcher) }
    } catch (gone: Throwable) {
        throw AssertionError("Not on the page: ${matcher.description}. There is: ${everything()}. The app says: ${store.state.value.notice?.text}. Asked: ${desktop.delivered.map { it.target ?: it.key ?: it.action }}", gone)
    }

    /** All that is said and written on the page, for a test that fails. */
    private fun everything() = compose.onAllNodes(SemanticsMatcher("anything") { true }).fetchSemanticsNodes().mapNotNull { node ->
        val said = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            listOfNotNull(node.config.getOrNull(SemanticsProperties.EditableText)?.text?.let { "[$it]" })
        said.takeIf { it.isNotEmpty() }?.joinToString(" / ")
    }

    fun waitGone(matcher: SemanticsMatcher) = compose.waitUntil("no more: ${matcher.description}", 20_000) { !shows(matcher) }

    /** Scrolls to it as a person does, if that is needed, and it is to be seen there. */
    fun reach(matcher: SemanticsMatcher) {
        val lists = compose.onAllNodes(hasScrollToNodeAction())
        if (!shows(matcher)) if (lists.fetchSemanticsNodes().isEmpty()) wait(matcher) else lists.onFirst().run {
            // The conversation follows its end until a finger moves it.
            performTouchInput { swipe(Offset(centerX, height * 0.4f), Offset(centerX, height * 0.6f)) }
            performScrollToNode(matcher)
        }
        val node = compose.onAllNodes(matcher).onFirst()
        // What does not scroll has to be in sight as it is.
        runCatching { node.performScrollTo() }
        node.assertIsDisplayed()
    }

    /** @param waits first for what the phone still does. */
    fun tap(matcher: SemanticsMatcher, waits: Boolean = true) {
        if (waits) idle()
        val ready = matcher and SemanticsMatcher.keyNotDefined(SemanticsProperties.Disabled)
        wait(ready)
        compose.onAllNodes(ready).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    /**
     * What one tap on it had the computer press.
     *
     * @param waits a press is to come. Without it only what has come by the next look counts.
     * @param until the last one, where a tap leads to several.
     */
    fun pressedBy(matcher: SemanticsMatcher, waits: Boolean = true, until: String? = null): List<String?> {
        desktop.delivered.clear()
        tap(matcher)
        if (waits) compose.waitUntil("a press on the computer", 10_000) { pressed.isNotEmpty() && (until == null || pressed.last() == until) }
        look()
        return pressed
    }

    fun write(into: SemanticsMatcher, words: String) {
        wait(into and hasSetTextAction())
        compose.onNode(into and hasSetTextAction()).performTextReplacement(words)
        compose.waitForIdle()
    }

    /** The tabs give way to the keyboard, so that goes first. */
    fun tab(name: String, waits: Boolean = true) {
        compose.runOnUiThread { keyboard?.hide() }
        tap(SemanticsMatcher("the tab $name") {
            val said = it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text }
            it.config.getOrNull(SemanticsProperties.Role) == Role.Tab && said.any { words -> words.startsWith(name) }
        }, waits)
    }

    /** The Search key of the keyboard, which is there whatever the page says. */
    fun search(box: SemanticsMatcher) = compose.onNode(box).performImeAction()

    /** Opens a part of the project, from the sheet of a phone or from the row of parts. */
    fun part(title: String) {
        idle()
        if (shows(hasContentDescription("Everything in this project"))) tap(hasContentDescription("Everything in this project"))
        tap(does("Open $title"))
    }

    /** Back to the conversation from a part, on a phone or in a wide window. */
    fun leavePart() = tap(SemanticsMatcher("the way back") {
        val label = it.config.getOrNull(SemanticsActions.OnClick)?.label
        label == BACK_TO_TALK || CodePart.entries.any { part -> label == "Close ${part.title}" }
    })

    fun close() {
        compose.runOnUiThread { store.stopLive() }
        base.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().clear().commit()
    }
}
