package app.portero

import app.portero.data.AccessEvent
import app.portero.data.CallAction
import app.portero.data.CallEvent
import app.portero.data.DoorbellAlert
import app.portero.data.DoorStatus
import app.portero.data.Server
import app.portero.ui.doorLabel
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DoorParityModelsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `state carries door and caller`() {
        val raw = """{"call":"idle","door":{"lock":0,"status":4,"magnet":1,"net":"connect"},
            "caller":{"buildingNo":1,"floorNo":1,"zoneNo":1,"unitNo":1,"devNo":0,"devType":5,"lockNum":1,"status":"idle"}}"""
        val event = json.decodeFromString<CallEvent>(raw)
        assertEquals(4, event.door?.status)
        assertEquals(1, event.door?.magnet)
        // No contact wired: the input reads open while the door is closed.
        assertFalse(event.door?.isOpen == true)
        assertFalse(event.door?.alwaysOpen == true)
        assertEquals(1, event.caller?.buildingNo)
        assertEquals("idle", event.caller?.status)
    }

    @Test
    fun `door mode and label`() {
        val always = DoorStatus(lock = 0, status = 2, magnet = 0)
        assertTrue(always.alwaysOpen)
        assertFalse(always.isOpen)
        assertEquals("Puerta abierta (fija)", doorLabel(always))
        assertEquals("Puerta abierta", doorLabel(DoorStatus(lock = 1, status = 4, magnet = 0)))
        assertEquals("Puerta cerrada", doorLabel(DoorStatus(lock = 0, status = 4, magnet = 1)))
        assertNull(doorLabel(null))
    }

    @Test
    fun `alert decodes and labels`() {
        val raw = """{"type":"AccessControllerEvent","state":"active","time":"2026-12-24T00:10:01+01:00",
            "major":5,"minor":22,"serial":175400,"device":"temiscira"}"""
        val alert = json.decodeFromString<DoorbellAlert>(raw)
        assertTrue(alert.access)
        assertEquals("Puerta abierta", alert.label)
        assertEquals("00:10", alert.clock)
        assertEquals("Movimiento detectado", DoorbellAlert(type = "motiondetection").label)
        assertEquals("Vídeo perdido", DoorbellAlert(type = "videoloss").label)
    }

    @Test
    fun `history events decode and label`() {
        val raw = """{"total":2,"events":[
            {"major":5,"minor":92,"time":"2026-12-23 19:10:51","doorNo":1},
            {"major":5,"minor":22,"time":"2026-12-23 19:10:44","doorNo":1,"cardNo":"123","name":"Ana","employeeNoString":"7"}
        ]}"""
        val history = json.decodeFromString<app.portero.data.AccessHistory>(raw)
        assertEquals(2, history.total)
        assertEquals("Puerta 1", history.events[0].title)
        assertEquals("Ana", history.events[1].title)
        assertEquals("Empleado 7 · 5/22", history.events[1].detail)
        assertEquals("Evento 9/9", AccessEvent(major = 9, minor = 9).title)
    }

    @Test
    fun `door actions and urls`() {
        assertEquals("alwaysOpen", CallAction.ALWAYS_OPEN.wire)
        assertEquals("resume", CallAction.RESUME.wire)
        assertEquals("close", CallAction.CLOSE.wire)
        val server = Server(name = "Casa", baseUrl = "https://portero.example/", token = "t")
        assertEquals("https://portero.example/api/alerts", server.alertsUrl())
        assertEquals("https://portero.example/api/history?limit=5&major=2", server.historyUrl(5, 2))
    }
}
