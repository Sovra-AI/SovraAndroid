/*
 * The computer's bell on the phone: the same list, newest first, and the place where the
 * phone offers to show them as its own notifications.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.AgentsState
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.notify.Alerts
import ai.sovra.remote.notify.KeepConnectedService
import ai.sovra.remote.notify.PhoneNotifier
import ai.sovra.remote.notify.alerts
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import kotlinx.coroutines.launch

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
    // Sent to Android's settings page to say yes there: coming back with a yes counts as one.
    var asked by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(notifier) {
        allowed = notifier.allowed
        if (asked && allowed) { asked = false; onAllowed() }
        onPauseOrDispose { }
    }
    val openSettings = {
        asked = true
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

/** The one switch for notifications: Android's permission and staying connected, together. */
class NotificationSwitch(val alerts: Alerts, val turn: (Boolean) -> Unit)

/** What turning it on costs, wherever it can be turned on. */
const val NOTIFICATIONS_COST =
    "Notifications arrive even when Sovra is closed: your phone stays connected to your computer, which uses a little battery, and another phone can’t use that computer meanwhile."

/** Never turned on by anything but `turn(true)`: a permission given earlier does not count as asking for this. */
@Composable
fun rememberNotificationSwitch(store: RemoteStore, notifier: PhoneNotifier): NotificationSwitch {
    val context = LocalContext.current
    val state by store.state.collectAsState()
    val keep: (Boolean) -> Unit = {
        store.setPreferences(store.state.value.preferences.copy(keepConnected = it))
        KeepConnectedService.match(context, it)
    }
    val access = rememberNotificationAccess(notifier, onAllowed = { keep(true) })
    return NotificationSwitch(alerts(access.allowed, state.preferences.keepConnected)) { if (it) access.ask() else keep(false) }
}

/** The offer to show the computer's notifications on this phone; nothing once they are allowed. */
@Composable
fun NotificationOffer(notifications: NotificationSwitch) {
    if (notifications.alerts != Alerts.Off) return
    Card {
        SText("Know when a session needs you", style = Type.label)
        SText(NOTIFICATIONS_COST, style = Type.caption, tone = TextTone.Secondary)
        SButton("Turn on notifications", { notifications.turn(true) }, variant = ButtonVariant.Primary)
    }
}

/**
 * @param focus the notification that was tapped, if it is not about an agent.
 * @param onAgent one about an agent was tapped.
 * @param onQuestion one about an open question of a workflow was tapped.
 * @param onRefresh asks the computer for the latest notifications (pull-to-refresh and Refresh button).
 */
@Composable
fun NotificationsScreen(
    state: AgentsState,
    focus: String?,
    notifications: NotificationSwitch?,
    onBack: () -> Unit,
    onAgent: (String) -> Unit,
    onQuestion: (String) -> Unit = {},
    onRefresh: (suspend () -> Unit)? = null,
) {
    BackHandler(onBack = onBack)
    val p = LocalPalette.current
    val inbox = state.inbox
    val notices = inbox?.items.orEmpty()
    val now = rememberNow(everyMs = 30_000) // labels change once a minute
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    val refresh: () -> Unit = {
        val action = onRefresh
        if (action != null && !refreshing) {
            refreshing = true
            scope.launch {
                try {
                    action()
                } finally {
                    refreshing = false
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = Space.compact),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.compact),
        ) {
            IconAction(SovraIcons.Back, "Back", onBack)
            SText("Notifications", Modifier.weight(1f).semantics { heading() }, style = Type.sectionTitle, maxLines = 1)
            if (onRefresh != null) {
                IconAction(
                    SovraIcons.Refresh,
                    "Refresh notifications",
                    onClick = refresh,
                    enabled = !refreshing,
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = p.hairline)

        val listContent: @Composable () -> Unit = {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = Space.small, bottom = Space.large),
            ) {
                if (notifications != null && notifications.alerts == Alerts.Off) {
                    item("offer") {
                        Box(Modifier.padding(bottom = Space.small)) {
                            NotificationOffer(notifications)
                        }
                    }
                }
                if (inbox == null || notices.isEmpty()) item("empty") {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = Space.extra, horizontal = Space.medium),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        if (inbox == null && !state.inboxTooOld) CircularProgressIndicator(color = p.ring)
                        SText(
                            when {
                                state.inboxTooOld -> "Update Sovra on your computer to see its notifications here."
                                inbox == null -> "Asking your computer…"
                                else -> "Nothing new. When a session needs you or finishes, it shows here."
                            },
                            style = Type.body.copy(textAlign = TextAlign.Center), tone = TextTone.Secondary,
                        )
                    }
                }
                itemsIndexed(notices, key = { _, item -> item.key }) { index, item ->
                    Item(
                        item = item,
                        goal = goalOf(state.board, item.agent),
                        now = now,
                        focused = item.key == focus,
                        position = groupPosition(index, notices.size),
                        showDivider = index < notices.lastIndex,
                        onAgent = onAgent,
                        onQuestion = onQuestion,
                    )
                }
                if (notifications?.alerts == Alerts.WhileOpen && !state.inboxTooOld) item("closed") {
                    Box(Modifier.padding(top = Space.medium)) {
                        Card(subtle = true) {
                            SText("Notifications show only while Sovra is open.", style = Type.label)
                            SText(NOTIFICATIONS_COST, style = Type.caption, tone = TextTone.Muted)
                            SButton("Turn on notifications", { notifications.turn(true) }, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }

        if (onRefresh != null) {
            PullToUpdate(onUpdate = onRefresh, modifier = Modifier.weight(1f).fillMaxWidth()) {
                listContent()
            }
        } else {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                listContent()
            }
        }
    }
}

@Composable
private fun Item(
    item: DesktopNotice,
    goal: String?,
    now: Long,
    focused: Boolean,
    position: GroupPosition,
    showDivider: Boolean,
    onAgent: (String) -> Unit,
    onQuestion: (String) -> Unit,
) {
    val p = LocalPalette.current
    val shape = groupShape(position)
    val agent = item.agent
    val question = item.question
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (focused) p.selection else p.surfaceContainerLow)
            .then(if (focused) Modifier.border(1.5.dp, p.ring, shape) else Modifier),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Layout.control)
                .then(
                    when {
                        agent != null -> Modifier.clickable(role = Role.Button, onClickLabel = "Go to this session") { onAgent(agent) }
                        question != null -> Modifier.clickable(role = Role.Button, onClickLabel = "Go to this question") { onQuestion(question) }
                        else -> Modifier
                    }
                )
                .semantics(mergeDescendants = true) { stateDescription = if (item.read) "Read" else "Unread" }
                .padding(horizontal = Space.medium, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatusDot(if (item.read) p.hairline else if (item.priority == NoticePriority.High) p.warning else p.link)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SText(item.title, style = Type.label, tone = if (item.read) TextTone.Secondary else TextTone.Primary, maxLines = 3)
                if (item.body.isNotBlank()) SText(item.body, style = Type.caption, tone = TextTone.Secondary, maxLines = 4)
                goal?.let { SText(onTheGoal(it), style = Type.caption, tone = TextTone.Secondary, maxLines = 3) }
                SText(ago(item.atMs, now) + if (item.count > 1) " · ${item.count} times" else "", style = Type.caption, tone = TextTone.Muted, maxLines = 1)
            }
            if (agent != null || question != null) SIcon(SovraIcons.Chevron, null, tint = p.mutedText, size = 18.dp)
        }
        if (showDivider) {
            HorizontalDivider(Modifier.padding(start = Space.medium + 20.dp), thickness = 0.5.dp, color = p.hairline)
        }
    }
}
