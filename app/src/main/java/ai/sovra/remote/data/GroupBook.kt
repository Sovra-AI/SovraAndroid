package ai.sovra.remote.data

import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.GROUP_FILTERS
import ai.sovra.remote.protocol.GroupAnswer
import ai.sovra.remote.protocol.GroupDetail
import ai.sovra.remote.protocol.GroupMutateResult
import ai.sovra.remote.protocol.GroupSummary
import ai.sovra.remote.protocol.GroupsOverview
import ai.sovra.remote.protocol.MAX_GROUP_SHARED_FILE_BYTES
import ai.sovra.remote.protocol.MAX_GROUP_UPLOAD_RAW_BYTES
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.PhoneGroupAction
import ai.sovra.remote.protocol.RemoteClient
import ai.sovra.remote.protocol.fail
import ai.sovra.remote.protocol.isGroupInviteLink
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal enum class GroupTab(val label: String) {
    Shared("Shared"),
    People("People"),
    Settings("AI & Settings"),
}

/**
 * In-memory state for Sovra Groups, scoped to the active paired computer.
 * Invite links, short codes, prefilled join links and SAS checks are ephemeral and
 * never persisted or logged.
 */
internal data class GroupsState(
    val open: Boolean = false,
    val overview: GroupsOverview? = null,
    val selectedGroupId: String? = null,
    val detail: GroupDetail? = null,
    val filter: String = "all",
    val tab: GroupTab = GroupTab.Shared,
    val busy: Boolean = false,
    val uploading: Boolean = false,
    val uploadProgress: Float? = null,
    val checking: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    /** One-time invite link kept only in memory; never logged or written to disk. */
    val pendingInviteLink: String? = null,
    val pendingInviteCode: String? = null,
    val pendingInviteExpiresAtMs: Long? = null,
    val pendingInviteWho: String? = null,
    /** Short authentication string shown during a 6-digit code join. */
    val pendingSas: String? = null,
    /** Scanned `sovra://join/…` link waiting for confirmation in the join dialog. */
    val prefilledJoinLink: String? = null,
    val answers: List<GroupAnswer> = emptyList(),
) {
    val totalUnread: Int get() = overview?.groups?.sumOf { it.newCount } ?: 0
    val activeGroup: GroupSummary? get() = overview?.groups?.firstOrNull { it.group == selectedGroupId }
    val canShare: Boolean get() = detail?.canShare ?: activeGroup?.canShare ?: false
    val canManage: Boolean get() = detail?.canManage ?: (activeGroup?.role == "admin")
}

internal class GroupBook(
    private val scope: CoroutineScope,
    private val client: () -> RemoteClient?,
) {
    private val current = MutableStateFlow(GroupsState())
    val state: StateFlow<GroupsState> = current.asStateFlow()
    private var generation = 0

    fun reset() {
        generation++
        current.value = GroupsState()
    }

    fun open(groupId: String? = null, joinLink: String? = null) {
        val safeJoin = joinLink?.trim()?.takeIf(::isGroupInviteLink)
        val before = current.value
        current.value = before.copy(
            open = true,
            selectedGroupId = groupId ?: before.selectedGroupId,
            prefilledJoinLink = safeJoin ?: before.prefilledJoinLink,
            error = null,
            notice = null,
        )
        refresh()
    }

    fun close() {
        val before = current.value
        current.value = before.copy(
            open = false,
            pendingInviteLink = null,
            pendingInviteCode = null,
            pendingInviteExpiresAtMs = null,
            pendingInviteWho = null,
            prefilledJoinLink = null,
            pendingSas = null,
            error = null,
            notice = null,
        )
    }

    fun clearPrefilledJoinLink() {
        current.value = current.value.copy(prefilledJoinLink = null)
    }

    fun dismissInvite() {
        current.value = current.value.copy(
            pendingInviteLink = null,
            pendingInviteCode = null,
            pendingInviteExpiresAtMs = null,
            pendingInviteWho = null,
        )
    }

    fun clearNotice() {
        current.value = current.value.copy(notice = null, error = null)
    }

    fun setTab(tab: GroupTab) {
        if (current.value.tab != tab) {
            current.value = current.value.copy(tab = tab)
        }
    }

    fun back() {
        val before = current.value
        if (before.busy || before.uploading) return
        if (before.selectedGroupId != null) {
            current.value = before.copy(
                selectedGroupId = null,
                detail = null,
                filter = "all",
                tab = GroupTab.Shared,
                pendingInviteLink = null,
                pendingInviteCode = null,
                pendingInviteExpiresAtMs = null,
                pendingInviteWho = null,
                answers = emptyList(),
                error = null,
                notice = null,
                checking = false,
            )
            refreshOverview()
        } else {
            close()
        }
    }

    fun selectGroup(groupId: String) {
        val before = current.value
        if (before.busy || before.uploading) return
        current.value = before.copy(
            selectedGroupId = groupId,
            detail = if (before.detail?.group == groupId) before.detail else null,
            filter = "all",
            tab = GroupTab.Shared,
            pendingInviteLink = null,
            pendingInviteCode = null,
            pendingInviteExpiresAtMs = null,
            pendingInviteWho = null,
            answers = emptyList(),
            error = null,
            notice = null,
            checking = false,
        )
        loadDetail(groupId, filter = "all", before = null)
    }

    fun setFilter(filter: String) {
        val groupId = current.value.selectedGroupId ?: return
        if (filter !in GROUP_FILTERS || current.value.busy) return
        current.value = current.value.copy(filter = filter, error = null)
        loadDetail(groupId, filter = filter, before = null)
    }

    fun refresh() {
        val groupId = current.value.selectedGroupId
        val filter = current.value.filter
        runTask { remote, before ->
            val overviewResult = remote.groupsOverview()
            if (overviewResult is Outcome.Failed) {
                return@runTask before.copy(error = overviewResult.message)
            }
            val overview = (overviewResult as Outcome.Ok).value
            val stillPresent = groupId?.takeIf { id -> overview.groups.any { it.group == id } }
            val cleared = before.copy(overview = overview, checking = false)
            if (stillPresent == null) {
                return@runTask cleared.copy(
                    selectedGroupId = null,
                    detail = null,
                    error = null,
                )
            }
            when (val detailResult = remote.groupDetail(stillPresent, filter = filter)) {
                is Outcome.Failed -> cleared.copy(selectedGroupId = stillPresent, error = detailResult.message)
                is Outcome.Ok -> cleared.copy(selectedGroupId = stillPresent, detail = detailResult.value, error = null)
            }
        }
    }

    fun refreshUnreadSilently() {
        val before = current.value
        if (before.busy || before.uploading) return
        val version = generation
        scope.launch {
            val remote = client() ?: return@launch
            val result = remote.groupsOverview()
            if (version != generation) return@launch
            if (result is Outcome.Ok) {
                current.value = current.value.copy(overview = result.value)
            }
        }
    }

    private fun refreshOverview() {
        runTask { remote, before ->
            when (val result = remote.groupsOverview()) {
                is Outcome.Failed -> before.copy(error = result.message)
                is Outcome.Ok -> before.copy(overview = result.value, checking = false, error = null)
            }
        }
    }

    private fun loadDetail(groupId: String, filter: String, before: Int?) {
        runTask { remote, state ->
            when (val result = remote.groupDetail(groupId, filter = filter, before = before)) {
                is Outcome.Failed -> state.copy(error = result.message)
                is Outcome.Ok -> {
                    val incoming = result.value
                    val merged = if (before != null && state.detail?.group == groupId && state.detail.filter == filter) {
                        val combined = (state.detail.items + incoming.items)
                            .distinctBy { it.id }
                            .sortedByDescending { it.sharedAtMs }
                        incoming.copy(items = combined)
                    } else incoming
                    state.copy(detail = merged, checking = false, error = null)
                }
            }
        }
    }

    fun loadMore() {
        val page = current.value
        val groupId = page.selectedGroupId ?: return
        val before = page.detail?.before ?: return
        if (page.busy) return
        loadDetail(groupId, page.filter, before)
    }

    fun createGroup(name: String, yourName: String, computerName: String) {
        mutate(
            action = PhoneGroupAction.Create(name, yourName, computerName),
            onSuccess = { state, result ->
                state.copy(selectedGroupId = result.group ?: state.selectedGroupId)
            },
            refreshAfter = true,
        )
    }

    fun joinByLink(link: String, computerName: String) {
        mutate(
            action = PhoneGroupAction.JoinLink(link.trim(), computerName),
            onSuccess = { state, result ->
                state.copy(
                    prefilledJoinLink = null,
                    selectedGroupId = result.group ?: state.selectedGroupId,
                    pendingSas = result.sas,
                )
            },
            refreshAfter = true,
        )
    }

    fun joinByCode(code: String, computerName: String) {
        mutate(
            action = PhoneGroupAction.JoinCode(code, computerName),
            onSuccess = { state, result ->
                state.copy(
                    selectedGroupId = result.group ?: state.selectedGroupId,
                    pendingSas = result.sas,
                )
            },
            refreshAfter = false,
        )
    }

    fun confirmSas(matches: Boolean) {
        mutate(
            action = PhoneGroupAction.ConfirmSas(matches),
            onSuccess = { state, result ->
                state.copy(
                    pendingSas = null,
                    selectedGroupId = if (matches) result.group ?: state.selectedGroupId else state.selectedGroupId,
                )
            },
            refreshAfter = matches,
        )
    }

    fun createInvite(
        group: String?,
        kind: String,
        name: String? = null,
        role: String? = null,
        shortCode: Boolean = false,
    ) {
        val who = if (kind == "own_device") "Your other computer" else name?.trim()
        mutate(
            action = PhoneGroupAction.CreateInvite(group, kind, name, role, shortCode),
            onSuccess = { state, result ->
                val safeLink = result.inviteLink?.takeIf(::isGroupInviteLink)
                state.copy(
                    pendingInviteLink = safeLink,
                    pendingInviteCode = result.shortCode,
                    pendingInviteExpiresAtMs = result.expiresAtMs,
                    pendingInviteWho = who,
                )
            },
            refreshAfter = true,
        )
    }

    fun cancelInvite(group: String, inviteId: String) {
        mutate(
            action = PhoneGroupAction.CancelInvite(group, inviteId),
            refreshAfter = true,
        )
    }

    fun shareNote(
        group: String,
        text: String,
        about: List<String> = emptyList(),
        with: String? = null,
        department: String? = null,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        mutate(
            action = PhoneGroupAction.ShareNote(group, text, about, with, department),
            refreshAfter = current.value.selectedGroupId == group,
            onResult = onResult,
        )
    }

    fun shareChatMessage(
        group: String,
        chat: String,
        message: String,
        with: String? = null,
        department: String? = null,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        mutate(
            action = PhoneGroupAction.ShareChatMessage(group, chat, message, with, department),
            refreshAfter = current.value.selectedGroupId == group,
            onResult = onResult,
        )
    }

    /**
     * Upload a file in chunks of at most 135 KiB raw (180 KiB base64) so every JSON envelope
     * stays comfortably under `MAX_REQUEST_BYTES` (256 KiB). Never replays a failed chunk.
     */
    suspend fun uploadFile(
        group: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        caption: String = "",
        with: String? = null,
        department: String? = null,
    ): Boolean {
        val page = current.value
        if (page.busy || page.uploading) return false
        if (bytes.isEmpty()) {
            current.value = page.copy(error = "That file is empty.")
            return false
        }
        if (bytes.size.toLong() > MAX_GROUP_SHARED_FILE_BYTES) {
            current.value = page.copy(error = "Choose a file under 256 MB.")
            return false
        }
        val remote = client()
        if (remote == null) {
            current.value = page.copy(error = "Reconnect to your computer and try again.")
            return false
        }
        val version = generation
        val uploadId = UUID.randomUUID().toString()
        val totalBytes = bytes.size.toLong()
        val chunkCount = ((bytes.size + MAX_GROUP_UPLOAD_RAW_BYTES - 1) / MAX_GROUP_UPLOAD_RAW_BYTES)
        val encoder = Base64.getEncoder()
        current.value = page.copy(uploading = true, uploadProgress = 0f, error = null, notice = null, checking = false)
        var lastMessage: String? = null
        for (index in 0 until chunkCount) {
            val start = index * MAX_GROUP_UPLOAD_RAW_BYTES
            val end = minOf(bytes.size, start + MAX_GROUP_UPLOAD_RAW_BYTES)
            val slice = bytes.copyOfRange(start, end)
            val encoded = encoder.encodeToString(slice)
            val isFinal = index == chunkCount - 1
            val action = PhoneGroupAction.UploadFileChunk(
                group = group,
                uploadId = uploadId,
                fileName = fileName,
                mimeType = mimeType.ifBlank { "application/octet-stream" },
                totalBytes = totalBytes,
                chunkIndex = index,
                dataBase64 = encoded,
                finalChunk = isFinal,
                caption = if (isFinal) caption else "",
                with = with,
                department = department,
            )
            when (val result = remote.groupMutate(action)) {
                is Outcome.Failed -> {
                    if (version == generation) {
                        current.value = current.value.applyMutationFailure(result)
                            .copy(uploading = false, uploadProgress = null)
                    }
                    return false
                }
                is Outcome.Ok -> {
                    if (!result.value.ok) {
                        if (version == generation) {
                            current.value = current.value.copy(
                                uploading = false,
                                uploadProgress = null,
                                error = result.value.message,
                            )
                        }
                        return false
                    }
                    lastMessage = result.value.message
                    if (version == generation) {
                        current.value = current.value.copy(uploadProgress = (index + 1).toFloat() / chunkCount)
                    }
                }
            }
        }
        if (version == generation) {
            current.value = current.value.copy(
                uploading = false,
                uploadProgress = null,
                notice = lastMessage ?: "Shared $fileName.",
                error = null,
            )
            if (current.value.selectedGroupId == group) {
                loadDetail(group, current.value.filter, before = null)
            }
        }
        return true
    }

    suspend fun downloadFile(group: String, op: String): Outcome<Pair<String, ByteArray>> {
        val remote = client() ?: return fail(ErrorCode.Unreachable, "Reconnect to your computer and try again.")
        return remote.downloadGroupFile(group, op)
    }

    fun agree(detailId: String) {
        val groupId = current.value.selectedGroupId ?: return
        mutate(PhoneGroupAction.Agree(groupId, detailId), refreshAfter = true)
    }

    fun correct(detailIds: List<String>, text: String) {
        val groupId = current.value.selectedGroupId ?: return
        mutate(PhoneGroupAction.Correct(groupId, detailIds, text), refreshAfter = true)
    }

    fun withdraw(detailId: String) {
        val groupId = current.value.selectedGroupId ?: return
        mutate(PhoneGroupAction.Withdraw(groupId, detailId), refreshAfter = true)
    }

    fun erase(detailId: String) {
        val groupId = current.value.selectedGroupId ?: return
        mutate(PhoneGroupAction.Erase(groupId, detailId), refreshAfter = true)
    }

    fun saveItemLocally(op: String) {
        val groupId = current.value.selectedGroupId ?: return
        mutate(PhoneGroupAction.SaveItemLocally(groupId, op), refreshAfter = true)
    }

    fun changeRole(person: String, role: String) {
        val groupId = current.value.selectedGroupId ?: return
        mutate(PhoneGroupAction.ChangeRole(groupId, person, role), refreshAfter = true)
    }

    fun setCircle(slug: String, name: String, members: List<String>) {
        val groupId = current.value.selectedGroupId ?: return
        mutate(PhoneGroupAction.SetCircle(groupId, slug, name, members), refreshAfter = true)
    }

    fun removeMember(person: String? = null, device: String? = null) {
        val groupId = current.value.selectedGroupId ?: return
        mutate(
            action = PhoneGroupAction.RemoveMember(groupId, person, device),
            refreshAfter = true,
        )
    }

    fun setAiToggles(
        answerQuestions: Boolean? = null,
        askGroup: Boolean? = null,
        lendAi: Boolean? = null,
        borrowAi: Boolean? = null,
        helpTrain: Boolean? = null,
    ) {
        val groupId = current.value.selectedGroupId ?: return
        mutate(
            action = PhoneGroupAction.SetAiToggles(
                group = groupId,
                answerQuestions = answerQuestions,
                askGroup = askGroup,
                lendAi = lendAi,
                borrowAi = borrowAi,
                helpTrain = helpTrain,
            ),
            refreshAfter = true,
        )
    }

    fun askGroup(question: String) {
        val groupId = current.value.selectedGroupId ?: return
        mutate(
            action = PhoneGroupAction.AskGroup(groupId, question),
            onSuccess = { state, result ->
                state.copy(answers = result.answers)
            },
            refreshAfter = false,
        )
    }

    fun markSeen(groupId: String) {
        mutate(PhoneGroupAction.MarkSeen(groupId), refreshAfter = true)
    }

    private fun mutate(
        action: PhoneGroupAction,
        onSuccess: (GroupsState, GroupMutateResult) -> GroupsState = { state, _ -> state },
        refreshAfter: Boolean,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val before = current.value
        if (before.busy || before.uploading) {
            onResult?.invoke(false, "Please wait for the current group update to finish.")
            return
        }
        val version = generation
        current.value = before.copy(busy = true, error = null, notice = null, checking = false)
        scope.launch {
            if (version != generation) return@launch
            val remote = client()
            if (remote == null) {
                val message = "Reconnect to your computer and try again."
                if (version == generation) {
                    current.value = before.copy(busy = false, error = message)
                    onResult?.invoke(false, message)
                }
                return@launch
            }
            when (val result = remote.groupMutate(action)) {
                is Outcome.Failed -> {
                    if (version == generation) {
                        current.value = before.applyMutationFailure(result).copy(busy = false)
                        onResult?.invoke(false, current.value.error)
                    }
                }
                is Outcome.Ok -> {
                    if (version != generation) return@launch
                    val reply = result.value
                    if (!reply.ok) {
                        current.value = before.copy(busy = false, error = reply.message)
                        onResult?.invoke(false, reply.message)
                        return@launch
                    }
                    var updated = onSuccess(
                        before.copy(busy = false, notice = reply.message, error = null, checking = false),
                        reply,
                    )
                    if (refreshAfter) {
                        val overviewResult = remote.groupsOverview()
                        if (version != generation) return@launch
                        if (overviewResult is Outcome.Ok) {
                            updated = updated.copy(overview = overviewResult.value)
                        }
                        val targetGroup = updated.selectedGroupId
                        if (targetGroup != null) {
                            val overviewGroups = updated.overview?.groups
                            val exists = overviewGroups == null || overviewGroups.any { it.group == targetGroup }
                            if (exists) {
                                val detailResult = remote.groupDetail(targetGroup, filter = updated.filter)
                                if (version != generation) return@launch
                                if (detailResult is Outcome.Ok) {
                                    updated = updated.copy(detail = detailResult.value)
                                }
                            } else {
                                updated = updated.copy(selectedGroupId = null, detail = null)
                            }
                        }
                    }
                    if (version == generation) {
                        current.value = updated
                        onResult?.invoke(true, reply.message)
                    }
                }
            }
        }
    }

    private fun GroupsState.applyMutationFailure(failure: Outcome.Failed): GroupsState = when (failure.code) {
        ErrorCode.OutcomeUnknown -> copy(
            checking = true,
            error = "Your computer may have already applied this. Refresh to check before trying again.",
        )
        ErrorCode.StaleObservation -> copy(
            checking = true,
            error = failure.message.ifBlank { "This group changed on your computer. Refresh to check before trying again." },
        )
        else -> copy(error = failure.message)
    }

    private fun runTask(task: suspend (RemoteClient, GroupsState) -> GroupsState) {
        val before = current.value
        if (before.busy) return
        val version = generation
        current.value = before.copy(busy = true, error = null)
        scope.launch {
            if (version != generation) return@launch
            val remote = client()
            val result = if (remote == null) {
                before.copy(busy = false, error = "Reconnect to your computer and try again.")
            } else {
                task(remote, before.copy(busy = false, error = null))
            }
            if (version == generation) current.value = result
        }
    }
}
