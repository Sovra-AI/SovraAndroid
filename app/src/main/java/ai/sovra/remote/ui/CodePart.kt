/* What every part of a project that opens over or beside the conversation has in common. */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** A part of the project that opens from the sheet and from the switcher. Its name is the same everywhere. */
internal enum class CodePart(
    val pane: CodePane, val title: String,
    /** The one word that fits under its picture in the switcher. */
    val short: String,
    val about: String, val icon: ImageVector,
    /** Which of the theme's tile tones it has. */
    val tone: Int,
) {
    Files(CodePane.Files, "Files", "Files", "Read what’s in the project", SovraIcons.Folder, 1),
    Review(CodePane.Review, "Review changes", "Changes", "Every file that is different", SovraIcons.Compose, 0),
    Running(CodePane.Live, "See it running", "Running", "Try it on your computer", SovraIcons.Play, 2),
    Git(CodePane.Git, "Git", "Git", "Saved versions and branches", CodeIcons.Branch, 3),
    Terminal(CodePane.Terminal, "Terminal", "Terminal", "What commands are printing", CodeIcons.Terminal, 5),
    More(CodePane.More, "More", "More", "AI model, saving, name", SovraIcons.Settings, 4),
}

internal val Mono get() = Type.caption.copy(fontFamily = FontFamily.Monospace)

/** What an open part is called, a second line about it, and where its way back goes. */
internal data class PartHead(val title: String, val detail: String? = null, val back: String = BACK_TO_TALK)

internal const val BACK_TO_TALK = "Back to the conversation"

/**
 * @param topRoom how much of the top is under the row that floats there; what scrolls runs under it.
 * @param bottomRoom how much of the end is under the tabs.
 * @param titled the part says its own name: in a wide window, where no pill says it.
 * @param session the one that is open. All sessions of a project share the place where a part keeps what was typed in it.
 */
internal class PartPlace(val topRoom: Dp, val bottomRoom: Dp, val titled: Boolean, val head: PartHead, val session: String?, val onBack: () -> Unit) {
    /** What everything leaves free at its end: the tabs, and how far the words fade beside them. */
    val endRoom get() = clearOf(bottomRoom)
}

/**
 * Whether something can be asked of the computer now. The Search key of the keyboard is never off as a button is:
 * pressed twice, it would ask twice, and the two would type over each other there.
 *
 * @param busy as the page shows it. The store can be at work before the page says so.
 */
internal fun RemoteStore.isFree(busy: Boolean) = !busy && !state.value.working

/** The tabs or the message box over an end, and the distance over which the words beside that glass are soft. */
internal fun clearOf(floats: Dp) = if (floats > 0.dp) floats + Layout.glassGap else 0.dp

/** A part whose search or choices stay in sight, with a list under them. */
@Composable
internal fun PartPage(place: PartPlace, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().padding(top = place.topRoom), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PartTitle(place)
        content()
    }

/** The list of such a part. It takes the height that is left. */
@Composable
internal fun ColumnScope.PartList(place: PartPlace, gap: Dp, content: LazyListScope.() -> Unit) {
    val list = rememberLazyListState()
    LazyColumn(
        Modifier.weight(1f).fillMaxWidth().softEnds(list, LocalPalette.current.canvas), list,
        PaddingValues(bottom = maxOf(place.endRoom, Space.medium)), verticalArrangement = Arrangement.spacedBy(gap), content = content,
    )
}

/** A part that scrolls as a whole. */
@Composable
internal fun ScrollingPartPage(place: PartPlace, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Column(
        // The row on top has its own soft end.
        Modifier.fillMaxSize().softEnds(scroll, LocalPalette.current.canvas, top = false).verticalScroll(scroll).padding(top = place.topRoom, bottom = maxOf(place.endRoom, Space.medium)),
        verticalArrangement = Arrangement.spacedBy(Space.medium),
    ) {
        PartTitle(place)
        content()
    }
}

/** On a phone the pill in the row on top says all of this. */
@Composable
internal fun PartTitle(place: PartPlace) {
    if (!place.titled) return
    val head = place.head
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
        if (head.back != BACK_TO_TALK) IconAction(SovraIcons.Back, head.back, place.onBack)
        Column(Modifier.weight(1f).padding(start = if (head.back == BACK_TO_TALK) Space.small else 0.dp)) {
            SText(head.title, Modifier.semantics { heading() }, style = Type.title.copy(fontWeight = FontWeight.SemiBold), maxLines = 2)
            head.detail?.let { SText(it, style = Type.caption, tone = TextTone.Secondary, maxLines = 2) }
        }
        if (head.back == BACK_TO_TALK) IconAction(SovraIcons.Close, "Close ${head.title}", place.onBack)
    }
}

/** How far something that scrolls fades where it goes on. */
private val SOFT_END = 28.dp

/**
 * What scrolls in here fades into its own [ground] at an end where there is more, so that a cut
 * line is never taken for the last one. To stand before the scrolling itself.
 */
internal fun Modifier.softEnds(scroll: ScrollState, ground: Color, sideways: Boolean = false, top: Boolean = true) =
    softEnds({ if (top) scroll.value else 0 }, { scroll.maxValue - scroll.value }, ground, sideways)

/** The same for a list, which knows how much there is only near its ends. */
internal fun Modifier.softEnds(list: LazyListState, ground: Color) = softEnds(
    { if (list.firstVisibleItemIndex > 0) Int.MAX_VALUE else list.firstVisibleItemScrollOffset },
    {
        val shown = list.layoutInfo
        val last = shown.visibleItemsInfo.lastOrNull()
        when {
            last == null -> 0
            last.index < shown.totalItemsCount - 1 -> Int.MAX_VALUE
            else -> last.offset + last.size + shown.afterContentPadding - shown.viewportEndOffset
        }
    },
    ground,
)

/** @param before how much is hidden before the beginning; [after] how much after the end. */
private fun Modifier.softEnds(before: () -> Int, after: () -> Int, ground: Color, sideways: Boolean = false) = drawWithContent {
    drawContent()
    val whole = if (sideways) size.width else size.height
    val soft = SOFT_END.toPx().coerceAtMost(whole / 3)
    // It grows with what is hidden, and is gone at the very end.
    fun fade(hidden: Int, edge: Float, inwards: Float) {
        val deep = minOf(soft, hidden.toFloat())
        if (deep <= 0f) return
        val inside = edge + deep * inwards
        val colours = listOf(ground, ground.copy(alpha = 0f))
        if (sideways) drawRect(Brush.horizontalGradient(colours, edge, inside), Offset(minOf(edge, inside), 0f), Size(deep, size.height))
        else drawRect(Brush.verticalGradient(colours, edge, inside), Offset(0f, minOf(edge, inside)), Size(size.width, deep))
    }
    val mirrored = sideways && layoutDirection == LayoutDirection.Rtl
    fade(if (mirrored) after() else before(), 0f, 1f)
    fade(if (mirrored) before() else after(), whole, -1f)
}

/** Something is on its way from the computer. */
@Composable
internal fun CodeWaiting(text: String, modifier: Modifier = Modifier, spinning: Boolean = true, action: (@Composable () -> Unit)? = null) = Column(
    modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.large),
    verticalArrangement = Arrangement.spacedBy(Space.medium, Alignment.CenterVertically),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    if (spinning) CircularProgressIndicator(color = LocalPalette.current.ring)
    SText(text, style = Type.body.copy(textAlign = TextAlign.Center), tone = TextTone.Secondary)
    action?.invoke()
}

/** Nothing to show here: what that means, and what to do about it. */
@Composable
internal fun NothingHere(title: String, about: String, modifier: Modifier = Modifier) = Column(
    modifier.fillMaxWidth().padding(horizontal = Space.small, vertical = Space.large),
    verticalArrangement = Arrangement.spacedBy(Space.small),
) {
    SText(title, style = Type.sectionTitle)
    SText(about, tone = TextTone.Secondary)
}

/** One ground for things that belong together. */
@Composable
internal fun OneGround(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Surface(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(20.dp),
    color = LocalPalette.current.surface,
) { Column(Modifier.fillMaxWidth(), content = content) }

/** The name over a group of rows. */
@Composable
internal fun GroupTitle(text: String, modifier: Modifier = Modifier) =
    SText(text, modifier.padding(start = Space.small, top = Space.small).semantics { heading() }, style = Type.label, tone = TextTone.Secondary)

/**
 * A row on the page itself. The chosen one is on the raised tone, and says so.
 *
 * @param lead what stands before the words; [end] what stands after them.
 */
@Composable
internal fun PageRow(
    onClick: () -> Unit, hint: String, modifier: Modifier = Modifier, chosen: Boolean = false, enabled: Boolean = true,
    lead: @Composable () -> Unit = {}, end: @Composable RowScope.() -> Unit = {}, words: @Composable ColumnScope.() -> Unit,
) = Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(Space.medium)).background(if (chosen) LocalPalette.current.hover else Color.Transparent),
    verticalAlignment = Alignment.CenterVertically,
) {
    Row(
        Modifier
            .weight(1f)
            .heightIn(min = Layout.control)
            .alpha(if (enabled) 1f else 0.6f)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = hint, onClick = onClick)
            .semantics { if (chosen) selected = true }
            .padding(horizontal = 12.dp, vertical = Space.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        lead()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.hair), content = words)
    }
    end()
}

/** Choices of which one is taken, as pills beside each other that scroll sideways. */
@Composable
internal fun PillRow(content: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(Space.small),
    content = content,
)

@Composable
internal fun ChoicePill(label: String, chosen: Boolean, enabled: Boolean, hint: String = label, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier
            .heightIn(min = Layout.control)
            .clip(RoundedCornerShape(Radius.pill))
            .background(if (chosen) p.selection else p.surface)
            .clickable(enabled = enabled, role = Role.Tab, onClickLabel = hint, onClick = onClick)
            .semantics { selected = chosen }
            .padding(horizontal = Space.medium),
        contentAlignment = Alignment.Center,
    ) { SText(label, style = Type.label, tone = if (chosen) TextTone.Link else TextTone.Secondary, maxLines = 1) }
}

/** Something runs now, where the line above the message box is what turns. */
@Composable
internal fun StillDot(place: Dp = 18.dp) = Box(Modifier.size(place), contentAlignment = Alignment.Center) {
    Box(Modifier.size(Space.small).clip(CircleShape).background(LocalPalette.current.ring))
}

/** A small turning circle beside words. */
@Composable
internal fun Spinner(size: Dp = Space.medium) =
    CircularProgressIndicator(Modifier.size(size), color = LocalPalette.current.ring, strokeWidth = 2.dp)
