package dev.sifi11.materialisland.service

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.graphics.drawable.toBitmap
import dev.sifi11.materialisland.island.IslandBus
import dev.sifi11.materialisland.island.IslandEvent
import dev.sifi11.materialisland.island.IslandPrefs
import dev.sifi11.materialisland.island.LiveProgress
import dev.sifi11.materialisland.island.NotificationAction
import dev.sifi11.materialisland.island.ReplyAction

/**
 * Reads posted notifications for the [NotificationFeed], which decides what the island makes of them, and hosts
 * the [MediaTracker] (listing media sessions is only allowed for apps with notification-listener access).
 */
class IslandNotificationListener : NotificationListenerService() {

    private var mediaTracker: MediaTracker? = null
    private val ranking = Ranking()
    private val feed = NotificationFeed(
        followsProgress = { IslandPrefs(this).progress },
        now = SystemClock::elapsedRealtime,
        post = IslandBus::post,
        onProgress = IslandBus::updateProgress,
    )

    override fun onListenerConnected() {
        mediaTracker = MediaTracker(this, ComponentName(this, IslandNotificationListener::class.java))
            .also(MediaTracker::start)
        SystemPopups.sync(this, IslandPrefs(this), IslandBus.overlayRunning)
        // Pick up downloads that were already running before the listener (re)connected.
        runCatching { activeNotifications }.getOrNull()?.sortedBy { it.postTime }?.let { feed.catchUp(it.map(::read)) }
    }

    override fun onListenerDisconnected() {
        mediaTracker?.stop()
        mediaTracker = null
        feed.disconnected()
        SystemPopups.sync(this, IslandPrefs(this), IslandBus.overlayRunning)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = feed.posted(read(sbn))

    override fun onNotificationRemoved(sbn: StatusBarNotification) = feed.removed(sbn.key)

    private fun read(sbn: StatusBarNotification): PostedNotification {
        val n = sbn.notification
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString().orEmpty()
        return PostedNotification(
            key = sbn.key, title = title, text = text,
            own = sbn.packageName == packageName,
            media = n.category == Notification.CATEGORY_TRANSPORT ||
                extras.getString(Notification.EXTRA_TEMPLATE)?.contains("MediaStyle") == true,
            ongoing = sbn.isOngoing,
            groupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            silent = isSilent(sbn),
            alertsOnce = n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0,
            bar = barOf(extras),
            contentIntent = n.contentIntent,
            toEvent = { toEvent(sbn, title, text) },
            toProgress = { toProgress(sbn, title) },
        )
    }

    private fun isSilent(sbn: StatusBarNotification) = currentRanking?.getRanking(sbn.key, ranking) == true &&
        (ranking.importance < NotificationManager.IMPORTANCE_DEFAULT || !ranking.matchesInterruptionFilter())

    private fun barOf(extras: Bundle): ProgressBar? {
        val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val indeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
        if (max <= 0 && !indeterminate) return null
        return ProgressBar(extras.getInt(Notification.EXTRA_PROGRESS, 0), max, indeterminate)
    }

    private fun toProgress(sbn: StatusBarNotification, title: String): LiveProgress {
        val app = InstalledApp.find(this, sbn.packageName)
        return LiveProgress(
            key = sbn.key, packageName = sbn.packageName, title = title,
            appLabel = app?.label ?: sbn.packageName,
            appIcon = app?.icon,
            fraction = null, contentIntent = sbn.notification.contentIntent,
        )
    }

    private fun toEvent(sbn: StatusBarNotification, title: String, text: String): IslandEvent.Notification {
        val n = sbn.notification
        val app = InstalledApp.find(this, sbn.packageName)
        return IslandEvent.Notification(
            key = sbn.key, packageName = sbn.packageName, title = title, text = text,
            appLabel = app?.label ?: sbn.packageName,
            appIcon = app?.icon,
            largeIcon = n.getLargeIcon()?.toBitmapOrNull(),
            contentIntent = n.contentIntent,
            // Other buttons that need typed input can't be answered from the island.
            actions = n.actions.orEmpty()
                .filter { it.actionIntent != null && !it.title.isNullOrBlank() && it.remoteInputs.isNullOrEmpty() }
                .take(2)
                .map { NotificationAction(it.title.toString(), it.actionIntent) },
            reply = if (IslandPrefs(this).replies) replyActionOf(n) else null,
        )
    }

    private fun replyActionOf(n: Notification): ReplyAction? {
        for (action in n.actions.orEmpty()) {
            val intent = action.actionIntent ?: continue
            val input = action.remoteInputs?.firstOrNull { it.allowFreeFormInput } ?: continue
            return ReplyAction(action.title?.toString().orEmpty().ifBlank { "Reply" }, intent, input)
        }
        return null
    }

    private fun Icon.toBitmapOrNull() =
        runCatching { loadDrawable(this@IslandNotificationListener)?.toBitmap(128, 128) }.getOrNull()
}
