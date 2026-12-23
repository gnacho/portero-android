package app.portero

import app.portero.data.DoorbellAlert
import app.portero.service.AlertGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertGateTest {

    private val motion = DoorbellAlert(type = "VMD", state = "active")
    private fun access(major: Int, minor: Int, serial: Long = 0) =
        DoorbellAlert(type = "AccessControllerEvent", major = major, minor = minor, serial = serial)

    @Test
    fun motionIsLetThroughOncePerGapAndServer() {
        val gate = AlertGate(gapMs = 60_000)
        assertTrue(gate.admit("a", motion, 0))
        assertFalse(gate.admit("a", motion, 59_999))
        assertTrue(gate.admit("b", motion, 1_000))
        assertTrue(gate.admit("a", motion, 60_000))
    }

    @Test
    fun ownerCausedEventsAreNotNotified() {
        val gate = AlertGate()
        assertFalse(gate.admit("a", access(5, 22), 0))
        assertFalse(gate.admit("a", access(5, 25), 0))
        assertFalse(gate.admit("a", access(5, 1), 0))
        assertFalse(gate.admit("a", access(3, 112), 0))
        assertFalse(gate.admit("a", DoorbellAlert(type = "videoloss", state = "active"), 0))
    }

    @Test
    fun alarmsAndRejectedCardsAreNotifiedEveryTime() {
        val gate = AlertGate()
        assertTrue(gate.admit("a", access(5, 9, serial = 1), 0))
        assertTrue(gate.admit("a", access(5, 6, serial = 2), 1))
        assertTrue(gate.admit("a", access(1, 3, serial = 3), 2))
        assertEquals("Tarjeta rechazada", access(5, 8).label)
        assertEquals("Alarma del timbre", access(1, 3).label)
        assertEquals("Movimiento detectado", motion.label)
    }

    @Test
    fun repeatedSerialAndInactiveStateAreDropped() {
        val gate = AlertGate()
        assertTrue(gate.admit("a", access(5, 9, serial = 7), 0))
        assertFalse(gate.admit("a", access(5, 9, serial = 7), 1))
        assertFalse(gate.admit("a", DoorbellAlert(type = "VMD", state = "inactive"), 0))
        assertNull(AlertGate.kindOf(DoorbellAlert(type = "")))
    }
}
