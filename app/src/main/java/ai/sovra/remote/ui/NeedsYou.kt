/*
 * What waits for the person, at the top of whichever page they open the app on, with one
 * button that goes to it. What belongs here is decided in notify/Plan.kt.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.DesktopNotice
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** One says itself what it is; several are counted. */
fun needsYouTitle(waiting: List<DesktopNotice>) = waiting.singleOrNull()?.title ?: "${waiting.size} things need you"

/**
 * @param waiting never empty.
 * @param goal the shared goal of the one agent that waits, which no heading shows here.
 */
@Composable
fun NeedsYouCard(waiting: List<DesktopNotice>, onOpen: () -> Unit, onDismiss: () -> Unit, goal: String? = null) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(p.surface).border(2.dp, p.warning, shape).padding(start = Space.medium, bottom = Space.medium, end = Space.compact, top = Space.compact),
        verticalArrangement = Arrangement.spacedBy(Space.compact),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SText(
                needsYouTitle(waiting),
                Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite },
                style = Type.label, maxLines = 3,
            )
            IconAction(SovraIcons.Close, "Hide this", onDismiss)
        }
        if (waiting.size == 1 && goal != null) SText(onTheGoal(goal), Modifier.padding(end = Space.compact), style = Type.caption, tone = TextTone.Secondary)
        SButton(
            "Open", onOpen, Modifier.fillMaxWidth().padding(end = Space.compact), variant = ButtonVariant.Primary,
            hint = if (waiting.size == 1) "Go to it" else "See all of them",
        )
    }
}
