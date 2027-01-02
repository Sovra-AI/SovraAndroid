/*
 * In-memory state holder for native Connections, owned by `RemoteStore` so state survives
 * rotation, folding, reconnects, and tab switches. Never replays mutations automatically
 * on unknown outcomes; refreshes state instead so the user can review before retrying.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.ConnectionChange
import ai.sovra.remote.protocol.ConnectionDetail
import ai.sovra.remote.protocol.ConnectionDetailPayload
import ai.sovra.remote.protocol.ConnectionsHome
import ai.sovra.remote.protocol.ConnectionsSearchResult
import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.RemoteClient
import ai.sovra.remote.protocol.isUnsupportedConnectionsError
import ai.sovra.remote.protocol.validateConnectionSearchQuery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class McpPauseConfirmation(
    val id: String,
    val name: String,
    val workflowNames: List<String>,
)

internal data class ConnectionsState(
    val home: ConnectionsHome? = null,
    val searchResults: ConnectionsSearchResult? = null,
    val query: String = "",
    val selectedKind: String? = null,
    val detail: ConnectionDetail? = null,
    val loading: Boolean = false,
    val searching: Boolean = false,
    val detailLoading: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    val pendingAction: String? = null,
    val outcomeUnknown: Boolean = false,
    val unsupported: Boolean = false,
    val confirmPauseMcp: McpPauseConfirmation? = null,
    val expandedMcpIds: Set<String> = emptySet(),
) {
    val isBusy: Boolean get() = pendingAction != null
    val needsYouCount: Int get() = home?.summary?.needsYou ?: 0
}

internal class ConnectionsBook(
    private val scope: CoroutineScope,
    private val searchDebounceMs: Long = 200L,
    private val client: () -> RemoteClient?,
) {
    private val current = MutableStateFlow(ConnectionsState())
    val state: StateFlow<ConnectionsState> = current.asStateFlow()

    private var generation = 0
    private var homeSeq = 0
    private var searchSeq = 0
    private var detailSeq = 0
    private var searchJob: Job? = null

    fun reset() {
        searchJob?.cancel()
        searchJob = null
        generation++
        homeSeq++
        searchSeq++
        detailSeq++
        current.value = ConnectionsState()
    }

    fun open() {
        val state = current.value
        if (state.unsupported) return
        current.value = state.copy(error = null, notice = null)
        refresh(clearUnknown = false)
    }

    fun refresh(clearUnknown: Boolean = true) {
        val before = current.value
        if (before.unsupported || before.isBusy) return
        val version = generation
        val seq = ++homeSeq
        val activeQuery = before.query.trim()
        val activeKind = before.selectedKind
        current.value = before.copy(
            loading = true,
            detailLoading = activeKind != null,
            error = if (clearUnknown) null else before.error,
        )
        scope.launch {
            val remote = client()
            if (version != generation || seq != homeSeq) return@launch
            if (remote == null) {
                current.value = current.value.copy(
                    loading = false,
                    detailLoading = false,
                    error = "Reconnect to your computer to view your connections.",
                )
                return@launch
            }
            when (val result = remote.connections()) {
                is Outcome.Failed -> {
                    if (version != generation || seq != homeSeq) return@launch
                    val unsupported = isUnsupportedConnectionsError(result, isHomeRead = true)
                    current.value = current.value.copy(
                        loading = false,
                        detailLoading = false,
                        unsupported = unsupported,
                        error = if (unsupported) null else result.message,
                    )
                    return@launch
                }
                is Outcome.Ok -> {
                    if (version != generation || seq != homeSeq) return@launch
                    current.value = current.value.copy(
                        home = result.value,
                        loading = false,
                        unsupported = false,
                        outcomeUnknown = if (clearUnknown) false else current.value.outcomeUnknown,
                    )
                }
            }
            if (activeQuery.isNotEmpty() && current.value.query.trim() == activeQuery) {
                loadSearch(version, activeQuery, ++searchSeq)
            }
            if (activeKind != null && current.value.selectedKind == activeKind) {
                loadDetail(version, activeKind, ++detailSeq)
            }
        }
    }

    fun refreshSummarySilently() {
        val before = current.value
        if (before.unsupported || before.loading || before.isBusy) return
        val version = generation
        scope.launch {
            val remote = client() ?: return@launch
            when (val result = remote.connections()) {
                is Outcome.Ok -> if (version == generation) {
                    current.value = current.value.copy(home = result.value, unsupported = false)
                }
                is Outcome.Failed -> if (version == generation && isUnsupportedConnectionsError(result, isHomeRead = true)) {
                    current.value = current.value.copy(unsupported = true)
                }
            }
        }
    }

    fun updateQuery(newQuery: String) {
        searchJob?.cancel()
        searchJob = null
        val before = current.value
        if (before.unsupported) return
        val trimmed = newQuery.trim()
        if (trimmed.isEmpty()) {
            searchSeq++
            current.value = before.copy(
                query = newQuery,
                searchResults = null,
                searching = false,
                error = null,
            )
            if (before.home == null && !before.loading) refresh(clearUnknown = false)
            return
        }
        val problem = validateConnectionSearchQuery(newQuery)
        if (problem != null) {
            searchSeq++
            current.value = before.copy(query = newQuery, searchResults = null, searching = false, error = problem)
            return
        }
        val version = generation
        val seq = ++searchSeq
        current.value = before.copy(
            query = newQuery,
            searchResults = before.searchResults?.takeIf { it.query == trimmed },
            searching = true,
            error = null,
        )
        searchJob = scope.launch {
            if (searchDebounceMs > 0L) delay(searchDebounceMs)
            loadSearch(version, trimmed, seq)
        }
    }

    fun runSearchNow() {
        val trimmed = current.value.query.trim()
        if (trimmed.isEmpty() || current.value.unsupported) return
        val problem = validateConnectionSearchQuery(current.value.query)
        if (problem != null) {
            current.value = current.value.copy(searching = false, error = problem)
            return
        }
        searchJob?.cancel()
        searchJob = null
        val version = generation
        val seq = ++searchSeq
        current.value = current.value.copy(searching = true, error = null)
        searchJob = scope.launch { loadSearch(version, trimmed, seq) }
    }

    fun clearSearch() = updateQuery("")

    fun selectConnection(kind: String) {
        val before = current.value
        if (before.unsupported) return
        val version = generation
        val seq = ++detailSeq
        current.value = before.copy(
            selectedKind = kind,
            detail = before.detail?.takeIf { it.kind == kind },
            detailLoading = true,
            confirmPauseMcp = null,
            error = null,
            notice = null,
        )
        scope.launch { loadDetail(version, kind, seq) }
    }

    fun backToList() {
        detailSeq++
        current.value = current.value.copy(
            selectedKind = null,
            detail = null,
            detailLoading = false,
            confirmPauseMcp = null,
            error = null,
        )
    }

    fun toggleMcpToolsExpanded(id: String) {
        val expanded = current.value.expandedMcpIds
        val next = if (id in expanded) expanded - id else expanded + id
        current.value = current.value.copy(expandedMcpIds = next)
    }

    fun dismissNotice() {
        current.value = current.value.copy(notice = null, error = null)
    }

    fun dismissPauseConfirmation() {
        current.value = current.value.copy(confirmPauseMcp = null)
    }

    fun checkLinks() {
        applyChange(ConnectionChange.CheckLinks, label = "Checking links…")
    }

    fun reconnectChannel(channel: String) {
        val detail = current.value.detail?.detail
        val allowed = when (detail) {
            is ConnectionDetailPayload.WhatsApp -> channel == "whatsapp" && detail.canReconnect
            is ConnectionDetailPayload.Telegram -> channel == "telegram" && detail.canReconnect
            else -> false
        }
        if (!allowed) return
        val name = if (channel == "whatsapp") "WhatsApp" else "Telegram"
        applyChange(ConnectionChange.ReconnectChannel(channel), label = "Reconnecting $name…")
    }

    fun setWhatsAppSetting(setting: String, on: Boolean) {
        val detail = current.value.detail?.detail as? ConnectionDetailPayload.WhatsApp ?: return
        if (!detail.canToggleSettings) return
        applyChange(ConnectionChange.SetWhatsAppSetting(setting, on), label = "Updating WhatsApp…")
    }

    fun setTelegramSetting(setting: String, on: Boolean) {
        val detail = current.value.detail?.detail as? ConnectionDetailPayload.Telegram ?: return
        if (!detail.canToggleSettings) return
        applyChange(ConnectionChange.SetTelegramSetting(setting, on), label = "Updating Telegram…")
    }

    fun setGoogleService(service: String, on: Boolean) {
        val detail = current.value.detail?.detail as? ConnectionDetailPayload.Google ?: return
        val row = detail.services.firstOrNull { it.id == service } ?: return
        if (!row.canToggle) return
        applyChange(ConnectionChange.SetGoogleService(service, on), label = "Updating ${row.label}…")
    }

    fun setMicrosoftService(service: String, on: Boolean) {
        val detail = current.value.detail?.detail as? ConnectionDetailPayload.Microsoft ?: return
        val row = detail.services.firstOrNull { it.id == service } ?: return
        if (!row.canToggle) return
        applyChange(ConnectionChange.SetMicrosoftService(service, on), label = "Updating ${row.label}…")
    }

    fun setNotebookLmPaused(paused: Boolean) {
        val detail = current.value.detail?.detail as? ConnectionDetailPayload.NotebookLmDetail ?: return
        if (!detail.canTogglePause) return
        val label = if (paused) "Pausing NotebookLM…" else "Resuming NotebookLM…"
        applyChange(ConnectionChange.SetNotebookLmPaused(paused), label = label)
    }

    fun checkStoragePlace(id: String) {
        val detail = current.value.detail?.detail as? ConnectionDetailPayload.Storage ?: return
        val place = detail.places.firstOrNull { it.id == id } ?: return
        if (!place.canCheck) return
        applyChange(ConnectionChange.CheckStoragePlace(id), label = "Checking ${place.name}…")
    }

    fun requestSetMcpEnabled(id: String, enabled: Boolean) {
        when (val payload = current.value.detail?.detail) {
            is ConnectionDetailPayload.Mcp -> {
                val service = payload.services.firstOrNull { it.id == id } ?: return
                if (!service.canToggle) return
                if (!enabled && service.usedByActiveWorkflows.isNotEmpty()) {
                    current.value = current.value.copy(
                        confirmPauseMcp = McpPauseConfirmation(
                            id = service.id,
                            name = service.name,
                            workflowNames = service.usedByActiveWorkflows,
                        ),
                    )
                    return
                }
                val verb = if (enabled) "Resuming" else "Pausing"
                applyChange(ConnectionChange.SetMcpEnabled(id, enabled), label = "$verb ${service.name}…")
            }
            is ConnectionDetailPayload.Storage -> {
                val db = payload.localDatabases.firstOrNull { it.id == id } ?: return
                if (!db.canToggle) return
                val verb = if (enabled) "Resuming" else "Pausing"
                applyChange(ConnectionChange.SetMcpEnabled(id, enabled), label = "$verb ${db.name}…")
            }
            else -> return
        }
    }

    fun confirmPauseMcp() {
        val pending = current.value.confirmPauseMcp ?: return
        current.value = current.value.copy(confirmPauseMcp = null)
        applyChange(ConnectionChange.SetMcpEnabled(pending.id, enabled = false), label = "Pausing ${pending.name}…")
    }

    fun reconnectMcp(id: String) {
        val payload = current.value.detail?.detail as? ConnectionDetailPayload.Mcp ?: return
        val service = payload.services.firstOrNull { it.id == id } ?: return
        if (!service.canReconnect) return
        applyChange(ConnectionChange.ReconnectMcp(id), label = "Reconnecting ${service.name}…")
    }

    fun setMcpToolEnabled(id: String, tool: String, enabled: Boolean) {
        val payload = current.value.detail?.detail as? ConnectionDetailPayload.Mcp ?: return
        val service = payload.services.firstOrNull { it.id == id } ?: return
        if (!service.canToggle) return
        val toolRow = service.tools.firstOrNull { it.name == tool } ?: return
        applyChange(
            ConnectionChange.SetMcpToolEnabled(id, tool, enabled),
            label = "Updating ${toolRow.title.ifBlank { toolRow.name }}…",
        )
    }

    private suspend fun loadSearch(version: Int, query: String, seq: Int) {
        val remote = client()
        if (version != generation || seq != searchSeq) return
        if (remote == null) {
            current.value = current.value.copy(
                searching = false,
                error = "Reconnect to your computer to search connections.",
            )
            return
        }
        when (val result = remote.connectionsSearch(query)) {
            is Outcome.Failed -> {
                if (version != generation || seq != searchSeq) return
                val unsupported = isUnsupportedConnectionsError(result)
                current.value = current.value.copy(
                    searching = false,
                    unsupported = unsupported || current.value.unsupported,
                    error = if (unsupported) null else result.message,
                )
            }
            is Outcome.Ok -> {
                if (version != generation || seq != searchSeq) return
                current.value = current.value.copy(
                    searchResults = result.value,
                    searching = false,
                    error = null,
                )
            }
        }
    }

    private suspend fun loadDetail(version: Int, kind: String, seq: Int) {
        val remote = client()
        if (version != generation || seq != detailSeq) return
        if (remote == null) {
            current.value = current.value.copy(
                detailLoading = false,
                error = "Reconnect to your computer to view this connection.",
            )
            return
        }
        when (val result = remote.connectionDetail(kind)) {
            is Outcome.Failed -> {
                if (version != generation || seq != detailSeq) return
                val unsupported = isUnsupportedConnectionsError(result)
                current.value = current.value.copy(
                    detailLoading = false,
                    unsupported = unsupported || current.value.unsupported,
                    error = if (unsupported) null else result.message,
                )
            }
            is Outcome.Ok -> {
                if (version != generation || seq != detailSeq) return
                current.value = current.value.copy(
                    detail = result.value,
                    detailLoading = false,
                )
            }
        }
    }

    /**
     * Dispatches one safe connection change. Never replays automatically: if the reply is lost
     * (`OutcomeUnknown`, `Unreachable`, `StaleSession`), marks `outcomeUnknown = true` and runs
     * read-only refreshes so the person sees the live state before trying again.
     */
    private fun applyChange(change: ConnectionChange, label: String) {
        val before = current.value
        if (before.unsupported || before.isBusy) return
        val version = generation
        current.value = before.copy(
            pendingAction = label,
            error = null,
            notice = null,
            outcomeUnknown = false,
        )
        scope.launch {
            if (version != generation) return@launch
            val remote = client()
            if (remote == null) {
                current.value = current.value.copy(
                    pendingAction = null,
                    error = "Reconnect to your computer and try again.",
                )
                return@launch
            }
            when (val result = remote.connectionChange(change)) {
                is Outcome.Failed -> {
                    if (version != generation) return@launch
                    val uncertain = result.code == ErrorCode.OutcomeUnknown ||
                        result.code == ErrorCode.Unreachable ||
                        result.code == ErrorCode.StaleSession
                    val unsupported = isUnsupportedConnectionsError(result)
                    current.value = current.value.copy(
                        pendingAction = null,
                        unsupported = unsupported || current.value.unsupported,
                        outcomeUnknown = uncertain,
                        loading = if (uncertain && !unsupported) true else current.value.loading,
                        detailLoading = if (uncertain && !unsupported && current.value.selectedKind != null) true else current.value.detailLoading,
                        error = when {
                            unsupported -> null
                            uncertain -> "The connection dropped before your computer confirmed this change. Sovra refreshed your connections so you can check before trying again."
                            else -> result.message
                        },
                    )
                    if (uncertain && !unsupported) {
                        refreshAfterChange(version)
                    }
                }
                is Outcome.Ok -> {
                    if (version != generation) return@launch
                    val reply = result.value
                    current.value = current.value.copy(
                        pendingAction = null,
                        loading = true,
                        detailLoading = current.value.selectedKind != null,
                        notice = if (reply.ok) reply.message else null,
                        error = if (reply.ok) null else reply.message,
                        outcomeUnknown = false,
                    )
                    refreshAfterChange(version)
                }
            }
        }
    }

    private suspend fun refreshAfterChange(version: Int) {
        val remote = client() ?: run {
            if (version == generation) {
                current.value = current.value.copy(loading = false, detailLoading = false)
            }
            return
        }
        if (version != generation) return
        val homeRes = remote.connections()
        if (version != generation) return
        current.value = current.value.copy(
            home = if (homeRes is Outcome.Ok) homeRes.value else current.value.home,
            loading = false,
        )
        val activeQuery = current.value.query.trim()
        if (activeQuery.isNotEmpty()) {
            loadSearch(version, activeQuery, ++searchSeq)
        }
        val activeKind = current.value.selectedKind
        if (activeKind != null) {
            loadDetail(version, activeKind, ++detailSeq)
        } else {
            current.value = current.value.copy(detailLoading = false)
        }
    }
}
