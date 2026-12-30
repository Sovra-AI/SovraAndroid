/*
 * What stands at the top of Code: on a phone one floating row with the bird, the open project and
 * a button for everything in it, over the conversation as in Chat (`ChatTop.kt`); in a wide window
 * the project's name and the switcher that opens a part beside the conversation.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.CodeAnswer
import ai.sovra.remote.protocol.CodeScreen
import ai.sovra.remote.protocol.UiElement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * What stands over Code on a phone and is not Code's own: the bird, the words about the connection
 * and about other work, a notice. Null in a wide window, where all of that has its own place.
 */
class OverCode(
    /** The status bar, which the page runs under. */
    val inset: Dp,
    /** Something here must not go away while the person reads. */
    val stay: Boolean,
    /** The computer does not answer: the page is dimmed, and this is not. */
    val dimmed: Boolean,
    /** How far the page goes on behind the system's own bar, below where everything else ends. */
    val runsOn: Dp,
    /** How much of the page's end the tabs stand over, in pixels. */
    val barRoom: () -> Int,
    val bird: @Composable () -> Unit,
    val pill: (@Composable () -> Unit)?,
    val below: @Composable ColumnScope.() -> Unit,
)

/** Words large enough that a second line in a pill or a second column would only cut them. */
@Composable
internal fun largeText() = LocalDensity.current.fontScale >= 1.5f

/**
 * What scrolls under the row on top, the message box and the tabs. All of it is in this one
 * container, so that the glass over it has one thing to look at.
 *
 * @param top the row on top, when it floats over this.
 * @param covered how much of the end something stands over.
 * @param softTop nothing floats over its beginning, and what scrolls there ends softly at its own edge.
 */
@Composable
internal fun UnderGlass(top: ChatTopState? = null, covered: Dp = 0.dp, softTop: Boolean = false, content: @Composable BoxScope.() -> Unit) =
    Box(Modifier.fillMaxSize().underGlass(fadeTop = { top?.fade() ?: if (softTop) Space.hair else 0.dp }, fadeBottom = { covered }), content = content)

/** The floating row: [row] takes the width that the bird leaves. The rest goes under it, as in Chat. */
@Composable
internal fun CodeTop(
    over: OverCode?, top: ChatTopState, stay: Boolean, buttons: Boolean, onRoom: (Dp) -> Unit,
    row: @Composable RowScope.() -> Unit, below: @Composable ColumnScope.() -> Unit,
) = ChatTop(
    top, stay || over?.stay == true, buttons, over?.inset ?: 0.dp, onRoom,
    bird = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            over?.bird?.invoke()
            row()
        }
    },
    newChat = {},
    pill = over?.pill,
) {
    below()
    over?.below?.invoke(this)
}

/**
 * The open project and what is worked on in it. Opens the projects.
 *
 * @param session the open session's name.
 * @param line what an older computer says instead: "Session 2 · Fix login · Claude".
 * @param beside the session stands beside the project where both fit: in a wide window.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProjectPill(project: String?, session: String?, line: String?, onClick: () -> Unit, modifier: Modifier = Modifier, beside: Boolean = false) {
    val second = (session ?: line).takeIf { project != null }
    val says = when {
        project == null -> "Choose a project"
        session != null -> "Project $project, session $session. Choose another project"
        line != null -> "Project $project, $line. Choose another project"
        else -> "Project $project. Choose another project"
    }
    TopRowPill(says, "Choose a project", onClick, modifier) {
        val name = @Composable { SText(project ?: "Choose a project", style = PillName, maxLines = if (project == null) 2 else 1) }
        val under = @Composable { if (second != null && !largeText()) SText(second, style = PillDetail.copy(color = LocalPalette.current.glassQuiet), maxLines = 1) }
        // Without the room for both on one line the second goes under the first, and neither is cut.
        if (beside) FlowRow(Modifier.weight(1f, fill = false), horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            name()
            under()
        } else Column(Modifier.weight(1f)) { name(); under() }
        SIcon(SovraIcons.Chevron, null, Modifier.rotate(90f), tint = LocalPalette.current.glassQuiet, size = 17.dp)
    }
}

/** The name of the part that is open, and the way back from it. */
@Composable
internal fun PartPill(head: PartHead, onBack: () -> Unit, modifier: Modifier = Modifier) {
    TopRowPill(listOfNotNull(head.title, head.detail, head.back).joinToString(". "), head.back, onBack, modifier, heading = true) {
        SIcon(SovraIcons.Back, null, tint = LocalPalette.current.glassQuiet, size = 18.dp)
        Column(Modifier.weight(1f)) {
            SText(head.title, style = PillName, maxLines = 2)
            if (head.detail != null && !largeText()) SText(head.detail, style = PillDetail.copy(color = LocalPalette.current.glassQuiet), maxLines = 1)
        }
    }
}

private val PillName = Type.body.copy(lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
private val PillDetail = Type.caption.copy(fontSize = 12.5.sp, lineHeight = 16.sp)

@Composable
private fun TopRowPill(says: String, hint: String, onClick: () -> Unit, modifier: Modifier, heading: Boolean = false, content: @Composable RowScope.() -> Unit) = Row(
    modifier
        .heightIn(min = Layout.control)
        .glass(RoundedCornerShape(Radius.field))
        .clickable(role = Role.Button, onClickLabel = hint, onClick = onClick)
        .semantics(mergeDescendants = true) {
            contentDescription = says
            if (heading) heading()
        }
        .padding(horizontal = Space.medium, vertical = Space.snug),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(Space.small),
    content = content,
)

@Composable
internal fun EverythingButton(onClick: () -> Unit) =
    IconAction(SovraIcons.More, "Everything in this project", onClick, Modifier.glass(CircleShape))

/** The row over the conversation's side of a wide window. Nothing floats there. */
@Composable
internal fun TopOfTalk(
    project: String?, session: String?, line: String?, rename: (() -> Unit)?, canRename: Boolean,
    runsOn: CodeAnswer?, canMove: Boolean, onRunsOn: () -> Unit, onProjects: () -> Unit,
) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
    ProjectPill(project, session, line, onProjects, Modifier.weight(1f, fill = false), beside = true)
    if (rename != null) SButton("Rename", rename, variant = ButtonVariant.Ghost, compact = true, enabled = canRename, says = "Rename ${session.orEmpty()}".trim())
    if (runsOn != null) SButton(boardName(runsOn), onRunsOn, compact = true, enabled = canMove, says = runsOn.label, pill = true)
}

/** What "Changes" and "Terminal" need under their pictures, and the most that each gets. */
private val SWITCH_WORD = 50.dp
private val SWITCH_WORD_MOST = 72.dp

/** The least that a part needs beside the conversation: then all six words of the switcher are whole at the usual text size. */
private val PART_LEAST = SWITCH_WORD * CodePart.entries.size + Space.compact * 2

/** What the conversation keeps of a window that is only just wide enough for that. */
private val TALK_LEAST = 400.dp

/** Under the row on top, over both sides. */
private val UNDER_ROW = 12.dp

/**
 * A wide window from side to side. The [switcher] always stands over the place where a part opens,
 * and the [head] over the conversation's side, also while no part is open and the conversation has
 * the whole width under them. So nothing that was tapped goes away from under the finger.
 */
@Composable
internal fun CodeWide(
    switcher: (@Composable () -> Unit)?, head: (@Composable () -> Unit)?, part: (@Composable () -> Unit)?, talk: @Composable () -> Unit,
) = Layout(
    contents = listOf(switcher ?: {}, head ?: {}, part ?: {}, talk), modifier = Modifier.fillMaxSize(),
) { (switchers, heads, parts, talks), bounds ->
    val whole = bounds.maxWidth
    val expanded = whole >= CODE_EXPANDED_WIDTH.roundToPx()
    val gap = (if (expanded) 20.dp else 12.dp).roundToPx()
    val least = PART_LEAST.roundToPx()
    val share = ((whole - gap) * if (expanded) 0.44f else 0.40f).toInt()
    val side = if (whole - gap - least >= TALK_LEAST.roundToPx()) maxOf(share, least) else share
    val beside = whole - side - gap
    val loose = bounds.copy(minWidth = 0, minHeight = 0)
    val row = switchers.map { it.measure(loose.copy(maxWidth = side)) }
    val top = heads.map { it.measure(loose.copy(maxWidth = if (row.isEmpty() && parts.isEmpty()) whole else beside)) }
    val high = (row + top).maxOfOrNull { it.height } ?: 0
    fun under(above: Int) = if (above > 0) above + UNDER_ROW.roundToPx() else 0
    // Without the switcher the part has the whole height of its side.
    val partTop = under(if (row.isEmpty()) 0 else high)
    val talkTop = under(high)
    val open = parts.map { it.measure(Constraints.fixed(side, (bounds.maxHeight - partTop).coerceAtLeast(0))) }
    val said = talks.map { it.measure(Constraints.fixed(if (parts.isEmpty()) whole else beside, (bounds.maxHeight - talkTop).coerceAtLeast(0))) }
    layout(whole, bounds.maxHeight) {
        row.forEach { it.placeRelative(0, (high - it.height) / 2) }
        top.forEach { it.placeRelative(whole - it.width, (high - it.height) / 2) }
        open.forEach { it.placeRelative(0, partTop) }
        said.forEach { it.placeRelative(whole - it.width, talkTop) }
    }
}

/** The parts beside each other, a picture over one word. [open] is the one that is shown: tapping it again closes it. */
@Composable
internal fun PartSwitcher(open: CodePane, onPart: (CodePart) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val scroll = rememberScrollState()
    val chosenPart = remember { BringIntoViewRequester() }
    BoxWithConstraints(modifier) {
        // As wide as the pane when every word fits there, and otherwise it scrolls sideways.
        val room = minOf(maxWidth, SWITCH_WORD_MOST * CodePart.entries.size + Space.compact * 2)
        val share = (room - Space.compact * 2) / CodePart.entries.size
        val fits = constraints.hasBoundedWidth && share >= SWITCH_WORD * LocalDensity.current.fontScale
        val beyond = with(LocalDensity.current) { SWITCH_WORD.toPx() / 2 }
        var width by remember { mutableIntStateOf(0) }
        // The open one is in sight, with a part of its neighbours: that says that there are more.
        LaunchedEffect(open, fits, maxWidth) {
            if (fits || open == CodePane.Talk) return@LaunchedEffect
            withFrameNanos {} // where it stands is known then
            chosenPart.bringIntoView(Rect(-beyond, 0f, width + beyond, 0f))
        }
        Row(
            Modifier
                .glass(RoundedCornerShape(Radius.field))
                .then(if (fits) Modifier.width(room) else Modifier.softEnds(scroll, p.surface, sideways = true).horizontalScroll(scroll))
                .padding(Space.compact),
        ) {
            CodePart.entries.forEach { part ->
                val chosen = part.pane == (if (open == CodePane.File) CodePane.Files else open)
                Column(
                    Modifier
                        .then(if (fits) Modifier.weight(1f) else Modifier.widthIn(min = SWITCH_WORD))
                        .heightIn(min = 52.dp)
                        .then(if (chosen) Modifier.bringIntoViewRequester(chosenPart).onSizeChanged { width = it.width } else Modifier)
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (chosen) p.selection else Color.Transparent)
                        .clickable(role = Role.Tab, onClickLabel = if (chosen) "Close ${part.title}" else "Open ${part.title}") { onPart(part) }
                        .semantics(mergeDescendants = true) {
                            selected = chosen
                            contentDescription = part.title
                        }
                        .padding(horizontal = Space.hair, vertical = Space.snug),
                    verticalArrangement = Arrangement.spacedBy(Space.hair, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val ink = if (chosen) p.glassLink else p.glassQuiet
                    SIcon(part.icon, null, tint = ink, size = 18.dp)
                    SText(part.short, style = Type.navigation.copy(fontSize = 11.5.sp, lineHeight = 14.sp, letterSpacing = 0.sp, color = ink), maxLines = 1)
                }
            }
        }
    }
}

/** What the computer is busy with, and what went wrong there. */
@Composable
internal fun CodeStatus(code: CodeScreen, busy: Boolean, press: (UiElement) -> Unit) {
    code.busy?.let { doing ->
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TopPill(doing, null, {}, busy = true, aloud = false) }
    }
    code.problem?.let { problem ->
        NoticeBanner(Tone.Danger, problem)
        code.retry?.let { SButton("Try again", { press(it) }, variant = ButtonVariant.Primary, compact = true, enabled = !busy) }
    }
}
