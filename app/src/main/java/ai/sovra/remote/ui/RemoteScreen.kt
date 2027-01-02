/*
 * The remote screen: five tabs — Chat, Code, Chats, Skills and More — over Sovra on the paired
 * computer, as a bottom bar on phones and a side rail on tablets and in landscape. Every
 * tap becomes a real, revision-guarded action there.
 *
 * There is no bar across the top. What is about the computer and not about the page (how it is
 * connected, notifications, sessions, the AI model, other computers, Settings) is behind the
 * bird: over the conversation in Chat (`ChatTop.kt`), in the heading row of every other page
 * (`PageBird`), and at the top of the rail in a wide window.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.ConnectionAction
import ai.sovra.remote.data.ConnectionMood
import ai.sovra.remote.data.Notice
import ai.sovra.remote.data.Phase
import ai.sovra.remote.data.RemoteState
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.data.WINDOW_CLOSED
import ai.sovra.remote.data.WINDOW_CLOSED_HELP
import ai.sovra.remote.data.WorkflowCenter
import ai.sovra.remote.data.WorkflowPlace
import ai.sovra.remote.data.actionLabel
import ai.sovra.remote.data.agentsAwayNote
import ai.sovra.remote.data.birdSays
import ai.sovra.remote.data.connectionHasThePage
import ai.sovra.remote.data.connectionView
import ai.sovra.remote.data.developerLog
import ai.sovra.remote.data.forYou
import ai.sovra.remote.data.linkOf
import ai.sovra.remote.data.lostAloud
import ai.sovra.remote.data.offersAgents
import ai.sovra.remote.data.offersBell
import ai.sovra.remote.data.reachesAgents
import ai.sovra.remote.data.sessionsNote
import ai.sovra.remote.data.showConnectionCard
import ai.sovra.remote.data.thingsForYou
import ai.sovra.remote.data.thingsThatWait
import ai.sovra.remote.data.workflowsAwayNote
import ai.sovra.remote.notify.Alerts
import ai.sovra.remote.notify.KeepConnectedService
import ai.sovra.remote.notify.NoticeLink
import ai.sovra.remote.notify.PhoneNotifier
import ai.sovra.remote.notify.waitingForYou
import ai.sovra.remote.protocol.AgentBoard
import ai.sovra.remote.protocol.Intent
import ai.sovra.remote.protocol.LibraryProject
import ai.sovra.remote.protocol.Rows
import ai.sovra.remote.protocol.Skill
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.WORKFLOWS_SKILL
import ai.sovra.remote.protocol.chatModelChoices
import ai.sovra.remote.protocol.findComposer
import ai.sovra.remote.protocol.moreChats
import ai.sovra.remote.protocol.openChatPage
import ai.sovra.remote.protocol.openConversation
import ai.sovra.remote.protocol.openSidebarPage
import ai.sovra.remote.protocol.pressInCode
import ai.sovra.remote.protocol.ref
import ai.sovra.remote.protocol.searchChats
import ai.sovra.remote.protocol.showsCode
import ai.sovra.remote.protocol.startFreshChat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

enum class Tab(val label: String, val icon: ImageVector) {
    Chat("Chat", SovraIcons.Chat),
    Code("Code", SovraIcons.Code),
    Chats("Chats", SovraIcons.Chats),
    Skills("Skills", SovraIcons.Skills),
    More("More", SovraIcons.More),
}

/** A page that covers the tabs until Back: every agent, the computer's bell, workflows, native Groups, or native Connections. */
enum class Over { Agents, Bell, Workflows, Groups, Connections }

private const val QUIET_NOTICE_MS = 5000L

/** A window too low for the bird, New chat and five tabs one under the other. */
private val LOW_WINDOW = 480.dp

/** How far the person reads on before the buttons over the conversation go, and back before they return. */
private val READING_ON = 12.dp

/** What the agents page keeps of itself (New session open, a folder being chosen) while the connection page has taken its place. */
private const val AGENTS_PAGE = "agents"
private const val WORKFLOWS_PAGE = "workflows"
private const val SKILL_PAGE_GRACE_MS = 15_000L

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteScreen(
    store: RemoteStore,
    onSettings: () -> Unit,
    onUnpaired: () -> Unit,
    startTab: Tab = Tab.Chat,
    /** Shows the computer's notifications on this phone; tests and the gallery go without. */
    notifier: PhoneNotifier? = null,
    /** The notification that was just tapped. */
    notice: NoticeLink? = null,
    onNoticeUsed: () -> Unit = {},
    startOver: Over? = null,
    onAdd: () -> Unit = onUnpaired,
    onScanInvite: () -> Unit = {},
    pendingGroupInvite: String? = null,
    onGroupInviteUsed: () -> Unit = {},
) {
    val state by store.state.collectAsState()
    val agents by store.agents.state.collectAsState()
    var over by rememberSaveable { mutableStateOf(startOver) }
    // What a tapped notification was about, outlined in its list.
    var focus by rememberSaveable { mutableStateOf<String?>(null) }
    // The agents page was asked for (a tapped notification, or the page to start on), or was
    // open, when the connection took the page for itself. It opens once the computer is back,
    // never over the connection page. Only for as long as this screen lives, not saved with
    // it: an app that was closed does not open Agents much later. Any later choice the person
    // makes (the bell, a tab, Back) ends it.
    var agentsWanted by remember { mutableStateOf(false) }
    // The agents page as it was when the connection page took its place, for when it returns.
    val agentsPage = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    // The person chose something else: Agents is not brought back, nor as it was. Called
    // after `over` is set, so it knows whether Agents stays. What a page that stays on screen
    // holds is left alone: taking it away from under the page would stop it being kept the
    // next time the connection page takes its place, and an open New session form would be lost.
    val forgetAgents: () -> Unit = {
        agentsWanted = false
        if (over != Over.Agents) agentsPage.removeState(AGENTS_PAGE)
    }
    // The agents page, never over the connection page: that page says what is wrong and has
    // Try again, and the agents could not be read or asked from here anyway. This is the
    // person's newest choice: a bell waiting behind the connection page no longer opens.
    val showAgents: () -> Unit = {
        if (store.state.value.connectionHasThePage) {
            agentsWanted = true
            if (over == Over.Bell) over = null
        } else over = Over.Agents
    }
    // Where the person is among the workflows, the list first. Kept with this screen, so it
    // outlives a reconnect and Android putting the app away.
    var workflowPlaces by rememberSaveable(stateSaver = listSaver(save = { savePlaces(it) }, restore = { restorePlaces(it) })) {
        mutableStateOf(listOf<WorkflowPlace>(WorkflowPlace.All))
    }
    // A press nobody has answered for is kept the same way: it can then still be tried again
    // under its own name, and never by itself. Only for the computer it was sent to.
    rememberSaveable(saver = listSaver<WorkflowCenter, String>(
        save = { listOf(store.state.value.desktop?.address?.device.orEmpty(), it.unanswered()) },
        restore = { kept -> store.workflows.also { if (kept.first() == store.state.value.desktop?.address?.device) it.restoreUnanswered(kept.last()) } },
    )) { store.workflows }
    val openWorkflows: (WorkflowPlace) -> Unit = { place ->
        workflowPlaces = placesAfter(listOf(WorkflowPlace.All), place)
        over = Over.Workflows
        focus = null
        forgetAgents()
    }
    val showGroups: () -> Unit = {
        forgetAgents()
        over = Over.Groups
        store.groups.open()
    }
    val showConnections: () -> Unit = {
        forgetAgents()
        over = Over.Connections
        store.connections.open()
    }
    LaunchedEffect(pendingGroupInvite) {
        val link = pendingGroupInvite ?: return@LaunchedEffect
        forgetAgents()
        over = Over.Groups
        store.groups.open(joinLink = link)
        onGroupInviteUsed()
    }
    LaunchedEffect(notice) {
        val link = notice ?: return@LaunchedEffect
        // A workflow's question opens by itself, behind the connection page too if it has to wait.
        if (link.question != null) {
            openWorkflows(WorkflowPlace.Question(link.question))
            onNoticeUsed()
            return@LaunchedEffect
        }
        focus = link.agent ?: link.key
        // The newest choice. A notification about no agent opens the bell, also behind a
        // connection page, where it shows once the computer is back unless the person
        // chooses something else first (a tab, Back, an agent's notification).
        if (link.agent == null) over = Over.Bell
        // Agents that is not on screen opens on its list at this agent, not on a form that
        // was open before. Agents that is on screen stays as it is: a form open there is
        // not closed under the person's hands, and the list behind it shows this agent.
        forgetAgents()
        if (link.agent != null) showAgents()
        onNoticeUsed()
    }
    val context = LocalContext.current
    val notifications = notifier?.let { rememberNotificationSwitch(store, it) }
    // Notifications are on: the service that stays connected starts while the app is on screen, as
    // Android requires, and starts again after it ended for a computer that needed the person.
    val stay = notifications?.alerts == Alerts.Always && state.phase != Phase.Unpaired && state.phase != Phase.Revoked && state.phase != Phase.Incompatible
    LaunchedEffect(stay, notifications?.alerts) {
        if (stay) KeepConnectedService.match(context, true)
        // Blocked in Android's settings since: staying connected would only cost battery.
        else if (notifications?.alerts == Alerts.Off) KeepConnectedService.match(context, false)
    }
    val p = LocalPalette.current
    var tab by rememberSaveable { mutableStateOf(startTab) }
    // What the phone last opened (a More row or a `/` skill), for pages that do not name themselves.
    val chatState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var picturePickerShown by rememberSaveable { mutableStateOf(false) }
    var pageTitle by rememberSaveable { mutableStateOf<String?>(null) }
    // Lifted above the `if (!pages)` branch so reconnects and resizes never wipe More navigation.
    // With the store it also outlives this screen: Settings, and Android making the screen anew.
    val studioState = remember(store) { studioState(store) }
    DisposableEffect(studioState) { onDispose { studioState.letGo() } }
    val knowledge = remember(store) { knowledgePlaces(store) }
    DisposableEffect(knowledge) { onDispose { knowledge.letGo() } }
    val forgetWay: () -> Unit = {
        studioState.forgetWay()
        knowledge.forgetWay()
    }
    // An app that is opened afresh starts at the chat, and Back leaves it from there.
    var wayKept by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!wayKept) forgetWay()
        wayKept = true
    }
    var stagedDraft by remember { mutableStateOf<String?>(null) }
    var beginWith by remember { mutableStateOf<String?>(null) }
    var runningProjectCommand by remember { mutableStateOf(false) }
    var moreBrowsingDirectory by rememberSaveable { mutableStateOf(true) }
    var moreActiveField by rememberSaveable { mutableStateOf<String?>(null) }
    var chosen by remember { mutableStateOf<Skill?>(null) }
    var workspaceSkill by remember { mutableStateOf<Skill?>(null) }
    workspaceSkill?.let { PluginWorkspaceView(it, store) { workspaceSkill = null } }

    var skillSentAt by remember { mutableLongStateOf(0L) }

    // Foreground only: live while the app is on screen, stopped when it leaves it. Losing focus
    // for a moment (a permission prompt, another window) keeps the connection.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> store.startLive()
                Lifecycle.Event.ON_STOP -> store.stopLive()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) store.startLive()
        onDispose {
            lifecycle.removeObserver(observer)
            store.stopLive()
        }
    }

    // A confirmed disconnect leaves the other computers available on the pairing screen.
    LaunchedEffect(state.phase) {
        if (state.phase == Phase.Unpaired) onUnpaired()
    }

    // Good news and tips fade on their own; problems stay until dismissed.
    LaunchedEffect(state.notice) {
        val notice = state.notice ?: return@LaunchedEffect
        if (notice.stays) return@LaunchedEffect
        delay(QUIET_NOTICE_MS)
        store.setNotice(null)
    }

    // Sovra runs on the computer with its window closed. The agents and the bell work as
    // usual; the pages that show the computer's screen wait, and the last view is not shown.
    val windowClosed = state.phase == Phase.WindowClosed

    // No alert for what is being looked at: the bell shows everything, the Agents page every
    // agent, and the Code tab the agent it has open.
    if (notifier != null) {
        val codeSession = if (tab == Tab.Code && over == null && !windowClosed) state.snapshot?.codeSession else null
        val questionShown = (workflowPlaces.last() as? WorkflowPlace.Question)?.question?.takeIf { over == Over.Workflows }
        LifecycleStartEffect(notifier, over, codeSession, questionShown) {
            notifier.onScreen = { item ->
                when (over) {
                    Over.Bell -> true
                    Over.Agents -> item.agent != null
                    Over.Workflows -> item.question != null && item.question == questionShown
                    Over.Groups -> false
                    Over.Connections -> false
                    null -> item.agent != null && item.agent == codeSession
                }
            }
            onStopOrDispose { notifier.onScreen = { false } }
        }
    }

    // What needs the person, on whichever page they land; the pages over the tabs show it themselves.
    val told = notifier?.told?.collectAsState()?.value
    val waiting = if (notifier == null || over != null) emptyList()
    else waitingForYou(agents.inbox, agents.board, told) { it.agent != null && tab == Tab.Code && !windowClosed && it.agent == state.snapshot?.codeSession }

    val snapshot = state.snapshot
    val live = state.phase == Phase.Connected && snapshot != null
    val isProjectChat = snapshot != null && snapshot.chatProject != null
    LaunchedEffect(snapshot?.chatProject) {
        studioState.chatSidebarShowingAllChats = false
    }
    // Nothing from the computer to show, or a problem only the person can fix: the connection
    // gets the page to itself. With the last view still here, it stays and a banner says it is
    // reconnecting.
    val blocked = state.connectionHasThePage
    // The agents page belongs to a computer that answers. When phone control is switched off,
    // the computer forgets this phone or nothing of it is left to show, the page closes and the
    // connection page says why. It was not the person who closed it, so it opens again, with
    // New session if that was open, once the computer is back.
    LaunchedEffect(blocked) {
        if (blocked) {
            if (over == Over.Agents) {
                over = null
                agentsWanted = true
            }
        } else if (agentsWanted) {
            agentsWanted = false
            over = Over.Agents
        }
    }
    // The model picker occupies Chat in place of the composer. Reopening Chat would dismiss it.
    val hasComposer = snapshot?.let { it.chatProject != null || findComposer(it) != null || chatModelChoices(it.elements)?.open == true } == true

    // The phone follows the computer into Code. A request to build something, typed in
    // Chat, opens Code on the computer; the Chat tab must then show Code, not pull the
    // computer back to an empty chat. Choosing the Chat tab by hand still opens the chat.
    val onCode = snapshot?.let { showsCode(it) } == true
    var wasOnCode by remember { mutableStateOf(onCode) }
    val follow = onCode && !wasOnCode && tab == Tab.Chat
    LaunchedEffect(onCode) {
        if (follow && over == null) tab = Tab.Code
        wasOnCode = onCode
    }

    // The Chat tab always shows Sovra's chat: bring it up on the computer when another page
    // is open. Once per visit, so a failure is reported instead of retried in a loop.
    var startingChat by remember { mutableStateOf(false) }
    var tried by remember { mutableStateOf(false) }
    LaunchedEffect(tab, over, live, hasComposer, state.working, follow) {
        if (tab != Tab.Chat || over != null || hasComposer || follow) {
            tried = false
            return@LaunchedEffect
        }
        // A `/` command that opens a page (Models, Schedules…) leaves the chat on purpose.
        if (!live || startingChat || state.working || tried || System.currentTimeMillis() - skillSentAt < SKILL_PAGE_GRACE_MS) return@LaunchedEffect
        tried = true
        store.perform { openChatPage(it) }
    }

    // Refresh on entry and while browsing.
    LaunchedEffect(tab, live) {
        if (tab != Tab.Skills || !live) return@LaunchedEffect
        while (true) {
            if (!store.state.value.working) store.refreshSkillMenu()
            delay(if (store.state.value.route == ai.sovra.remote.protocol.Route.Relay) 20_000L else 10_000L)
        }
    }

    LaunchedEffect(tab, pageTitle, hasComposer) {
        if (tab == Tab.More && pageTitle == "Understand pictures") {
            if (!hasComposer) picturePickerShown = true
            else if (picturePickerShown) tab = Tab.Chat
        } else picturePickerShown = false
    }
    // Another chat, or the way back to this one, starts with the buttons in view.
    val density = LocalDensity.current
    val top = remember(snapshot?.chatSession, tab == Tab.Chat, over == null) { ChatTopState(with(density) { READING_ON.toPx() }) }
    var birdOpen by rememberSaveable { mutableStateOf(false) }
    val assisted = rememberAssisted()
    // What the person put off in this chat while it was empty. Something new is still said.
    val putOff by store.putOff.collectAsState()
    val unnamedChat by store.unnamedChat.collectAsState()
    val thisChat = snapshot?.chatSession ?: unnamedChat

    val busy = !live || state.working
    val scroll: (UiElement, Int) -> Unit = { element, lines -> store.launch { store.act(Intent.Scroll(element.ref(), lines)) } }
    val newChat: () -> Unit = {
        if (!busy && !startingChat) {
            startingChat = true
            forgetWay()
            tab = Tab.Chat
            if (snapshot?.chatSession == null) store.anotherUnnamedChat()
            store.launch {
                try {
                    store.perform { startFreshChat(it) }
                } finally {
                    startingChat = false
                }
            }
        }
    }

    // Artifacts → Make something new: Chat, and the start of a sentence for the chat that is open.
    // A project's chat is left for a new ordinary one. The words are for the visit that asked for them.
    LaunchedEffect(tab, over) { if (tab != Tab.Chat || over != null) beginWith = null }
    val makeNew: (Make) -> Unit = { make ->
        if (!busy && !startingChat) {
            forgetWay()
            tab = Tab.Chat
            startingChat = true
            store.launch {
                try {
                    val there = goToOrdinaryChat(
                        store.state.map { it.snapshot },
                        stillWanted = { tab == Tab.Chat && over == null },
                        showChat = { store.perform { openChatPage(it) } },
                        newChat = { store.perform { startFreshChat(it) } },
                    )
                    if (tab == Tab.Chat && over == null) when (there) {
                        true -> beginWith = make.words.ifEmpty { null }
                        false -> store.setNotice(Notice(Tone.Warning, "Couldn’t confirm which chat is open. Tap New chat and try again."))
                        null -> Unit
                    }
                } finally {
                    startingChat = false
                }
            }
        }
    }

    val keyboard = WindowInsets.isImeVisible
    // Only deliberate navigation taps start a chat. Restoring a tab or selecting
    // a saved conversation must keep its session and its unfinished draft.
    val select: (Tab) -> Unit = { destination ->
        over = null
        focus = null
        forgetAgents()
        // From a chat that a project's page opened, More still is that page.
        if (destination == Tab.More && tab == Tab.Chat) studioState.backToPage()
        forgetWay()
        when {
            destination == Tab.Chat && live -> newChat()
            destination == Tab.More && tab == Tab.More -> {
                studioState.reset()
                knowledge.leave()
                moreBrowsingDirectory = true
                moreActiveField = null
            }
            else -> tab = destination
        }
    }
    val close: () -> Unit = { over = null; focus = null; forgetAgents() }
    // It answers also while Sovra's window is closed, so it can be opened from there too.
    val openKnowledge: () -> Unit = {
        close()
        forgetWay()
        store.knowledge.search("")
        knowledge.start()
        tab = Tab.More
    }
    val openWaiting: () -> Unit = {
        val one = waiting.singleOrNull()
        val question = one?.question
        focus = if (one == null) null else one.agent ?: one.key
        // The agents page answers them on the spot; the bell also lists what is about no agent.
        if (question != null) openWorkflows(WorkflowPlace.Question(question))
        else if (waiting.all { it.agent != null }) showAgents() else over = Over.Bell
    }
    val hideWaiting: () -> Unit = { agents.inbox?.let { notifier?.dismiss(waiting, it) } }
    val asks = if (agents.inbox == null) null else forYou(waiting, agents.board)
    val asksNow = asks?.unlessPutOff(putOff.inChat(thisChat), top.begun)
    // The skill that turns a task into a plan, in the message box and ready for the task itself.
    val describeTask: () -> Unit = {
        store.launch {
            val read = store.state.value.skills != null || store.refreshSkillMenu(recordsOnly = true)
            val skill = store.state.value.skills?.firstOrNull { it.name == WORKFLOWS_SKILL || WORKFLOWS_SKILL in it.aliases }
            when {
                // Whoever went on to something else meanwhile stays there.
                over != Over.Workflows -> Unit
                skill != null -> {
                    chosen = skill
                    close()
                    tab = Tab.Chat
                }
                !read -> store.setNotice(Notice(Tone.Warning, "Your computer did not say whether it can take a task from chat. Try again in a moment."))
                else -> store.setNotice(Notice(Tone.Warning, "Sovra can’t take a task from chat right now. On your computer, open Skills and turn on “Automate a task”."))
            }
        }
    }
    val shownTab: Tab? = if (over == null) tab else null
    val openSavedChat: (String) -> Unit = { title ->
        store.launch {
            if (store.perform { openConversation(it, title) }) {
                forgetWay()
                tab = Tab.Chat
                store.fetchChats()
            }
        }
    }
    val runProjectCommand: (LibraryProject, String) -> Unit = { project, command ->
        if (!runningProjectCommand && !store.state.value.working && live) {
            runningProjectCommand = true
            val fromPage = tab == Tab.More
            store.launch {
                try {
                    val currentSnap = store.state.value.snapshot
                    val alreadyOpen = currentSnap?.chatProject == project.id && currentSnap.chatSession != null
                    val opened = alreadyOpen || store.openProjectChat(project.id, null)
                    if (opened) {
                        val session = store.state.value.snapshot?.chatSession
                        if (fromPage) studioState.toChat(project)
                        tab = Tab.Chat
                        if (session != null) store.send(command, projectChat = session)
                    }
                } finally {
                    runningProjectCommand = false
                }
            }
        }
    }
    val projectName = snapshot?.chatProjectName ?: "Project"
    val openProjectPart: (ProjectTab) -> Unit = { part ->
        snapshot?.chatProject?.let { id ->
            knowledge.leave()
            studioState.openFromChat(LibraryProject(id, projectName, 1L), part)
            tab = Tab.More
        }
    }
    val stageProjectDraft: (LibraryProject, String) -> Unit = { project, text ->
        if (!runningProjectCommand && live) {
            runningProjectCommand = true
            val fromPage = tab == Tab.More
            store.launch {
                try {
                    val currentSnap = store.state.value.snapshot
                    val alreadyOpen = currentSnap?.chatProject == project.id && currentSnap.chatSession != null
                    val opened = alreadyOpen || store.openProjectChat(project.id, null)
                    if (opened) {
                        stagedDraft = text
                        if (fromPage) studioState.toChat(project)
                        tab = Tab.Chat
                    }
                } finally {
                    runningProjectCommand = false
                }
            }
        }
    }

    // Measure the usable pane after cutouts and system bars, including when the
    // connection page hides navigation. Keep the content at the same composition
    // position across rail changes so an unfinished message survives resizing.
    val safe = WindowInsets.safeDrawing
    BoxWithConstraints(Modifier.fillMaxSize().background(p.canvas).windowInsetsPadding(safe.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
        // The conversation runs up behind the status bar; every other page starts under it.
        val inset = safe.asPaddingValues().calculateTopPadding()
        val usableHeight = maxHeight - inset
        val wide = maxWidth >= Layout.WIDE.dp
        val lowWindow = usableHeight < LOW_WINDOW
        val outerPadding = if (maxWidth < 360.dp) 12.dp else Space.medium
        val railWidth = if (lowWindow) Layout.shortNavigationRail else Layout.navigationRail
        val navRailWidth = if (wide && !blocked) railWidth else 0.dp
        val innerWidth = (maxWidth - navRailWidth - outerPadding * 2).coerceAtLeast(0.dp)
        val tightKeyboard = keyboard && usableHeight < Layout.control * 5
        val fontScale = LocalDensity.current.fontScale
        val mediumFoldable = maxWidth in Layout.WIDE.dp..840.dp
        val splitGutter = if (mediumFoldable) 18.dp else Space.medium
        val historyWidth = (Layout.history * fontScale.coerceIn(1f, 1.5f)).let {
            if (mediumFoldable) it.coerceAtMost(innerWidth * 0.42f) else it
        }
        val conversationMinimum = 420.dp * fontScale.coerceIn(1f, 1.2f)
        // Standard Material 3 Expanded (840 dp): inner ~719.5 dp fits 280 dp pane + 18 dp gutter + 421.5 dp chat.
        val fitsSidePane = innerWidth >= historyWidth + splitGutter + conversationMinimum &&
            usableHeight >= Layout.control * 5
        val showHistory = tab == Tab.Chat && snapshot != null &&
            (!isProjectChat || studioState.chatSidebarShowingAllChats) && !blocked && fitsSidePane
        val showProjectPane = tab == Tab.Chat && isProjectChat && !studioState.chatSidebarShowingAllChats && !blocked && fitsSidePane
        val directoryWidth = (260.dp * fontScale.coerceIn(1f, 1.15f)).coerceAtMost(296.dp)
        // Inner width after subtracting NavRail (88 dp) + horizontal padding, so landscape/600 dp never crushes the directory.
        val knowledgeShown = over == null && tab == Tab.More && knowledge.open
        val moreSplit = tab == Tab.More && studioState.active == null && !knowledge.open && snapshot != null && !blocked && innerWidth >= 528.dp
        val studioWide = tab == Tab.More && (studioState.active != null || knowledge.open) && innerWidth >= 528.dp
        val readableMax = when {
            over == Over.Workflows -> Layout.readable + WORKFLOW_LIST_WIDTH + Space.medium
            over == Over.Agents -> 1280.dp
            over == Over.Connections -> 1280.dp
            over == null && tab == Tab.Code && !blocked -> 1280.dp
            showHistory || showProjectPane -> Layout.readable + historyWidth + splitGutter
            studioWide -> 1280.dp
            moreSplit -> Layout.readable + directoryWidth + splitGutter
            else -> Layout.readable
        }
        LaunchedEffect(showHistory || tab == Tab.Chats, live) {
            if (!live || !(showHistory || tab == Tab.Chats)) return@LaunchedEffect
            while (true) {
                if (!store.state.value.working) store.fetchChats()
                delay(if (store.state.value.route == ai.sovra.remote.protocol.Route.Relay) 20_000L else 10_000L)
            }
        }
        // The computer's pages, or the agents and the bell over them. Not the connection page.
        val pages = windowClosed || (snapshot != null && !blocked)
        val models = remember(snapshot) { snapshot?.let { chatModelChoices(it.elements) } }
        val chatShown = pages && !windowClosed && over == null && tab == Tab.Chat
        // On a phone the buttons are over the conversation. The list of models is a page of its own.
        val floats = !wide && chatShown && models?.open != true
        val knows = offersBell(state, agents) || offersAgents(state, agents)
        val count = if (knows) thingsForYou(agents.inbox, agents.board) else 0
        // Most of what the number counts may be only news.
        val waits = if (knows) thingsThatWait(waiting, agents.board) else 0
        // These have no heading row that carries the bird: it gets a row of its own above them.
        val birdAbove = !pages || (!wide && windowClosed && over == null && !knowledgeShown)
        val bird: @Composable (Modifier, Color, Boolean) -> Unit = { where, ground, over ->
            BirdButton(birdSays(state, count, waits), linkOf(state), count, state.working, where, ground, over) { birdOpen = true }
        }
        // Where the bird stands on a page that is dimmed because it waits: it still works, so it stays bright.
        // The same object each time it moves, so every report counts as a change.
        var birdAt by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
        // In Chat a few words say what waits. All of it is here; the other pages have it at the top.
        val shown = if (chatShown && agents.inbox != null) waiting else emptyList()
        if (birdOpen) BirdSheet(
            state,
            BirdPlaces(
                unread = if (offersBell(state, agents)) agents.inbox?.unread ?: 0 else null,
                sessionsNeedYou = if (offersAgents(state, agents)) agents.board?.needsYou ?: 0 else null,
                sessionsNote = sessionsNote(agents.board, shown),
                model = if (live && models?.opener != null && !models.open) models.current ?: "Choose one" else null,
                waiting = shown,
                goal = goalOf(agents.board, waiting.singleOrNull()?.agent),
            ),
            remember { store.computers }, wide, onSwitch = store::selectComputer,
            onOpen = { place ->
                when (place) {
                    BirdPlace.Waiting -> openWaiting()
                    BirdPlace.Notifications -> { focus = null; over = Over.Bell; forgetAgents() }
                    BirdPlace.Sessions -> { focus = null; showAgents() }
                    // The names are listed in Chat, in place of the conversation. An unfinished message stays.
                    BirdPlace.Model -> models?.opener?.let { opener ->
                        close()
                        tab = Tab.Chat
                        store.launch { store.perform { pressInCode(it, opener.ref()) } }
                    }
                    // These take the place of this screen, which is as it was when they are left.
                    BirdPlace.AddComputer -> { birdOpen = false; onAdd() }
                    BirdPlace.Settings -> { birdOpen = false; onSettings() }
                }
            },
            onHide = hideWaiting, onTryNow = store::retryNow,
            onClose = { birdOpen = false },
        )
        val edge = if (tightKeyboard) Space.compact else Space.small
        var chatRoom by remember { mutableStateOf(inset + Space.small + Layout.control + Layout.glassGap) }
        // A keyboard in a very low window leaves no room for the two buttons. What somebody must
        // know, such as a lost connection or a message that did not go out, is said there too.
        val noRoomForButtons = tightKeyboard && !assisted
        val buttonsRoom = if (!floats) 0.dp else maxOf(inset, chatRoom)
        // The keyboard covers the tab bar anyway; keep the chat box right above it.
        val tabsShown = !wide && !keyboard && !blocked
        // How much of the conversation's end the tabs stand over.
        val tabRoom = remember { mutableIntStateOf(0) }
        // The conversation goes on behind the system's own bar. Everything else ends above it.
        val underBars = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val chatRunsOn = if (tabsShown && !floats) 0.dp else edge + if (keyboard) 0.dp else underBars
        var resultAbove by remember(floats) { mutableStateOf(false) }
        var outputs by remember { mutableStateOf<LayoutCoordinates?>(null) }
        Row(Modifier.fillMaxSize()) {
            if (wide && !blocked) NavRail(
                shownTab, select, railWidth, lowWindow, inset,
                bird = { bird(Modifier, p.side, false) },
                newChat = { NewChatButton(!busy && !startingChat) { close(); newChat() } },
            )
            WithTabs(
                over = floats, room = tabRoom,
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .imePadding(),
                tabs = { if (tabsShown) BottomBar(shownTab, if (fontScale >= 1.5f) Space.compact else outerPadding, select) },
            ) {
                Readable(maxWidth = readableMax) {
                    Column(
                        Modifier.fillMaxSize().padding(start = outerPadding, end = outerPadding, top = if (floats) 0.dp else inset + edge, bottom = edge),
                        verticalArrangement = Arrangement.spacedBy(if (tightKeyboard) Space.compact else 12.dp),
                    ) {
                        if (birdAbove && !noRoomForButtons) bird(Modifier, p.canvas, false)
                        val notice: @Composable () -> Unit = { state.notice?.let { NoticeBanner(it.tone, it.text) { store.setNotice(null) } } }
                        if (!floats) notice()

                        val act: (ConnectionAction) -> Unit = { action ->
                            when (action) {
                                ConnectionAction.TryNow, ConnectionAction.TryAgain -> store.retryNow()
                                ConnectionAction.PairAgain -> onUnpaired()
                            }
                        }
                        val computer = state.desktop?.name ?: "your computer"
                        val needsYou: @Composable () -> Unit = {
                            if (waiting.isNotEmpty() && agents.inbox != null) NeedsYouCard(waiting, openWaiting, hideWaiting, goalOf(agents.board, waiting.singleOrNull()?.agent))
                        }
                        if (!pages) {
                            PullToUpdate({ store.pullConnection() }, Modifier.weight(1f).fillMaxWidth()) {
                                val view = connectionView(state, rememberNow())
                                if (view != null) {
                                    ConnectionScreen(view, state.phase, state.route?.name?.lowercase(), state.preferences.developer, act, Modifier.fillMaxSize())
                                } else {
                                    Waiting(computer)
                                }
                            }
                        } else {
                            // Quiet for the first moment, so a quick return from another app shows nothing at all.
                            val gone = if (live || windowClosed) null else rememberNow().let { now ->
                                state.progress?.takeIf { showConnectionCard(it, now) }?.let { connectionView(state, now) }
                            }
                            CallOutLoss(gone != null, state)
                            val developer: @Composable () -> Unit = {
                                if (state.preferences.developer) DeveloperPanel(state.phase.name.lowercase(), state.route?.name?.lowercase(), ::developerLog)
                            }
                            if (windowClosed) {
                                needsYou()
                                // Said once on every page: as the page itself, or above the agents and the bell.
                                if (over != null && !tightKeyboard) NoticeBanner(Tone.Info, WINDOW_CLOSED)
                            } else {
                                if (!floats) gone?.let {
                                    ConnectionBanner(it, computer, act)
                                    if (knowledgeShown) KnowledgeAway(store.knowledge)
                                }
                                // In a wide window's chat the bird says it while the chat is empty, until the person puts it off there.
                                if (!floats && (!chatShown || (top.empty == false && asksNow != null))) needsYou()
                                if (!floats) developer()
                            }
                            // One place for the agents and one for the bell, whatever the computer's window does:
                            // the window closing or opening while one is in use must not start it afresh and lose
                            // an open New session form, a folder being chosen or an answer being picked.
                            // The agents page says in words why its buttons wait, so it is not dimmed as well.
                            val stalled = !(live || windowClosed || over == Over.Agents || over == Over.Workflows || over == Over.Groups || over == Over.Connections)
                            // What was read stays readable: in Chats, Skills and More each row that cannot be pressed is
                            // dimmed by itself, and so is what stands beside a conversation.
                            val sidePane = showHistory || showProjectPane
                            // Nor is an empty chat that says what to do about the lost connection.
                            val saysWhy = chatShown && top.empty == true && gone != null
                            val dimmed = stalled && !saysWhy && (over != null || (tab == Tab.Chat && !sidePane) || tab == Tab.Code)
                            val pageBird: @Composable () -> Unit = { bird(Modifier.onGloballyPositioned { birdAt = it }, p.canvas, false) }
                            Box(Modifier.weight(1f)) {
                                var page by remember { mutableStateOf<LayoutCoordinates?>(null) }
                                CompositionLocalProvider(LocalBird provides if (wide || floats || birdAbove) null else pageBird) {
                                    Box(
                                        Modifier.fillMaxSize().onGloballyPositioned { page = it }.drawWithContent {
                                            drawContent()
                                            if (dimmed) dimAround(p.canvas, birdAt.takeIf { !wide && !floats }?.within(page))
                                        },
                                    ) {
                                        when {
                                            over == Over.Groups -> GroupsScreen(
                                                book = store.groups,
                                                connected = live || windowClosed,
                                                onClose = close,
                                                onScanInvite = onScanInvite,
                                            )
                                            over == Over.Connections -> ConnectionsPage(
                                                book = store.connections,
                                                connected = live || windowClosed,
                                                canOpenDesktop = live && !windowClosed,
                                                desktopClosed = windowClosed,
                                                onClose = close,
                                                onOpenDesktopConnections = {
                                                    if (live && !windowClosed) {
                                                        over = null
                                                        focus = null
                                                        studioState.reset()
                                                        knowledge.leave()
                                                        store.meetings.putAway()
                                                        tab = Tab.More
                                                        store.launch {
                                                            if (store.perform { openSidebarPage(it, id = "connections", label = "Connections") }) {
                                                                pageTitle = "Connections"
                                                                moreBrowsingDirectory = false
                                                                moreActiveField = null
                                                            }
                                                        }
                                                    }
                                                },
                                            )
                                            over == Over.Agents -> agentsPage.SaveableStateProvider(AGENTS_PAGE) {
                                                // A reconnect is not mentioned in its first moment, as on the tabs.
                                                val awayNow = if (state.reachesAgents) 0L else rememberNow()
                                                AgentsScreen(
                                                    store, live || windowClosed, focus,
                                                    // Back returns to the page the person came from.
                                                    onBack = close,
                                                    // With the window closed there is nothing to show an opened agent in: Open waits.
                                                    onOpened = { if (!windowClosed) { close(); tab = Tab.Code } },
                                                    alerts = { notifications?.let { NotificationOffer(it) } },
                                                    windowClosed = windowClosed,
                                                    // The computer does not answer just now: said in words, not only with grey buttons.
                                                    away = if (windowClosed) null else agentsAwayNote(state, now = awayNow),
                                                    awayEmpty = if (windowClosed) null else agentsAwayNote(state, held = false, now = awayNow),
                                                )
                                            }
                                            over == Over.Bell -> NotificationsScreen(
                                                agents, focus, notifications,
                                                onBack = close,
                                                onAgent = { focus = it; showAgents() },
                                                onQuestion = { openWorkflows(WorkflowPlace.Question(it)) },
                                                onRefresh = { store.pullScreen() },
                                            )
                                            // One place whatever the computer's window does, as for the agents: what was typed
                                            // into an answer stays while the window opens or closes and through a reconnect.
                                            over == Over.Workflows -> agentsPage.SaveableStateProvider(WORKFLOWS_PAGE) {
                                                val awayNow = if (state.reachesAgents) 0L else rememberNow()
                                                WorkflowsScreen(
                                                    store, workflowPlaces, { workflowPlaces = it }, live = live || windowClosed,
                                                    away = if (windowClosed) null else workflowsAwayNote(state, awayNow),
                                                    onDescribe = if (windowClosed) null else describeTask, onBack = close,
                                                )
                                            }
                                            // It asks the computer itself, so it is one place whatever the computer's window does.
                                            knowledgeShown -> {
                                                // What only the computer's own pages do rests while Sovra's window there is closed.
                                                // This is for the moment in which that changes.
                                                val inWindow: (suspend () -> Unit) -> Unit = { act ->
                                                    when {
                                                        windowClosed -> store.setNotice(Notice(Tone.Warning, WINDOW_NEEDED))
                                                        store.state.value.working -> store.setNotice(Notice(Tone.Warning, STILL_BUSY))
                                                        else -> store.launch { act() }
                                                    }
                                                }
                                                KnowledgePages(
                                                    store,
                                                    KnowledgeUse(
                                                        store.knowledge, knowledge, connected = live || windowClosed,
                                                        whyNot = whyNotThere(live, windowClosed),
                                                        back = {
                                                            knowledge.leave()
                                                            moreBrowsingDirectory = true
                                                        },
                                                        computer = {
                                                            inWindow {
                                                                if (store.perform { openSidebarPage(it, "Knowledge") }) {
                                                                    pageTitle = "Knowledge"
                                                                    moreBrowsingDirectory = false
                                                                    moreActiveField = null
                                                                    studioState.reset()
                                                                    knowledge.leave()
                                                                }
                                                            }
                                                        },
                                                        chat = { chat ->
                                                            inWindow {
                                                                if (store.openDetailChat(chat)) {
                                                                    forgetWay()
                                                                    knowledge.toChat()
                                                                    tab = Tab.Chat
                                                                    store.fetchChats()
                                                                }
                                                            }
                                                        },
                                                        project = { project ->
                                                            inWindow {
                                                                knowledge.leave()
                                                                studioState.openFromKnowledge(project)
                                                            }
                                                        },
                                                    ),
                                                )
                                            }
                                            // The last view, if one is held, is not shown: it is not what the computer shows now.
                                            // Pulling down looks at the computer now, ahead of the usual wait.
                                            windowClosed || snapshot == null -> PullToUpdate({ store.pullConnection() }, Modifier.fillMaxSize()) {
                                                WindowClosedPage(
                                                    agents.board,
                                                    showAgents,
                                                    showGroups,
                                                    showConnections,
                                                    openKnowledge,
                                                    onWorkflows = { openWorkflows(WorkflowPlace.All) }.takeIf { state.offersWorkflows == true },
                                                ) {
                                                    // No chat shows now, but a plan that waits in it can still be read and put aside.
                                                    val waitingPlans = state.chatUpdate.plans.values.flatMap { it.plans.items }.filter { it.canAnswer || it.approved }
                                                    if (tab == Tab.Chat && waitingPlans.isNotEmpty()) {
                                                        PlanCards(store, state.chatUpdateOf, Rows(waitingPlans), windowClosed, windowClosed = true, onOpenWorkflow = { openWorkflows(WorkflowPlace.One(it)) })
                                                    }
                                                }
                                            }
                                            else -> when (tab) {
                                                Tab.Chat -> Row(Modifier.fillMaxSize()) {
                                                    BackHandler(enabled = studioState.chatFrom != null || knowledge.inChat) {
                                                        // Knowledge is still open in More, as it was left.
                                                        if (knowledge.inChat) knowledge.forgetWay() else studioState.backToPage()
                                                        tab = Tab.More
                                                    }
                                                    if (showProjectPane && snapshot.chatProject != null) {
                                                        val projectId = checkNotNull(snapshot.chatProject)
                                                        ProjectChatSidePane(
                                                            store = store,
                                                            project = LibraryProject(projectId, projectName, 1L),
                                                            state = studioState,
                                                            currentChatId = snapshot.chatSession,
                                                            disabled = busy || runningProjectCommand,
                                                            chat = { tab = Tab.Chat },
                                                            computer = { mode ->
                                                                val page = if (mode == StudioMode.Projects) "Projects" else "Artifacts"
                                                                store.launch {
                                                                    if (store.perform { openSidebarPage(it, page) }) {
                                                                        pageTitle = page
                                                                        moreBrowsingDirectory = false
                                                                        studioState.reset()
                                                                        knowledge.leave()
                                                                        tab = Tab.More
                                                                    }
                                                                }
                                                            },
                                                            onRunProjectCommand = runProjectCommand,
                                                            onStageProjectDraft = stageProjectDraft,
                                                            modifier = Modifier.width(historyWidth).fillMaxHeight(),
                                                        )
                                                        Box(Modifier.width(splitGutter))
                                                    } else if (showHistory) {
                                                        Column(Modifier.width(historyWidth).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                                                            if (isProjectChat && studioState.chatSidebarShowingAllChats) {
                                                                SButton(
                                                                    "Back to ${snapshot.chatProjectName ?: "project"}",
                                                                    { studioState.chatSidebarShowingAllChats = false },
                                                                    compact = true,
                                                                    variant = ButtonVariant.Ghost,
                                                                )
                                                            }
                                                            SText("Your chats", style = Type.sectionTitle)
                                                            ChatsView(snapshot, busy, openSavedChat,
                                                                onSearch = { query -> store.launch { store.perform { searchChats(it, query) } } },
                                                                onMore = { store.launch { store.perform { moreChats(it) } } },
                                                                onRefresh = store::pullChats, records = state.chats, loading = !state.hasReadChats, problem = state.chatsError,
                                                                onReload = { store.launch { store.fetchChats() } })
                                                        }
                                                        Box(Modifier.width(splitGutter))
                                                    }
                                                    // The composer remains at the same call site as the history pane yields.
                                                    Column(
                                                        Modifier.weight(1f).fillMaxHeight().drawWithContent {
                                                            drawContent()
                                                            if (stalled && !saysWhy && sidePane) dimAround(p.canvas, null)
                                                        },
                                                        verticalArrangement = Arrangement.spacedBy(Space.small),
                                                    ) {
                                                        // On a phone it floats over the conversation, with the two buttons.
                                                        if (snapshot.chatProject != null && !showProjectPane && !floats) ProjectChatBar(projectName, openProjectPart)
                                                        chatState.SaveableStateProvider(snapshot.chatSession ?: "chat") {
                                                            val messages = ai.sovra.remote.protocol.transcript(snapshot).messages
                                                            val file = messages.lastOrNull { it.fromYou }?.attachments?.firstOrNull()
                                                            // A saved result stands above the conversation and does not scroll with it: both start under the buttons then.
                                                            Box(Modifier.fillMaxSize().padding(top = if (resultAbove) buttonsRoom else 0.dp).onGloballyPositioned { outputs = it }) {
                                                                ProjectOutputs(store, snapshot.chatSession, live && ai.sovra.remote.protocol.findStop(snapshot) == null,
                                                                    31 * messages.size + file?.id.hashCode()) {
                                                                    Box(Modifier.onGloballyPositioned { resultAbove = floats && (outputs?.takeIf { o -> o.isAttached }?.localPositionOf(it)?.y ?: 0f) > 1f }) {
                                                                        ChatPanel(
                                                                            store = store,
                                                                            snapshot = snapshot,
                                                                            live = live,
                                                                            chosen = chosen,
                                                                            onChosenUsed = { chosen = null },
                                                                            onBrowseSkills = { tab = Tab.Skills },
                                                                            onOpenGroups = showGroups,
                                                                            onSkillSent = { skillSentAt = System.currentTimeMillis() },
                                                                            onOpenedPage = { title ->
                                                                                // A `/` command (like /help) opened one of Sovra's pages: show it.
                                                                                studioState.reset()
                                                                                knowledge.leave()
                                                                                pageTitle = title
                                                                                moreBrowsingDirectory = false
                                                                                moreActiveField = null
                                                                                skillSentAt = 0
                                                                                tab = Tab.More
                                                                            },
                                                                            onScroll = scroll,
                                                                            onOpenWorkflow = { openWorkflows(WorkflowPlace.One(it)) },
                                                                            onWorkflows = { openWorkflows(WorkflowPlace.All) }.takeIf { state.offersWorkflows == true },
                                                                            stagedDraft = stagedDraft,
                                                                            onStagedDraftUsed = { stagedDraft = null },
                                                                            beginWith = beginWith.takeIf { chatToMakeIn(snapshot) == MakeIn.OpenChat },
                                                                            onBeginWithUsed = { beginWith = null },
                                                                            top = top,
                                                                            topRoom = if (resultAbove) 0.dp else buttonsRoom,
                                                                            barRoom = { tabRoom.intValue },
                                                                            runsOn = chatRunsOn,
                                                                            low = !wide,
                                                                            forYou = asksNow,
                                                                            onAnswer = openWaiting,
                                                                            onLater = { asksNow?.let { store.putOff.value = putOff.adding(it, thisChat) } },
                                                                        )
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                Tab.Code -> CodePanel(
                                                    store = store, snapshot = snapshot, live = live, onScroll = scroll,
                                                    agent = openAgentLine(agents.board, snapshot.codeSession),
                                                    agentTitle = agents.board?.agents?.firstOrNull { it.id == snapshot.codeSession }?.title,
                                                    onProjectAgents = { folder ->
                                                        store.agents.showProject(folder)
                                                        focus = null
                                                        showAgents()
                                                    },
                                                )
                                                Tab.Chats -> ChatsView(
                                                    snapshot = snapshot,
                                                    disabled = busy,
                                                    onOpen = openSavedChat,
                                                    onSearch = { query -> store.launch { store.perform { searchChats(it, query) } } },
                                                    onMore = { store.launch { store.perform { moreChats(it) } } },
                                                    onRefresh = store::pullChats, records = state.chats,
                                                    loading = !state.hasReadChats,
                                                    problem = state.chatsError,
                                                    onReload = { store.launch { store.fetchChats() } },
                                                    newChat = if (wide) null else {
                                                        { NewChatButton(!busy && !startingChat, onClick = newChat) }
                                                    },
                                                )
                                                Tab.Skills -> SkillsView(
                                                    skills = state.skills, onRefresh = store::pullSkills,
                                                    disabled = busy,
                                                    onHelp = { chosen = it; tab = Tab.Chat },
                                                    onUse = {
                                                        if (it.workspace != null) workspaceSkill = it
                                                        else { chosen = it; tab = Tab.Chat }
                                                    },
                                                    onReload = { store.launch { store.fetchSkills(force = true) } },
                                                )
                                                Tab.More -> if (studioState.active != null) {
                                                    ProjectStudio(
                                                        store = store,
                                                        state = studioState,
                                                        disabled = busy || runningProjectCommand,
                                                        back = {
                                                            studioState.reset()
                                                            moreBrowsingDirectory = true
                                                        },
                                                        chat = { project ->
                                                            studioState.toChat(project)
                                                            tab = Tab.Chat
                                                        },
                                                        backToChat = {
                                                            studioState.backToChat()
                                                            tab = Tab.Chat
                                                        },
                                                        backToKnowledge = {
                                                            studioState.reset()
                                                            knowledge.comeBack()
                                                        },
                                                        computer = { mode ->
                                                            val page = if (mode == StudioMode.Projects) "Projects" else "Artifacts"
                                                            store.launch {
                                                                if (store.perform { openSidebarPage(it, page) }) {
                                                                    pageTitle = page
                                                                    moreBrowsingDirectory = false
                                                                    studioState.reset()
                                                                }
                                                            }
                                                        },
                                                        onRunProjectCommand = runProjectCommand,
                                                        onStageProjectDraft = stageProjectDraft,
                                                        make = makeNew,
                                                    )
                                                } else MorePanel(
                                                    onLibrary = {
                                                        when (it) {
                                                            "knowledge" -> openKnowledge()
                                                            "projects" -> studioState.open(StudioMode.Projects)
                                                            else -> studioState.open(StudioMode.Artifacts)
                                                        }
                                                    },
                                                    store = store,
                                                    snapshot = snapshot,
                                                    disabled = busy,
                                                    onChat = { tab = Tab.Chat },
                                                    onScroll = scroll,
                                                    title = pageTitle,
                                                    onOpened = { pageTitle = it },
                                                    onCode = { tab = Tab.Code },
                                                    onOpenWorkspace = { pluginId ->
                                                        workspaceSkill = state.skills?.firstOrNull { it.workspace == pluginId } ?: Skill(
                                                            name = pluginId.substringAfterLast('.'),
                                                            title = pluginId.substringAfterLast('.').replace('-', ' ').replaceFirstChar { it.uppercase() },
                                                            description = "",
                                                            hint = "",
                                                            workspace = pluginId,
                                                        )
                                                    },
                                                    onOpenWorkflows = { openWorkflows(WorkflowPlace.All) },
                                                    browsingDirectory = moreBrowsingDirectory,
                                                    onBrowsingDirectoryChange = { moreBrowsingDirectory = it },
                                                    activeFieldTarget = moreActiveField,
                                                    onActiveFieldChange = { moreActiveField = it },
                                                    twoPane = moreSplit,
                                                    directoryWidth = directoryWidth,
                                                    tightKeyboard = tightKeyboard,
                                                    onOpenGroups = showGroups,
                                                    onOpenConnections = showConnections,
                                                )
                                            }
                                        }
                                    }
                                }
                                if (floats) ChatTop(
                                    top,
                                    // What the person may need now does not go away while they read.
                                    stay = assisted || resultAbove || waits > 0 || gone != null || asksNow != null || state.notice != null || state.preferences.developer,
                                    buttons = !noRoomForButtons, inset = inset, onRoom = { chatRoom = it },
                                    bird = { bird(Modifier, p.canvas, true) },
                                    newChat = { there -> NewChatButton(there && !busy && !startingChat, floats = true, onClick = newChat) },
                                    pill = when {
                                        gone != null -> {
                                            {
                                                // These two take turns with every try. `CallOutLoss` has said it once.
                                                if (gone.mood == ConnectionMood.Trying) TopPill("Reconnecting…", null, {}, busy = true, aloud = false)
                                                else TopPill("Can’t reach $computer", gone.primary?.let(::actionLabel), { gone.primary?.let(act) }, aloud = false)
                                            }
                                        }
                                        // The empty chat says it itself, in full.
                                        asksNow != null && top.empty == false -> {
                                            { TopPill(asksNow.short, asksNow.action, openWaiting, onHide = hideWaiting) }
                                        }
                                        else -> null
                                    },
                                ) {
                                    if (snapshot?.chatProject != null) ProjectChatBar(projectName, openProjectPart)
                                    notice()
                                    developer()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Tells a screen reader once that the connection is lost, on whatever page. Not again on each
 * try, on turning the phone or on another page: only after the computer has answered in between.
 */
@Composable
private fun CallOutLoss(lost: Boolean, state: RemoteState) {
    val view = LocalView.current
    val answers = state.reachesAgents
    var called by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(lost, answers) {
        if (answers) called = false
        else if (lost && !called) {
            called = true
            // A live region would speak at every change under it, and these words are not on the screen.
            @Suppress("DEPRECATION")
            view.announceForAccessibility(lostAloud(state))
        }
    }
}

/** Above a project's chat: the project, one tap from its page, its boards, its meetings and its artifacts. */
@Composable
private fun ProjectChatBar(name: String, onOpen: (ProjectTab) -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().glass(RoundedCornerShape(Radius.field + Space.compact)).padding(Space.compact),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = Layout.control)
                .clip(RoundedCornerShape(Radius.field))
                .clickable(role = Role.Button, onClickLabel = "Open this project") { onOpen(ProjectTab.Boards) }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            SIcon(SovraIcons.Folder, null, tint = p.glassLink, size = 18.dp)
            SText(name, Modifier.weight(1f), style = Type.label, maxLines = 1)
        }
        IconAction(ProjectIcons.Tasks, "Boards in $name", { onOpen(ProjectTab.Boards) })
        IconAction(SovraIcons.Calendar, "Meetings in $name", { onOpen(ProjectTab.Meetings) })
        IconAction(SovraIcons.Document, "Artifacts in $name", { onOpen(ProjectTab.Artifacts) })
    }
}

/** New chat on its circle, the other of the two round buttons. Of glass where it [floats] over the conversation. */
@Composable
private fun NewChatButton(enabled: Boolean, floats: Boolean = false, onClick: () -> Unit) = IconAction(
    SovraIcons.Compose, "New chat", onClick, if (floats) Modifier.glass(CircleShape) else Modifier,
    enabled = enabled, background = if (floats) Color.Transparent else LocalPalette.current.surface,
)

/**
 * In place of a page that shows the computer's screen while Sovra's window is closed there:
 * what is going on, what still works, and the way to it.
 */
@Composable
private fun WindowClosedPage(
    board: AgentBoard?,
    onAgents: () -> Unit,
    onGroups: () -> Unit,
    onConnections: () -> Unit,
    onKnowledge: () -> Unit,
    onWorkflows: (() -> Unit)? = null,
    plans: @Composable () -> Unit = {},
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.large),
        verticalArrangement = Arrangement.spacedBy(Space.medium, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SIcon(SovraIcons.Computer, null, tint = LocalPalette.current.link, size = 36.dp)
        SText(WINDOW_CLOSED, Modifier.semantics { heading() }, style = Type.sectionTitle.copy(textAlign = TextAlign.Center))
        SText(WINDOW_CLOSED_HELP, style = Type.body.copy(textAlign = TextAlign.Center), tone = TextTone.Secondary)
        board?.let { SText(agentsSummary(it), style = Type.caption.copy(textAlign = TextAlign.Center), tone = TextTone.Secondary) }
        SButton("See your sessions", onAgents, variant = ButtonVariant.Primary, hint = "Answer questions, send messages, stop or start sessions")
        if (onWorkflows != null) SButton("See your workflows", onWorkflows, Modifier.heightIn(min = Layout.touch), hint = "Run, stop and answer them")
        SButton("Open Connections", onConnections, variant = ButtonVariant.Secondary, hint = "Check links, accounts, storage and connected apps")
        SButton("Open Knowledge", onKnowledge, hint = "Find, add and correct what Sovra knows")
        SButton("Open Groups", onGroups, variant = ButtonVariant.Secondary, hint = "View and manage your Sovra groups")
        plans()
    }
}

/** Shown before the first view arrives, so the screen is never blank. */
@Composable
private fun Waiting(name: String) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Space.medium, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = LocalPalette.current.ring)
        SText("Connecting to $name…", style = Type.body.copy(textAlign = TextAlign.Center), tone = TextTone.Secondary)
    }
}

@Composable
private fun TabButton(tab: Tab, chosen: Boolean, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier, low: Boolean = false, onGlass: Boolean = false, words: TextUnit = Type.navigation.fontSize) {
    val p = LocalPalette.current
    val quiet = if (onGlass) p.glassQuiet else p.secondaryText
    Column(
        modifier
            .heightIn(min = if (low) Layout.control else 56.dp)
            .clip(RoundedCornerShape(Radius.field))
            .clickable(role = Role.Tab, onClickLabel = tab.label) { onSelect(tab) }
            .semantics { selected = chosen }
            .padding(vertical = if (low) Space.hair else Space.snug),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (low) 0.dp else Space.hair, Alignment.CenterVertically),
    ) {
        Box(
            Modifier.width(56.dp).height(if (low) 26.dp else 30.dp).clip(RoundedCornerShape(Radius.pill)).background(if (chosen) p.selection else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) { SIcon(tab.icon, null, tint = if (!chosen) quiet else if (onGlass) p.glassLink else p.link, size = 22.dp) }
        SText(tab.label, style = Type.navigation.copy(fontSize = words, color = if (chosen) p.text else quiet, fontWeight = if (chosen) FontWeight.SemiBold else null), maxLines = 1)
    }
}

/**
 * The page and under it the tabs. Where the page runs on under them ([over]) it has the whole
 * height, and [room] says in the same frame how much of its end they stand over. The page stays
 * the same one through all of this, with what is typed and how far it is scrolled.
 */
@Composable
private fun WithTabs(over: Boolean, room: MutableIntState, modifier: Modifier, tabs: @Composable () -> Unit, page: @Composable () -> Unit) =
    Layout(contents = listOf(page, tabs), modifier = modifier) { (pages, bars), bounds ->
        val bar = bars.map { it.measure(bounds.copy(minHeight = 0)) }
        val tall = bar.sumOf { it.height }
        room.intValue = if (over) tall else 0
        val height = (bounds.maxHeight - if (over) 0 else tall).coerceAtLeast(0)
        val shown = pages.map { it.measure(Constraints.fixed(bounds.maxWidth, height)) }
        layout(bounds.maxWidth, bounds.maxHeight) {
            shown.forEach { it.place(0, 0) }
            bar.forEach { it.place(0, bounds.maxHeight - tall) }
        }
    }

/** Phones: the tabs along the bottom, within thumb reach, on one rounded bar. In Chat the conversation runs on under it. */
@Composable
private fun BottomBar(tab: Tab?, side: Dp, onSelect: (Tab) -> Unit) {
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .semantics { isTraversalGroup = true; traversalIndex = 2f }
            .padding(start = side, end = side, bottom = Space.compact)
            .glass(RoundedCornerShape(Radius.bubble))
            .padding(Space.compact),
    ) {
        val words = tabWords(maxWidth / Tab.entries.size - Space.snug)
        Row { Tab.entries.forEach { TabButton(it, it == tab, onSelect, Modifier.weight(1f), onGlass = true, words = words) } }
    }
}

/** How large the names of the tabs are in this [width] each. At the largest text on a narrow phone all of them give way a little, together, so that none is cut and none touches the next. */
@Composable
private fun tabWords(width: Dp): TextUnit {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(width, density, measurer) {
        val widest = Tab.entries.maxOf { measurer.measure(it.label, Type.navigation.copy(fontWeight = FontWeight.SemiBold), maxLines = 1).size.width }
        Type.navigation.fontSize * (with(density) { width.toPx() } / widest).coerceAtMost(1f)
    }
}

/**
 * Tablets, foldables and landscape: the bird, New chat and the tabs down the side.
 *
 * @param low five tabs barely fit a phone on its side: the bird and New chat stand side by
 *   side there, and the rail scrolls rather than cut a tab off.
 */
@Composable
private fun NavRail(tab: Tab?, onSelect: (Tab) -> Unit, width: Dp, low: Boolean, inset: Dp, bird: @Composable () -> Unit, newChat: @Composable () -> Unit) {
    val p = LocalPalette.current
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val before = safe.calculateStartPadding(LocalLayoutDirection.current)
    val under = safe.calculateBottomPadding()
    Column(
        Modifier
            .fillMaxHeight()
            .width(width)
            // Its tone reaches the edges of the window, behind a camera cut-out and the system's own bar.
            .drawBehind {
                val more = before.toPx()
                drawRect(p.side, Offset(if (layoutDirection == LayoutDirection.Ltr) -more else 0f, 0f), Size(size.width + more, size.height + under.toPx()))
            }
            .verticalScroll(rememberScrollState())
            .padding(top = inset + if (low) Space.compact else Space.medium, bottom = if (low) Space.compact else Space.medium),
        verticalArrangement = Arrangement.spacedBy(if (low) Space.hair else Space.small),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (low) Row {
            bird()
            newChat()
        } else {
            bird()
            newChat()
            Box(Modifier.height(Space.small))
        }
        Tab.entries.forEach { TabButton(it, it == tab, onSelect, Modifier.width(80.dp), low) }
    }
}

/** Where this is inside [page], or null when either is not on screen. */
private fun LayoutCoordinates.within(page: LayoutCoordinates?): Rect? =
    if (isAttached && page?.isAttached == true) page.localBoundingBoxOf(this, clipBounds = false) else null

/** A page that waits is dimmed: half of its own colour over all of it but the bird, which still works. */
private fun DrawScope.dimAround(canvas: Color, bird: Rect?) {
    val dim = canvas.copy(alpha = 0.5f)
    if (bird == null) return drawRect(dim)
    // The number on its corner stands out a little.
    val hole = Path().apply { addOval(bird.inflate(4.dp.toPx())) }
    clipPath(hole, ClipOp.Difference) { drawRect(dim) }
}

/** Where something new is made. [Unknown]: the computer shows another page, and says of no chat whether it is a project's. */
internal enum class MakeIn { OpenChat, NewChat, Unknown }

/** The computer names a project only while the message box is in view, so without one its silence means nothing. */
internal fun chatToMakeIn(seen: ai.sovra.remote.protocol.InspectResult): MakeIn = when {
    seen.chatProject != null -> MakeIn.NewChat
    findComposer(seen) != null -> MakeIn.OpenChat
    else -> MakeIn.Unknown
}

/**
 * Brings up the chat something new is made in: the open one, as on the desktop, or a new one in
 * place of a project's. True once the phone shows it, false when it did not come in good time, and
 * null when a request failed, which was said already, or when the person went on to something else.
 */
internal suspend fun goToOrdinaryChat(
    looks: Flow<ai.sovra.remote.protocol.InspectResult?>, stillWanted: () -> Boolean, showChat: suspend () -> Boolean, newChat: suspend () -> Boolean,
): Boolean? {
    suspend fun shows(wanted: (MakeIn) -> Boolean): MakeIn? =
        withTimeoutOrNull(4_000) { looks.map { seen -> seen?.let(::chatToMakeIn) }.first { it != null && wanted(it) } }
    var place = looks.first()?.let(::chatToMakeIn) ?: MakeIn.Unknown
    if (place == MakeIn.Unknown) {
        if (!showChat()) return null
        place = shows { it != MakeIn.Unknown } ?: return false
    }
    if (place == MakeIn.OpenChat) return true
    if (!stillWanted() || !newChat()) return null
    return shows { it == MakeIn.OpenChat } != null
}
