package ai.sovra.remote.ui

import ai.sovra.remote.BuildConfig
import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Storage
import ai.sovra.remote.data.Tone
import ai.sovra.remote.data.phoneId
import ai.sovra.remote.notify.Alerts
import ai.sovra.remote.notify.PhoneNotifier
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

/** What Disconnect does, said before it happens. */
fun disconnectWarning(computer: String): String =
    "This phone forgets $computer, and $computer forgets this phone. You will no longer see its chats, sessions or notifications here. " +
        "Nothing on the computer is deleted, and work in progress continues. To use it again, scan a new code from Sovra on that computer."

private fun short(hex: String) = "${hex.take(8)}…${hex.takeLast(8)}"

/** One switch, what it does now, and what it costs. */
@Composable
private fun NotificationsSection(notifications: NotificationSwitch, blocked: Boolean) {
    val p = LocalPalette.current
    val footer = buildString {
        append(NOTIFICATIONS_COST)
        if (notifications.alerts == Alerts.Always) {
            append("\nYour computer must be awake, and Android may delay them while the phone sleeps. After restarting the phone, open Sovra once.")
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        GroupedSection(header = "Notifications", footer = footer) {
            GroupedRow(
                title = "Notifications",
                subtitle = when (notifications.alerts) {
                    Alerts.Off -> "Off. You see what needs you when you open Sovra."
                    Alerts.WhileOpen -> "Now only while Sovra is open."
                    Alerts.Always -> "On, also when Sovra is closed."
                },
                icon = SovraIcons.Bell,
                subtitleMaxLines = 3,
                showDivider = false,
                trailing = {
                    Switch(
                        notifications.alerts == Alerts.Always, notifications.turn,
                        Modifier.semantics { contentDescription = "Notifications" },
                        colors = SwitchDefaults.colors(checkedTrackColor = p.primary, uncheckedTrackColor = p.surfaceContainerHighest),
                    )
                },
            )
        }
        if (blocked) NoticeBanner(Tone.Danger, "Android is blocking notifications from Sovra. Turn them on here to allow them.")
    }
}

@Composable
fun SettingsScreen(store: RemoteStore, storage: Storage, onDone: () -> Unit, onForgotten: () -> Unit, onTour: () -> Unit, notifier: PhoneNotifier? = null, onAdd: () -> Unit = {}) {
    val state by store.state.collectAsState()
    val p = LocalPalette.current
    var advanced by remember { mutableStateOf(false) }
    // Disconnect cannot be undone from here: it asks first and says what it does.
    var disconnecting by rememberSaveable { mutableStateOf(false) }
    val leaving = state.desktop
    if (disconnecting && leaving != null) AlertDialog(
        onDismissRequest = { disconnecting = false },
        containerColor = p.surfaceContainerHigh,
        title = { SText("Disconnect from ${leaving.name}?", style = Type.sectionTitle) },
        // At a large text size this is taller than the dialog, which does not scroll by itself.
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { SText(disconnectWarning(leaving.name)) } },
        confirmButton = {
            SButton("Disconnect", {
                disconnecting = false
                store.launch {
                    store.disconnectPhone()
                    if (store.state.value.desktop == null) onForgotten()
                }
            }, variant = ButtonVariant.Danger, says = "Disconnect from ${leaving.name}")
        },
        dismissButton = { SButton("Cancel", { disconnecting = false }, variant = ButtonVariant.Ghost, says = "Cancel, stay connected to ${leaving.name}") },
    )
    val preferences = state.preferences
    val phone = remember { phoneId(storage) }

    // Connection options apply on the next connection.
    val toggle: (ai.sovra.remote.data.Preferences) -> Unit = {
        store.setPreferences(it)
        store.reconnect()
    }

    Readable(Modifier.fillMaxSize().background(p.canvas).safeDrawingPadding()) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.small)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.compact),
                ) {
                    IconAction(SovraIcons.Back, "Back", onDone)
                    SText("Settings", Modifier.weight(1f).semantics { heading() }, style = Type.pageTitle)
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = p.hairline)
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(Space.medium),
                verticalArrangement = Arrangement.spacedBy(Space.large),
            ) {
                val desktop = state.desktop
                val computers = remember(store, desktop) { store.computers }
                val others = computers.filter { it.address.device != desktop?.address?.device }
                state.notice?.let { NoticeBanner(it.tone, it.text) { store.setNotice(null) } }
                GroupedSection(
                    header = "Computers",
                    footer = when {
                        desktop != null -> "To rename ${desktop.name}, open Settings on that computer and change Computer name."
                        computers.isNotEmpty() -> "Choose a computer to continue."
                        else -> null
                    },
                ) {
                    if (desktop != null) {
                        GroupedRow(
                            title = desktop.name,
                            subtitle = "Selected · Paired ${DateFormat.getDateInstance().format(Date(desktop.pairedAt))}",
                            icon = SovraIcons.Computer,
                            badge = "Active",
                            showDivider = true,
                        )
                    }
                    others.forEach { other ->
                        GroupedRow(
                            title = "Switch to ${other.name}",
                            icon = SovraIcons.Computer,
                            chevron = true,
                            enabled = !state.disconnecting,
                            showDivider = true,
                            onClick = {
                                if (store.selectComputer(other.address.device)) onDone()
                            },
                        )
                    }
                    GroupedRow(
                        title = "Add a computer",
                        icon = SovraIcons.Add,
                        chevron = true,
                        enabled = !state.disconnecting,
                        showDivider = desktop != null,
                        onClick = onAdd,
                    )
                    if (desktop != null) {
                        GroupedRow(
                            title = if (state.disconnecting) "Disconnecting…" else "Disconnect",
                            subtitle = "Removes ${desktop.name} from this phone. It asks first.",
                            icon = SovraIcons.Close,
                            iconTint = p.danger,
                            iconBackground = p.removedBackground,
                            enabled = !state.disconnecting,
                            showDivider = false,
                            hint = "Choose whether to disconnect from ${desktop.name}",
                            onClick = { disconnecting = true },
                        )
                    }
                }
                if (state.desktop != null && notifier != null) {
                    val notifications = rememberNotificationSwitch(store, notifier)
                    NotificationsSection(notifications, blocked = preferences.keepConnected && notifications.alerts == Alerts.Off)
                }
                GroupedSection(header = "Appearance") {
                    Box(Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = 12.dp)) {
                        Segmented(
                            listOf("System", "Dark", "Light"),
                            preferences.appearance.ordinal,
                            { store.setPreferences(preferences.copy(appearance = Appearance.entries[it])) },
                        )
                    }
                }
                GroupedSection(header = "About") {
                    GroupedRow(
                        title = "App version",
                        icon = SovraIcons.Phone,
                        showDivider = true,
                        trailing = {
                            SText(
                                "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                                style = Type.caption,
                                tone = TextTone.Secondary,
                            )
                        },
                    )
                    GroupedRow(
                        title = "Show the tour again",
                        subtitle = "A quick look at what the app does and how to use it.",
                        icon = SovraIcons.Book,
                        chevron = true,
                        showDivider = false,
                        onClick = onTour,
                    )
                }
                SButton(
                    if (advanced) "Hide advanced settings" else "Advanced settings",
                    { advanced = !advanced },
                    Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Ghost,
                )
                if (advanced) {
                    val colors = SwitchDefaults.colors(checkedTrackColor = p.primary, uncheckedTrackColor = p.surfaceContainerHighest)
                    GroupedSection(header = "Connection") {
                        GroupedRow(
                            title = "Same Wi-Fi only",
                            subtitle = "For testing: no relays, so mobile data will not work.",
                            subtitleMaxLines = 3,
                            showDivider = true,
                            trailing = {
                                Switch(
                                    preferences.localOnly,
                                    { toggle(preferences.copy(localOnly = it, relayOnly = preferences.relayOnly && !it)) },
                                    colors = colors,
                                )
                            },
                        )
                        GroupedRow(
                            title = "Developer mode",
                            subtitle = "Shows the transport's own log on the remote screen, with a button to copy it.",
                            subtitleMaxLines = 3,
                            showDivider = true,
                            trailing = {
                                Switch(
                                    preferences.developer,
                                    { store.setPreferences(preferences.copy(developer = it)) },
                                    colors = colors,
                                )
                            },
                        )
                        GroupedRow(
                            title = "Encrypted relay only",
                            subtitle = "For testing: skips direct connections, the way a phone on a strict network reaches your computer.",
                            subtitleMaxLines = 3,
                            showDivider = false,
                            trailing = {
                                Switch(
                                    preferences.relayOnly,
                                    { toggle(preferences.copy(relayOnly = it, localOnly = preferences.localOnly && !it)) },
                                    colors = colors,
                                )
                            },
                        )
                    }
                    GroupedSection(
                        header = "This phone",
                        footer = "The private key never leaves this phone. Your computer recognises the phone by this key, not by its name.",
                    ) {
                        GroupedRow(
                            title = "Phone key",
                            subtitle = phone?.let(::short) ?: "Created on first connection",
                            icon = SovraIcons.Lock,
                            showDivider = state.desktop != null,
                        )
                        state.desktop?.let {
                            GroupedRow(
                                title = "Computer key",
                                subtitle = short(it.address.device),
                                icon = SovraIcons.Computer,
                                showDivider = false,
                            )
                        }
                    }
                }
            }
        }
    }
}
