package app.portero

import app.portero.data.DoorCapabilities
import app.portero.data.Server
import app.portero.data.ServerInfo
import app.portero.data.StationAudio
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DoorAudioModelsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun aDoorSavedBeforeTheseSettingsRingsAndNotifiesAtFullVolume() {
        val server = json.decodeFromString<Server>("""{"name":"Mandor","baseUrl":"https://x","token":"t","ring":true}""")
        assertEquals(100, server.ringVolume)
        assertFalse(server.silent)
        assertTrue(server.alerts)
    }

    @Test
    fun theNewSettingsSurviveSaving() {
        val saved = Server(name = "Mandor", baseUrl = "https://x", token = "t", ringVolume = 40, silent = true, alerts = false)
        val back = json.decodeFromString<Server>(json.encodeToString(Server.serializer(), saved))
        assertEquals(40, back.ringVolume)
        assertTrue(back.silent)
        assertFalse(back.alerts)
    }

    @Test
    fun parsesTheStationAudioAndInfoTheServerSends() {
        // Copied from the server's answers on 26-Dic-2026.
        assertEquals(StationAudio(4, 7, 7), json.decodeFromString<StationAudio>("""{"speaker":4,"talk":7,"microphone":7}"""))
        val info = json.decodeFromString<ServerInfo>(
            """{"version":"v0.1.1-10-gb3a370f","type":"hikvision","model":"DS-KV6113-WPE1(C)","firmware":"V3.7.0"}""",
        )
        assertEquals("DS-KV6113-WPE1(C)", info.model)
        assertEquals("", json.decodeFromString<ServerInfo>("""{"version":"v1","type":"fermax_wibox"}""").firmware)
    }

    @Test
    fun audioCapability() {
        val caps = json.decodeFromString<DoorCapabilities>("""{"type":"hikvision","capabilities":["ring","motion","audio"]}""")
        assertTrue(caps.hasAudio)
    }
}
