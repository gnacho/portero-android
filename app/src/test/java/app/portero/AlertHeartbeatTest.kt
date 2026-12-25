package app.portero

import app.portero.data.DoorbellAlert
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertHeartbeatTest {
    @Test
    fun inactiveVideolossIsAHeartbeat() {
        assertTrue(DoorbellAlert(type = "videoloss", state = "inactive").heartbeat)
    }

    @Test
    fun realEventsAreNotHeartbeats() {
        assertFalse(DoorbellAlert(type = "videoloss", state = "active").heartbeat)
        assertFalse(DoorbellAlert(type = "AccessControllerEvent", major = 5, minor = 22).heartbeat)
        assertFalse(DoorbellAlert(type = "VMD", state = "active").heartbeat)
    }
}
