package dev.sifi11.materialisland.island

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import design.dither.components.CircleButtonFrame
import design.dither.components.CircleIconButton
import design.dither.components.CircleSize
import design.dither.components.CircleStyle
import design.dither.components.CircleToggle
import design.dither.components.DitherTextField
import design.dither.components.Equalizer
import design.dither.components.Overline
import design.dither.components.PillButton
import design.dither.components.PillStyle
import design.dither.components.PlayPauseIcon
import design.dither.components.SeekBar
import design.dither.components.tappable
import design.dither.dither.DitherProgressBar
import design.dither.shapes.Shapes
import design.dither.shapes.toShape
import design.dither.theme.Dither
import design.dither.theme.Radius
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A card's top row, beside the camera: an overline label on one side, something small on the other. */
@Composable
private fun CardHeader(geometry: IslandGeometry, label: String, right: @Composable () -> Unit = {}) =
    SplitAroundCamera(geometry, expanded = true, left = { Overline(label) }, right = right)

/** One line of text that never wraps. */
@Composable
private fun Line(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, maxLines: Int = 1) =
    Text(text, modifier, color = color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
internal fun NotificationContent(event: IslandEvent.Notification, geometry: IslandGeometry, replying: Boolean, island: IslandBehavior) {
    val colors = Dither.colors
    val type = Dither.type
    Column(Modifier.fillMaxSize()) {
        CardHeader(geometry, event.appLabel) { Text("now", style = type.monoSmall, color = colors.textTertiary) }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 18.dp, top = 6.dp)) {
            // A sender's photo stays round; without one, the app's icon sits in an expressive badge of its own.
            val photo = event.largeIcon
            val badge = remember(event.packageName) { Shapes.mark(event.packageName).toShape() }
            Box(
                Modifier.size(40.dp).clip(if (photo != null) CircleShape else badge).background(colors.accentWash),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    photo != null -> BitmapImage(photo, Modifier.fillMaxSize())
                    event.appIcon != null -> BitmapImage(event.appIcon, Modifier.size(24.dp))
                    else -> Icon(Icons.Rounded.Notifications, null, tint = colors.accent)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                if (event.title.isNotBlank()) Line(event.title, type.bodyStrong, colors.text)
                if (event.text.isNotBlank()) Line(event.text, type.small, colors.textSecondary, maxLines = 2)
            }
        }
        val indent = Modifier.fillMaxWidth().padding(start = 68.dp, end = 14.dp, top = 8.dp)
        if (replying && event.reply != null) {
            ReplyField(event, island, indent.padding(end = 2.dp))
        } else if (event.actions.isNotEmpty() || event.reply != null) {
            // Lined up with the text above, past the avatar.
            Row(indent, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                event.reply?.let { reply ->
                    PillButton(
                        reply.title.ifBlank { "Reply" }, { island.showReplyField(true) },
                        icon = Icons.AutoMirrored.Rounded.Reply, compact = true,
                    )
                }
                event.actions.take(if (event.reply != null) 1 else 2).forEach { action ->
                    PillButton(
                        action.title, { island.runNotificationAction(action) },
                        Modifier.weight(1f, fill = false), style = PillStyle.Secondary, compact = true,
                    )
                }
            }
        }
    }
}

/** Answers a notification from the island; the island's window takes the keyboard while this shows. */
@Composable
private fun ReplyField(event: IslandEvent.Notification, island: IslandBehavior, modifier: Modifier) {
    var text by remember(event.key) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        // The window only becomes focusable once the service has seen the reply field show, a frame or two later.
        delay(120)
        runCatching { focus.requestFocus() }
        keyboard?.show()
    }
    val send = { if (text.isNotBlank()) island.sendReply(event, text.trim()) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        DitherTextField(
            text, { text = it }, placeholder = "Reply to ${event.title.ifBlank { event.appLabel }}",
            modifier = Modifier.weight(1f), focusRequester = focus, imeAction = ImeAction.Send, onSubmit = send, height = 42.dp,
        )
        CircleIconButton(
            Icons.AutoMirrored.Rounded.Send, "Send", send,
            size = CircleSize.S, style = CircleStyle.Filled, enabled = text.isNotBlank(),
        )
    }
}

@Composable
internal fun MediaExpandedContent(media: MediaInfo, geometry: IslandGeometry, island: IslandBehavior) {
    val colors = Dither.colors
    val type = Dither.type
    Column(Modifier.fillMaxSize()) {
        CardHeader(geometry, media.appLabel) { Equalizer(playing = media.isPlaying, size = 14.dp) }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            AlbumArt(
                media.art, size = 48.dp, corner = Radius.s,
                modifier = Modifier.tappable({ island.media(MediaCommand.OpenApp) }, scale = 0.94f),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(media.title, Modifier.basicMarquee(iterations = Int.MAX_VALUE), color = colors.text, style = type.bodyStrong, maxLines = 1)
                if (media.artist.isNotBlank()) Line(media.artist, type.small, colors.textSecondary)
            }
            CircleIconButton(Icons.Rounded.SkipPrevious, "Previous", { island.media(MediaCommand.Previous) }, size = CircleSize.S)
            // The one filled accent control in the card; it squares off while playing.
            CircleButtonFrame(
                if (media.isPlaying) "Pause" else "Play", { island.media(MediaCommand.PlayPause) },
                diameter = 40.dp, style = CircleStyle.Filled, active = false,
                modifier = Modifier.size(44.dp),
            ) { tint -> PlayPauseIcon(media.isPlaying, tint, size = 20.dp) }
            CircleIconButton(Icons.Rounded.SkipNext, "Next", { island.media(MediaCommand.Next) }, size = CircleSize.S)
        }
        MediaProgress(media, Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp))
    }
}

@Composable
private fun MediaProgress(media: MediaInfo, modifier: Modifier = Modifier) {
    if (media.durationMs <= 0) return
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(media.isPlaying, media.positionUpdatedAt) {
        while (media.isPlaying) { now = SystemClock.elapsedRealtime(); delay(500) }
    }
    val elapsed = if (media.isPlaying) ((now - media.positionUpdatedAt) * media.playbackSpeed).toLong() else 0
    val position = (media.positionMs + elapsed).coerceIn(0, media.durationMs)
    val colors = Dither.colors
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(formatTime(position), style = Dither.type.monoSmall, color = colors.textSecondary)
        // The played part ends in a dithered tail rather than a hard edge.
        DitherProgressBar(
            { position.toFloat() / media.durationMs }, Modifier.weight(1f).padding(horizontal = 10.dp).clip(CircleShape),
            trackColor = colors.high,
        )
        Text(formatTime(media.durationMs), style = Dither.type.monoSmall, color = colors.textSecondary)
    }
}

private fun formatTime(ms: Long) = (ms / 1000).let { "%d:%02d".format(it / 60, it % 60) }

/**
 * Quick controls, opened from the resting island: media volume, screen brightness and the
 * flashlight, each a Dither slider that changes things as it's dragged.
 */
@Composable
internal fun ControlsContent(controls: QuickControls, geometry: IslandGeometry, island: IslandBehavior) {
    val colors = Dither.colors
    Column(Modifier.fillMaxSize()) {
        CardHeader(geometry, "Controls")
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = 4.dp)) {
            ControlRow(if (controls.volume <= 0f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, "Volume") {
                LiveSlider(controls.volume, "Volume", island::setVolume)
            }
            ControlRow(Icons.Rounded.BrightnessMedium, "Brightness") {
                val brightness = controls.brightness
                if (brightness != null) LiveSlider(brightness, "Brightness", island::setBrightness)
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Brightness needs permission", Modifier.weight(1f), colors.textSecondary, style = Dither.type.small, maxLines = 1)
                    PillButton("Allow", island::requestBrightnessAccess, style = PillStyle.Secondary, compact = true)
                }
            }
            if (controls.torchAvailable) {
                Row(Modifier.fillMaxWidth().height(ControlRowHeight), verticalAlignment = Alignment.CenterVertically) {
                    CircleToggle(
                        controls.torchOn, "Flashlight", { island.setTorch(!controls.torchOn, controls.torchLevel) },
                        diameter = 32.dp, modifier = Modifier.size(36.dp),
                    ) { tint ->
                        Icon(if (controls.torchOn) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff, null, Modifier.size(18.dp), tint)
                    }
                    Spacer(Modifier.width(6.dp))
                    if (controls.torchLevels > 1) {
                        LiveSlider(controls.torchLevel, "Flashlight strength") { island.setTorch(true, it) }
                    } else {
                        Text(if (controls.torchOn) "Flashlight on" else "Flashlight", color = colors.textSecondary, style = Dither.type.small)
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlRow(icon: ImageVector, description: String, content: @Composable () -> Unit) =
    Row(Modifier.fillMaxWidth().height(ControlRowHeight), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(20.dp), Dither.colors.textSecondary)
        }
        Spacer(Modifier.width(6.dp))
        Box(Modifier.weight(1f)) { content() }
    }

/** A Dither slider that applies its value while dragging, not just on release. */
@Composable
private fun LiveSlider(value: Float, description: String, onChange: (Float) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    SeekBar(
        fraction = { dragging ?: value }, description = description,
        onSeek = { dragging = null; onChange(it) },
        onScrub = { dragging = it; if (it != null) onChange(it) },
    )
}

/** Up to six pinned apps, opened from the resting island. */
@Composable
internal fun ShortcutsContent(chosen: List<Shortcut>, geometry: IslandGeometry, island: IslandBehavior) {
    val shortcuts = chosen.filter { it.available }
    Column(Modifier.fillMaxSize()) {
        CardHeader(geometry, "Quick launch")
        if (shortcuts.isEmpty()) {
            Text(
                "Pick apps for quick launch in Dither Island's settings.",
                Modifier.padding(horizontal = 18.dp, vertical = 10.dp), Dither.colors.textSecondary, style = Dither.type.small,
            )
            return@Column
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
        ) {
            shortcuts.forEachIndexed { index, shortcut ->
                // Each icon pops in a beat after the one before it.
                val pop by rememberPop(delayMs = 60L * index)
                Box(
                    Modifier.size(48.dp).popScale { pop }
                        .tappable({ island.launchShortcut(shortcut) }, scale = 0.86f, onClickLabel = "Open ${shortcut.label}")
                        .semantics { contentDescription = shortcut.label },
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(shortcut.app, shortcut.icon, shortcut.terminal)
                }
            }
        }
    }
}

/** An app's icon, or a shape of its own when it has none; a Linux app's says whether it opens in a window or the terminal. */
@Composable
internal fun AppIcon(app: QuickApp, icon: Bitmap?, terminal: Boolean, modifier: Modifier = Modifier) {
    // Android's icons fill a circle. Linux ones come in any shape, which a circle would cut into.
    if (icon != null) return BitmapImage(icon, modifier.size(40.dp).then(if (app is QuickApp.Android) Modifier.clip(CircleShape) else Modifier))
    val shape = remember(app) { Shapes.mark(app.key).toShape() }
    Box(modifier.size(40.dp).clip(shape).background(Dither.colors.accentWash), contentAlignment = Alignment.Center) {
        if (app is QuickApp.Linux) {
            Icon(if (terminal) Icons.Rounded.Terminal else Icons.Rounded.DesktopWindows, null, Modifier.size(18.dp), Dither.colors.text)
        }
    }
}
