package ai.sovra.remote.ui

import ai.sovra.remote.data.GroupBook
import ai.sovra.remote.protocol.GroupSummary
import ai.sovra.remote.protocol.validateShareNote
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

private sealed interface ShareAudience {
    data object Everyone : ShareAudience
    data class Circle(val id: String, val name: String) : ShareAudience
    data class Person(val id: String, val name: String) : ShareAudience
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupShareSheet(
    book: GroupBook,
    chatSession: String?,
    messageId: String?,
    initialText: String,
    connected: Boolean,
    onDismiss: () -> Unit,
    onShared: (String) -> Unit,
) {
    val p = LocalPalette.current
    val state by book.state.collectAsState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LaunchedEffect(Unit) { book.refreshUnreadSilently() }

    val groups = state.overview?.groups.orEmpty()
    var selectedGroupId by remember(groups) {
        mutableStateOf(groups.firstOrNull { it.canShare }?.group)
    }
    val chosenGroup: GroupSummary? = groups.firstOrNull { it.group == selectedGroupId }
    var audience by remember(selectedGroupId) { mutableStateOf<ShareAudience>(ShareAudience.Everyone) }
    var text by remember(initialText) { mutableStateOf(initialText.trim()) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val trimmedInitial = remember(initialText) { initialText.trim() }
    val validationError = validateShareNote(text)
    val canSubmit = connected && !sending && !state.busy && chosenGroup?.canShare == true && validationError == null

    val dismissOnScroll = rememberDismissKeyboardOnScroll()
    ModalBottomSheet(
        onDismissRequest = { if (!sending) onDismiss() },
        sheetState = sheetState,
        containerColor = p.surface,
        contentColor = p.text,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .dismissKeyboardOnTap()
                .nestedScroll(dismissOnScroll)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.medium)
                .padding(bottom = Space.large),
            verticalArrangement = Arrangement.spacedBy(Space.medium),
        ) {
            SText("Share with Group", Modifier.semantics { heading() }, style = Type.sectionTitle)

            if (groups.isEmpty()) {
                SText(
                    if (connected) "You haven’t joined any Sovra groups on this computer yet."
                    else "Reconnect to your computer to see your groups.",
                    tone = TextTone.Secondary,
                )
                SButton("Close", onDismiss, Modifier.fillMaxWidth())
                return@Column
            }

            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                SText("1. Choose a group", style = Type.label)
                groups.forEach { group ->
                    val isSelected = group.group == selectedGroupId
                    val canShare = group.canShare
                    val subtitle = if (canShare) {
                        "${group.people} ${if (group.people == 1) "person" else "people"} · ${group.role}"
                    } else {
                        "View only · cannot share here"
                    }
                    val shape = RoundedCornerShape(Radius.card)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = Layout.control + 8.dp)
                            .clip(shape)
                            .background(if (isSelected) p.selection else p.canvas)
                            .border(1.dp, if (isSelected) p.ring else p.border, shape)
                            .alpha(if (canShare) 1f else 0.5f)
                            .semantics {
                                selected = isSelected
                                if (!canShare) stateDescription = "Read-only viewer group"
                            }
                            .clickable(
                                enabled = canShare && !sending,
                                role = Role.RadioButton,
                                onClickLabel = if (canShare) "Share to ${group.name}" else "${group.name}, view only",
                            ) {
                                selectedGroupId = group.group
                                error = null
                            }
                            .padding(horizontal = Space.medium, vertical = Space.small),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            SText(group.name, style = Type.label, maxLines = 1)
                            SText(subtitle, style = Type.caption, tone = TextTone.Secondary, maxLines = 1)
                        }
                        if (isSelected) SIcon(SovraIcons.Check, null, tint = p.link, size = 20.dp)
                    }
                }
            }

            if (chosenGroup != null && chosenGroup.canShare) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    SText("2. Who can see it", style = Type.label)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        AudiencePill(
                            label = "Everyone",
                            selected = audience is ShareAudience.Everyone,
                            enabled = !sending,
                        ) { audience = ShareAudience.Everyone }
                        chosenGroup.circles.forEach { circle ->
                            AudiencePill(
                                label = circle.name,
                                selected = (audience as? ShareAudience.Circle)?.id == circle.id,
                                enabled = !sending,
                            ) { audience = ShareAudience.Circle(circle.id, circle.name) }
                        }
                        chosenGroup.others.forEach { person ->
                            AudiencePill(
                                label = person.name,
                                selected = (audience as? ShareAudience.Person)?.id == person.person,
                                enabled = !sending,
                            ) { audience = ShareAudience.Person(person.person, person.name) }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                SText("3. Review before sharing", style = Type.label)
                val shape = RoundedCornerShape(Radius.button)
                BasicTextField(
                    value = text,
                    onValueChange = { text = it; error = null },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = Layout.control * 2)
                        .clip(shape)
                        .background(p.canvas)
                        .border(1.dp, p.controlBorder, shape)
                        .padding(12.dp)
                        .semantics { contentDescription = "Text to share with the group" },
                    enabled = !sending,
                    minLines = 3,
                    maxLines = 8,
                    textStyle = Type.body.copy(color = p.text),
                    cursorBrush = SolidColor(p.ring),
                )
                if (validationError != null && text.isNotEmpty()) {
                    SText(validationError, style = Type.caption, tone = TextTone.Warning)
                }
            }

            error?.let {
                SText(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.caption, tone = TextTone.Danger)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                SButton("Cancel", onDismiss, Modifier.weight(1f), variant = ButtonVariant.Ghost, enabled = !sending)
                SButton(
                    label = if (sending) "Sharing…" else "Share",
                    onClick = {
                        val target = chosenGroup ?: return@SButton
                        sending = true
                        error = null
                        val withPerson = (audience as? ShareAudience.Person)?.id
                        val dept = (audience as? ShareAudience.Circle)?.id
                        val unchanged = text.trim() == trimmedInitial &&
                            !chatSession.isNullOrBlank() &&
                            !messageId.isNullOrBlank()
                        val done: (Boolean, String?) -> Unit = { ok, msg ->
                            sending = false
                            if (ok) onShared(msg ?: "Shared with ${target.name}.")
                            else error = msg ?: "Couldn’t share with ${target.name}."
                        }
                        if (unchanged) {
                            book.shareChatMessage(
                                group = target.group,
                                chat = checkNotNull(chatSession),
                                message = checkNotNull(messageId),
                                with = withPerson,
                                department = dept,
                                onResult = done,
                            )
                        } else {
                            book.shareNote(
                                group = target.group,
                                text = text.trim(),
                                with = withPerson,
                                department = dept,
                                onResult = done,
                            )
                        }
                    },
                    modifier = Modifier.weight(1f),
                    variant = ButtonVariant.Primary,
                    enabled = canSubmit,
                    whyNot = when {
                        !connected -> "Reconnect to share"
                        chosenGroup == null -> "Choose a group that allows sharing"
                        !chosenGroup.canShare -> "This group is view only"
                        validationError != null -> validationError
                        else -> null
                    },
                )
            }
        }
    }
}

@Composable
internal fun AudiencePill(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(999.dp)
    Box(
        Modifier
            .heightIn(min = Layout.control)
            .clip(shape)
            .background(if (selected) p.selection else p.buttonGround)
            .then(if (selected) Modifier.border(1.dp, p.ring, shape) else Modifier)
            .alpha(if (enabled) 1f else 0.5f)
            .semantics { this.selected = selected }
            .clickable(enabled = enabled, role = Role.Tab, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = Space.small),
        contentAlignment = Alignment.Center,
    ) {
        SText(label, style = Type.label, tone = if (selected) TextTone.Link else TextTone.Secondary, maxLines = 1)
    }
}

@Composable
internal fun UnreadBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    val p = LocalPalette.current
    val label = if (count > 99) "99+" else count.toString()
    Box(
        modifier
            .clip(RoundedCornerShape(999.dp))
            .background(p.primary)
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .semantics { contentDescription = if (count == 1) "1 unread item" else "$count unread items" },
        contentAlignment = Alignment.Center,
    ) {
        SText(label, style = Type.caption.copy(color = p.primaryForeground), maxLines = 1)
    }
}
