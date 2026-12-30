/*
 * Shows the computer's notifications in Android's own notification shade. What to show is
 * decided in Plan.kt; this only carries it out.
 */
package ai.sovra.remote.notify

import ai.sovra.remote.MainActivity
import ai.sovra.remote.R
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.DesktopInbox
import ai.sovra.remote.protocol.DesktopNotice
import ai.sovra.remote.protocol.NoticePriority
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Where a tapped notification leads. It only opens a page: it never answers what it is about. */
data class NoticeLink(val key: String, val agent: String?, val question: String? = null)

private const val EXTRA_KEY = "ai.sovra.remote.notice"
private const val EXTRA_SELECTION = "ai.sovra.remote.selection"
private const val EXTRA_AGENT = "ai.sovra.remote.agent"
private const val EXTRA_QUESTION = "ai.sovra.remote.question"
private const val MAX_EXTRA = 512

/** Read and remove the notification an intent came from, so a rotated screen does not open it again. */
fun takeNotice(intent: Intent?, selection: String?): NoticeLink? {
    val key = intent?.getStringExtra(EXTRA_KEY)?.takeIf { it.isNotEmpty() && it.length <= MAX_EXTRA } ?: return null
    val agent = intent.getStringExtra(EXTRA_AGENT)?.takeIf { it.isNotEmpty() && it.length <= MAX_EXTRA }
    val question = intent.getStringExtra(EXTRA_QUESTION)?.takeIf { it.isNotEmpty() && it.length <= MAX_EXTRA }
    intent.removeExtra(EXTRA_KEY)
    intent.removeExtra(EXTRA_AGENT)
    intent.removeExtra(EXTRA_QUESTION)
    val issued = intent.getStringExtra(EXTRA_SELECTION)
    intent.removeExtra(EXTRA_SELECTION)
    return if (selection != null && issued == selection) NoticeLink(key, agent, question) else null
}

class PhoneNotifier(private val context: Context, private val storage: Storage) {
    private val manager = NotificationManagerCompat.from(context)

    /** What the person is looking at in the app; set by the remote screen, false while it is closed. */
    var onScreen: (DesktopNotice) -> Boolean = { false }

    private val _told = MutableStateFlow(storage.loadTold())

    /** What this phone did about each item, also what the person put aside. */
    val told: StateFlow<Map<String, Told>?> = _told

    private fun remember(told: Map<String, Told>?) {
        storage.saveTold(told)
        _told.value = told
    }

    val allowed: Boolean get() = manager.areNotificationsEnabled()

    init {
        val service = context.getSystemService(NotificationManager::class.java)
        service.createNotificationChannel(
            NotificationChannel(NEEDS_YOU, "Needs you", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "A session or a workflow needs your approval or an answer, or couldn’t finish."
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            },
        )
        service.createNotificationChannel(
            NotificationChannel(OTHER, "Other", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Finished work, schedules and updates on your computer."
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            },
        )
        service.createNotificationChannel(
            NotificationChannel(CONNECTION, "Staying connected", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown quietly while Sovra stays connected to your computer."
                setShowBadge(false)
            },
        )
    }

    fun sync(inbox: DesktopInbox) {
        // Nothing is recorded as told while the phone may not show it.
        if (!allowed) return
        val told = _told.value
        val plan = planNotifications(inbox, told, System.currentTimeMillis(), onScreen)
        // Saved first: if the app dies here, one notification is lost rather than repeated.
        if (plan.told != told) remember(plan.told)
        plan.cancel.forEach { manager.cancel(notificationTag(it), ITEM) }
        for (post in plan.post) {
            // New words for one the person swiped away do not bring it back.
            if (!post.alert && !isShown(post.item.key)) continue
            show(post)
        }
    }

    /** Put aside in the app: it also leaves the notification shade. */
    fun dismiss(items: List<DesktopNotice>, inbox: DesktopInbox) {
        remember(dismiss(items, inbox, _told.value, System.currentTimeMillis()))
        items.forEach { manager.cancel(notificationTag(it.key), ITEM) }
    }

    private fun isShown(key: String) = context.getSystemService(NotificationManager::class.java)
        .activeNotifications.any { it.tag == notificationTag(key) }

    @SuppressLint("MissingPermission") // `allowed` is checked by the only caller.
    private fun show(post: Post) {
        val item = post.item
        val channel = if (item.priority == NoticePriority.High) NEEDS_YOU else OTHER
        val selection = storage.notificationSelection() ?: return
        val open = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            // Only tells one pending intent from another; the extras say what to open.
            .setData(Uri.fromParts("sovra-notice", item.key, selection))
            .putExtra(EXTRA_SELECTION, selection)
            .putExtra(EXTRA_KEY, item.key)
            .putExtra(EXTRA_AGENT, item.agent)
            .putExtra(EXTRA_QUESTION, item.question)
        val tap = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // On a locked screen: that there is something, not what.
        val hidden = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Sovra")
            .setContentText(if (item.priority == NoticePriority.High) "Something on your computer needs you" else "News from your computer")
            .build()
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(item.title)
            .setContentText(item.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(item.body))
            .setWhen(item.atMs)
            .setShowWhen(true)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setOnlyAlertOnce(!post.alert)
            .setSilent(!post.alert || item.priority == NoticePriority.Low)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(hidden)
            .setCategory(if (item.priority == NoticePriority.High) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS)
            .build()
        manager.notify(notificationTag(item.key), ITEM, notification)
    }

    /** The computer was forgotten: nothing of it stays on this phone. */
    fun clear() {
        _told.value.orEmpty().keys.forEach { manager.cancel(notificationTag(it), ITEM) }
        remember(null)
    }

    companion object {
        const val NEEDS_YOU = "needs-you"
        const val OTHER = "other"
        const val CONNECTION = "connection"
        private const val ITEM = 1
    }
}
