/*
 * What waits for the person, at the top of whichever page they open the app on, with one
 * button that goes to it. What belongs here is decided in notify/Plan.kt.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.DesktopNotice
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** One says itself what it is; several are counted. */
fun needsYouTitle(waiting: List<DesktopNotice>) = waiting.singleOrNull()?.title ?: "${waiting.size} things need you"

/**
 * @param waiting never empty.
 * @param goal the shared goal of the one agent that waits, which no heading shows here.
 * @param whole every word of it, also what the notice adds to its title: in a sheet, which scrolls.
 */
@Composable
fun NeedsYouCard(waiting: List<DesktopNotice>, onOpen: () -> Unit, onDismiss: () -> Unit, goal: String? = null, whole: Boolean = false) {
    val p = LocalPalette.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.card),
        color = p.surfaceContainerLow,
    ) {
        Column(
            Modifier.padding(start = Space.medium, end = Space.compact, top = Space.compact, bottom = Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                Box(
                    Modifier
                        .padding(top = Space.compact)
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(p.warningGround),
                    contentAlignment = Alignment.Center,
                ) {
                    SIcon(SovraIcons.Alert, null, tint = p.warning, size = 18.dp)
                }
                Column(
                    Modifier.weight(1f).padding(top = Space.compact),
                    verticalArrangement = Arrangement.spacedBy(Space.compact),
                ) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(Radius.pill))
                            .background(p.warningGround)
                            .padding(horizontal = Space.small, vertical = 2.dp),
                    ) {
                        SText(
                            if (waiting.size == 1) "Needs you" else "${waiting.size} waiting",
                            style = Type.caption.copy(fontWeight = FontWeight.SemiBold),
                            tone = TextTone.Warning,
                            maxLines = 1,
                        )
                    }
                    SText(
                        needsYouTitle(waiting),
                        Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
                        style = Type.label,
                        maxLines = if (whole) Int.MAX_VALUE else 3,
                    )
                    waiting.singleOrNull()?.body?.takeIf { whole && it.isNotBlank() }?.let { SText(it, style = Type.caption, tone = TextTone.Secondary) }
                }
                IconAction(SovraIcons.Close, "Hide this", onDismiss)
            }
            if (waiting.size == 1 && goal != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(end = Space.small)
                        .clip(RoundedCornerShape(Radius.control))
                        .background(p.surfaceContainerHigh)
                        .padding(horizontal = 12.dp, vertical = Space.small),
                ) {
                    SText(onTheGoal(goal), style = Type.caption, tone = TextTone.Secondary)
                }
            }
            SButton(
                "Open",
                onOpen,
                Modifier.fillMaxWidth().padding(end = Space.small),
                variant = ButtonVariant.Primary,
                hint = if (waiting.size == 1) "Go to it" else "See all of them",
            )
        }
    }
}
