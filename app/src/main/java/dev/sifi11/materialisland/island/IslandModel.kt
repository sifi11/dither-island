package dev.sifi11.materialisland.island

import android.app.PendingIntent
import android.app.RemoteInput
import android.graphics.Bitmap

/** A short-lived thing the island pops out to show, then shrinks back from. */
sealed interface IslandEvent {
    /** How long the island stays open for this event unless the user dismisses it. */
    val durationMs: Long

    data class Notification(
        val key: String, val packageName: String, val appLabel: String, val title: String, val text: String,
        val appIcon: Bitmap?, val largeIcon: Bitmap?, val contentIntent: PendingIntent?,
        /** The notification's own buttons (up to two, without reply fields), shown under the text. */
        val actions: List<NotificationAction> = emptyList(),
        /** The notification's reply button, when it has one: answered from a text field in the card. */
        val reply: ReplyAction? = null,
        override val durationMs: Long = 5_000,
    ) : IslandEvent

    data class Charging(val connected: Boolean, val levelPercent: Int, override val durationMs: Long = 3_000) : IslandEvent

    data class Bluetooth(
        val connected: Boolean, val deviceName: String, val isAudioDevice: Boolean, override val durationMs: Long = 3_000,
    ) : IslandEvent

    data class Unlocked(override val durationMs: Long = 1_800) : IslandEvent

    /** The battery dropped past a warning level while not charging. */
    data class LowBattery(val levelPercent: Int, override val durationMs: Long = 4_000) : IslandEvent

    /** The phone switched between ring, vibrate and silent. */
    data class Ringer(val mode: RingerMode, override val durationMs: Long = 2_000) : IslandEvent
}

/** A button from a notification, such as "Mark as read" or "Archive". */
data class NotificationAction(val title: String, val intent: PendingIntent?)

/** A notification's "Reply" button: [intent] is sent with the typed text filled into [remoteInput]. */
data class ReplyAction(val title: String, val intent: PendingIntent, val remoteInput: RemoteInput)

/**
 * Something with progress that stays on the island while it runs: a download, an upload, an app
 * installing. Comes from ongoing notifications that carry a progress bar.
 */
data class LiveProgress(
    val key: String, val packageName: String, val appLabel: String, val title: String,
    val appIcon: Bitmap?,
    /** 0..1, or null when the app doesn't know how far along it is. */
    val fraction: Float?,
    val contentIntent: PendingIntent?,
)

/** What the quick controls card shows and changes. Brightness is null until the app may change it. */
data class QuickControls(
    val volume: Float = 0.5f,
    val brightness: Float? = null,
    val torchAvailable: Boolean = false,
    val torchOn: Boolean = false,
    /** 0..1 torch strength; only adjustable when [torchLevels] > 1. */
    val torchLevel: Float = 1f,
    val torchLevels: Int = 1,
)

/** The cards the island opens on its own, from the resting capsule, rather than for an event. */
enum class IslandPanel { Controls, Shortcuts }

/** An app quick launch can open. */
sealed interface QuickApp {
    /** How the settings keep it. */
    val key: String

    data class Android(val packageName: String) : QuickApp {
        override val key get() = packageName
    }

    /** A program in Dither Launcher's Ubuntu, by the launcher's name for it. */
    data class Linux(val id: String) : QuickApp {
        // The settings keep all keys in one text, with commas between them.
        override val key get() = PREFIX + id.replace("%", "%25").replace(",", "%2C")
    }

    companion object {
        private const val PREFIX = "linux:"

        fun of(key: String): QuickApp =
            if (key.startsWith(PREFIX)) Linux(key.removePrefix(PREFIX).replace("%2C", ",").replace("%25", "%")) else Android(key)
    }
}

/** An app chosen for the quick launch card. */
data class Shortcut(
    val app: QuickApp, val label: String, val icon: Bitmap?,
    /** False once it's been uninstalled: it leaves the card, but stays in the settings to be removed. */
    val available: Boolean = true,
    /** A Linux app that runs in the launcher's terminal. */
    val terminal: Boolean = false,
)

enum class RingerMode(val label: String) { Ring("Ring"), Vibrate("Vibrate"), Silent("Silent") }

/** What is currently (or was most recently) playing, from the active media session. */
data class MediaInfo(
    val packageName: String, val appLabel: String, val title: String, val artist: String, val art: Bitmap?,
    val isPlaying: Boolean, val durationMs: Long, val positionMs: Long,
    /** SystemClock.elapsedRealtime() at which [positionMs] was sampled. */
    val positionUpdatedAt: Long,
    val playbackSpeed: Float,
)

enum class MediaCommand { PlayPause, Next, Previous, OpenApp }

/** What the island is showing; also the key for its content cross-fades. */
sealed interface IslandContent {
    /** Open as a card rather than a capsule. */
    val isCard: Boolean get() = this == MediaExpanded || this is Panel || (this is Event && expanded)

    data object Idle : IslandContent
    /** [expanded] is set when a notification has been opened from its compact symbols into a card. */
    data class Event(val event: IslandEvent, val expanded: Boolean = false) : IslandContent
    data object MediaCompact : IslandContent
    data object MediaExpanded : IslandContent
    /** A download (or other progress) running: the app's icon and a progress ring. */
    data object Progress : IslandContent
    /** A card opened from the resting island: quick controls or the quick launch apps. */
    data class Panel(val panel: IslandPanel) : IslandContent
}
