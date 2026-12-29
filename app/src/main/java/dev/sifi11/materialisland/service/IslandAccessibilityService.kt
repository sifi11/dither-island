package dev.sifi11.materialisland.service

import android.accessibilityservice.AccessibilityService
import android.content.res.Configuration
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.snapshotFlow
import dev.sifi11.materialisland.island.*
import dev.sifi11.materialisland.update.LauncherLink
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Runs the island on the phone: connects its behaviour to the window it shows in, the settings, and what
 * happens on the phone. An accessibility overlay is the only window type a regular app can place over the
 * status bar and camera cutout (and over the lock screen), which is where the island lives. The service does
 * not inspect any accessibility events.
 */
class IslandAccessibilityService : AccessibilityService() {
    private var running: Running? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        running?.stop()
        running = Running().also(Running::start)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        running?.window?.measure()
    }

    override fun onDestroy() {
        running?.stop()
        running = null
        super.onDestroy()
    }

    /** Everything that needs the service to be connected, so none of it can be used before that. */
    private inner class Running {
        private val service = this@IslandAccessibilityService
        private val scope = MainScope()
        private val prefs = IslandPrefs(service)
        private val state = IslandUiState().apply { read(prefs) }
        private val effects: PhoneEffects = PhoneEffects(service) { island.onControls(it) }
        private val island: IslandBehavior = IslandBehavior(scope, effects)
        val window = IslandWindow(service, state, island, prefs::camera)
        private val phoneEvents = PhoneEvents(service, IslandBus::post)
        private var following: AutoCloseable? = null
        private var shortcutsJob: Job? = null

        fun start() {
            loadShortcuts()
            effects.start()
            following = prefs.follow(::onSetting)
            // From here on the launcher's theme changes reach the island, whether or not the app is open.
            LauncherLink.refreshLook(service)

            window.open(scope)
            phoneEvents.start()
            // Listening before overlayRunning says so: an event nobody is listening for yet is lost.
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                IslandBus.events.collect { if (prefs.allows(it)) island.post(it) }
            }
            scope.launch { IslandBus.media.collect(::onMedia) }
            scope.launch { IslandBus.progress.collect(::onProgress) }
            // In landscape the island hides, so the system's own pop-ups come back there.
            scope.launch { snapshotFlow { state.hidden }.distinctUntilChanged().collect { syncSystemPopups() } }
            IslandBus.overlayRunning = true
        }

        fun stop() {
            IslandBus.overlayRunning = false
            scope.cancel()
            effects.stop()
            SystemPopups.sync(service, prefs, islandActive = false)
            phoneEvents.stop()
            following?.close()
            window.close()
        }

        private fun onSetting(key: String?) {
            state.read(prefs)
            when (key) {
                IslandPrefs.KEY_MEDIA -> onMedia(IslandBus.media.value)
                IslandPrefs.KEY_PROGRESS -> onProgress(IslandBus.progress.value)
                IslandPrefs.KEY_SHORTCUTS -> loadShortcuts()
                IslandPrefs.KEY_REPLACE_POPUPS, IslandPrefs.KEY_NOTIFICATIONS -> syncSystemPopups()
                in IslandPrefs.CameraKeys -> {
                    window.realign()
                    // Show the island where it now sits while it's being moved, even if it's normally hidden.
                    island.place()
                }
            }
        }

        private fun loadShortcuts() {
            shortcutsJob?.cancel()
            shortcutsJob = scope.launch { followShortcuts(service, prefs.shortcuts).collect { state.shortcuts = it } }
        }

        private fun onMedia(info: MediaInfo?) = island.onMedia(info.takeIf { prefs.media })
        private fun onProgress(info: LiveProgress?) = island.onProgress(info.takeIf { prefs.progress })
        private fun syncSystemPopups() = SystemPopups.sync(service, prefs, islandActive = !state.hidden)
    }
}
