/*
 * Native detail views for all 11 Sovra connection types (`ai_providers`, `local_ai`, `whatsapp`,
 * `telegram`, `google`, `microsoft`, `github`, `notebooklm`, `storage`, `mcp`). Controls are rendered interactive
 * only when server flags permit; computer-only tasks live calmly in "On your computer".
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.ConnectionsBook
import ai.sovra.remote.data.ConnectionsState
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.AccountServiceRow
import ai.sovra.remote.protocol.ConnectionDetail
import ai.sovra.remote.protocol.ConnectionDetailPayload
import ai.sovra.remote.protocol.LocalDatabaseRow
import ai.sovra.remote.protocol.McpServiceRow
import ai.sovra.remote.protocol.McpToolRow
import ai.sovra.remote.protocol.ProviderConnectionRow
import ai.sovra.remote.protocol.StoragePlaceRow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun ConnectionsDetailPane(
    book: ConnectionsBook,
    state: ConnectionsState,
    connected: Boolean,
    canOpenDesktop: Boolean,
    desktopClosed: Boolean,
    onBack: (() -> Unit)?,
    onOpenDesktopConnections: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val detail = state.detail?.takeIf { state.selectedKind == null || it.kind == state.selectedKind }
    val p = LocalPalette.current

    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        val (headerIcon, headerTone) = connectionIconAndTone(state.selectedKind.orEmpty())
        val headerTile = p.tiles[headerTone]
        PageHeading(
            back = {
                if (onBack != null) {
                    IconAction(SovraIcons.Back, "Back to connections", onBack, background = p.surfaceContainerHigh)
                }
            },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(headerTile.fill),
                    contentAlignment = Alignment.Center,
                ) {
                    SIcon(headerIcon, null, tint = headerTile.ink, size = 18.dp)
                }
                SText(
                    detail?.title ?: connectionDisplayTitle(state.selectedKind),
                    Modifier.semantics { heading() },
                    style = Type.pageTitle,
                    maxLines = Int.MAX_VALUE,
                )
            }
        }

        when {
            state.selectedKind == null -> {
                Box(Modifier.fillMaxSize().padding(Space.medium), contentAlignment = Alignment.Center) {
                    Card(subtle = true) {
                        SIcon(SovraIcons.Link, null, tint = p.link, size = 28.dp)
                        SText("Choose a connection", Modifier.semantics { heading() }, style = Type.sectionTitle)
                        SText(
                            "Pick any connection from the list to check its status, adjust allowed toggles, or see what stays on your computer.",
                            tone = TextTone.Secondary,
                        )
                    }
                }
            }
            detail == null && state.detailLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        CircularProgressIndicator(color = p.ring, modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                        SText("Loading connection…", tone = TextTone.Secondary)
                    }
                }
            }
            detail == null -> {
                Column(
                    Modifier.fillMaxSize().padding(top = Space.small),
                    verticalArrangement = Arrangement.spacedBy(Space.medium),
                ) {
                    state.error?.let { NoticeBanner(Tone.Warning, it) { book.dismissNotice() } }
                    Card(subtle = true) {
                        SText("Couldn’t load this connection right now.", style = Type.sectionTitle)
                        SText("Try refreshing once your computer is reachable.", tone = TextTone.Secondary)
                        SButton(
                            "Try again",
                            { state.selectedKind?.let(book::selectConnection) },
                            variant = ButtonVariant.Secondary,
                            enabled = connected && !state.isBusy,
                            whyNot = if (!connected) "Reconnect to your computer first." else null,
                        )
                    }
                }
            }
            else -> {
                val interactive = connected && !state.isBusy
                PullToUpdate(onUpdate = { book.refresh() }, modifier = Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = Space.compact, bottom = Space.extra),
                        verticalArrangement = Arrangement.spacedBy(Space.large),
                    ) {
                        item(key = "summary") {
                            DetailHeaderCard(detail, state)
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
                        detail.notice?.takeIf(String::isNotBlank)?.let { message ->
                            item(key = "server-notice") {
                                NoticeBanner(Tone.Info, message)
                            }
                        }
                        state.pendingAction?.let { label ->
                            item(key = "pending") {
                                PendingActionRow(label)
                            }
                        }
                        item(key = "body") {
                            when (val payload = detail.detail) {
                                is ConnectionDetailPayload.AiProviders ->
                                    ProvidersSection(payload.providers, emptyText = "No AI providers added on your computer yet.")
                                is ConnectionDetailPayload.LocalAi ->
                                    ProvidersSection(payload.providers, emptyText = "No local AI is set up on your computer yet.")
                                is ConnectionDetailPayload.WhatsApp ->
                                    WhatsAppDetailSection(payload, interactive, book)
                                is ConnectionDetailPayload.Telegram ->
                                    TelegramDetailSection(payload, interactive, book)
                                is ConnectionDetailPayload.Google ->
                                    GoogleDetailSection(payload, interactive, book)
                                is ConnectionDetailPayload.Microsoft ->
                                    MicrosoftDetailSection(payload, interactive, book)
                                is ConnectionDetailPayload.GitHub ->
                                    GitHubDetailSection(payload)
                                is ConnectionDetailPayload.NotebookLmDetail ->
                                    NotebookLmDetailSection(payload, interactive, book)
                                is ConnectionDetailPayload.Storage ->
                                    StorageDetailSection(payload, interactive, book)
                                is ConnectionDetailPayload.Mcp ->
                                    McpDetailSection(payload, interactive, state.expandedMcpIds, book)
                            }
                        }
                        item(key = "computer-only") {
                            ComputerOnlySection(
                                note = detail.computerOnlyNote,
                                canOpenDesktop = canOpenDesktop,
                                desktopClosed = desktopClosed,
                                connected = connected,
                                onOpenDesktop = onOpenDesktopConnections,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailHeaderCard(detail: ConnectionDetail, state: ConnectionsState) {
    val (icon, tone) = connectionIconAndTone(detail.kind)
    val p = LocalPalette.current
    val tile = p.tiles[tone]
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(tile.fill),
                contentAlignment = Alignment.Center,
            ) {
                SIcon(icon, null, tint = tile.ink, size = 22.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                StatusPill(phase = detail.phase, label = detail.phaseLabel)
                if (state.detailLoading) {
                    SText("Updating…", style = Type.caption, tone = TextTone.Muted)
                }
            }
        }
        SText(detail.sentence, tone = TextTone.Secondary, maxLines = Int.MAX_VALUE)
    }
}

@Composable
private fun ProvidersSection(providers: List<ProviderConnectionRow>, emptyText: String) {
    if (providers.isEmpty()) {
        GroupedSection(header = "Saved providers") {
            SText(emptyText, Modifier.padding(Space.medium), tone = TextTone.Secondary, maxLines = Int.MAX_VALUE)
        }
        return
    }
    GroupedSection(header = "Saved providers") {
        providers.forEach { provider ->
            val phase = when {
                provider.loading -> "working"
                provider.ready -> "linked"
                else -> "needs_you"
            }
            val label = when {
                provider.loading -> "Loading…"
                provider.ready -> "Ready"
                else -> "Needs attention"
            }
            val modelSummary = when {
                provider.loading -> "Checking available models…"
                provider.modelCount == 1 -> "1 model available"
                provider.modelCount > 1 -> "${provider.modelCount} models available"
                else -> "No models loaded yet"
            }
            val subtitle = listOfNotNull(modelSummary, provider.error?.takeIf(String::isNotBlank)).joinToString("\n")
            GroupedRow(
                title = provider.name,
                subtitle = subtitle,
                titleMaxLines = Int.MAX_VALUE,
                subtitleMaxLines = Int.MAX_VALUE,
                trailing = { StatusPill(phase, label) },
            )
        }
    }
}

@Composable
private fun WhatsAppDetailSection(
    detail: ConnectionDetailPayload.WhatsApp,
    interactive: Boolean,
    book: ConnectionsBook,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.large)) {
        GroupedSection(header = "Status") {
            val summary = detail.deviceName?.takeIf(String::isNotBlank) ?: "No phone linked yet."
            GroupedRow(
                title = summary,
                subtitle = if (detail.waitingForReconnect) "Waiting to reconnect automatically." else null,
                titleMaxLines = Int.MAX_VALUE,
                subtitleMaxLines = Int.MAX_VALUE,
                trailing = { StatusPill(detail.status, detail.statusLabel) },
            )
        }
        detail.error?.takeIf(String::isNotBlank)?.let { NoticeBanner(Tone.Warning, it) }
        if (detail.canReconnect) {
            SButton(
                "Reconnect",
                { book.reconnectChannel("whatsapp") },
                Modifier.fillMaxWidth().heightIn(min = Layout.touch),
                variant = ButtonVariant.Primary,
                enabled = interactive,
                whyNot = if (!interactive) "Wait for the current update or reconnect to your computer." else null,
            )
        }
        GroupedSection(
            header = "Message settings",
            footer = if (!detail.canToggleSettings) "Link WhatsApp on your computer to change these settings." else null,
        ) {
            ToggleRow(
                title = "Only chat with yourself",
                subtitle = "Ignore messages from other contacts and only answer your own self-chat.",
                checked = detail.onlySelfChat,
                enabled = interactive && detail.canToggleSettings,
                onCheckedChange = { book.setWhatsAppSetting("only_self_chat", it) },
            )
            ToggleRow(
                title = "Auto-reply",
                subtitle = "Let Sovra reply automatically to allowed WhatsApp messages.",
                checked = detail.autoReplyEnabled,
                enabled = interactive && detail.canToggleSettings,
                onCheckedChange = { book.setWhatsAppSetting("auto_reply_enabled", it) },
            )
        }
    }
}

@Composable
private fun TelegramDetailSection(
    detail: ConnectionDetailPayload.Telegram,
    interactive: Boolean,
    book: ConnectionsBook,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.large)) {
        GroupedSection(header = "Status") {
            val title = detail.botUsername?.takeIf(String::isNotBlank)?.let { "@$it" } ?: "No bot linked yet."
            val subtitle = buildList {
                detail.ownerName?.takeIf(String::isNotBlank)?.let { add("Owner: $it") }
                if (detail.waitingForReconnect) add("Waiting to reconnect automatically.")
            }.joinToString(" · ").takeIf(String::isNotBlank)
            GroupedRow(
                title = title,
                subtitle = subtitle,
                titleMaxLines = Int.MAX_VALUE,
                subtitleMaxLines = Int.MAX_VALUE,
                trailing = { StatusPill(detail.status, detail.statusLabel) },
            )
        }
        detail.error?.takeIf(String::isNotBlank)?.let { NoticeBanner(Tone.Warning, it) }
        if (detail.canReconnect) {
            SButton(
                "Reconnect",
                { book.reconnectChannel("telegram") },
                Modifier.fillMaxWidth().heightIn(min = Layout.touch),
                variant = ButtonVariant.Primary,
                enabled = interactive,
                whyNot = if (!interactive) "Wait for the current update or reconnect to your computer." else null,
            )
        }
        GroupedSection(
            header = "Message settings",
            footer = if (!detail.canToggleSettings) "Link Telegram on your computer to change these settings." else null,
        ) {
            ToggleRow(
                title = "Only respond to owner",
                subtitle = "Ignore messages from everyone except the verified owner account.",
                checked = detail.onlyOwner,
                enabled = interactive && detail.canToggleSettings,
                onCheckedChange = { book.setTelegramSetting("only_owner", it) },
            )
            ToggleRow(
                title = "Auto-reply",
                subtitle = "Let Sovra reply automatically to allowed Telegram messages.",
                checked = detail.autoReplyEnabled,
                enabled = interactive && detail.canToggleSettings,
                onCheckedChange = { book.setTelegramSetting("auto_reply_enabled", it) },
            )
        }
    }
}

@Composable
private fun GoogleDetailSection(
    detail: ConnectionDetailPayload.Google,
    interactive: Boolean,
    book: ConnectionsBook,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.large)) {
        AccountSummarySection(
            name = detail.accountName,
            email = detail.accountEmail,
            status = detail.status,
            statusLabel = detail.statusLabel,
            extraNote = if (detail.identityOnly) {
                "You’re signed in, but no Google services are allowed yet. Allow them on your computer."
            } else null,
        )
        AccountServicesSection(
            services = detail.services,
            interactive = interactive,
            onToggle = { id, on -> book.setGoogleService(id, on) },
        )
    }
}

@Composable
private fun MicrosoftDetailSection(
    detail: ConnectionDetailPayload.Microsoft,
    interactive: Boolean,
    book: ConnectionsBook,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.large)) {
        AccountSummarySection(
            name = detail.accountName,
            email = detail.accountEmail,
            status = detail.status,
            statusLabel = detail.statusLabel,
        )
        AccountServicesSection(
            services = detail.services,
            interactive = interactive,
            onToggle = { id, on -> book.setMicrosoftService(id, on) },
        )
    }
}

@Composable
private fun GitHubDetailSection(detail: ConnectionDetailPayload.GitHub) {
    val primary = detail.accountName?.takeIf(String::isNotBlank)
        ?: detail.accountLogin?.takeIf(String::isNotBlank)?.let { "@$it" }
        ?: "Not signed in"
    val secondary = if (!detail.accountName.isNullOrBlank() && !detail.accountLogin.isNullOrBlank()) {
        "@${detail.accountLogin}"
    } else null
    GroupedSection(header = "Account") {
        GroupedRow(
            title = primary,
            subtitle = secondary,
            titleMaxLines = Int.MAX_VALUE,
            subtitleMaxLines = Int.MAX_VALUE,
            trailing = { StatusPill(detail.status, detail.statusLabel) },
        )
    }
}

@Composable
private fun NotebookLmDetailSection(
    detail: ConnectionDetailPayload.NotebookLmDetail,
    interactive: Boolean,
    book: ConnectionsBook,
) {
    val p = LocalPalette.current
    val aiTile = p.tiles[0]
    val greenTile = p.tiles[2]
    Column(verticalArrangement = Arrangement.spacedBy(Space.large)) {
        AccountSummarySection(
            name = detail.accountName,
            email = detail.accountEmail,
            status = detail.status,
            statusLabel = detail.statusLabel,
        )
        GroupedSection(header = "Setup") {
            FlowRow(
                Modifier.fillMaxWidth().padding(Space.medium),
                horizontalArrangement = Arrangement.spacedBy(Space.small),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                NotebookLmBadge(
                    label = detail.modeLabel,
                    description = "Mode: ${detail.modeLabel}",
                    background = aiTile.fill,
                    ink = aiTile.ink,
                )
                NotebookLmBadge(
                    label = detail.locationLabel,
                    description = "Location: ${detail.locationLabel}",
                    background = p.surfaceContainerHigh,
                    ink = p.text,
                )
                NotebookLmBadge(
                    label = if (detail.readOnly) "Read-only" else "Read & write",
                    description = if (detail.readOnly) "Access: Read-only" else "Access: Read and write",
                    background = if (detail.readOnly) p.warningGround else p.surfaceContainerHigh,
                    ink = if (detail.readOnly) p.warning else p.secondaryText,
                )
                NotebookLmBadge(
                    label = if (detail.includeDrive) "Drive included" else "Drive off",
                    description = if (detail.includeDrive) "Google Drive: Included" else "Google Drive: Off",
                    background = if (detail.includeDrive) greenTile.fill else p.surfaceContainerHigh,
                    ink = if (detail.includeDrive) greenTile.ink else p.secondaryText,
                )
            }
        }
        GroupedSection(
            header = "Access",
            footer = if (!detail.canTogglePause) "Connect NotebookLM on your computer to pause or resume it." else null,
        ) {
            ToggleRow(
                title = "Pause NotebookLM",
                subtitle = "Temporarily stop Sovra from accessing your notebooks without signing out.",
                checked = detail.paused,
                enabled = interactive && detail.canTogglePause,
                onCheckedChange = { book.setNotebookLmPaused(it) },
            )
        }
        if (detail.capabilities.isNotEmpty()) {
            GroupedSection(header = "Capabilities") {
                Column(
                    Modifier.fillMaxWidth().padding(Space.medium),
                    verticalArrangement = Arrangement.spacedBy(Space.small),
                ) {
                    detail.capabilities.forEach { capability ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Space.small),
                            verticalAlignment = Alignment.Top,
                        ) {
                            SText("•", style = Type.body.copy(fontWeight = FontWeight.SemiBold), tone = TextTone.Link)
                            SText(capability, Modifier.weight(1f), style = Type.body, maxLines = Int.MAX_VALUE)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotebookLmBadge(
    label: String,
    description: String,
    background: androidx.compose.ui.graphics.Color,
    ink: androidx.compose.ui.graphics.Color,
) {
    Box(
        Modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(background)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        SText(label, style = Type.caption.copy(fontWeight = FontWeight.SemiBold, color = ink), maxLines = 2)
    }
}

@Composable
private fun AccountSummarySection(
    name: String?,
    email: String?,
    status: String,
    statusLabel: String,
    extraNote: String? = null,
) {
    val primary = name?.takeIf(String::isNotBlank) ?: email?.takeIf(String::isNotBlank) ?: "Not signed in"
    val secondary = if (!name.isNullOrBlank() && !email.isNullOrBlank()) email else null
    GroupedSection(header = "Account", footer = extraNote) {
        GroupedRow(
            title = primary,
            subtitle = secondary,
            titleMaxLines = Int.MAX_VALUE,
            subtitleMaxLines = Int.MAX_VALUE,
            trailing = { StatusPill(status, statusLabel) },
        )
    }
}

@Composable
private fun AccountServicesSection(
    services: List<AccountServiceRow>,
    interactive: Boolean,
    onToggle: (String, Boolean) -> Unit,
) {
    val p = LocalPalette.current
    GroupedSection(
        header = "Services",
        footer = "New permissions always need browser sign-in on your computer.",
    ) {
        services.forEach { service ->
            val headingText = if (!service.product.isNullOrBlank()) "${service.label} · ${service.product}" else service.label
            val notes = buildList {
                add(service.explanation)
                if (service.organizationOnly) add("Work or school account only.")
                if (service.adminConsent) add("May need admin approval.")
            }.joinToString(" ")
            Column(Modifier.fillMaxWidth()) {
                GroupedRow(
                    title = headingText,
                    subtitle = notes,
                    titleMaxLines = Int.MAX_VALUE,
                    subtitleMaxLines = Int.MAX_VALUE,
                    trailing = {
                        when {
                            service.canToggle -> Switch(
                                checked = service.on,
                                onCheckedChange = { onToggle(service.id, it) },
                                enabled = interactive,
                                modifier = Modifier.semantics { contentDescription = service.label },
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = p.primary,
                                    uncheckedTrackColor = p.surfaceContainerHighest,
                                ),
                            )
                            !service.granted -> Box(
                                Modifier
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(p.hover)
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                SText(
                                    "Allow on your computer",
                                    style = Type.caption.copy(fontWeight = FontWeight.Medium),
                                    tone = TextTone.Secondary,
                                    maxLines = Int.MAX_VALUE,
                                )
                            }
                            else -> Switch(
                                checked = service.on,
                                onCheckedChange = null,
                                enabled = false,
                                modifier = Modifier.semantics {
                                    contentDescription = service.label
                                    stateDescription = "Reconnect on your computer to change"
                                },
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = p.primary,
                                    uncheckedTrackColor = p.surfaceContainerHighest,
                                ),
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun StorageDetailSection(
    detail: ConnectionDetailPayload.Storage,
    interactive: Boolean,
    book: ConnectionsBook,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.large)) {
        GroupedSection(header = "On this computer") {
            detail.localDatabases.forEach { db ->
                LocalDatabaseItem(db, interactive, book)
            }
        }
        GroupedSection(header = "Online storage") {
            if (!detail.loaded) {
                SText(
                    "Loading saved storage places…",
                    Modifier.padding(Space.medium),
                    tone = TextTone.Secondary,
                )
            } else if (detail.places.isEmpty()) {
                SText(
                    "No online storage places added yet.",
                    Modifier.padding(Space.medium),
                    tone = TextTone.Secondary,
                    maxLines = Int.MAX_VALUE,
                )
            } else {
                detail.places.forEach { place ->
                    StoragePlaceItem(place, interactive, book)
                }
            }
        }
    }
}

@Composable
private fun LocalDatabaseItem(
    db: LocalDatabaseRow,
    interactive: Boolean,
    book: ConnectionsBook,
) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SText(db.name, style = Type.body.copy(fontWeight = FontWeight.Medium), maxLines = Int.MAX_VALUE)
                SText(db.description, style = Type.caption, tone = TextTone.Secondary, maxLines = Int.MAX_VALUE)
            }
            if (db.canToggle) {
                Switch(
                    checked = db.enabled,
                    onCheckedChange = { book.requestSetMcpEnabled(db.id, it) },
                    enabled = interactive,
                    modifier = Modifier.semantics { contentDescription = "${db.name} enabled" },
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = p.primary,
                        uncheckedTrackColor = p.surfaceContainerHighest,
                    ),
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            StatusPill(db.phase, db.phaseLabel)
            if (!db.installed) {
                SText("Set up on your computer", style = Type.caption, tone = TextTone.Muted, maxLines = Int.MAX_VALUE)
            } else if (!db.canToggle) {
                SText("Approve on your computer", style = Type.caption, tone = TextTone.Muted, maxLines = Int.MAX_VALUE)
            }
        }
    }
}

@Composable
private fun StoragePlaceItem(
    place: StoragePlaceRow,
    interactive: Boolean,
    book: ConnectionsBook,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SText(place.name, style = Type.body.copy(fontWeight = FontWeight.Medium), maxLines = Int.MAX_VALUE)
                SText(place.summary, style = Type.caption, tone = TextTone.Secondary, maxLines = Int.MAX_VALUE)
                SText(
                    if (place.allowSaving) "${place.serviceLabel} · Saving allowed" else "${place.serviceLabel} · Read-only",
                    style = Type.caption,
                    tone = TextTone.Muted,
                    maxLines = Int.MAX_VALUE,
                )
            }
            if (place.canCheck) {
                SButton(
                    "Check",
                    { book.checkStoragePlace(place.id) },
                    variant = ButtonVariant.Secondary,
                    compact = true,
                    enabled = interactive,
                    says = "Check ${place.name}",
                )
            }
        }
        StatusPill(place.status, place.statusLabel)
        place.problem?.takeIf(String::isNotBlank)?.let { problem ->
            NoticeBanner(Tone.Warning, problem)
        }
    }
}

@Composable
private fun McpDetailSection(
    detail: ConnectionDetailPayload.Mcp,
    interactive: Boolean,
    expandedIds: Set<String>,
    book: ConnectionsBook,
) {
    val summaryParts = buildList {
        add("${detail.summary.working} working")
        if (detail.summary.needsYou > 0) add("${detail.summary.needsYou} need you")
        if (detail.summary.paused > 0) add("${detail.summary.paused} paused")
    }.joinToString(" · ")

    Column(verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        SText(summaryParts, Modifier.padding(horizontal = Space.small), style = Type.caption, tone = TextTone.Secondary)
        if (detail.services.isEmpty()) {
            GroupedSection(header = "Connected apps") {
                SText(
                    "No apps or MCP servers added yet. Add them on your computer.",
                    Modifier.padding(Space.medium),
                    tone = TextTone.Secondary,
                    maxLines = Int.MAX_VALUE,
                )
            }
            return
        }
        detail.services.forEach { service ->
            McpServiceCard(
                service = service,
                expanded = service.id in expandedIds,
                interactive = interactive,
                book = book,
            )
        }
    }
}

@Composable
private fun McpServiceCard(
    service: McpServiceRow,
    expanded: Boolean,
    interactive: Boolean,
    book: ConnectionsBook,
) {
    val p = LocalPalette.current
    val transportLabel = if (service.transport == "program") "Local program" else "Web app"
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                SText(service.name, style = Type.sectionTitle, maxLines = Int.MAX_VALUE)
                SText(transportLabel, style = Type.caption, tone = TextTone.Secondary)
            }
            if (service.canToggle) {
                Switch(
                    checked = service.enabled,
                    onCheckedChange = { book.requestSetMcpEnabled(service.id, it) },
                    enabled = interactive,
                    modifier = Modifier.semantics { contentDescription = "${service.name} enabled" },
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = p.primary,
                        uncheckedTrackColor = p.surfaceContainerHighest,
                    ),
                )
            }
        }
        StatusPill(if (!service.enabled) "paused" else service.phase, service.phaseLabel)
        service.message?.takeIf(String::isNotBlank)?.let { msg ->
            NoticeBanner(Tone.Warning, msg)
        }
        if (service.usedByActiveWorkflows.isNotEmpty()) {
            SText(
                "Used by active workflows: ${service.usedByActiveWorkflows.joinToString(", ")}",
                style = Type.caption,
                tone = TextTone.Secondary,
                maxLines = Int.MAX_VALUE,
            )
        }
        if (!service.canToggle) {
            SText(
                "Approve this local program on your computer before changing it.",
                style = Type.caption,
                tone = TextTone.Muted,
                maxLines = Int.MAX_VALUE,
            )
        }
        if (service.canReconnect) {
            SButton(
                "Reconnect",
                { book.reconnectMcp(service.id) },
                Modifier.fillMaxWidth().heightIn(min = Layout.touch),
                variant = ButtonVariant.Secondary,
                compact = true,
                enabled = interactive,
                says = "Reconnect ${service.name}",
            )
        }
        if (service.tools.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Layout.touch)
                    .clip(RoundedCornerShape(Radius.button))
                    .clickable(
                        role = Role.Button,
                        onClickLabel = if (expanded) "Hide tools for ${service.name}" else "Show tools for ${service.name}",
                    ) { book.toggleMcpToolsExpanded(service.id) }
                    .padding(horizontal = Space.small, vertical = Space.snug),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                SText(
                    "${service.toolsOn} of ${service.toolsTotal} tools on",
                    Modifier.weight(1f),
                    style = Type.label,
                    tone = TextTone.Link,
                )
                SIcon(
                    SovraIcons.Chevron,
                    null,
                    Modifier.rotate(if (expanded) 90f else 0f),
                    tint = p.link,
                    size = 18.dp,
                )
            }
            if (expanded) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(Radius.control),
                    color = p.canvas,
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        service.tools.forEach { tool ->
                            McpToolItem(service, tool, interactive, book)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun McpToolItem(
    service: McpServiceRow,
    tool: McpToolRow,
    interactive: Boolean,
    book: ConnectionsBook,
) {
    val p = LocalPalette.current
    val label = tool.title.ifBlank { tool.name }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Layout.touch)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SText(label, style = Type.body.copy(fontWeight = FontWeight.Medium), maxLines = Int.MAX_VALUE)
            if (tool.description.isNotBlank()) {
                SText(tool.description, style = Type.caption, tone = TextTone.Secondary, maxLines = Int.MAX_VALUE)
            }
        }
        Switch(
            checked = tool.enabled,
            onCheckedChange = { book.setMcpToolEnabled(service.id, tool.name, it) },
            enabled = interactive && service.canToggle,
            modifier = Modifier.semantics { contentDescription = "$label tool" },
            colors = SwitchDefaults.colors(
                checkedTrackColor = p.primary,
                uncheckedTrackColor = p.surfaceContainerHighest,
            ),
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val p = LocalPalette.current
    GroupedRow(
        title = title,
        subtitle = subtitle,
        enabled = enabled,
        titleMaxLines = Int.MAX_VALUE,
        subtitleMaxLines = Int.MAX_VALUE,
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                modifier = Modifier.semantics { contentDescription = title },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = p.primary,
                    uncheckedTrackColor = p.surfaceContainerHighest,
                ),
            )
        },
    )
}

@Composable
internal fun ComputerOnlySection(
    note: String,
    canOpenDesktop: Boolean,
    desktopClosed: Boolean,
    connected: Boolean,
    onOpenDesktop: () -> Unit,
) {
    val whyDisabled = when {
        canOpenDesktop -> null
        desktopClosed -> "Open Sovra’s window on your computer to finish this step."
        !connected -> "Reconnect to your computer to open Connections there."
        else -> "Open Sovra’s window on your computer to make this change."
    }
    GroupedSection(
        header = "On your computer",
        footer = whyDisabled,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            SText(note, style = Type.body, tone = TextTone.Secondary, maxLines = Int.MAX_VALUE)
            SButton(
                "Open on computer",
                onOpenDesktop,
                Modifier.fillMaxWidth().heightIn(min = Layout.touch),
                variant = ButtonVariant.Secondary,
                enabled = canOpenDesktop,
                whyNot = whyDisabled,
            )
        }
    }
}

@Composable
internal fun StatusPill(phase: String, label: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val (icon, tint, ground) = when (phase.lowercase()) {
        "linked", "connected", "works" -> Triple(SovraIcons.Check, p.success, p.surfaceContainerHigh)
        "working", "connecting", "checking", "verifying", "loading", "checking_key" ->
            Triple(SovraIcons.Hourglass, p.link, p.selection)
        "needs_you", "error", "problem", "failed", "needs_sign_in", "needs_approval", "needs_client_details",
        "needs_setup", "awaiting_qr", "awaiting_owner", "unavailable", ->
            Triple(SovraIcons.Alert, p.warning, p.warningGround)
        "paused" -> Triple(SovraIcons.Pause, p.secondaryText, p.surfaceContainerHigh)
        else -> Triple(SovraIcons.Minus, p.secondaryText, p.surfaceContainerHigh)
    }
    Row(
        modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(ground)
            .semantics(mergeDescendants = true) { stateDescription = label }
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.compact),
    ) {
        SIcon(icon, null, tint = tint, size = 14.dp)
        SText(label, style = Type.caption.copy(fontWeight = FontWeight.SemiBold, color = tint), maxLines = 1)
    }
}
