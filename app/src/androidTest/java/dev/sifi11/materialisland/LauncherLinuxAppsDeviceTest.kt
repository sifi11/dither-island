package dev.sifi11.materialisland

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.sifi11.materialisland.island.QuickApp
import dev.sifi11.materialisland.service.followShortcuts
import dev.sifi11.materialisland.update.LauncherLink
import dev.sifi11.materialisland.update.LinuxApps
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The Linux apps of the real Dither Launcher. Skipped unless one that shares them is installed. */
@RunWith(AndroidJUnit4::class)
class LauncherLinuxAppsDeviceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var listed: LinuxApps.Listed

    @Before fun connect() {
        val answer = runCatching { app.contentResolver.call(Uri.parse("content://dev.sifi11.ditherlauncher.debug.link"), "apps", null, null) }.getOrNull()
        assumeTrue("No launcher that shares Linux apps", answer != null)
        listed = runBlocking { LauncherLink.linuxApps(app) } as LinuxApps.Listed
    }

    /** On a test machine there may be no Ubuntu, and so no apps. */
    @Test fun givesWhatOpensEachApp() = runBlocking {
        for (linux in listed.apps) assertNotNull(linux.id, LauncherLink.linuxAppIntent(app, linux.id))
        assertNull(LauncherLink.linuxAppIntent(app, "not-installed"))
        assertNull(LauncherLink.linuxIcon(app, "not-installed"))
    }

    @Test fun keepsAppsThatAreGoneAsUnavailable() = runBlocking {
        val keys = listOf(QuickApp.Linux("not-installed"), QuickApp.Android("not.installed")).map { it.key } + app.packageName
        val shortcuts = withTimeout(20_000) { followShortcuts(app, keys).first { list -> list.none { it.app is QuickApp.Linux && it.available } } }
        assertEquals(keys, shortcuts.map { it.app.key })
        assertEquals(listOf(false, false, true), shortcuts.map { it.available })
        assertTrue(shortcuts.last().icon != null)
    }
}
