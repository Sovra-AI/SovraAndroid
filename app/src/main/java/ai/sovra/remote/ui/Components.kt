/*
 * Sovra primitives for Android: text roles, buttons, tonal surfaces, grouped sections/rows,
 * notices, controls and the rich Markdown reply renderer. Every colour comes from `LocalPalette`.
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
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
    pill: Boolean = false,
) {
    val p = LocalPalette.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(if (pill) Radius.pill else Radius.control)
    val foreground = when (variant) {
        ButtonVariant.Primary -> p.primaryForeground
        ButtonVariant.Danger -> p.danger
        ButtonVariant.Ghost -> p.link
        ButtonVariant.Secondary -> p.text
    }
    val rippleColor = if (variant == ButtonVariant.Primary) p.primaryForeground else p.ring
    val surfaceModifier = when (variant) {
        ButtonVariant.Primary -> Modifier
            .shadow(
                elevation = if (!enabled || p.dark) 0.dp else 2.dp,
                shape = shape,
                ambientColor = p.shadowColor,
                spotColor = p.shadowColor,
            )
            .clip(shape)
            .background(p.primaryGradient)
        ButtonVariant.Secondary -> Modifier
            .clip(shape)
            .background(p.surfaceContainerHigh)
            .border(0.5.dp, p.hairline, shape)
        ButtonVariant.Danger -> Modifier
            .clip(shape)
            .background(p.removedBackground)
            .border(0.5.dp, p.danger.copy(alpha = 0.35f), shape)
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
    val shape = RoundedCornerShape(Radius.card)
    val shadowElevation = if (subtle || p.dark) 0.dp else 2.dp
    Surface(
        modifier = modifier.shadow(
            elevation = shadowElevation,
            shape = shape,
            ambientColor = p.shadowColor,
            spotColor = p.shadowColor,
        ),
        shape = shape,
        color = if (subtle) p.surfaceContainerHigh else p.surfaceContainerLow,
        border = BorderStroke(0.5.dp, p.hairline),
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
    val shape = RoundedCornerShape(Radius.card)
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
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = if (p.dark) 0.dp else 1.dp,
                    shape = shape,
                    ambientColor = p.shadowColor,
                    spotColor = p.shadowColor,
                ),
            shape = shape,
            color = p.surfaceContainerLow,
            border = BorderStroke(0.5.dp, p.hairline),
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
 * Seamless row for [GroupedSection] or (via [position]) a `LazyColumn` grouped card.
 * Enforces a 48 dp minimum touch target, ripple feedback and optional inset divider.
 */
@Composable
fun GroupedRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    iconBackground: Color? = null,
    badge: String? = null,
    chevron: Boolean = false,
    selected: Boolean = false,
    enabled: Boolean = true,
    showDivider: Boolean = true,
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
    val dividerStart = if (icon != null) Space.medium + 36.dp + 12.dp else Space.medium
    val rowModifier = modifier
        .fillMaxWidth()
        .clip(rowShape)
        .background(background)
    Column(rowModifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Layout.control)
                .alpha(if (enabled) 1f else 0.55f)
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
                    SText(subtitle, style = Type.caption, tone = TextTone.Secondary, maxLines = subtitleMaxLines)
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
        if (showDivider) {
            HorizontalDivider(
                Modifier.padding(start = dividerStart),
                thickness = 0.5.dp,
                color = p.hairline,
            )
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
    val shape = RoundedCornerShape(Radius.control)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = accent.copy(alpha = if (p.dark) 0.14f else 0.09f),
        border = BorderStroke(0.5.dp, accent.copy(alpha = if (p.dark) 0.28f else 0.20f)),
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
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.control)
    Row(
        modifier
            .heightIn(min = Layout.control)
            .clip(shape)
            .background(p.surfaceContainerLow)
            .border(0.5.dp, p.hairline, shape)
            .padding(start = 14.dp),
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
    val shape = RoundedCornerShape(Radius.card)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = if (selected) p.selection else p.surfaceContainerLow,
        border = BorderStroke(0.5.dp, if (selected) p.ring.copy(alpha = 0.55f) else p.hairline),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Layout.control + 8.dp)
                .semantics { this.selected = selected }
                .alpha(if (enabled) 1f else 0.55f)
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
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.control + 2.dp))
            .background(p.surfaceContainerHigh)
            .padding(3.dp),
    ) {
        val cellWidth = with(density) { (maxWidth / options.size.coerceAtLeast(1) - Space.small * 2).toPx() }
        val stacked = options.any { textMeasurer.measure(AnnotatedString(it), Type.label).size.width > cellWidth }
        val itemShape = RoundedCornerShape(Radius.control)
        val choice: @Composable (Int, String, Modifier) -> Unit = { index, label, itemModifier ->
            val chosen = index == selected
            Box(
                itemModifier
                    .heightIn(min = Layout.control)
                    .then(
                        if (chosen && !p.dark) {
                            Modifier.shadow(1.dp, itemShape, ambientColor = p.shadowColor, spotColor = p.shadowColor)
                        } else {
                            Modifier
                        },
                    )
                    .clip(itemShape)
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
private fun CodeBlock(text: String, language: String?) {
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
    val shape = RoundedCornerShape(Radius.control)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = p.codeBackground,
        border = BorderStroke(0.5.dp, p.hairline),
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
            HorizontalDivider(thickness = 0.5.dp, color = p.hairline)
            SelectionContainer {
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

/** Sovra's replies (a safe Markdown subset) in the app's type roles. */
@Composable
fun Markdown(text: String) {
    val p = LocalPalette.current
    val blocks = remember(text) { parseRichBlocks(text) }
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        for (block in blocks) when (block) {
            is RichBlock.Heading -> SelectionContainer {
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
            is RichBlock.Paragraph -> SelectionContainer {
                androidx.compose.material3.Text(richInline(block.text), color = p.text, style = Type.body)
            }
            is RichBlock.ListBlock -> SelectionContainer {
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
            is RichBlock.Quote -> SelectionContainer {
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
                color = p.hairline,
            )
            is RichBlock.Code -> CodeBlock(block.text, block.language)
            is RichBlock.Table -> SelectionContainer {
                val columnCount = maxOf(block.header.size, block.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
                val shape = RoundedCornerShape(Radius.control)
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val evenWidth = maxWidth / columnCount
                    val cellWidth = if (evenWidth >= 104.dp) evenWidth.coerceAtMost(320.dp) else 116.dp
                    Box(Modifier.horizontalScroll(rememberScrollState())) {
                        Surface(
                            shape = shape,
                            color = p.surfaceContainerLow,
                            border = BorderStroke(0.5.dp, p.hairline),
                        ) {
                            Column {
                                (listOf(block.header) + block.rows).forEachIndexed { rowIndex, row ->
                                    if (rowIndex > 0) HorizontalDivider(thickness = 0.5.dp, color = p.hairline)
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

@Composable
fun Logo(size: Dp) {
    androidx.compose.foundation.Image(
        androidx.compose.ui.res.painterResource(ai.sovra.remote.R.mipmap.ic_launcher_foreground),
        "Sovra",
        Modifier.size(size).clip(CircleShape).background(Color(0xFF111216)),
    )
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
