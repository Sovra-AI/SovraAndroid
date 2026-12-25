package ai.sovra.remote.ui

import ai.sovra.remote.protocol.ActivityCard
import ai.sovra.remote.protocol.ActivityRow
import ai.sovra.remote.protocol.ResearchSource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun ResearchCard(card: ActivityCard, open: (sources: Boolean) -> Unit, readReport: (() -> Unit)?) {
    Card(Modifier.fillMaxWidth()) {
        ResearchSummary(card)
        if (readReport != null) SButton("Read report", readReport, Modifier.fillMaxWidth(), ButtonVariant.Primary)
        SButton("View research steps", { open(false) }, Modifier.fillMaxWidth())
        if (card.sources.isNotEmpty()) {
            SButton("Sources (${card.sources.size})", { open(true) }, Modifier.fillMaxWidth(), ButtonVariant.Ghost)
        }
    }
}

@Composable
private fun ResearchSummary(card: ActivityCard) {
    val p = LocalPalette.current
    val stage = when {
        card.interrupted -> "Research interrupted"
        card.partial -> "Partial report"
        card.finished -> "Research complete"
        card.phase == "planning" -> "Planning"
        card.phase == "writing" -> "Writing the report"
        else -> "Researching"
    }
    val tone = when {
        card.interrupted || card.partial -> TextTone.Warning
        card.finished -> TextTone.Success
        else -> TextTone.Link
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
        SIcon(SovraIcons.Search, null, tint = toneColor(tone), size = 18.dp)
        SText(stage, style = Type.label, tone = tone)
    }
    SText(card.title, Modifier.semantics { heading() }, style = Type.sectionTitle)
    if (card.rows.isNotEmpty()) {
        val done = card.rows.count { it.state == "Done" }
        LinearProgressIndicator(
            progress = { done.toFloat() / card.rows.size }, modifier = Modifier.fillMaxWidth(),
            color = toneColor(tone), trackColor = p.border,
        )
        val count = "$done of ${card.rows.size} steps complete"
        if (card.status != "$done of ${card.rows.size} goals finished") SText(count, tone = TextTone.Secondary)
    }
    if (card.status.isNotBlank()) SText(card.status, tone = if (card.interrupted || card.partial) tone else TextTone.Secondary)
    if (card.interrupted) SText("Review the steps and sources below. You can send the question again in chat.")
}

@Composable
internal fun ResearchDetails(card: ActivityCard, sources: Boolean, close: () -> Unit) {
    val p = LocalPalette.current
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(p.canvas).safeDrawingPadding().padding(horizontal = Space.medium),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.widthIn(max = Layout.readable).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SText(if (sources) "Sources" else "Research steps", Modifier.weight(1f).semantics { heading() }, style = Type.sectionTitle)
                SButton("Close", close, variant = ButtonVariant.Ghost)
            }
            LazyColumn(
                modifier = Modifier.widthIn(max = Layout.readable).fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                if (sources) {
                    item {
                        SText("Read means Sovra opened the page. Search results were suggested but not opened.", tone = TextTone.Secondary)
                    }
                    items(card.sources, key = { it.url }) { SourceLink(it) }
                } else {
                    item { Card(Modifier.fillMaxWidth()) { ResearchSummary(card) } }
                    if (card.rows.isEmpty()) item {
                        SText(if (card.finished) "No steps were recorded." else "Steps will appear as the plan takes shape.")
                    }
                    itemsIndexed(card.rows) { index, row -> ResearchStep(index + 1, row) }
                }
                if (card.sources.isEmpty()) item {
                    SText(if (card.finished) "No web sources were shared." else "No web sources yet.", tone = TextTone.Secondary)
                }
                item { VSpace(Space.small) }
            }
        }
    }
}

@Composable
private fun ResearchStep(number: Int, row: ActivityRow) {
    val p = LocalPalette.current
    var choice by rememberSaveable(row.title) { mutableStateOf<Boolean?>(null) }
    val expanded = choice ?: (row.state == "Working")
    val tone = when (row.state) {
        "Done" -> TextTone.Success
        "Working" -> TextTone.Link
        "Couldn’t finish" -> TextTone.Warning
        else -> TextTone.Secondary
    }
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Layout.control)
                .clickable(role = Role.Button, onClickLabel = if (expanded) "Hide step" else "Show step") { choice = !expanded }
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
            horizontalArrangement = Arrangement.spacedBy(Space.small), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                val count = when (val n = row.sources.size) { 0 -> ""; 1 -> " · 1 source"; else -> " · $n sources" }
                SText("Step $number · ${row.state}$count", style = Type.label, tone = tone)
                SText(row.title)
            }
            SIcon(SovraIcons.Chevron, null, modifier = Modifier.rotate(if (expanded) 90f else 0f), tint = p.link)
        }
        if (expanded) {
            if (row.detail.isNotBlank()) Markdown(row.detail)
            else if (row.sources.isEmpty()) SText(when (row.state) {
                "Waiting" -> "This step hasn’t started yet."
                "Working" -> "Waiting for the first update…"
                else -> "No further details were shared."
            }, tone = TextTone.Secondary)
            row.sources.forEach { source -> key(source.url) { SourceLink(source) } }
        }
    }
}

@Composable
private fun SourceLink(source: ResearchSource) {
    val p = LocalPalette.current
    val handler = LocalUriHandler.current
    var failed by remember(source.url) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = Layout.control).clip(RoundedCornerShape(Radius.button))
            .background(p.hover).clickable(role = Role.Button, onClickLabel = "Open ${source.host} on this device") {
                try {
                    handler.openUri(source.url)
                    failed = false
                } catch (_: IllegalArgumentException) {
                    failed = true
                } catch (_: SecurityException) {
                    failed = true
                }
            }.padding(Space.small),
        horizontalArrangement = Arrangement.spacedBy(Space.small), verticalAlignment = Alignment.CenterVertically,
    ) {
        SIcon(SovraIcons.Link, null, tint = p.link, size = 18.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            SText(source.title, style = Type.label, tone = TextTone.Link)
            SText("${if (source.read) "Read" else "Search result"} · ${source.host}", tone = TextTone.Secondary)
            if (failed) SText("Couldn’t open this page. Check your browser and try again.", tone = TextTone.Warning)
        }
    }
}
