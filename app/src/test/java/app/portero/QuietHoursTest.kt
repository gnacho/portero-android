package app.portero

import app.portero.data.QuietHours
import app.portero.data.Server
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietHoursTest {
    @Test
    fun aNightSlotWrapsPastMidnight() {
        val from = 23 * 60
        val to = 8 * 60
        assertTrue(QuietHours.active(from, to, 23 * 60))
        assertTrue(QuietHours.active(from, to, 23 * 60 + 59))
        assertTrue(QuietHours.active(from, to, 0))
        assertTrue(QuietHours.active(from, to, 7 * 60 + 59))
        assertFalse(QuietHours.active(from, to, 8 * 60))
        assertFalse(QuietHours.active(from, to, 12 * 60))
    }

    @Test
    fun aDaySlotEndsAtTheEndHour() {
        assertFalse(QuietHours.active(13 * 60, 15 * 60, 12 * 60 + 59))
        assertTrue(QuietHours.active(13 * 60, 15 * 60, 13 * 60))
        assertTrue(QuietHours.active(13 * 60, 15 * 60, 14 * 60 + 59))
        assertFalse(QuietHours.active(13 * 60, 15 * 60, 15 * 60))
    }

    @Test
    fun equalOrNegativeBoundsMeanOff() {
        assertFalse(QuietHours.active(600, 600, 600))
        assertFalse(QuietHours.active(QuietHours.OFF, 600, 600))
        assertFalse(QuietHours.active(600, QuietHours.OFF, 600))
    }

    @Test
    fun minutesAreFormattedAsClockTime() {
        assertEquals("23:00", QuietHours.format(QuietHours.DEFAULT_FROM))
        assertEquals("08:00", QuietHours.format(QuietHours.DEFAULT_TO))
        assertEquals("00:05", QuietHours.format(5))
    }

    @Test
    fun aDoorWithoutQuietHoursNeverRests() {
        val door = Server(name = "Casa", baseUrl = "https://x", token = "t")
        assertFalse(door.quietAt(3 * 60))
        assertTrue(door.copy(quietFrom = 23 * 60, quietTo = 8 * 60).quietAt(3 * 60))
    }
}
