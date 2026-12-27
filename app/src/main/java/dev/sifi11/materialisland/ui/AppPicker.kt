package dev.sifi11.materialisland.ui

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import design.dither.components.*
import design.dither.theme.*
import dev.sifi11.materialisland.island.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class AppEntry(val packageName: String, val label: String, val icon: androidx.compose.ui.graphics.ImageBitmap)

/** Every launchable app, with a search box. Labels and icons load off the main thread. */
@Composable
internal fun AppPicker(exclude: Set<String>, onPick: (String) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val apps by produceState<List<AppEntry>?>(null) {
        value = withContext(Dispatchers.Default) {
            val pm = context.packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(launcher, 0)
                .distinctBy { it.activityInfo.packageName }
                .map { AppEntry(it.activityInfo.packageName, it.loadLabel(pm).toString(), it.loadIcon(pm).toBitmap(96, 96).asImageBitmap()) }
                .sortedBy { it.label.lowercase() }
        }
    }
    Text("Add an app", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = Dither.type.headline, color = Dither.colors.text)
    DitherTextField(query, { query = it }, "Search apps", Modifier.padding(horizontal = 16.dp).fillMaxWidth(), leading = Icons.Rounded.Search)
    Spacer(Modifier.height(8.dp))
    val list = apps
    if (list == null) {
        Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
    } else {
        val shown = list.filter { it.packageName !in exclude && it.label.contains(query.trim(), ignoreCase = true) }
        LazyColumn(Modifier.heightIn(max = 380.dp)) {
            items(shown, key = { it.packageName }) { app ->
                ListRow(app.label, onClick = { onPick(app.packageName) }, leading = { Image(app.icon, null, Modifier.size(40.dp)) })
            }
        }
    }
    Spacer(Modifier.height(12.dp))
}
