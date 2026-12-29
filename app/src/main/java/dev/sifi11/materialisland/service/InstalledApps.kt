package dev.sifi11.materialisland.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.graphics.drawable.toBitmap
import dev.sifi11.materialisland.island.QuickApp
import dev.sifi11.materialisland.island.Shortcut
import dev.sifi11.materialisland.update.LauncherLink
import dev.sifi11.materialisland.update.LinuxApps
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/** An installed app's name and icon, as the island shows them; null when it isn't installed (or isn't visible to this app). */
internal class InstalledApp private constructor(val label: String, loadIcon: () -> Bitmap?) {
    /** Loaded when first asked for, as not every use shows it; null when it can't be. */
    val icon: Bitmap? by lazy(loadIcon)

    companion object {
        fun find(context: Context, packageName: String): InstalledApp? {
            val pm = context.packageManager
            val info = runCatching { pm.getApplicationInfo(packageName, 0) }.getOrNull() ?: return null
            return InstalledApp(pm.getApplicationLabel(info).toString()) {
                runCatching { pm.getApplicationIcon(info).toBitmap(96, 96) }.getOrNull()
            }
        }
    }
}

/**
 * The chosen quick launch apps, looked up off the main thread, and again whenever apps come or go. Ones that
 * aren't there any more stay in the list as unavailable. Linux apps show as they were last seen until the
 * launcher answers, which can take a while after a restart.
 */
internal fun followShortcuts(context: Context, keys: List<String>): Flow<List<Shortcut>> = flow {
    val apps = keys.map(QuickApp::of)
    val linux = apps.filterIsInstance<QuickApp.Linux>()
    val seen = SeenLinuxApps(context)
    fun resolve(answer: LinuxApps?) = apps.map { app ->
        when (app) {
            is QuickApp.Android -> InstalledApp.find(context, app.packageName)?.let { Shortcut(app, it.label, it.icon) }
                ?: Shortcut(app, app.packageName, null, available = false)
            is QuickApp.Linux -> linuxShortcut(app, answer, seen[app])
        }
    }

    val changes = Channel<Unit>(Channel.CONFLATED)
    val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // An update removes the app and adds it again; only the second says how it ended.
            if (!(intent.action == Intent.ACTION_PACKAGE_REMOVED && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false))) changes.trySend(Unit)
        }
    }
    val filter = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply { addAction(Intent.ACTION_PACKAGE_REMOVED); addDataScheme("package") }
    ContextCompat.registerReceiver(context, packages, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    var watching: AutoCloseable? = null
    try {
        if (linux.isNotEmpty()) emit(resolve(null))
        while (true) {
            if (linux.isEmpty()) emit(resolve(null)) else {
                // Before asking, so that no change after the answer is missed. Refused without a launcher; tried again next time.
                if (watching == null) watching = LauncherLink.watchLinuxApps(context) { changes.trySend(Unit) }
                val answer = LauncherLink.linuxApps(context)
                val shortcuts = resolve(answer).map { shortcut ->
                    val app = shortcut.app
                    if (app !is QuickApp.Linux || answer !is LinuxApps.Listed || !shortcut.available) shortcut
                    else shortcut.copy(icon = LauncherLink.linuxIcon(context, app.id) ?: shortcut.icon)
                }
                if (answer.settled) seen.keep(shortcuts)
                emit(shortcuts)
            }
            changes.receive()
        }
    } finally {
        context.unregisterReceiver(packages)
        watching?.close()
    }
}.flowOn(Dispatchers.IO)

/**
 * A chosen Linux app, given the launcher's [answer] (null before there is one) and how the app was [last] seen.
 * Only a launcher that lists its apps, or no launcher at all, can say that an app is gone.
 */
internal fun linuxShortcut(app: QuickApp.Linux, answer: LinuxApps?, last: Shortcut?): Shortcut {
    val known = last ?: Shortcut(app, app.id, null)
    return when (answer) {
        is LinuxApps.Listed -> answer.apps.firstOrNull { it.id == app.id }
            ?.let { known.copy(label = it.label, terminal = it.terminal, available = true) }
            ?: known.copy(available = false)
        LinuxApps.NoLauncher -> known.copy(available = false)
        LinuxApps.TooOld, LinuxApps.Unknown, null -> known
    }
}

/** The chosen Linux apps' names and icons as the launcher last gave them, kept for when it can't be asked. */
private class SeenLinuxApps(context: Context) {
    // Apart from the settings, which are read all over again whenever one of them changes.
    private val prefs = context.getSharedPreferences("linux_apps", Context.MODE_PRIVATE)

    operator fun get(app: QuickApp.Linux): Shortcut? {
        val label = prefs.getString("${app.key}/label", null) ?: return null
        val icon = prefs.getString("${app.key}/icon", null)?.let { text ->
            runCatching { Base64.decode(text, Base64.NO_WRAP).let { BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull()
        }
        return Shortcut(app, label, icon, prefs.getBoolean("${app.key}/available", true), prefs.getBoolean("${app.key}/terminal", false))
    }

    /** Keeps the Linux apps among [shortcuts], and forgets all others. */
    fun keep(shortcuts: List<Shortcut>) = prefs.edit {
        clear()
        for (shortcut in shortcuts) {
            val key = (shortcut.app as? QuickApp.Linux)?.key ?: continue
            putString("$key/label", shortcut.label)
            putBoolean("$key/available", shortcut.available)
            putBoolean("$key/terminal", shortcut.terminal)
            shortcut.icon?.let { icon ->
                val png = ByteArrayOutputStream().also { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
                putString("$key/icon", Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP))
            }
        }
    }
}
