/*
 * What waits above the message box: the goal the session works toward, the question whether new
 * words join it, and messages that go in later. Quiet rows on one ground.
 */
@file:OptIn(ExperimentalLayoutApi::class)

package ai.sovra.remote.ui

import ai.sovra.remote.protocol.CodeGoal
import ai.sovra.remote.protocol.CodeGoalChoice
import ai.sovra.remote.protocol.CodeQueuedMessage
import ai.sovra.remote.protocol.GOAL_CHOICE
import ai.sovra.remote.protocol.GoalState
import ai.sovra.remote.protocol.QueuedDelivery
import ai.sovra.remote.protocol.UiElement
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * @param limit how tall it may be before it scrolls, so that the message box stays in sight.
 * @param oneLine the room belongs to what needs an OK: they only say that they are there.
 */
@Composable
internal fun GoalAndWaiting(goal: CodeGoal?, choice: CodeGoalChoice?, queued: List<CodeQueuedMessage>, limit: Dp, oneLine: Boolean, enabled: Boolean, press: (UiElement) -> Unit) {
    if (goal == null && choice == null && queued.isEmpty()) return
    val scroll = rememberScrollState()
    val ground = LocalPalette.current.surface
    if (oneLine) return Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(Radius.card), color = ground) {
        val messages = if (queued.isEmpty()) null else if (queued.size == 1) "1 message waits" else "${queued.size} messages wait"
        SText(
            listOfNotNull(if (choice != null) GOAL_CHOICE else goal?.status, messages).joinToString(" · "),
            Modifier.heightIn(max = limit).padding(horizontal = 14.dp, vertical = Space.compact), style = Type.caption, tone = TextTone.Secondary, maxLines = 1,
        )
    }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(Radius.card), color = ground) {
        Column(Modifier.heightIn(max = limit).softEnds(scroll, ground).verticalScroll(scroll).padding(vertical = Space.snug)) {
            if (choice != null) GoalChoiceRow(choice, enabled, press) else if (goal != null) GoalRow(goal, enabled, press)
            queued.forEach { QueuedRow(it, enabled, press) }
        }
    }
}

/** The words, and under them what can be done about them. */
@Composable
private fun WaitingRow(words: @Composable ColumnScope.() -> Unit, buttons: @Composable FlowRowScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = Space.snug), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        words()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.compact), content = buttons)
    }

/** The goal in the computer's words, with a picture in the tone of its state. Also in More. */
@Composable
internal fun GoalWords(goal: CodeGoal) {
    val p = LocalPalette.current
    val tint = when (goal.state) {
        GoalState.Active -> p.link
        GoalState.Paused -> p.warning
        GoalState.Met -> p.success
    }
    Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
        Box(Modifier.padding(top = 3.dp)) { SIcon(if (goal.state == GoalState.Paused) SovraIcons.Pause else SovraIcons.Check, null, tint = tint, size = Space.medium) }
        SText(goal.status, Modifier.weight(1f), maxLines = 3)
    }
}

/** What the goal's state allows. */
@Composable
internal fun GoalButtons(goal: CodeGoal, enabled: Boolean, press: (UiElement) -> Unit) {
    goal.pause?.let { SButton("Pause", { press(it) }, compact = true, pill = true, enabled = enabled, hint = "It stops working toward the goal until you resume it", says = "Pause goal") }
    goal.resume?.let { SButton("Resume", { press(it) }, variant = ButtonVariant.Primary, compact = true, pill = true, enabled = enabled, hint = "It carries on toward the goal", says = "Resume goal") }
    goal.details?.let { SButton("Details", { press(it) }, variant = ButtonVariant.Ghost, compact = true, enabled = enabled, says = "Show goal details") }
    goal.clear?.let { SButton("Clear", { press(it) }, variant = ButtonVariant.Ghost, compact = true, enabled = enabled, hint = "It no longer works toward this goal. What it has done stays", says = "Clear goal") }
}

@Composable
private fun GoalRow(goal: CodeGoal, enabled: Boolean, press: (UiElement) -> Unit) = WaitingRow({ GoalWords(goal) }) { GoalButtons(goal, enabled, press) }

/** Words given to a session that already has a goal: join that goal, or start apart. */
@Composable
private fun GoalChoiceRow(choice: CodeGoalChoice, enabled: Boolean, press: (UiElement) -> Unit) = WaitingRow({
    SText(GOAL_CHOICE, Modifier.semantics { heading() }, style = Type.label, tone = TextTone.Warning)
    choice.words?.let { SText(it, maxLines = 6) }
}) {
    SButton("Add to its current goal", { press(choice.add) }, variant = ButtonVariant.Primary, compact = true, pill = true, enabled = enabled, hint = "It goes on with its goal, now including these words")
    choice.separate?.let { SButton("Start it as a separate goal", { press(it) }, compact = true, pill = true, enabled = enabled, hint = "A new session starts on this project. This session keeps its goal.") }
    choice.cancel?.let { SButton("Cancel", { press(it) }, variant = ButtonVariant.Ghost, compact = true, enabled = enabled, hint = "Keeps the words in the box on your computer", says = "Cancel and keep the words in the box") }
}

/** A message typed while the helper works, and when it goes in. */
@Composable
private fun QueuedRow(message: CodeQueuedMessage, enabled: Boolean, press: (UiElement) -> Unit) {
    val (says, tone) = when (message.delivery) {
        QueuedDelivery.NextStep -> "Next step" to TextTone.Link
        QueuedDelivery.WhenDone -> "When done" to TextTone.Secondary
        QueuedDelivery.Held -> "Held" to TextTone.Warning
    }
    WaitingRow({
        SText(says, style = Type.caption.copy(fontWeight = FontWeight.SemiBold), tone = tone)
        SText(message.text, maxLines = 2)
    }) {
        message.sendNow?.let {
            SButton("Send now", { press(it) }, variant = ButtonVariant.Primary, compact = true, pill = true, enabled = enabled && it.disabled != true, says = "Send now: ${message.text}")
        }
        message.remove?.let {
            SButton("Remove", { press(it) }, variant = ButtonVariant.Ghost, compact = true, enabled = enabled && it.disabled != true, says = "Remove queued message: ${message.text}")
        }
    }
}
