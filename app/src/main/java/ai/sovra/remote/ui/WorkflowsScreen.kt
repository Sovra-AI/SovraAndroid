/*
 * Workflows as native pages: the list, one workflow, its runs, one run live and one question.
 * On a tablet or an unfolded phone the list stays beside the page that is open. The pages
 * need nothing of Sovra's window, so they work the same while it is closed; only describing a
 * task in chat waits for it.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.PressState
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.data.WorkflowPlace
import ai.sovra.remote.data.WorkflowsState
import ai.sovra.remote.protocol.UPDATE_FOR_WORKFLOWS
import ai.sovra.remote.protocol.WorkflowRequest
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

/** The list beside an open page: as wide as it can be while the page keeps a phone's width. */
internal val WORKFLOW_LIST_WIDTH = 300.dp
private val NARROWEST_LIST = 200.dp
private val PAGE_BESIDE_LIST = 320.dp

/** How wide the list is beside the open page, or null when there is no room for both. */
internal fun listBeside(available: Dp, fontScale: Float): Dp? {
    val list = (available - PAGE_BESIDE_LIST - Space.small * 2 - 1.dp).coerceAtMost(WORKFLOW_LIST_WIDTH)
    return list.takeIf { it >= NARROWEST_LIST * fontScale.coerceIn(1f, 1.4f) }
}

/**
 * @param places the pages opened one from another, the list first; kept by the caller, so they
 * outlive a reconnect, a turn of the phone and the app being put away.
 * @param away why the buttons wait while the computer does not answer; null while it does.
 * @param onDescribe opens Chat to describe a task; null while Sovra's window is closed.
 */
@Composable
internal fun WorkflowsScreen(
    store: RemoteStore, places: List<WorkflowPlace>, onPlaces: (List<WorkflowPlace>) -> Unit,
    live: Boolean, away: String?, onDescribe: (() -> Unit)?, onBack: () -> Unit,
) {
    val connection by store.state.collectAsState()
    val state by store.workflows.state.collectAsState()
    val offered = connection.offersWorkflows
    if (offered != true) return Column(Modifier.fillMaxSize()) {
        BackHandler(onBack = onBack)
        PageTop("Workflows", "Back", onBack)
        if (offered == false) Quiet(UPDATE_FOR_WORKFLOWS, icon = SovraIcons.Computer) else Quiet(away ?: "Looking for your workflows…", busy = away == null)
    }
    val top = places.last()
    BackHandler { if (places.size > 1) onPlaces(places.dropLast(1)) else onBack() }
    val pages = rememberSaveableStateHolder()
    val go: (WorkflowPlace) -> Unit = { onPlaces(placesAfter(places, it)) }
    val toList: () -> Unit = { onPlaces(listOf(WorkflowPlace.All)) }
    val acts = WorkflowActs(live, store::pressWorkflow, store::tryWorkflowAgain, store.workflows::dismiss, onDescribe)
    FollowPresses(state, top, onRun = { subject, run -> store.workflows.dismiss(subject); go(WorkflowPlace.Run(run)) }, onGone = toList)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Two panes only when there is something to choose: an empty list has the whole width.
        val choices = top != WorkflowPlace.All || state.list.value?.workflows?.items?.isNotEmpty() == true
        val beside = listBeside(maxWidth, LocalDensity.current.fontScale).takeIf { choices }
        val shown = if (beside != null) listOf(WorkflowPlace.All, top).distinct() else listOf(top)
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(store, shown, live) {
            // Only what is on screen, only while the app is, and only while the computer answers.
            if (live) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { store.watchWorkflows(shown) }
        }
        val page: @Composable (WorkflowPlace) -> Unit = { place ->
            pages.SaveableStateProvider(place.save()) {
                when (place) {
                    WorkflowPlace.All -> WorkflowListPage(
                        state, acts, openId = (places.firstOrNull { it is WorkflowPlace.One } as? WorkflowPlace.One)?.id.takeIf { beside != null },
                        // From the list, another workflow takes the place of the one that was open.
                        onOpen = { onPlaces(listOf(WorkflowPlace.All, WorkflowPlace.One(it))) }, onQuestions = {
                            // Every visit from here is an arrival: a question that is the only one opens by itself again.
                            store.workflows.forgetQuestions()
                            pages.removeState(WorkflowPlace.Questions.save())
                            onPlaces(listOf(WorkflowPlace.All, WorkflowPlace.Questions))
                        },
                    )
                    WorkflowPlace.Questions -> WorkflowQuestionsPage(state, onOnly = { onPlaces(listOf(WorkflowPlace.All, WorkflowPlace.Question(it))) }) { go(WorkflowPlace.Question(it)) }
                    is WorkflowPlace.One -> WorkflowPage(
                        place.id, state, acts, alone = beside == null, onRun = { go(WorkflowPlace.Run(it)) }, onRuns = { go(WorkflowPlace.Runs(place.id)) },
                        onQuestion = { go(WorkflowPlace.Question(it)) }, onBackToList = toList,
                    )
                    is WorkflowPlace.Runs -> WorkflowRunsPage(place.id, state, live, onRun = { go(WorkflowPlace.Run(it)) }, onOlder = { store.launch { store.olderRuns(place.id) } }, onBackToList = toList)
                    is WorkflowPlace.Run -> WorkflowRunPage(place.run, state, acts, onWorkflow = { go(WorkflowPlace.One(it)) }, onQuestion = { go(WorkflowPlace.Question(it)) }, onBackToList = toList)
                    is WorkflowPlace.Question -> WorkflowQuestionPage(place.question, state, acts, onRun = { go(WorkflowPlace.Run(it)) }, onBackToList = toList)
                }
            }
        }
        if (beside != null) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            Column(Modifier.width(beside).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                PageTop("Workflows", "Back", onBack)
                away?.let { NoticeBanner(Tone.Warning, it) }
                Box(Modifier.weight(1f).fillMaxWidth()) { page(WorkflowPlace.All) }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(LocalPalette.current.border))
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                if (top == WorkflowPlace.All) Quiet(CHOOSE_A_WORKFLOW, icon = SovraIcons.Workflow)
                else {
                    // The bird stands on the list beside this.
                    CompositionLocalProvider(LocalBird provides null) { PageTop(titleOf(top, state), "Back", { onPlaces(places.dropLast(1)) }) }
                    Box(Modifier.weight(1f).fillMaxWidth()) { page(top) }
                }
            }
        } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            PageTop(titleOf(top, state), "Back", { if (places.size > 1) onPlaces(places.dropLast(1)) else onBack() })
            away?.let { NoticeBanner(Tone.Warning, it) }
            Box(Modifier.weight(1f).fillMaxWidth()) { page(top) }
        }
    }
}

private fun titleOf(place: WorkflowPlace, state: WorkflowsState): String = when (place) {
    WorkflowPlace.All -> "Workflows"
    WorkflowPlace.Questions -> "Questions for you"
    is WorkflowPlace.One -> "Workflow"
    is WorkflowPlace.Runs -> "Runs and tries"
    is WorkflowPlace.Run -> if (state.run[place.run]?.value?.simulated == true) "A try" else "A run"
    is WorkflowPlace.Question -> if (state.question[place.question]?.value?.didNotWork == true) "A step did not work" else "A question for you"
}

/**
 * Where a press leads by itself, only on the page it was pressed on: a run or a try that has
 * started is watched, and something that is gone goes back to the list, which says why.
 */
@Composable
private fun FollowPresses(state: WorkflowsState, top: WorkflowPlace, onRun: (String, String) -> Unit, onGone: () -> Unit) {
    val subjects = when (top) {
        is WorkflowPlace.One -> listOf(WorkflowRequest.workflowSubject(top.id), WorkflowRequest.offSubject(top.id))
        is WorkflowPlace.Run -> listOf(WorkflowRequest.stopSubject(top.run))
        is WorkflowPlace.Question -> listOf(WorkflowRequest.questionSubject(top.question))
        else -> emptyList()
    }
    val started = subjects.firstNotNullOfOrNull { subject ->
        val pressed = state.presses[subject]?.takeIf { it.request is WorkflowRequest.Run || it.request is WorkflowRequest.Try }
        (pressed?.state as? PressState.Done)?.outcome?.run?.let { subject to it }
    }
    // What started after the person had left this page is told on it when they come back. It
    // does not pull them away to a run that may be long over.
    val before = remember(top) { started }
    LaunchedEffect(started) { if (started != null && started != before) onRun(started.first, started.second) }
    val gone = subjects.any { (state.presses[it]?.state as? PressState.Refused)?.outcome?.kind == "gone" }
    LaunchedEffect(gone) { if (gone) onGone() }
}
