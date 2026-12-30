package ai.sovra.remote.data

import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.Meeting
import ai.sovra.remote.protocol.MeetingDraft
import ai.sovra.remote.protocol.MeetingList
import ai.sovra.remote.protocol.MeetingProject
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.RemoteClient
import ai.sovra.remote.protocol.meetingActions
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** @property open More shows the notebook. A project's own page shows its meetings by itself, whether this is set or not. */
internal data class NotebookState(
    val open: Boolean = false,
    val projects: List<MeetingProject> = emptyList(),
    val projectName: String? = null,
    val list: MeetingList? = null,
    val draft: MeetingDraft? = null,
    val saved: Meeting? = null,
    val newer: Meeting? = null,
    val checking: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val confirmation: String? = null,
) {
    val dirty get() = draft != null && (
        draft.title != saved?.summary?.title.orEmpty() || draft.notes != saved?.notes.orEmpty()
    )
    val preview get() = draft?.let { meetingActions(it.notes, saved?.cards.orEmpty()) }.orEmpty()

    /** Every word is saved, but the cards the person asked for were not added. */
    private val cardsMissing get() = error != null && draft?.addActions == true && preview.isNotEmpty()

    /** It holds words, or a save that failed or that nobody confirmed, that only this phone knows of. */
    val unsaved get() = draft != null && (dirty || checking || newer != null || cardsMissing)
    val canSave get() = draft != null && !busy && !checking && newer == null && draft.problem() == null &&
        (dirty || draft.addActions && preview.isNotEmpty())
}

/** In-memory and scoped to this paired computer. Survives rotation, tab changes and reconnects.
 * Only a confirmed save replaces the draft. A newer version must be reviewed by the person. */
internal class MeetingNotebook(private val scope: CoroutineScope, private val client: () -> RemoteClient?) {
    private val current = MutableStateFlow(NotebookState())
    val state = current.asStateFlow()
    private var generation = 0
    private var targetProject: String? = null

    fun reset() {
        generation++
        targetProject = null
        current.value = NotebookState()
    }

    /**
     * Closes the notebook and drops nothing: words that are not saved stay in it, and so does a
     * meeting the computer has not answered about, as the answer may be that its cards were not
     * added. [open] shows them again.
     */
    fun putAway() {
        val page = current.value
        if (page.draft != null && (page.busy || page.unsaved)) current.value = page.copy(open = false) else reset()
    }

    private fun load(action: suspend (RemoteClient, NotebookState) -> NotebookState) {
        val before = current.value
        if (before.busy) return
        val version = generation
        current.value = before.copy(busy = true, error = null, confirmation = null)
        scope.launch {
            if (version != generation) return@launch
            val remote = client()
            val result = if (remote == null) before.copy(error = "Reconnect to your computer and try again.")
            else action(remote, before.copy(error = null, confirmation = null))
            // It may have been put away or opened again since: an answer changes neither.
            if (version == generation) current.value = result.copy(open = current.value.open)
        }
    }

    /** Opens it in More: at what was kept when it was put away, or else at the projects. */
    fun open() {
        val page = current.value
        if (page.draft != null && (page.busy || page.unsaved)) {
            current.value = page.copy(open = true)
            return
        }
        if (page.busy) {
            if (page.open) return
            generation++
        }
        targetProject = null
        current.value = NotebookState(open = true)
        refresh()
    }

    /**
     * One project's meetings for its own page, which shows them itself: More no longer does.
     * Does not require the projects directory to be preloaded, and leaves a draft alone.
     */
    fun openProject(id: String, name: String) {
        val page = current.value
        if (page.draft != null) return
        if (page.list?.project == id) {
            if (page.open) current.value = page.copy(open = false)
            if (page.busy) return
            targetProject = id
            if (page.error != null) refreshProject(id)
            return
        }
        if (page.busy) generation++
        targetProject = id
        current.value = NotebookState(projects = page.projects, projectName = name)
        refreshProject(id)
    }

    private fun refreshProject(project: String) {
        load { remote, before ->
            when (val result = remote.meetings(project)) {
                is Outcome.Failed -> before.copy(error = result.message)
                is Outcome.Ok -> before.copy(list = result.value, projectName = result.value.name)
            }
        }
    }

    fun refresh() {
        val page = current.value
        val projectId = page.list?.project ?: targetProject
        if (page.draft != null) check()
        else if (projectId != null) refreshProject(projectId)
        else load { remote, before ->
            when (val result = remote.meetingProjects()) {
                is Outcome.Failed -> before.copy(error = result.message)
                is Outcome.Ok -> before.copy(projects = result.value)
            }
        }
    }

    fun choose(project: String) {
        if (current.value.draft != null || current.value.projects.none { it.id == project }) return
        targetProject = project
        refreshProject(project)
    }

    fun create() {
        val page = current.value
        if (page.busy || page.draft != null || page.list == null) return
        current.value = page.copy(draft = MeetingDraft(page.list.project, UUID.randomUUID().toString(), 0, "", ""), error = null)
    }

    fun read(id: String) {
        val page = current.value
        if (page.draft != null || page.list == null || page.list.meetings.none { it.id == id }) return
        load { remote, before ->
            when (val result = remote.meeting(page.list.project, id)) {
                is Outcome.Failed -> before.copy(error = result.message)
                is Outcome.Ok -> before.show(result.value)
            }
        }
    }

    private fun NotebookState.show(meeting: Meeting): NotebookState {
        val project = checkNotNull(list)
        val summary = meeting.summary
        val entries = (project.meetings.filterNot { it.id == summary.id } + summary).sortedByDescending { it.updated }
        return copy(
            list = project.copy(meetings = entries),
            draft = MeetingDraft(project.project, summary.id, summary.revision, summary.title, meeting.notes, draft?.addActions ?: meetingActions(meeting.notes, meeting.cards).isEmpty()),
            saved = meeting, checking = false, error = null, confirmation = null, newer = null,
        )
    }

    fun edit(title: String? = null, notes: String? = null, addActions: Boolean? = null) {
        val page = current.value
        val draft = page.draft ?: return
        if (page.busy || page.newer != null) return
        current.value = page.copy(
            draft = draft.copy(title = title ?: draft.title, notes = notes ?: draft.notes, addActions = addActions ?: draft.addActions),
            confirmation = null, error = if (page.checking) page.error else null,
        )
    }

    fun save() {
        if (!current.value.canSave) return
        load { remote, before ->
            val draft = checkNotNull(before.draft)
            when (val result = remote.saveMeeting(draft)) {
                is Outcome.Ok -> before.show(result.value).copy(confirmation = when (val added = result.value.added) {
                    0 -> "Meeting saved."
                    1 -> "Saved and added 1 card to the board."
                    else -> "Saved and added $added cards to the board."
                })
                is Outcome.Failed -> when (result.code) {
                    ErrorCode.StaleObservation -> before.compare(remote, draft)
                    ErrorCode.OutcomeUnknown -> before.copy(checking = true, error = "Your computer may have saved this. Check before trying again.")
                    else -> before.copy(error = result.message)
                }
            }
        }
    }

    /** Read-only recovery. Even after an unknown outcome this never issues another save. */
    fun check() {
        load { remote, before ->
            val draft = checkNotNull(before.draft)
            when (val result = remote.meetings(draft.project)) {
                is Outcome.Failed -> before.copy(error = result.message)
                is Outcome.Ok -> {
                    val page = before.copy(list = result.value)
                    val row = result.value.meetings.singleOrNull { it.id == draft.id }
                    when {
                        row != null -> page.compare(remote, draft)
                        draft.revision == 0L -> page.copy(checking = false, confirmation = "These notes aren’t on your computer yet. Save when ready.")
                        else -> page.copy(checking = true, error = "This meeting is no longer available. Your draft is still here.")
                    }
                }
            }
        }
    }

    private suspend fun NotebookState.compare(remote: RemoteClient, local: MeetingDraft): NotebookState =
        when (val result = remote.meeting(local.project, local.id)) {
            is Outcome.Failed -> copy(checking = true, error = result.message)
            is Outcome.Ok -> {
                val actual = result.value
                when {
                    actual.summary.revision == local.revision && dirty -> copy(
                        checking = false, saved = actual, confirmation = "You still have unsaved changes.",
                    )
                    !dirty || actual.summary.title == local.title.trim() && actual.notes == local.notes ->
                        show(actual).copy(confirmation = "Showing the latest saved meeting.")
                    else -> copy(newer = actual, checking = false)
                }
            }
        }

    fun resolve(keepDraft: Boolean) {
        val page = current.value
        val latest = page.newer ?: return
        val draft = page.draft ?: return
        val updated = page.show(latest)
        current.value = if (keepDraft) updated.copy(
            draft = draft.copy(revision = latest.summary.revision),
            confirmation = "Review your draft. Saving will replace the notes on your computer.",
        ) else updated
    }

    /** One step back. It drops the draft, so whoever calls it asks first. */
    fun back() {
        val page = current.value
        if (page.busy) return
        when {
            page.draft != null -> current.value = NotebookState(page.open, page.projects, page.projectName, page.list)
            page.list != null -> {
                targetProject = null
                current.value = NotebookState(page.open, page.projects)
            }
            else -> return reset()
        }
        refresh()
    }
}
