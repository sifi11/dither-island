package dev.sifi11.materialisland.island

import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Where the front camera is: the spot the island grows out of.
 *
 * @param xFraction horizontal center of the camera, as a fraction of the screen's width (0 = left edge).
 * @param centerY vertical center of the camera, from the top of the screen.
 */
data class CameraSpot(val xFraction: Float, val centerY: Dp, val width: Dp, val height: Dp = width) {
    companion object {
        val SizeRange = 6f..60f
        val DownRange = 0f..60f

        /** The camera cutout Android reports for the current window, or the middle of the status bar if there is none. */
        fun detect(windowManager: WindowManager, density: Float): CameraSpot {
            val metrics = windowManager.currentWindowMetrics
            val bounds = metrics.bounds
            val cutout = metrics.windowInsets.displayCutout?.boundingRectTop?.takeUnless { it.isEmpty }
            val statusBar = metrics.windowInsets.getInsets(WindowInsets.Type.statusBars()).top
            if (cutout == null) {
                return CameraSpot(0.5f, (statusBar / 2f / density).dp, 16.dp)
            }
            return CameraSpot(
                xFraction = (cutout.exactCenterX() - bounds.left) / bounds.width().coerceAtLeast(1),
                centerY = (cutout.exactCenterY() / density).dp,
                width = (cutout.width() / density).dp,
                height = (cutout.height() / density).dp,
            )
        }
    }
}

/** Measurements derived from the device's camera cutout. All x positions are from the screen's left edge. */
data class IslandGeometry(
    /** Width of the camera hole/notch the capsule wraps around. */
    val cameraWidth: Dp,
    /** Horizontal center of the camera. Not always the middle of the screen. */
    val cameraCenterX: Dp,
    /** Height of the resting capsule; also the height of the "camera row" when expanded. */
    val pillHeight: Dp,
    val screenWidth: Dp,
) {
    /** Width of the island when fully expanded: a card, not a banner across the screen. */
    val expandedWidth: Dp get() = minOf(screenWidth - EdgeMargin * 2, screenWidth * 0.8f, MaxExpandedWidth)

    companion object {
        val EdgeMargin = 8.dp
        val MaxExpandedWidth = 320.dp
        val Default = IslandGeometry(cameraWidth = 24.dp, cameraCenterX = 196.dp, pillHeight = 32.dp, screenWidth = 392.dp)

        /** Tallest the resting capsule gets, however tall the camera cutout is. */
        val MaxPillHeight = 40.dp

        /** Sizes the island to wrap around [camera], on screen and in the app's preview alike. */
        fun around(camera: CameraSpot, screenWidth: Dp) = IslandGeometry(
            cameraWidth = camera.width,
            cameraCenterX = screenWidth * camera.xFraction,
            pillHeight = (camera.height + 10.dp).coerceIn(28.dp, MaxPillHeight),
            screenWidth = screenWidth,
        )
    }
}
