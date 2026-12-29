package dev.sifi11.materialisland.island

import androidx.compose.runtime.*
import design.dither.theme.DitherPalette

/** How the island looks and where it sits; what it shows is up to [IslandBehavior]. Set by the overlay service (or the in-app preview). */
@Stable
class IslandUiState {
    var geometry by mutableStateOf(IslandGeometry.Default)
    var alwaysVisible by mutableStateOf(false)
    var size by mutableStateOf(IslandSize.Medium)
    /** True in landscape, where there is no camera at the top to grow out of. */
    var hidden by mutableStateOf(false)

    var palette by mutableStateOf(DitherPalette.SLATE)
    var ditherIntensity by mutableFloatStateOf(1f)
    var animationSpeed by mutableStateOf(AnimationSpeed.Normal)
    /** What tapping, and long-pressing or double-tapping, the resting island opens. */
    var idleTap by mutableStateOf(IdleGesture.Controls)
    var idleLongPress by mutableStateOf(IdleGesture.Shortcuts)
    /** Whether the resting island answers taps (it does when it's always visible and a gesture is set). */
    val idleTouchable: Boolean get() = idleTap != IdleGesture.Nothing || idleLongPress != IdleGesture.Nothing
    /** The apps chosen for the quick launch card, which leaves out the unavailable ones. */
    var shortcuts by mutableStateOf(emptyList<Shortcut>())

    /**
     * Takes over everything here that is a setting, at once and again whenever one changes. Not [shortcuts],
     * which take a while to look up, nor [geometry], which also depends on the screen.
     */
    fun read(prefs: IslandPrefs) {
        alwaysVisible = prefs.alwaysVisible
        size = prefs.size
        // The look's light or dark mode is for the app only, as the island is always dark.
        prefs.look.let { palette = it.palette; ditherIntensity = it.dither }
        animationSpeed = prefs.animationSpeed
        idleTap = prefs.idleTap
        idleLongPress = prefs.idleLongPress
    }

    /** On screen as a capsule that may stay for hours: always visible, or beside music or a download. */
    fun resting(island: IslandBehavior): Boolean =
        !hidden && !island.placing && !island.expanded && (island.content != IslandContent.Idle || alwaysVisible)

    /** Whether the island answers touches, rather than letting them through. */
    fun interactive(island: IslandBehavior): Boolean =
        !hidden && (island.content != IslandContent.Idle || (idleTouchable && alwaysVisible))

    /** Whether a gesture on the resting island opens a card for [gesture]: only while it's always visible. */
    fun canOpen(gesture: IdleGesture): Boolean =
        alwaysVisible && gesture != IdleGesture.Nothing && (idleTap == gesture || idleLongPress == gesture)
}
