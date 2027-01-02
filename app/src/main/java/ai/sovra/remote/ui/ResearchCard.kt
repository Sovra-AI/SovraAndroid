/*
 * Interactive Multi-Agent Deep Research card for Android, matching the desktop's
 * Plan Review & Live Research experience with plain-English controls, live telemetry,
 * safe web links, and exact colour/accessibility parity with `ui/Theme.kt`.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.ActivityCard
import ai.sovra.remote.protocol.ActivityRow
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.RESEARCH_COUNTDOWN_OPTIONS
import ai.sovra.remote.protocol.ResearchDepth
import ai.sovra.remote.protocol.ResearchHelperBadge
import ai.sovra.remote.protocol.ResearchHelperMode
import ai.sovra.remote.protocol.ResearchLaunchConfig
import ai.sovra.remote.protocol.ResearchRequest
import ai.sovra.remote.protocol.ResearchTeamSize
import ai.sovra.remote.protocol.reviewSeconds
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp

private val PHASE_STEPS = listOf("Plan", "Review", "Research", "Report")

private fun phaseIndex(activity: ActivityCard): Int = when {
    activity.interrupted -> when (activity.phase) {
        "writing" -> 3
        "researching" -> 2
        "reviewing" -> 1
        "planning" -> 0
        else -> 2
    }
    activity.finished || activity.phase == "done" -> PHASE_STEPS.size
    activity.phase == "writing" -> 3
    activity.phase == "researching" -> 2
    activity.phase == "reviewing" -> 1
    else -> 0
}

private fun phaseLabel(activity: ActivityCard): String = when {
    activity.interrupted -> "Interrupted"
    activity.partial -> "Partial report"
    activity.finished || activity.phase == "done" -> "Done"
    activity.phase == "writing" -> "Writing report"
    activity.phase == "researching" -> "Researching"
    activity.phase == "reviewing" -> "Review plan"
    else -> "Planning"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResearchCard(
    activity: ActivityCard,
    chatSession: String?,
    supportsResearch: Boolean,
    interactive: Boolean,
    store: RemoteStore,
    openDetails: (sources: Boolean) -> Unit = {},
    readReport: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    val runId = activity.runId
    val isReviewing = activity.phase == "reviewing" && !activity.finished
    val canControl = isReviewing && runId != null && chatSession != null && supportsResearch && interactive

    // Key draft customizations on `runId` so polling refreshes never overwrite user choices.
    val stateKey = runId ?: activity.title
    var depth by remember(stateKey) { mutableStateOf(ResearchDepth.fromWire(activity.depth)) }
    var teamSize by remember(stateKey) { mutableStateOf(ResearchTeamSize.fromCardLabel(activity.teamSize)) }
    var helperMode by remember(stateKey) { mutableStateOf(ResearchHelperMode.fromWire(activity.helperMode)) }
    var selectedHelpers by remember(stateKey) { mutableStateOf(activity.selectedHelpers.toSet()) }
    var focusNote by rememberSaveable(stateKey) { mutableStateOf(activity.focusNote) }
    // Planning and review share a run ID. Read the timer when the plan first arrives.
    var countdownSecs by remember(stateKey, isReviewing) {
        mutableStateOf(activity.countdown.reviewSeconds())
    }
    var saveAsDefault by remember(stateKey) { mutableStateOf(false) }
    var customizeOpen by rememberSaveable(stateKey) { mutableStateOf(false) }
    var locallyPaused by remember(stateKey) { mutableStateOf(false) }
    var pauseSent by remember(stateKey) { mutableStateOf(false) }
    var sending by remember(stateKey) { mutableStateOf(false) }

    val rowIds = remember(activity.rows) { activity.rows.mapNotNull { it.id } }
    val rowSignature = remember(stateKey, rowIds) { "$stateKey:${rowIds.joinToString(",")}" }
    var enabledGoalIds by remember(rowSignature) {
        mutableStateOf(activity.rows.filterNot { it.skipped }.mapNotNull { it.id }.toSet())
    }
    var expandedRows by remember(stateKey) { mutableStateOf(emptySet<String>()) }

    val isPaused = locallyPaused || activity.countdown?.paused == true
    val canStart = rowIds.isEmpty() || enabledGoalIds.isNotEmpty()

    fun buildConfig(): ResearchLaunchConfig = ResearchLaunchConfig(
        depth = depth,
        teamSize = teamSize,
        helperMode = helperMode,
        selectedHelpers = selectedHelpers.toList(),
        enabledGoalIds = if (rowIds.isEmpty()) emptyList() else rowIds.filter { it in enabledGoalIds },
        focusNote = focusNote,
        countdownSecs = countdownSecs,
        saveAsDefault = saveAsDefault,
    )

    fun pauseIfCountingDown() {
        if (!canControl || isPaused || pauseSent) return
        locallyPaused = true
        pauseSent = true
        val session = chatSession ?: return
        val id = runId ?: return
        store.launch {
            val result = store.research(ResearchRequest.Pause(session, id))
            if (result is Outcome.Failed) {
                locallyPaused = false
                pauseSent = false
            }
        }
    }

    fun sendAction(request: ResearchRequest) {
        if (sending || !canControl) return
        sending = true
        store.launch {
            try {
                store.research(request)
            } finally {
                sending = false
            }
        }
    }

    val shape = RoundedCornerShape(Radius.card)
    val accent = when {
        activity.interrupted || activity.partial -> p.warning
        activity.finished || activity.phase == "done" -> p.success
        isReviewing -> p.ring
        else -> p.primary
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.surface)
            .border(1.dp, if (isReviewing) p.ring else p.border, shape)
            .padding(Space.medium),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header: Title + Phase pill + plain-English status
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SText(
                    activity.title,
                    Modifier.semantics { heading() },
                    style = Type.sectionTitle,
                )
                if (activity.status.isNotBlank()) {
                    SText(activity.status, style = Type.caption, tone = TextTone.Secondary)
                }
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(accent.copy(alpha = if (p.dark) 0.18f else 0.12f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                SText(
                    phaseLabel(activity),
                    style = Type.caption.copy(fontWeight = FontWeight.SemiBold, color = accent),
                )
            }
        }

        if (activity.interrupted) {
            SText("Review the steps and sources below. You can send the question again in chat.", style = Type.caption, tone = TextTone.Secondary)
        }

        // 4-step Phase Stepper + sleek progress bar
        PhaseStepper(activity)

        // Live telemetry pills
        activity.telemetry?.takeIf { it.hasAny }?.let { t ->
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Space.snug),
                verticalArrangement = Arrangement.spacedBy(Space.snug),
            ) {
                if (t.sitesFound > 0) TelemetryPill("${t.sitesFound} ${if (t.sitesFound == 1) "site" else "sites"}")
                if (t.pagesRead > 0) TelemetryPill("${t.pagesRead} read")
                if (t.domainsCount > 0) TelemetryPill("${t.domainsCount} ${if (t.domainsCount == 1) "domain" else "domains"}")
                if (t.searchesRun > 0) TelemetryPill("${t.searchesRun} ${if (t.searchesRun == 1) "search" else "searches"}")
                if (t.factsCount > 0) TelemetryPill("${t.factsCount} ${if (t.factsCount == 1) "fact noted" else "facts noted"}")
            }
        }

        // Live viewing chips & domain pills
        if (activity.activeSites.isNotEmpty() || activity.domains.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Space.snug),
                verticalArrangement = Arrangement.spacedBy(Space.snug),
            ) {
                activity.activeSites.forEach { site ->
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(p.selection)
                            .border(1.dp, p.ring.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .semantics(mergeDescendants = true) { contentDescription = "Viewing $site" },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.snug),
                    ) {
                        StatusDot(p.ring)
                        SText("Viewing $site", style = Type.caption.copy(fontWeight = FontWeight.Medium), tone = TextTone.Link, maxLines = 1)
                    }
                }
                activity.domains.forEach { entry ->
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(p.hover)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .semantics(mergeDescendants = true) {
                                contentDescription = "${entry.domain}, ${if (entry.read) "read" else "found"}"
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        StatusDot(if (entry.read) p.success else p.mutedText)
                        SText(entry.domain, style = Type.caption, tone = if (entry.read) TextTone.Primary else TextTone.Secondary, maxLines = 1)
                    }
                }
            }
        }

        // Highlighted Plan Blueprint rows
        if (activity.rows.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                activity.rows.forEachIndexed { index, row ->
                    val rowKey = row.id ?: "row-$index"
                    val isEnabled = row.id == null || row.id in enabledGoalIds
                    val isExpanded = rowKey in expandedRows
                    ResearchStepRow(
                        row = row,
                        canToggle = isReviewing && row.id != null && canControl,
                        included = isEnabled,
                        expanded = isExpanded,
                        onToggleIncluded = {
                            val id = row.id ?: return@ResearchStepRow
                            pauseIfCountingDown()
                            enabledGoalIds = if (id in enabledGoalIds) enabledGoalIds - id else enabledGoalIds + id
                        },
                        onToggleExpanded = {
                            expandedRows = if (rowKey in expandedRows) expandedRows - rowKey else expandedRows + rowKey
                        },
                    )
                }
            }
        }

        // Calm countdown bar & Plan Review actions
        if (isReviewing && runId != null) {
            activity.countdown?.let { countdown ->
                val total = countdown.totalSecs.coerceAtLeast(1)
                val fraction by animateFloatAsState(
                    targetValue = if (isPaused) 1f else (countdown.remainingSecs.toFloat() / total).coerceIn(0f, 1f),
                    label = "researchCountdown",
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.button))
                        .background(p.hover)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(Space.snug),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        StatusDot(if (isPaused) p.warning else p.ring)
                        SText(
                            when {
                                isPaused -> "Paused · ready when you are"
                                countdown.remainingSecs <= 0 -> "Starting research…"
                                else -> "Starting in ${countdown.remainingSecs}s…"
                            },
                            style = Type.caption.copy(fontWeight = FontWeight.Medium),
                            tone = TextTone.Primary,
                        )
                    }
                    if (!isPaused && countdown.totalSecs > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(p.border),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(fraction)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(p.primaryGradient),
                            )
                        }
                    }
                }
            }

            if (!supportsResearch) {
                SText(
                    "Update Sovra on your computer to adjust this research plan from your phone.",
                    style = Type.caption,
                    tone = TextTone.Secondary,
                )
            } else {
                // Primary start + Pause + Customize + Cancel
                SButton(
                    label = if (isPaused) "Start research" else "Start now",
                    onClick = {
                        val session = chatSession ?: return@SButton
                        sendAction(ResearchRequest.Start(session, runId, buildConfig()))
                    },
                    modifier = Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Primary,
                    enabled = canControl && !sending && canStart,
                    whyNot = if (!canStart) "Choose at least one step to start." else "Reconnect to start research.",
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                    verticalArrangement = Arrangement.spacedBy(Space.small),
                ) {
                    if (!isPaused) {
                        SButton(
                            label = "Pause",
                            onClick = ::pauseIfCountingDown,
                            compact = true,
                            enabled = canControl && !sending,
                            hint = "Pause the auto-start timer",
                        )
                    }
                    SButton(
                        label = if (customizeOpen) "Hide options" else "Customize",
                        onClick = {
                            pauseIfCountingDown()
                            customizeOpen = !customizeOpen
                        },
                        compact = true,
                        variant = if (customizeOpen) ButtonVariant.Secondary else ButtonVariant.Ghost,
                        enabled = canControl && !sending,
                        hint = if (customizeOpen) "Hide research options" else "Customize report length, team size, and helpers",
                    )
                    SButton(
                        label = "Cancel",
                        onClick = {
                            val session = chatSession ?: return@SButton
                            sendAction(ResearchRequest.Cancel(session, runId))
                        },
                        compact = true,
                        variant = ButtonVariant.Danger,
                        enabled = canControl && !sending,
                        hint = "Cancel this research plan",
                    )
                }

                // Collapsible Customize panel
                AnimatedVisibility(visible = customizeOpen) {
                    CustomizeResearchPanel(
                        availableHelpers = activity.availableHelpers,
                        depth = depth,
                        onDepth = {
                            pauseIfCountingDown()
                            depth = it
                        },
                        teamSize = teamSize,
                        onTeamSize = {
                            pauseIfCountingDown()
                            teamSize = it
                        },
                        helperMode = helperMode,
                        onHelperMode = {
                            pauseIfCountingDown()
                            helperMode = it
                        },
                        selectedHelpers = selectedHelpers,
                        onToggleHelper = { id ->
                            pauseIfCountingDown()
                            selectedHelpers = if (id in selectedHelpers) selectedHelpers - id else selectedHelpers + id
                        },
                        focusNote = focusNote,
                        onFocusNote = {
                            pauseIfCountingDown()
                            focusNote = it
                        },
                        countdownSecs = countdownSecs,
                        onCountdownSecs = {
                            pauseIfCountingDown()
                            countdownSecs = it
                        },
                        saveAsDefault = saveAsDefault,
                        onSaveAsDefault = {
                            pauseIfCountingDown()
                            saveAsDefault = !saveAsDefault
                        },
                        enabled = canControl && !sending,
                        onUpdatePlan = {
                            val session = chatSession ?: return@CustomizeResearchPanel
                            sendAction(ResearchRequest.Regenerate(session, runId, buildConfig()))
                        },
                    )
                }
            }
        }

        // Report & full-screen steps/sources actions preserved from origin/main
        if (readReport != null) {
            SButton("Read report", readReport, Modifier.fillMaxWidth(), ButtonVariant.Primary)
        }
        if (activity.rows.isNotEmpty() || activity.finished || activity.sources.isNotEmpty()) {
            SButton("View research steps", { openDetails(false) }, Modifier.fillMaxWidth(), ButtonVariant.Ghost)
        }
        if (activity.sources.isNotEmpty()) {
            SButton("Sources (${activity.sources.size})", { openDetails(true) }, Modifier.fillMaxWidth(), ButtonVariant.Ghost)
        }
    }
}

@Composable
private fun PhaseStepper(activity: ActivityCard) {
    val phase = activity.phase
    val finished = activity.finished
    val p = LocalPalette.current
    val currentStep = phaseIndex(activity)
    val targetProgress = when {
        finished || phase == "done" -> 1f
        phase == "writing" -> 0.85f
        phase == "researching" -> 0.6f
        phase == "reviewing" -> 0.35f
        else -> 0.12f
    }
    val progress by animateFloatAsState(targetValue = targetProgress, label = "researchProgress")
    val fillColor = when {
        activity.interrupted || activity.partial -> p.warning
        finished || phase == "done" -> p.success
        else -> p.primary
    }

    Column(verticalArrangement = Arrangement.spacedBy(Space.snug)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(p.hover),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(progress)
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(fillColor),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {
                    contentDescription = "Step ${minOf(currentStep + 1, PHASE_STEPS.size)} of ${PHASE_STEPS.size}: ${phaseLabel(activity)}"
                },
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            PHASE_STEPS.forEachIndexed { index, label ->
                val done = index < currentStep
                val active = index == currentStep && currentStep < PHASE_STEPS.size
                val tone = when {
                    done -> TextTone.Success
                    active -> TextTone.Primary
                    else -> TextTone.Muted
                }
                SText(
                    text = if (done) "✓ $label" else label,
                    style = Type.caption.copy(fontWeight = if (active || done) FontWeight.SemiBold else FontWeight.Normal),
                    tone = tone,
                )
            }
        }
    }
}

@Composable
private fun TelemetryPill(text: String) {
    val p = LocalPalette.current
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(p.hover)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        SText(text, style = Type.caption, tone = TextTone.Secondary)
    }
}

@Composable
private fun ResearchStepRow(
    row: ActivityRow,
    canToggle: Boolean,
    included: Boolean,
    expanded: Boolean,
    onToggleIncluded: () -> Unit,
    onToggleExpanded: () -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.button)
    val hasDetails = row.detail.isNotBlank() || row.sources.isNotEmpty() || row.searchesRun > 0 || row.factsNoted > 0
    val effectiveIncluded = included && !row.skipped
    val stateTone = when {
        !effectiveIncluded -> TextTone.Muted
        row.state.equals("Done", ignoreCase = true) -> TextTone.Success
        row.state.equals("Working", ignoreCase = true) -> TextTone.Link
        row.state.contains("finish", ignoreCase = true) || row.state.contains("fail", ignoreCase = true) -> TextTone.Warning
        else -> TextTone.Secondary
    }

    Column(
        Modifier
            .fillMaxWidth()
            .alpha(if (effectiveIncluded) 1f else 0.62f)
            .clip(shape)
            .background(if (p.dark) p.canvas else p.hover.copy(alpha = 0.6f))
            .border(1.dp, p.border, shape),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Layout.control)
                .then(
                    when {
                        canToggle -> Modifier
                            .clickable(role = Role.Checkbox, onClickLabel = "${if (effectiveIncluded) "Skip" else "Include"} ${row.title}", onClick = onToggleIncluded)
                            .semantics {
                                selected = effectiveIncluded
                                stateDescription = if (effectiveIncluded) "Included" else "Skipped"
                            }
                        hasDetails -> Modifier.clickable(
                            role = Role.Button,
                            onClickLabel = "${if (expanded) "Hide" else "Show"} details for ${row.title}",
                            onClick = onToggleExpanded,
                        )
                        else -> Modifier
                    },
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (canToggle) {
                Box(
                    Modifier
                        .padding(top = 2.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (effectiveIncluded) p.primary else p.surface)
                        .border(1.5.dp, if (effectiveIncluded) p.primary else p.controlBorder, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (effectiveIncluded) SIcon(SovraIcons.Check, null, size = 14.dp, tint = p.primaryForeground)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SText(
                    row.title,
                    style = Type.label.copy(textDecoration = if (!effectiveIncluded) TextDecoration.LineThrough else TextDecoration.None),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.snug),
                ) {
                    row.helper?.let { badge ->
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(p.selection)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            val label = listOf(badge.icon, badge.name).filter { it.isNotBlank() }.joinToString(" ")
                            SText(label, style = Type.caption.copy(fontWeight = FontWeight.Medium), tone = TextTone.Link, maxLines = 1)
                        }
                    }
                    if (row.isDeliverable) {
                        SText("Report", style = Type.caption, tone = TextTone.Secondary)
                    }
                    val statusWord = when {
                        !effectiveIncluded -> "Skipped"
                        !row.activeSite.isNullOrBlank() && row.state.equals("Working", ignoreCase = true) -> "Viewing ${row.activeSite}"
                        else -> row.state
                    }
                    if (statusWord.isNotBlank()) {
                        SText(statusWord, style = Type.caption, tone = stateTone, maxLines = 1)
                    }
                }
            }
            if (hasDetails) {
                Box(
                    Modifier
                        .size(Layout.control)
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "${if (expanded) "Hide" else "Show"} sources and details for ${row.title}",
                            onClick = onToggleExpanded,
                        )
                        .semantics { contentDescription = if (expanded) "Hide details" else "Show details" },
                    contentAlignment = Alignment.Center,
                ) {
                    SText(
                        if (expanded) "▾" else "▸",
                        style = Type.sectionTitle,
                        tone = TextTone.Secondary,
                    )
                }
            }
        }

        AnimatedVisibility(visible = expanded && hasDetails) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                if (row.detail.isNotBlank()) {
                    SText(row.detail, style = Type.caption, tone = TextTone.Secondary)
                }
                if (row.searchesRun > 0 || row.factsNoted > 0) {
                    val parts = buildList {
                        if (row.searchesRun > 0) add("${row.searchesRun} ${if (row.searchesRun == 1) "search" else "searches"}")
                        if (row.factsNoted > 0) add("${row.factsNoted} ${if (row.factsNoted == 1) "fact noted" else "facts noted"}")
                    }
                    SText(parts.joinToString(" · "), style = Type.caption, tone = TextTone.Muted)
                }
                if (row.sources.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                        row.sources.forEach { source ->
                            key(source.url) { SourceLink(source) }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomizeResearchPanel(
    availableHelpers: List<ResearchHelperBadge>,
    depth: ResearchDepth,
    onDepth: (ResearchDepth) -> Unit,
    teamSize: ResearchTeamSize,
    onTeamSize: (ResearchTeamSize) -> Unit,
    helperMode: ResearchHelperMode,
    onHelperMode: (ResearchHelperMode) -> Unit,
    selectedHelpers: Set<String>,
    onToggleHelper: (String) -> Unit,
    focusNote: String,
    onFocusNote: (String) -> Unit,
    countdownSecs: Int?,
    onCountdownSecs: (Int?) -> Unit,
    saveAsDefault: Boolean,
    onSaveAsDefault: () -> Unit,
    enabled: Boolean,
    onUpdatePlan: () -> Unit,
) {
    val p = LocalPalette.current
    val angles = remember(availableHelpers) { availableHelpers.filter { it.isResearchAngle } }
    val teamHelpers = remember(availableHelpers) { availableHelpers.filter { it.isTeamHelper } }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = Space.compact)
            .clip(RoundedCornerShape(Radius.button))
            .background(p.hover.copy(alpha = if (p.dark) 0.55f else 0.75f))
            .border(1.dp, p.border, RoundedCornerShape(Radius.button))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Report length
        Column(verticalArrangement = Arrangement.spacedBy(Space.snug)) {
            SText("Report length", style = Type.label)
            Segmented(
                options = ResearchDepth.entries.map { it.label },
                selected = ResearchDepth.entries.indexOf(depth).coerceAtLeast(0),
                onSelect = { if (enabled) onDepth(ResearchDepth.entries[it]) },
            )
        }

        // Team size
        Column(verticalArrangement = Arrangement.spacedBy(Space.snug)) {
            SText("Team size", style = Type.label)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Space.snug),
                verticalArrangement = Arrangement.spacedBy(Space.snug),
            ) {
                ResearchTeamSize.PRESETS.forEach { preset ->
                    SelectablePill(
                        label = preset.shortLabel,
                        isSelected = preset == teamSize,
                        enabled = enabled,
                        description = "Team size ${preset.shortLabel}",
                        onClick = { onTeamSize(preset) },
                    )
                }
            }
            SText(teamSize.summaryHint, style = Type.caption, tone = TextTone.Secondary)
        }

        // Helpers & angles
        Column(verticalArrangement = Arrangement.spacedBy(Space.snug)) {
            SText("Helpers & angles", style = Type.label)
            Segmented(
                options = ResearchHelperMode.entries.map { it.label },
                selected = ResearchHelperMode.entries.indexOf(helperMode).coerceAtLeast(0),
                onSelect = { if (enabled) onHelperMode(ResearchHelperMode.entries[it]) },
            )
            if (helperMode == ResearchHelperMode.Selected) {
                if (availableHelpers.isEmpty()) {
                    SText("No extra helpers are listed yet. Sovra will match the best angles automatically.", style = Type.caption, tone = TextTone.Secondary)
                } else {
                    if (angles.isNotEmpty()) {
                        SText("Research angles", style = Type.caption.copy(fontWeight = FontWeight.SemiBold), tone = TextTone.Secondary)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(Space.snug),
                            verticalArrangement = Arrangement.spacedBy(Space.snug),
                        ) {
                            angles.forEach { helper ->
                                val label = listOf(helper.icon, helper.name).filter { it.isNotBlank() }.joinToString(" ")
                                SelectablePill(
                                    label = label,
                                    isSelected = helper.id in selectedHelpers,
                                    enabled = enabled,
                                    description = helper.displayLabel,
                                    onClick = { onToggleHelper(helper.id) },
                                )
                            }
                        }
                    }
                    if (teamHelpers.isNotEmpty()) {
                        SText("Your team", style = Type.caption.copy(fontWeight = FontWeight.SemiBold), tone = TextTone.Secondary)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(Space.snug),
                            verticalArrangement = Arrangement.spacedBy(Space.snug),
                        ) {
                            teamHelpers.forEach { helper ->
                                val label = listOf(helper.icon, helper.name).filter { it.isNotBlank() }.joinToString(" ")
                                SelectablePill(
                                    label = label,
                                    isSelected = helper.id in selectedHelpers,
                                    enabled = enabled,
                                    description = helper.displayLabel,
                                    onClick = { onToggleHelper(helper.id) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Optional Focus note + Update plan
        Column(verticalArrangement = Arrangement.spacedBy(Space.snug)) {
            SText("Focus note (optional)", style = Type.label)
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Layout.control)
                    .clip(RoundedCornerShape(Radius.button))
                    .background(p.surface)
                    .border(1.dp, p.controlBorder, RoundedCornerShape(Radius.button))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (focusNote.isEmpty()) {
                    SText("Anything to focus on or skip…", style = Type.body, tone = TextTone.Muted, maxLines = 1)
                }
                BasicTextField(
                    value = focusNote,
                    onValueChange = onFocusNote,
                    enabled = enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "Focus note for the research plan" },
                    textStyle = Type.body.copy(color = p.text),
                    cursorBrush = SolidColor(p.ring),
                )
            }
            SButton(
                label = "Update plan",
                onClick = onUpdatePlan,
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Secondary,
                enabled = enabled,
                hint = "Rebuild the research plan using these choices",
            )
        }

        // Auto-start timer
        Column(verticalArrangement = Arrangement.spacedBy(Space.snug)) {
            SText("Auto-start timer", style = Type.label)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Space.snug),
                verticalArrangement = Arrangement.spacedBy(Space.snug),
            ) {
                RESEARCH_COUNTDOWN_OPTIONS.forEach { option ->
                    SelectablePill(
                        label = option.label,
                        isSelected = countdownSecs == option.seconds,
                        enabled = enabled,
                        description = "Auto-start timer: ${option.label}",
                        onClick = { onCountdownSecs(option.seconds) },
                    )
                }
            }
        }

        // Remember as defaults
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Layout.control)
                .clip(RoundedCornerShape(Radius.button))
                .clickable(
                    enabled = enabled,
                    role = Role.Checkbox,
                    onClickLabel = "Remember as my defaults",
                    onClick = onSaveAsDefault,
                )
                .semantics {
                    selected = saveAsDefault
                    stateDescription = if (saveAsDefault) "Checked" else "Not checked"
                }
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(Radius.small))
                    .background(if (saveAsDefault) p.primary else p.surface)
                    .border(1.5.dp, if (saveAsDefault) p.primary else p.controlBorder, RoundedCornerShape(Radius.small)),
                contentAlignment = Alignment.Center,
            ) {
                if (saveAsDefault) SIcon(SovraIcons.Check, null, size = 14.dp, tint = p.primaryForeground)
            }
            SText("Remember as my defaults", style = Type.label, maxLines = 2)
        }
    }
}

@Composable
private fun SelectablePill(
    label: String,
    isSelected: Boolean,
    enabled: Boolean,
    description: String,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(999.dp)
    Box(
        Modifier
            .heightIn(min = Layout.control)
            .clip(shape)
            .background(if (isSelected) p.selection else p.surface)
            .border(1.dp, if (isSelected) p.ring else p.border, shape)
            .alpha(if (enabled) 1f else 0.5f)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = description, onClick = onClick)
            .semantics {
                selected = isSelected
                contentDescription = description
            }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        SText(
            label,
            style = Type.caption.copy(fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium),
            tone = if (isSelected) TextTone.Link else TextTone.Primary,
            maxLines = 1,
        )
    }
}
