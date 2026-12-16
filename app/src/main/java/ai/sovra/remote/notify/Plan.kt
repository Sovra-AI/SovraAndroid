/*
 * Which of the computer's notifications this phone shows, updates or takes away. Pure, so
 * the rules are tested without a phone: one notification per key, never the same news
 * twice (also after a restart), nothing for what is already on screen, and gone once it is
 * read or no longer true.
 */
package ai.sovra.remote.notify

import ai.sovra.remote.protocol.DesktopInbox
import ai.sovra.remote.protocol.DesktopNotice
import ai.sovra.remote.protocol.NoticePriority
import ai.sovra.remote.protocol.numberField
import ai.sovra.remote.protocol.textField
import ai.sovra.remote.protocol.flag
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What this phone did about one key. */
data class Told(
    val atMs: Long,
    val count: Long,
    val words: String,
    /** It was put in the phone's notification shade and not taken away by us. */
    val showing: Boolean,
)

/** @property alert new news (sound as the channel allows); otherwise only the words changed. */
data class Post(val item: DesktopNotice, val alert: Boolean)

data class Plan(val post: List<Post>, val cancel: List<String>, val told: Map<String, Told>)

/** How old something unread may be to still be news the first time this phone looks. */
private const val FRESH_MS = 10 * 60_000L

/**
 * @param told what the phone did so far; null when it has never looked (then old news is not
 *   delivered in a burst, only what waits for the person or just happened).
 * @param onScreen whether the person is looking at this item in the app right now.
 */
fun planNotifications(inbox: DesktopInbox, told: Map<String, Told>?, nowMs: Long, onScreen: (DesktopNotice) -> Boolean): Plan {
    val post = mutableListOf<Post>()
    val cancel = mutableListOf<String>()
    val next = mutableMapOf<String, Told>()
    for (item in inbox.items) {
        val before = told?.get(item.key)
        val words = item.title + "\n" + item.body
        val isNews = before == null || before.atMs != item.atMs || before.count != item.count
        val stale = told == null && item.priority != NoticePriority.High && nowMs - item.atMs > FRESH_MS
        var showing = before?.showing == true
        if (item.read || stale || onScreen(item)) {
            if (showing) cancel += item.key
            showing = false
        } else if (isNews) {
            post += Post(item, alert = true)
            showing = true
        } else if (showing && before?.words != words) {
            post += Post(item, alert = false)
        }
        next[item.key] = Told(item.atMs, item.count, words, showing)
    }
    // A short list that lacks a key means the item is gone. A cut-off list says nothing about it.
    val cutOff = inbox.total > inbox.items.size
    for ((key, before) in told.orEmpty()) {
        if (key in next) continue
        if (cutOff) next[key] = before
        else if (before.showing) cancel += key
    }
    // Oldest first, so the newest ends up on top of the shade.
    return Plan(post.sortedBy { it.item.atMs }, cancel, next)
}

/** The same key is always the same number, so a newer item replaces the one on show. */
fun notificationTag(key: String) = "desktop:$key"

fun encodeTold(told: Map<String, Told>): String = buildJsonObject {
    for ((key, value) in told) put(key, buildJsonObject {
        put("at", value.atMs); put("count", value.count); put("words", value.words); put("showing", value.showing)
    })
}.toString()

/** Null when nothing (or nothing readable) was saved. */
fun decodeTold(text: String?): Map<String, Told>? = text?.let {
    runCatching {
        (Json.parseToJsonElement(it) as JsonObject).mapValues { (_, value) ->
            val row = value as JsonObject
            Told(row.numberField("at")!!, row.numberField("count")!!, row.textField("words")!!, row.flag("showing")!!)
        }
    }.getOrNull()
}
