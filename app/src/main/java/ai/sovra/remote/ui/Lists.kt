/*
 * The Chats and Skills tabs: Sovra's chat list from its sidebar, and its `/` skills.
 * Every tap becomes a real click on the computer.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.ChatList
import ai.sovra.remote.protocol.matchChats
import ai.sovra.remote.protocol.Skill
import ai.sovra.remote.protocol.chatList
import ai.sovra.remote.protocol.matchSkills
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay

/**
 * Keeps every chat title seen while browsing, in the sidebar's order. Sovra only renders
 * the rows near its visible list, so older chats appear as "Show older chats" scrolls it.
 */
internal fun mergeTitles(known: List<String>, current: List<String>): List<String> {
    val next = known.toMutableList()
    var at = -1
    for (title in current) {
        val index = next.indexOf(title)
        if (index >= 0) {
            at = index
            continue
        }
        next.add(at + 1, title)
        at += 1
    }
    return next
}

private const val SEARCH_DELAY_MS = 700L

@Composable
fun ChatsView(
    snapshot: InspectResult,
    disabled: Boolean,
    onOpen: (String) -> Unit,
    onSearch: (String) -> Unit,
    onMore: () -> Unit,
    onRefresh: suspend () -> Unit,
    records: ChatList? = null,
    loading: Boolean = false,
    problem: String? = null,
    onReload: () -> Unit = {},
) {
    var query by remember { mutableStateOf("") }
    val current = remember(snapshot) { chatList(snapshot).map { it.title } }
    var titles by remember { mutableStateOf(current) }
    var applied by remember { mutableStateOf("") }
    val search by rememberUpdatedState(onSearch)
    val searching = query.isNotBlank()

    // While searching, the computer's filtered list is shown as is.
    LaunchedEffect(current) {
        if (!searching) titles = mergeTitles(titles, current)
    }
    // Search on the computer shortly after typing stops; clear it when leaving the tab.
    LaunchedEffect(query, records != null, loading, problem) {
        if (records != null || loading || problem != null) {
            if (applied.isNotEmpty()) { search(""); applied = "" }
            return@LaunchedEffect
        }
        delay(SEARCH_DELAY_MS)
        if (applied == query.trim()) return@LaunchedEffect
        applied = query.trim()
        search(applied)
    }
    DisposableEffect(Unit) { onDispose { if (applied.isNotEmpty()) search("") } }

    if (records == null && (loading || problem != null)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            if (problem == null) CircularProgressIndicator(color = LocalPalette.current.ring)
            VSpace(Space.small)
            SText(problem ?: "Getting your chats…", tone = TextTone.Secondary)
            if (problem != null) SButton("Try again", onReload, variant = ButtonVariant.Ghost, enabled = !disabled)
        }
        return
    }

    if (records != null) {
        val shown = remember(records, query) { matchChats(records.chats, query) }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            SearchBox(query, { query = it }, "Search your chats", Modifier.fillMaxWidth())
            PullToUpdate(onRefresh, Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    if (shown.isEmpty()) item {
                        SText(if (searching) "No chats match “${query.trim()}”." else "No chats yet. Tap the pencil at the top to start one.",
                            Modifier.padding(Space.small), tone = TextTone.Secondary)
                    }
                    items(shown, key = { it.id }) { chat ->
                        val status = when { chat.pinned -> "Pinned"; chat.scheduled -> "Started by a schedule"; else -> null }
                        val preview = chat.preview.lineSequence().joinToString(" ").replace("**", "").replace("__", "").replace("`", "").trim()
                        ListRow(chat.title.ifBlank { "New chat" }, listOfNotNull(status, preview.takeIf { it.isNotBlank() }).joinToString(" · "),
                            enabled = !disabled, hint = "Open this chat", icon = SovraIcons.Chat,
                            selected = records.saysWhichIsOpen && records.open == chat.id) { onOpen(chat.title) }
                    }
                    if (!searching && records.total > records.chats.size) item {
                        SText("Showing the newest ${records.chats.size} of ${records.total} chats. Search on your computer for older ones.",
                            Modifier.padding(Space.small), style = Type.caption, tone = TextTone.Secondary)
                    }
                }
            }
        }
        return
    }

    val shown = if (searching) current else titles
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SearchBox(query, { query = it }, "Search your chats", Modifier.fillMaxWidth())
        PullToUpdate(onRefresh, Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            if (shown.isEmpty()) {
                item {
                    SText(
                        if (searching) "No chats match “${query.trim()}”." else "No chats yet. Tap the pencil at the top to start one.",
                        Modifier.padding(Space.small), tone = TextTone.Secondary,
                    )
                }
            }
            items(shown, key = { it }) { title -> ListRow(title, enabled = !disabled, hint = "Open this chat", icon = SovraIcons.Chat) { onOpen(title) } }
            if (!searching && titles.isNotEmpty()) {
                item { SButton("Show older chats", onMore, Modifier.fillMaxWidth(), variant = ButtonVariant.Ghost, enabled = !disabled) }
            }
        }
        }
    }
}

@Composable
fun SkillsView(
    skills: List<Skill>?,
    disabled: Boolean,
    onUse: (Skill) -> Unit,
    onHelp: (Skill) -> Unit,
    onReload: () -> Unit,
    onRefresh: suspend () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    if (skills == null) {
        PullToUpdate(onRefresh, Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(color = LocalPalette.current.ring)
                VSpace(Space.small)
                SText("Getting skills from your computer…", tone = TextTone.Secondary)
                SButton("Try again", onReload, variant = ButtonVariant.Ghost, enabled = !disabled)
            }
        }
        return
    }
    val shown = remember(skills, query) { matchSkills(skills, query) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SearchBox(query, { query = it }, "What do you want to do?", Modifier.fillMaxWidth())
        PullToUpdate(onRefresh, Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            item {
                SText(
                    "${shown.size} of ${skills.size} skills · Tap a skill for help and examples.",
                    Modifier.padding(horizontal = Space.compact), style = Type.caption, tone = TextTone.Secondary,
                )
            }
            if (shown.isEmpty()) item { SText("No skills match “${query.trim()}”.", Modifier.padding(Space.small), tone = TextTone.Secondary) }
            items(shown, key = { it.name }) { skill ->
                ListRow(skill.title, "/${skill.name} · ${skill.description}", enabled = !disabled, hint = if (skill.workspace != null) "Open workspace" else "Show help and examples", icon = SovraIcons.Skills) { onUse(skill) }
                if (skill.workspace != null) {
                    SButton("Help and examples", { onHelp(skill) }, variant = ButtonVariant.Ghost, enabled = !disabled, says = "Help and examples for ${skill.title}")
                }
            }
        }
        }
    }
}
