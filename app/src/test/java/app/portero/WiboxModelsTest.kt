package app.portero

import app.portero.data.CallAction
import app.portero.data.CallEvent
import app.portero.data.DoorCapabilities
import app.portero.ui.clockOf
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WiboxModelsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesTheWiboxStateTheServerSends() {
        // Copied from the server's answer on 25-Dic-2026, with the open added.
        val body = """{"call":"idle","camera":"idle","relay":"off","online":true,
            "updated_at":"2026-12-25T18:12:18.049Z","errors":["nube de Fermax: timeout"],
            "wibox":{"awake":false,"checked_at":"2026-12-25T12:19:06.101Z","cloud_ok":false,
            "live":false,"opening":true,"last_open":{"at":"2026-12-25T18:00:00Z","ok":false,"error":"x"},
            "image_at":"2026-12-25T17:59:00Z"}}"""
        val event = json.decodeFromString<CallEvent>(body)
        val wibox = requireNotNull(event.wibox)
        assertFalse(event.ringing)
        assertFalse(wibox.awake)
        assertTrue(wibox.opening)
        assertEquals("2026-12-25T17:59:00Z", wibox.imageAt)
        assertEquals("x", wibox.lastOpen?.error)
    }

    @Test
    fun aHikvisionStateHasNoWibox() {
        assertNull(json.decodeFromString<CallEvent>("""{"call":"ringing","online":true}""").wibox)
    }

    @Test
    fun onlyAWakeDoorSleeps() {
        val wibox = DoorCapabilities(DoorCapabilities.TYPE_FERMAX_WIBOX, listOf("open", "wake", "video", "listen"))
        assertTrue(wibox.sleeps)
        assertFalse(wibox.canTalk)
        assertFalse(DoorCapabilities(capabilities = DoorCapabilities.ALL).sleeps)
    }

    @Test
    fun openWhenAwakeHasTheServerWord() {
        assertEquals("open_when_awake", CallAction.OPEN_WHEN_AWAKE.wire)
    }

    @Test
    fun clockOfIgnoresWhatDoesNotParse() {
        assertNotNull(clockOf("2026-12-25T18:00:00Z"))
        assertNotNull(clockOf("2026-12-25T12:19:06.101731309Z"))
        assertNull(clockOf(""))
        assertNull(clockOf("ayer"))
    }

    @Test
    fun openWaitsLongerThanTheServerBudget() {
        // The server may take 90 s for a Wi-Box open (#93); the rest stay short.
        assertTrue(CallAction.OPEN.readTimeoutSeconds > 90)
        assertEquals(30L, CallAction.HANGUP.readTimeoutSeconds)
        assertEquals(30L, CallAction.OPEN_WHEN_AWAKE.readTimeoutSeconds)
    }
}
