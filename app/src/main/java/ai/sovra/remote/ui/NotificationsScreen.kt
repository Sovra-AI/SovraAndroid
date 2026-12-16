/*
 * The computer's bell on the phone: the same list, newest first, and the place where the
 * phone offers to show them as its own notifications.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.AgentsState
import ai.sovra.remote.notify.PhoneNotifier
import ai.sovra.remote.protocol.DesktopNotice
import ai.sovra.remote.protocol.NoticePriority
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect

fun badgeText(count: Long) = if (count > 99) "99+" else count.toString()

@Composable
fun CountBadge(count: Long) {
    val p = LocalPalette.current
    Box(
        Modifier.heightIn(min = 18.dp).widthIn(min = 18.dp).clip(RoundedCornerShape(999.dp)).background(p.primary).padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) { SText(badgeText(count), style = Type.caption.copy(color = p.primaryForeground), maxLines = 1) }
}

@Composable
fun BellButton(unread: Long, onClick: () -> Unit) {
    Box {
        IconAction(SovraIcons.Bell, if (unread > 0) "Notifications, $unread unread" else "Notifications", onClick)
        if (unread > 0) Box(Modifier.align(Alignment.TopEnd)) { CountBadge(unread) }
    }
}

/** May this phone show notifications now, and how to ask. Re-checked whenever the app comes back. */
class NotificationAccess(val allowed: Boolean, val ask: () -> Unit)

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** @param onAllowed runs once the person has said yes. */
@Composable
fun rememberNotificationAccess(notifier: PhoneNotifier, onAllowed: () -> Unit = {}): NotificationAccess {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(notifier.allowed) }
    LifecycleResumeEffect(notifier) {
        allowed = notifier.allowed
        onPauseOrDispose { }
    }
    val openSettings = {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = notifier.allowed
        if (granted && allowed) onAllowed()
        // Android stops showing its question after two refusals: its settings page is the only way left.
        else if (Build.VERSION.SDK_INT >= 33 && context.activity()?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == false) openSettings()
    }
    return NotificationAccess(allowed) {
        if (notifier.allowed) { allowed = true; onAllowed() }
        else if (Build.VERSION.SDK_INT >= 33) request.launch(Manifest.permission.POST_NOTIFICATIONS)
        else openSettings()
    }
}

/** The offer to show the computer's notifications on this phone; nothing once they are on. */
@Composable
fun NotificationOffer(notifier: PhoneNotifier) {
    val access = rememberNotificationAccess(notifier)
    if (access.allowed) return
    Card {
        SText("Know when an agent needs you", style = Type.label)
        SText("Sovra can show your computer’s notifications on this phone.", style = Type.caption, tone = TextTone.Secondary)
        SButton("Turn on notifications", access.ask, variant = ButtonVariant.Primary)
    }
}

/**
 * @param focus the notification that was tapped, if it is not about an agent.
 * @param onAgent one about an agent was tapped.
 */
@Composable
fun NotificationsScreen(state: AgentsState, focus: String?, keepConnected: Boolean, onBack: () -> Unit, onSettings: () -> Unit, onAgent: (String) -> Unit, offer: @Composable () -> Unit) {
    BackHandler(onBack = onBack)
    val inbox = state.inbox
    val now = rememberNow()
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
            IconAction(SovraIcons.Back, "Back", onBack)
            SText("Notifications", Modifier.weight(1f).semantics { heading() }, style = Type.sectionTitle, maxLines = 1)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.large), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            item("offer") { offer() }
            if (inbox == null || inbox.items.isEmpty()) item("empty") {
                Column(Modifier.fillMaxWidth().padding(vertical = Space.extra), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    if (inbox == null && !state.inboxTooOld) CircularProgressIndicator(color = LocalPalette.current.ring)
                    SText(
                        when {
                            state.inboxTooOld -> "Update Sovra on your computer to see its notifications here."
                            inbox == null -> "Asking your computer…"
                            else -> "Nothing new. When an agent needs you or finishes, it shows here."
                        },
                        style = Type.body.copy(textAlign = TextAlign.Center), tone = TextTone.Secondary,
                    )
                }
            }
            items(inbox?.items.orEmpty(), key = { it.key }) { Item(it, now, it.key == focus, onAgent) }
            if (!keepConnected && !state.inboxTooOld) item("closed") {
                Column(horizontalAlignment = Alignment.Start) {
                    SText("These reach your phone only while the app is open.", style = Type.caption, tone = TextTone.Muted)
                    SButton("Get them with the app closed", onSettings, variant = ButtonVariant.Ghost, hint = "Open Settings")
                }
            }
        }
    }
}

@Composable
private fun Item(item: DesktopNotice, now: Long, focused: Boolean, onAgent: (String) -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    val agent = item.agent
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Layout.control)
            .clip(shape)
            .background(p.surface)
            .border(if (focused) 2.dp else 1.dp, if (focused) p.ring else p.border, shape)
            .then(if (agent != null) Modifier.clickable(role = Role.Button, onClickLabel = "Go to this agent") { onAgent(agent) } else Modifier)
            .semantics(mergeDescendants = true) { stateDescription = if (item.read) "Read" else "Unread" }
            .padding(horizontal = Space.medium, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StatusDot(if (item.read) p.border else if (item.priority == NoticePriority.High) p.warning else p.link)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SText(item.title, style = Type.label, tone = if (item.read) TextTone.Secondary else TextTone.Primary, maxLines = 3)
            if (item.body.isNotBlank()) SText(item.body, style = Type.caption, tone = TextTone.Secondary, maxLines = 4)
            SText(ago(item.atMs, now) + if (item.count > 1) " · ${item.count} times" else "", style = Type.caption, tone = TextTone.Muted, maxLines = 1)
        }
        if (agent != null) SIcon(SovraIcons.Chevron, null, tint = p.mutedText, size = 18.dp)
    }
}
