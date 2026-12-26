/*
 * The plan Sovra's helper made for a workflow, on its message in the chat. Only **Build it**
 * here, or the button on the computer, approves it: nothing written in the chat does.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.PressState
import ai.sovra.remote.data.Pressed
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.AssumptionAs
import ai.sovra.remote.protocol.MAX_ASSUMPTION
import ai.sovra.remote.protocol.Quoted
import ai.sovra.remote.protocol.WorkflowPlan
import ai.sovra.remote.protocol.WorkflowRequest
import ai.sovra.remote.protocol.assumptionProblem
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * The plans on one message.
 *
 * @param writing Sovra's helper is writing in this chat.
 * @param onChange begins a message to change the plan; null where no message can be sent.
 * @param onSay sends an ordinary message in this chat; null where none can be sent.
 */
@Composable
internal fun PlanCards(
    store: RemoteStore, chat: String?, plans: ai.sovra.remote.protocol.Rows<WorkflowPlan>, live: Boolean, windowClosed: Boolean,
    onOpenWorkflow: (String) -> Unit, writing: Boolean = false, onChange: (() -> Unit)? = null, onSay: ((String) -> Unit)? = null,
) {
    val state by store.workflows.state.collectAsState()
    plans.items.forEach { plan ->
        val subject = WorkflowRequest.planSubject(plan.plan)
        PlanCard(
            plan, state.presses[subject], live && chat != null, windowClosed,
            onBuild = { store.pressWorkflow(WorkflowRequest.ApprovePlan(chat!!, plan.plan, it)) },
            onNotNow = { store.pressWorkflow(WorkflowRequest.DeclinePlan(chat!!, plan.plan)) },
            onChange = onChange, onOpenWorkflow = onOpenWorkflow, onward = planMessage(plan, writing), onSay = onSay,
            onAgain = { store.tryWorkflowAgain(subject) }, onDismiss = { store.workflows.dismiss(subject) },
        )
    }
    MoreOnComputer(plans.unreadable)
}

@Composable
internal fun PlanCard(
    plan: WorkflowPlan, pressed: Pressed?, live: Boolean, windowClosed: Boolean,
    onBuild: (List<AssumptionAs>) -> Unit, onNotNow: () -> Unit, onChange: (() -> Unit)?, onOpenWorkflow: (String) -> Unit,
    onAgain: () -> Unit, onDismiss: () -> Unit, onward: Pair<String, String>? = null, onSay: ((String) -> Unit)? = null,
) = Card(Modifier.fillMaxWidth()) {
    SText("Here is the plan", Modifier.semantics { heading() }, style = Type.sectionTitle)
    plan.lines.items.forEachIndexed { at, line ->
        Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            SText("${at + 1}.", Modifier.widthIn(min = 20.dp), style = Type.label, tone = TextTone.Secondary)
            QuotedWords(line, "Line ${at + 1} of the plan", Modifier.weight(1f))
        }
    }
    MoreOnComputer(plan.lines.unreadable)
    val busy = pressed?.state == PressState.Sending || pressed?.state is PressState.NoAnswer
    val made = plan.assumptions.items.mapIndexed { at, assumption -> assumption to assumptionEdit(plan, at) }
    if (!plan.assumptions.isEmpty) Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SText("What I assumed", Modifier.semantics { heading() }, style = Type.label)
        made.forEachIndexed { at, (assumption, edit) -> Assumption(at + 1, assumption, edit.value, plan.canAnswer, live && !busy) { edit.value = it } }
        MoreOnComputer(plan.assumptions.unreadable)
    }
    SText(plan.standing.text, style = Type.caption, tone = TextTone.Secondary)
    PressNote(pressed, live, onAgain, onDismiss)
    if (plan.canAnswer) {
        val entries = made.map { (assumption, edit) -> assumptionAs(assumption, edit.value) }
        val problem = when {
            windowClosed -> OPEN_SOVRA_TO_BUILD
            !plan.whole -> "This phone cannot show all of this plan, so it can only be built on your computer. You can still change it or say Not now here."
            else -> assumptionsProblem(entries)
        }
        ActButton("Build it", { onBuild(entries) }, ButtonVariant.Primary, live && !busy && problem == null, listOfNotNull(problem))
        if (onChange != null) ActButton("Change the plan", onChange, enabled = live && !busy && !windowClosed)
        ActButton("Not now", onNotNow, ButtonVariant.Ghost, enabled = live && !busy)
    }
    // It stopped on its way. An ordinary message in this chat brings it on, so it needs the window.
    onward?.let { (label, message) ->
        ActButton(label, { onSay?.invoke(message) }, ButtonVariant.Primary, enabled = live && onSay != null, reasons = if (windowClosed) listOf("Open Sovra on your computer for this.") else emptyList())
    }
    plan.workflow?.let { workflow ->
        SButton("Open the workflow", { onOpenWorkflow(workflow) }, Modifier.fillMaxWidth().heightIn(min = Layout.touch), variant = ButtonVariant.Primary)
    }
}

/** What the person made of one assumption, kept with the card through scrolling, a turn of the phone and a restart. */
private class AssumptionState(private val text: androidx.compose.runtime.MutableState<String?>, private val out: androidx.compose.runtime.MutableState<Boolean>) {
    var value: AssumptionEdit
        get() = AssumptionEdit(text.value, out.value)
        set(edit) {
            text.value = edit.text
            out.value = edit.out
        }
}

@Composable
private fun assumptionEdit(plan: WorkflowPlan, at: Int) = AssumptionState(
    rememberSaveable(plan.plan, at) { mutableStateOf(null) }, rememberSaveable(plan.plan, at) { mutableStateOf(false) },
)

@Composable
private fun Assumption(number: Int, assumption: Quoted, edit: AssumptionEdit, canAnswer: Boolean, enabled: Boolean, onEdit: (AssumptionEdit) -> Unit) {
    val writing = edit.text != null && !edit.out
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        if (writing) TypeHere(edit.text.orEmpty(), { onEdit(edit.copy(text = it.replace('\n', ' '))) }, "Assumption $number", enabled, problem = assumptionProblem(edit.text.orEmpty()), lines = 4)
        else QuotedWords(assumption, "Assumption $number")
        if (edit.out) StateWordView(StateWord("Taken out", TextTone.Warning, WorkflowSign.Passed), style = Type.label)
        else if (writing && assumptionAs(assumption, edit) is AssumptionAs.Changed) StateWordView(StateWord("Changed by you", TextTone.Link, WorkflowSign.Edit), style = Type.label)
        if (!canAnswer) return@Column
        if (edit.out || writing) SButton(
            if (edit.out) "Put it back" else "Leave it as it was", { onEdit(AssumptionEdit()) }, Modifier.fillMaxWidth().heightIn(min = Layout.touch), enabled = enabled,
            says = if (edit.out) "Put back assumption $number" else "Leave assumption $number as it was",
        ) else SameSize(
            // Text that arrived shortened cannot be edited here without losing the rest of it.
            { SButton("Change", { onEdit(AssumptionEdit(text = assumption.text.take(MAX_ASSUMPTION))) }, it, enabled = enabled && !assumption.cut, says = "Change assumption $number") },
            { SButton("Take out", { onEdit(AssumptionEdit(out = true)) }, it, enabled = enabled, says = "Take out assumption $number") },
        )
    }
}
