package dev.sifi11.materialisland.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.os.BundleCompat
import dev.sifi11.materialisland.island.IslandPrefs
import dev.sifi11.materialisland.island.Look
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** How far Dither Launcher is with updating this app. */
data class LauncherUpdate(
    val state: State,
    val version: String = "",
    val fraction: Float = 0f,
    val size: Long = 0,
    val message: String = "",
) {
    enum class State { Idle, Checking, Current, Available, Downloading, Ready, Installing, Failed }

    companion object {
        /** Null for a state this version doesn't know. */
        fun of(state: String?, version: String?, fraction: Float, size: Long, message: String?): LauncherUpdate? {
            val s = State.entries.firstOrNull { it.name.equals(state, ignoreCase = true) } ?: return null
            return LauncherUpdate(s, version.orEmpty(), fraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f, size, message.orEmpty())
        }
    }
}

/** A program in the launcher's Ubuntu that it can open, in a window or in its [terminal]. */
data class LinuxApp(val id: String, val label: String, val terminal: Boolean)

/** What the launcher says about its Linux apps. */
sealed interface LinuxApps {
    data object NoLauncher : LinuxApps
    /** It can't share them. */
    data object TooOld : LinuxApps
    /** It can't say right now, as while it sets Ubuntu up. */
    data object Unknown : LinuxApps
    data class Listed(val apps: List<LinuxApp>) : LinuxApps

    /** Whether an app that isn't listed is really gone. */
    val settled get() = this is Listed || this == NoLauncher
}

/** Whether there is a launcher to share a theme with. */
enum class LookLink { None, TooOld, Linked }

/**
 * The connection to Dither Launcher, which keeps this app up to date and shares its theme when both are
 * installed, as it does for Dither Keyboard. It is a content provider in the launcher, at
 * `<its package>.link`, which announces changes on its URI and takes these calls:
 *
 * - `update`, with `check`, `download` or nothing: answers with how far it is with updating this app.
 *   Without a launcher that has this, [Updater] does the work.
 * - `state`: the launcher's `palette`, `mode` and `dither`.
 * - `theme`, with the same three: changes the launcher's look, and answers like `state`.
 * - `apps`: its Linux apps as `apps`, each with an `id`, a `label` and whether it runs in a `terminal`, or
 *   without `apps` when it can't say. Icons are read from `icon/<id>`, and changes announced on `apps`.
 * - `open`, with an app's `id`: what opens it, as `intent`.
 *
 * The launcher's theme is kept in [IslandPrefs.launcherLook], where the app and the island both read it.
 * Everything about it here is used from the main thread; the calls themselves happen off it.
 */
object LauncherLink {
    private const val TAG = "LauncherLink"
    private val candidates = listOf("dev.sifi11.ditherlauncher", "dev.sifi11.ditherlauncher.debug")

    /** One call at a time, so an older answer never replaces a newer one. */
    private val calls = Mutex()
    private val _update = MutableStateFlow<LauncherUpdate?>(null)
    /** Null when there is no launcher that can update this app, or it hasn't said yet. */
    val update: StateFlow<LauncherUpdate?> = _update.asStateFlow()

    private val scope = MainScope()
    private val _look = MutableStateFlow(LookLink.None)
    val look: StateFlow<LookLink> = _look.asStateFlow()
    private var refreshing: Job? = null
    private var again = false
    /** Changes still on their way to the launcher, which are newer than what it says. */
    private var pushes = 0
    private var watched: String? = null
    private var lookObserver: ContentObserver? = null

    /** Reads the launcher's theme, and from then on follows it for as long as this process runs. */
    fun refreshLook(context: Context) {
        val app = context.applicationContext
        if (refreshing?.isActive == true) {
            again = true
            return
        }
        refreshing = scope.launch {
            do {
                again = false
                readLook(app)
            } while (again)
        }
    }

    private suspend fun readLook(app: Context) {
        val prefs = IslandPrefs(app)
        val target = launcher(app)
        if (target == null) {
            _look.value = LookLink.None
            prefs.launcherLook = null
            return
        }
        watchLook(app, target)
        val state = lookCall(app, target, "state")
        _look.value = if (state == null) LookLink.TooOld else LookLink.Linked
        if (state != null && pushes == 0) prefs.launcherLook = look(state)
    }

    /** Changes the shared look here at once, and in the launcher. */
    fun pushLook(context: Context, look: Look) {
        val app = context.applicationContext
        val prefs = IslandPrefs(app)
        prefs.launcherLook = look
        pushes++
        scope.launch {
            val target = launcher(app)
            val extras = Bundle().apply {
                putString("palette", look.palette.name)
                putString("mode", look.mode.name)
                putFloat("dither", look.dither)
            }
            val state = target?.let { lookCall(app, it, "theme", extras) }
            pushes--
            if (pushes > 0) return@launch
            if (state != null) {
                prefs.launcherLook = look(state)
                return@launch
            }
            // It answers but won't be changed: a launcher from before this app could do that. The choice stays, here only.
            if (target != null && lookCall(app, target, "state") != null) {
                prefs.ownLook = look
                prefs.matchLauncher = false
            }
            refreshLook(app)
        }
    }

    private fun watchLook(app: Context, target: String) {
        if (watched == target) return
        val observer = lookObserver ?: object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = refreshLook(app)
        }.also { lookObserver = it }
        app.contentResolver.unregisterContentObserver(observer)
        // Refused when the launcher is too old to have a link; tried again next time.
        watched = target.takeIf { runCatching { app.contentResolver.registerContentObserver(Uri.parse("content://$it.link"), true, observer) }.isSuccess }
    }

    private suspend fun lookCall(app: Context, target: String, method: String, extras: Bundle? = null) =
        calls.withLock { withContext(Dispatchers.IO) { call(app, target, method, extras = extras) } }

    private fun look(from: Bundle) = Look.of(from.getString("palette"), from.getString("mode"), from.getFloat("dither", 1f))

    /** Reads how far the launcher is, after asking it to do [action] if there is one. */
    private suspend fun ask(context: Context, action: String? = null) = calls.withLock {
        val target = launcher(context)
        _update.value = if (target == null) null else withContext(Dispatchers.IO) { call(context, target, "update", action)?.let(::read) }
    }

    suspend fun check(context: Context) = ask(context, "check")
    suspend fun download(context: Context) = ask(context, "download")

    /**
     * Looks for an update through the launcher and keeps [update] current until cancelled.
     * Returns at once when no launcher here can do that.
     */
    suspend fun follow(context: Context) {
        val target = launcher(context) ?: return ask(context)
        val changes = Channel<Unit>(Channel.CONFLATED)
        // No handler: it only passes the news on, which any thread may do.
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) { changes.trySend(Unit) }
        }
        val resolver = context.contentResolver
        // Refused when the launcher is too old to have a link.
        if (runCatching { resolver.registerContentObserver(Uri.parse("content://$target.link"), true, observer) }.isFailure) {
            _update.value = null
            return
        }
        try {
            ask(context)
            when (_update.value?.state) {
                null -> return
                // A check would drop an update that is already found or downloaded.
                LauncherUpdate.State.Idle, LauncherUpdate.State.Current, LauncherUpdate.State.Failed -> check(context)
                else -> Unit
            }
            for (change in changes) ask(context)
        } finally {
            resolver.unregisterContentObserver(observer)
        }
    }

    /** What opens the launcher to install the downloaded update. Android's questions appear over its screen. */
    fun installIntent(context: Context): Intent? = launcher(context)
        ?.let { context.packageManager.getLaunchIntentForPackage(it) }
        ?.putExtra("route", "island-update")

    suspend fun linuxApps(context: Context): LinuxApps = withContext(Dispatchers.IO) {
        val target = launcher(context) ?: return@withContext LinuxApps.NoLauncher
        val answer = call(context, target, "apps") ?: return@withContext LinuxApps.TooOld
        val apps = BundleCompat.getParcelableArrayList(answer, "apps", Bundle::class.java) ?: return@withContext LinuxApps.Unknown
        LinuxApps.Listed(apps.mapNotNull {
            val id = it.getString("id") ?: return@mapNotNull null
            LinuxApp(id, it.getString("label") ?: id, it.getBoolean("terminal"))
        })
    }

    /** Null for a Linux app without an icon that Android can show. */
    suspend fun linuxIcon(context: Context, id: String): Bitmap? = withContext(Dispatchers.IO) {
        val target = launcher(context) ?: return@withContext null
        val uri = Uri.Builder().scheme("content").authority("$target.link").appendPath("icon").appendPath(id).build()
        runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val scale = 96f / maxOf(info.size.width, info.size.height)
                decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull()
    }

    /** What opens a Linux app; null when it's gone. */
    suspend fun linuxAppIntent(context: Context, id: String): PendingIntent? = withContext(Dispatchers.IO) {
        val target = launcher(context) ?: return@withContext null
        call(context, target, "open", id)?.let { BundleCompat.getParcelable(it, "intent", PendingIntent::class.java) }
    }

    /** Calls [onChange], on any thread, when the launcher's Linux apps change, until the result is closed. Null without a launcher to watch. */
    fun watchLinuxApps(context: Context, onChange: () -> Unit): AutoCloseable? {
        val target = launcher(context) ?: return null
        val observer = object : ContentObserver(null) {
            // Also told of what's announced on the link as a whole, such as each step of a download.
            override fun onChange(selfChange: Boolean, uri: Uri?) { if (uri?.lastPathSegment == "apps") onChange() }
        }
        val resolver = context.contentResolver
        if (runCatching { resolver.registerContentObserver(Uri.parse("content://$target.link/apps"), true, observer) }.isFailure) return null
        return AutoCloseable { resolver.unregisterContentObserver(observer) }
    }

    private fun launcher(context: Context) =
        candidates.firstOrNull { runCatching { context.packageManager.getPackageInfo(it, 0) }.isSuccess }

    private fun call(context: Context, target: String, method: String, arg: String? = null, extras: Bundle? = null): Bundle? = try {
        // Unstable: with a stable client, Android would stop this app when the launcher crashes.
        context.contentResolver.acquireUnstableContentProviderClient("$target.link")?.use { it.call(method, arg, extras) }
    } catch (e: Exception) {
        Log.w(TAG, "The launcher didn't answer $method", e)
        null
    }

    private fun read(from: Bundle) = LauncherUpdate.of(
        from.getString("state"), from.getString("version"), from.getFloat("fraction"), from.getLong("size"), from.getString("message"),
    )
}
