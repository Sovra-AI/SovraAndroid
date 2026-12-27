/*
 * Sovra primitives for Android: text roles, buttons, surfaces, notices, rows and the
 * reply renderer. Every colour comes from `LocalPalette`.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.Block
import ai.sovra.remote.protocol.CANCEL_MODEL_CHANGE
import ai.sovra.remote.protocol.ModelChoices
import ai.sovra.remote.protocol.SHOW_MORE_MODELS
import ai.sovra.remote.protocol.cancelModelChange
import ai.sovra.remote.protocol.chooseModel
import ai.sovra.remote.protocol.parseBlocks
import ai.sovra.remote.protocol.parseInline
import ai.sovra.remote.protocol.pressInCode
import ai.sovra.remote.protocol.ref
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

enum class TextTone { Primary, Secondary, Muted, Link, Danger, Success, Warning }

@Composable
fun toneColor(tone: TextTone): Color {
    val p = LocalPalette.current
    return when (tone) {
        TextTone.Primary -> p.text
        TextTone.Secondary -> p.secondaryText
        TextTone.Muted -> p.mutedText
        TextTone.Link -> p.link
        TextTone.Danger -> p.danger
        TextTone.Success -> p.success
        TextTone.Warning -> p.warning
    }
}

@Composable
fun SText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = Type.body,
    tone: TextTone = TextTone.Primary,
    maxLines: Int = Int.MAX_VALUE,
) {
    // A colour set on the style (buttons) wins over the tone.
    val color = if (style.color != Color.Unspecified) style.color else toneColor(tone)
    androidx.compose.material3.Text(text, modifier, color = color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

enum class ButtonVariant { Primary, Secondary, Ghost, Danger }

@Composable
fun SButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ButtonVariant = ButtonVariant.Secondary,
    compact: Boolean = false,
    enabled: Boolean = true,
    hint: String? = null,
    /** Read aloud instead of the label, for a button that must say what it acts on ("Allow, Session 2, Fix login"). */
    says: String? = null,
    /** Why it cannot be used, read aloud with it while it is unavailable: a grey button alone gives no reason. */
    whyNot: String? = null,
) {
    val p = LocalPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(Radius.button)
    val foreground = when (variant) {
        ButtonVariant.Primary -> p.primaryForeground
        ButtonVariant.Danger -> p.danger
        ButtonVariant.Ghost -> p.link
        ButtonVariant.Secondary -> p.text
    }
    var base = modifier
        .heightIn(min = Layout.control)
        .clip(shape)
    base = when (variant) {
        ButtonVariant.Primary -> base.background(p.primaryGradient).then(if (pressed) Modifier.background(Color.Black.copy(alpha = 0.15f)) else Modifier)
        ButtonVariant.Secondary -> base.background(if (pressed) p.hover else p.surface).border(1.dp, p.border, shape)
        ButtonVariant.Danger -> base.background(if (pressed) p.hover else p.surface).border(1.dp, p.danger, shape)
        ButtonVariant.Ghost -> base.background(if (pressed) p.selection else Color.Transparent)
    }
    Box(
        Modifier
            .alpha(if (enabled) 1f else 0.5f)
            .then(base)
            .clickable(interaction, null, enabled = enabled, role = Role.Button, onClickLabel = hint, onClick = onClick)
            .then(if (says != null) Modifier.semantics { contentDescription = says } else Modifier)
            .then(if (!enabled && whyNot != null) Modifier.semantics { stateDescription = whyNot } else Modifier)
            .padding(horizontal = if (compact) 12.dp else Space.medium, vertical = Space.small),
        contentAlignment = Alignment.Center,
    ) {
        SText(label, style = Type.label.copy(color = foreground, textAlign = TextAlign.Center))
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, subtle: Boolean = false, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    Column(
        modifier
            .clip(shape)
            .background(if (subtle) p.hover else p.surface)
            .border(1.dp, p.border, shape)
            .padding(Space.medium),
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) { content() }
}

@Composable
fun NoticeBanner(tone: Tone, text: String, onDismiss: (() -> Unit)? = null) {
    val p = LocalPalette.current
    val accent = when (tone) {
        Tone.Info -> p.link
        Tone.Success -> p.success
        Tone.Warning -> p.warning
        Tone.Danger -> p.danger
    }
    val shape = RoundedCornerShape(Radius.button)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.surface)
            .border(1.dp, p.border, shape)
            .then(if (onDismiss != null) Modifier.clickable(onClickLabel = "Dismiss", onClick = onDismiss) else Modifier),
    ) {
        Box(Modifier.width(3.dp).heightIn(min = 44.dp).background(accent))
        SText(text, Modifier.padding(12.dp).weight(1f), style = Type.caption)
    }
}

@Composable
fun StatusDot(color: Color) = Box(Modifier.size(8.dp).clip(CircleShape).background(color))

@Composable
fun SearchBox(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearch: (() -> Unit)? = null,
    /** What the box is for, when it is not a search (a folder's path). */
    icon: androidx.compose.ui.graphics.vector.ImageVector = SovraIcons.Search,
    clearLabel: String = "Clear search",
    enabled: Boolean = true,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.button)
    Row(
        modifier
            .heightIn(min = Layout.control)
            .clip(shape)
            .background(p.surface)
            .border(1.dp, p.controlBorder, shape)
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        SIcon(icon, null, tint = p.mutedText, size = 18.dp)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) SText(placeholder, tone = TextTone.Muted, maxLines = 1)
            BasicTextField(
                value, onChange,
                Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
                enabled = enabled,
                singleLine = true,
                textStyle = Type.body.copy(color = p.text),
                cursorBrush = SolidColor(p.ring),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
            )
        }
        if (value.isNotEmpty()) {
            Box(
                Modifier.size(44.dp).semantics { contentDescription = clearLabel }.clickable(enabled = enabled, onClickLabel = clearLabel, role = Role.Button) { onChange("") },
                contentAlignment = Alignment.Center,
            ) { SIcon(SovraIcons.Close, null, tint = p.secondaryText, size = 18.dp) }
        } else {
            Box(Modifier.width(12.dp))
        }
    }
}

/** A tappable list row with an optional icon, a title, optional subtitle and a chevron. */
@Composable
fun ListRow(
    title: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    hint: String? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    chevron: Boolean = true,
    selected: Boolean = false,
    badge: String? = null,
    titleMaxLines: Int = 2,
    subtitleMaxLines: Int = 2,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Layout.control + 12.dp)
            .clip(shape)
            .background(if (selected) p.selection else p.surface)
            .border(1.dp, if (selected) p.ring else p.border, shape)
            .semantics { this.selected = selected }
            .alpha(if (enabled) 1f else 0.6f)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = hint, onClick = onClick)
            .padding(horizontal = Space.medium, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(p.selection), contentAlignment = Alignment.Center) {
                SIcon(icon, null, tint = p.link, size = 20.dp)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SText(title, style = Type.label, maxLines = titleMaxLines)
            if (!subtitle.isNullOrBlank()) SText(subtitle, style = Type.caption, tone = TextTone.Secondary, maxLines = subtitleMaxLines)
        }
        if (!badge.isNullOrBlank()) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(p.selection)
                    .padding(horizontal = Space.small, vertical = 2.dp),
            ) {
                SText(badge, style = Type.caption.copy(fontWeight = FontWeight.SemiBold), tone = TextTone.Link, maxLines = 1)
            }
        }
        if (chevron) SIcon(SovraIcons.Chevron, null, tint = p.mutedText, size = 18.dp)
    }
}

/** Choices stack when their full labels no longer fit beside one another. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.button + 2.dp)).background(p.hover).padding(3.dp),
    ) {
        val cellWidth = with(density) { (maxWidth / options.size.coerceAtLeast(1) - Space.small * 2).toPx() }
        val stacked = options.any { textMeasurer.measure(AnnotatedString(it), Type.label).size.width > cellWidth }
        val choice: @Composable (Int, String, Modifier) -> Unit = { index, label, itemModifier ->
            val chosen = index == selected
            Box(
                itemModifier.heightIn(min = Layout.control).clip(RoundedCornerShape(Radius.button))
                    .background(if (chosen) p.surface else Color.Transparent)
                    .clickable(role = Role.Tab, onClickLabel = label) { onSelect(index) }
                    .semantics { this.selected = chosen }
                    .padding(horizontal = Space.small, vertical = Space.small),
                contentAlignment = Alignment.Center,
            ) {
                SText(label, style = Type.label.copy(textAlign = TextAlign.Center), tone = if (chosen) TextTone.Primary else TextTone.Secondary)
            }
        }
        if (stacked) {
            Column { options.forEachIndexed { index, label -> choice(index, label, Modifier.fillMaxWidth()) } }
        } else {
            Row { options.forEachIndexed { index, label -> choice(index, label, Modifier.weight(1f)) } }
        }
    }
}

@Composable
private fun inline(text: String, bold: Boolean = false) = buildAnnotatedString {
    val p = LocalPalette.current
    for (span in parseInline(text)) {
        withStyle(
            SpanStyle(
                fontWeight = if (span.bold || bold) FontWeight.Bold else null,
                fontStyle = if (span.italic) FontStyle.Italic else null,
                fontFamily = if (span.code) FontFamily.Monospace else null,
                textDecoration = if (span.strike) TextDecoration.LineThrough else null,
                background = if (span.code) p.codeBackground else Color.Unspecified,
            ),
        ) { append(span.text) }
    }
}

/** Sovra's replies (a safe Markdown subset) in the app's type roles. */
@Composable
fun Markdown(text: String) {
    val p = LocalPalette.current
    val blocks = remember(text) { parseBlocks(text) }
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
            for (block in blocks) when (block) {
                is Block.Heading -> androidx.compose.material3.Text(
                    inline(block.text), Modifier.semantics { heading() }, color = p.text,
                    style = if (block.level <= 2) Type.sectionTitle else Type.label,
                )
                is Block.Paragraph -> androidx.compose.material3.Text(inline(block.text), color = p.text, style = Type.body)
                is Block.Bullets -> Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                    block.items.forEachIndexed { index, item ->
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                            SText(if (block.ordered) "${index + 1}." else "•", tone = TextTone.Secondary)
                            androidx.compose.material3.Text(inline(item), Modifier.weight(1f), color = p.text, style = Type.body)
                        }
                    }
                }
                is Block.Quote -> Row(
                    Modifier.height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                ) {
                    Box(
                        Modifier
                            .width(Space.hair)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(Radius.small))
                            .background(p.border),
                    )
                    androidx.compose.material3.Text(inline(block.text), Modifier.weight(1f), color = p.text, style = Type.body)
                }
                is Block.Code -> Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(p.codeBackground),
                ) {
                    block.language?.let { lang ->
                        SText(
                            lang,
                            Modifier.padding(start = Space.small, top = Space.compact, end = Space.small),
                            style = Type.caption,
                            tone = TextTone.Muted,
                            maxLines = 1,
                        )
                    }
                    Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        androidx.compose.material3.Text(block.text, Modifier.padding(Space.small), color = p.text, style = Type.body.copy(fontFamily = FontFamily.Monospace))
                    }
                }
                is Block.Table -> Box(Modifier.horizontalScroll(rememberScrollState())) {
                    Column(Modifier.border(1.dp, p.border, RoundedCornerShape(Radius.card)).clip(RoundedCornerShape(Radius.card))) {
                        (listOf(block.header) + block.rows).forEachIndexed { rowIndex, row ->
                            Row(Modifier.background(if (rowIndex == 0) p.hover else Color.Transparent)) {
                                row.forEach { cell ->
                                    androidx.compose.material3.Text(
                                        inline(cell, bold = rowIndex == 0), Modifier.width(140.dp).padding(Space.small), color = p.text, style = Type.caption,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RowScope.Spacer(weight: Float = 1f) = Box(Modifier.weight(weight))

@Composable
fun VSpace(height: androidx.compose.ui.unit.Dp) = Box(Modifier.height(height))

@Composable
fun Logo(size: androidx.compose.ui.unit.Dp) {
    androidx.compose.foundation.Image(
        androidx.compose.ui.res.painterResource(ai.sovra.remote.R.mipmap.ic_launcher_foreground),
        "Sovra",
        Modifier.size(size).clip(CircleShape).background(LocalPalette.current.dark.let { androidx.compose.ui.graphics.Color(0xFF111216) }),
    )
}

/** Keeps content at a comfortable reading width, centred, on any screen. */
@Composable
fun Readable(modifier: Modifier = Modifier, maxWidth: androidx.compose.ui.unit.Dp = Layout.readable, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = maxWidth).fillMaxWidth()) { content() }
    }
}

/**
 * Pull down to ask the computer for a new view of this screen.
 * The content has to scroll (`LazyColumn` or `verticalScroll`) so the gesture is recognized,
 * including when the page is shorter than the screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PullToUpdate(
    onUpdate: suspend () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(onUpdate)
    val palette = LocalPalette.current
    val refreshState = rememberPullToRefreshState()
    var refreshing by remember { mutableStateOf(false) }
    fun begin() {
        if (refreshing) return
        refreshing = true
        scope.launch {
            try {
                latest()
            } finally {
                refreshing = false
            }
        }
    }
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = ::begin,
        modifier = modifier.semantics {
            customActions = listOf(CustomAccessibilityAction("Update", action = {
                begin()
                true
            }))
        },
        state = refreshState,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = refreshState,
                isRefreshing = refreshing,
                modifier = Modifier.align(Alignment.TopCenter),
                containerColor = palette.surface,
                color = palette.link,
            )
        },
        content = content,
    )
}

/** A round icon-only button with a full 44 dp touch target and a spoken label. */
@Composable
fun IconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    background: Color = Color.Transparent,
    tint: Color = LocalPalette.current.text,
    size: androidx.compose.ui.unit.Dp = Layout.control,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(background)
            .alpha(if (enabled) 1f else 0.4f)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { SIcon(icon, null, tint = tint, size = size * 0.5f) }
}

/** The chat model, or the Code project's model: the names the computer offers, each a tap. */
@Composable
fun ModelChoiceCard(store: RemoteStore, models: ModelChoices, listName: String, busy: Boolean = false) {
    Card {
        if (models.open) {
            SText(listName, Modifier.semantics { heading() }, style = Type.label)
            models.empty?.let { SText(it) }
            if (models.choices.isEmpty() && models.empty == null) {
                SText("Getting the choices from your computer…", style = Type.caption, tone = TextTone.Secondary)
            }
            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                models.choices.forEach { choice ->
                    SButton(
                        choice.label,
                        { store.launch { store.perform { chooseModel(it, listName, choice.label) } } },
                        Modifier.fillMaxWidth(),
                        variant = if (choice.chosen) ButtonVariant.Primary else ButtonVariant.Secondary,
                        enabled = !busy,
                        hint = if (choice.chosen) "In use" else "Choose ${choice.label}",
                    )
                }
                models.more?.let { more ->
                    SButton(SHOW_MORE_MODELS, { store.launch { store.perform { pressInCode(it, more.ref()) } } }, Modifier.fillMaxWidth(), enabled = !busy)
                }
            }
            SButton(
                CANCEL_MODEL_CHANGE,
                { store.launch { store.perform { cancelModelChange(it, listName) } } },
                Modifier.fillMaxWidth(),
                variant = ButtonVariant.Ghost,
                enabled = !busy,
            )
        } else {
            val opener = models.opener
            if (opener != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    Column(Modifier.weight(1f)) {
                        SText(models.current ?: listName, style = Type.label)
                        SText("In use", style = Type.caption, tone = TextTone.Secondary)
                    }
                    SButton("Change", { store.launch { store.perform { pressInCode(it, opener.ref()) } } }, compact = true, enabled = !busy, hint = opener.label ?: "Change the model")
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------
// Staying on the newest content
// ---------------------------------------------------------------------------------------

/** Far enough past the top of the last item to show its end. */
private const val END = 1_000_000

/**
 * Whether a view that follows its newest content keeps doing so. A view at its end follows.
 * Away from the end only the reader decides: content that grows under a reader who has not
 * moved never stops the following, and never pulls back a reader who went up to read.
 */
internal fun followsAfter(following: Boolean, moved: Boolean, atEnd: Boolean): Boolean =
    atEnd || (following && !moved)

/** Our own scroll gives way to the reader's finger; only our own cancellation ends the work. */
private suspend fun yieldingToReader(scroll: suspend () -> Unit) {
    try {
        scroll()
    } catch (_: CancellationException) {
        currentCoroutineContext().ensureActive()
    }
}

/**
 * Keeps a conversation on its newest content until the reader scrolls away from it, and
 * again once they come back to the end. Use [rememberFollowEnd], and give the list
 * `Modifier.nestedScroll(follow)`.
 */
@Stable
class FollowEnd(private val list: LazyListState) : NestedScrollConnection {
    var following by mutableStateOf(true)
        private set

    /** The reader asked for the newest content, for example by sending a message. */
    fun resume() {
        following = true
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f) following = !list.canScrollForward
        return Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (consumed.y != 0f) following = !list.canScrollForward
        return Velocity.Zero
    }

    /** Shows the end of the last item, however long it is. */
    suspend fun toEnd() {
        following = true
        val last = list.layoutInfo.totalItemsCount - 1
        if (last >= 0) yieldingToReader { list.scrollToItem(last, END) }
    }

    private data class Facts(
        val following: Boolean, val scrolling: Boolean, val items: Int, val viewportEnd: Int,
        val lastIndex: Int?, val lastBottom: Int?, val top: Any?, val topOffset: Int?,
    )

    private fun facts(): Facts {
        val layout = list.layoutInfo
        val first = layout.visibleItemsInfo.firstOrNull()
        val last = layout.visibleItemsInfo.lastOrNull()
        return Facts(
            following, list.isScrollInProgress, layout.totalItemsCount, layout.viewportEndOffset,
            last?.index, last?.let { it.offset + it.size }, first?.key, first?.offset,
        )
    }

    /**
     * Watches the layout: new items, a growing last item, the keyboard or a pinned card taking
     * room. A scroll that did not come from a finger (a screen reader's) is seen here as a
     * scroll that ended with the top of the view somewhere else. The computer sends only the
     * messages it shows, so the top changing with no scroll is new content, not the reader.
     */
    internal suspend fun run() {
        var rest: Pair<Any?, Int?>? = null
        var scrolled = false
        snapshotFlow { facts() }.collect { now ->
            if (now.scrolling) {
                scrolled = true
                return@collect
            }
            val moved = scrolled && rest != null && (now.top to now.topOffset) != rest
            scrolled = false
            following = followsAfter(following, moved, atEnd = !list.canScrollForward)
            if (following && list.canScrollForward) toEnd()
            rest = list.layoutInfo.visibleItemsInfo.firstOrNull().let { it?.key to it?.offset }
        }
    }
}

/** A [FollowEnd] for [list] that starts on the newest content again when [conversation] changes. */
@Composable
fun rememberFollowEnd(list: LazyListState, conversation: Any?): FollowEnd {
    val follow = remember(list, conversation) { FollowEnd(list) }
    LaunchedEffect(follow) { follow.run() }
    return follow
}

/**
 * A scroll position for text whose newest lines are last (a log, what a command printed):
 * it opens at the end and stays there while lines arrive, unless the reader scrolled up.
 */
@Composable
fun rememberEndScroll(): ScrollState {
    val scroll = rememberScrollState()
    LaunchedEffect(scroll) {
        var following = true
        var rest: Int? = null
        snapshotFlow { Triple(scroll.value, scroll.maxValue, scroll.isScrollInProgress) }.collect { (value, max, scrolling) ->
            // Until it is measured the end is unknown.
            if (scrolling || max == Int.MAX_VALUE) return@collect
            following = followsAfter(following, moved = rest != null && value != rest, atEnd = value >= max)
            if (following && value < max) yieldingToReader { scroll.scrollTo(max) }
            rest = scroll.value
        }
    }
    return scroll
}
