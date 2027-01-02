/*
 * Native Connections page: header with Check links, floating frosted-glass search pill with soft
 * edge fade, Needs you, Your connections, grouped borderless Add a connection rows, subtle
 * Coming soon items, older-desktop fallback, and adaptive foldable two-pane layout using
 * `WindowInfoTracker` + `FoldingFeature` bounds (never device model or orientation).
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.ConnectionsBook
import ai.sovra.remote.data.ConnectionsState
import ai.sovra.remote.data.McpPauseConfirmation
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.ConnectionCard
import ai.sovra.remote.protocol.ConnectionGroup
import ai.sovra.remote.protocol.ConnectionSearchHit
import ai.sovra.remote.protocol.ConnectionUpcoming
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker

internal data class ConnectionsPaneLayout(
    val twoPane: Boolean,
    val listWidth: Dp,
    val gutterWidth: Dp,
    val singleInsetStart: Dp,
    val singleInsetEnd: Dp,
)

/**
 * Computes compact vs two-pane layout from available width, vertical fold bounds in local
 * coordinates, and font scale — never from device model or orientation.
 */
internal fun connectionsPaneLayout(
    availableWidth: Dp,
    foldStart: Dp?,
    foldEnd: Dp?,
    fontScale: Float,
): ConnectionsPaneLayout {
    val scale = fontScale.coerceIn(1f, 1.25f)
    val minList = 248.dp * scale
    val minDetail = 320.dp
    val hasVerticalFold = foldStart != null && foldEnd != null && foldStart > 0.dp && foldEnd < availableWidth
    if (hasVerticalFold) {
        val leftWidth = foldStart!!
        val rightWidth = availableWidth - foldEnd!!
        val foldGap = (foldEnd - foldStart).coerceAtLeast(18.dp)
        if (leftWidth >= 240.dp * scale && rightWidth >= 280.dp) {
            return ConnectionsPaneLayout(
                twoPane = true,
                listWidth = leftWidth,
                gutterWidth = foldGap,
                singleInsetStart = 0.dp,
                singleInsetEnd = 0.dp,
            )
        }
        val (insetStart, insetEnd) = settingsInsets(availableWidth, foldStart, foldEnd)
        return ConnectionsPaneLayout(
            twoPane = false,
            listWidth = (availableWidth - insetStart - insetEnd).coerceAtLeast(0.dp),
            gutterWidth = 0.dp,
            singleInsetStart = insetStart,
            singleInsetEnd = insetEnd,
        )
    }
    val gutter = if (availableWidth <= 840.dp) 18.dp else Space.large
    return if (availableWidth >= minList + gutter + minDetail) {
        val listWidth = (availableWidth * 0.40f).coerceIn(minList, 340.dp)
        ConnectionsPaneLayout(
            twoPane = true,
            listWidth = listWidth,
            gutterWidth = gutter,
            singleInsetStart = 0.dp,
            singleInsetEnd = 0.dp,
        )
    } else {
        ConnectionsPaneLayout(
            twoPane = false,
            listWidth = availableWidth,
            gutterWidth = 0.dp,
            singleInsetStart = 0.dp,
            singleInsetEnd = 0.dp,
        )
    }
}

internal fun connectionIconAndTone(kind: String): Pair<ImageVector, Int> = when (kind) {
    "online-ai" -> SovraIcons.Chip to 0 // violet
    "local-ai" -> SovraIcons.Computer to 0 // violet/indigo
    "compatible" -> SovraIcons.Chip to 5 // teal
    "whatsapp" -> SovraIcons.Chat to 2 // green
    "telegram" -> SovraIcons.Chat to 1 // sky
    "google" -> SovraIcons.Mail to 4 // coral/pink
    "microsoft" -> SovraIcons.Mail to 1 // sky
    "github" -> SovraIcons.Code to 0 // violet
    "notebooklm" -> SovraIcons.Book to 0 // violet/indigo
    "storage" -> SovraIcons.Stack to 3 // amber
    "web-address" -> SovraIcons.Plugins to 4 // rose/pink
    else -> SovraIcons.Link to 6
}

private fun groupIconAndTone(slug: String): Pair<ImageVector, Int> = when (slug) {
    "ai" -> SovraIcons.Chip to 0 // violet
    "chat" -> SovraIcons.Chat to 2 // green
    "accounts" -> SovraIcons.Mail to 1 // sky
    "storage" -> SovraIcons.Stack to 3 // amber
    "tools" -> SovraIcons.Plugins to 4 // pink
    else -> SovraIcons.Link to 6
}

internal fun connectionDisplayTitle(kind: String?): String = when (kind) {
    "online-ai" -> "An online AI"
    "local-ai" -> "An AI on this computer"
    "compatible" -> "Another compatible service"
    "whatsapp" -> "WhatsApp"
    "telegram" -> "Telegram"
    "google" -> "Google"
    "microsoft" -> "Microsoft 365"
    "github" -> "GitHub"
    "notebooklm" -> "NotebookLM"
    "storage" -> "Storage"
    "web-address" -> "Apps and MCP servers"
    else -> "Connection"
}

@Composable
internal fun ConnectionsPage(
    book: ConnectionsBook,
    connected: Boolean,
    canOpenDesktop: Boolean,
    desktopClosed: Boolean,
    onClose: () -> Unit,
    onOpenDesktopConnections: () -> Unit,
) {
    val state by book.state.collectAsState()
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val activity = LocalActivity.current
    val layoutInfo = activity?.let {
        remember(it) { WindowInfoTracker.getOrCreate(it).windowLayoutInfo(it) }
            .collectAsState(initial = null).value
    }
    val verticalFold = layoutInfo?.displayFeatures
        ?.filterIsInstance<FoldingFeature>()
        ?.firstOrNull { it.orientation == FoldingFeature.Orientation.VERTICAL }
        ?.bounds
    var containerLeftPx by remember { mutableStateOf(0f) }

    LaunchedEffect(connected) {
        if (connected && state.home == null && !state.loading && !state.unsupported) {
            book.open()
        }
    }

    state.confirmPauseMcp?.let { pending ->
        McpPauseConfirmDialog(
            pending = pending,
            onConfirm = book::confirmPauseMcp,
            onDismiss = book::dismissPauseConfirmation,
        )
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                containerLeftPx = coords.positionInWindow().x
            },
    ) {
        val localFoldStart = verticalFold?.let { with(density) { (it.left - containerLeftPx).toDp() } }
        val localFoldEnd = verticalFold?.let { with(density) { (it.right - containerLeftPx).toDp() } }
        val layout = connectionsPaneLayout(
            availableWidth = maxWidth,
            foldStart = localFoldStart,
            foldEnd = localFoldEnd,
            fontScale = density.fontScale,
        )

        BackHandler {
            when {
                state.confirmPauseMcp != null -> book.dismissPauseConfirmation()
                !layout.twoPane && state.selectedKind != null -> book.backToList()
                else -> onClose()
            }
        }

        if (state.unsupported) {
            ConnectionsUnsupportedView(
                canOpenDesktop = canOpenDesktop,
                desktopClosed = desktopClosed,
                connected = connected,
                onBack = onClose,
                onOpenDesktop = onOpenDesktopConnections,
            )
            return@BoxWithConstraints
        }

        if (layout.twoPane) {
            Row(Modifier.fillMaxSize()) {
                ConnectionsListPane(
                    book = book,
                    state = state,
                    connected = connected,
                    listState = listState,
                    onBack = onClose,
                    onSelect = book::selectConnection,
                    modifier = Modifier.width(layout.listWidth).fillMaxHeight(),
                )
                Box(Modifier.width(layout.gutterWidth))
                CompositionLocalProvider(LocalBird provides null) {
                    ConnectionsDetailPane(
                        book = book,
                        state = state,
                        connected = connected,
                        canOpenDesktop = canOpenDesktop,
                        desktopClosed = desktopClosed,
                        onBack = null,
                        onOpenDesktopConnections = onOpenDesktopConnections,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(start = layout.singleInsetStart, end = layout.singleInsetEnd),
                contentAlignment = Alignment.TopCenter,
            ) {
                Box(Modifier.widthIn(max = Layout.readable).fillMaxSize()) {
                    if (state.selectedKind == null) {
                        ConnectionsListPane(
                            book = book,
                            state = state,
                            connected = connected,
                            listState = listState,
                            onBack = onClose,
                            onSelect = book::selectConnection,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        ConnectionsDetailPane(
                            book = book,
                            state = state,
                            connected = connected,
                            canOpenDesktop = canOpenDesktop,
                            desktopClosed = desktopClosed,
                            onBack = book::backToList,
                            onOpenDesktopConnections = onOpenDesktopConnections,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionsListPane(
    book: ConnectionsBook,
    state: ConnectionsState,
    connected: Boolean,
    listState: LazyListState,
    onBack: () -> Unit,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    var searchHeight by remember { mutableStateOf(Layout.control + Space.small) }

    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val checkLabel = "Check links"
            val checkWidth = with(density) {
                measurer.measure(AnnotatedString(checkLabel), Type.label).size.width.toDp() + 30.dp
            }
            val birdRoom = if (LocalBird.current != null) Layout.control + Space.compact else 0.dp
            val titleWidth = with(density) {
                measurer.measure(AnnotatedString("Connections"), Type.pageTitle).size.width.toDp()
            }
            val stackButton = maxWidth < Layout.control + titleWidth + checkWidth + birdRoom + Space.medium
            val checkAction: @Composable () -> Unit = {
                SButton(
                    label = checkLabel,
                    onClick = book::checkLinks,
                    variant = ButtonVariant.Secondary,
                    compact = true,
                    enabled = connected && !state.isBusy,
                    whyNot = when {
                        !connected -> "Reconnect to your computer to check links."
                        state.isBusy -> "Wait for the current update to finish."
                        else -> null
                    },
                )
            }
            if (stackButton) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                    PageHeading(
                        back = { IconAction(SovraIcons.Back, "Back", onBack, background = p.surfaceContainerHigh) },
                    ) {
                        SText("Connections", Modifier.semantics { heading() }, style = Type.pageTitle)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        checkAction()
                    }
                }
            } else {
                PageHeading(
                    back = { IconAction(SovraIcons.Back, "Back", onBack, background = p.surfaceContainerHigh) },
                    buttons = { checkAction() },
                ) {
                    SText("Connections", Modifier.semantics { heading() }, style = Type.pageTitle)
                }
            }
        }

        // On normal panes, the floating frosted-glass search bar sits beside the underGlass
        // scrolling list (never inside it and never on content cards). On short windows or large
        // text sizes, it folds into the scroll flow so the list keeps full reading room.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val floatSearch = maxHeight >= 420.dp && density.fontScale < 1.5f
            val topInset = if (floatSearch) searchHeight else 0.dp
            PullToUpdate(
                onUpdate = { book.refresh(clearUnknown = true) },
                topRoom = topInset,
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (floatSearch) Modifier.underGlass(fadeTop = { searchHeight }) else Modifier),
                    contentPadding = PaddingValues(top = topInset + Space.small, bottom = Space.extra),
                    verticalArrangement = Arrangement.spacedBy(Space.large),
                ) {
                    if (!floatSearch) {
                        item(key = "inline-search") {
                            GlassConnectionsSearchBar(
                                value = state.query,
                                onChange = book::updateQuery,
                                onSearch = {
                                    book.runSearchNow()
                                    focus.clearFocus()
                                },
                                placeholder = "Find a connection",
                                floating = false,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    if (state.outcomeUnknown) {
                        item(key = "unknown") {
                            UnknownOutcomeBanner(connected && !state.isBusy) { book.refresh(clearUnknown = true) }
                        }
                    }
                    state.error?.takeUnless { state.outcomeUnknown }?.let { message ->
                        item(key = "error") {
                            NoticeBanner(Tone.Danger, message) { book.dismissNotice() }
                        }
                    }
                    state.notice?.let { message ->
                        item(key = "notice") {
                            NoticeBanner(Tone.Success, message) { book.dismissNotice() }
                        }
                    }
                    state.pendingAction?.let { label ->
                        item(key = "pending") {
                            PendingActionRow(label)
                        }
                    }

                    val searching = state.query.isNotBlank()
                    if (searching) {
                        val results = state.searchResults
                        when {
                            state.searching && (results == null || results.query != state.query.trim()) -> {
                                item(key = "searching") {
                                    Row(
                                        Modifier.fillMaxWidth().padding(vertical = Space.medium),
                                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        CircularProgressIndicator(color = p.ring, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        SText("Searching…", tone = TextTone.Secondary)
                                    }
                                }
                            }
                            results != null && results.matches.isEmpty() && results.upcoming.isEmpty() -> {
                                item(key = "empty-search") {
                                    Card(Modifier.fillMaxWidth(), subtle = true) {
                                        SText(
                                            "No connections match “${state.query.trim()}”.",
                                            style = Type.sectionTitle,
                                            maxLines = Int.MAX_VALUE,
                                        )
                                        SText(
                                            "Try searching for an app, account, or AI service name.",
                                            tone = TextTone.Secondary,
                                            maxLines = Int.MAX_VALUE,
                                        )
                                        SButton(
                                            "Show everything",
                                            {
                                                book.clearSearch()
                                                focus.clearFocus()
                                            },
                                            variant = ButtonVariant.Secondary,
                                        )
                                    }
                                }
                            }
                            results != null -> {
                                if (results.matches.isNotEmpty()) {
                                    item(key = "search-matches") {
                                        GroupedSection(header = "Matches") {
                                            results.matches.forEach { hit ->
                                                SearchHitRow(
                                                    hit = hit,
                                                    selected = hit.card.kind == state.selectedKind,
                                                    onClick = { onSelect(hit.card.kind) },
                                                )
                                            }
                                        }
                                    }
                                }
                                if (results.upcoming.isNotEmpty()) {
                                    item(key = "search-upcoming") {
                                        GroupedSection(header = "Coming soon") {
                                            results.upcoming.forEach { upcoming ->
                                                UpcomingRow(upcoming)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        val home = state.home
                        if (home == null) {
                            item(key = "loading-home") {
                                if (state.loading) {
                                    Box(Modifier.fillMaxWidth().padding(vertical = Space.extra), contentAlignment = Alignment.Center) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(Space.small),
                                        ) {
                                            CircularProgressIndicator(color = p.ring, modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                                            SText("Loading connections…", tone = TextTone.Secondary)
                                        }
                                    }
                                } else {
                                    Card(Modifier.fillMaxWidth(), subtle = true) {
                                        SText("Couldn’t load connections yet.", style = Type.sectionTitle)
                                        SButton(
                                            "Try again",
                                            { book.refresh(clearUnknown = true) },
                                            enabled = connected && !state.isBusy,
                                            whyNot = if (!connected) "Reconnect to your computer first." else null,
                                        )
                                    }
                                }
                            }
                        } else {
                            if (home.needsYou.isNotEmpty()) {
                                item(key = "needs-you") {
                                    NeedsYouConnectionsSection(
                                        items = home.needsYou,
                                        selectedKind = state.selectedKind,
                                        onSelect = onSelect,
                                    )
                                }
                            }
                            if (home.linked.isNotEmpty()) {
                                item(key = "linked") {
                                    GroupedSection(header = "Your connections") {
                                        home.linked.forEach { card ->
                                            ConnectionCardRow(
                                                card = card,
                                                selected = card.kind == state.selectedKind,
                                                onClick = { onSelect(card.kind) },
                                            )
                                        }
                                    }
                                }
                            }
                            if (home.groups.isNotEmpty()) {
                                item(key = "add-heading") {
                                    SText(
                                        "Add a connection",
                                        Modifier.padding(horizontal = Space.small).semantics { heading() },
                                        style = Type.sectionTitle,
                                    )
                                }
                                home.groups.forEach { group ->
                                    item(key = "group-${group.slug}") {
                                        AddConnectionGroupSection(
                                            group = group,
                                            selectedKind = state.selectedKind,
                                            onSelect = onSelect,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (floatSearch) {
                // Floating frosted-glass search pill; text/icons use text/glassQuiet per GlassTest.
                GlassConnectionsSearchBar(
                    value = state.query,
                    onChange = book::updateQuery,
                    onSearch = {
                        book.runSearchNow()
                        focus.clearFocus()
                    },
                    placeholder = "Find a connection",
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .onSizeChanged { size ->
                            searchHeight = with(density) { size.height.toDp() }
                        },
                )
            }
        }
    }
}

@Composable
private fun GlassConnectionsSearchBar(
    value: String,
    onChange: (String) -> Unit,
    onSearch: () -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    floating: Boolean = true,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.field)
    val tint = if (floating) p.glassQuiet else p.secondaryText
    Row(
        modifier
            .heightIn(min = Layout.control)
            .then(
                if (floating) {
                    Modifier.glass(shape)
                } else {
                    Modifier.clip(shape).background(p.surfaceContainerHigh)
                },
            )
            .padding(start = Space.medium),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        SIcon(SovraIcons.Search, null, tint = tint, size = 18.dp)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                SText(placeholder, style = Type.body.copy(color = tint), maxLines = 1)
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
                singleLine = true,
                textStyle = Type.body.copy(color = p.text),
                cursorBrush = SolidColor(if (floating) p.glassLink else p.link),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            )
        }
        if (value.isNotEmpty()) {
            Box(
                Modifier
                    .size(Layout.touch)
                    .clip(CircleShape)
                    .semantics { contentDescription = "Clear search" }
                    .clickable(role = Role.Button, onClickLabel = "Clear search") { onChange("") },
                contentAlignment = Alignment.Center,
            ) {
                SIcon(SovraIcons.Close, null, tint = tint, size = 18.dp)
            }
        } else {
            Box(Modifier.width(Space.medium))
        }
    }
}

@Composable
private fun NeedsYouConnectionsSection(
    items: List<ConnectionCard>,
    selectedKind: String?,
    onSelect: (String) -> Unit,
) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.snug)) {
        Row(
            Modifier.padding(horizontal = Space.small),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            SText("Needs you", Modifier.semantics { heading() }, style = Type.label, tone = TextTone.Warning)
            SText(items.size.toString(), style = Type.caption.copy(fontWeight = FontWeight.SemiBold), tone = TextTone.Warning)
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(Radius.card),
            color = p.warningGround,
        ) {
            Column(Modifier.fillMaxWidth()) {
                items.forEach { card ->
                    ConnectionCardRow(
                        card = card,
                        selected = card.kind == selectedKind,
                        onClick = { onSelect(card.kind) },
                        onWarningGround = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun AddConnectionGroupSection(
    group: ConnectionGroup,
    selectedKind: String?,
    onSelect: (String) -> Unit,
) {
    val p = LocalPalette.current
    val (icon, toneIndex) = groupIconAndTone(group.slug)
    val tile = p.tiles[toneIndex]
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.small),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            Box(
                Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(tile.fill),
                contentAlignment = Alignment.Center,
            ) {
                SIcon(icon, null, tint = tile.ink, size = 15.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SText(group.title, Modifier.semantics { heading() }, style = Type.sectionTitle)
                if (group.sentence.isNotBlank()) {
                    SText(group.sentence, style = Type.caption, tone = TextTone.Secondary, maxLines = Int.MAX_VALUE)
                }
            }
        }
        GroupedSection {
            group.items.forEach { card ->
                ConnectionCardRow(
                    card = card,
                    selected = card.kind == selectedKind,
                    onClick = { onSelect(card.kind) },
                )
            }
            group.upcoming.forEach { upcoming ->
                UpcomingRow(upcoming)
            }
        }
    }
}

@Composable
private fun ConnectionCardRow(
    card: ConnectionCard,
    selected: Boolean,
    onClick: () -> Unit,
    onWarningGround: Boolean = false,
) {
    val p = LocalPalette.current
    val (icon, tone) = connectionIconAndTone(card.kind)
    val tile = p.tiles[tone]
    val rowBg = if (selected) p.selection else androidx.compose.ui.graphics.Color.Transparent
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Layout.touch)
            .background(rowBg)
            .clickable(role = Role.Button, onClickLabel = "Open ${card.title}", onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = Space.medium, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(tile.fill),
            contentAlignment = Alignment.Center,
        ) {
            SIcon(icon, null, tint = tile.ink, size = 19.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                SText(
                    card.title,
                    Modifier.weight(1f),
                    style = Type.body.copy(fontWeight = FontWeight.Medium),
                    maxLines = Int.MAX_VALUE,
                )
            }
            SText(card.sentence, style = Type.caption, tone = TextTone.Secondary, maxLines = Int.MAX_VALUE)
            StatusPill(
                phase = card.phase,
                label = card.phaseLabel,
                modifier = if (onWarningGround) Modifier.padding(top = 2.dp) else Modifier.padding(top = 2.dp),
            )
        }
        SIcon(SovraIcons.Chevron, null, tint = if (onWarningGround) p.secondaryText else p.mutedText, size = 18.dp)
    }
}

@Composable
private fun SearchHitRow(
    hit: ConnectionSearchHit,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val (icon, tone) = connectionIconAndTone(hit.card.kind)
    val tile = p.tiles[tone]
    val hintText = buildList {
        hit.becauseOf?.takeIf(String::isNotBlank)?.let { add("Because of $it") }
        hit.app?.takeIf(String::isNotBlank)?.let { add(it) }
    }.joinToString(" · ").takeIf(String::isNotBlank)

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Layout.touch)
            .background(if (selected) p.selection else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(role = Role.Button, onClickLabel = "Open ${hit.card.title}", onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = Space.medium, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(tile.fill),
            contentAlignment = Alignment.Center,
        ) {
            SIcon(icon, null, tint = tile.ink, size = 19.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            SText(hit.card.title, style = Type.body.copy(fontWeight = FontWeight.Medium), maxLines = Int.MAX_VALUE)
            hintText?.let {
                SText(it, style = Type.caption.copy(fontWeight = FontWeight.Medium), tone = TextTone.Link, maxLines = Int.MAX_VALUE)
            }
            SText(hit.card.sentence, style = Type.caption, tone = TextTone.Secondary, maxLines = Int.MAX_VALUE)
            StatusPill(hit.card.phase, hit.card.phaseLabel, Modifier.padding(top = 2.dp))
        }
        SIcon(SovraIcons.Chevron, null, tint = p.mutedText, size = 18.dp)
    }
}

@Composable
private fun UpcomingRow(upcoming: ConnectionUpcoming) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Layout.touch)
            .padding(horizontal = Space.medium, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(p.tiles[6].fill),
            contentAlignment = Alignment.Center,
        ) {
            SIcon(SovraIcons.Hourglass, null, tint = p.tiles[6].ink, size = 18.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            SText(upcoming.title, style = Type.body.copy(fontWeight = FontWeight.Medium), tone = TextTone.Secondary, maxLines = Int.MAX_VALUE)
            SText(upcoming.sentence, style = Type.caption, tone = TextTone.Secondary, maxLines = Int.MAX_VALUE)
            Box(
                Modifier
                    .padding(top = 2.dp)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(p.surfaceContainerHigh)
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            ) {
                SText(upcoming.status, style = Type.caption.copy(fontWeight = FontWeight.SemiBold), tone = TextTone.Secondary)
            }
        }
    }
}

@Composable
private fun ConnectionsUnsupportedView(
    canOpenDesktop: Boolean,
    desktopClosed: Boolean,
    connected: Boolean,
    onBack: () -> Unit,
    onOpenDesktop: () -> Unit,
) {
    val p = LocalPalette.current
    val whyDisabled = when {
        canOpenDesktop -> null
        desktopClosed -> "Open Sovra’s window on your computer to view Connections."
        !connected -> "Reconnect to your computer to open Connections."
        else -> "Open Sovra’s window on your computer to view Connections."
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        PageHeading(
            back = { IconAction(SovraIcons.Back, "Back", onBack, background = p.surfaceContainerHigh) },
        ) {
            SText("Connections", Modifier.semantics { heading() }, style = Type.pageTitle)
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.medium, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Card(Modifier.widthIn(max = Layout.readable).fillMaxWidth()) {
                SIcon(SovraIcons.Computer, null, tint = p.link, size = 32.dp)
                SText("Update Sovra on your computer", Modifier.semantics { heading() }, style = Type.sectionTitle)
                SText(
                    "Your computer runs an older version of Sovra that doesn’t have the new phone Connections view yet. You can still open Connections from the computer window.",
                    tone = TextTone.Secondary,
                    maxLines = Int.MAX_VALUE,
                )
                SButton(
                    "Open desktop Connections",
                    onOpenDesktop,
                    Modifier.fillMaxWidth().heightIn(min = Layout.touch),
                    variant = ButtonVariant.Primary,
                    enabled = canOpenDesktop,
                    whyNot = whyDisabled,
                )
                whyDisabled?.let {
                    SText(it, style = Type.caption, tone = TextTone.Muted, maxLines = Int.MAX_VALUE)
                }
            }
        }
    }
}

@Composable
internal fun UnknownOutcomeBanner(canRefresh: Boolean, onRefresh: () -> Unit) {
    val p = LocalPalette.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.card),
        color = p.warningGround,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                SIcon(SovraIcons.Alert, null, tint = p.warning, size = 18.dp)
                SText("Couldn’t confirm that change", style = Type.label.copy(color = p.warning))
            }
            SText(
                "The connection dropped before your computer confirmed. Nothing was sent twice. Check the current state before trying again.",
                style = Type.caption,
                maxLines = Int.MAX_VALUE,
            )
            SButton(
                "Refresh",
                onRefresh,
                variant = ButtonVariant.Secondary,
                compact = true,
                enabled = canRefresh,
            )
        }
    }
}

@Composable
internal fun PendingActionRow(label: String) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.field))
            .background(p.surfaceContainerLow)
            .padding(horizontal = Space.medium, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        CircularProgressIndicator(color = p.ring, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        SText(label, style = Type.caption, tone = TextTone.Secondary)
    }
}

@Composable
private fun McpPauseConfirmDialog(
    pending: McpPauseConfirmation,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = {
            SText("Pause ${pending.name}?", style = Type.sectionTitle, maxLines = Int.MAX_VALUE)
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                SText(
                    "Active workflows rely on ${pending.name}. Pausing it will pause their access until you turn it back on:",
                    maxLines = Int.MAX_VALUE,
                )
                pending.workflowNames.forEach { name ->
                    SText("• $name", style = Type.body.copy(fontWeight = FontWeight.Medium), maxLines = Int.MAX_VALUE)
                }
            }
        },
        confirmButton = {
            SButton(
                "Pause",
                onConfirm,
                variant = ButtonVariant.Danger,
                says = "Pause ${pending.name}",
            )
        },
        dismissButton = {
            SButton(
                "Keep on",
                onDismiss,
                variant = ButtonVariant.Ghost,
                says = "Keep ${pending.name} on",
            )
        },
    )
}
