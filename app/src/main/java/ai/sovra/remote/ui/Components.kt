/*
 * Sovra primitives for Android: text roles, buttons, tonal surfaces, grouped sections/rows,
 * notices, controls and the rich Markdown reply renderer. Every colour comes from `LocalPalette`.
 * What has a ground of its own has no outline and no shadow: its tone tells it apart.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.CANCEL_MODEL_CHANGE
import ai.sovra.remote.protocol.ModelChoices
import ai.sovra.remote.protocol.RichBlock
import ai.sovra.remote.protocol.SHOW_MORE_MODELS
import ai.sovra.remote.protocol.cancelModelChange
import ai.sovra.remote.protocol.chooseModel
import ai.sovra.remote.protocol.parseRichBlocks
import ai.sovra.remote.protocol.parseRichInline
import ai.sovra.remote.protocol.pressInCode
import ai.sovra.remote.protocol.ref
import ai.sovra.remote.protocol.safeLinkUrl
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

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
    /** For words that are cut, and can be shown in full. */
    onCut: (() -> Unit)? = null,
) {
    // A colour set on the style (buttons) wins over the tone.
    val color = if (style.color != Color.Unspecified) style.color else toneColor(tone)
    androidx.compose.material3.Text(
        text, modifier, color = color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        onTextLayout = onCut?.let { cut -> { if (it.hasVisualOverflow) cut() } },
    )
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
    pill: Boolean = false,
) {
    val p = LocalPalette.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(if (pill) Radius.pill else Radius.field)
    val foreground = when (variant) {
        ButtonVariant.Primary -> p.primaryForeground
        ButtonVariant.Danger -> p.danger
        ButtonVariant.Ghost -> p.link
        ButtonVariant.Secondary -> p.text
    }
    val rippleColor = if (variant == ButtonVariant.Primary) p.primaryForeground else p.ring
    val surfaceModifier = when (variant) {
        ButtonVariant.Primary -> Modifier
            .clip(shape)
            .background(p.primaryGradient)
        ButtonVariant.Secondary -> Modifier
            .clip(shape)
            .background(p.buttonGround)
        ButtonVariant.Danger -> Modifier
            .clip(shape)
            .background(p.removedBackground)
        ButtonVariant.Ghost -> Modifier
            .clip(shape)
            .background(Color.Transparent)
    }
    Box(
        modifier
            .heightIn(min = Layout.control)
            .alpha(if (enabled) 1f else 0.45f)
            .then(surfaceModifier)
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = rippleColor),
                enabled = enabled,
                role = Role.Button,
                onClickLabel = hint,
                onClick = onClick,
            )
            .then(if (says != null) Modifier.semantics { contentDescription = says } else Modifier)
            .then(if (!enabled && whyNot != null) Modifier.semantics { stateDescription = whyNot } else Modifier)
            .padding(horizontal = if (compact) 14.dp else Space.medium, vertical = Space.small),
        contentAlignment = Alignment.Center,
    ) {
        SText(label, style = Type.label.copy(color = foreground, textAlign = TextAlign.Center))
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, subtle: Boolean = false, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(Radius.card),
        color = if (subtle) p.surfaceContainerHigh else p.surfaceContainerLow,
    ) {
        Column(
            Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) { content() }
    }
}

/** Position of a row inside a lazily rendered grouped section. */
enum class GroupPosition { Single, First, Middle, Last }

/** Corner shape matching a row's position in a grouped section. */
fun groupShape(position: GroupPosition, radius: Dp = Radius.card): RoundedCornerShape = when (position) {
    GroupPosition.Single -> RoundedCornerShape(radius)
    GroupPosition.First -> RoundedCornerShape(topStart = radius, topEnd = radius)
    GroupPosition.Middle -> RoundedCornerShape(0.dp)
    GroupPosition.Last -> RoundedCornerShape(bottomStart = radius, bottomEnd = radius)
}

/** Computes [GroupPosition] for item at [index] in a list of [count] items. */
fun groupPosition(index: Int, count: Int): GroupPosition = when {
    count <= 1 -> GroupPosition.Single
    index == 0 -> GroupPosition.First
    index == count - 1 -> GroupPosition.Last
    else -> GroupPosition.Middle
}

/**
 * Tonal grouped container for settings, lists and actions — replaces stacks of isolated
 * bordered slabs with one cohesive rounded surface.
 */
@Composable
fun GroupedSection(
    modifier: Modifier = Modifier,
    header: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalPalette.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.snug)) {
        if (!header.isNullOrBlank()) {
            SText(
                header,
                Modifier.padding(horizontal = Space.small).semantics { heading() },
                style = Type.label,
                tone = TextTone.Secondary,
            )
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(Radius.card),
            color = p.surfaceContainerLow,
        ) {
            Column(Modifier.fillMaxWidth(), content = content)
        }
        if (!footer.isNullOrBlank()) {
            SText(
                footer,
                Modifier.padding(horizontal = Space.small),
                style = Type.caption,
                tone = TextTone.Muted,
            )
        }
    }
}

/**
 * How much is left to see of a row that cannot be pressed now, such as while the connection is
 * lost. It is dimmed once and by itself, never by the page around it as well: its name still reads
 * at 4.5:1 and its quiet line at 3:1, in both themes. The iPhone app has the same.
 */
internal const val WAITING = 0.8f

/**
 * Seamless row for [GroupedSection] or (via [position]) a `LazyColumn` grouped card.
 * Enforces a 48 dp minimum touch target and ripple feedback. Its own space sets it apart from
 * the next: there is no line.
 */
@Composable
fun GroupedRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleTone: TextTone = TextTone.Secondary,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    iconBackground: Color? = null,
    badge: String? = null,
    chevron: Boolean = false,
    selected: Boolean = false,
    enabled: Boolean = true,
    hint: String? = null,
    titleMaxLines: Int = 2,
    subtitleMaxLines: Int = 2,
    position: GroupPosition? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    val rowShape = if (position != null) groupShape(position) else RoundedCornerShape(0.dp)
    val background = when {
        selected -> p.selection
        position != null -> p.surfaceContainerLow
        else -> Color.Transparent
    }
    val rowModifier = modifier
        .fillMaxWidth()
        .clip(rowShape)
        .background(background)
    Column(rowModifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Layout.control)
                .alpha(if (enabled) 1f else WAITING)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            enabled = enabled,
                            role = Role.Button,
                            onClickLabel = hint,
                            onClick = onClick,
                        )
                    } else {
                        Modifier
                    },
                )
                .then(if (selected) Modifier.semantics { this.selected = true } else Modifier)
                .padding(horizontal = Space.medium, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(iconBackground ?: p.selection),
                    contentAlignment = Alignment.Center,
                ) {
                    SIcon(icon, null, tint = iconTint ?: p.link, size = 19.dp)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SText(title, style = Type.body.copy(fontWeight = FontWeight.Medium), maxLines = titleMaxLines)
                if (!subtitle.isNullOrBlank()) {
                    SText(subtitle, style = Type.caption, tone = subtitleTone, maxLines = subtitleMaxLines)
                }
            }
            if (!badge.isNullOrBlank()) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(p.selection)
                        .padding(horizontal = Space.small, vertical = 3.dp),
                ) {
                    SText(badge, style = Type.caption.copy(fontWeight = FontWeight.SemiBold), tone = TextTone.Link, maxLines = 1)
                }
            }
            if (trailing != null) trailing()
            if (chevron) SIcon(SovraIcons.Chevron, null, tint = p.mutedText, size = 18.dp)
        }
    }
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
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.field),
        // Opaque: in Chat it stands over the conversation.
        color = if (tone == Tone.Warning) p.warningGround else accent.copy(alpha = if (p.dark) 0.14f else 0.09f).compositeOver(p.canvas),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Layout.control)
                .then(if (onDismiss != null) Modifier.clickable(onClickLabel = "Dismiss", onClick = onDismiss) else Modifier)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (tone) {
                Tone.Success -> SIcon(SovraIcons.Check, null, size = 18.dp, tint = accent)
                Tone.Warning, Tone.Danger -> SIcon(SovraIcons.Alert, null, size = 18.dp, tint = accent)
                Tone.Info -> Box(
                    Modifier
                        .size(18.dp)
                        .border(1.5.dp, accent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    SText(
                        "i",
                        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = accent, lineHeight = 12.sp),
                    )
                }
            }
            // One that can be hidden came up by itself: a screen reader says it without being led to it.
            val said = if (onDismiss != null) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier
            SText(text, Modifier.weight(1f).then(said), style = Type.caption)
            if (onDismiss != null) {
                SIcon(SovraIcons.Close, "Dismiss", size = 16.dp, tint = p.secondaryText)
            }
        }
    }
}

@Composable
fun StatusDot(color: Color) = Box(Modifier.size(8.dp).clip(CircleShape).background(color))

/**
 * The look of a box to type in. It has an edge that is seen wherever it stands: with a tone alone
 * it is lost in a card of the same tone and reads as plain words. The message boxes in Chat and
 * Code do without: they stand on the page itself, always in the same place.
 */
fun Modifier.typingBox(p: Palette, shape: Shape, ground: Color = p.surfaceContainerLow): Modifier =
    clip(shape).background(ground).border(1.dp, p.controlBorder, shape)

@Composable
fun SearchBox(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearch: (() -> Unit)? = null,
    /** What the box is for, when it is not a search (a folder's path). */
    icon: ImageVector = SovraIcons.Search,
    clearLabel: String = "Clear search",
    enabled: Boolean = true,
    /** Read aloud instead of [placeholder], where a few more words help. */
    says: String = placeholder,
) {
    val p = LocalPalette.current
    Row(
        modifier
            .heightIn(min = Layout.control)
            .typingBox(p, RoundedCornerShape(Radius.field))
            .padding(start = Space.medium),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        SIcon(icon, null, tint = p.mutedText, size = 18.dp)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) SText(placeholder, tone = TextTone.Muted, maxLines = 1)
            BasicTextField(
                value, onChange,
                Modifier.fillMaxWidth().semantics { contentDescription = says },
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
                Modifier
                    .size(Layout.control)
                    .clip(CircleShape)
                    .semantics { contentDescription = clearLabel }
                    .clickable(enabled = enabled, onClickLabel = clearLabel, role = Role.Button) { onChange("") },
                contentAlignment = Alignment.Center,
            ) { SIcon(SovraIcons.Close, null, tint = p.secondaryText, size = 18.dp) }
        } else {
            Box(Modifier.width(14.dp))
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
    icon: ImageVector? = null,
    chevron: Boolean = true,
    selected: Boolean = false,
    badge: String? = null,
    titleMaxLines: Int = 2,
    subtitleMaxLines: Int = 2,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.card),
        color = if (selected) p.selection else p.surfaceContainerLow,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Layout.control + 8.dp)
                .semantics { this.selected = selected }
                .alpha(if (enabled) 1f else WAITING)
                .clickable(enabled = enabled, role = Role.Button, onClickLabel = hint, onClick = onClick)
                .padding(horizontal = Space.medium, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(p.selection), contentAlignment = Alignment.Center) {
                    SIcon(icon, null, tint = p.link, size = 19.dp)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SText(title, style = Type.body.copy(fontWeight = FontWeight.Medium), maxLines = titleMaxLines)
                if (!subtitle.isNullOrBlank()) SText(subtitle, style = Type.caption, tone = TextTone.Secondary, maxLines = subtitleMaxLines)
            }
            if (!badge.isNullOrBlank()) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(p.selection)
                        .padding(horizontal = Space.small, vertical = 3.dp),
                ) {
                    SText(badge, style = Type.caption.copy(fontWeight = FontWeight.SemiBold), tone = TextTone.Link, maxLines = 1)
                }
            }
            if (chevron) SIcon(SovraIcons.Chevron, null, tint = p.mutedText, size = 18.dp)
        }
    }
}

/** Choices stack when their full labels no longer fit beside one another. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val p = LocalPalette.current
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else WAITING)
            .clip(RoundedCornerShape(Radius.field))
            .background(p.surfaceContainerHigh)
            .padding(3.dp),
    ) {
        val cellWidth = with(density) { (maxWidth / options.size.coerceAtLeast(1) - Space.small * 2).toPx() }
        val stacked = options.any { textMeasurer.measure(AnnotatedString(it), Type.label).size.width > cellWidth }
        val itemShape = RoundedCornerShape(Radius.field - 3.dp)
        val choice: @Composable (Int, String, Modifier) -> Unit = { index, label, itemModifier ->
            val chosen = index == selected
            Box(
                itemModifier
                    .heightIn(min = Layout.control)
                    .clip(itemShape)
                    // The chosen one stands forward: lighter than its ground in both themes.
                    .background(if (!chosen) Color.Transparent else if (p.dark) p.surfaceContainerHighest else p.canvas)
                    .clickable(enabled = enabled, role = Role.Tab, onClickLabel = label) { onSelect(index) }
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
private fun richInline(
    text: String,
    bold: Boolean = false,
    mutedStrike: Boolean = false,
): AnnotatedString {
    val p = LocalPalette.current
    val uriHandler = LocalUriHandler.current
    val linkStyle = TextLinkStyles(
        style = SpanStyle(
            color = p.link,
            textDecoration = TextDecoration.Underline,
            fontWeight = FontWeight.Medium,
        ),
    )
    return buildAnnotatedString {
        for (span in parseRichInline(text)) {
            val safeUrl = span.url?.let(::safeLinkUrl)
            val style = SpanStyle(
                fontWeight = if (span.bold || bold) FontWeight.Bold else null,
                fontStyle = if (span.italic) FontStyle.Italic else null,
                fontFamily = if (span.code) FontFamily.Monospace else null,
                textDecoration = if (span.strike || mutedStrike) TextDecoration.LineThrough else null,
                background = if (span.code) p.codeBackground else Color.Unspecified,
                color = if (mutedStrike && safeUrl == null) p.secondaryText else Color.Unspecified,
            )
            if (safeUrl != null) {
                withLink(
                    LinkAnnotation.Clickable(
                        tag = safeUrl,
                        styles = linkStyle,
                        linkInteractionListener = {
                            runCatching { uriHandler.openUri(safeUrl) }
                        },
                    ),
                ) {
                    withStyle(style) { append(span.text) }
                }
            } else {
                withStyle(style) { append(span.text) }
            }
        }
    }
}

@Composable
private fun CodeBlock(text: String, language: String?, selectable: Boolean) {
    val p = LocalPalette.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var copied by remember(text) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2000L)
            copied = false
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.control),
        color = p.codeBackground,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(p.surfaceContainerHigh.copy(alpha = if (p.dark) 0.55f else 0.7f))
                    .padding(start = 14.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SText(
                    language?.lowercase() ?: "code",
                    style = Type.caption.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium),
                    tone = TextTone.Muted,
                    maxLines = 1,
                )
                Row(
                    Modifier
                        .heightIn(min = Layout.control)
                        .clip(RoundedCornerShape(Radius.button))
                        .clickable(
                            role = Role.Button,
                            onClickLabel = if (copied) "Copied code" else "Copy code",
                        ) {
                            clipboard.setText(AnnotatedString(text))
                            copied = true
                        }
                        .semantics { contentDescription = if (copied) "Copied code" else "Copy code" }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.compact),
                ) {
                    if (copied) {
                        SIcon(SovraIcons.Check, null, size = 15.dp, tint = p.success)
                        SText("Copied", style = Type.caption.copy(fontWeight = FontWeight.SemiBold), tone = TextTone.Success)
                    } else {
                        SIcon(SovraIcons.Document, null, size = 15.dp, tint = p.secondaryText)
                        SText("Copy", style = Type.caption.copy(fontWeight = FontWeight.SemiBold), tone = TextTone.Secondary)
                    }
                }
            }
            Selectable(selectable) {
                Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    androidx.compose.material3.Text(
                        text,
                        Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        color = p.text,
                        style = Type.caption.copy(
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                            fontFamily = FontFamily.Monospace,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskCheckGlyph(checked: Boolean) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(5.dp)
    Box(
        Modifier
            .padding(top = 2.dp)
            .size(18.dp)
            .clip(shape)
            .background(if (checked) p.primary else Color.Transparent)
            .border(1.5.dp, if (checked) p.primary else p.controlBorder, shape)
            .semantics { stateDescription = if (checked) "Completed" else "Not completed" },
        contentAlignment = Alignment.Center,
    ) {
        if (checked) SIcon(SovraIcons.Check, null, size = 13.dp, tint = p.primaryForeground)
    }
}

/** Its words can be selected, unless something around it [selects] already: the inner container would win. */
@Composable
private fun Selectable(selects: Boolean, content: @Composable () -> Unit) = if (selects) SelectionContainer(content = content) else content()

/**
 * Sovra's replies (a safe Markdown subset) in the app's type roles.
 *
 * @param selectable each block selects on its own. False inside a `SelectionContainer`, where a
 *   selection runs from one block into the next.
 */
@Composable
fun Markdown(text: String, selectable: Boolean = true) {
    val p = LocalPalette.current
    val blocks = remember(text) { parseRichBlocks(text) }
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        for (block in blocks) when (block) {
            is RichBlock.Heading -> Selectable(selectable) {
                androidx.compose.material3.Text(
                    richInline(block.text),
                    Modifier.semantics { heading() },
                    color = p.text,
                    style = when {
                        block.level <= 1 -> Type.title
                        block.level == 2 -> Type.sectionTitle
                        else -> Type.label.copy(fontSize = 15.sp, lineHeight = 21.sp)
                    },
                )
            }
            is RichBlock.Paragraph -> Selectable(selectable) {
                androidx.compose.material3.Text(richInline(block.text), color = p.text, style = Type.body)
            }
            is RichBlock.ListBlock -> Selectable(selectable) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                    block.items.forEach { item ->
                        val indent = (item.depth * 18).dp.coerceAtMost(72.dp)
                        Row(
                            Modifier.fillMaxWidth().padding(start = indent),
                            horizontalArrangement = Arrangement.spacedBy(Space.small),
                            verticalAlignment = Alignment.Top,
                        ) {
                            when {
                                item.checked != null -> TaskCheckGlyph(item.checked)
                                item.ordered -> SText("${item.orderIndex}.", tone = TextTone.Secondary, style = Type.body)
                                else -> {
                                    val glyph = when (item.depth % 3) {
                                        0 -> "•"
                                        1 -> "◦"
                                        else -> "▪"
                                    }
                                    SText(glyph, tone = TextTone.Secondary, style = Type.body)
                                }
                            }
                            androidx.compose.material3.Text(
                                richInline(item.text, mutedStrike = item.checked == true),
                                Modifier.weight(1f),
                                color = p.text,
                                style = Type.body,
                            )
                        }
                    }
                }
            }
            is RichBlock.Quote -> Selectable(selectable) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .clip(RoundedCornerShape(Radius.button))
                        .background(p.surfaceContainerLow.copy(alpha = 0.65f))
                        .padding(end = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(Radius.small))
                            .background(p.ring.copy(alpha = 0.45f)),
                    )
                    androidx.compose.material3.Text(
                        richInline(block.text),
                        Modifier.weight(1f).padding(vertical = 8.dp),
                        color = p.secondaryText,
                        style = Type.body,
                    )
                }
            }
            is RichBlock.Rule -> HorizontalDivider(
                Modifier.padding(vertical = Space.compact),
                thickness = 1.dp,
                color = p.border,
            )
            is RichBlock.Code -> CodeBlock(block.text, block.language, selectable)
            is RichBlock.Table -> Selectable(selectable) {
                val columnCount = maxOf(block.header.size, block.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val evenWidth = maxWidth / columnCount
                    val cellWidth = if (evenWidth >= 104.dp) evenWidth.coerceAtMost(320.dp) else 116.dp
                    Box(Modifier.horizontalScroll(rememberScrollState())) {
                        Surface(
                            shape = RoundedCornerShape(Radius.control),
                            color = p.surfaceContainerLow,
                        ) {
                            Column {
                                (listOf(block.header) + block.rows).forEachIndexed { rowIndex, row ->
                                    Row(Modifier.background(if (rowIndex == 0) p.surfaceContainerHigh else Color.Transparent)) {
                                        for (col in 0 until columnCount) {
                                            val cell = row.getOrElse(col) { "" }
                                            androidx.compose.material3.Text(
                                                richInline(cell, bold = rowIndex == 0),
                                                Modifier.width(cellWidth).padding(horizontal = 12.dp, vertical = 9.dp),
                                                color = p.text,
                                                style = Type.caption,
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
    }
}
@Composable
fun RowScope.Spacer(weight: Float = 1f) = Box(Modifier.weight(weight))

@Composable
fun VSpace(height: Dp) = Box(Modifier.height(height))

/** The bird on its circle, where Sovra introduces itself. */
@Composable
fun Logo(size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(LocalPalette.current.surface).semantics { contentDescription = "Sovra" },
        contentAlignment = Alignment.Center,
    ) { Bird(size * 0.66f) }
}

/** Keeps content at a comfortable reading width, centred, on any screen. */
@Composable
fun Readable(modifier: Modifier = Modifier, maxWidth: Dp = Layout.readable, content: @Composable () -> Unit) {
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
    /** How much of the top is under something that floats there: the sign that it is updating shows below that. */
    topRoom: Dp = 0.dp,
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
                modifier = Modifier.align(Alignment.TopCenter).padding(top = topRoom),
                containerColor = palette.surface,
                color = palette.link,
            )
        },
        content = content,
    )
}

/** A round icon-only button with a full 48 dp touch target and a spoken label. */
@Composable
fun IconAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    background: Color = Color.Transparent,
    tint: Color = LocalPalette.current.text,
    size: Dp = Layout.control,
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
    ) { SIcon(icon, null, tint = tint, size = size * 0.46f) }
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

    /** Jump and remeasure together. Deferring the scroll leaves the previous end visible,
     * which resumes automatic following before the reader can see the start of the report. */
    suspend fun readFrom(index: Int) {
        yieldingToReader {
            list.scrollToItem(index)
            following = !list.canScrollForward
        }
    }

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
        val following: Boolean, val scrolling: Boolean, val items: Int, val viewportEnd: Int, val roomAtEnd: Int,
        val lastIndex: Int?, val lastBottom: Int?, val top: Any?, val topOffset: Int?,
    )

    private fun facts(): Facts {
        val layout = list.layoutInfo
        val first = layout.visibleItemsInfo.firstOrNull()
        val last = layout.visibleItemsInfo.lastOrNull()
        return Facts(
            following, list.isScrollInProgress, layout.totalItemsCount, layout.viewportEndOffset, layout.afterContentPadding,
            last?.index, last?.let { it.offset + it.size }, first?.key, first?.offset,
        )
    }

    /**
     * Watches the layout: new items, a growing last item, the keyboard, a pinned card or a taller
     * message box over the end of the list taking room. A scroll that did not come from a finger (a screen reader's) is seen here as a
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

// ---------------------------------------------------------------------------------------
// Keyboard dismissal
// ---------------------------------------------------------------------------------------

/**
 * Dismisses focus and the software keyboard on a quick single tap anywhere in an area that
 * sits strictly above a composer (with no `BasicTextField` inside it). Observes on
 * [PointerEventPass.Initial] without consuming events, so buttons, links, scrolling, and
 * `SelectionContainer` long-press/drag selection keep working normally.
 */
fun Modifier.dismissKeyboardOnTapAboveComposer(): Modifier = composed {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    pointerInput(focusManager, keyboard) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var dragged = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (event.changes.size > 1) dragged = true
                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                    dragged = true
                }
                if (change.changedToUpIgnoreConsumed() || !change.pressed) {
                    if (!dragged && change.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) {
                        focusManager.clearFocus()
                        keyboard?.hide()
                    }
                    break
                }
            }
        }
    }
}

/**
 * Dismisses focus and the software keyboard when tapping empty space inside a form, sheet,
 * dialog, or pane that contains text fields. Runs on the `Main` pass so child text fields
 * and clickable controls consume their own taps and keep cursor placement intact.
 */
fun Modifier.dismissKeyboardOnTap(): Modifier = composed {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    pointerInput(focusManager, keyboard) {
        detectTapGestures(onTap = {
            focusManager.clearFocus()
            keyboard?.hide()
        })
    }
}

/** For a form or a pair of panes, including the space around their scrollable content. */
@Composable
internal fun Modifier.dismissKeyboardOnTapOrScroll(): Modifier =
    dismissKeyboardOnTap().nestedScroll(rememberDismissKeyboardOnScroll())

/**
 * Dismisses focus and the software keyboard when the user scrolls vertically while the
 * keyboard is open. Ignores programmatic scrolls (such as auto-following new replies).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun rememberDismissKeyboardOnScroll(): NestedScrollConnection {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val imeVisible by rememberUpdatedState(WindowInsets.isImeVisible)
    return remember(focusManager, keyboard) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f && imeVisible) {
                    focusManager.clearFocus()
                    keyboard?.hide()
                }
                return Offset.Zero
            }
        }
    }
}
