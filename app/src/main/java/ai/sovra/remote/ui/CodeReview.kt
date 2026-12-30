/* Review changes: every file that is different, compared with a commit or a branch, and which ones were looked at. */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.CodeReviewFile
import ai.sovra.remote.protocol.CodeReviewPanel
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.fillCodeBox
import ai.sovra.remote.protocol.pressInCode
import ai.sovra.remote.protocol.ref
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun ReviewPart(
    store: RemoteStore, place: PartPlace, review: CodeReviewPanel?, available: Boolean, busy: Boolean,
    press: (UiElement) -> Unit, onOpenOnComputer: () -> Unit,
) = PartPage(place) {
    if (review == null) {
        if (!available) NothingHere("Nothing to review yet", "Open a project with changes on your computer to compare and mark files reviewed here.")
        else CodeWaiting("Opening Review changes on your computer…", Modifier.padding(bottom = place.bottomRoom)) {
            SButton("Open Review changes", onOpenOnComputer, pill = true, enabled = !busy)
        }
        return@PartPage
    }
    CompareBox(store, review, busy)
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = place.bottomRoom + Space.medium), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        review.status?.let { item(key = "state") { SText(it, Modifier.padding(horizontal = Space.small), style = Type.caption, tone = TextTone.Secondary) } }
        if (review.files.isEmpty()) item { SText("No changed files to review.", Modifier.padding(Space.small), tone = TextTone.Secondary) }
        items(review.files, key = { it.mark.target }) { ReviewedFile(it, busy, press) }
    }
}

/** What the files are compared with. Empty is the last commit. */
@Composable
private fun CompareBox(store: RemoteStore, review: CodeReviewPanel, busy: Boolean) {
    val input = review.compareInput ?: return
    var base by rememberSaveable(input.target) { mutableStateOf("") }
    val box = @Composable { modifier: Modifier ->
        SearchBox(
            base, { base = it }, "Branch or commit (empty = last commit)", modifier,
            icon = SovraIcons.Link, clearLabel = "Clear compare target", enabled = !busy && input.disabled != true,
            onSearch = {
                val words = base
                store.launch { store.perform { fillCodeBox(it, input.ref(), words) } }
            },
        )
    }
    val button = @Composable {
        review.compareButton?.let { compare ->
            SButton(
                "Compare",
                {
                    val words = base
                    store.launch {
                        if (words.isNotBlank()) store.perform { fillCodeBox(it, input.ref(), words) }
                        store.perform { pressInCode(it, compare.ref()) }
                    }
                },
                pill = true, enabled = !busy && compare.disabled != true,
            )
        }
    }
    if (largeText()) Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        box(Modifier.fillMaxWidth())
        button()
    } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
        box(Modifier.weight(1f))
        button()
    }
}

@Composable
private fun ReviewedFile(file: CodeReviewFile, busy: Boolean, press: (UiElement) -> Unit) {
    val p = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        HeadingRow(
            Modifier.fillMaxWidth().padding(start = Space.small),
            lead = { SIcon(if (file.reviewed) SovraIcons.Check else SovraIcons.Compose, null, tint = if (file.reviewed) p.success else p.warning, size = 18.dp) },
            end = {
                SButton(
                    if (file.reviewed) "Reviewed" else "Mark reviewed", { press(file.mark) }, compact = true, pill = true,
                    enabled = !busy && file.mark.disabled != true,
                    says = if (file.reviewed) "Reviewed: ${file.path}" else "Mark reviewed: ${file.path}",
                )
            },
            gap = 10.dp,
        ) { SText(file.path, style = Mono, maxLines = 3) }
        // The path is right above it.
        file.change?.let { OneGround { ChangeView(it, named = false) } }
    }
}
