/*
 * The connection, as the person sees it. With nothing from the computer to show yet, a calm
 * page of its own: what is happening, what to check, and one clear button. With the last
 * view still on screen, only a slim banner over it. The wording is `ConnectionStatus`.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.ConnectionAction
import ai.sovra.remote.data.ConnectionMood
import ai.sovra.remote.data.ConnectionProgress
import ai.sovra.remote.data.ConnectionView
import ai.sovra.remote.data.Phase
import ai.sovra.remote.data.QUIET_MS
import ai.sovra.remote.data.actionLabel
import ai.sovra.remote.data.connectionBanner
import ai.sovra.remote.data.developerLog
import ai.sovra.remote.data.pairingStatus
import ai.sovra.remote.data.showConnectionCard
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** The current time, updated once a second while composed. */
@Composable
fun rememberNow(everyMs: Long = 1000): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(everyMs) {
        while (true) {
            delay(everyMs)
            now = System.currentTimeMillis()
        }
    }
    return now
}

/**
 * The computer has been out of reach for longer than a quick reconnect takes. What a page takes
 * away because of that stays for a short blip, so nothing moves for it. True at once where the
 * loss is older than this page: after turning the phone, or on the way back to it.
 */
@Composable
fun rememberCutOff(live: Boolean, progress: ConnectionProgress?): Boolean {
    var cutOff by remember { mutableStateOf(!live && progress != null && showConnectionCard(progress, System.currentTimeMillis())) }
    LaunchedEffect(live) {
        if (live) cutOff = false
        else if (!cutOff) {
            delay(QUIET_MS)
            cutOff = true
        }
    }
    // The effect runs after the page was drawn: with the answer everything is back at once.
    return cutOff && !live
}

/** The picture for a state: what kind of moment this is, at a glance. */
private fun symbol(mood: ConnectionMood, phase: Phase): ImageVector = when (mood) {
    ConnectionMood.Trying -> SovraIcons.Signal
    ConnectionMood.Waiting -> SovraIcons.WifiOff
    ConnectionMood.Attention -> when (phase) {
        Phase.Disabled -> SovraIcons.PhoneOff
        Phase.Busy -> SovraIcons.Hourglass
        Phase.Incompatible -> SovraIcons.Refresh
        else -> SovraIcons.Link
    }
}

/** The state's picture in a soft disc. While trying, a ring breathes out from it. */
@Composable
private fun ConnectionMark(mood: ConnectionMood, phase: Phase) {
    val p = LocalPalette.current
    val tint = when (mood) {
        ConnectionMood.Trying -> p.link
        ConnectionMood.Waiting -> p.warning
        ConnectionMood.Attention -> if (phase == Phase.Revoked || phase == Phase.Incompatible) p.danger else p.warning
    }
    val disc = 88.dp
    // Room for the ring, so it never pushes the text about.
    Box(Modifier.size(disc * 1.5f), contentAlignment = Alignment.Center) {
        if (mood == ConnectionMood.Trying) {
            // The system's "remove animations" setting stills this by itself.
            val breath by rememberInfiniteTransition(label = "connecting").animateFloat(
                0f, 1f, infiniteRepeatable(tween(1600, easing = LinearOutSlowInEasing), RepeatMode.Restart), label = "ring",
            )
            Box(
                Modifier
                    .size(disc)
                    .graphicsLayer {
                        scaleX = 1f + 0.45f * breath
                        scaleY = 1f + 0.45f * breath
                        alpha = 1f - breath
                    }
                    .border(2.dp, tint.copy(alpha = 0.35f), CircleShape),
            )
        }
        Box(Modifier.size(disc).clip(CircleShape).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            SIcon(symbol(mood, phase), null, size = 38.dp, tint = tint)
        }
    }
}

/** A full page for the connection, shown when there is nothing from the computer to show. */
@Composable
fun ConnectionScreen(
    view: ConnectionView,
    phase: Phase,
    route: String?,
    /** Developer mode keeps the transport's log open. */
    developer: Boolean,
    onAction: (ConnectionAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var details by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = Space.large),
        verticalArrangement = Arrangement.spacedBy(Space.medium, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.widthIn(max = 440.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Space.medium),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ConnectionMark(view.mood, phase)
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Space.small),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SText(
                    view.title,
                    Modifier.semantics { heading() },
                    style = Type.title.copy(textAlign = TextAlign.Center),
                )
                SText(
                    view.message,
                    Modifier.semantics { if (view.mood == ConnectionMood.Waiting) liveRegion = LiveRegionMode.Polite },
                    style = Type.body.copy(textAlign = TextAlign.Center),
                    tone = TextTone.Secondary,
                )
            }
            if (view.checks.isNotEmpty()) {
                Card(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                    SText("Check that", style = Type.label, tone = TextTone.Secondary)
                    view.checks.forEach { check ->
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalAlignment = Alignment.CenterVertically) {
                            SText("•", tone = TextTone.Muted)
                            SText(check)
                        }
                    }
                }
            }
            view.primary?.let { SButton(actionLabel(it), { onAction(it) }, Modifier.fillMaxWidth(), variant = ButtonVariant.Primary) }
            view.secondary?.let { SButton(actionLabel(it), { onAction(it) }, Modifier.fillMaxWidth()) }
            if (view.details.isNotEmpty() || developer) {
                if (!developer) {
                    SButton(if (details) "Hide details" else "Details", { details = !details }, compact = true, variant = ButtonVariant.Ghost)
                }
                if (details || developer) {
                    if (view.details.isNotEmpty()) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                            view.details.forEach { SText(it, style = Type.caption, tone = TextTone.Muted) }
                        }
                    }
                    DeveloperPanel(phase.name.lowercase(), route, ::developerLog)
                }
            }
        }
    }
}

/** Recovery stays readable when an action and large text cannot share a line. */
@Composable
fun ConnectionBanner(view: ConnectionView, computer: String, onAction: (ConnectionAction) -> Unit) {
    val p = LocalPalette.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.field),
        color = p.surfaceContainerLow,
    ) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().heightIn(min = Layout.control).padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            val stacked = maxWidth < 360.dp * LocalDensity.current.fontScale
            val message: @Composable () -> Unit = {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalAlignment = Alignment.CenterVertically) {
                    if (view.mood == ConnectionMood.Trying) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = p.ring, strokeWidth = 2.dp)
                    } else {
                        SIcon(SovraIcons.WifiOff, null, size = 16.dp, tint = p.warning)
                    }
                    SText(connectionBanner(view, computer), Modifier.weight(1f), style = Type.caption, tone = TextTone.Secondary)
                }
            }
            val action: @Composable () -> Unit = {
                view.primary?.let { SButton(actionLabel(it), { onAction(it) }, compact = true, variant = ButtonVariant.Ghost) }
            }
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                    message()
                    action()
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { message() }
                    action()
                }
            }
        }
    }
}

/** Elapsed pairing time, ticking once a second while `active`. */
@Composable
fun pairingStatusText(active: Boolean): String? {
    if (!active) return null
    val start = remember { System.currentTimeMillis() }
    return pairingStatus(rememberNow() - start)
}
