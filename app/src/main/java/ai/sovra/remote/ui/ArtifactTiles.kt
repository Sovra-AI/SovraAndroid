/*
 * How the Artifacts gallery looks: first pages in soft frames, rows beside a reader, what makes
 * something new, and the tabs above them. Only what makes something new is coloured.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.LibraryItem
import ai.sovra.remote.protocol.LibraryKind
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The frame around every page, and what a row's icon stands on. */
internal val Palette.artifactGround: Color get() = surface

/** A row's icon on it. */
internal val Palette.artifactSign: Color get() = secondaryText

internal fun artifactIcon(kind: LibraryKind, detail: String): ImageVector = when (kind) {
    LibraryKind.Recording -> SovraIcons.Mic
    LibraryKind.Meeting -> SovraIcons.Calendar
    LibraryKind.Folder -> SovraIcons.Folder
    LibraryKind.Note -> SovraIcons.Book
    LibraryKind.File -> SovraIcons.Document
    LibraryKind.Saved -> when (detail) {
        "Table" -> SovraIcons.Table
        "Checklist" -> SovraIcons.Check
        "Workflow" -> SovraIcons.Workflow
        "Web page", "Website project" -> SovraIcons.Leaves
        "Picture" -> SovraIcons.Eye
        "Screen" -> SovraIcons.Computer
        "Code" -> SovraIcons.Code
        "Data" -> SovraIcons.Stack
        "Note" -> SovraIcons.Book
        else -> SovraIcons.Document
    }
}

private val FRAME_HEIGHT = 152.dp
private val FRAME = RoundedCornerShape(Radius.control)
private val PAGE = RoundedCornerShape(topStart = Radius.small, topEnd = Radius.small)

/** Words on a page in a frame. Small, as on a page seen from further away. */
private val PAGE_WORDS = Type.caption.copy(fontSize = 11.sp, lineHeight = 15.sp)

/**
 * @param caption the line that is seen, [spoken] what a screen reader says for it: that cannot see
 *   the page, which tells the kind.
 */
@Composable
internal fun ArtifactTile(item: LibraryItem, caption: String, spoken: String, lines: List<PreviewLine>, open: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(FRAME)
            .clickable(role = Role.Button, onClickLabel = "Open", onClick = open),
    ) {
        PageInFrame(item, lines)
        Column(Modifier.padding(start = Space.compact, end = Space.compact, top = Space.small, bottom = Space.small)) {
            SText(item.title.ifBlank { item.kind.label }, style = Type.label, maxLines = titleLines(LocalDensity.current.fontScale, hasPage = lines.isNotEmpty()))
            // A second line only where the project's name would be cut off.
            SText(caption, Modifier.clearAndSetSemantics { text = AnnotatedString(spoken) }, style = Type.caption, tone = TextTone.Secondary, maxLines = 2)
        }
    }
}

@Composable
private fun ArtifactDetails(caption: String, projects: String) {
    SText(caption, style = Type.caption, tone = TextTone.Secondary, maxLines = 2)
    if (projects.isNotEmpty()) SText(projects, style = Type.caption, tone = TextTone.Secondary, maxLines = 2)
}

/**
 * The item's first page, which goes on past the lower edge of its frame. For the eye only: a
 * screen reader gets the title and caption, not half a document.
 */
@Composable
private fun PageInFrame(item: LibraryItem, lines: List<PreviewLine>) {
    val p = LocalPalette.current
    val code = readsAsCode(item.kind, item.detail)
    val tone = if (lines.isEmpty() || code) p.darkPage else p.paper
    Box(
        Modifier
            .fillMaxWidth()
            .height(FRAME_HEIGHT)
            .clip(FRAME)
            .background(p.artifactGround)
            .clearAndSetSemantics {}
            .padding(start = 12.dp, end = 12.dp, top = Space.medium),
        contentAlignment = Alignment.TopCenter,
    ) {
        val page = Modifier.fillMaxHeight().clip(PAGE).background(tone.ground)
        if (lines.isEmpty()) Box(page.fillMaxWidth(0.6f), contentAlignment = Alignment.Center) {
            SIcon(artifactIcon(item.kind, item.detail), null, size = 32.dp, tint = tone.quiet)
        } else Column(
            // As tall as its words, so that the last line is cut by the frame and never squeezed.
            page.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(Space.compact),
        ) {
            if (readsAsDocument(item.kind, item.detail) && item.title.isNotBlank()) {
                SText(item.title, style = PAGE_WORDS.copy(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, color = tone.ink), maxLines = 2)
            }
            lines.forEach { PageLine(it, tone, code) }
        }
    }
}

@Composable
private fun PageLine(line: PreviewLine, tone: PageTone, code: Boolean) {
    val style = PAGE_WORDS.copy(color = tone.ink, fontFamily = if (code) FontFamily.Monospace else null)
    val strong = style.copy(fontWeight = FontWeight.Bold)
    Row(horizontalArrangement = Arrangement.spacedBy(Space.snug), verticalAlignment = Alignment.CenterVertically) {
        when (line.look) {
            PreviewLook.Heading -> SText(line.text, style = strong, maxLines = 1)
            PreviewLook.Body -> SText(line.text, style = style, maxLines = if (code) 1 else 2)
            PreviewLook.Done, PreviewLook.ToDo -> {
                val shape = RoundedCornerShape(Space.compact)
                val box = Modifier.size(11.dp).clip(shape)
                Box(if (line.look == PreviewLook.Done) box.background(tone.quiet) else box.border(1.5.dp, tone.quiet, shape))
                SText(line.text, style = if (line.look == PreviewLook.Done) style.copy(color = tone.quiet) else style, maxLines = 1)
            }
            PreviewLook.Step -> {
                SText("${line.number}", style = strong.copy(color = tone.quiet), maxLines = 1)
                SText(line.text, style = style, maxLines = 1)
            }
            PreviewLook.Cells -> {
                SText(line.text, Modifier.weight(1f), style = style, maxLines = 1)
                if (line.value.isNotEmpty()) SText(line.value, Modifier.weight(1f, fill = false), style = style, maxLines = 1)
            }
        }
    }
}

private fun Make.icon(): ImageVector = when (this) {
    Make.Document -> SovraIcons.Document
    Make.Checklist -> SovraIcons.Check
    Make.Table -> SovraIcons.Table
    Make.WebPage -> SovraIcons.Leaves
    Make.Picture -> SovraIcons.Eye
    Make.Diagram -> SovraIcons.Workflow
    Make.Code -> SovraIcons.Code
    Make.Other -> SovraIcons.Add
}

/** The same colours as on the desktop: colour is for making something, what a person made stays calm. */
internal fun Palette.makeTone(make: Make): TileTone = when (make) {
    Make.Document -> tiles[1]
    Make.Checklist -> tiles[3]
    Make.Table -> tiles[2]
    Make.WebPage -> tiles[0]
    Make.Picture -> tiles[4]
    Make.Diagram -> coral
    Make.Code -> tiles[5]
    Make.Other -> TileTone(surface, secondaryText)
}

/** **Make something new**: a press opens Chat with the start of a sentence, which the person finishes. */
@Composable
internal fun MakeRow(enabled: Boolean, make: (Make) -> Unit) {
    val p = LocalPalette.current
    val scale = LocalDensity.current.fontScale
    Column(Modifier.fillMaxWidth().padding(bottom = Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SText("Make something new", Modifier.semantics { heading() }, style = Type.label, tone = TextTone.Secondary)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val fits = makesFit(maxWidth.value, scale, Space.small.value)
            Row(
                if (fits) Modifier.fillMaxWidth() else Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                Make.entries.forEach { each ->
                    val tone = p.makeTone(each)
                    Column(
                        (if (fits) Modifier.weight(1f) else Modifier.width(makeWidth(scale).dp))
                            .alpha(if (enabled) 1f else 0.5f)
                            .clip(FRAME)
                            .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Start it in Chat") { make(each) }
                            .semantics { contentDescription = each.says },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.fillMaxWidth().height(64.dp).clip(FRAME).background(tone.fill), contentAlignment = Alignment.Center) {
                            SIcon(each.icon(), null, size = 26.dp, tint = tone.ink)
                        }
                        SText(each.label, Modifier.padding(vertical = Space.compact), style = Type.caption, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ArtifactRow(item: LibraryItem, caption: String, projects: String, selected: Boolean, open: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Layout.control)
            .clip(RoundedCornerShape(Radius.control))
            .background(if (selected) p.selection else Color.Transparent)
            .clickable(role = Role.Button, onClickLabel = "Open", onClick = open)
            .semantics { semanticsSelected = selected }
            .padding(Space.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(Radius.button)).background(p.artifactGround), contentAlignment = Alignment.Center) {
            SIcon(artifactIcon(item.kind, item.detail), null, size = 20.dp, tint = p.artifactSign)
        }
        Column(Modifier.weight(1f)) {
            SText(item.title.ifBlank { item.kind.label }, style = Type.label, maxLines = 2)
            ArtifactDetails(caption, projects)
        }
    }
}

/** In the order a person looks for things, not the wire's. */
private val TABS = listOf(
    null, LibraryKind.Saved, LibraryKind.File, LibraryKind.Note, LibraryKind.Folder, LibraryKind.Meeting, LibraryKind.Recording,
)

@Composable
internal fun ArtifactTabs(chosen: LibraryKind?, scroll: ScrollState, choose: (LibraryKind?) -> Unit) =
    BarTabs(TABS, chosen, scroll, { it?.label ?: "All" }, { it?.label ?: "All types" }, choose)

/**
 * What a floating bar narrows its page to: one of [tabs], in a row that scrolls sideways.
 *
 * @param says read aloud instead of [label].
 */
@Composable
internal fun <T> BarTabs(
    tabs: List<T>, chosen: T, scroll: ScrollState, label: (T) -> String, says: (T) -> String = label, choose: (T) -> Unit,
) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).selectableGroup()) {
        tabs.forEach { tab ->
            val selected = tab == chosen
            Box(
                Modifier
                    .heightIn(min = Layout.control)
                    .widthIn(min = Layout.control)
                    .clip(RoundedCornerShape(Radius.field))
                    .background(if (selected) p.selection else Color.Transparent)
                    .selectable(selected, role = Role.Tab) { choose(tab) }
                    .semantics { contentDescription = says(tab) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                SText(label(tab), style = Type.label.copy(color = if (selected) p.text else p.glassQuiet), maxLines = 1)
            }
        }
    }
}

/** Something to do with the open item: a word on the phone's bottom bar, an icon beside the list. */
internal data class ReaderAction(
    val icon: ImageVector,
    val label: String,
    val says: String,
    val enabled: Boolean,
    val run: () -> Unit,
)

@Composable
internal fun ReaderBar(actions: List<ReaderAction>, stacked: Boolean) {
    val p = LocalPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
        actions.forEach { action ->
            val button = Modifier
                .weight(1f)
                .heightIn(min = Layout.control)
                .alpha(if (action.enabled) 1f else 0.4f)
                .clip(RoundedCornerShape(Radius.field))
                .background(p.buttonGround)
                .clickable(enabled = action.enabled, role = Role.Button, onClickLabel = action.says, onClick = action.run)
                .semantics { contentDescription = action.says }
                .padding(horizontal = Space.small, vertical = Space.small)
            val content: @Composable () -> Unit = {
                SIcon(action.icon, null, tint = p.text)
                SText(action.label, style = Type.label, maxLines = 1)
            }
            if (stacked) Column(button, Arrangement.spacedBy(Space.compact, Alignment.CenterVertically), Alignment.CenterHorizontally) { content() }
            else Row(button, Arrangement.spacedBy(Space.small, Alignment.CenterHorizontally), Alignment.CenterVertically) { content() }
        }
    }
}
