package dev.sifi11.materialisland.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import design.dither.components.*
import design.dither.theme.*
import dev.sifi11.materialisland.island.*
import dev.sifi11.materialisland.update.LauncherLink
import dev.sifi11.materialisland.update.LookLink

/** The look of the app, kept in step with the settings so changes show at once, wherever they're made. */
@Stable
internal class AppLook(private val context: Context, private val prefs: IslandPrefs) {
    var current by mutableStateOf(prefs.look); private set
    var matching by mutableStateOf(prefs.matchLauncher); private set

    /** Reads the look from the settings again, after one changed. */
    fun read() {
        current = prefs.look
        matching = prefs.matchLauncher
    }

    /** Changes the look, in the launcher too while matching it. */
    fun choose(look: Look) {
        // Its look is known from last time before it has answered.
        val shared = matching && (LauncherLink.look.value == LookLink.Linked || prefs.launcherLook != null)
        if (shared) LauncherLink.pushLook(context, look) else prefs.ownLook = look
    }

    fun match(launcher: Boolean) {
        prefs.matchLauncher = launcher
        if (launcher) LauncherLink.refreshLook(context)
    }
}
