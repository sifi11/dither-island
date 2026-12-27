package dev.sifi11.materialisland.service

import android.content.Context
import android.graphics.Bitmap
import androidx.core.graphics.drawable.toBitmap
import dev.sifi11.materialisland.island.Shortcut
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

/** The apps for the quick launch card, looked up off the main thread; ones that were uninstalled are skipped. */
internal suspend fun resolveShortcuts(context: Context, packages: List<String>): List<Shortcut> = withContext(Dispatchers.IO) {
    packages.mapNotNull { pkg -> InstalledApp.find(context, pkg)?.let { Shortcut(pkg, it.label, it.icon) } }
}
