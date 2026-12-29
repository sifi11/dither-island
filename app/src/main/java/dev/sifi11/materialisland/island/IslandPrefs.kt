package dev.sifi11.materialisland.island

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import design.dither.theme.DitherPalette
import design.dither.theme.ThemeMode
import kotlin.reflect.KProperty

/** How much room the compact island takes beside the camera. */
enum class IslandSize(val scale: Float) { Small(0.85f), Medium(1f), Large(1.2f) }

/** How quickly the island springs open and shut: scales the springs' stiffness. */
enum class AnimationSpeed(val stiffness: Float) { Relaxed(0.6f), Normal(1f), Brisk(1.6f) }

/** What a gesture on the resting island opens. */
enum class IdleGesture { Controls, Shortcuts, Nothing }

/** User settings, shared by the app and the overlay service. */
class IslandPrefs(context: Context) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE)

    /** Calls [onChange] with the key of each setting that changes, wherever it's changed, until the result is closed. */
    fun follow(onChange: (key: String?) -> Unit): AutoCloseable {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> onChange(key) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        // SharedPreferences only holds its listeners weakly; whoever holds this holds the listener.
        return AutoCloseable { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    var notifications by Flag(KEY_NOTIFICATIONS)
    var media by Flag(KEY_MEDIA)
    var charging by Flag(KEY_CHARGING)
    var bluetooth by Flag(KEY_BLUETOOTH)
    var unlock by Flag(KEY_UNLOCK)
    var lowBattery by Flag(KEY_LOW_BATTERY)
    var ringer by Flag(KEY_RINGER)
    /** Downloads and other ongoing progress stay on the island while they run. */
    var progress by Flag(KEY_PROGRESS)
    /** Notifications with a reply button can be answered from the island. */
    var replies by Flag(KEY_REPLIES)

    /** The Dither palette for the app and the island's cards. */
    var palette: DitherPalette
        get() = DitherPalette.entries.getOrElse(prefs.getInt(KEY_PALETTE, 0)) { DitherPalette.SLATE }
        set(value) = prefs.edit { putInt(KEY_PALETTE, value.ordinal) }

    /** Light or dark for the app. The island itself is always dark, to blend with the camera. */
    var themeMode: ThemeMode
        get() = ThemeMode.entries.getOrElse(prefs.getInt(KEY_THEME_MODE, 0)) { ThemeMode.SYSTEM }
        set(value) = prefs.edit { putInt(KEY_THEME_MODE, value.ordinal) }

    /** 0..1: how strong the pixel (dither) layer is; 0 turns it off. */
    var ditherIntensity: Float
        get() = prefs.getFloat(KEY_DITHER, 1f)
        set(value) = prefs.edit { putFloat(KEY_DITHER, value.coerceIn(0f, 1f)) }

    /** Wear Dither Launcher's theme instead of [ownLook], which is kept for when this is turned off. */
    var matchLauncher by Flag(KEY_MATCH_LAUNCHER)

    /** The launcher's theme when last heard from, so the island opens in it without waiting; null without a launcher. */
    var launcherLook: Look?
        get() = Look.read(prefs.getString(KEY_LAUNCHER_LOOK, null).orEmpty())
        set(value) { if (value != launcherLook) prefs.edit { putString(KEY_LAUNCHER_LOOK, value?.save()) } }

    /** The theme chosen in this app. */
    var ownLook: Look
        get() = Look(palette, themeMode, ditherIntensity)
        set(value) { palette = value.palette; themeMode = value.mode; ditherIntensity = value.dither }

    /** The theme to draw with. */
    val look: Look get() = launcherLook?.takeIf { matchLauncher } ?: ownLook

    var animationSpeed: AnimationSpeed
        get() = AnimationSpeed.entries.getOrElse(prefs.getInt(KEY_ANIMATION_SPEED, 1)) { AnimationSpeed.Normal }
        set(value) = prefs.edit { putInt(KEY_ANIMATION_SPEED, value.ordinal) }

    /** What tapping the resting island opens (it must be always visible to be tapped). */
    var idleTap: IdleGesture
        get() = IdleGesture.entries.getOrElse(prefs.getInt(KEY_IDLE_TAP, 0)) { IdleGesture.Controls }
        set(value) = prefs.edit { putInt(KEY_IDLE_TAP, value.ordinal) }

    /** What long-pressing or double-tapping the resting island opens. */
    var idleLongPress: IdleGesture
        get() = IdleGesture.entries.getOrElse(prefs.getInt(KEY_IDLE_LONG_PRESS, 1)) { IdleGesture.Shortcuts }
        set(value) = prefs.edit { putInt(KEY_IDLE_LONG_PRESS, value.ordinal) }

    /** The [QuickApp.key]s of the apps on the quick launch card, in order; at most [MaxShortcuts]. */
    var shortcuts: List<String>
        get() = prefs.getString(KEY_SHORTCUTS, null)?.split(',')?.filter { it.isNotBlank() } ?: emptyList()
        set(value) = prefs.edit { putString(KEY_SHORTCUTS, value.distinct().take(MaxShortcuts).joinToString(",")) }

    /** Keep a small black capsule around the camera even when nothing is happening. */
    var alwaysVisible by Flag(KEY_ALWAYS_VISIBLE, default = false)

    /** Hide Android's own notification pop-ups while the island shows notifications instead. */
    var replaceSystemPopups by Flag(KEY_REPLACE_POPUPS, default = false)

    /** Set while this app has turned the system pop-ups off, so they can be turned back on even after a crash. */
    var popupsSuppressed by Flag(KEY_POPUPS_SUPPRESSED, default = false)

    var size: IslandSize
        get() = IslandSize.entries.getOrElse(prefs.getInt(KEY_SIZE, 1)) { IslandSize.Medium }
        set(value) = prefs.edit { putInt(KEY_SIZE, value.ordinal) }

    /** Place the island at [customCamera] instead of the camera cutout Android reports. */
    var cameraCustom by Flag(KEY_CAMERA_CUSTOM, default = false)

    /** The camera position the user set by hand; null until they've set one. */
    var customCamera: CameraSpot?
        get() {
            val x = prefs.getFloat(KEY_CAMERA_X, -1f).takeIf { it >= 0f } ?: return null
            return CameraSpot(x, prefs.getFloat(KEY_CAMERA_Y, 16f).dp, prefs.getFloat(KEY_CAMERA_SIZE, 16f).dp)
        }
        set(value) = prefs.edit {
            if (value == null) {
                remove(KEY_CAMERA_X); remove(KEY_CAMERA_Y); remove(KEY_CAMERA_SIZE)
            } else {
                putFloat(KEY_CAMERA_X, value.xFraction.coerceIn(0f, 1f))
                putFloat(KEY_CAMERA_Y, value.centerY.value)
                putFloat(KEY_CAMERA_SIZE, value.width.value)
            }
        }

    /** Where the island should grow from: the custom spot when it's switched on, otherwise [detected]. */
    fun camera(detected: CameraSpot): CameraSpot = customCamera?.takeIf { cameraCustom } ?: detected

    fun allows(event: IslandEvent): Boolean = when (event) {
        is IslandEvent.Notification -> notifications
        is IslandEvent.Charging -> charging
        is IslandEvent.Bluetooth -> bluetooth
        is IslandEvent.Unlocked -> unlock
        is IslandEvent.LowBattery -> lowBattery
        is IslandEvent.Ringer -> ringer
    }

    private inner class Flag(private val key: String, private val default: Boolean = true) {
        operator fun getValue(owner: IslandPrefs, property: KProperty<*>) = prefs.getBoolean(key, default)
        operator fun setValue(owner: IslandPrefs, property: KProperty<*>, value: Boolean) =
            prefs.edit { putBoolean(key, value) }
    }

    companion object {
        const val KEY_NOTIFICATIONS = "notifications"
        const val KEY_MEDIA = "media"
        const val KEY_CHARGING = "charging"
        const val KEY_BLUETOOTH = "bluetooth"
        const val KEY_UNLOCK = "unlock"
        const val KEY_LOW_BATTERY = "low_battery"
        const val KEY_RINGER = "ringer"
        const val KEY_PROGRESS = "progress"
        const val KEY_REPLIES = "replies"
        const val KEY_PALETTE = "palette"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_DITHER = "dither"
        const val KEY_MATCH_LAUNCHER = "match_launcher"
        const val KEY_LAUNCHER_LOOK = "launcher_look"
        const val KEY_ANIMATION_SPEED = "animation_speed"
        const val KEY_IDLE_TAP = "idle_tap"
        const val KEY_IDLE_LONG_PRESS = "idle_long_press"
        const val KEY_SHORTCUTS = "shortcuts"
        const val MaxShortcuts = 6
        /** Kept from the old "show idle pill" switch so existing choices carry over. */
        const val KEY_ALWAYS_VISIBLE = "idle_pill"
        const val KEY_SIZE = "size"
        const val KEY_REPLACE_POPUPS = "replace_popups"
        const val KEY_POPUPS_SUPPRESSED = "popups_suppressed"
        const val KEY_CAMERA_CUSTOM = "camera_custom"
        const val KEY_CAMERA_X = "camera_x"
        const val KEY_CAMERA_Y = "camera_y"
        const val KEY_CAMERA_SIZE = "camera_size"
        val CameraKeys = setOf(KEY_CAMERA_CUSTOM, KEY_CAMERA_X, KEY_CAMERA_Y, KEY_CAMERA_SIZE)
    }
}
