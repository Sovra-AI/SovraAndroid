package ai.sovra.remote.ui

import ai.sovra.remote.BuildConfig
import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Storage
import ai.sovra.remote.data.Tone
import ai.sovra.remote.data.phoneId
import ai.sovra.remote.notify.Alerts
import ai.sovra.remote.notify.PhoneNotifier
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

/**
 * What Disconnect does, said before it happens.
 *
 * @param knowledge something the person wrote for Knowledge is not saved.
 * @param meeting so is a meeting.
 */
fun disconnectWarning(computer: String, knowledge: Boolean = false, meeting: Boolean = false): String {
    val unsaved = listOfNotNull("words for Knowledge".takeIf { knowledge }, "meeting notes".takeIf { meeting })
    return "This phone forgets $computer, and $computer forgets this phone. You will no longer see its chats, sessions or notifications here. " +
        (if (unsaved.isEmpty()) "" else "You wrote ${unsaved.joinToString(" and ")} here that are not saved yet. They are deleted from this phone. ") +
        "Nothing on the computer is deleted, and work in progress continues. To use it again, scan a new code from Sovra on that computer."
}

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
        SettingsSection(header = "Notifications", footer = footer) {
            GroupedRow(
                titleMaxLines = Int.MAX_VALUE,
                subtitleMaxLines = Int.MAX_VALUE,
                title = "Notifications",
                subtitle = when (notifications.alerts) {
                    Alerts.Off -> "Off. You see what needs you when you open Sovra."
                    Alerts.WhileOpen -> "Now only while Sovra is open."
                    Alerts.Always -> "On, also when Sovra is closed."
                },
                icon = SovraIcons.Bell,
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
    var advanced by rememberSaveable { mutableStateOf(false) }
    // Disconnect cannot be undone from here: it asks first and says what it does.
    var disconnecting by rememberSaveable { mutableStateOf(false) }
    val leaving = state.desktop
    val knowledge by store.knowledge.state.collectAsState()
    val meetings by store.meetings.state.collectAsState()
    if (disconnecting && leaving != null) AlertDialog(
        onDismissRequest = { disconnecting = false },
        containerColor = p.surface,
        title = { SText("Disconnect from ${leaving.name}?", style = Type.sectionTitle) },
        // At a large text size this is taller than the dialog, which does not scroll by itself.
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { SText(disconnectWarning(leaving.name, knowledge.unsaved.isNotEmpty(), meetings.kept() != null)) } },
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

    val desktop = state.desktop
    val computers = remember(store, desktop) { store.computers }
    val others = computers.filter { it.address.device != desktop?.address?.device }
    val notifications = if (desktop != null && notifier != null) rememberNotificationSwitch(store, notifier) else null
    var query by rememberSaveable { mutableStateOf("") }
    val searching = query.isNotBlank()
    val matches = remember(query, computers, notifications != null) {
        matchingSettings(query, computers.map { it.name }, notifications != null)
    }
    val focus = LocalFocusManager.current
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val search: (String) -> Unit = {
        query = it
        scope.launch { scroll.scrollTo(0) }
    }
    val dismissOnScroll = rememberDismissKeyboardOnScroll()
    SettingsLayout(onDone) { pinned ->
        // Keep the same text field mounted while the keyboard changes the available height.
        Column(if (pinned) Modifier else Modifier.nestedScroll(dismissOnScroll).verticalScroll(scroll)) {
            SearchBox(
                query, search, "Find a setting",
                Modifier.fillMaxWidth().padding(horizontal = Space.medium),
                onSearch = { focus.clearFocus() },
            )
            Column(
                Modifier.fillMaxWidth().then(if (pinned) Modifier.nestedScroll(dismissOnScroll).verticalScroll(scroll) else Modifier).padding(Space.medium),
                verticalArrangement = Arrangement.spacedBy(Space.large),
            ) {
                state.notice?.let { NoticeBanner(it.tone, it.text) { store.setNotice(null) } }
                if (matches.isEmpty()) {
                    SText("No settings found", style = Type.sectionTitle)
                    SButton("Show all settings", { search(""); focus.clearFocus() }, variant = ButtonVariant.Ghost)
                }
                if (SettingsGroup.Computers in matches) SettingsSection(
                    header = "Computers",
                    footer = when {
                        desktop != null -> "On ${desktop.name}, open Settings → This computer and change Computer name."
                        computers.isNotEmpty() -> "Choose a computer to continue."
                        else -> null
                    },
                ) {
                    if (desktop != null) {
                        GroupedRow(
                            titleMaxLines = Int.MAX_VALUE,
                            subtitleMaxLines = Int.MAX_VALUE,
                            title = desktop.name,
                            subtitle = "Selected · Paired ${DateFormat.getDateInstance().format(Date(desktop.pairedAt))}",
                            icon = SovraIcons.Computer,
                            selected = true,
                        )
                    }
                    others.forEach { other ->
                        GroupedRow(
                            titleMaxLines = Int.MAX_VALUE,
                            subtitleMaxLines = Int.MAX_VALUE,
                            title = "Switch to ${other.name}",
                            icon = SovraIcons.Computer,
                            chevron = true,
                            enabled = !state.disconnecting,
                            onClick = {
                                if (store.selectComputer(other.address.device)) onDone()
                            },
                        )
                    }
                    GroupedRow(
                        titleMaxLines = Int.MAX_VALUE,
                        subtitleMaxLines = Int.MAX_VALUE,
                        title = "Add a computer",
                        icon = SovraIcons.Add,
                        chevron = true,
                        enabled = !state.disconnecting,
                        onClick = onAdd,
                    )
                    if (desktop != null) {
                        GroupedRow(
                            titleMaxLines = Int.MAX_VALUE,
                            subtitleMaxLines = Int.MAX_VALUE,
                            title = if (state.disconnecting) "Disconnecting…" else "Disconnect",
                            subtitle = "Removes ${desktop.name} from this phone. It asks first.",
                            icon = SovraIcons.Close,
                            iconTint = p.danger,
                            iconBackground = p.removedBackground,
                            enabled = !state.disconnecting,
                            hint = "Choose whether to disconnect from ${desktop.name}",
                            onClick = { disconnecting = true },
                        )
                    }
                }
                if (SettingsGroup.Appearance in matches) SettingsSection(header = "Appearance") {
                    Segmented(
                        listOf("System", "Dark", "Light"),
                        preferences.appearance.ordinal,
                        { store.setPreferences(preferences.copy(appearance = Appearance.entries[it])) },
                    )
                }
                if (SettingsGroup.Notifications in matches && notifications != null) {
                    NotificationsSection(notifications, blocked = preferences.keepConnected && notifications.alerts == Alerts.Off)
                }
                if (SettingsGroup.Help in matches) SettingsSection(header = "Help & About") {
                    GroupedRow(
                        titleMaxLines = Int.MAX_VALUE,
                        subtitleMaxLines = Int.MAX_VALUE,
                        title = "App version",
                        subtitle = "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                        icon = SovraIcons.Phone,
                    )
                    GroupedRow(
                        titleMaxLines = Int.MAX_VALUE,
                        subtitleMaxLines = Int.MAX_VALUE,
                        title = "Show the tour again",
                        subtitle = "A quick look at what the app does and how to use it.",
                        icon = SovraIcons.Book,
                        chevron = true,
                        onClick = onTour,
                    )
                }
                if (!searching) SButton(
                    if (advanced) "Hide advanced settings" else "Advanced settings",
                    { advanced = !advanced },
                    Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Ghost,
                )
                if (advanced || searching) {
                    val colors = SwitchDefaults.colors(checkedTrackColor = p.primary, uncheckedTrackColor = p.surfaceContainerHighest)
                    val wifi = SettingsGroup.WiFi in matches
                    val developer = SettingsGroup.Developer in matches
                    val relay = SettingsGroup.Relay in matches
                    if (wifi || developer || relay) SettingsSection(header = "Connection") {
                        if (wifi) GroupedRow(
                            titleMaxLines = Int.MAX_VALUE,
                            subtitleMaxLines = Int.MAX_VALUE,
                            title = "Same Wi-Fi only",
                            subtitle = "For testing: no relays, so mobile data will not work.",
                            trailing = {
                                Switch(
                                    preferences.localOnly,
                                    { toggle(preferences.copy(localOnly = it, relayOnly = preferences.relayOnly && !it)) },
                                    Modifier.semantics { contentDescription = "Same Wi-Fi only" },
                                    colors = colors,
                                )
                            },
                        )
                        if (developer) GroupedRow(
                            titleMaxLines = Int.MAX_VALUE,
                            subtitleMaxLines = Int.MAX_VALUE,
                            title = "Developer mode",
                            subtitle = "Shows the transport's own log on the remote screen, with a button to copy it.",
                            trailing = {
                                Switch(
                                    preferences.developer,
                                    { store.setPreferences(preferences.copy(developer = it)) },
                                    Modifier.semantics { contentDescription = "Developer mode" },
                                    colors = colors,
                                )
                            },
                        )
                        if (relay) GroupedRow(
                            titleMaxLines = Int.MAX_VALUE,
                            subtitleMaxLines = Int.MAX_VALUE,
                            title = "Encrypted relay only",
                            subtitle = "For testing: skips direct connections, the way a phone on a strict network reaches your computer.",
                            trailing = {
                                Switch(
                                    preferences.relayOnly,
                                    { toggle(preferences.copy(relayOnly = it, localOnly = preferences.localOnly && !it)) },
                                    Modifier.semantics { contentDescription = "Encrypted relay only" },
                                    colors = colors,
                                )
                            },
                        )
                    }
                    if (SettingsGroup.Keys in matches) SettingsSection(
                        header = "This phone",
                        footer = "The private key never leaves this phone. Your computer recognises the phone by this key, not by its name.",
                    ) {
                        GroupedRow(
                            titleMaxLines = Int.MAX_VALUE,
                            subtitleMaxLines = Int.MAX_VALUE,
                            title = "Phone key",
                            subtitle = phone?.let(::short) ?: "Created on first connection",
                            icon = SovraIcons.Lock,
                        )
                        state.desktop?.let {
                            GroupedRow(
                                titleMaxLines = Int.MAX_VALUE,
                                subtitleMaxLines = Int.MAX_VALUE,
                                title = "Computer key",
                                subtitle = short(it.address.device),
                                icon = SovraIcons.Computer,
                            )
                        }
                    }
                }
            }
        }
    }
}

internal enum class SettingsGroup(val words: String) {
    Computers("computers phone selected switch add pair disconnect remove rename name"),
    Appearance("appearance theme system light dark mode colours colors display"),
    Notifications("notifications notify me on this device alerts permission bell"),
    Help("help about show the tour again guide app version build"),
    WiFi("advanced settings connection same wifi only local network mobile data"),
    Developer("advanced settings connection developer mode diagnostics copy log"),
    Relay("advanced settings connection encrypted relay only direct network"),
    Keys("advanced settings this phone computer device keys private public"),
}

internal fun matchingSettings(
    query: String,
    names: List<String> = emptyList(),
    notifications: Boolean = true,
): Set<SettingsGroup> {
    fun normalized(value: String) = value.lowercase().replace("wi-fi", "wifi").replace("wi‑fi", "wifi").replace("wi fi", "wifi")
    val words = normalized(query).split(Regex("\\s+")).filter { it.isNotBlank() }
    return SettingsGroup.entries.filterTo(mutableSetOf()) { group ->
        if (group == SettingsGroup.Notifications && !notifications) return@filterTo false
        val text = if (group == SettingsGroup.Computers) group.words + " " + normalized(names.joinToString(" ")) else group.words
        words.all { it in text }
    }
}

@Composable
private fun SettingsSection(
    header: String,
    footer: String? = null,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SText(header, Modifier.semantics { heading() }, style = Type.sectionTitle)
        content()
        footer?.let { SText(it, style = Type.caption, tone = TextTone.Secondary) }
    }
}

@Composable
private fun SettingsLayout(onDone: () -> Unit, content: @Composable (Boolean) -> Unit) {
    val activity = LocalActivity.current
    val info = activity?.let {
        remember(it) { WindowInfoTracker.getOrCreate(it).windowLayoutInfo(it) }
            .collectAsState(initial = null).value
    }
    val fold = info?.displayFeatures?.filterIsInstance<FoldingFeature>()?.firstOrNull()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().background(LocalPalette.current.canvas).dismissKeyboardOnTap(), contentAlignment = Alignment.TopCenter) {
        // Hinge coordinates refer to the window. Apply system bar insets inside each pane.
        val vertical = fold?.takeIf { it.orientation == FoldingFeature.Orientation.VERTICAL }?.bounds
        val horizontal = fold?.takeIf { it.orientation == FoldingFeature.Orientation.HORIZONTAL }?.bounds
        val (left, right) = with(density) { settingsInsets(maxWidth, vertical?.left?.toDp(), vertical?.right?.toDp()) }
        val (top, bottom) = with(density) { settingsInsets(maxHeight, horizontal?.top?.toDp(), horizontal?.bottom?.toDp()) }
        Column(
            Modifier.fillMaxWidth().absolutePadding(left = left, right = right, top = top, bottom = bottom)
                .wrapContentWidth().widthIn(max = Layout.readable).fillMaxSize().safeDrawingPadding(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.small),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                IconAction(SovraIcons.Back, "Back", onDone, background = LocalPalette.current.surfaceContainerHigh)
                SText("Settings", Modifier.weight(1f).semantics { heading() }, style = Type.pageTitle)
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                content(pinSettingsSearch(maxHeight, density.fontScale))
            }
        }
    }
}

internal fun pinSettingsSearch(height: Dp, scale: Float): Boolean =
    height >= Layout.control * 6 * scale

/** Use the larger uninterrupted region for the single reading column. */
internal fun settingsInsets(size: Dp, start: Dp?, end: Dp?): Pair<Dp, Dp> = when {
    start == null || end == null || start <= 0.dp || end >= size -> 0.dp to 0.dp
    start >= size - end -> 0.dp to size - start
    else -> end to 0.dp
}
