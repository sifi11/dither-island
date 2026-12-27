package dev.sifi11.materialisland

import dev.sifi11.materialisland.service.LowBatteryWarning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LowBatteryWarningTest {
    private val warning = LowBatteryWarning()

    @Test fun warnsOncePerMark() {
        val warned = (25 downTo 1).filter { warning.isDue(it, quiet = false) }
        assertEquals(listOf(20, 10, 5), warned)
    }

    @Test fun aLowFirstReadingIsNotADrop() = assertFalse(warning.isDue(4, quiet = false))

    @Test fun staysQuietWhileChargingAndWarnsAgainAfterwards() {
        warning.isDue(21, quiet = false)
        assertFalse(warning.isDue(19, quiet = true))
        assertFalse("already past it", warning.isDue(18, quiet = false))
        warning.isDue(60, quiet = true)
        assertTrue("a jump past it counts", warning.isDue(12, quiet = false))
    }
}
