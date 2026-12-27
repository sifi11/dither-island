package dev.sifi11.materialisland.service

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.*
import android.view.WindowManager.LayoutParams as WindowParams
import android.widget.FrameLayout
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.savedstate.*
import dev.sifi11.materialisland.island.*
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The window the island is drawn in, over everything else. It stays on the camera through rotation and
 * display changes (setting [IslandUiState.geometry] and [IslandUiState.hidden]), wraps the island exactly so
 * touches beside it still reach the status bar, takes touches and the keyboard only while the island wants
 * them, and drifts against burn-in (see [PixelShift]).
 *
 * Used from the main thread, once: [open], then [close].
 *
 * @param context the accessibility service, as only its windows may be placed there.
 * @param cameraFor where to sit, given the camera Android reports.
 */
internal class IslandWindow(
    private val context: Context,
    private val state: IslandUiState,
    private val island: IslandBehavior,
    private val cameraFor: (detected: CameraSpot) -> CameraSpot,
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val density get() = context.resources.displayMetrics.density
    private val owner = Owner()
    private var root: FrameLayout? = null
    private val pixelShift = PixelShift(density)
    /** The window's true position, before [pixelShift]. */
    private var trueX = 0
    private var trueY = 0

    private val params = WindowParams(
        WindowParams.WRAP_CONTENT,
        WindowParams.WRAP_CONTENT,
        WindowParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowParams.FLAG_NOT_FOCUSABLE or WindowParams.FLAG_NOT_TOUCHABLE or WindowParams.FLAG_LAYOUT_IN_SCREEN or
            WindowParams.FLAG_LAYOUT_NO_LIMITS or WindowParams.FLAG_WATCH_OUTSIDE_TOUCH or
            // Without this, the window would swallow every touch on screen while it's focusable for a reply.
            WindowParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = WindowParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        title = "DitherIsland"
    }

    /** Rotation, resolution or cutout changes move the camera, so re-measure. */
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) = if (displayId == Display.DEFAULT_DISPLAY) measure() else Unit
    }

    /** Puts the island on screen. What keeps the window in step with it ends with [scope]. */
    fun open(scope: CoroutineScope) {
        attach()
        context.getSystemService(DisplayManager::class.java).registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        scope.launch { shiftPixels() }
        scope.launch { snapshotFlow { state.interactive(island) }.distinctUntilChanged().collect(::setTouchable) }
        scope.launch { snapshotFlow { island.replying }.distinctUntilChanged().collect(::setTakesKeyboard) }
    }

    fun close() {
        context.getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayListener)
        root?.let { runCatching { windowManager.removeView(it) } }
        root = null
        owner.end()
    }

    private fun attach() {
        owner.begin()
        val container = object : FrameLayout(context) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                if (ev.actionMasked != MotionEvent.ACTION_OUTSIDE) return super.dispatchTouchEvent(ev)
                island.onOutsideTouch()
                return false
            }
        }
        container.addView(ComposeView(context).apply {
            setContent { Island(state, island, onBoundsChanged = ::fitTo) }
        })
        container.setViewTreeLifecycleOwner(owner)
        container.setViewTreeSavedStateRegistryOwner(owner)

        measure()
        // The token can already be gone if Android is unbinding the service (app update, permission change);
        // it binds again moments later, so skip this time rather than crash.
        runCatching { windowManager.addView(container, params) }
            .onSuccess { root = container }
            .onFailure { Log.w(TAG, "Couldn't add the island window", it) }
    }

    /** The user moved the camera spot: lines the island up with it from its true position; it drifts on from there. */
    fun realign() {
        pixelShift.reset()
        measure()
    }

    /** Centers the island on the camera and sizes it to wrap around it. */
    fun measure() {
        val bounds = windowManager.currentWindowMetrics.bounds
        state.hidden = bounds.width() > bounds.height()

        val camera = cameraFor(CameraSpot.detect(windowManager, density))
        val geometry = IslandGeometry.around(camera, screenWidth = (bounds.width() / density).dp)
        state.geometry = geometry
        trueY = ((camera.centerY - geometry.pillHeight / 2).coerceAtLeast(2.dp).value * density).roundToInt()
        move()
        relayout()
    }

    /**
     * Follows the island as it grows, shrinks and slides. Sizes are explicit rather than WRAP_CONTENT
     * because Android caps wrap-content overlay windows at the 320dp dialog width.
     */
    private fun fitTo(left: Dp, width: Dp, height: Dp) {
        trueX = (left.value * density).roundToInt()
        val x = trueX + pixelShift.x
        val w = ceil(width.value * density).toInt().coerceAtLeast(1)
        val h = ceil(height.value * density).toInt().coerceAtLeast(1)
        if (params.x == x && params.width == w && params.height == h) return
        params.x = x; params.width = w; params.height = h
        relayout()
    }

    private suspend fun shiftPixels() {
        val power = context.getSystemService(PowerManager::class.java)
        while (true) {
            delay(PixelShift.StepMs)
            if (!state.resting(island) || !power.isInteractive) continue
            pixelShift.step()
            move()
            relayout()
        }
    }

    private fun setTouchable(touchable: Boolean) {
        setFlag(WindowParams.FLAG_NOT_TOUCHABLE, !touchable)
        relayout()
    }

    /** The window is normally not focusable, so it never steals the keyboard; a reply field needs it to. */
    private fun setTakesKeyboard(takes: Boolean) {
        setFlag(WindowParams.FLAG_NOT_FOCUSABLE, !takes)
        params.softInputMode = if (takes) {
            WindowParams.SOFT_INPUT_STATE_VISIBLE or WindowParams.SOFT_INPUT_ADJUST_NOTHING
        } else WindowParams.SOFT_INPUT_STATE_UNSPECIFIED
        relayout()
    }

    private fun setFlag(flag: Int, on: Boolean) {
        params.flags = if (on) params.flags or flag else params.flags and flag.inv()
    }

    private fun move() {
        params.x = trueX + pixelShift.x
        params.y = trueY + pixelShift.y
    }

    private fun relayout() {
        val view = root ?: return
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    /** Compose needs a lifecycle and saved-state owner; a window added from a service has neither. */
    private class Owner : SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val savedState = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry get() = savedState.savedStateRegistry

        fun begin() {
            savedState.performRestore(null)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }

        fun end() = registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    }

    private companion object { const val TAG = "IslandWindow" }
}
