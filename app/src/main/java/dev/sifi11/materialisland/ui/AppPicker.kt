package dev.sifi11.materialisland.ui

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import design.dither.components.*
import design.dither.theme.*
import dev.sifi11.materialisland.island.*
import dev.sifi11.materialisland.update.LauncherLink
import dev.sifi11.materialisland.update.LinuxApps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class AppEntry(val app: QuickApp, val label: String, val icon: Bitmap? = null, val terminal: Boolean = false)

/**
 * Every launchable app, and Dither Launcher's Linux apps among them, with a search box. Labels and icons load
 * off the main thread. [exclude] has the [QuickApp.key]s of apps to leave out.
 */
@Composable
internal fun AppPicker(exclude: Set<String>, onPick: (QuickApp) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val apps by produceState<List<AppEntry>?>(null) {
        value = withContext(Dispatchers.Default) {
            val pm = context.packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(launcher, 0)
                .distinctBy { it.activityInfo.packageName }
                .map { AppEntry(QuickApp.Android(it.activityInfo.packageName), it.loadLabel(pm).toString(), it.loadIcon(pm).toBitmap(96, 96)) }
        }
    }
    // Apart from Android's, so that those needn't wait for the launcher to start.
    val linux by produceState<LinuxApps?>(null) { value = LauncherLink.linuxApps(context) }
    Text("Add an app", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = Dither.type.headline, color = Dither.colors.text)
    DitherTextField(query, { query = it }, "Search apps", Modifier.padding(horizontal = 16.dp).fillMaxWidth(), leading = Icons.Rounded.Search)
    if (linux == LinuxApps.TooOld) {
        Text(
            "Update Dither Launcher to add Linux apps.", Modifier.padding(horizontal = 20.dp).padding(top = 8.dp),
            style = Dither.type.small, color = Dither.colors.textSecondary,
        )
    }
    Spacer(Modifier.height(8.dp))
    val list = remember(apps, linux) {
        val fromLauncher = (linux as? LinuxApps.Listed)?.apps.orEmpty().map { AppEntry(QuickApp.Linux(it.id), it.label, terminal = it.terminal) }
        apps?.let { (it + fromLauncher).sortedBy { app -> app.label.lowercase() } }
    }
    if (list == null) {
        Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
    } else {
        val shown = list.filter { it.app.key !in exclude && it.label.contains(query.trim(), ignoreCase = true) }
        LazyColumn(Modifier.heightIn(max = 380.dp)) {
            items(shown, key = { it.app.key }) { entry ->
                val app = entry.app
                val icon by produceState(entry.icon) { if (app is QuickApp.Linux) value = LauncherLink.linuxIcon(context, app.id) }
                ListRow(
                    entry.label, onClick = { onPick(app) },
                    leading = { AppIcon(app, icon, entry.terminal) },
                    trailing = if (app is QuickApp.Linux) ({ Overline("Linux", Modifier.padding(end = 12.dp)) }) else null,
                )
            }
        }
    }
    Spacer(Modifier.height(12.dp))
}
