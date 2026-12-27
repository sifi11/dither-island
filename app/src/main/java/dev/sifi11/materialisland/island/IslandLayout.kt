package dev.sifi11.materialisland.island

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import design.dither.theme.Radius

/**
 * A compact island holds just one tiny symbol on each side of the camera, so it stays well clear of
 * the clock and notification icons on the left and the status icons on the right. The size setting
 * scales the symbols (and so the island) up or down.
 */
internal val SymbolSize = 16.dp
/** Between a symbol and the island's rounded end. */
private val SymbolPadding = 5.dp
/** Between a symbol and the camera. */
private val SymbolGap = 3.dp
/** Between the two symbols when the camera is too near a screen edge for one on each side. */
private val SymbolsTogether = 4.dp
private val NotificationBodyHeight = 84.dp
/** Extra room under a notification for its buttons, or for the reply field. */
private val NotificationActionsHeight = 46.dp
private val ReplyFieldHeight = 60.dp
private val MediaBodyHeight = 100.dp
internal val ControlRowHeight = 44.dp
private val ShortcutsBodyHeight = 72.dp
internal val CardCorner = Radius.xl

/** Where the camera's center sits, measured from the island's own left edge. */
internal val LocalCameraX = staticCompositionLocalOf { 0.dp }
/** How big the compact symbols are, after the size setting. */
internal val LocalSymbolSize = staticCompositionLocalOf { SymbolSize }

internal data class IslandBox(val width: Dp, val height: Dp, val centerX: Dp)

/** Size of the island for [content], centered on the camera but kept fully on screen. */
internal fun boxFor(content: IslandContent, state: IslandUiState, island: IslandBehavior): IslandBox {
    val g = state.geometry
    val (w, h) = when (content) {
        // The idle pill always hugs the camera exactly.
        IslandContent.Idle -> return IslandBox(max(g.pillHeight, g.cameraWidth + 12.dp), g.pillHeight, g.cameraCenterX)
        IslandContent.MediaCompact, IslandContent.Progress -> return compactBox(g, state.size)
        IslandContent.MediaExpanded -> g.expandedWidth to g.pillHeight + MediaBodyHeight
        is IslandContent.Panel -> g.expandedWidth to g.pillHeight + when (content.panel) {
            IslandPanel.Controls -> ControlRowHeight * (if (island.controls.torchAvailable) 3 else 2) + 12.dp
            IslandPanel.Shortcuts -> ShortcutsBodyHeight
        }
        is IslandContent.Event -> {
            if (!content.expanded) return compactBox(g, state.size)
            val event = content.event as? IslandEvent.Notification
            val buttons = event != null && (event.actions.isNotEmpty() || event.reply != null)
            val extra = when {
                island.replying -> ReplyFieldHeight
                buttons -> NotificationActionsHeight
                else -> 0.dp
            }
            g.expandedWidth to g.pillHeight + NotificationBodyHeight + extra
        }
    }
    val minCenter = IslandGeometry.EdgeMargin + w / 2
    val maxCenter = max(minCenter, g.screenWidth - IslandGeometry.EdgeMargin - w / 2)
    return IslandBox(w, h, g.cameraCenterX.coerceIn(minCenter, maxCenter))
}

/**
 * A compact island: one symbol on each side of the camera. If the camera is too close to a screen
 * edge for a symbol to fit on that side, the island grows the other way and both symbols go there.
 */
private fun compactBox(g: IslandGeometry, size: IslandSize): IslandBox {
    val symbol = SymbolSize * size.scale
    val side = symbol + SymbolPadding + SymbolGap
    val minLeft = IslandGeometry.EdgeMargin
    val maxRight = g.screenWidth - IslandGeometry.EdgeMargin
    val cameraLeft = g.cameraCenterX - g.cameraWidth / 2
    val cameraRight = g.cameraCenterX + g.cameraWidth / 2
    // Room for both symbols on one side of the camera.
    val bothSides = side + symbol + SymbolsTogether
    var left = cameraLeft - side
    var right = cameraRight + side
    if (left < minLeft) {
        left = minLeft
        right = max(right, cameraRight + bothSides)
    } else if (right > maxRight) {
        right = maxRight
        left = max(minLeft, min(left, cameraLeft - bothSides))
    }
    return IslandBox(right - left, g.pillHeight, (left + right) / 2)
}

/**
 * Content split around the camera: something on the left of the lens, something on the right.
 * If the camera is too close to one end of the island (off-center cameras), both go on the other side.
 */
@Composable
internal fun SplitAroundCamera(
    geometry: IslandGeometry,
    expanded: Boolean,
    left: @Composable () -> Unit,
    right: @Composable () -> Unit,
) {
    val padding = if (expanded) 18.dp else SymbolPadding
    val gap = if (expanded) 6.dp else SymbolGap
    val minSpace = if (expanded) 16.dp else LocalSymbolSize.current * 0.75f
    val cameraX = LocalCameraX.current
    val modifier = if (expanded) Modifier.fillMaxWidth().height(geometry.pillHeight) else Modifier.fillMaxSize()
    BoxWithConstraints(modifier) {
        val leftSpace = (cameraX - geometry.cameraWidth / 2 - gap - padding).coerceAtLeast(0.dp)
        val rightSpace = (maxWidth - cameraX - geometry.cameraWidth / 2 - gap - padding).coerceAtLeast(0.dp)
        val leftSide = Modifier.align(Alignment.CenterStart).padding(start = padding).width(leftSpace)
        val rightSide = Modifier.align(Alignment.CenterEnd).padding(end = padding).width(rightSpace)
        val together = if (expanded) 8.dp else SymbolsTogether
        // A card's header spreads its two ends apart; compact symbols stay side by side.
        val arrangement = if (expanded) Arrangement.SpaceBetween else Arrangement.Start
        when {
            leftSpace >= minSpace && rightSpace >= minSpace -> {
                Box(leftSide, contentAlignment = Alignment.CenterStart) { left() }
                Box(rightSide, contentAlignment = Alignment.CenterEnd) { right() }
            }
            leftSpace < minSpace -> Row(rightSide, horizontalArrangement = arrangement, verticalAlignment = Alignment.CenterVertically) {
                left()
                Spacer(Modifier.width(together))
                Box(Modifier.weight(1f, fill = false)) { right() }
            }
            else -> Row(leftSide, horizontalArrangement = arrangement, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f, fill = false)) { left() }
                Spacer(Modifier.width(together))
                right()
            }
        }
    }
}
