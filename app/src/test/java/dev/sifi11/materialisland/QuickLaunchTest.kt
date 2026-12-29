package dev.sifi11.materialisland

import dev.sifi11.materialisland.island.QuickApp
import dev.sifi11.materialisland.island.Shortcut
import dev.sifi11.materialisland.service.linuxShortcut
import dev.sifi11.materialisland.update.LinuxApp
import dev.sifi11.materialisland.update.LinuxApps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickLaunchTest {
    private val gimp = QuickApp.Linux("gimp")
    private val seen = Shortcut(gimp, "GIMP", null)

    @Test fun keepsAppsChosenBeforeLinuxOnes() = assertEquals(QuickApp.Android("com.example.maps"), QuickApp.of("com.example.maps"))

    @Test fun keysSurviveTheSettings() {
        for (id in listOf("gimp", "org.gnome.Calculator", "a,b", "100%", "%2C", "%252C,")) {
            val key = QuickApp.Linux(id).key
            assertFalse(key, ',' in key)
            assertEquals(QuickApp.Linux(id), QuickApp.of(key))
        }
    }

    @Test fun takesWhatTheLauncherSays() {
        val listed = LinuxApps.Listed(listOf(LinuxApp("htop", "Htop", true), LinuxApp("gimp", "GIMP 3", false)))
        assertEquals(Shortcut(gimp, "GIMP 3", null), linuxShortcut(gimp, listed, seen.copy(available = false)))
        assertTrue(linuxShortcut(QuickApp.Linux("htop"), listed, null).terminal)
    }

    @Test fun isOnlyGoneWhenThatIsCertain() {
        for (unsure in listOf(null, LinuxApps.Unknown, LinuxApps.TooOld)) assertEquals(seen, linuxShortcut(gimp, unsure, seen))
        for (sure in listOf(LinuxApps.Listed(emptyList()), LinuxApps.NoLauncher)) {
            assertEquals(seen.copy(available = false), linuxShortcut(gimp, sure, seen))
        }
    }

    @Test fun staysGoneUntilTheLauncherAnswers() {
        val gone = seen.copy(available = false)
        assertEquals(gone, linuxShortcut(gimp, null, gone))
    }
}
