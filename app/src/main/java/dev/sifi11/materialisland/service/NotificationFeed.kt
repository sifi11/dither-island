package dev.sifi11.materialisland.service

import android.app.PendingIntent
import dev.sifi11.materialisland.island.IslandEvent
import dev.sifi11.materialisland.island.LiveProgress
import kotlin.math.abs

/** What [NotificationFeed] needs to know about a notification to decide what the island makes of it. */
internal class PostedNotification(
    val key: String,
    val title: String = "",
    val text: String = "",
    /** Posted by this app itself. */
    val own: Boolean = false,
    /** A music player's controls, which the island follows as media instead. */
    val media: Boolean = false,
    val ongoing: Boolean = false,
    val groupSummary: Boolean = false,
    /** From a silent channel, or held back by Do Not Disturb. */
    val silent: Boolean = false,
    /** The app asked for updates to this notification not to alert again. */
    val alertsOnce: Boolean = false,
    val bar: ProgressBar? = null,
    /** What tapping it opens. */
    val contentIntent: PendingIntent? = null,
    /** Makes the event to pop. Loads icons, so it's only called when the notification will be shown. */
    val toEvent: () -> IslandEvent.Notification,
    /** Makes the progress to follow, its fraction aside. Loads an icon, so it's called as little as possible. */
    val toProgress: () -> LiveProgress,
)

/** A notification's progress bar, as Android reports it. */
internal data class ProgressBar(val value: Int, val max: Int, val indeterminate: Boolean) {
    val done get() = !indeterminate && value >= max
    /** 0..1, or null when the app doesn't know how far along it is. */
    val fraction get() = if (indeterminate) null else (value / max.toFloat()).coerceIn(0f, 1f)
}

/**
 * Decides what the island makes of the phone's notifications: which pop out, which are only updates to one
 * that already did, and which are progress to follow instead. Used from one thread.
 *
 * [onProgress] gets the progress to show, the most recently updated one, or null once there is none.
 * [now] is in milliseconds and never goes back.
 */
internal class NotificationFeed(
    private val followsProgress: () -> Boolean,
    private val now: () -> Long,
    private val post: (IslandEvent.Notification) -> Unit,
    private val onProgress: (LiveProgress?) -> Unit,
) {
    private class Shown(val title: String, val text: String, val at: Long)

    /** The last notifications that popped, by key, oldest first. */
    private val shown = LinkedHashMap<String, Shown>()

    /** Progress being followed, by key, least to most recently updated. */
    private val following = LinkedHashMap<String, LiveProgress>()

    /** Follows progress that was already running, given oldest first; nothing pops, as none of it is new. */
    fun catchUp(notifications: List<PostedNotification>) = notifications.forEach { follow(it) }

    fun posted(n: PostedNotification) {
        if (!follow(n) && pops(n)) post(n.toEvent())
    }

    fun removed(key: String) {
        shown.remove(key)
        unfollow(key)
    }

    /** Lets go of all progress, for when notifications can't be heard any more. */
    fun disconnected() {
        following.clear()
        onProgress(null)
    }

    /** Whether [n] is progress, which never pops, even when following progress is switched off. */
    private fun follow(n: PostedNotification): Boolean {
        val bar = n.bar
        if (bar == null || n.own || n.media) {
            // The bar went away: finished, or replaced by a plain notification.
            unfollow(n.key)
            return false
        }
        if (!followsProgress()) return true
        if (bar.done) {
            unfollow(n.key)
            return true
        }
        val previous = following[n.key]
        if (previous != null && previous.title == n.title && previous.fraction.isCloseTo(bar.fraction)) return true

        val fresh = if (previous?.appIcon == null) n.toProgress() else previous
        following.remove(n.key) // so it goes back in as the latest
        following[n.key] = fresh.copy(title = n.title, fraction = bar.fraction, contentIntent = n.contentIntent)
        onProgress(following.values.last())
        return true
    }

    private fun unfollow(key: String) {
        if (following.remove(key) != null) onProgress(following.values.lastOrNull())
    }

    private fun pops(n: PostedNotification): Boolean {
        if (n.own || n.media || n.ongoing || n.groupSummary || n.silent) return false
        if (n.title.isBlank() && n.text.isBlank()) return false
        val time = now()
        val previous = shown[n.key]
        if (previous != null) {
            val same = previous.title == n.title && previous.text == n.text
            if (n.alertsOnce || same || time - previous.at < UpdateMs) return false
        }
        shown[n.key] = Shown(n.title, n.text, time)
        if (shown.size > MaxShown) shown.keys.take(MaxShown / 2).forEach(shown::remove)
        return true
    }

    /** Within 1% of each other, or both unknown. */
    private fun Float?.isCloseTo(other: Float?) = if (this == null || other == null) this == other else abs(this - other) < 0.01f

    private companion object {
        /** A change this soon after popping is an edit, not news. */
        const val UpdateMs = 2_000L
        const val MaxShown = 200
    }
}
