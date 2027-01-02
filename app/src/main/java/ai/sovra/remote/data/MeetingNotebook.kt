package ai.sovra.remote.data

import ai.sovra.remote.protocol.BoardSummary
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
    /** What it is [busy] with is a save, and the computer has not answered yet. */
    val saving: Boolean = false,
    val error: String? = null,
    val confirmation: String? = null,
    /** Why [list] could not be read around a draft. The draft itself is as it was. */
    val listProblem: String? = null,
) {
    /** The project's boards as the computer named them last. Empty when it names none. */
    val boards: List<BoardSummary>
        get() = list?.boards?.takeIf { it.isNotEmpty() } ?: saved?.boards.orEmpty()
    val dirty get() = draft != null && (
        draft.title != saved?.summary?.title.orEmpty() || draft.notes != saved?.notes.orEmpty()
    )
    val preview get() = draft?.let { meetingActions(it.notes, saved?.cards.orEmpty()) }.orEmpty()

    /** The board the tasks in the notes go to: the chosen one, or the first if that is gone. Null where there is no choice. */
    val targetBoard: BoardSummary?
        get() = boards.takeIf { it.size > 1 }?.let { all -> all.firstOrNull { it.id == draft?.boardId } ?: all.first() }

    /** Every word is saved, but the tasks the person asked for were not added. */
    private val tasksMissing get() = error != null && draft?.addActions == true && preview.isNotEmpty()

    /** It holds words, or a save that failed or that nobody confirmed, that only this phone knows of. */
    val unsaved get() = draft != null && (dirty || checking || newer != null || tasksMissing)
    val canSave get() = draft != null && !busy && !checking && newer == null && draft.problem() == null &&
        (dirty || draft.addActions && preview.isNotEmpty())

    /** What this phone has to keep: null while the computer has all of it. */
    fun kept(): KeptMeeting? = draft?.takeIf { unsaved || saving }?.let { words ->
        val unsure = checking || saving
        KeptMeeting(words, list?.name ?: projectName, saved, unsure, error.takeIf { !unsure && !dirty })
    }
}

/** The notebook as it was left with [kept] in it. */
internal fun NotebookState(kept: KeptMeeting) = NotebookState(
    projectName = kept.name, draft = kept.draft, saved = kept.saved,
    checking = kept.unsure, error = if (kept.unsure) MAYBE_SAVED else kept.error,
)

/** From the last letter until it is written down. */
internal const val KEEP_AFTER_MS = 1_000L

private const val MAYBE_SAVED = "Your computer may have saved this. Check before trying again."

/**
 * Belongs to one paired computer. Only a confirmed save replaces the draft. A newer version must
 * be reviewed by the person.
 *
 * @param shelf keeps the draft while the app is closed or another computer is chosen. What is on it
 *   when the notebook is made is in the notebook again.
 * @param tasksAdded a saved meeting put tasks on a board of this project.
 */
internal class MeetingNotebook(
    private val scope: CoroutineScope,
    private val shelf: MeetingShelf? = null,
    private val tasksAdded: (project: String) -> Unit = {},
    private val client: () -> RemoteClient?,
) {
    /** What is on the [shelf] now. */
    private var shelved = shelf?.read()
    private val current = MutableStateFlow(shelved?.let(::NotebookState) ?: NotebookState())
    val state = current.asStateFlow()

    /** Every change goes through here, so that none is missing on the shelf. */
    private var now: NotebookState
        get() = current.value
        set(value) {
            current.value = value
            keepSoon()
        }
    private var generation = 0
    private var targetProject = shelved?.draft?.project
    private var writing: Job? = null
    private var listing: Job? = null
    private var left = false

    /** Soon after the typing stops, and at once when there is nothing left to keep. */
    private fun keepSoon() {
        writing?.cancel()
        if (shelf == null || left) return
        if (now.kept() == null) keep() else writing = scope.launch {
            delay(KEEP_AFTER_MS)
            keep()
        }
    }

    /** Puts what is not saved on the shelf now: the app is leaving the screen. */
    fun keep() {
        if (left) return
        val kept = now.kept()
        if (kept == shelved) return
        shelf?.write(kept)
        shelved = kept
    }

    /** Another computer is chosen. What is not saved stays on the shelf until this one is chosen again. */
    fun leave() {
        keep()
        left = true
        reset()
    }

    fun reset() {
        generation++
        targetProject = null
        now = NotebookState()
    }

    /**
     * Closes the notebook and drops nothing: words that are not saved stay in it, and so does a
     * meeting the computer has not answered about, as the answer may be that its tasks were not
     * added. [open] shows them again.
     */
    fun putAway() {
        val page = current.value
        if (page.draft != null && (page.busy || page.unsaved)) now = page.copy(open = false) else reset()
    }

    private fun load(saving: Boolean = false, action: suspend (RemoteClient, NotebookState) -> NotebookState) {
        val before = current.value
        if (before.busy) return
        val version = generation
        now = before.copy(busy = true, saving = saving, error = null, confirmation = null)
        // Whatever happens to the app from here on, it is known that a save went out.
        if (saving) keep()
        scope.launch {
            if (version != generation) return@launch
            val remote = client()
            val result = if (remote == null) before.copy(error = "Reconnect to your computer and try again.")
            else action(remote, before.copy(error = null, confirmation = null))
            // It may have been put away or opened again since: an answer changes neither.
            // Nor does it take away a list that was read around the draft in between.
            if (version == generation) now = result.copy(open = now.open, list = result.list ?: now.list)
        }
    }

    /** Opens it in More: at what was kept when it was put away, or else at the projects. */
    fun open() {
        val page = current.value
        if (page.draft != null && (page.busy || page.unsaved)) {
            now = page.copy(open = true)
            return
        }
        if (page.busy) {
            if (page.open) return
            generation++
        }
        targetProject = null
        now = NotebookState(open = true)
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
            if (page.open) now = page.copy(open = false)
            if (page.busy) return
            targetProject = id
            if (page.error != null) refreshProject(id)
            return
        }
        if (page.busy) generation++
        targetProject = id
        now = NotebookState(projects = page.projects, projectName = name)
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

    /**
     * The other meetings around a draft that was kept: it came back without them. Nothing about
     * the draft changes, and the person can go on writing meanwhile.
     */
    fun readList() {
        val page = current.value
        val project = page.draft?.project ?: return
        if (page.list != null || listing?.isActive == true) return
        now = page.copy(listProblem = null)
        val version = generation
        listing = scope.launch {
            val reply = client()?.meetings(project)
            val then = current.value
            if (version != generation || then.draft?.project != project || then.list != null) return@launch
            now = when (reply) {
                null -> then.copy(listProblem = "Reconnect to your computer and try again.")
                is Outcome.Failed -> then.copy(listProblem = reply.message)
                is Outcome.Ok -> then.copy(list = reply.value, projectName = reply.value.name)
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
        now = page.copy(draft = MeetingDraft(page.list.project, UUID.randomUUID().toString(), 0, "", "").onOneOf(page.list.boards), error = null)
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
        val project = list?.project ?: checkNotNull(draft).project
        val summary = meeting.summary
        // A draft that was kept is there before its list is.
        val around = list ?: now.list
        val boards = meeting.boards.ifEmpty { around?.boards.orEmpty() }
        return copy(
            list = around?.copy(
                meetings = (around.meetings.filterNot { it.id == summary.id } + summary).sortedByDescending { it.updated }, boards = boards,
            ),
            draft = MeetingDraft(
                project, summary.id, summary.revision, summary.title, meeting.notes,
                draft?.addActions ?: meetingActions(meeting.notes, meeting.cards).isEmpty(), boardId = draft?.boardId,
            ).onOneOf(boards),
            saved = meeting, checking = false, error = null, confirmation = null, newer = null,
        )
    }

    fun edit(title: String? = null, notes: String? = null, addActions: Boolean? = null) {
        val page = current.value
        val draft = page.draft ?: return
        if (page.busy || page.newer != null) return
        now = page.copy(
            draft = draft.copy(title = title ?: draft.title, notes = notes ?: draft.notes, addActions = addActions ?: draft.addActions),
            confirmation = null, error = if (page.checking) page.error else null,
        )
    }

    /** Which board the tasks in the notes go to, where there are several. */
    fun chooseBoard(boardId: String?) {
        val page = current.value
        val draft = page.draft ?: return
        if (page.busy || page.newer != null) return
        if (boardId != null && page.boards.none { it.id == boardId }) return
        now = page.copy(draft = draft.copy(boardId = boardId), confirmation = null, error = if (page.checking) page.error else null)
    }

    /** The boards of [project] were read elsewhere. A meeting chooses from those there are now. */
    fun boardsAre(project: String, boards: List<BoardSummary>) {
        val list = now.list?.takeIf { it.project == project && it.boards != boards } ?: return
        now = now.copy(list = list.copy(boards = boards))
    }

    fun save() {
        if (!current.value.canSave) return
        load(saving = true) { remote, before ->
            // Without a list nobody knows which boards there are: the choice stays as it was made.
            val written = checkNotNull(before.draft)
            val draft = if (before.list == null) written else written.onOneOf(before.boards)
            when (val result = remote.saveMeeting(draft)) {
                is Outcome.Ok -> {
                    val added = result.value.added
                    if (added > 0) tasksAdded(draft.project)
                    before.show(result.value).copy(
                        confirmation = if (added == 0) "Meeting saved." else "Saved and added ${if (added == 1) "1 task" else "$added tasks"} to the board.",
                    )
                }
                is Outcome.Failed -> when (result.code) {
                    ErrorCode.StaleObservation -> before.compare(remote, draft)
                    ErrorCode.OutcomeUnknown -> before.copy(checking = true, error = MAYBE_SAVED)
                    else -> before.copy(error = result.message).withoutLostBoard(remote, draft)
                }
            }
        }
    }

    /**
     * The computer refused [draft]. If that is because its board was deleted meanwhile, the first
     * one takes its place. The person saves again: nothing is sent by itself.
     */
    private suspend fun NotebookState.withoutLostBoard(remote: RemoteClient, draft: MeetingDraft): NotebookState {
        if (draft.boardId == null) return this
        val fresh = (remote.meetings(draft.project) as? Outcome.Ok)?.value ?: return this
        if (fresh.boards.any { it.id == draft.boardId }) return this
        val first = fresh.boards.firstOrNull()?.name
        return copy(
            list = fresh, draft = draft.onOneOf(fresh.boards),
            error = "The board you chose is gone. " + (if (first == null) "Save again." else "The tasks now go to “$first”. Save again."),
        )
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
        now = if (keepDraft) updated.copy(
            draft = draft.copy(revision = latest.summary.revision),
            confirmation = "Review your draft. Saving will replace the notes on your computer.",
        ) else updated
    }

    /** One step back. It drops the draft, so whoever calls it asks first. */
    fun back() {
        val page = current.value
        if (page.busy) return
        when {
            page.draft != null -> now = NotebookState(page.open, page.projects, page.projectName, page.list)
            page.list != null -> {
                targetProject = null
                now = NotebookState(page.open, page.projects)
            }
            else -> return reset()
        }
        refresh()
    }
}
