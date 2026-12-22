package ai.sovra.remote.ui

import ai.sovra.remote.BuildConfig
import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Storage
import ai.sovra.remote.data.phoneId
import ai.sovra.remote.notify.Alerts
import ai.sovra.remote.notify.PhoneNotifier
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.semantics
import java.text.DateFormat
import java.util.Date

/** What Disconnect does, said before it happens. */
fun disconnectWarning(computer: String): String =
    "This phone forgets $computer, and $computer forgets this phone. You will no longer see its chats, agents or notifications here. " +
        "Nothing on the computer is deleted, and agents working there carry on. To use it again, scan a new code from Sovra on that computer."

private fun short(hex: String) = "${hex.take(8)}…${hex.takeLast(8)}"

@Composable
private fun SettingRow(title: String, detail: String? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = Layout.control), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            SText(title, style = Type.label)
            detail?.let { SText(it, style = Type.caption, tone = TextTone.Muted) }
        }
        trailing?.invoke()
    }
}

/** One switch, what it does now, and what it costs. */
@Composable
private fun NotificationsCard(notifications: NotificationSwitch, blocked: Boolean) {
    val p = LocalPalette.current
    Card {
        SettingRow(
            "Notifications",
            when (notifications.alerts) {
                Alerts.Off -> "Off. You see what needs you when you open Sovra."
                Alerts.WhileOpen -> "Now only while Sovra is open."
                Alerts.Always -> "On, also when Sovra is closed."
            },
        ) {
            Switch(
                notifications.alerts == Alerts.Always, notifications.turn,
                Modifier.semantics { contentDescription = "Notifications" },
                colors = SwitchDefaults.colors(checkedTrackColor = p.primary, uncheckedTrackColor = p.hover),
            )
        }
        SText(NOTIFICATIONS_COST, style = Type.caption, tone = TextTone.Muted)
        if (notifications.alerts == Alerts.Always) {
            SText("Your computer must be awake, and Android may delay them while the phone sleeps. After restarting the phone, open Sovra once.", style = Type.caption, tone = TextTone.Muted)
        }
        if (blocked) SText("Android is blocking notifications from Sovra. Turn them on here to allow them.", style = Type.caption, tone = TextTone.Danger)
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
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.large),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
                IconAction(SovraIcons.Back, "Back", onDone)
                SText("Settings", Modifier.weight(1f), style = Type.pageTitle)
            }
            Card {
                SText("Computers", style = Type.sectionTitle)
                state.notice?.let { NoticeBanner(it.tone, it.text) { store.setNotice(null) } }
                val desktop = state.desktop
                val computers = remember(store, desktop) { store.computers }
                if (desktop != null) {
                    SettingRow(desktop.name, "Selected · Paired ${DateFormat.getDateInstance().format(Date(desktop.pairedAt))}")
                    SText("To rename it, open Settings on that computer and change Computer name.", tone = TextTone.Secondary)
                } else if (computers.isNotEmpty()) {
                    SText("Choose a computer to continue.")
                }
                computers.filter { it.address.device != desktop?.address?.device }.forEach { other ->
                    SButton("Switch to ${other.name}", {
                        if (store.selectComputer(other.address.device)) onDone()
                    }, Modifier.fillMaxWidth(), enabled = !state.disconnecting)
                }
                SButton("Add a computer", onAdd, Modifier.fillMaxWidth(), enabled = !state.disconnecting)
                if (desktop != null) {
                    SText("Disconnect removes ${desktop.name} from this phone. It asks first.", tone = TextTone.Secondary)
                    SButton(
                        if (state.disconnecting) "Disconnecting…" else "Disconnect", { disconnecting = true },
                        Modifier.fillMaxWidth(), variant = ButtonVariant.Danger, enabled = !state.disconnecting,
                        hint = "Choose whether to disconnect from ${desktop.name}",
                    )
                }
            }
            if (state.desktop != null && notifier != null) {
                val notifications = rememberNotificationSwitch(store, notifier)
                NotificationsCard(notifications, blocked = preferences.keepConnected && notifications.alerts == Alerts.Off)
            }
            Card {
                SText("Appearance", style = Type.sectionTitle)
                Segmented(listOf("System", "Dark", "Light"), preferences.appearance.ordinal, { store.setPreferences(preferences.copy(appearance = Appearance.entries[it])) })
            }
            Card {
                SettingRow("App version", "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
            }
            Card {
                SText("Help", style = Type.sectionTitle)
                SText("A quick look at what the app does and how to use it.", tone = TextTone.Secondary)
                SButton("Show the tour again", onTour, Modifier.fillMaxWidth())
            }
            SButton(if (advanced) "Hide advanced settings" else "Advanced settings", { advanced = !advanced }, Modifier.fillMaxWidth(), variant = ButtonVariant.Ghost)
            if (advanced) {
                val colors = SwitchDefaults.colors(checkedTrackColor = p.primary, uncheckedTrackColor = p.hover)
                Card {
                    SText("Connection", style = Type.sectionTitle)
                    SettingRow("Same Wi-Fi only", "For testing: no relays, so mobile data will not work.") {
                        Switch(preferences.localOnly, { toggle(preferences.copy(localOnly = it, relayOnly = preferences.relayOnly && !it)) }, colors = colors)
                    }
                    SettingRow("Developer mode", "Shows the transport's own log on the remote screen, with a button to copy it.") {
                        Switch(preferences.developer, { store.setPreferences(preferences.copy(developer = it)) }, colors = colors)
                    }
                    SettingRow("Encrypted relay only", "For testing: skips direct connections, the way a phone on a strict network reaches your computer.") {
                        Switch(preferences.relayOnly, { toggle(preferences.copy(relayOnly = it, localOnly = preferences.localOnly && !it)) }, colors = colors)
                    }
                }
                Card {
                    SText("This phone", style = Type.sectionTitle)
                    SettingRow("Phone key", phone?.let(::short) ?: "Created on first connection")
                    state.desktop?.let { SettingRow("Computer key", short(it.address.device)) }
                    SText(
                        "The private key never leaves this phone. Your computer recognises the phone by this key, not by its name.",
                        style = Type.caption, tone = TextTone.Muted,
                    )
                }
            }
        }
    }
}
