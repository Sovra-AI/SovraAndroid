package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.ConnectorPhase
import ai.sovra.remote.protocol.ConnectorSetup
import ai.sovra.remote.protocol.ConnectorStep
import ai.sovra.remote.protocol.ConnectorStepState
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.Skill
import ai.sovra.remote.protocol.SkillCapability
import ai.sovra.remote.protocol.exampleLabel
import ai.sovra.remote.protocol.legacyGroupExamples
import ai.sovra.remote.protocol.opensCapabilityDirectly
import ai.sovra.remote.protocol.opensDesktopDirectly
import ai.sovra.remote.protocol.skillDraft
import ai.sovra.remote.protocol.visibleCapabilities
import ai.sovra.remote.protocol.watchConnector
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

/** A local guide in Chat that explains a skill, sets up its helper, and arms or opens it cleanly. */
@Composable
internal fun SkillHelpPanel(
    store: RemoteStore,
    name: String,
    skills: List<Skill>?,
    failed: Boolean,
    live: Boolean,
    canRunCommand: Boolean,
    hasFiles: Boolean,
    canFill: Boolean,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onUseSkill: (Skill) -> Unit,
    onRunCommand: (String) -> Unit,
    onSelectCapability: (String) -> Unit,
    onOpenGroups: () -> Unit = {},
) {
    val skill = skills?.firstOrNull { it.name == name }
    val groups = name == "groups"
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SText(if (groups) "Sovra Groups" else skill?.title ?: "Skill help",
                Modifier.weight(1f).semantics { heading() }, style = Type.sectionTitle)
            SButton("Close", onClose, variant = ButtonVariant.Ghost, compact = true, says = "Close skill help")
        }
        if (skill == null) {
            if (skills == null && !failed) SText("Getting skills from your computer…")
            else {
                SText("Couldn’t find this skill. Check that it’s enabled in Sovra on your computer.")
                SButton("Try again", onRetry)
            }
            return@Column
        }
        val catalog = skills.orEmpty()
        val capabilities = skill.visibleCapabilities(catalog)
        // Older computers supplied editable examples. Only an explicit capability opens a page.
        fun opensPage(row: SkillCapability) = capabilities.isNotEmpty() && opensCapabilityDirectly(row.draft, catalog)
        if (hasFiles && (groups || skill.opensDesktopDirectly() || capabilities.any(::opensPage))) {
            SText("Send or remove the attached files before opening a page.", tone = TextTone.Secondary)
        }
        if (groups) {
            var summary by remember(skill) { mutableStateOf<String?>(null) }
            LaunchedEffect(skill) {
                summary = if (skill.help.isBlank()) null else store.groupSummary()
                if (summary == null) summary = "Open Groups to see which groups you’ve joined on this computer."
            }
            Card(Modifier.fillMaxWidth()) {
                SText(summary ?: "Checking your Sovra groups…", style = Type.label)
                if (!skill.help.contains("WhatsApp")) {
                    SText("WhatsApp and Telegram are separate. Name the app to ask about its chats.", style = Type.caption, tone = TextTone.Secondary)
                }
                SButton(
                    "Open Groups",
                    onOpenGroups,
                    Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Primary,
                    enabled = !hasFiles,
                    hint = "Open Sovra Groups",
                )
            }
        }
        skill.connector?.let { initialConnector ->
            ConnectorSetupSection(store, skill.name, initialConnector, live)
        }
        val explanation = skill.help.ifBlank { skill.description }
        if (explanation.isNotBlank()) {
            SText(explanation)
        }
        if (skill.highlights.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                skill.highlights.forEach { highlight ->
                    Row(
                        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        SText("•", tone = TextTone.Secondary)
                        SText(highlight, Modifier.weight(1f))
                    }
                }
            }
        }
        if (!groups) {
            val direct = skill.opensDesktopDirectly()
            SButton(
                "Use skill",
                { if (direct) onRunCommand("/${skill.name}") else onUseSkill(skill) },
                Modifier.fillMaxWidth(),
                variant = ButtonVariant.Primary,
                enabled = if (direct) canRunCommand else live,
                hint = "Use ${skill.title}",
            )
        }
        val legacyGroupRows = if (capabilities.isEmpty()) {
            skill.legacyGroupExamples(catalog).map { example ->
                SkillCapability(label = exampleLabel(example, catalog), detail = "", draft = example)
            }
        } else {
            emptyList()
        }
        val subPages = capabilities.ifEmpty { legacyGroupRows }
        if (subPages.isNotEmpty()) {
            val blockedByDraft = !canFill && subPages.any {
                !opensPage(it) && skillDraft(it.draft, catalog).text.isNotEmpty()
            }
            if (blockedByDraft) {
                SText("Your draft is still here. Clear it below to switch commands.", tone = TextTone.Secondary, style = Type.caption)
            }
            subPages.forEach { capability ->
                val direct = opensPage(capability)
                val fillsText = !direct && skillDraft(capability.draft, catalog).text.isNotEmpty()
                val rowEnabled = when {
                    direct -> canRunCommand
                    fillsText -> live && canFill
                    else -> live
                }
                CapabilityRow(
                    capability = capability,
                    enabled = rowEnabled,
                    actionHint = if (direct) "Open ${capability.label}" else "Use ${capability.label}",
                    whyNot = if (!rowEnabled && fillsText && !canFill) "Clear your draft first" else null,
                    onClick = { if (direct) onRunCommand(capability.draft) else onSelectCapability(capability.draft) },
                )
            }
        }
    }
}

@Composable
private fun CapabilityRow(
    capability: SkillCapability,
    enabled: Boolean,
    actionHint: String,
    whyNot: String? = null,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Layout.control)
            .clip(shape)
            .background(p.surface)
            .border(1.dp, p.border, shape)
            .alpha(if (enabled) 1f else 0.6f)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = actionHint, onClick = onClick)
            .then(if (!enabled && whyNot != null) Modifier.semantics { stateDescription = whyNot } else Modifier)
            .padding(horizontal = Space.medium, vertical = Space.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.hair)) {
            SText(capability.label, style = Type.label)
            if (capability.detail.isNotBlank()) {
                SText(capability.detail, style = Type.caption, tone = TextTone.Secondary)
            }
        }
        SIcon(SovraIcons.Chevron, null, tint = p.mutedText, size = 18.dp)
    }
}

@Composable
private fun ConnectorSetupSection(
    store: RemoteStore,
    skillName: String,
    initialConnector: ConnectorSetup,
    live: Boolean,
) {
    val id = initialConnector.id
    var connector by remember(store, skillName, id) { mutableStateOf(initialConnector) }
    var actionError by remember(store, skillName, id) { mutableStateOf<String?>(null) }
    var requesting by remember(store, skillName, id) { mutableStateOf(false) }
    var refresh by remember(store, skillName, id) { mutableStateOf(0) }

    // One reader owns both the initial refresh and ongoing progress. A manual
    // check restarts the bounded read loop even if the phase has not changed.
    LaunchedEffect(store, skillName, id, live, refresh, requesting) {
        if (!live || requesting || actionError != null) return@LaunchedEffect
        actionError = watchConnector({ store.connectorStatus(id, skillName) }) { connector = it }
    }

    ConnectorSetupCard(connector, requesting || !live, actionError) {
        if (live && !requesting) {
            if (actionError != null || !connector.canInstallInChat || connector.phase == ConnectorPhase.Installing) {
                actionError = null
                refresh++
            } else {
                requesting = true
                store.launch {
                    try {
                        when (val result = store.installConnector(id, skillName)) {
                            is Outcome.Ok -> connector = result.value
                            is Outcome.Failed -> actionError = result.message
                        }
                    } finally {
                        requesting = false
                        if (actionError == null) refresh++
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectorSetupCard(
    connector: ConnectorSetup,
    requesting: Boolean,
    actionError: String?,
    onAction: () -> Unit,
) {
    val p = LocalPalette.current
    val ready = connector.ready || connector.phase == ConnectorPhase.Connected
    val (statusLabel, statusTone, badgeBg) = when {
        ready -> Triple("Ready to use", TextTone.Success, p.success.copy(alpha = 0.14f))
        connector.phase == ConnectorPhase.Installing -> Triple("Setting up…", TextTone.Link, p.selection)
        connector.phase == ConnectorPhase.NeedsSetup -> Triple("Needs setup", TextTone.Warning, p.warning.copy(alpha = 0.14f))
        connector.phase == ConnectorPhase.Failed -> Triple("Setup failed", TextTone.Danger, p.danger.copy(alpha = 0.14f))
        else -> Triple("Not connected", TextTone.Secondary, p.hover)
    }

    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            SText(connector.title, Modifier.weight(1f).semantics { heading() }, style = Type.label)
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(badgeBg)
                    .semantics(mergeDescendants = true) { contentDescription = "Status: $statusLabel" }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                SText(statusLabel, style = Type.caption, tone = statusTone)
            }
        }

        if (connector.summary.isNotBlank()) {
            SText(
                connector.summary,
                style = Type.caption,
                tone = if (ready) TextTone.Secondary else TextTone.Primary,
            )
        } else if (ready) {
            SText("Ready to use on your computer.", style = Type.caption, tone = TextTone.Secondary)
        }

        if (!ready && connector.phase == ConnectorPhase.Installing) {
            val activeStep = connector.steps.firstOrNull { it.state == ConnectorStepState.InProgress }?.label
            val progressTitle = activeStep ?: "Installing…"
            val percent = connector.percent
            Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SText(progressTitle, Modifier.weight(1f), style = Type.caption, tone = TextTone.Secondary)
                    if (percent != null) {
                        SText("$percent%", style = Type.caption, tone = TextTone.Secondary)
                    }
                }
                if (percent != null) {
                    LinearProgressIndicator(
                        progress = { percent / 100f },
                        modifier = Modifier.fillMaxWidth().semantics {
                            contentDescription = "Setup progress $percent percent"
                        },
                        color = p.ring,
                        trackColor = p.hover,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().semantics {
                            contentDescription = "Setup in progress"
                        },
                        color = p.ring,
                        trackColor = p.hover,
                    )
                }
            }
        }

        if (connector.steps.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.snug)) {
                connector.steps.forEach { step ->
                    ConnectorStepRow(step)
                }
            }
        }

        val errorMessage = actionError ?: connector.error.takeIf { connector.phase == ConnectorPhase.Failed }
        if (!errorMessage.isNullOrBlank()) {
            SText(errorMessage, style = Type.caption, tone = TextTone.Danger)
        } else if (connector.phase == ConnectorPhase.Failed) {
            SText("Setup didn’t finish. Try again or check Sovra on your computer.", style = Type.caption, tone = TextTone.Danger)
        }

        if (actionError != null || (!ready && !connector.canInstallInChat && connector.phase != ConnectorPhase.Installing)) {
            SButton("Check status", onAction, Modifier.fillMaxWidth(), enabled = !requesting)
        } else if (!ready && connector.canInstallInChat && connector.phase != ConnectorPhase.Installing) {
            val buttonLabel = when {
                connector.phase == ConnectorPhase.Failed -> "Try again"
                connector.actionLabel.isNotBlank() -> connector.actionLabel
                connector.phase == ConnectorPhase.NeedsSetup -> "Connect"
                else -> "Install"
            }
            SButton(
                buttonLabel,
                onAction,
                Modifier.fillMaxWidth(),
                variant = ButtonVariant.Primary,
                enabled = !requesting,
                says = buttonLabel,
            )
        }

        if (!ready && connector.fallbackLabel.isNotBlank()) {
            val fallbackText = if (connector.canInstallInChat) {
                "You can also finish this in Sovra on your computer: ${connector.fallbackLabel}."
            } else {
                "Finish setup in Sovra on your computer: ${connector.fallbackLabel}."
            }
            SText(fallbackText, style = Type.caption, tone = TextTone.Secondary)
        }
    }
}

@Composable
private fun ConnectorStepRow(step: ConnectorStep) {
    val p = LocalPalette.current
    val stateWord = when (step.state) {
        ConnectorStepState.Completed -> "Completed"
        ConnectorStepState.InProgress -> "In progress"
        ConnectorStepState.Failed -> "Failed"
        ConnectorStepState.Pending -> "Pending"
    }
    val spoken = buildString {
        append("$stateWord: ${step.label}")
        if (step.detail.isNotBlank()) append(". ${step.detail}")
    }
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = spoken },
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            when (step.state) {
                ConnectorStepState.Completed -> SIcon(SovraIcons.Check, null, tint = p.success, size = 16.dp)
                ConnectorStepState.InProgress -> CircularProgressIndicator(Modifier.size(14.dp), color = p.ring, strokeWidth = 2.dp)
                ConnectorStepState.Failed -> SIcon(SovraIcons.Close, null, tint = p.danger, size = 16.dp)
                ConnectorStepState.Pending -> Box(Modifier.size(8.dp).clip(CircleShape).background(p.mutedText.copy(alpha = 0.45f)))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.hair)) {
            SText(
                step.label,
                style = if (step.state == ConnectorStepState.InProgress) Type.label else Type.caption,
                tone = when (step.state) {
                    ConnectorStepState.Failed -> TextTone.Danger
                    ConnectorStepState.Pending -> TextTone.Secondary
                    else -> TextTone.Primary
                },
            )
            if (step.detail.isNotBlank()) {
                SText(step.detail, style = Type.caption, tone = TextTone.Secondary)
            }
        }
    }
}
