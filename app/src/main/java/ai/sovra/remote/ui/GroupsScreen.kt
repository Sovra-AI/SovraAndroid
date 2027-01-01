package ai.sovra.remote.ui

import ai.sovra.remote.data.GroupBook
import ai.sovra.remote.data.GroupTab
import ai.sovra.remote.data.GroupsState
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.GROUP_ROLES
import ai.sovra.remote.protocol.GroupCircle
import ai.sovra.remote.protocol.GroupDetail
import ai.sovra.remote.protocol.GroupFeedItem
import ai.sovra.remote.protocol.GroupMember
import ai.sovra.remote.protocol.GroupSpace
import ai.sovra.remote.protocol.GroupSummary
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.circleSlugFromName
import ai.sovra.remote.protocol.isGroupInviteLink
import ai.sovra.remote.protocol.normalizeJoinCode
import ai.sovra.remote.protocol.validateGroupName
import ai.sovra.remote.protocol.validateGroupQuestion
import ai.sovra.remote.protocol.validateShareNote
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val FEED_FILTERS = listOf(
    "all" to "All",
    "notes" to "Notes",
    "files" to "Files",
    "projects" to "Projects",
    "helpers" to "Helpers",
)

private fun formatTimestamp(ms: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

private fun peopleLabel(count: Int): String = if (count == 1) "1 person" else "$count people"

private fun roleDisplay(role: String): String = role.replaceFirstChar { it.uppercase() }

private fun spaceLabel(space: GroupSpace): String? = when (space) {
    GroupSpace.Group -> null
    is GroupSpace.Pair -> space.label.ifBlank { "Private" }
    is GroupSpace.Department -> space.label.ifBlank { "Circle" }
}

private fun feedKindLabel(kind: String): String = when (kind) {
    "note" -> "Note"
    "file" -> "File"
    "artifact" -> "Artifact"
    "project" -> "Project"
    "helper" -> "Helper"
    "skill" -> "Skill"
    "schedule" -> "Schedule"
    "model" -> "Model"
    else -> kind.replaceFirstChar { it.uppercase() }
}

private fun copySensitive(context: Context, label: String, text: String): Boolean = try {
    val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
    val clip = ClipData.newPlainText(label, text)
    clip.description.extras = PersistableBundle().apply {
        putBoolean("android.content.extra.IS_SENSITIVE", true)
    }
    clipboard.setPrimaryClip(clip)
    true
} catch (_: RuntimeException) {
    false
}

private fun shareInviteSheet(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    val chooser = Intent.createChooser(send, "Share group invite")
    runCatching { context.startActivity(chooser) }
}

private fun createQrBitmap(content: String, darkColor: Int, lightColor: Int, sizePx: Int = 512): Bitmap? = try {
    val hints = mapOf(EncodeHintType.MARGIN to 1)
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val pixels = IntArray(sizePx * sizePx) { index ->
        val x = index % sizePx
        val y = index / sizePx
        if (matrix.get(x, y)) darkColor else lightColor
    }
    Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
} catch (_: Exception) {
    null
}

private data class PickedFile(val name: String, val mimeType: String, val bytes: ByteArray)

private fun readPickedFile(context: Context, uri: Uri): PickedFile? {
    val resolver = context.contentResolver
    val mime = resolver.getType(uri)?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
    var name: String? = null
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) name = cursor.getString(idx)
        }
    }
    val safeName = name?.let { File(it).name }?.takeIf { it.isNotBlank() && it != "." && it != ".." }
        ?: ("shared-" + UUID.randomUUID().toString().take(8) + "." +
            (MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"))
    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
    return PickedFile(safeName, mime, bytes)
}

@Composable
internal fun GroupsScreen(
    book: GroupBook,
    connected: Boolean,
    onClose: () -> Unit,
    onScanInvite: () -> Unit = {},
) {
    val p = LocalPalette.current
    val page by book.state.collectAsState()
    var showStartOrJoin by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!page.open) book.open()
        else if (page.overview == null && !page.busy) book.refresh()
    }
    LaunchedEffect(page.prefilledJoinLink) {
        if (page.prefilledJoinLink != null) showStartOrJoin = true
    }

    val goBack: () -> Unit = {
        if (page.selectedGroupId != null) book.back()
        else {
            book.close()
            onClose()
        }
    }
    BackHandler { if (!page.busy && !page.uploading) goBack() }

    if (showStartOrJoin) {
        StartOrJoinDialog(
            initialJoinLink = page.prefilledJoinLink,
            connected = connected,
            busy = page.busy,
            onDismiss = {
                showStartOrJoin = false
                book.clearPrefilledJoinLink()
            },
            onCreate = { name, yourName, computerName ->
                showStartOrJoin = false
                book.createGroup(name, yourName, computerName)
            },
            onJoinLink = { link, computerName ->
                showStartOrJoin = false
                book.joinByLink(link, computerName)
            },
            onJoinCode = { code, computerName ->
                showStartOrJoin = false
                book.joinByCode(code, computerName)
            },
            onScanInvite = {
                showStartOrJoin = false
                onScanInvite()
            },
        )
    }

    page.pendingSas?.let { sas ->
        AlertDialog(
            onDismissRequest = { if (!page.busy) book.confirmSas(false) },
            containerColor = p.surface,
            title = { SText("Check these 4 pictures", style = Type.sectionTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.small), horizontalAlignment = Alignment.CenterHorizontally) {
                    SText("Make sure the inviting computer shows the exact same pictures before finishing:")
                    SText(sas, style = Type.pageTitle.copy(textAlign = TextAlign.Center), modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                SButton("They match", { book.confirmSas(true) }, variant = ButtonVariant.Primary, enabled = connected && !page.busy)
            },
            dismissButton = {
                SButton("Don’t match", { book.confirmSas(false) }, variant = ButtonVariant.Danger, enabled = connected && !page.busy)
            },
        )
    }

    Column(Modifier.fillMaxSize().dismissKeyboardOnTap(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        PageHeading(
            back = {
                IconAction(
                    SovraIcons.Back,
                    if (page.selectedGroupId != null) "Back to groups" else "Close Groups",
                    goBack,
                    enabled = !page.busy && !page.uploading,
                )
            },
            buttons = {
                if (page.selectedGroupId == null) {
                    IconAction(SovraIcons.Add, "Start or join a group", { showStartOrJoin = true }, enabled = connected && !page.busy)
                }
                IconAction(SovraIcons.Refresh, "Refresh groups", book::refresh, enabled = connected && !page.busy && !page.uploading)
            },
        ) {
            SText(
                page.detail?.name ?: page.activeGroup?.name ?: "Groups",
                Modifier.semantics { heading() },
                style = Type.sectionTitle,
                maxLines = 1,
            )
        }

        page.error?.let { err ->
            NoticeBanner(Tone.Warning, err) { book.clearNotice() }
        }
        page.notice?.let { note ->
            NoticeBanner(Tone.Success, note) { book.clearNotice() }
        }
        if (page.checking) {
            SButton(
                "Refresh to check",
                book::refresh,
                Modifier.fillMaxWidth(),
                variant = ButtonVariant.Secondary,
                enabled = connected && !page.busy,
            )
        }

        PullToUpdate(onUpdate = { book.refresh() }, modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (page.selectedGroupId == null) {
                GroupsDirectory(
                    page = page,
                    connected = connected,
                    onStartOrJoin = { showStartOrJoin = true },
                    onSelect = book::selectGroup,
                )
            } else {
                GroupDetailView(
                    book = book,
                    page = page,
                    connected = connected,
                    onSwitchGroup = book::selectGroup,
                    onStartOrJoin = { showStartOrJoin = true },
                )
            }
        }
    }
}

@Composable
private fun GroupsDirectory(
    page: GroupsState,
    connected: Boolean,
    onStartOrJoin: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val overview = page.overview
    val groups = overview?.groups.orEmpty()
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (overview != null) {
            item {
                Card(Modifier.fillMaxWidth(), subtle = true) {
                    SText(overview.reachabilityTitle, style = Type.label)
                    SText(overview.checkedLabel, style = Type.caption, tone = TextTone.Secondary)
                    overview.unavailable?.let { SText(it, style = Type.caption, tone = TextTone.Warning) }
                }
            }
        }
        item {
            SButton(
                "+ Start or join",
                onStartOrJoin,
                Modifier.fillMaxWidth(),
                variant = ButtonVariant.Primary,
                enabled = connected && !page.busy,
            )
        }
        if (page.busy && overview == null) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(Space.medium),
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = LocalPalette.current.ring, strokeWidth = 2.dp)
                    SText("Loading groups…", tone = TextTone.Secondary)
                }
            }
        } else if (groups.isEmpty() && page.error == null) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    SText("No groups yet", style = Type.sectionTitle)
                    SText(
                        "Start a group for your family or team, or join one with an invite link, QR code, or 6-digit code.",
                        tone = TextTone.Secondary,
                    )
                }
            }
        }
        items(groups, key = { it.group }) { group ->
            GroupRow(group, enabled = connected && !page.busy) { onSelect(group.group) }
        }
    }
}

@Composable
private fun GroupRow(group: GroupSummary, enabled: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    val peerNote = if (group.totalPeers > 0) "${group.onlinePeers}/${group.totalPeers} online" else "Just you so far"
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Layout.control + 12.dp)
            .clip(shape)
            .background(p.surface)
            .border(1.dp, p.border, shape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Open ${group.name}", onClick = onClick)
            .padding(horizontal = Space.medium, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(999.dp)).background(p.selection),
            contentAlignment = Alignment.Center,
        ) {
            SIcon(SovraIcons.Team, null, tint = p.link, size = 20.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SText(group.name, style = Type.label, maxLines = 1)
            SText(
                "${peopleLabel(group.people)} · ${roleDisplay(group.role)} · $peerNote",
                style = Type.caption,
                tone = TextTone.Secondary,
                maxLines = 2,
            )
        }
        UnreadBadge(group.newCount)
        SIcon(SovraIcons.Chevron, null, tint = p.mutedText, size = 18.dp)
    }
}

@Composable
private fun GroupDetailView(
    book: GroupBook,
    page: GroupsState,
    connected: Boolean,
    onSwitchGroup: (String) -> Unit,
    onStartOrJoin: () -> Unit,
) {
    val allGroups = page.overview?.groups.orEmpty()
    val detail = page.detail
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (allGroups.size > 1) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                allGroups.forEach { summary ->
                    AudiencePill(
                        label = if (summary.newCount > 0) "${summary.name} (${summary.newCount})" else summary.name,
                        selected = summary.group == page.selectedGroupId,
                        enabled = !page.busy && !page.uploading,
                    ) { onSwitchGroup(summary.group) }
                }
                AudiencePill(label = "+ New", selected = false, enabled = connected && !page.busy, onClick = onStartOrJoin)
            }
        }
        Segmented(
            options = GroupTab.entries.map { it.label },
            selected = GroupTab.entries.indexOf(page.tab),
            onSelect = { index -> book.setTab(GroupTab.entries[index]) },
        )
        when {
            detail == null && page.busy -> Row(
                Modifier.fillMaxWidth().padding(Space.medium),
                horizontalArrangement = Arrangement.spacedBy(Space.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(18.dp), color = LocalPalette.current.ring, strokeWidth = 2.dp)
                SText("Loading group…", tone = TextTone.Secondary)
            }
            detail == null -> LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        SText("Couldn’t load this group yet.", tone = TextTone.Secondary)
                        SButton("Try again", book::refresh, enabled = connected && !page.busy)
                    }
                }
            }
            else -> when (page.tab) {
                GroupTab.Shared -> SharedTab(book, page, detail, connected)
                GroupTab.People -> PeopleTab(book, page, detail, connected)
                GroupTab.Settings -> SettingsTab(book, page, detail, connected)
            }
        }
    }
}

@Composable
private fun SharedTab(
    book: GroupBook,
    page: GroupsState,
    detail: GroupDetail,
    connected: Boolean,
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var noteText by remember(detail.group) { mutableStateOf("") }
    var audiencePerson by remember(detail.group) { mutableStateOf<String?>(null) }
    var audienceCircle by remember(detail.group) { mutableStateOf<String?>(null) }
    var correctingItem by remember { mutableStateOf<GroupFeedItem?>(null) }
    var confirmWithdraw by remember { mutableStateOf<GroupFeedItem?>(null) }
    var confirmErase by remember { mutableStateOf<GroupFeedItem?>(null) }
    var fileNotice by remember { mutableStateOf<String?>(null) }
    var downloadingOp by remember { mutableStateOf<String?>(null) }
    var pendingSaveFile by remember { mutableStateOf<File?>(null) }

    val saveDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val source = pendingSaveFile
        pendingSaveFile = null
        if (uri != null && source != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    (context.contentResolver.openOutputStream(uri) ?: throw IOException()).use { out ->
                        source.inputStream().use { it.copyTo(out) }
                    }
                }
                fileNotice = "Saved ${source.name}."
            } catch (_: IOException) {
                fileNotice = "Could not save this file. Try another location."
            } catch (_: SecurityException) {
                fileNotice = "Choose a location where Sovra can save this file."
            }
        }
    }

    val handleUpload: (Uri) -> Unit = { uri ->
        scope.launch {
            val picked = withContext(Dispatchers.IO) { runCatching { readPickedFile(context, uri) }.getOrNull() }
            if (picked == null) {
                fileNotice = "Couldn’t read that file. Please choose another."
            } else {
                fileNotice = null
                book.uploadFile(
                    group = detail.group,
                    fileName = picked.name,
                    mimeType = picked.mimeType,
                    bytes = picked.bytes,
                    caption = noteText.trim().take(1_000),
                    with = audiencePerson,
                    department = audienceCircle,
                )
            }
        }
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) handleUpload(uri)
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) handleUpload(uri)
    }

    correctingItem?.let { item ->
        var replacement by remember(item.id) { mutableStateOf(item.preview) }
        val problem = validateShareNote(replacement)
        AlertDialog(
            onDismissRequest = { correctingItem = null },
            containerColor = p.surface,
            title = { SText("Correct note", style = Type.sectionTitle) },
            text = {
                Column(Modifier.dismissKeyboardOnTap(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    SText("Share a corrected version that replaces this note.", style = Type.caption, tone = TextTone.Secondary)
                    val shape = RoundedCornerShape(Radius.button)
                    BasicTextField(
                        replacement,
                        { replacement = it },
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = Layout.control * 2)
                            .clip(shape)
                            .background(p.canvas)
                            .border(1.dp, p.controlBorder, shape)
                            .padding(12.dp)
                            .semantics { contentDescription = "Corrected note text" },
                        minLines = 3,
                        textStyle = Type.body.copy(color = p.text),
                        cursorBrush = SolidColor(p.ring),
                    )
                    if (problem != null && replacement.isNotEmpty()) {
                        SText(problem, style = Type.caption, tone = TextTone.Warning)
                    }
                }
            },
            confirmButton = {
                SButton("Save correction", {
                    val targetOp = item.op ?: item.id
                    correctingItem = null
                    book.correct(listOf(targetOp), replacement.trim())
                }, variant = ButtonVariant.Primary, enabled = connected && problem == null)
            },
            dismissButton = { SButton("Cancel", { correctingItem = null }, variant = ButtonVariant.Ghost) },
        )
    }

    confirmWithdraw?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmWithdraw = null },
            containerColor = p.surface,
            title = { SText("Stop sharing this?", style = Type.sectionTitle) },
            text = { SText("It will be marked as withdrawn for the group.") },
            confirmButton = {
                SButton("Stop sharing", {
                    val targetOp = item.op ?: item.id
                    confirmWithdraw = null
                    book.withdraw(targetOp)
                }, variant = ButtonVariant.Danger, enabled = connected)
            },
            dismissButton = { SButton("Cancel", { confirmWithdraw = null }, variant = ButtonVariant.Ghost) },
        )
    }

    confirmErase?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmErase = null },
            containerColor = p.surface,
            title = { SText("Erase this item?", style = Type.sectionTitle) },
            text = { SText("This permanently erases the shared content from the group feed.") },
            confirmButton = {
                SButton("Erase", {
                    val targetOp = item.op ?: item.id
                    confirmErase = null
                    book.erase(targetOp)
                }, variant = ButtonVariant.Danger, enabled = connected)
            },
            dismissButton = { SButton("Cancel", { confirmErase = null }, variant = ButtonVariant.Ghost) },
        )
    }

    val otherMembers = detail.people.filter { person -> person.computers.none { it.isThisComputer } }
    val noteProblem = validateShareNote(noteText)
    val dismissOnScroll = rememberDismissKeyboardOnScroll()

    LazyColumn(Modifier.fillMaxSize().nestedScroll(dismissOnScroll), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (detail.canShare) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    SText("Share with ${detail.name}", style = Type.label)
                    val shape = RoundedCornerShape(Radius.button)
                    BasicTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = Layout.control + 16.dp)
                            .clip(shape)
                            .background(p.canvas)
                            .border(1.dp, p.controlBorder, shape)
                            .padding(12.dp)
                            .semantics { contentDescription = "Share a note with ${detail.name}" },
                        enabled = connected && !page.busy && !page.uploading,
                        minLines = 2,
                        maxLines = 6,
                        textStyle = Type.body.copy(color = p.text),
                        cursorBrush = SolidColor(p.ring),
                        decorationBox = { inner ->
                            Box {
                                if (noteText.isEmpty()) SText("Write a note or add a photo or file…", tone = TextTone.Muted)
                                inner()
                            }
                        },
                    )
                    if (noteText.isNotEmpty() && noteProblem != null) {
                        SText(noteProblem, style = Type.caption, tone = TextTone.Warning)
                    }
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        AudiencePill("Everyone", audiencePerson == null && audienceCircle == null, !page.uploading) {
                            audiencePerson = null
                            audienceCircle = null
                        }
                        detail.circles.forEach { circle ->
                            AudiencePill(circle.name, audienceCircle == circle.id, !page.uploading) {
                                audienceCircle = circle.id
                                audiencePerson = null
                            }
                        }
                        otherMembers.forEach { member ->
                            AudiencePill(member.name, audiencePerson == member.person, !page.uploading) {
                                audiencePerson = member.person
                                audienceCircle = null
                            }
                        }
                    }
                    if (page.uploading) {
                        val progress = page.uploadProgress
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().semantics {
                                    contentDescription = "Uploading file ${(progress * 100).toInt()} percent"
                                },
                                color = p.primary,
                                trackColor = p.hover,
                            )
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.primary, trackColor = p.hover)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                        SButton(
                            "Photo",
                            { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            compact = true,
                            enabled = connected && !page.busy && !page.uploading,
                            hint = "Choose a photo to share",
                        )
                        SButton(
                            "File",
                            { filePicker.launch(arrayOf("*/*")) },
                            compact = true,
                            enabled = connected && !page.busy && !page.uploading,
                            hint = "Choose a file to share",
                        )
                        Box(Modifier.weight(1f))
                        SButton(
                            "Share",
                            {
                                val toShare = noteText.trim()
                                noteText = ""
                                book.shareNote(detail.group, toShare, with = audiencePerson, department = audienceCircle)
                            },
                            variant = ButtonVariant.Primary,
                            compact = true,
                            enabled = connected && !page.busy && !page.uploading && noteProblem == null,
                            whyNot = noteProblem,
                        )
                    }
                    fileNotice?.let {
                        SText(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.caption, tone = TextTone.Warning)
                    }
                }
            }
        } else {
            item {
                Card(Modifier.fillMaxWidth(), subtle = true) {
                    SText("You have view-only access in this group.", style = Type.caption, tone = TextTone.Secondary)
                }
            }
        }

        item {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                FEED_FILTERS.forEach { (key, label) ->
                    val chosen = page.filter == key || (key == "files" && page.filter == "files_and_docs") ||
                        (key == "helpers" && page.filter == "helpers_and_skills")
                    AudiencePill(label, chosen, !page.busy) { book.setFilter(key) }
                }
            }
        }

        if (detail.items.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth(), subtle = true) {
                    SText("Nothing shared here yet.", tone = TextTone.Secondary)
                }
            }
        }

        items(detail.items, key = { it.id }) { item ->
            FeedItemCard(
                item = item,
                canShare = detail.canShare,
                canManage = detail.canManage,
                connected = connected,
                busy = page.busy || downloadingOp == item.op,
                onAgree = { book.agree(item.op ?: item.id) },
                onCorrect = { correctingItem = item },
                onSaveFile = {
                    val fileOp = item.op ?: return@FeedItemCard
                    downloadingOp = fileOp
                    fileNotice = null
                    scope.launch {
                        try {
                            when (val result = book.downloadFile(detail.group, fileOp)) {
                                is Outcome.Failed -> fileNotice = result.message
                                is Outcome.Ok -> {
                                    val cached = withContext(Dispatchers.IO) {
                                        val dir = File(context.cacheDir, "sent-attachments")
                                        val folder = File(dir, UUID.randomUUID().toString())
                                        val safeName = File(result.value.first).name
                                        if (safeName in listOf("", ".", "..") || !folder.mkdirs()) throw IOException()
                                        File(folder, safeName).also { it.writeBytes(result.value.second) }
                                    }
                                    pendingSaveFile = cached
                                    try {
                                        val uri = FileProvider.getUriForFile(context, context.packageName + ".chatphotos", cached)
                                        val mime = MimeTypeMap.getSingleton()
                                            .getMimeTypeFromExtension(cached.extension.lowercase()) ?: "application/octet-stream"
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW)
                                                .setDataAndType(uri, mime)
                                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                                        )
                                    } catch (_: ActivityNotFoundException) {
                                        saveDocument.launch(cached.name)
                                    }
                                }
                            }
                        } catch (_: IOException) {
                            fileNotice = "Couldn’t save that file on your phone."
                        } finally {
                            downloadingOp = null
                        }
                    }
                },
                onJoinItem = { item.op?.let(book::saveItemLocally) },
                onWithdraw = { confirmWithdraw = item },
                onErase = { confirmErase = item },
            )
        }

        if (detail.before != null) {
            item {
                SButton(
                    "Show earlier",
                    book::loadMore,
                    Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Ghost,
                    enabled = connected && !page.busy,
                )
            }
        }
    }
}

@Composable
private fun FeedItemCard(
    item: GroupFeedItem,
    canShare: Boolean,
    canManage: Boolean,
    connected: Boolean,
    busy: Boolean,
    onAgree: () -> Unit,
    onCorrect: () -> Unit,
    onSaveFile: () -> Unit,
    onJoinItem: () -> Unit,
    onWithdraw: () -> Unit,
    onErase: () -> Unit,
) {
    val p = LocalPalette.current
    val audience = spaceLabel(item.space)
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SText(feedKindLabel(item.kind), style = Type.caption, tone = TextTone.Link)
            if (audience != null) SText("· $audience", style = Type.caption, tone = TextTone.Secondary)
            Box(Modifier.weight(1f))
            SText(formatTimestamp(item.sharedAtMs), style = Type.caption, tone = TextTone.Muted)
        }
        if (item.title.isNotBlank()) SText(item.title, style = Type.label)
        if (item.preview.isNotBlank()) SText(item.preview, style = Type.body)
        if (item.fileProgress != null && item.fileProgress < 100) {
            LinearProgressIndicator(
                progress = { item.fileProgress / 100f },
                modifier = Modifier.fillMaxWidth().semantics {
                    contentDescription = "File transfer ${item.fileProgress} percent"
                },
                color = p.primary,
                trackColor = p.hover,
            )
            SText("Transferring… ${item.fileProgress}%", style = Type.caption, tone = TextTone.Secondary)
        }
        val metaParts = buildList {
            add("Shared by ${item.sharedBy}")
            if (item.agreedCount > 0) add("${item.agreedCount} agreed")
            if (item.fromFormerMember) add("From a former member")
        }
        SText(metaParts.joinToString(" · "), style = Type.caption, tone = TextTone.Secondary)
        if (item.disputed) {
            SText("Disputed — corrected differently at the same time.", style = Type.caption, tone = TextTone.Warning)
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            if (item.kind == "note" && item.op != null && canShare) {
                SButton("Agree", onAgree, compact = true, enabled = connected && !busy)
                SButton("Correct", onCorrect, compact = true, variant = ButtonVariant.Ghost, enabled = connected && !busy)
            }
            if (item.kind == "file" && item.op != null && (item.fileProgress == null || item.fileProgress >= 100)) {
                SButton("Save", onSaveFile, compact = true, enabled = connected && !busy)
            }
            if (item.kind in setOf("project", "helper", "skill", "schedule", "model", "artifact") && item.op != null) {
                SButton("Join", onJoinItem, compact = true, enabled = connected && !busy)
            }
            if (item.op != null && (canShare || canManage)) {
                SButton("Stop sharing", onWithdraw, compact = true, variant = ButtonVariant.Ghost, enabled = connected && !busy)
            }
            if (item.op != null && canManage) {
                SButton("Erase", onErase, compact = true, variant = ButtonVariant.Danger, enabled = connected && !busy)
            }
        }
    }
}

@Composable
private fun PeopleTab(
    book: GroupBook,
    page: GroupsState,
    detail: GroupDetail,
    connected: Boolean,
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var showInviteDialog by remember { mutableStateOf(false) }
    var editingCircle by remember { mutableStateOf<GroupCircle?>(null) }
    var creatingCircle by remember { mutableStateOf(false) }
    var cancelInviteId by remember { mutableStateOf<String?>(null) }
    var removeMemberTarget by remember { mutableStateOf<GroupMember?>(null) }
    var copiedInvite by remember(page.pendingInviteLink, page.pendingInviteCode) { mutableStateOf(false) }

    if (showInviteDialog) {
        InvitePersonDialog(
            connected = connected,
            onDismiss = { showInviteDialog = false },
            onInvite = { name, role, shortCode ->
                showInviteDialog = false
                book.createInvite(detail.group, kind = "person", name = name, role = role, shortCode = shortCode)
            },
        )
    }

    if (creatingCircle || editingCircle != null) {
        CircleEditorDialog(
            existing = editingCircle,
            members = detail.people,
            connected = connected,
            onDismiss = { creatingCircle = false; editingCircle = null },
            onSave = { slug, name, selectedMembers ->
                creatingCircle = false
                editingCircle = null
                book.setCircle(slug, name, selectedMembers)
            },
        )
    }

    cancelInviteId?.let { inviteId ->
        AlertDialog(
            onDismissRequest = { cancelInviteId = null },
            containerColor = p.surface,
            title = { SText("Cancel this invite?", style = Type.sectionTitle) },
            text = { SText("Anyone using that link or code won’t be able to join.") },
            confirmButton = {
                SButton("Cancel invite", {
                    cancelInviteId = null
                    book.cancelInvite(detail.group, inviteId)
                }, variant = ButtonVariant.Danger, enabled = connected)
            },
            dismissButton = { SButton("Keep invite", { cancelInviteId = null }, variant = ButtonVariant.Ghost) },
        )
    }

    removeMemberTarget?.let { member ->
        AlertDialog(
            onDismissRequest = { removeMemberTarget = null },
            containerColor = p.surface,
            title = { SText("Remove ${member.name}?", style = Type.sectionTitle) },
            text = { SText("Their computers will lose access to ${detail.name}.") },
            confirmButton = {
                SButton("Remove", {
                    removeMemberTarget = null
                    book.removeMember(person = member.person)
                }, variant = ButtonVariant.Danger, enabled = connected)
            },
            dismissButton = { SButton("Cancel", { removeMemberTarget = null }, variant = ButtonVariant.Ghost) },
        )
    }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        val invitePayload = page.pendingInviteLink ?: page.pendingInviteCode
        if (invitePayload != null) {
            item {
                val darkInk = (if (p.dark) p.canvas else p.text).toArgb()
                val lightPaper = (if (p.dark) p.text else p.canvas).toArgb()
                val qr = remember(page.pendingInviteLink, darkInk, lightPaper) {
                    page.pendingInviteLink?.let { createQrBitmap(it, darkInk, lightPaper) }
                }
                Card(Modifier.fillMaxWidth()) {
                    SText(
                        page.pendingInviteWho?.let { "Invite for $it" } ?: "Invite ready",
                        Modifier.semantics { heading() },
                        style = Type.sectionTitle,
                    )
                    if (qr != null) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Image(
                                bitmap = qr.asImageBitmap(),
                                contentDescription = "Group invite QR code",
                                modifier = Modifier
                                    .size(200.dp)
                                    .clip(RoundedCornerShape(Radius.button)),
                            )
                        }
                    }
                    page.pendingInviteCode?.let { code ->
                        SText("6-digit code: $code", style = Type.sectionTitle.copy(textAlign = TextAlign.Center), modifier = Modifier.fillMaxWidth())
                    }
                    page.pendingInviteExpiresAtMs?.let { expires ->
                        SText("Expires ${formatTimestamp(expires)}", style = Type.caption, tone = TextTone.Secondary)
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            Modifier
                                .weight(1f)
                                .heightIn(min = Layout.control)
                                .clip(RoundedCornerShape(Radius.button))
                                .background(p.canvas)
                                .border(1.dp, p.border, RoundedCornerShape(Radius.button))
                                .clickable(role = Role.Button, onClickLabel = "Copy invite privately to clipboard") {
                                    if (copySensitive(context, "Sovra group invite", invitePayload)) {
                                        copiedInvite = true
                                    }
                                }
                                .padding(horizontal = Space.small),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.snug, Alignment.CenterHorizontally),
                        ) {
                            SIcon(SovraIcons.Copy, null, tint = p.text, size = 18.dp)
                            SText(if (copiedInvite) "Copied" else "Copy", style = Type.label, maxLines = 1)
                        }
                        Row(
                            Modifier
                                .weight(1f)
                                .heightIn(min = Layout.control)
                                .clip(RoundedCornerShape(Radius.button))
                                .background(p.primaryGradient)
                                .clickable(role = Role.Button, onClickLabel = "Open share sheet for this invite") {
                                    shareInviteSheet(context, invitePayload)
                                }
                                .padding(horizontal = Space.small),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.snug, Alignment.CenterHorizontally),
                        ) {
                            SIcon(SovraIcons.Share, null, tint = p.primaryForeground, size = 18.dp)
                            SText("Share", style = Type.label.copy(color = p.primaryForeground), maxLines = 1)
                        }
                        SButton("Done", book::dismissInvite, variant = ButtonVariant.Ghost, compact = true)
                    }
                }
            }
        }

        if (detail.canManage) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    SButton(
                        "Invite person",
                        { showInviteDialog = true },
                        Modifier.weight(1f),
                        variant = ButtonVariant.Primary,
                        enabled = connected && !page.busy,
                    )
                    SButton(
                        "Add my computer",
                        { book.createInvite(detail.group, kind = "own_device") },
                        Modifier.weight(1f),
                        enabled = connected && !page.busy,
                    )
                }
            }
        }

        if (detail.pendingInvites.isNotEmpty()) {
            item { SText("Pending invites", Modifier.padding(top = Space.small).semantics { heading() }, style = Type.sectionTitle) }
            items(detail.pendingInvites, key = { it.id }) { invite ->
                Card(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                        Column(Modifier.weight(1f)) {
                            SText(invite.who, style = Type.label)
                            SText("Expires ${formatTimestamp(invite.expiresAtMs)}", style = Type.caption, tone = TextTone.Secondary)
                        }
                        if (detail.canManage) {
                            SButton("Cancel", { cancelInviteId = invite.id }, compact = true, variant = ButtonVariant.Ghost, enabled = connected && !page.busy)
                        }
                    }
                }
            }
        }

        item { SText("Members", Modifier.padding(top = Space.small).semantics { heading() }, style = Type.sectionTitle) }
        items(detail.people, key = { it.person }) { member ->
            MemberCard(
                member = member,
                canManage = detail.canManage,
                connected = connected && !page.busy,
                onChangeRole = { role -> book.changeRole(member.person, role) },
                onRemove = { removeMemberTarget = member },
            )
        }

        item {
            Row(Modifier.fillMaxWidth().padding(top = Space.small), verticalAlignment = Alignment.CenterVertically) {
                SText("Circles", Modifier.weight(1f).semantics { heading() }, style = Type.sectionTitle)
                if (detail.canManage) {
                    SButton("+ New circle", { creatingCircle = true }, compact = true, variant = ButtonVariant.Ghost, enabled = connected && !page.busy)
                }
            }
        }
        if (detail.circles.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth(), subtle = true) {
                    SText("No circles yet. Create a circle to share notes with a smaller subset of this group.", style = Type.caption, tone = TextTone.Secondary)
                }
            }
        }
        items(detail.circles, key = { it.id }) { circle ->
            Card(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    Column(Modifier.weight(1f)) {
                        SText(circle.name, style = Type.label)
                        SText(peopleLabel(circle.members.size), style = Type.caption, tone = TextTone.Secondary)
                    }
                    if (detail.canManage) {
                        SButton("Edit", { editingCircle = circle }, compact = true, variant = ButtonVariant.Ghost, enabled = connected && !page.busy)
                    }
                }
            }
        }
    }
}

@Composable
private fun MemberCard(
    member: GroupMember,
    canManage: Boolean,
    connected: Boolean,
    onChangeRole: (String) -> Unit,
    onRemove: () -> Unit,
) {
    val p = LocalPalette.current
    val isYou = member.computers.any { it.isThisComputer }
    var roleMenuOpen by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            Column(Modifier.weight(1f)) {
                SText(if (isYou) "${member.name} (you)" else member.name, style = Type.label)
                SText(roleDisplay(member.role), style = Type.caption, tone = TextTone.Secondary)
            }
            if (canManage && !isYou) {
                Box {
                    SButton(
                        roleDisplay(member.role),
                        { roleMenuOpen = true },
                        compact = true,
                        enabled = connected,
                        hint = "Change role for ${member.name}",
                    )
                    DropdownMenu(roleMenuOpen, { roleMenuOpen = false }, containerColor = p.surface) {
                        GROUP_ROLES.forEach { role ->
                            DropdownMenuItem(
                                text = { SText(roleDisplay(role)) },
                                onClick = {
                                    roleMenuOpen = false
                                    if (role != member.role) onChangeRole(role)
                                },
                            )
                        }
                    }
                }
                SButton("Remove", onRemove, compact = true, variant = ButtonVariant.Danger, enabled = connected)
            }
        }
        member.computers.forEach { computer ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                StatusDot(if (computer.online || computer.isThisComputer) p.success else p.mutedText)
                SText(
                    "${computer.name} · ${computer.fingerprint}" + if (computer.isThisComputer) " · This computer" else "",
                    style = Type.caption,
                    tone = TextTone.Secondary,
                )
            }
        }
    }
}

@Composable
private fun SettingsTab(
    book: GroupBook,
    page: GroupsState,
    detail: GroupDetail,
    connected: Boolean,
) {
    val p = LocalPalette.current
    var question by remember(detail.group) { mutableStateOf("") }
    var confirmLeave by remember { mutableStateOf(false) }
    val questionProblem = validateGroupQuestion(question)
    val me = detail.people.firstOrNull { member -> member.computers.any { it.isThisComputer } }
    val thisComputer = detail.people.flatMap { it.computers }.firstOrNull { it.isThisComputer }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            containerColor = p.surface,
            title = { SText("Leave ${detail.name}?", style = Type.sectionTitle) },
            text = { SText("You’ll stop syncing shared notes, files and helpers from this group.") },
            confirmButton = {
                SButton("Leave group", {
                    confirmLeave = false
                    if (me != null) book.removeMember(person = me.person)
                    else if (thisComputer != null) book.removeMember(device = thisComputer.device)
                }, variant = ButtonVariant.Danger, enabled = connected)
            },
            dismissButton = { SButton("Stay", { confirmLeave = false }, variant = ButtonVariant.Ghost) },
        )
    }

    val dismissOnScroll = rememberDismissKeyboardOnScroll()
    LazyColumn(Modifier.fillMaxSize().nestedScroll(dismissOnScroll), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                SText("Ask Group Memories", Modifier.semantics { heading() }, style = Type.sectionTitle)
                SText("Search what your group has shared without opening each note.", style = Type.caption, tone = TextTone.Secondary)
                val shape = RoundedCornerShape(Radius.button)
                BasicTextField(
                    question,
                    { question = it },
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = Layout.control)
                        .clip(shape)
                        .background(p.canvas)
                        .border(1.dp, p.controlBorder, shape)
                        .padding(12.dp)
                        .semantics { contentDescription = "Ask group memories" },
                    singleLine = true,
                    enabled = connected && !page.busy,
                    textStyle = Type.body.copy(color = p.text),
                    cursorBrush = SolidColor(p.ring),
                )
                SButton(
                    "Ask",
                    {
                        val q = question.trim()
                        question = ""
                        book.askGroup(q)
                    },
                    Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Primary,
                    enabled = connected && !page.busy && questionProblem == null,
                    whyNot = questionProblem,
                )
                page.answers.forEach { answer ->
                    Card(Modifier.fillMaxWidth(), subtle = true) {
                        SText(answer.statement)
                        SText("${answer.from} · ${answer.computer}", style = Type.caption, tone = TextTone.Secondary)
                    }
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                SText("AI & sharing", Modifier.semantics { heading() }, style = Type.sectionTitle)
                GroupToggleRow(
                    title = "Answer questions",
                    subtitle = "Let members query what this computer shares.",
                    checked = detail.ai.answerQuestions,
                    enabled = connected && !page.busy,
                ) { book.setAiToggles(answerQuestions = it) }
                GroupToggleRow(
                    title = "Ask the group",
                    subtitle = "Let Sovra check group memories when answering you.",
                    checked = detail.ai.askGroup,
                    enabled = connected && !page.busy,
                ) { book.setAiToggles(askGroup = it) }
                GroupToggleRow(
                    title = "Lend an AI",
                    subtitle = "Offer idle local AI capacity to this group.",
                    checked = detail.ai.lendAi,
                    enabled = connected && !page.busy,
                ) { book.setAiToggles(lendAi = it) }
                GroupToggleRow(
                    title = "Borrow an AI",
                    subtitle = "Use an AI shared by another group computer.",
                    checked = detail.ai.borrowAi,
                    enabled = connected && !page.busy,
                ) { book.setAiToggles(borrowAi = it) }
                GroupToggleRow(
                    title = "Help train",
                    subtitle = "Allow shared examples to help improve group models.",
                    checked = detail.ai.helpTrain,
                    enabled = connected && !page.busy,
                ) { book.setAiToggles(helpTrain = it) }
            }
        }

        item {
            Card(Modifier.fillMaxWidth(), subtle = true) {
                SText("Verification", style = Type.label)
                SText(detail.audit.headline, style = Type.caption, tone = if (detail.audit.checked) TextTone.Success else TextTone.Warning)
            }
        }

        item {
            SButton(
                "Leave group",
                { confirmLeave = true },
                Modifier.fillMaxWidth(),
                variant = ButtonVariant.Danger,
                enabled = connected && !page.busy && (me != null || thisComputer != null),
            )
        }
    }
}

@Composable
private fun GroupToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Layout.control + 8.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onToggle)
            .padding(vertical = Space.compact),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        Column(Modifier.weight(1f)) {
            SText(title, style = Type.label)
            SText(subtitle, style = Type.caption, tone = TextTone.Secondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = p.primary,
                checkedThumbColor = p.primaryForeground,
                uncheckedTrackColor = p.hover,
                uncheckedThumbColor = p.mutedText,
            ),
        )
    }
}

@Composable
private fun StartOrJoinDialog(
    initialJoinLink: String?,
    connected: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onCreate: (name: String, yourName: String, computerName: String) -> Unit,
    onJoinLink: (link: String, computerName: String) -> Unit,
    onJoinCode: (code: String, computerName: String) -> Unit,
    onScanInvite: () -> Unit,
) {
    val p = LocalPalette.current
    val defaultComputer = remember { Build.MODEL?.takeIf { it.isNotBlank() } ?: "My computer" }
    var mode by remember(initialJoinLink) { mutableStateOf(if (initialJoinLink != null) 1 else 0) }
    var groupName by remember { mutableStateOf("") }
    var yourName by remember { mutableStateOf("Me") }
    var computerName by remember { mutableStateOf(defaultComputer) }
    var link by remember(initialJoinLink) { mutableStateOf(initialJoinLink.orEmpty()) }
    var code by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { SText("Start or join a group", style = Type.sectionTitle) },
        text = {
            Column(
                Modifier.dismissKeyboardOnTap().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                Segmented(listOf("Start", "Link", "Code"), mode, { mode = it })
                when (mode) {
                    0 -> {
                        DialogField("Group name", groupName, { groupName = it }, "Family, Studio, Kitchen…")
                        DialogField("Your name", yourName, { yourName = it }, "Shown to people you invite")
                        DialogField("Computer name", computerName, { computerName = it }, "Shown beside what you share")
                    }
                    1 -> {
                        DialogField("Invite link", link, { link = it }, "sovra://join/…")
                        DialogField("Computer name", computerName, { computerName = it }, "Shown beside what you share")
                        SButton("Scan invite QR", onScanInvite, Modifier.fillMaxWidth(), variant = ButtonVariant.Ghost)
                    }
                    else -> {
                        DialogField("6-digit code", code, { code = it }, "123 456")
                        DialogField("Computer name", computerName, { computerName = it }, "Shown beside what you share")
                    }
                }
            }
        },
        confirmButton = {
            val valid = when (mode) {
                0 -> validateGroupName(groupName) == null &&
                    validateGroupName(yourName) == null &&
                    validateGroupName(computerName) == null
                1 -> isGroupInviteLink(link) && validateGroupName(computerName) == null
                else -> normalizeJoinCode(code) != null && validateGroupName(computerName) == null
            }
            SButton(
                label = when (mode) { 0 -> "Create"; else -> "Join" },
                onClick = {
                    when (mode) {
                        0 -> onCreate(groupName.trim(), yourName.trim(), computerName.trim())
                        1 -> onJoinLink(link.trim(), computerName.trim())
                        else -> onJoinCode(code, computerName.trim())
                    }
                },
                variant = ButtonVariant.Primary,
                enabled = connected && !busy && valid,
            )
        },
        dismissButton = { SButton("Cancel", onDismiss, variant = ButtonVariant.Ghost) },
    )
}

@Composable
private fun InvitePersonDialog(
    connected: Boolean,
    onDismiss: () -> Unit,
    onInvite: (name: String, role: String, shortCode: Boolean) -> Unit,
) {
    val p = LocalPalette.current
    var name by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("member") }
    var shortCode by remember { mutableStateOf(false) }
    val nameProblem = validateGroupName(name, "Enter their name.", "Use up to 80 characters.")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { SText("Invite a person", style = Type.sectionTitle) },
        text = {
            Column(
                Modifier.dismissKeyboardOnTap().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                DialogField("Person’s name", name, { name = it }, "Alex")
                SText("Role", style = Type.label)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                ) {
                    listOf("member", "admin", "contributor", "viewer").forEach { option ->
                        AudiencePill(roleDisplay(option), role == option) { role = option }
                    }
                }
                GroupToggleRow(
                    title = "Use a 6-digit code",
                    subtitle = "Easier to read aloud in the same room.",
                    checked = shortCode,
                    enabled = true,
                ) { shortCode = it }
            }
        },
        confirmButton = {
            SButton(
                "Create invite",
                { onInvite(name.trim(), role, shortCode) },
                variant = ButtonVariant.Primary,
                enabled = connected && nameProblem == null,
            )
        },
        dismissButton = { SButton("Cancel", onDismiss, variant = ButtonVariant.Ghost) },
    )
}

@Composable
private fun CircleEditorDialog(
    existing: GroupCircle?,
    members: List<GroupMember>,
    connected: Boolean,
    onDismiss: () -> Unit,
    onSave: (slug: String, name: String, members: List<String>) -> Unit,
) {
    val p = LocalPalette.current
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var selectedIds by remember(existing) { mutableStateOf(existing?.members?.toSet().orEmpty()) }
    val problem = validateGroupName(name, "Give the circle a name.", "Use up to 80 characters.")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { SText(if (existing == null) "New circle" else "Edit ${existing.name}", style = Type.sectionTitle) },
        text = {
            Column(
                Modifier.dismissKeyboardOnTap().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                DialogField("Circle name", name, { name = it }, "Household, Finance…")
                SText("Members", style = Type.label)
                members.forEach { member ->
                    val checked = member.person in selectedIds
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = Layout.control)
                            .toggleable(
                                value = checked,
                                role = Role.Checkbox,
                                onValueChange = { on ->
                                    selectedIds = if (on) selectedIds + member.person else selectedIds - member.person
                                },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = null,
                            colors = CheckboxDefaults.colors(
                                checkedColor = p.primary,
                                checkmarkColor = p.primaryForeground,
                                uncheckedColor = p.controlBorder,
                            ),
                        )
                        SText(member.name, style = Type.body)
                    }
                }
            }
        },
        confirmButton = {
            SButton(
                "Save circle",
                {
                    val slug = existing?.slug ?: circleSlugFromName(name)
                    onSave(slug, name.trim(), selectedIds.toList())
                },
                variant = ButtonVariant.Primary,
                enabled = connected && problem == null,
            )
        },
        dismissButton = { SButton("Cancel", onDismiss, variant = ButtonVariant.Ghost) },
    )
}

@Composable
private fun DialogField(label: String, value: String, onChange: (String) -> Unit, placeholder: String) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.button)
    Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        SText(label, style = Type.caption, tone = TextTone.Secondary)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Layout.control)
                .clip(shape)
                .background(p.canvas)
                .border(1.dp, p.controlBorder, shape)
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .semantics { contentDescription = label },
            singleLine = true,
            textStyle = Type.body.copy(color = p.text),
            cursorBrush = SolidColor(p.ring),
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) SText(placeholder, tone = TextTone.Muted, maxLines = 1)
                    inner()
                }
            },
        )
    }
}
