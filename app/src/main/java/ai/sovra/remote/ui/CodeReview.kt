/* Review changes: every file that is different, compared with a commit or a branch, and which ones were looked at. */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.CodeReviewFile
import ai.sovra.remote.protocol.CodeReviewPanel
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.compareInReview
import ai.sovra.remote.protocol.ref
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

@Composable
internal fun ReviewPart(
    store: RemoteStore, place: PartPlace, review: CodeReviewPanel?, available: Boolean, busy: Boolean,
    press: (UiElement) -> Unit, onOpenOnComputer: () -> Unit,
) = PartPage(place) {
    if (review == null) {
        if (!available) NothingHere("Nothing to review yet", "Open a project with changes on your computer to compare and mark files reviewed here.")
        else CodeWaiting("Opening Review changes on your computer…", Modifier.padding(bottom = place.endRoom), spinning = busy) {
            SButton("Open Review changes", onOpenOnComputer, pill = true, enabled = !busy)
        }
        return@PartPage
    }
    CompareBox(store, review, busy)
    PartList(place, 20.dp) {
        review.status?.let { item(key = "state") { SText(it, Modifier.padding(horizontal = Space.small), style = Type.caption, tone = TextTone.Secondary) } }
        if (review.files.isEmpty()) item { SText(NO_CHANGED_FILES, Modifier.padding(Space.small), tone = TextTone.Secondary) }
        items(review.files, key = { it.mark.target }) { ReviewedFile(it, busy, press) }
    }
}

internal const val NO_CHANGED_FILES = "No changed files to review."

/** What the files are compared with. Empty is the last commit. */
@Composable
private fun CompareBox(store: RemoteStore, review: CodeReviewPanel, busy: Boolean) {
    val input = review.compareInput ?: return
    var base by rememberSaveable(input.target) { mutableStateOf("") }
    // Also when it is empty: the computer's own box may still hold what was compared last.
    val compare = {
        val words = base
        store.launch { store.perform { compareInReview(it, input.ref(), review.compareButton?.ref(), words) } }
        Unit
    }
    val box = @Composable { modifier: Modifier ->
        // While it is empty, the line under it says that this is the last commit.
        SearchBox(
            base, { base = it }, "Branch or commit", modifier,
            icon = SovraIcons.Link, clearLabel = "Clear compare target", enabled = !busy && input.disabled != true,
            onSearch = compare,
        )
    }
    val button = @Composable {
        review.compareButton?.let { SButton("Compare", compare, pill = true, enabled = !busy && it.disabled != true) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < BOX_AND_COMPARE * LocalDensity.current.fontScale) Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
            box(Modifier.fillMaxWidth())
            button()
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            box(Modifier.weight(1f))
            button()
        }
    }
}

/** From this width the hint in the box is whole beside its button. */
private val BOX_AND_COMPARE = 290.dp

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
