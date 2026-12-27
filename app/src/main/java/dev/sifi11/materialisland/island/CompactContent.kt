package dev.sifi11.materialisland.island

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import design.dither.components.Equalizer
import design.dither.theme.Dither

/**
 * Compact events: one tiny animated symbol on each side of the camera, no words. A notification
 * opens into a card with its text when swiped down or long-pressed.
 */
@Composable
internal fun EventContent(content: IslandContent.Event, geometry: IslandGeometry, island: IslandBehavior) {
    val event = content.event
    if (event is IslandEvent.Notification) {
        return if (content.expanded) NotificationContent(event, geometry, island.replying, island)
        else NotificationCompactContent(event, geometry)
    }
    val colors = Dither.colors
    val left: @Composable () -> Unit
    val right: @Composable () -> Unit
    when (event) {
        is IslandEvent.Unlocked -> {
            left = { UnlockSymbol(colors.accent) }
            right = { CheckSymbol(colors.accent, delayMs = 480) }
        }
        is IslandEvent.Charging -> if (event.connected) {
            left = { BatterySymbol(event.levelPercent, colors.positive) }
            right = { SymbolIcon(Icons.Rounded.Bolt, colors.positive, delayMs = 140, motion = Motion.Pulse) }
        } else {
            left = { BatterySymbol(event.levelPercent, colors.textSecondary) }
            right = { SymbolIcon(Icons.Rounded.PowerOff, colors.textSecondary, delayMs = 140) }
        }
        is IslandEvent.Bluetooth -> {
            val tint = if (event.connected) colors.accent else colors.textSecondary
            val icon = when {
                !event.connected -> Icons.Rounded.BluetoothDisabled
                event.isAudioDevice -> Icons.Rounded.Headphones
                else -> Icons.Rounded.Bluetooth
            }
            left = { SymbolIcon(icon, tint) }
            right = { CheckSymbol(tint, delayMs = 200, cross = !event.connected) }
        }
        is IslandEvent.LowBattery -> {
            left = { BatterySymbol(event.levelPercent, colors.danger, blink = true) }
            right = { SymbolIcon(Icons.Rounded.PriorityHigh, colors.danger, delayMs = 140, motion = Motion.Pulse) }
        }
        is IslandEvent.Ringer -> when (event.mode) {
            RingerMode.Ring -> {
                left = { SymbolIcon(Icons.Rounded.NotificationsActive, colors.accent, motion = Motion.Swing) }
                right = { SoundWaves(colors.accent) }
            }
            RingerMode.Vibrate -> {
                left = { SymbolIcon(Icons.Rounded.Vibration, colors.accent, motion = Motion.Buzz) }
                right = { BuzzLines(colors.accent) }
            }
            RingerMode.Silent -> {
                left = { SymbolIcon(Icons.Rounded.NotificationsOff, colors.danger) }
                right = { SymbolIcon(Icons.AutoMirrored.Rounded.VolumeOff, colors.danger, delayMs = 140) }
            }
        }
        is IslandEvent.Notification -> return
    }
    SplitAroundCamera(geometry, expanded = false, left = left, right = right)
}

/** A new notification: the app's icon on one side, the sender's picture (or a ringing bell) on the other. */
@Composable
private fun NotificationCompactContent(event: IslandEvent.Notification, geometry: IslandGeometry) {
    val accent = Dither.colors.accent
    SplitAroundCamera(
        geometry, expanded = false,
        left = {
            event.appIcon?.let { BitmapSymbol(it) } ?: SymbolIcon(Icons.Rounded.Notifications, accent)
        },
        right = {
            event.largeIcon?.let { BitmapSymbol(it, delayMs = 140) }
                ?: SymbolIcon(Icons.Rounded.NotificationsActive, accent, delayMs = 140, motion = Motion.Swing)
        },
    )
}

@Composable
internal fun MediaCompactContent(media: MediaInfo, geometry: IslandGeometry) = SplitAroundCamera(
    geometry, expanded = false,
    left = {
        // A new song pops its cover in again.
        key(media.packageName, media.title) {
            val symbol = LocalSymbolSize.current
            val pop by rememberPop()
            AlbumArt(media.art, size = symbol, corner = symbol * 0.3f, modifier = Modifier.popScale { pop })
        }
    },
    right = { Equalizer(playing = media.isPlaying, size = LocalSymbolSize.current * 0.85f) },
)

/** A download or other progress: the app's icon, and a ring filling up (spinning when it can't tell). */
@Composable
internal fun ProgressCompactContent(progress: LiveProgress, geometry: IslandGeometry) = SplitAroundCamera(
    geometry, expanded = false,
    left = {
        key(progress.packageName) {
            progress.appIcon?.let { BitmapSymbol(it) } ?: SymbolIcon(Icons.Rounded.Download, Dither.colors.accent)
        }
    },
    right = { ProgressRing(progress.fraction, Dither.colors.accent) },
)
