package ai.sovra.remote.ui

import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.data.WorkflowCenter
import ai.sovra.remote.protocol.Bounds
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.NavTabEntry
import ai.sovra.remote.protocol.WorkflowFixtures
import ai.sovra.remote.protocol.WorkflowsComputer
import ai.sovra.remote.protocol.desktopAddress
import ai.sovra.remote.protocol.textField
import ai.sovra.remote.notify.NoticeLink
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

/**
 * The app's real screen, paired with a test computer that holds the workflows of the desktop's
 * own fixtures. Only the computer is made up: what is typed and pressed goes through the store,
 * the client and the wire format as it does on a phone.
 *
 * @param nowMs moves the times in the fixtures to about now, for screens that people look at.
 */
internal class WorkflowsHost(private val activity: ComponentActivity, nowMs: Long? = null) {
    val desktop = FakeDesktop()
    val computer = WorkflowsComputer(desktop, nowMs)
    private val prefs = "workflows-" + UUID.randomUUID()
    private val context: Context = object : ContextWrapper(activity) {
        override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(prefs, mode)
    }
    private val notifications = WorkflowFixtures.answer("notifications-workflow-response")
    private var messages = JsonArray(emptyList())
    val store: RemoteStore

    init {
        desktop.apply {
            paired = true
            chatSession = CHAT
            navTabs = listOf(NavTabEntry("chat", "Chat", true), NavTabEntry("projects", "Projects"), NavTabEntry("workflows", "Workflows", badge = "1"), NavTabEntry("schedules", "Schedules"))
            onRead = { query -> computer.answer(query) ?: other(query) }
        }
        showChat()
        val storage = Storage(context)
        check(storage.saveDesktop(SavedDesktop(desktopAddress, "Studio", 1)))
        store = runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() } }
    }

    val workflows: WorkflowCenter get() = store.workflows

    private fun other(query: JsonObject): JsonObject? = when (query.textField("kind")) {
        "notifications" -> notifications
        "agents" -> json("""{"agents":[],"total":0,"needs_you":0,"working":0,"projects":[],"helpers":[],"loading":false}""")
        "chats" -> json("""{"chats":[{"id":"$CHAT","title":"File my invoices","kind":"chat","pinned":false,"updated_at_ms":1,"preview":"","messages":2}],"total":1,"open":"$CHAT"}""")
        "skills" -> json("""{"skills":[{"name":"workflows","title":"Automate a task","description":"Turn a task you repeat into steps Sovra can do.","argument_hint":"<task>","placeholder":"File each invoice once it is paid","highlights":["You see a plan first"]}]}""")
        "messages" -> JsonObject(mapOf("chat" to JsonPrimitive(CHAT), "messages" to messages, "approvals" to JsonArray(emptyList())))
        else -> null
    }

    /** The conversation on the computer, with the fixture's messages whose plans have these names. */
    fun showChat(vararg plans: String) = change {
        val file = WorkflowFixtures.answer("messages-plan-response")["messages"] as JsonArray
        messages = JsonArray(file.map { it.jsonObject }.filter { row ->
            val on = ((row["workflow_plans"] as? JsonObject)?.get("plans") as? JsonArray).orEmpty().map { it.jsonObject.textField("plan") }
            plans.isNotEmpty() && (on.isEmpty() || on.any { it in plans })
        })
        desktop.elements.clear()
        val log = desktop.element("log", "Conversation", "Log", 80.0)
        desktop.replace(log, log.copy(bounds = Bounds(200.0, 80.0, 800.0, 560.0)))
        messages.forEachIndexed { at, row ->
            val said = desktop.element("said-$at", row.jsonObject.textField("text"), if (row.jsonObject.textField("from") == "you") "Comment" else "Article", 100.0 + at * 60)
            desktop.replace(said, said.copy(bounds = Bounds(250.0, 100.0 + at * 60, 600.0, 50.0), messageId = row.jsonObject.textField("id"), chatMessageIndex = at))
        }
        desktop.element("composer", "Message Sovra", "MultilineTextInput", 700.0)
        desktop.messageBox(holdsWords = false)
    }

    /** What is sent stands in the chat from then on, as when an AI is ready to answer there. */
    fun keepsWhatIsSent() {
        desktop.onSendChat = { request ->
            change { messages = JsonArray(messages + JsonObject(mapOf("id" to JsonPrimitive("sent-${messages.size}"), "from" to JsonPrimitive("you"), "text" to request["text"]!!))) }
            null
        }
    }

    /** The computer answers what is sent as this example does. What it did not carry out stays in its message box. */
    fun answersWhatIsSent(example: String) {
        val left = example == WorkflowFixtures.NOT_SENT
        desktop.onSendChat = {
            change {
                desktop.messageBox(holdsWords = left)
                // An answer began there a moment before, which this phone had not seen yet.
                if (example == WorkflowFixtures.WAITS_FOR_THE_REPLY) desktop.element("stop", "Stop generating", "Button", 700.0)
            }
            WorkflowFixtures.sent(example)
        }
    }

    /** As while Sovra's helper writes in the chat. */
    fun startsAnswering() = change { desktop.element("stop", "Stop generating", "Button", 700.0) }

    /** As when somebody presses **Stop** there: nothing that waited is sent any more. */
    fun stopsAnswering() = change { desktop.elements.removeAll { it.target == "stop" } }

    /** Something changed on the computer: its next view has another name. */
    fun change(what: () -> Unit) {
        what()
        desktop.revision += 1
    }

    /** The app looks at the computer so often, one look after the other. */
    fun looks(times: Int) = runBlocking(Dispatchers.Main) { repeat(times) { store.refresh() } }

    /** @param frame what the screen is put in, such as a narrower box or larger text. */
    fun show(look: Appearance = Appearance.Light, over: Over? = Over.Workflows, tab: Tab = if (over == Over.Workflows) Tab.More else Tab.Chat, notice: NoticeLink? = null, frame: @Composable (@Composable () -> Unit) -> Unit = { it() }) =
        activity.runOnUiThread {
            activity.setContent { frame { SovraTheme(look) { RemoteScreen(store, onSettings = {}, onUnpaired = {}, startTab = tab, notice = notice, startOver = over) } } }
        }

    fun close() {
        runBlocking(Dispatchers.Main) {
            activity.setContent {}
            store.stopLive()
        }
        context.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().clear().commit()
    }

    companion object {
        const val CHAT = "chat-1"
    }
}
