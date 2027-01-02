/*
 * The pieces a project's pages are made of: rows without a box, section titles, headers, menus,
 * and notes that carry their own way out. Colours are the theme's own roles.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.MeetingNotebook
import ai.sovra.remote.data.NotebookState
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.LibraryKind
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The one name for the computer's own page, wherever it is offered. */
internal const val OPEN_ON_COMPUTER = "Open on your computer"

/** Icons only these pages use, drawn like the ones in Icons.kt. */
internal object ProjectIcons {
    private fun draw(name: String, path: String, width: Float = 2f): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            addPathNodes(path),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()

    val Dots = draw("Dots", "M5.5 12h.01M12 12h.01M18.5 12h.01", 2.6f)
    val Tasks = draw("Tasks", "M4 7l1.6 1.6L8.5 5.5M4 16l1.6 1.6 2.9-3.1M12.5 7H20M12.5 16H20")
    val Ring = draw("Ring", "M12 3.5a8.5 8.5 0 1 0 0 17a8.5 8.5 0 1 0 0-17z")
    val Ticked = draw("Ticked", "M12 3.5a8.5 8.5 0 1 0 0 17a8.5 8.5 0 1 0 0-17zM8 12.2l2.8 2.8 5.2-5.6")
    val Down = draw("Down", "M6 9l6 6 6-6")
    val Note = draw("Note", "M6 4h12a1 1 0 0 1 1 1v9l-6 6H6a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1zM13 20v-5a1 1 0 0 1 1-1h5")
}

internal fun kindIcon(kind: LibraryKind): ImageVector = when (kind) {
    LibraryKind.Saved, LibraryKind.File -> SovraIcons.Document
    LibraryKind.Folder -> SovraIcons.Folder
    LibraryKind.Note -> ProjectIcons.Note
    LibraryKind.Meeting -> SovraIcons.Calendar
    LibraryKind.Recording -> SovraIcons.Mic
}

/**
 * One thing on a project's page, on one line: a small sign, its name, and at the end the little
 * that is worth knowing before it is opened. It is as high as a finger needs and grows only with
 * the text. At the largest sizes the two would leave each other no room: the end goes under the
 * name, which then has up to two lines.
 *
 * @param says read aloud instead of what is seen, with what only the sign shows.
 * @param sign an icon, or the dot of a board.
 */
@Composable
internal fun PageRow(
    name: String,
    end: String?,
    says: String? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    hint: String? = null,
    nameTone: TextTone = TextTone.Primary,
    endTone: TextTone = TextTone.Secondary,
    onClick: () -> Unit,
    sign: @Composable () -> Unit,
) {
    val p = LocalPalette.current
    val large = LocalDensity.current.fontScale >= 1.5f
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Layout.control)
            .clip(RoundedCornerShape(Radius.control))
            .background(if (selected) p.selection else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = hint, onClick = onClick)
            .semantics {
                if (selected) this.selected = true
                if (says != null) contentDescription = says
            }
            .alpha(if (enabled) 1f else WAITING)
            .padding(horizontal = Space.small, vertical = Space.compact),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) { sign() }
        val word = end?.takeIf { it.isNotBlank() }
        if (large) Column(Modifier.weight(1f)) {
            SText(name, tone = nameTone, maxLines = 2)
            if (word != null) SText(word, style = Type.caption, tone = endTone, maxLines = 1)
        } else {
            SText(name, Modifier.weight(1f), tone = nameTone, maxLines = 1)
            if (word != null) SText(word, Modifier.atMostHalfWide(), style = Type.caption, tone = endTone, maxLines = 1)
        }
    }
}

/** The same with an icon in front, which is only seen. */
@Composable
internal fun PageRow(
    name: String,
    end: String?,
    icon: ImageVector,
    says: String? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    hint: String? = null,
    nameTone: TextTone = TextTone.Primary,
    endTone: TextTone = TextTone.Secondary,
    onClick: () -> Unit,
) = PageRow(name, end, says, selected, enabled, hint, nameTone, endTone, onClick) {
    SIcon(icon, null, tint = LocalPalette.current.artifactSign, size = 19.dp)
}

/** Whatever stands at the end of a line leaves at least half of it to the name. */
private fun Modifier.atMostHalfWide(): Modifier = layout { measurable, room ->
    val words = measurable.measure(if (room.hasBoundedWidth) room.copy(minWidth = 0, maxWidth = room.maxWidth / 2) else room)
    layout(words.width, words.height) { words.place(0, 0) }
}

/**
 * A row of a full list, with no outline, divider or fill: a small sign, a name, and one quieter
 * line. Only the open one is tinted.
 *
 * @param sign as wide as an icon's tile, so that the names stand under each other.
 */
@Composable
internal fun ProjectRow(
    title: String,
    subtitle: String?,
    selected: Boolean = false,
    enabled: Boolean = true,
    hint: String? = null,
    subtitleTone: TextTone = TextTone.Secondary,
    nameLines: Int = 1,
    subtitleLines: Int = 1,
    onClick: () -> Unit,
    sign: @Composable () -> Unit,
) {
    val p = LocalPalette.current
    // Very large text gets more lines instead of a name cut to a word.
    val large = LocalDensity.current.fontScale >= 1.5f
    val lines = if (large) subtitleLines + 2 else subtitleLines
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Layout.control + Space.small)
            .clip(RoundedCornerShape(Radius.control))
            .background(if (selected) p.selection else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = hint, onClick = onClick)
            .then(if (selected) Modifier.semantics { this.selected = true } else Modifier)
            .alpha(if (enabled) 1f else WAITING)
            .padding(horizontal = Space.small, vertical = Space.snug),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        sign()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.hair)) {
            SText(title, style = Type.body.copy(fontWeight = FontWeight.Medium), maxLines = if (large) nameLines + 2 else nameLines)
            if (!subtitle.isNullOrBlank()) SText(subtitle, style = Type.caption, tone = subtitleTone, maxLines = lines)
        }
    }
}

/** The same with an icon in front, as quiet as in the gallery of Artifacts. */
@Composable
internal fun ProjectRow(
    title: String,
    subtitle: String?,
    icon: ImageVector,
    selected: Boolean = false,
    enabled: Boolean = true,
    hint: String? = null,
    subtitleTone: TextTone = TextTone.Secondary,
    nameLines: Int = 1,
    subtitleLines: Int = 1,
    onClick: () -> Unit,
) = ProjectRow(title, subtitle, selected, enabled, hint, subtitleTone, nameLines, subtitleLines, onClick) {
    val p = LocalPalette.current
    Box(
        Modifier.size(Layout.compactControl).clip(RoundedCornerShape(Radius.button)).background(p.artifactGround),
        contentAlignment = Alignment.Center,
    ) { SIcon(icon, null, tint = p.artifactSign, size = 19.dp) }
}

/** A section's heading, with the way to all of it at the end of the line, or under it when both do not fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProjectSectionTitle(title: String, action: String? = null, says: String? = null, onAction: () -> Unit = {}) {
    FlowRow(
        Modifier.fillMaxWidth().heightIn(min = Layout.control).padding(start = Space.small),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.Center,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        SText(title, Modifier.padding(end = Space.small).semantics { heading() }, style = Type.sectionTitle)
        if (action != null) SButton(action, onAction, compact = true, variant = ButtonVariant.Ghost, says = says)
    }
}

/**
 * A page under its header. With the keyboard up in a short window the header makes room for what
 * is being typed and found. It is back as soon as the keyboard is closed.
 *
 * @param content is told how high the whole page is.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProjectColumn(header: @Composable () -> Unit, content: @Composable ColumnScope.(height: Dp) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = maxHeight
        val headed = !WindowInsets.isImeVisible || height >= Layout.control * 4
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            if (headed) header()
            content(height)
        }
    }
}

/** A list keeps its first row in place when something joins above it. At the top, that would hide what joined. */
@Composable
internal fun StayAtTop(list: LazyListState, joined: Boolean) {
    LaunchedEffect(list, joined) {
        if (joined && list.firstVisibleItemIndex <= 1 && list.firstVisibleItemScrollOffset == 0) list.scrollToItem(0)
    }
}

/**
 * The top of a page: the way back, the name, what can be done here and the bird. A name that does
 * not fit between them in two lines gets the width of the page, under them.
 */
@Composable
internal fun ProjectHeader(
    title: String,
    back: String?,
    onBack: () -> Unit,
    backIcon: ImageVector = SovraIcons.Back,
    backEnabled: Boolean = true,
    working: Boolean = false,
    main: Boolean = false,
    actions: @Composable () -> Unit = {},
) {
    PageHeading(
        back = { if (back != null) IconAction(backIcon, back, onBack, enabled = backEnabled) },
        buttons = { actions() },
        indent = Space.small,
        lines = 2,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SText(title, Modifier.weight(1f, fill = false).semantics { heading() }, style = if (main) Type.title else Type.sectionTitle, maxLines = 2)
            // The ring's place is always kept, so the name stays where it is when reading starts and ends.
            Box(Modifier.padding(start = Space.small).size(16.dp)) {
                if (working) CircularProgressIndicator(Modifier.fillMaxSize(), color = LocalPalette.current.ring, strokeWidth = 2.dp)
            }
        }
    }
}

/**
 * @property detail a second, quieter line.
 * @property dot the colour of the board it stands for.
 * @property chosen it is the one in use now.
 * @property leads it shows more choices in the same menu, which stays open.
 */
internal class MenuChoice(
    val label: String,
    val detail: String? = null,
    val enabled: Boolean = true,
    val dot: Color? = null,
    val chosen: Boolean = false,
    val leads: Boolean = false,
    val act: () -> Unit,
)

/** An icon that opens a short list of things to do. */
@Composable
internal fun MenuButton(icon: ImageVector, label: String, choices: List<MenuChoice>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(icon, label, { open = true })
        ChoiceMenu(open, { open = false }, choices)
    }
}

/** A short list of things to do, over what it belongs to. */
@Composable
internal fun ChoiceMenu(open: Boolean, close: () -> Unit, choices: List<MenuChoice>) {
    val p = LocalPalette.current
    DropdownMenu(expanded = open, onDismissRequest = close, containerColor = p.surfaceContainerHigh, shape = RoundedCornerShape(Radius.control)) {
        choices.forEach { choice ->
            DropdownMenuItem(
                text = {
                    // Names of two lines and more stay apart from the next one.
                    Column(Modifier.padding(vertical = Space.snug).alpha(if (choice.enabled) 1f else 0.45f)) {
                        SText(choice.label)
                        choice.detail?.let { SText(it, style = Type.caption, tone = TextTone.Secondary) }
                    }
                },
                onClick = {
                    if (!choice.leads) close()
                    choice.act()
                },
                modifier = if (choice.chosen) Modifier.semantics { selected = true } else Modifier,
                leadingIcon = choice.dot?.let { dot -> { Box(Modifier.size(10.dp).clip(CircleShape).background(dot)) } },
                trailingIcon = if (choice.chosen) ({ SIcon(SovraIcons.Check, null, tint = p.link, size = 18.dp) }) else null,
                enabled = choice.enabled,
            )
        }
    }
}

private val LINE_BREAKS = Regex("[\\r\\n]+")

/** A switch behind its words. All of the row turns it. */
@Composable
internal fun SwitchRow(words: String, on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, change: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(
        modifier.fillMaxWidth().heightIn(min = Layout.control).toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        SText(words, Modifier.weight(1f), style = Type.label)
        Switch(on, null, enabled = enabled, colors = SwitchDefaults.colors(
            checkedTrackColor = p.primary, checkedThumbColor = p.primaryForeground,
            uncheckedTrackColor = p.hover, uncheckedThumbColor = p.mutedText,
        ))
    }
}

/**
 * A box to write in. Its [label] is read aloud; [placeholder] stands in it while it is empty.
 *
 * @param oneLine it takes no line breaks. Long words still go on in the next line, so that all of them can be read.
 */
@Composable
internal fun WritingBox(
    value: String,
    change: (String) -> Unit,
    placeholder: String,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: TextStyle = Type.body,
    oneLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = 4,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    onDone: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    BasicTextField(
        value, { change(if (oneLine) it.replace(LINE_BREAKS, " ") else it) },
        modifier
            .fillMaxWidth()
            .heightIn(min = Layout.control)
            .alpha(if (enabled) 1f else WAITING)
            .typingBox(p, RoundedCornerShape(Radius.control))
            .semantics { contentDescription = label }
            .padding(12.dp),
        enabled = enabled, minLines = minLines, maxLines = maxLines,
        textStyle = style.copy(color = p.text), cursorBrush = SolidColor(p.ring),
        keyboardOptions = keyboard, keyboardActions = KeyboardActions(onDone = onDone?.let { done -> { done() } }),
        decorationBox = { words ->
            Box(contentAlignment = if (oneLine) Alignment.CenterStart else Alignment.TopStart) {
                if (value.isEmpty()) SText(placeholder, style = style, tone = TextTone.Muted)
                words()
            }
        },
    )
}

/**
 * Something that went wrong, waits, or was done: an icon, the words, and the button that deals
 * with it. Never colour alone, and never the grey of a hint.
 *
 * @param scrolls in a place of limited height the words scroll and the button stays in sight.
 */
@Composable
internal fun ProjectNote(
    tone: Tone,
    text: String,
    modifier: Modifier = Modifier,
    scrolls: Boolean = false,
    action: String? = null,
    enabled: Boolean = true,
    onDismiss: (() -> Unit)? = null,
    onAction: () -> Unit = {},
) {
    val p = LocalPalette.current
    val accent = when (tone) {
        Tone.Info -> p.link
        Tone.Success -> p.success
        Tone.Warning -> p.warning
        Tone.Danger -> p.danger
    }
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.field))
            // As strong as `NoticeBanner`, which stands on the same pages.
            .background(if (tone == Tone.Warning) p.warningGround else accent.copy(alpha = if (p.dark) 0.14f else 0.09f)),
    ) {
        Row(
            (if (scrolls) Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()) else Modifier).fillMaxWidth().padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SIcon(
                when (tone) {
                    Tone.Success -> SovraIcons.Check
                    Tone.Info -> SovraIcons.Question
                    Tone.Warning, Tone.Danger -> SovraIcons.Alert
                },
                null, size = 20.dp, tint = accent,
            )
            SText(
                text,
                Modifier.weight(1f).padding(end = if (onDismiss == null) 12.dp else 0.dp, top = 10.dp, bottom = if (action == null) 10.dp else 0.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (onDismiss != null) IconAction(SovraIcons.Close, "Dismiss", onDismiss, tint = p.secondaryText)
        }
        if (action != null) SButton(action, onAction, Modifier.padding(start = 28.dp), compact = true, variant = ButtonVariant.Ghost, enabled = enabled)
    }
}

/** What could not be done, with **Try again** beside it. */
@Composable
internal fun Retry(message: String, disabled: Boolean, retry: () -> Unit) =
    ProjectNote(Tone.Danger, message, action = "Try again", enabled = !disabled, onAction = retry)

/** A quiet line: what goes here, or that there is nothing. Never a failure. */
@Composable
internal fun ProjectHint(words: String) = SText(words, Modifier.padding(horizontal = Space.small, vertical = Space.snug), tone = TextTone.Secondary)

/** Something is on its way: said beside a small turning ring. */
@Composable
internal fun ProjectWaiting(words: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = Layout.compactControl).padding(horizontal = Space.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CircularProgressIndicator(Modifier.size(16.dp), color = LocalPalette.current.ring, strokeWidth = 2.dp)
        SText(words, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, tone = TextTone.Secondary)
    }
}

/**
 * Returns a gate for whatever would lose a meeting draft that is not saved. With such a draft it
 * asks first; the action follows only when the person discards the draft.
 *
 * @param onDraft shows the draft, so the person can go on with it.
 * @param later the action itself drops nothing, so it may also follow with the words kept.
 */
@Composable
internal fun rememberDraftGate(book: MeetingNotebook, onDraft: () -> Unit, later: Boolean = false): (() -> Unit) -> Unit {
    val page by book.state.collectAsState()
    var waiting by remember(book) { mutableStateOf<(() -> Unit)?>(null) }
    val held = page.unsaved
    LaunchedEffect(held) { if (!held) waiting = null }
    val next = waiting
    if (next != null && held) DiscardDialog(
        meetingWords(page), busy = page.busy, dismiss = { waiting = null },
        keep = {
            waiting = null
            onDraft()
        },
        discard = {
            waiting = null
            book.back()
            next()
        },
        later = if (later) {
            {
                waiting = null
                next()
            }
        } else null,
    )
    return { action -> if (book.state.value.unsaved) waiting = action else action() }
}

internal fun meetingWords(page: NotebookState) = "Your meeting in ${page.shownProject} has changes you have not saved."

/**
 * Asked before words that are not saved are dropped.
 *
 * @param words whose they are; null where that is on the screen already.
 * @param later leaves them and keeps them; null where what comes next would replace them.
 */
@Composable
internal fun DiscardDialog(
    words: String?, dismiss: () -> Unit, keep: () -> Unit, discard: () -> Unit, later: (() -> Unit)? = null, busy: Boolean = false,
) = ProjectQuestionDialog("Discard your unsaved changes?", words, dismiss) {
    SButton("Keep writing", keep)
    if (later != null) SButton("Keep for later", later)
    SButton("Discard changes", discard, variant = ButtonVariant.Danger, enabled = !busy)
}

/** Something is asked before it is done. The harmless answer comes first. */
@Composable
internal fun ProjectQuestionDialog(title: String, words: String?, dismiss: () -> Unit, answers: @Composable () -> Unit) = AlertDialog(
    onDismissRequest = dismiss,
    containerColor = LocalPalette.current.surface,
    title = { SText(title, style = Type.sectionTitle) },
    text = words?.let { { SText(it, Modifier.verticalScroll(rememberScrollState())) } },
    confirmButton = { Choices(answers) },
)

/** The buttons of a question: in one row when all of them fit, and else one under the other over the whole width. */
@Composable
internal fun Choices(buttons: @Composable () -> Unit) = Layout(buttons) { all, bounds ->
    val gap = Space.small.roundToPx()
    val loose = bounds.copy(minWidth = 0, minHeight = 0)
    val row = all.sumOf { it.maxIntrinsicWidth(Constraints.Infinity) } + gap * (all.size - 1) <= bounds.maxWidth
    val shown = all.map { it.measure(if (row) loose else loose.copy(minWidth = bounds.maxWidth)) }
    val gaps = gap * (shown.size - 1)
    if (row) layout(shown.sumOf { it.width } + gaps, shown.maxOf { it.height }) {
        shown.fold(0) { x, button -> button.placeRelative(x, 0); x + button.width + gap }
    } else layout(bounds.maxWidth, shown.sumOf { it.height } + gaps) {
        shown.fold(0) { y, button -> button.placeRelative(0, y); y + button.height + gap }
    }
}
