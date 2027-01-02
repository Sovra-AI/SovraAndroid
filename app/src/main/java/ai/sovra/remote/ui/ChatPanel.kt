/*
 * The Chat tab: Sovra's conversation as bubbles, and a chat box that sends through the
 * real one on the computer. **Use a skill** behind + (or typing `/`) offers Sovra’s skills; choosing
 * one shows it as a chip, so the message is just the words that follow.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.CHAT_OUT_OF_REACH
import ai.sovra.remote.data.CachedMedia
import ai.sovra.remote.data.ForYou
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.cannotReach
import ai.sovra.remote.data.connectionChecks
import ai.sovra.remote.data.hintsFor
import ai.sovra.remote.protocol.asksForWorkflows
import ai.sovra.remote.protocol.ChatMediaItem
import ai.sovra.remote.protocol.ChatMediaSource
import ai.sovra.remote.protocol.CANCEL_MODEL_CHANGE
import ai.sovra.remote.protocol.CHAT_MODELS
import ai.sovra.remote.protocol.ModelChoices
import ai.sovra.remote.protocol.NO_CHAT_MODEL
import ai.sovra.remote.protocol.NO_MATCHING_MODELS
import ai.sovra.remote.protocol.SHOW_MORE_MODELS
import ai.sovra.remote.protocol.cancelModelChange
import ai.sovra.remote.protocol.chooseModel
import ai.sovra.remote.protocol.pressInCode
import ai.sovra.remote.protocol.searchChatModels
import ai.sovra.remote.protocol.ActivityCard
import ai.sovra.remote.protocol.ChatApproval
import ai.sovra.remote.protocol.approvalCards
import ai.sovra.remote.protocol.approvalVariant
import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.ElementKind
import ai.sovra.remote.protocol.kind
import ai.sovra.remote.protocol.Intent
import ai.sovra.remote.protocol.ref
import ai.sovra.remote.protocol.researchBoardId
import ai.sovra.remote.protocol.Skill
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.chatModelChoices
import ai.sovra.remote.protocol.conversationArea
import ai.sovra.remote.protocol.examplePlaceholder
import ai.sovra.remote.protocol.explainNotice
import ai.sovra.remote.protocol.findComposer
import ai.sovra.remote.protocol.findStop
import ai.sovra.remote.protocol.isProjectChatRequest
import ai.sovra.remote.protocol.matchSkills
import ai.sovra.remote.protocol.needsText
import ai.sovra.remote.protocol.readableText
import ai.sovra.remote.protocol.skillDraft
import ai.sovra.remote.protocol.skillHelpName
import ai.sovra.remote.protocol.skillNotice
import ai.sovra.remote.protocol.slashQuery
import ai.sovra.remote.protocol.transcript
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.TextRange
import androidx.compose.foundation.verticalScroll
import ai.sovra.remote.protocol.ChatAttachment
import ai.sovra.remote.protocol.FileRequest
import ai.sovra.remote.protocol.MeetingProject
import ai.sovra.remote.protocol.projectSuggestions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private data class Pending(val text: String, /** `updatedAt` when sending finished. */ val doneAt: Long?)


/** Words for the message box. [keepsSkill]: the skill the person picked goes on with them. */
private data class NextDraft(val text: String, val keepsSkill: Boolean)

@Composable
fun ChatPanel(
    store: RemoteStore,
    snapshot: InspectResult,
    live: Boolean,
    chosen: Skill?,
    onChosenUsed: () -> Unit,
    onBrowseSkills: () -> Unit,
    onOpenGroups: () -> Unit = {},
    onSkillSent: () -> Unit,
    /** A `/` command opened one of Sovra's pages; the skill's title names it. */
    onOpenedPage: (title: String?) -> Unit,
    onScroll: (UiElement, Int) -> Unit,
    /** Opens a workflow that was built from a plan in this chat. */
    onOpenWorkflow: (String) -> Unit = {},
    /** Opens the phone's own list of workflows. Null when the computer does not offer them. */
    onWorkflows: (() -> Unit)? = null,
    stagedDraft: String? = null,
    /** The start of a sentence for this chat, from **Make something new**. Treated as **Try it** is. */
    beginWith: String? = null,
    onBeginWithUsed: () -> Unit = {},
    onStagedDraftUsed: () -> Unit = {},
    /** What the buttons over the conversation need to know of it. Null where nothing floats over it and nobody asks. */
    top: ChatTopState? = null,
    /** How much of the top those buttons need while the conversation rests. */
    topRoom: Dp = 0.dp,
    /**
     * What floats under the message box, also over the conversation: the tabs on a phone. In pixels,
     * and to be read while laying out, so that nothing is composed again when it changes.
     */
    barRoom: () -> Int = { 0 },
    /** How far the conversation runs on below its own place, to the end of the window. */
    runsOn: Dp = 0.dp,
    /** The empty chat stands low, near the thumb and the message box. In a wide window it stands in the middle. */
    low: Boolean = true,
    /** What waits for the person. The empty chat says it before any hint. */
    forYou: ForYou? = null,
    onAnswer: () -> Unit = {},
    onLater: () -> Unit = {},
) {
    val p = LocalPalette.current
    val state by store.state.collectAsState()
    val projectChat = snapshot.chatSession.takeIf { snapshot.chatProject != null }
    val draftKey = "chat:${snapshot.chatSession}"
    // Reconcile against store.drafts on entry so a message cleared while another
    // tab was open is not resurrected from rememberSaveable's saved bundle.
    var draft by rememberSaveable(draftKey) { mutableStateOf(store.drafts[draftKey].orEmpty()) }
    var draftSynced by remember(draftKey) { mutableStateOf(false) }
    if (!draftSynced) {
        draft = store.drafts[draftKey].orEmpty()
        draftSynced = true
    }
    SideEffect {
        if (draftSynced) {
            if (draft.isEmpty()) store.drafts.remove(draftKey) else store.drafts[draftKey] = draft
        }
    }
    val skills = state.skills
    var skillName by rememberSaveable(draftKey) { mutableStateOf<String?>(null) }
    var helpName by rememberSaveable(draftKey) { mutableStateOf<String?>(null) }
    val current = skills?.firstOrNull { it.name == skillName }
    val focusManager = LocalFocusManager.current
    var pending by remember { mutableStateOf<Pending?>(null) }
    // Sovra keeps its last `/` notice until something is typed there; only show it after our own `/` send.
    var asked by remember { mutableStateOf(false) }
    var skillsFailed by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val list = rememberLazyListState()
    // Stay on the newest message; a reader who scrolled up is left where they are.
    val follow = rememberFollowEnd(list, snapshot.chatSession)

    val chat = remember(snapshot, state.chatUpdate) { state.chatUpdate.complete(transcript(snapshot)) }
    var expandedMedia by remember(snapshot.chatSession) { mutableStateOf<Pair<ChatMediaItem, CachedMedia?>?>(null) }
    var request by remember(snapshot.chatSession) { mutableStateOf<FileRequest?>(null) }
    var found by remember(snapshot.chatSession) { mutableStateOf<ChatAttachment?>(null) }
    var shareTarget by remember(snapshot.chatSession) { mutableStateOf<ai.sovra.remote.protocol.Message?>(null) }
    LaunchedEffect(chat.messages, request) {
        request?.result(chat.messages, snapshot.chatSession)?.let {
            found = it
            request = null
        }
    }
    snapshot.chatSession?.let { session ->
        found?.let { file -> FileArtifact(store, session, file) { found = null } }
    }
    shareTarget?.let { target ->
        GroupShareSheet(
            book = store.groups,
            chatSession = snapshot.chatSession,
            messageId = target.id,
            initialText = target.text,
            connected = live,
            onDismiss = { shareTarget = null },
            onShared = { msg ->
                shareTarget = null
                store.setNotice(ai.sovra.remote.data.Notice(ai.sovra.remote.data.Tone.Success, msg))
            },
        )
    }
    val cards = approvalCards(state.chatUpdate.approvals)
    var showExpired by remember(snapshot.chatSession) { mutableStateOf(false) }
    val expired = cards.count { it.id.startsWith("renew:") }
    val area = remember(snapshot) { conversationArea(snapshot) }
    val research = remember(chat.messages) {
        chat.messages.mapNotNull { entry ->
            entry.activityCards.firstOrNull { it.isResearch }?.let { entry.id to it }
        }.toMap()
    }
    val reports = remember(chat.messages) {
        chat.messages.mapIndexedNotNull { index, entry ->
            if (entry.fromYou || entry.text.isBlank()) null else entry.id.researchBoardId()?.let { it to index }
        }.toMap()
    }
    var details by rememberSaveable(draftKey) { mutableStateOf<String?>(null) }
    var sources by rememberSaveable(draftKey) { mutableStateOf(false) }
    fun showResearch(id: String, showSources: Boolean) {
        details = id
        sources = showSources
    }
    details?.let { id ->
        research[id]?.let { card -> ResearchDetails(card, sources) { details = null } }
    }
    val scope = rememberCoroutineScope()
    fun readReport(index: Int) {
        scope.launch { follow.readFrom(index + if (area != null && chat.earlier) 1 else 0) }
    }
    val composer = remember(snapshot) { findComposer(snapshot) }
    val stop = remember(snapshot) { findStop(snapshot) }
    val notice = remember(snapshot) { skillNotice(snapshot) }

    // Bare names must work before the first visit to Skills. Automatic reads must
    // never open the desktop's legacy slash menu, which writes to its composer.
    LaunchedEffect(live) {
        if (live && skills == null) skillsFailed = !store.refreshSkillMenu(recordsOnly = true)
    }

    fun showHelp(name: String) {
        helpName = name
        asked = false
        focusManager.clearFocus()
    }

    fun chooseSkill(name: String, consumeQuery: Boolean = false) {
        if (consumeQuery) draft = ""
        skillName = null
        showHelp(name)
    }

    LaunchedEffect(chosen) {
        val next = chosen ?: return@LaunchedEffect
        chooseSkill(next.name)
        onChosenUsed()
    }

    var replacing by remember { mutableStateOf<NextDraft?>(null) }
    // The last beginning that was put in the box. While it is still untouched another may take its place.
    var begun by rememberSaveable(draftKey) { mutableStateOf<String?>(null) }
    fun fill(next: NextDraft) {
        draft = next.text
        begun = next.text
        if (!next.keepsSkill) skillName = null
        helpName = null
        runCatching { focus.requestFocus() }
    }
    /**
     * Begins a message for the person and sends nothing. What they typed is never replaced
     * without asking, and a skill they picked stays picked.
     */
    fun begin(text: String) {
        val next = NextDraft(text, keepsSkill = true)
        when (beginning(draft, begun, text)) {
            Beginning.Fill -> fill(next)
            Beginning.Ask -> replacing = next
            Beginning.Stays -> Unit
        }
    }
    LaunchedEffect(beginWith) {
        begin(beginWith ?: return@LaunchedEffect)
        onBeginWithUsed()
    }
    LaunchedEffect(stagedDraft) {
        val staged = stagedDraft ?: return@LaunchedEffect
        if (draft.isEmpty()) {
            draft = staged
            runCatching { focus.requestFocus() }
        } else {
            replacing = NextDraft(staged, keepsSkill = false)
        }
        onStagedDraftUsed()
    }
    replacing?.let { next ->
        AlertDialog(
            onDismissRequest = { replacing = null },
            containerColor = p.surface,
            title = { SText("Replace your draft?", style = Type.sectionTitle) },
            text = { SText("Your message box already has a draft. Replace it with this starter?") },
            dismissButton = { SButton("Keep my draft", { replacing = null }) },
            confirmButton = {
                SButton("Use this draft", {
                    fill(next)
                    replacing = null
                }, variant = ButtonVariant.Primary)
            },
        )
    }

    val models = remember(snapshot) { chatModelChoices(snapshot.elements) }
    if (models?.open == true) {
        SideEffect { top?.empty = false }
        ChatModelPicker(store, models, !live || state.working)
        return
    }
    // Without a model no hint could be followed: the way to one is shown in their place.
    val noModel = models?.current == NO_CHAT_MODEL
    val openModels: (() -> Unit)? = models?.opener?.let { opener -> { store.launch { store.perform { pressInCode(it, opener.ref()) } } } }

    // The sent bubble stays until the computer shows a newer view.
    LaunchedEffect(state.updatedAt, pending) {
        val done = pending?.doneAt ?: return@LaunchedEffect
        if (state.updatedAt > done) pending = null
    }

    val query = if (skillName == null && helpName == null) slashQuery(draft) else null
    LaunchedEffect(query != null, live) {
        if (query == null || !live) return@LaunchedEffect
        while (true) {
            skillsFailed = !store.refreshSkillMenu()
            kotlinx.coroutines.delay(10_000)
        }
    }
    val suggestions = if (query != null && skills != null) matchSkills(skills, query) else emptyList()

    var attaching by remember { mutableStateOf(false) }
    var inputNotice by remember { mutableStateOf<String?>(null) }
    val controls = snapshot.elements.filter { it.visible && it.composerAction != null && it.kind == ElementKind.Action }
    val hasFiles = controls.any { it.composerAction == "remove" }
    val sendControl = controls.firstOrNull { it.composerAction == "send" && it.disabled != true }
    var photoAwaitingModel by remember { mutableStateOf<String?>(null) }
    val pictureModel = controls.firstOrNull { it.composerAction == "picture_model" && it.disabled != true }
    fun press(item: UiElement) {
        store.launch {
            if (item.composerAction == "picture_model") {
                val chatId = snapshot.chatSession ?: return@launch
                onSkillSent()
                if (store.act(Intent.ChoosePictureModel(chatId))) onOpenedPage("Understand pictures")
            } else store.act(Intent.Click(item.ref()))
        }
    }
    LaunchedEffect(photoAwaitingModel, pictureModel, snapshot.chatSession, sendControl, live, state.working) {
        val chatId = photoAwaitingModel ?: return@LaunchedEffect
        if (chatId != snapshot.chatSession || !live || (hasFiles && sendControl != null && pictureModel == null)) {
            photoAwaitingModel = null
        } else if (pictureModel != null && !state.working) {
            photoAwaitingModel = null
            press(pictureModel)
        }
    }
    val message = if (current != null) "/${current.name}${if (draft.isNotBlank()) " ${draft.trim()}" else ""}" else draft
    // Only treat bare input in the composer as a help lookup; an armed chip with no extra text
    // lets the user press Send to actually run the command (e.g. "Open Groups").
    val helpRequest = remember(draft, current, skills) {
        if (current != null) null else skillHelpName(draft, skills.orEmpty())
    }
    // "/web-search" typed out in full counts as choosing it; "/" or an unknown name does not send.
    val typedSkill = query?.let { q -> skills?.firstOrNull { it.name == q.lowercase() || q.lowercase() in it.aliases } }
    val ready = when {
        helpName != null && skillName == null -> false
        helpRequest != null -> true
        skillName != null && current == null -> false
        current != null -> !current.needsText() || draft.isNotBlank()
        // It can be the name of a workflow, which is not among the skills. The computer knows, and says so if not.
        query != null -> typedSkill != null || (query.isNotEmpty() && (skills == null || onWorkflows != null))
        else -> draft.isNotBlank() || (hasFiles && sendControl != null)
    }
    val available = live && !state.working && pending == null && !attaching && snapshot.attachmentNotice == null
    val canSend = available && ready
    // Page shortcuts use the desktop chat box. Only Send may include the pending files.
    val canRunCommand = available && !hasFiles

    /** `/workflows` alone opens the phone's own list, not the page on the computer. */
    fun showedWorkflows(text: String): Boolean {
        val show = onWorkflows?.takeIf { asksForWorkflows(text, skills.orEmpty()) } ?: return false
        skillName = null
        helpName = null
        focusManager.clearFocus()
        show()
        return true
    }

    /** A `/` command took the computer to one of its pages. For a workflow that was run by its name the phone has its own. */
    fun showedPage(command: String) {
        val name = command.removePrefix("/").substringBefore(' ').lowercase()
        val skill = state.skills?.firstOrNull { it.name == name }
        if (skill == null && onWorkflows != null && store.state.value.snapshot?.activeTab == "Workflows") onWorkflows()
        else onOpenedPage(skill?.title ?: name.replaceFirstChar { it.uppercase() })
    }

    fun runCommand(command: String, inChat: String? = null) {
        if (!canRunCommand) return
        val text = command.trim()
        if (text.isEmpty() || showedWorkflows(text)) return
        val previousHelp = helpName
        val previousSkill = skillName
        pending = Pending(text, null)
        follow.resume()
        asked = text.startsWith("/")
        if (asked) onSkillSent()
        if (previousSkill == previousHelp) skillName = null
        helpName = null
        store.launch {
            if (store.send(text, attachmentChat = null, inChat = inChat, projectChat = projectChat)) {
                pending = Pending(text, System.currentTimeMillis())
                if (text.startsWith("/")) {
                    store.refresh()
                    val after = store.state.value.snapshot
                    if (after != null && findComposer(after) == null) {
                        pending = null
                        showedPage(text)
                    }
                }
            } else {
                pending = null
                skillName = previousSkill
                helpName = previousHelp
            }
        }
    }

    fun askPlace(placeName: String) {
        if (!canRunCommand) return
        val text = placeName.trim()
        if (text.isEmpty()) return
        pending = Pending(text, null)
        follow.resume()
        store.launch {
            if (store.send(text, attachmentChat = null)) {
                pending = Pending(text, System.currentTimeMillis())
            } else {
                pending = null
            }
        }
    }

    fun send() {
        if (!canSend) return
        if (!hasFiles && showedWorkflows(message)) {
            draft = ""
            return
        }
        if (helpRequest != null) {
            // Discovery is read-only. Only a deliberate choice arms a skill for Send.
            draft = ""
            skillName = null
            showHelp(helpRequest)
            return
        }
        if (typedSkill != null && typedSkill.needsText()) {
            // Ask for the missing words here instead of letting the computer refuse it.
            chooseSkill(typedSkill.name, consumeQuery = true)
            return
        }
        val attachmentChat = snapshot.chatSession.takeIf { hasFiles }
        val outgoing = message.ifBlank { "Please help me understand these files." }
        val text = outgoing.trim()
        request = snapshot.chatSession?.let { session ->
            FileRequest(session, text, chat.messages.flatMap { it.attachments }.map { it.id }.toSet())
        }
        val sentDraft = draft
        val sentSkill = skillName
        pending = Pending(text, null)
        // Your own message is always shown, wherever you were reading.
        follow.resume()
        asked = text.startsWith("/")
        if (asked) onSkillSent()
        // A project switch can change the active chat before the acknowledgement.
        // Keep the complete command editable, including any selected skill, so
        // the originating chat can also recover it after a tab change.
        val project = projectChat != null || isProjectChatRequest(text)
        draft = if (project) outgoing else ""
        skillName = null
        helpName = null
        store.launch {
            // What is to change about a plan is meant for the chat that has the plan, and for no other.
            val inChat = snapshot.chatSession.takeIf { outgoing.startsWith(CHANGE_THE_PLAN) }
            if (store.send(outgoing, attachmentChat, projectDraftKey = draftKey.takeIf { project }, inChat = inChat, projectChat = projectChat)) {
                if (project && draft == outgoing) draft = ""
                pending = Pending(text, System.currentTimeMillis())
                if (text.startsWith("/")) {
                    store.refresh()
                    val after = store.state.value.snapshot
                    if (after != null && findComposer(after) == null) {
                        pending = null
                        showedPage(text)
                    }
                }
            } else {
                pending = null
                request = null
                // Restore a skill chip only if doing so cannot replace a newer edit.
                if (!project || (sentSkill != null && draft == outgoing)) {
                    draft = sentDraft
                    skillName = sentSkill
                }
            }
        }
    }

    val unnamedChat by store.unnamedChat.collectAsState()
    val thisChat = snapshot.chatSession ?: unnamedChat
    val opening = composer == null && projectChat == null && cards.isEmpty() && research.isEmpty() && reports.isEmpty()
    val readsWhole = chat.messages.isEmpty() && cards.isEmpty() && area != null && readableText(snapshot, area).isNotEmpty()
    // While the skills list is open it is the focus; the welcome steps aside.
    val empty = helpName == null && !opening && !readsWhole && chat.messages.isEmpty() && pending == null && query == null && cards.isEmpty()
    val listed = helpName == null && !opening && !readsWhole && !empty
    val startOfList by remember(list) { derivedStateOf { !list.canScrollBackward } }
    // Read here and not only in the effect, which runs again only when something read here changes:
    // the buttons over the conversation leave as soon as it is scrolled, not with the next answer.
    val atTop = !listed || startOfList
    val begunChat = chat.messages.isNotEmpty() || pending != null || cards.isNotEmpty() || readsWhole
    SideEffect {
        top?.empty = empty && !noModel
        top?.begun = begunChat
        top?.atTop = atTop
    }

    val reloadOutputs = LocalReloadOutputs.current
    val cutOff = rememberCutOff(live, state.progress)
    // How much of the conversation's end the message box and what is with it stand over.
    val covered = remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val coveredRoom = remember(density) { { with(density) { covered.intValue.toDp() } } }
    val endRoom = remember(coveredRoom) { { coveredRoom() + Layout.glassGap } }
    val room = remember(topRoom, endRoom) { EndRoom(topRoom, endRoom) }
    // Where nothing floats above it, the list ends softly at its own edge, and rests just clear of that.
    val listTop = if (topRoom > 0.dp) topRoom else Space.hair + Layout.glassGap
    val listRoom = remember(listTop, endRoom) { EndRoom(listTop, endRoom) }
    // The list of skills is as tall as the room there is. It never goes under what floats above.
    OverTheEnd(covered, barRoom, runsOn, clearOf = if (query != null) topRoom else 0.dp, page = {
        PullToUpdate(
            onUpdate = {
                store.pullConversation()
                reloadOutputs?.invoke()
            },
            modifier = Modifier.fillMaxSize().underGlass(
                fadeTop = { if (topRoom > 0.dp) top?.fade() ?: 0.dp else if (listed) Space.hair else 0.dp },
                fadeBottom = coveredRoom,
            ),
            topRoom = topRoom,
        ) {
            val showing = helpName
            when {
                showing != null -> Box(Modifier.padding(room)) {
                    SkillHelpPanel(
                        store = store,
                        name = showing,
                        skills = skills,
                        failed = skillsFailed,
                        live = live,
                        canRunCommand = canRunCommand,
                        hasFiles = hasFiles,
                        canFill = draft.isBlank(),
                        onClose = { helpName = null; if (current == null) skillName = null },
                        onRetry = { store.launch { skillsFailed = !store.refreshSkillMenu(recordsOnly = true) } },
                        onOpenGroups = {
                            helpName = null
                            onOpenGroups()
                        },
                        onUseSkill = { selectedSkill ->
                            skillName = selectedSkill.name
                            if (draft.isBlank()) draft = ""
                            helpName = null
                            runCatching { focus.requestFocus() }
                        },
                        onRunCommand = { runCommand(it) },
                        onSelectCapability = { capabilityDraft ->
                            val selected = skillDraft(capabilityDraft, skills.orEmpty())
                            if (selected.text.isNotEmpty() && draft.isNotBlank()) return@SkillHelpPanel
                            skillName = selected.skill?.name
                            if (selected.text.isNotEmpty() || draft.isBlank()) draft = selected.text
                            helpName = null
                            runCatching { focus.requestFocus() }
                        },
                    )
                }
                opening -> Column(
                    Modifier.fillMaxSize().padding(room).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(color = p.ring)
                    VSpace(Space.small)
                    SText("Opening the chat…", tone = TextTone.Secondary)
                }
                readsWhole -> Box(Modifier.padding(room)) { ConversationText(snapshot, area, live && !state.working, onScroll) }
                empty && !noModel && cutOff -> OutOfReach(state.desktop?.name ?: "your computer", room)
                empty && !noModel -> {
                    // Only what the phone has read anyway. The computer is asked for nothing more.
                    val skillsOn = skills?.takeIf { state.skillsComplete }
                    val offered = remember(snapshot.photoInput, skillsOn) { hintsFor(snapshot.photoInput, skillsOn) }
                    var hint by remember(thisChat, offered) { mutableStateOf(store.hints.inChat(thisChat, offered)) }
                    // The same hint is back with the connection: nothing it could say can be done without the computer.
                    EmptyChat(
                        thisChat, hint, forYou, enabled = live, topRoom = topRoom, endRoom = endRoom, low = low,
                        onDraft = ::begin,
                        onNext = { hint = store.hints.next(thisChat, offered) },
                        onAnswer = onAnswer, onLater = onLater,
                    )
                }
                empty -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room).padding(horizontal = Space.small),
                    verticalArrangement = Arrangement.spacedBy(Space.medium, Alignment.CenterVertically),
                ) {
                    SText("What can Sovra do for you?", style = Type.pageTitle)
                    SText("Ask anything. Sovra works on your computer and the answer appears here.", tone = TextTone.Secondary)
                    val ideas = skills?.take(4).orEmpty()
                    if (ideas.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                            ideas.forEach { idea -> Chip(idea.title, enabled = live) { chooseSkill(idea.name) } }
                        }
                    }
                    SButton("See all skills", onBrowseSkills, variant = ButtonVariant.Ghost, compact = true)
                }
                else -> ClearOfWhatFloats(listTop, endRoom) {
                    LazyColumn(
                        Modifier.fillMaxSize().then(if (top != null) Modifier.nestedScroll(top) else Modifier).nestedScroll(follow),
                        state = list, contentPadding = listRoom, verticalArrangement = Arrangement.spacedBy(Space.medium),
                    ) {
                        if (area != null && chat.earlier) {
                            item {
                                SButton(
                                    "Show earlier messages", { onScroll(area, 8) }, Modifier.fillMaxWidth(),
                                    variant = ButtonVariant.Ghost, compact = true, enabled = live && !state.working,
                                )
                            }
                        }
                        items(chat.messages, key = { it.id }) { entry ->
                            val inlineAttachmentIds = remember(entry.mediaItems) {
                                entry.mediaItems.mapNotNull { item ->
                                    (item.source as? ChatMediaSource.Attachment)?.attachmentId ?: item.id
                                }.toSet()
                            }
                            val canShareWithGroup = entry.text.isNotBlank() &&
                                !entry.text.contains("sovra://remote-control?", ignoreCase = true)
                            if (entry.fromYou) Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(Space.small),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (entry.text.isNotEmpty()) Bubble(entry.text)
                                entry.mediaItems.forEach { media ->
                                    ChatMediaCard(
                                        store = store,
                                        deviceId = state.desktop?.address?.device,
                                        item = media,
                                        onExpand = { cached -> expandedMedia = media to cached },
                                    )
                                }
                                snapshot.chatSession?.let { session ->
                                    entry.attachments
                                        .filterNot { it.id in inlineAttachmentIds }
                                        .forEach { file -> AttachmentButton(store, session, file) }
                                }
                                if (canShareWithGroup) {
                                    SButton(
                                        "Share with Group…",
                                        { shareTarget = entry },
                                        variant = ButtonVariant.Ghost,
                                        compact = true,
                                        enabled = live,
                                        hint = "Share this message with a Sovra group",
                                    )
                                }
                            } else Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                                entry.speaker?.let { speaker ->
                                    val label = listOf(speaker.name, speaker.role).filter { it.isNotBlank() }.joinToString(" · ")
                                    SText(label, style = Type.caption, tone = TextTone.Secondary)
                                }
                                entry.activityCards.forEach { activity ->
                                    if (!activity.isResearch) ChatActivityCard(activity)
                                    else ResearchCard(
                                        activity = activity,
                                        chatSession = snapshot.chatSession,
                                        supportsResearch = state.supportsResearch,
                                        interactive = live && !state.working,
                                        store = store,
                                        openDetails = { showResearch(entry.id, it) },
                                        readReport = reports[entry.id]?.let { index -> { readReport(index) } },
                                    )
                                }
                                if (entry.places.isNotEmpty()) {
                                    PlacesMapCard(
                                        places = entry.places,
                                        canSend = canRunCommand,
                                        onAskPlace = ::askPlace,
                                    )
                                }
                                if (entry.text.isNotBlank()) {
                                    val boardId = entry.id.researchBoardId()
                                    if (boardId != null) SText("Research report", Modifier.semantics { heading() }, style = Type.sectionTitle)
                                    AssistantReply(entry.text, entry.speaker?.name ?: "Sovra")
                                    if (boardId != null) {
                                        reports[boardId]?.let { index ->
                                            SButton("Start of report", { readReport(index) }, Modifier.fillMaxWidth())
                                        }
                                        if (research[boardId]?.sources?.isNotEmpty() == true) {
                                            SButton("Sources", { showResearch(boardId, true) }, Modifier.fillMaxWidth())
                                        }
                                    }
                                }
                                entry.plans?.let { plans ->
                                    PlanCards(store, state.chatUpdateOf, plans, live, windowClosed = false, onOpenWorkflow, quiet = state.quiet != null && state.quiet == state.chatUpdateOf, onSay = { say: String -> runCommand(say, state.chatUpdateOf) }.takeIf { canRunCommand }, onChange = {
                                        // Begun for the person, who finishes it and sends it. What was typed before stays after it.
                                        if (!draft.startsWith(CHANGE_THE_PLAN)) draft = CHANGE_THE_PLAN + draft
                                        skillName = null
                                        helpName = null
                                        runCatching { focus.requestFocus() }
                                    })
                                }
                                entry.mediaItems.forEach { media ->
                                    ChatMediaCard(
                                        store = store,
                                        deviceId = state.desktop?.address?.device,
                                        item = media,
                                        onExpand = { cached -> expandedMedia = media to cached },
                                    )
                                }
                                snapshot.chatSession?.let { session ->
                                    entry.attachments
                                        .filterNot { it.id in inlineAttachmentIds }
                                        .forEach { file -> AttachmentButton(store, session, file) }
                                }
                                if (canShareWithGroup) {
                                    SButton(
                                        "Share with Group…",
                                        { shareTarget = entry },
                                        variant = ButtonVariant.Ghost,
                                        compact = true,
                                        enabled = live,
                                        hint = "Share this reply with a Sovra group",
                                    )
                                }
                            }
                        }
                        pending?.let { item { Bubble(it.text, sending = true) } }
                        if (expired > 0) item {
                            SButton(if (showExpired) "Hide expired drafts" else "Expired drafts ($expired)",
                                { showExpired = !showExpired }, Modifier.fillMaxWidth(), variant = ButtonVariant.Ghost)
                        }
                        state.wordsLeft?.takeIf { it.chat == snapshot.chatSession }?.let { left ->
                            item("words-left") {
                                WordsLeftCard(
                                    boxIsFree = draft.isBlank() && current == null,
                                    onPutBack = {
                                        val written = skillDraft(left.text, skills.orEmpty())
                                        skillName = written.skill?.name
                                        helpName = null
                                        draft = written.text
                                        store.endWordsLeft()
                                        runCatching { focus.requestFocus() }
                                    },
                                    onLeave = store::endWordsLeft,
                                )
                            }
                        }
                        items(cards.filter { showExpired || !it.id.startsWith("renew:") }, key = { "approval-" + it.id }) { card ->
                            ApprovalCard(card, live && !state.working, snapshot.chatSession, store)
                        }
                        item {
                            if (chat.working != null || stop != null || (pending != null && pending?.doneAt == null)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                                    CircularProgressIndicator(Modifier.size(16.dp), color = p.ring, strokeWidth = 2.dp)
                                    SText(
                                        if (pending != null && pending?.doneAt == null) "Sending to your computer…" else chat.working ?: "Sovra is thinking…",
                                        style = Type.caption, tone = TextTone.Secondary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }) {
        if (notice != null && asked) OverNote(explainNotice(notice), TextTone.Warning)

        if (query != null) {
            Surface(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 300.dp),
                shape = RoundedCornerShape(Radius.card),
                color = p.surfaceContainerLow,
            ) {
                when {
                    skills == null && skillsFailed -> Row(
                        Modifier.padding(horizontal = Space.medium, vertical = Space.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SText("Couldn’t get the skills from your computer.", Modifier.weight(1f), tone = TextTone.Secondary)
                        SButton("Try again", { skillsFailed = false; store.launch { skillsFailed = !store.fetchSkills(force = true) } }, compact = true, variant = ButtonVariant.Ghost)
                    }
                    skills == null -> Row(
                        Modifier.padding(Space.medium),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = p.ring, strokeWidth = 2.dp)
                        SText("Getting skills from your computer…", tone = TextTone.Secondary)
                    }
                    else -> Column(Modifier.verticalScroll(rememberScrollState())) {
                        if (skillsFailed) Box(Modifier.padding(Space.small)) {
                            SButton("Refresh skills", { store.launch { skillsFailed = !store.fetchSkills(force = true) } })
                        }
                        if (query.length >= 4 && "find-and-open".startsWith(query, ignoreCase = true) && skills.none { it.name == "find-and-open" }) {
                            SText(
                                "This computer doesn’t offer /find-and-open. Update Sovra on the computer or enable the skill there.",
                                Modifier.padding(Space.medium),
                                tone = TextTone.Warning,
                            )
                        } else if (suggestions.isEmpty()) SText(
                            "No skill matches “/$query”." + if (onWorkflows != null) " If one of your workflows has this name, press Send to run it." else "",
                            Modifier.padding(Space.medium),
                            tone = TextTone.Secondary,
                        )
                        suggestions.forEach { entry ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = Layout.control)
                                    .clickable(role = Role.Button, onClickLabel = "Use ${entry.title}") { chooseSkill(entry.name, consumeQuery = true) }
                                    .padding(horizontal = Space.medium, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                SText("/${entry.name} · ${entry.title}", style = Type.label)
                                if (entry.description.isNotEmpty()) SText(entry.description, style = Type.caption, tone = TextTone.Secondary, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        if (live && current == null && helpName == null && draft.startsWith("@") && '\n' !in draft) {
            var projects by remember(store) { mutableStateOf(emptyList<MeetingProject>()) }
            LaunchedEffect(store) { projects = store.projectNames() }
            val names = projectSuggestions(draft, projects)
            if (names.isNotEmpty()) Row(
                Modifier.overThePage(p).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                names.forEach { name ->
                    SButton("@$name", { draft = "@project $name: " }, compact = true, hint = "Ask in the project $name")
                }
            } else if (projects.any { draft == "@project ${it.name}: " }) {
                OverNote(TASK_EXAMPLE, TextTone.Secondary)
            }
        }

        if (models != null && noModel) ModelChoiceCard(store, models, CHAT_MODELS, busy = !live || state.working)

        (snapshot.attachmentNotice ?: inputNotice ?: if (attaching) "Adding photo…" else null)?.let { OverNote(it, TextTone.Warning) }
        pictureModel?.let { item ->
            SButton("Choose a picture model", { press(item) }, Modifier.fillMaxWidth().overThePage(p),
                variant = ButtonVariant.Primary, enabled = live && !state.working)
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Room for the model's name beside the words that are being written. It is always behind the bird.
            val namesModel = maxWidth >= 480.dp * LocalDensity.current.fontScale
            Column(
                Modifier
                    .fillMaxWidth()
                    .glass(RoundedCornerShape(Radius.bubble))
                    .padding(Space.snug),
                verticalArrangement = Arrangement.spacedBy(Space.compact),
            ) {
                val attached = controls.filter { it.composerAction in listOf("helpers", "thinking", "files", "remove") }
                if (attached.isNotEmpty()) Row(Modifier.clip(RoundedCornerShape(Radius.field)).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    attached.forEach { item ->
                        SButton(if (item.composerAction == "files") "Choose files on computer" else item.label.orEmpty(),
                            { press(item) }, compact = true, enabled = live && !state.working && item.disabled != true)
                    }
                }
                current?.let { chip ->
                    Row(Modifier.padding(start = Space.small, top = Space.compact), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                        Row(
                            Modifier
                                .weight(1f, fill = false)
                                .heightIn(min = Layout.control)
                                .clip(RoundedCornerShape(Radius.button))
                                .background(p.selection)
                                .clickable(role = Role.Button, onClickLabel = "Remove ${chip.title}") { skillName = null; helpName = null }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.snug),
                        ) {
                            SIcon(SovraIcons.Skills, null, tint = p.glassLink, size = 14.dp)
                            SText(chip.title, Modifier.weight(1f, fill = false), style = Type.label, maxLines = 2)
                            SIcon(SovraIcons.Close, null, tint = p.glassQuiet, size = 14.dp)
                        }
                        if (helpName == null) SButton("Help", { showHelp(chip.name) }, compact = true)
                    }
                }
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Space.hair)) {
                    ChatInputs(live && !state.working && !attaching, snapshot.chatSession.takeIf { snapshot.photoInput },
                        onPhoto = { chatId, jpeg ->
                            inputNotice = null
                            if (store.act(Intent.AttachPhoto(chatId, jpeg))) {
                                photoAwaitingModel = chatId
                                store.refresh()
                            }
                        },
                        onPreparing = { attaching = it },
                        onWords = { words -> draft += (if (draft.isBlank()) "" else " ") + words },
                        onNotice = { inputNotice = it },
                        onSkills = {
                            if (draft.isNotBlank() && query == null) onBrowseSkills() else {
                                skillName = null
                                helpName = null
                                draft = if (query == null) "/" else ""
                                focus.requestFocus()
                            }
                        },
                        onOptions = controls.firstOrNull { it.composerAction == "options" }?.let { item -> { press(item) } },
                    ) {
                        Box(Modifier.weight(1f).heightIn(min = Layout.control).padding(vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
                            val placeholder = current?.examplePlaceholder() ?: "Message Sovra"
                            if (draft.isEmpty()) SText(placeholder, style = Type.body.copy(color = p.glassQuiet), maxLines = 2)
                            // Inserting a project or capability draft leaves the cursor after the inserted words.
                            var typing by remember(draftKey) { mutableStateOf(TextFieldValue(draft, TextRange(draft.length))) }
                            val field = if (typing.text == draft) typing else TextFieldValue(draft, TextRange(draft.length))
                            // As many whole lines as fit in this height. The line above them is not cut in half at the end of a
                            // long draft. Large text grows less than its size says, and the line height grows with the text.
                            val line = with(LocalDensity.current) { Type.body.fontSize.toDp() } * (Type.body.lineHeight.value / Type.body.fontSize.value)
                            BasicTextField(
                                field, { typing = it; draft = it.text; helpName = null; if (current == null) skillName = null },
                                Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focus)
                                    .onPreviewKeyEvent { event ->
                                        if (helpRequest != null && event.key == Key.Enter && !event.isShiftPressed) {
                                            if (event.type == KeyEventType.KeyDown) send()
                                            true
                                        } else false
                                    }
                                    .semantics { contentDescription = "Message to Sovra" },
                                enabled = live,
                                keyboardOptions = if (helpRequest != null) KeyboardOptions(imeAction = ImeAction.Send) else KeyboardOptions.Default,
                                keyboardActions = KeyboardActions(onSend = { send() }),
                                textStyle = Type.body.copy(color = p.text),
                                cursorBrush = SolidColor(p.glassLink),
                                maxLines = (140.dp / line).toInt().coerceAtLeast(1),
                            )
                        }
                        if (namesModel && !noModel && openModels != null) models.current?.let { name ->
                            Box(
                                Modifier
                                    .heightIn(min = Layout.control)
                                    .widthIn(max = 200.dp)
                                    .clip(RoundedCornerShape(Radius.field))
                                    .clickable(enabled = live && !state.working, role = Role.Button, onClickLabel = "Change the model", onClick = openModels)
                                    .semantics { contentDescription = "AI model, $name" }
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) { SText(name, style = Type.caption.copy(color = p.glassQuiet), maxLines = 1) }
                        }
                    }
                    if (stop != null) {
                        IconAction(SovraIcons.Stop, "Stop what Sovra is doing", { store.launch { store.stop() } }, background = p.stopBackground, tint = p.primaryForeground)
                    } else {
                        IconAction(
                            SovraIcons.Send, "Send", { send() }, enabled = canSend,
                            background = if (canSend) p.sendReadyBackground else p.hover,
                            tint = if (canSend) p.sendReadyForeground else p.mutedText,
                        )
                    }
                }
            }
        }
    }
    expandedMedia?.let { (item, cached) ->
        FullScreenMediaViewer(
            store = store,
            deviceId = state.desktop?.address?.device,
            item = item,
            initialCached = cached,
            onClose = { expandedMedia = null },
        )
    }
}

@Composable
private fun ChatActivityCard(activity: ActivityCard) {
    GroupedSection(header = activity.title) {
        if (activity.status.isNotBlank()) {
            SText(
                activity.status,
                Modifier.padding(horizontal = Space.medium, vertical = 10.dp),
                style = Type.caption,
                tone = TextTone.Secondary,
            )
        }
        activity.rows.forEach { row ->
            Column(
                Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                SText(row.title, style = Type.label)
                val detail = listOf(row.state, row.detail).filter { it.isNotBlank() }.joinToString(" · ")
                if (detail.isNotBlank()) SText(detail, style = Type.caption, tone = TextTone.Secondary)
            }
        }
    }
}

/** The empty chat while the computer cannot be reached: what is wrong and what to do. How the tries go is said above it. */
@Composable
private fun OutOfReach(computer: String, room: PaddingValues) = Box(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room).padding(horizontal = Space.small),
    contentAlignment = Alignment.Center,
) {
    Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        SText(cannotReach(computer), Modifier.semantics { heading() }, style = Type.pageTitle)
        SText(CHAT_OUT_OF_REACH, tone = TextTone.Secondary)
        ConnectionChecks(connectionChecks(computer))
    }
}

/** The room that is free at the two ends of the conversation. It is read while laying out: a message box that grows does not compose the conversation again. */
private class EndRoom(private val above: Dp, private val below: () -> Dp) : PaddingValues {
    override fun calculateTopPadding() = above
    override fun calculateBottomPadding() = below()
    override fun calculateLeftPadding(layoutDirection: LayoutDirection) = 0.dp
    override fun calculateRightPadding(layoutDirection: LayoutDirection) = 0.dp
}

/**
 * The [page] over the whole height, and over its end the message box with what belongs to it.
 * The box is measured first, so the page knows in the same frame how much of its end is
 * [covered], also while a keyboard comes up or the box grows.
 *
 * @param clearOf the room at the top that the box leaves free. At most half of the height, so
 *   that something is left for the box itself where there is little.
 */
@Composable
private fun OverTheEnd(
    covered: MutableIntState, barRoom: () -> Int, runsOn: Dp, clearOf: Dp, page: @Composable () -> Unit, box: @Composable ColumnScope.() -> Unit,
) = Layout(
    contents = listOf(
        page,
        {
            // Read aloud after the conversation that it stands over.
            Column(Modifier.semantics { isTraversalGroup = true; traversalIndex = 1f }, Arrangement.spacedBy(Space.small), content = box)
        },
    ),
    modifier = Modifier.fillMaxSize(),
) { (pages, boxes), bounds ->
    val bar = barRoom().coerceIn(0, bounds.maxHeight)
    val beyond = runsOn.roundToPx()
    val free = bounds.maxHeight - bar
    val over = boxes.map { it.measure(Constraints(bounds.maxWidth, bounds.maxWidth, 0, free - clearOf.roundToPx().coerceAtMost(free / 2))) }
    val tall = over.sumOf { it.height }
    covered.intValue = beyond + bar + tall
    val under = pages.map { it.measure(Constraints.fixed(bounds.maxWidth, bounds.maxHeight + beyond)) }
    layout(bounds.maxWidth, bounds.maxHeight) {
        under.forEach { it.place(0, 0) }
        over.forEach { it.place(0, bounds.maxHeight - bar - tall) }
    }
}

/** Solid ground for what stands over the conversation beside the message box. Only the box itself is glass. */
private fun Modifier.overThePage(p: Palette) = clip(RoundedCornerShape(Radius.field)).background(p.surface).pointerInput(Unit) {}

/** A few words over the conversation, above the message box. */
@Composable
private fun OverNote(text: String, tone: TextTone) =
    SText(text, Modifier.overThePage(LocalPalette.current).padding(horizontal = Space.medium, vertical = 10.dp), style = Type.caption, tone = tone)

/**
 * What a keyboard goes to scrolls into view between what stands over the two ends of the
 * conversation, and not behind it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ClearOfWhatFloats(top: Dp, end: () -> Dp, list: @Composable () -> Unit) {
    val density = LocalDensity.current
    val spec = remember(density, top, end) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val up = offset - with(density) { top.toPx() }
                val down = offset + size - (containerSize - with(density) { end().toPx() })
                // In view, or too tall to be: it stays. Otherwise the shorter way.
                return if ((up >= 0) == (down <= 0)) 0f else if (kotlin.math.abs(up) < kotlin.math.abs(down)) up else down
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = list)
}

/** A small rounded suggestion. */
@Composable
private fun Chip(label: String, enabled: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.pill)
    Row(
        Modifier
            .heightIn(min = Layout.control)
            .clip(shape)
            .background(p.surfaceContainerHigh)
            .alpha(if (enabled) 1f else 0.5f)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Use $label", onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.snug),
    ) {
        SIcon(SovraIcons.Skills, null, tint = p.link, size = 16.dp)
        SText(label, style = Type.label)
    }
}

/**
 * The conversation for desktops that do not label messages: the readable text inside it,
 * with buttons to read earlier or later parts.
 */
@Composable
private fun ConversationText(snapshot: InspectResult, area: UiElement, enabled: Boolean, onScroll: (UiElement, Int) -> Unit) {
    val lines = remember(snapshot) { readableText(snapshot, area) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Column(Modifier.weight(1f).verticalScroll(rememberEndScroll()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            lines.forEach { SText(it.label ?: "") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            SButton("Earlier", { onScroll(area, 8) }, Modifier.weight(1f), compact = true, variant = ButtonVariant.Ghost, enabled = enabled)
            SButton("Later", { onScroll(area, -8) }, Modifier.weight(1f), compact = true, variant = ButtonVariant.Ghost, enabled = enabled)
        }
    }
}

@Composable
private fun ApprovalCard(card: ChatApproval, live: Boolean, chat: String?, store: RemoteStore) {
    val p = LocalPalette.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.card),
        color = p.warningGround,
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            SText(card.command, style = Type.label, modifier = Modifier.semantics { contentDescription = card.command })
            if (card.reason.isNotEmpty()) SText(card.reason, style = Type.caption, tone = TextTone.Secondary)
            card.choices.forEach { choice ->
                val variant = when (approvalVariant(choice.id)) {
                    "primary" -> ButtonVariant.Primary
                    "secondary" -> ButtonVariant.Secondary
                    else -> ButtonVariant.Ghost
                }
                SButton(
                    choice.label,
                    {
                        val chatId = chat ?: return@SButton
                        store.launch {
                            store.answerApproval(chatId, card.id, choice.id)
                            store.refresh()
                        }
                    },
                    Modifier.fillMaxWidth(),
                    variant = variant,
                    enabled = live,
                )
            }
        }
    }
}

internal const val WORDS_LEFT = "Your message is not in this chat. Its words are kept here."

/** Where a message would stand that the computer took and did not send. Its words never take the place of others. */
@Composable
private fun WordsLeftCard(boxIsFree: Boolean, onPutBack: () -> Unit, onLeave: () -> Unit) = Card(Modifier.fillMaxWidth()) {
    SText(WORDS_LEFT, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    ActButton(
        "Put them back in the message box", onPutBack, ButtonVariant.Primary, enabled = boxIsFree,
        reasons = listOf(if (boxIsFree) "Sends nothing. You can look at them first." else "Send or delete what is in the message box first."),
    )
    ActButton("I do not need them", onLeave, ButtonVariant.Ghost)
}

@Composable
private fun Bubble(text: String, sending: Boolean = false) {
    val p = LocalPalette.current
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Box(
            Modifier
                .widthIn(max = maxWidth * 0.82f)
                .alpha(if (sending) 0.6f else 1f)
                .clip(RoundedCornerShape(topStart = Radius.panel, topEnd = Radius.panel, bottomStart = Radius.panel, bottomEnd = Radius.tail))
                .background(p.userBubble)
                .semantics(mergeDescendants = true) { contentDescription = if (sending) "Sending: $text" else "You: $text" }
                .padding(horizontal = 18.dp, vertical = 12.dp),
        ) { SText(text) }
    }
}

/** Keep the filter and exit within reach while a long list scrolls independently. */
@Composable
private fun ChatModelPicker(store: RemoteStore, models: ModelChoices, busy: Boolean) {
    var query by rememberSaveable { mutableStateOf("") }
    var applied by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val focus = LocalFocusManager.current
    val remote = models.search != null
    // Older computers can only filter the names they have sent so far.
    val choices = if (remote) models.choices else models.choices.filter { it.label.contains(query.trim(), ignoreCase = true) }
    LaunchedEffect(if (remote) applied else query) { list.scrollToItem(0) }

    fun cancel() {
        if (!busy) store.launch { store.perform { cancelModelChange(it, CHAT_MODELS) } }
    }

    fun search() {
        focus.clearFocus()
        if (busy || !remote) return
        val text = query.trim()
        store.launch {
            if (store.perform { searchChatModels(it, text) }) applied = text
        }
    }

    BackHandler { cancel() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SText(CHAT_MODELS, Modifier.weight(1f).semantics { heading() }, style = Type.sectionTitle)
            SButton(CANCEL_MODEL_CHANGE, ::cancel, compact = true, variant = ButtonVariant.Ghost, enabled = !busy)
            PageBird()
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            SearchBox(
                query,
                { text ->
                    query = text
                    if (text.isEmpty() && applied.isNotEmpty()) search()
                },
                if (remote) "Search by model or provider" else "Search loaded models",
                Modifier.weight(1f),
                onSearch = ::search,
                enabled = !remote || !busy,
            )
            if (remote) SButton("Search", ::search, compact = true, enabled = !busy, says = "Search chat models")
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(0.dp)) {
            models.current?.let { current ->
                item {
                    SText("Current model: $current", Modifier.padding(bottom = Space.small), style = Type.caption, tone = TextTone.Secondary)
                }
            }
            if (busy) item { SText("Updating models…", Modifier.padding(bottom = Space.small), tone = TextTone.Secondary) }
            val message = models.empty ?: when {
                choices.isNotEmpty() || busy -> null
                !remote && query.isNotBlank() -> NO_MATCHING_MODELS
                else -> "Getting the choices from your computer…"
            }
            if (message != null) item { SText(message, Modifier.padding(vertical = Space.small)) }
            itemsIndexed(choices) { index, choice ->
                GroupedRow(
                    title = choice.label,
                    subtitle = if (choice.chosen) "In use" else null,
                    enabled = !busy && choice.element.disabled != true,
                    selected = choice.chosen,
                    position = groupPosition(index, choices.size),
                    hint = "Choose ${choice.label}",
                ) { store.launch { store.perform { chooseModel(it, CHAT_MODELS, choice.label) } } }
            }
            models.more?.let { more ->
                item {
                    SButton(SHOW_MORE_MODELS, { store.launch { store.perform { pressInCode(it, more.ref()) } } },
                        Modifier.fillMaxWidth().padding(top = Space.small), enabled = !busy)
                }
            }
        }
    }
}

internal enum class Beginning { Fill, Ask, Stays }

/** What the start of a sentence does to the message box. [begun] is the last one that was put there. */
internal fun beginning(draft: String, begun: String?, words: String): Beginning = when {
    draft.isBlank() || draft == begun -> Beginning.Fill
    draft == words -> Beginning.Stays
    else -> Beginning.Ask
}
