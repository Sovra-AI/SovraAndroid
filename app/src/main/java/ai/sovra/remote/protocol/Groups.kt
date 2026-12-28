/*
 * Typed phone models, strict JSON parsers and action builders for Sovra Groups.
 * Mirrors the desktop contract in `SovraHarness/crates/sovra-core/src/remote_control/groups.rs`
 * and `data.rs`. The fixtures in `src/test/resources/fixtures/` are copied byte-for-byte
 * from the harness; `GroupsProtocolTest` verifies exact wire parity.
 */
package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val MAX_GROUP_NAME_CHARS = 80
internal const val MAX_GROUP_NOTE_CHARS = 2_000
internal const val MAX_GROUP_TOPICS = 8
internal const val MAX_GROUP_ASK_CHARS = 500
internal const val MAX_GROUP_JOIN_LINK_CHARS = 2_048
internal const val MAX_GROUP_SHARED_FILE_BYTES = 256L * 1024L * 1024L
internal const val MAX_GROUP_UPLOAD_RAW_BYTES = 135 * 1024
internal const val MAX_GROUP_UPLOAD_CHUNK_BASE64_BYTES = 180 * 1024
internal const val MAX_GROUP_FILE_NAME_CHARS = 200
internal const val MAX_GROUP_MIME_CHARS = 120
internal const val MAX_GROUP_CAPTION_CHARS = 1_000
internal const val MAX_GROUP_ID_BYTES = 128
internal const val MAX_GROUP_DETAIL_TARGETS = 32
internal const val MAX_GROUP_CIRCLE_MEMBERS = 256
internal const val MAX_GROUP_DOWNLOAD_BYTES = 20L * 1024L * 1024L
internal const val GROUP_JOIN_PREFIX = "sovra://join/"

private const val MAX_GROUP_ROWS = 500

internal val GROUP_FILTERS = setOf(
    "all", "notes", "files", "files_and_docs", "projects", "helpers", "helpers_and_skills",
)
internal val GROUP_ROLES = setOf("admin", "member", "viewer", "contributor")
internal val GROUP_FEED_KINDS = setOf(
    "note", "file", "artifact", "project", "helper", "skill", "schedule", "model",
)
private val GROUP_REACHABILITIES = setOf("connecting", "anywhere", "same_network_only", "offline")
private val CIRCLE_SLUG_PATTERN = Regex("^[a-z0-9][a-z0-9_-]{0,63}$")

internal data class GroupCircleRef(val id: String, val name: String)
internal data class GroupOtherPerson(val person: String, val name: String)

internal data class GroupSummary(
    val group: String,
    val name: String,
    val people: Int,
    val you: String,
    val role: String,
    val canShare: Boolean,
    val shown: Boolean,
    val newCount: Int,
    val onlinePeers: Int,
    val totalPeers: Int,
    val circles: List<GroupCircleRef>,
    val others: List<GroupOtherPerson>,
)

internal data class GroupsOverview(
    val groups: List<GroupSummary>,
    val reachability: String,
    val reachabilityTitle: String,
    val checkedLabel: String,
    val unavailable: String?,
)

internal sealed interface GroupSpace {
    data object Group : GroupSpace
    data class Pair(val people: List<String>, val label: String) : GroupSpace
    data class Department(val id: String, val label: String) : GroupSpace
}

internal data class GroupFeedItem(
    val id: String,
    val op: String?,
    val kind: String,
    val title: String,
    val preview: String,
    val sharedBy: String,
    val sharedAtMs: Long,
    val space: GroupSpace,
    val disputed: Boolean,
    val agreedCount: Int,
    val fromFormerMember: Boolean,
    val fileProgress: Int?,
)

internal data class GroupComputer(
    val device: String,
    val name: String,
    val fingerprint: String,
    val isThisComputer: Boolean,
    val online: Boolean,
    val lastSeenMs: Long?,
)

internal data class GroupMember(
    val person: String,
    val name: String,
    val role: String,
    val computers: List<GroupComputer>,
)

internal data class GroupCircle(
    val id: String,
    val slug: String,
    val name: String,
    val members: List<String>,
)

internal data class PendingInvite(
    val id: String,
    val who: String,
    val expiresAtMs: Long,
)

internal data class GroupAiToggles(
    val answerQuestions: Boolean,
    val askGroup: Boolean,
    val lendAi: Boolean,
    val borrowAi: Boolean,
    val helpTrain: Boolean,
)

internal data class GroupAuditSummary(
    val records: Int,
    val checked: Boolean,
    val fingerprint: String,
    val headline: String,
)

internal data class GroupDetail(
    val group: String,
    val name: String,
    val myRole: String,
    val canManage: Boolean,
    val canShare: Boolean,
    val filter: String,
    val items: List<GroupFeedItem>,
    val total: Int,
    val before: Int?,
    val people: List<GroupMember>,
    val circles: List<GroupCircle>,
    val pendingInvites: List<PendingInvite>,
    val ai: GroupAiToggles,
    val audit: GroupAuditSummary,
)

internal data class GroupAnswer(
    val statement: String,
    val from: String,
    val computer: String,
)

internal data class GroupMutateResult(
    val ok: Boolean,
    val group: String?,
    val message: String,
    val id: String?,
    val inviteLink: String? = null,
    val shortCode: String? = null,
    val expiresAtMs: Long? = null,
    val sas: String? = null,
    val answers: List<GroupAnswer> = emptyList(),
)

internal data class GroupFileChunk(
    val op: String,
    val name: String,
    val offset: Long,
    val next: Long?,
    val data: ByteArray,
)

internal sealed interface PhoneGroupAction {
    data class Create(
        val name: String,
        val yourName: String,
        val computerName: String,
    ) : PhoneGroupAction

    data class JoinLink(
        val link: String,
        val computerName: String,
    ) : PhoneGroupAction

    data class JoinCode(
        val code: String,
        val computerName: String,
    ) : PhoneGroupAction

    data class ConfirmSas(val matches: Boolean) : PhoneGroupAction

    data class CreateInvite(
        val group: String? = null,
        val kind: String,
        val name: String? = null,
        val role: String? = null,
        val shortCode: Boolean = false,
    ) : PhoneGroupAction

    data class CancelInvite(
        val group: String,
        val inviteId: String,
    ) : PhoneGroupAction

    data class ShareNote(
        val group: String,
        val text: String,
        val about: List<String> = emptyList(),
        val with: String? = null,
        val department: String? = null,
    ) : PhoneGroupAction

    data class ShareChatMessage(
        val group: String,
        val chat: String,
        val message: String,
        val with: String? = null,
        val department: String? = null,
    ) : PhoneGroupAction

    data class UploadFileChunk(
        val group: String,
        val uploadId: String,
        val fileName: String,
        val mimeType: String,
        val totalBytes: Long,
        val chunkIndex: Int,
        val dataBase64: String,
        val finalChunk: Boolean,
        val caption: String = "",
        val with: String? = null,
        val department: String? = null,
    ) : PhoneGroupAction

    data class Correct(
        val group: String,
        val details: List<String>,
        val text: String,
    ) : PhoneGroupAction

    data class Agree(val group: String, val detail: String) : PhoneGroupAction
    data class Withdraw(val group: String, val detail: String) : PhoneGroupAction
    data class Erase(val group: String, val detail: String) : PhoneGroupAction
    data class SaveItemLocally(val group: String, val op: String) : PhoneGroupAction

    data class ChangeRole(
        val group: String,
        val person: String,
        val role: String,
    ) : PhoneGroupAction

    data class SetCircle(
        val group: String,
        val slug: String,
        val name: String,
        val members: List<String>,
    ) : PhoneGroupAction

    data class RemoveMember(
        val group: String,
        val person: String? = null,
        val device: String? = null,
    ) : PhoneGroupAction

    data class SetAiToggles(
        val group: String,
        val answerQuestions: Boolean? = null,
        val askGroup: Boolean? = null,
        val lendAi: Boolean? = null,
        val borrowAi: Boolean? = null,
        val helpTrain: Boolean? = null,
    ) : PhoneGroupAction

    data class AskGroup(val group: String, val question: String) : PhoneGroupAction
    data class MarkSeen(val group: String) : PhoneGroupAction

    fun validate(): String? = when (val a = this) {
        is Create -> validateGroupName(a.name)
            ?: validateGroupName(a.yourName, "Enter your name.", "Use up to 80 characters for your name.")
            ?: validateGroupName(a.computerName, "Enter a computer name.", "Use up to 80 characters for the computer name.")
        is JoinLink -> when {
            !isGroupInviteLink(a.link) -> "Paste a valid sovra://join/… invite link."
            else -> validateGroupName(a.computerName, "Enter a computer name.", "Use up to 80 characters for the computer name.")
        }
        is JoinCode -> when {
            normalizeJoinCode(a.code) == null -> "Enter the 6-digit invite code."
            else -> validateGroupName(a.computerName, "Enter a computer name.", "Use up to 80 characters for the computer name.")
        }
        is ConfirmSas -> null
        is CreateInvite -> when {
            a.group != null && !isHex32(a.group) -> "Open the group again."
            a.kind == "own_device" -> null
            a.kind == "person" -> validateGroupName(a.name.orEmpty(), "Enter the person’s name.", "Use up to 80 characters for the person’s name.")
                ?: if (a.role !in GROUP_ROLES) "Choose a valid role." else null
            else -> "Choose who to invite."
        }
        is CancelInvite -> if (!isHex32(a.group) || !isHex32(a.inviteId)) "Refresh pending invites and try again." else null
        is ShareNote -> when {
            !isHex32(a.group) -> "Choose a group first."
            else -> validateShareNote(a.text, a.about) ?: validateAudience(a.with, a.department)
        }
        is ShareChatMessage -> when {
            !isHex32(a.group) -> "Choose a group first."
            !isValidGroupId(a.chat) || !isValidGroupId(a.message) -> "Open the chat again to share that message."
            else -> validateAudience(a.with, a.department)
        }
        is UploadFileChunk -> when {
            !isHex32(a.group) -> "Choose a group first."
            !isValidGroupId(a.uploadId) -> "Try selecting the file again."
            !isValidGroupFileName(a.fileName) -> "Choose a file with a valid name."
            a.mimeType.codePointCount(0, a.mimeType.length) > MAX_GROUP_MIME_CHARS || a.mimeType.any(Char::isISOControl) ->
                "That file type is not supported."
            a.totalBytes < 0L || a.totalBytes > MAX_GROUP_SHARED_FILE_BYTES -> "Choose a file under 256 MB."
            a.chunkIndex < 0 -> "File transfer state is invalid."
            !isValidBase64Chunk(a.dataBase64) -> "This file chunk is too large or invalid."
            a.caption.codePointCount(0, a.caption.length) > MAX_GROUP_CAPTION_CHARS -> "Keep the caption under 1,000 characters."
            else -> validateAudience(a.with, a.department)
        }
        is Correct -> when {
            !isHex32(a.group) -> "Choose a group first."
            a.details.isEmpty() || a.details.size > MAX_GROUP_DETAIL_TARGETS || a.details.any { !isHex32(it) } ->
                "Open the note again before correcting it."
            else -> validateShareNote(a.text)
        }
        is Agree -> if (!isHex32(a.group) || !isHex32(a.detail)) "Refresh the group and try again." else null
        is Withdraw -> if (!isHex32(a.group) || !isHex32(a.detail)) "Refresh the group and try again." else null
        is Erase -> if (!isHex32(a.group) || !isHex32(a.detail)) "Refresh the group and try again." else null
        is SaveItemLocally -> if (!isHex32(a.group) || !isHex32(a.op)) "Refresh the group and try again." else null
        is ChangeRole -> when {
            !isHex32(a.group) || !isHex32(a.person) -> "Refresh the group members and try again."
            a.role !in GROUP_ROLES -> "Choose a valid role."
            else -> null
        }
        is SetCircle -> when {
            !isHex32(a.group) -> "Choose a group first."
            !CIRCLE_SLUG_PATTERN.matches(a.slug) -> "Give the circle a simple name using letters or numbers."
            a.members.size > MAX_GROUP_CIRCLE_MEMBERS || a.members.any { !isHex32(it) } -> "Refresh the member list and try again."
            else -> validateGroupName(a.name, "Give the circle a name.", "Use up to 80 characters for the circle name.")
        }
        is RemoveMember -> when {
            !isHex32(a.group) -> "Choose a group first."
            (a.person != null) == (a.device != null) -> "Choose either a person or a computer to remove."
            a.person != null && !isHex32(a.person) -> "Refresh the member list and try again."
            a.device != null && !isHex32(a.device) -> "Refresh the member list and try again."
            else -> null
        }
        is SetAiToggles -> if (!isHex32(a.group)) "Choose a group first." else null
        is AskGroup -> when {
            !isHex32(a.group) -> "Choose a group first."
            else -> validateGroupQuestion(a.question)
        }
        is MarkSeen -> if (!isHex32(a.group)) "Choose a group first." else null
    }

    fun toJson(): JsonObject = buildJsonObject {
        when (val a = this@PhoneGroupAction) {
            is Create -> {
                put("action", "create")
                put("name", a.name.trim())
                put("your_name", a.yourName.trim())
                put("computer_name", a.computerName.trim())
            }
            is JoinLink -> {
                put("action", "join_link")
                put("link", a.link.trim())
                put("computer_name", a.computerName.trim())
            }
            is JoinCode -> {
                put("action", "join_code")
                put("code", normalizeJoinCode(a.code) ?: a.code.trim())
                put("computer_name", a.computerName.trim())
            }
            is ConfirmSas -> {
                put("action", "confirm_sas")
                put("matches", a.matches)
            }
            is CreateInvite -> {
                put("action", "create_invite")
                a.group?.let { put("group", it) }
                put("kind", a.kind)
                a.name?.let { put("name", it.trim()) }
                a.role?.let { put("role", it) }
                if (a.shortCode) put("short_code", true)
            }
            is CancelInvite -> {
                put("action", "cancel_invite")
                put("group", a.group)
                put("invite_id", a.inviteId)
            }
            is ShareNote -> {
                put("action", "share_note")
                put("group", a.group)
                put("text", a.text)
                if (a.about.isNotEmpty()) put("about", JsonArray(a.about.map(::JsonPrimitive)))
                a.with?.let { put("with", it) }
                a.department?.let { put("department", it) }
            }
            is ShareChatMessage -> {
                put("action", "share_chat_message")
                put("group", a.group)
                put("chat", a.chat)
                put("message", a.message)
                a.with?.let { put("with", it) }
                a.department?.let { put("department", it) }
            }
            is UploadFileChunk -> {
                put("action", "upload_file_chunk")
                put("group", a.group)
                put("upload_id", a.uploadId)
                put("file_name", a.fileName)
                put("mime_type", a.mimeType)
                put("total_bytes", a.totalBytes)
                put("chunk_index", a.chunkIndex)
                put("data_base64", a.dataBase64)
                put("final_chunk", a.finalChunk)
                if (a.caption.isNotEmpty()) put("caption", a.caption)
                a.with?.let { put("with", it) }
                a.department?.let { put("department", it) }
            }
            is Correct -> {
                put("action", "correct")
                put("group", a.group)
                put("details", JsonArray(a.details.map(::JsonPrimitive)))
                put("text", a.text)
            }
            is Agree -> {
                put("action", "agree")
                put("group", a.group)
                put("detail", a.detail)
            }
            is Withdraw -> {
                put("action", "withdraw")
                put("group", a.group)
                put("detail", a.detail)
            }
            is Erase -> {
                put("action", "erase")
                put("group", a.group)
                put("detail", a.detail)
            }
            is SaveItemLocally -> {
                put("action", "save_item_locally")
                put("group", a.group)
                put("op", a.op)
            }
            is ChangeRole -> {
                put("action", "change_role")
                put("group", a.group)
                put("person", a.person)
                put("role", a.role)
            }
            is SetCircle -> {
                put("action", "set_circle")
                put("group", a.group)
                put("slug", a.slug)
                put("name", a.name.trim())
                put("members", JsonArray(a.members.map(::JsonPrimitive)))
            }
            is RemoveMember -> {
                put("action", "remove_member")
                put("group", a.group)
                a.person?.let { put("person", it) }
                a.device?.let { put("device", it) }
            }
            is SetAiToggles -> {
                put("action", "set_ai_toggles")
                put("group", a.group)
                a.answerQuestions?.let { put("answer_questions", it) }
                a.askGroup?.let { put("ask_group", it) }
                a.lendAi?.let { put("lend_ai", it) }
                a.borrowAi?.let { put("borrow_ai", it) }
                a.helpTrain?.let { put("help_train", it) }
            }
            is AskGroup -> {
                put("action", "ask_group")
                put("group", a.group)
                put("question", a.question.trim())
            }
            is MarkSeen -> {
                put("action", "mark_seen")
                put("group", a.group)
            }
        }
    }
}

internal fun groupsOverviewQuery(): JsonObject = buildJsonObject {
    put("kind", "groups_overview")
}

internal fun groupDetailQuery(
    group: String,
    filter: String = "all",
    limit: Int = 20,
    before: Int? = null,
): JsonObject = buildJsonObject {
    put("kind", "group_detail")
    put("group", group)
    put("filter", filter)
    put("limit", limit)
    if (before != null) put("before", before)
}

internal fun groupMutateQuery(action: PhoneGroupAction): JsonObject = buildJsonObject {
    put("kind", "group_mutate")
    put("action", action.toJson())
}

internal fun groupFileChunkQuery(group: String, op: String, offset: Long): JsonObject = buildJsonObject {
    put("kind", "group_file_chunk")
    put("group", group)
    put("op", op)
    put("offset", offset)
}

internal fun validateGroupName(
    name: String,
    emptyMessage: String = "Give your group a name.",
    tooLongMessage: String = "Use up to 80 characters for the group name.",
): String? {
    val trimmed = name.trim()
    return when {
        trimmed.isEmpty() -> emptyMessage
        trimmed.codePointCount(0, trimmed.length) > MAX_GROUP_NAME_CHARS -> tooLongMessage
        name.any(Char::isISOControl) -> "Keep the name on one line."
        else -> null
    }
}

internal fun validateShareNote(text: String, about: List<String> = emptyList()): String? {
    val trimmed = text.trim()
    return when {
        trimmed.isEmpty() -> "Write something to share first."
        trimmed.codePointCount(0, trimmed.length) > MAX_GROUP_NOTE_CHARS ->
            "Keep your note under 2,000 characters."
        about.size > MAX_GROUP_TOPICS -> "Use up to 8 topics."
        about.any { it.codePointCount(0, it.length) > MAX_GROUP_NAME_CHARS } ->
            "Keep each topic under 80 characters."
        else -> null
    }
}

internal fun validateGroupQuestion(question: String): String? {
    val trimmed = question.trim()
    return when {
        trimmed.isEmpty() -> "Ask a question first."
        trimmed.codePointCount(0, trimmed.length) > MAX_GROUP_ASK_CHARS ->
            "Keep your question under 500 characters."
        question.any(Char::isISOControl) -> "Keep your question on one line."
        else -> null
    }
}

internal fun normalizeJoinCode(raw: String): String? {
    val digits = raw.filterNot { it.isWhitespace() || it == '-' }
    return digits.takeIf { it.length == 6 && it.all { ch -> ch in '0'..'9' } }
}

internal fun isGroupInviteLink(raw: String): Boolean {
    val trimmed = raw.trim()
    if (trimmed.length > MAX_GROUP_JOIN_LINK_CHARS) return false
    if (!trimmed.startsWith(GROUP_JOIN_PREFIX, ignoreCase = true)) return false
    val rest = trimmed.substring(GROUP_JOIN_PREFIX.length)
    return rest.isNotEmpty() && trimmed.none { it.isISOControl() || it.isWhitespace() }
}

internal fun circleSlugFromName(name: String): String {
    val slug = name.trim().lowercase()
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
        .take(64)
        .trimEnd('-')
    return slug.ifEmpty { "circle" }
}

private fun validateAudience(with: String?, department: String?): String? = when {
    with != null && department != null -> "Choose either one person or one circle."
    with != null && !isHex32(with) -> "Choose a valid person."
    department != null && !isHex32(department) -> "Choose a valid circle."
    else -> null
}

private fun isValidGroupId(text: String): Boolean =
    text.isNotEmpty() && utf8Length(text) <= MAX_GROUP_ID_BYTES && text.none(Char::isISOControl)

private fun isValidGroupFileName(name: String): Boolean {
    val trimmed = name.trim()
    return trimmed.isNotEmpty() &&
        trimmed.codePointCount(0, trimmed.length) <= MAX_GROUP_FILE_NAME_CHARS &&
        '/' !in name && '\\' !in name && ".." !in name &&
        name.none(Char::isISOControl)
}

private fun isValidBase64Chunk(text: String): Boolean {
    if (text.length > MAX_GROUP_UPLOAD_CHUNK_BASE64_BYTES || text.length % 4 != 0) return false
    return text.all { ch ->
        ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '+' || ch == '/' || ch == '='
    }
}

private fun JsonObject.nullableText(key: String): Pair<Boolean, String?> {
    val element = this[key] ?: return true to null
    if (element is JsonNull) return true to null
    val primitive = element as? JsonPrimitive ?: return false to null
    return if (primitive.isString) true to primitive.content else false to null
}

private fun JsonObject.nullableLong(key: String): Pair<Boolean, Long?> {
    val element = this[key] ?: return true to null
    if (element is JsonNull) return true to null
    val value = numberField(key) ?: return false to null
    return true to value
}

private fun JsonObject.nonNegativeInt(key: String, max: Long = Int.MAX_VALUE.toLong()): Int? =
    numberField(key)?.takeIf { it in 0L..max }?.toInt()

private fun JsonObject.strictBool(key: String): Boolean? = flag(key)

private inline fun <T> JsonObject.strictRows(key: String, max: Int = MAX_GROUP_ROWS, parse: (JsonObject) -> T?): List<T>? {
    val array = this[key] as? JsonArray ?: return null
    if (array.size > max) return null
    return array.map { parse(it as? JsonObject ?: return null) ?: return null }
}

private fun JsonObject.hexList(key: String): List<String>? {
    val array = this[key] as? JsonArray ?: return null
    if (array.size > MAX_GROUP_ROWS) return null
    return array.map { element ->
        val primitive = element as? JsonPrimitive ?: return null
        if (!primitive.isString || !isHex32(primitive.content)) return null
        primitive.content
    }
}

internal fun parseGroupsOverview(value: JsonElement): GroupsOverview? {
    val root = value as? JsonObject ?: return null
    val groups = root.strictRows("groups") { row ->
        val group = row.textField("group")?.takeIf(::isHex32) ?: return@strictRows null
        val name = row.textField("name")?.takeIf(String::isNotBlank) ?: return@strictRows null
        val people = row.nonNegativeInt("people") ?: return@strictRows null
        val you = row.textField("you") ?: return@strictRows null
        val role = row.textField("role")?.takeIf { it in GROUP_ROLES } ?: return@strictRows null
        val canShare = row.strictBool("can_share") ?: return@strictRows null
        val shown = row.strictBool("shown") ?: return@strictRows null
        val newCount = row.nonNegativeInt("new") ?: return@strictRows null
        val onlinePeers = row.nonNegativeInt("online_peers") ?: return@strictRows null
        val totalPeers = row.nonNegativeInt("total_peers") ?: return@strictRows null
        val circles = row.strictRows("circles") { circle ->
            GroupCircleRef(
                circle.textField("id")?.takeIf(::isHex32) ?: return@strictRows null,
                circle.textField("name")?.takeIf(String::isNotBlank) ?: return@strictRows null,
            )
        } ?: return@strictRows null
        val others = row.strictRows("others") { other ->
            GroupOtherPerson(
                other.textField("person")?.takeIf(::isHex32) ?: return@strictRows null,
                other.textField("name")?.takeIf(String::isNotBlank) ?: return@strictRows null,
            )
        } ?: return@strictRows null
        GroupSummary(
            group = group,
            name = name,
            people = people,
            you = you,
            role = role,
            canShare = canShare,
            shown = shown,
            newCount = newCount,
            onlinePeers = onlinePeers,
            totalPeers = totalPeers,
            circles = circles,
            others = others,
        )
    } ?: return null
    if (groups.distinctBy { it.group }.size != groups.size) return null
    val reachability = root.textField("reachability")?.takeIf { it in GROUP_REACHABILITIES } ?: return null
    val reachabilityTitle = root.textField("reachability_title") ?: return null
    val checkedLabel = root.textField("checked_label") ?: return null
    val (unavailableOk, unavailable) = root.nullableText("unavailable")
    if (!unavailableOk) return null
    return GroupsOverview(groups, reachability, reachabilityTitle, checkedLabel, unavailable)
}

private fun parseGroupSpace(value: JsonElement?): GroupSpace? {
    val obj = value as? JsonObject ?: return null
    return when (obj.textField("kind")) {
        "group" -> GroupSpace.Group
        "pair" -> {
            val people = obj.hexList("people")?.takeIf { it.size == 2 } ?: return null
            val label = obj.textField("label") ?: return null
            GroupSpace.Pair(people, label)
        }
        "department" -> {
            val id = obj.textField("id")?.takeIf(::isHex32) ?: return null
            val label = obj.textField("label") ?: return null
            GroupSpace.Department(id, label)
        }
        else -> null
    }
}

internal fun parseGroupDetail(value: JsonElement, expectedGroup: String? = null): GroupDetail? {
    val root = value as? JsonObject ?: return null
    val group = root.textField("group")?.takeIf(::isHex32) ?: return null
    if (expectedGroup != null && group != expectedGroup) return null
    val name = root.textField("name")?.takeIf(String::isNotBlank) ?: return null
    val myRole = root.textField("my_role")?.takeIf { it in GROUP_ROLES } ?: return null
    val canManage = root.strictBool("can_manage") ?: return null
    val canShare = root.strictBool("can_share") ?: return null
    val filter = root.textField("filter")?.takeIf { it in GROUP_FILTERS } ?: return null
    val items = root.strictRows("items", MAX_DATA_PAGE) { item ->
        val id = item.textField("id")?.takeIf(String::isNotEmpty) ?: return@strictRows null
        val (opOk, op) = item.nullableText("op")
        if (!opOk || (op != null && !isHex32(op))) return@strictRows null
        val kind = item.textField("kind")?.takeIf { it in GROUP_FEED_KINDS } ?: return@strictRows null
        val title = item.textField("title") ?: return@strictRows null
        val preview = item.textField("preview") ?: return@strictRows null
        val sharedBy = item.textField("shared_by") ?: return@strictRows null
        val sharedAtMs = item.numberField("shared_at_ms") ?: return@strictRows null
        val space = parseGroupSpace(item["space"]) ?: return@strictRows null
        val disputed = item.strictBool("disputed") ?: return@strictRows null
        val agreedCount = item.nonNegativeInt("agreed_count") ?: return@strictRows null
        val fromFormerMember = item.strictBool("from_former_member") ?: return@strictRows null
        val (progressOk, progressRaw) = item.nullableLong("file_progress")
        if (!progressOk || (progressRaw != null && progressRaw !in 0L..100L)) return@strictRows null
        GroupFeedItem(
            id = id,
            op = op,
            kind = kind,
            title = title,
            preview = preview,
            sharedBy = sharedBy,
            sharedAtMs = sharedAtMs,
            space = space,
            disputed = disputed,
            agreedCount = agreedCount,
            fromFormerMember = fromFormerMember,
            fileProgress = progressRaw?.toInt(),
        )
    } ?: return null
    val total = root.nonNegativeInt("total") ?: return null
    val (beforeOk, beforeRaw) = root.nullableLong("before")
    if (!beforeOk || (beforeRaw != null && beforeRaw !in 0L..Int.MAX_VALUE.toLong())) return null
    val people = root.strictRows("people") { member ->
        val person = member.textField("person")?.takeIf(::isHex32) ?: return@strictRows null
        val memberName = member.textField("name")?.takeIf(String::isNotBlank) ?: return@strictRows null
        val role = member.textField("role")?.takeIf { it in GROUP_ROLES } ?: return@strictRows null
        val computers = member.strictRows("computers") { comp ->
            val device = comp.textField("device")?.takeIf(::isHex32) ?: return@strictRows null
            val compName = comp.textField("name") ?: return@strictRows null
            val fingerprint = comp.textField("fingerprint") ?: return@strictRows null
            val isThis = comp.strictBool("is_this_computer") ?: return@strictRows null
            val online = comp.strictBool("online") ?: return@strictRows null
            val (lastOk, lastSeen) = comp.nullableLong("last_seen_ms")
            if (!lastOk) return@strictRows null
            GroupComputer(device, compName, fingerprint, isThis, online, lastSeen)
        } ?: return@strictRows null
        GroupMember(person, memberName, role, computers)
    } ?: return null
    val circles = root.strictRows("circles") { circle ->
        val id = circle.textField("id")?.takeIf(::isHex32) ?: return@strictRows null
        val slug = circle.textField("slug")?.takeIf { it.isNotEmpty() } ?: return@strictRows null
        val circleName = circle.textField("name")?.takeIf(String::isNotBlank) ?: return@strictRows null
        val members = circle.hexList("members") ?: return@strictRows null
        GroupCircle(id, slug, circleName, members)
    } ?: return null
    val pendingInvites = root.strictRows("pending_invites") { invite ->
        val id = invite.textField("id")?.takeIf(::isHex32) ?: return@strictRows null
        val who = invite.textField("who") ?: return@strictRows null
        val expiresAt = invite.numberField("expires_at_ms") ?: return@strictRows null
        PendingInvite(id, who, expiresAt)
    } ?: return null
    val aiObj = root["ai"] as? JsonObject ?: return null
    val ai = GroupAiToggles(
        answerQuestions = aiObj.strictBool("answer_questions") ?: return null,
        askGroup = aiObj.strictBool("ask_group") ?: return null,
        lendAi = aiObj.strictBool("lend_ai") ?: return null,
        borrowAi = aiObj.strictBool("borrow_ai") ?: return null,
        helpTrain = aiObj.strictBool("help_train") ?: return null,
    )
    val auditObj = root["audit"] as? JsonObject ?: return null
    val audit = GroupAuditSummary(
        records = auditObj.nonNegativeInt("records") ?: return null,
        checked = auditObj.strictBool("checked") ?: return null,
        fingerprint = auditObj.textField("fingerprint") ?: return null,
        headline = auditObj.textField("headline") ?: return null,
    )
    return GroupDetail(
        group = group,
        name = name,
        myRole = myRole,
        canManage = canManage,
        canShare = canShare,
        filter = filter,
        items = items,
        total = total,
        before = beforeRaw?.toInt(),
        people = people,
        circles = circles,
        pendingInvites = pendingInvites,
        ai = ai,
        audit = audit,
    )
}

internal fun parseGroupMutateResult(value: JsonElement): GroupMutateResult? {
    val root = value as? JsonObject ?: return null
    val ok = root.strictBool("ok") ?: return null
    val (groupOk, group) = root.nullableText("group")
    if (!groupOk || (group != null && !isHex32(group))) return null
    val message = root.textField("message") ?: return null
    val (idOk, id) = root.nullableText("id")
    if (!idOk) return null
    val (inviteOk, inviteLink) = root.nullableText("invite_link")
    if (!inviteOk) return null
    val (codeOk, shortCode) = root.nullableText("short_code")
    if (!codeOk) return null
    val (expiresOk, expiresAtMs) = root.nullableLong("expires_at_ms")
    if (!expiresOk) return null
    val (sasOk, sas) = root.nullableText("sas")
    if (!sasOk) return null
    val answers = when (val raw = root["answers"]) {
        null, is JsonNull -> emptyList()
        is JsonArray -> raw.map { element ->
            val row = element as? JsonObject ?: return null
            GroupAnswer(
                statement = row.textField("statement") ?: return null,
                from = row.textField("from") ?: return null,
                computer = row.textField("computer") ?: return null,
            )
        }
        else -> return null
    }
    return GroupMutateResult(
        ok = ok,
        group = group,
        message = message,
        id = id,
        inviteLink = inviteLink?.takeIf(String::isNotBlank),
        shortCode = shortCode?.takeIf(String::isNotBlank),
        expiresAtMs = expiresAtMs,
        sas = sas?.takeIf(String::isNotBlank),
        answers = answers,
    )
}

internal fun parseGroupFileChunk(
    value: JsonElement,
    expectedOp: String,
    expectedOffset: Long,
): GroupFileChunk? {
    val row = value as? JsonObject ?: return null
    val op = row.textField("op")?.takeIf { it == expectedOp && isHex32(it) } ?: return null
    val name = row.textField("name")?.takeIf { it.isNotEmpty() && isValidGroupFileName(it) } ?: return null
    val offset = row.numberField("offset")?.takeIf { it == expectedOffset } ?: return null
    val (nextOk, next) = row.nullableLong("next")
    if (!nextOk) return null
    val rawData = row.textField("data")?.takeIf { it.length <= MAX_GROUP_UPLOAD_CHUNK_BASE64_BYTES } ?: return null
    val bytes = try {
        java.util.Base64.getDecoder().decode(rawData)
    } catch (_: IllegalArgumentException) {
        return null
    }
    if (next != null && (bytes.isEmpty() || next != offset + bytes.size.toLong())) return null
    return GroupFileChunk(op, name, offset, next, bytes)
}
