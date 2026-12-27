package dev.sifi11.materialisland.island

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.*
import design.dither.dither.ditherReveal
import design.dither.theme.Dither
import design.dither.theme.DitherIndication
import design.dither.theme.DitherPalette
import design.dither.theme.DitherType
import design.dither.theme.LocalDither
import design.dither.theme.LocalDitherColors
import design.dither.theme.LocalDitherType
import design.dither.theme.blackened
import design.dither.theme.variant
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The island: a black capsule that wraps the front camera and springs open into a card, drawn in
 * the Dither design system: flat true black with a hairline edge (no shadow), the palette's
 * accent, Geist type, and cards that develop in through the dither matrix.
 *
 * @param onBoundsChanged called every frame with the island's animated left edge (from the
 *   screen's left), width and height, so an overlay window can wrap it tightly. When null, the
 *   island offsets itself instead, which is what an in-app preview in a full-width box wants.
 */
@Composable
fun Island(
    state: IslandUiState,
    island: IslandBehavior,
    modifier: Modifier = Modifier,
    onBoundsChanged: ((left: Dp, width: Dp, height: Dp) -> Unit)? = null,
) = IslandTheme(state.palette, state.ditherIntensity) {
    val colors = Dither.colors
    val g = state.geometry
    val content = island.content
    val target = boxFor(content, state, island)

    // One calm spring for the capsule's size and place: it settles without wobbling the camera hole,
    // and the speed setting makes it stiffer or softer. The symbols inside do the bouncing.
    val stiffness = 380f * state.animationSpeed.stiffness
    val spatial = remember(stiffness) { spring<Dp>(dampingRatio = 0.78f, stiffness = stiffness) }
    val width by animateDpAsState(target.width, spatial, label = "width")
    val height by animateDpAsState(target.height, spatial, label = "height")
    val centerX by animateDpAsState(target.centerX, spatial, label = "centerX")
    val expanded = island.expanded
    val corner by animateDpAsState(if (expanded) CardCorner else g.pillHeight / 2, spatial, label = "corner")
    // Depth in Dither is a hairline, not a shadow. While the camera spot is set, the accent outlines it.
    val edge by animateColorAsState(
        when {
            island.placing -> colors.accent
            expanded -> colors.hairlineStrong
            else -> Color.Transparent
        },
        label = "edge",
    )
    val visible = !state.hidden && (content != IslandContent.Idle || state.alwaysVisible || island.placing)
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(200), label = "alpha")

    val position = if (onBoundsChanged != null) {
        val callback by rememberUpdatedState(onBoundsChanged)
        LaunchedEffect(Unit) {
            snapshotFlow { Triple(centerX - width / 2, width, height) }.collect { (l, w, h) -> callback(l, w, h) }
        }
        // The window has a fixed size; let the card be smaller than it rather than stretched to fill it.
        Modifier.wrapContentSize(Alignment.TopStart)
    } else {
        Modifier.offset { IntOffset((centerX - width / 2).roundToPx(), 0) }
    }

    val shown by rememberUpdatedState(content)
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(corner)
    val interactive = state.interactive(island)
    fun idleGesture(gesture: IdleGesture) {
        val panel = when (gesture) {
            IdleGesture.Controls -> IslandPanel.Controls
            IdleGesture.Shortcuts -> IslandPanel.Shortcuts
            IdleGesture.Nothing -> return
        }
        island.openPanel(panel)
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
    }
    Box(
        modifier
            .then(position)
            .size(width, height)
            .graphicsLayer { this.alpha = alpha }
            .clip(shape)
            .background(Color.Black)
            .border(Dp.Hairline, edge, shape)
            // No onDoubleTap here: it would hold back every tap, also on music and notifications. Only a tap on the
            // resting island waits for a second one, so a double tap never flashes the card a single tap opens.
            // Hidden, or resting with no gestures set, it lets touches through, as the overlay's window does.
            .pointerInput(interactive) {
                if (!interactive) return@pointerInput
                val scope = CoroutineScope(currentCoroutineContext())
                var waitingTap: Job? = null
                var second = false
                detectTapGestures(
                    // Touching down again is enough to call off the waiting tap, however long the finger stays.
                    onPress = {
                        second = waitingTap?.isActive == true
                        waitingTap?.cancel()
                    },
                    onTap = {
                        val now = shown
                        when {
                            now != IslandContent.Idle -> onTap(now, island)
                            second -> idleGesture(state.idleLongPress)
                            // Nothing else a second tap could open, so no need to wait for one.
                            state.idleLongPress == IdleGesture.Nothing || state.idleLongPress == state.idleTap ->
                                idleGesture(state.idleTap)
                            else -> waitingTap = scope.launch {
                                delay(viewConfiguration.doubleTapTimeoutMillis)
                                if (shown == IslandContent.Idle) idleGesture(state.idleTap)
                            }
                        }
                    },
                    onLongPress = {
                        when (val now = shown) {
                            IslandContent.Idle -> return@detectTapGestures idleGesture(state.idleLongPress)
                            IslandContent.MediaCompact, IslandContent.MediaExpanded -> island.media(MediaCommand.OpenApp)
                            IslandContent.Progress -> island.progress?.let(island::openProgress)
                            is IslandContent.Panel -> island.openPanel(null)
                            else -> if (now.isCompactNotification) island.expandNotification() else return@detectTapGestures
                        }
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                )
            }
            .pointerInput(interactive) {
                if (!interactive) return@pointerInput
                var dx = 0f
                var dy = 0f
                detectDragGestures(
                    onDragStart = { dx = 0f; dy = 0f },
                    onDrag = { change, amount -> dx += amount.x; dy += amount.y; change.consume() },
                    onDragEnd = end@{
                        val threshold = 24.dp.toPx()
                        val now = shown
                        val music = now == IslandContent.MediaCompact || now == IslandContent.MediaExpanded
                        when {
                            // Sideways on the music island changes track: left for the next one, right for the previous.
                            music && abs(dx) > abs(dy) && abs(dx) > threshold ->
                                island.media(if (dx < 0) MediaCommand.Next else MediaCommand.Previous)
                            dy < -threshold -> island.dismissCurrent()
                            dy > threshold && now == IslandContent.Idle -> idleGesture(state.idleTap)
                            dy > threshold && now == IslandContent.MediaCompact -> island.openMedia(true)
                            dy > threshold && now.isCompactNotification -> island.expandNotification()
                            else -> return@end
                        }
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    },
                )
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedContent(
            targetState = content,
            contentKey = { it.contentKey },
            transitionSpec = {
                // Cards develop in through the dither matrix (below); compact symbols pop in on their own.
                val enter = if (targetState.isCard) fadeIn(tween(1)) else fadeIn(tween(160, delayMillis = 60))
                (enter togetherWith fadeOut(tween(90))).using(null)
            },
            label = "content",
        ) { shownContent ->
            // Lay content out at its final size so text doesn't reflow while the capsule morphs.
            val box = boxFor(shownContent, state, island)
            val reveal = if (!shownContent.isCard) null else transition.animateFloat(
                transitionSpec = {
                    if (targetState == EnterExitState.Visible) tween(460, delayMillis = 70, easing = LinearEasing) else tween(90)
                },
                label = "reveal",
            ) { if (it == EnterExitState.Visible) 1f else 0f }
            CompositionLocalProvider(
                LocalCameraX provides g.cameraCenterX - box.centerX + box.width / 2,
                LocalSymbolSize provides SymbolSize * state.size.scale,
            ) {
                val fixedSize = Modifier.wrapContentSize(Alignment.TopCenter, unbounded = true).requiredSize(box.width, box.height)
                val develop = if (reveal != null) Modifier.ditherReveal { reveal.value } else Modifier
                Box(Modifier.fillMaxSize().then(fixedSize).then(develop)) {
                    when (shownContent) {
                        IslandContent.Idle -> Unit
                        is IslandContent.Event -> EventContent(shownContent, g, island)
                        IslandContent.MediaCompact -> island.media?.let { MediaCompactContent(it, g) }
                        IslandContent.MediaExpanded -> island.media?.let { MediaExpandedContent(it, g, island) }
                        IslandContent.Progress -> island.progress?.let { ProgressCompactContent(it, g) }
                        is IslandContent.Panel -> when (shownContent.panel) {
                            IslandPanel.Controls -> ControlsContent(island.controls, g, island)
                            IslandPanel.Shortcuts -> ShortcutsContent(state.shortcuts, g, island)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dither, dark on true black, for the island alone. It provides Dither's locals directly rather
 * than through DitherTheme, which would also restyle the host activity's status bar icons
 * whenever the in-app preview recomposes.
 */
@Composable
private fun IslandTheme(palette: DitherPalette, intensity: Float, content: @Composable () -> Unit) {
    val colors = remember(palette) { palette.variant(dark = true).blackened() }
    val type = remember { DitherType() }
    val scheme = remember(colors) {
        darkColorScheme(
            primary = colors.accent, onPrimary = colors.onAccent, background = Color.Black, surface = Color.Black,
            onSurface = colors.text, onSurfaceVariant = colors.textSecondary, error = colors.danger,
        )
    }
    CompositionLocalProvider(
        LocalDitherColors provides colors,
        LocalDitherType provides type,
        LocalDither provides intensity.coerceIn(0f, 1f),
    ) {
        MaterialTheme(colorScheme = scheme) {
            CompositionLocalProvider(
                LocalContentColor provides colors.text,
                LocalIndication provides DitherIndication(colors.text),
                content = content,
            )
        }
    }
}

private val IslandContent.isCompactNotification: Boolean
    get() = this is IslandContent.Event && event is IslandEvent.Notification && !expanded

/** The same event opening into its card swaps content; a progress update or new song doesn't. */
private val IslandContent.contentKey: Any
    get() = when (this) {
        is IslandContent.Event -> event.hashCode() to expanded
        else -> this
    }

private fun onTap(content: IslandContent, island: IslandBehavior) = when (content) {
    is IslandContent.Event -> content.event.let { if (it is IslandEvent.Notification) island.openNotification(it) else island.dismissCurrent() }
    IslandContent.MediaCompact -> island.openMedia(true)
    IslandContent.MediaExpanded -> island.openMedia(false)
    IslandContent.Progress -> island.progress?.let(island::openProgress) ?: Unit
    // Taps between a card's controls do nothing; swipe up, long-press or tap outside to close it.
    is IslandContent.Panel, IslandContent.Idle -> Unit
}
