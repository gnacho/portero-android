package app.portero

import app.portero.data.Device
import app.portero.data.DoorBadge
import app.portero.data.Server
import app.portero.ui.DeviceCard
import app.portero.ui.Door
import app.portero.ui.SwipeTrack
import app.portero.ui.talkClock
import app.portero.ui.theme.Appearance
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RedesignModelsTest {

    private fun server(url: String, badge: String = "", color: Int = -1) =
        Server(name = url, baseUrl = "https://$url", token = "t", badge = badge, color = color)

    @Test
    fun serversSavedBeforePlatesGetDistinctDefaults() {
        val json = Json { ignoreUnknownKeys = true }
        // What 0.4.0 wrote: no badge, no color.
        val old = json.decodeFromString<List<Server>>(
            """[{"name":"Casa","baseUrl":"https://a","token":"t"},{"name":"Oficina","baseUrl":"https://b","token":"t"}]""",
        )
        val plates = old.mapIndexed { i, s -> DoorBadge.of(s, i) }
        assertEquals(listOf("1", "2"), plates.map { it.label })
        assertEquals(listOf(0, 1), plates.map { it.colorIndex })
    }

    @Test
    fun storedPlateWinsAndIsClamped() {
        val plate = DoorBadge.of(server("a", badge = " 4B long ", color = 5), 0)
        assertEquals("4B", plate.label)
        assertEquals("ABC", DoorBadge.of(server("b", badge = "ABCD"), 0).label)
        assertEquals(5, plate.colorIndex)
        assertEquals(DoorBadge.PALETTE[5], plate.argb)
    }

    @Test
    fun outOfRangeColourFallsBackToPosition() {
        assertEquals(1, DoorBadge.of(server("a", color = 42), 8).colorIndex)
        assertEquals(0, DoorBadge.of(server("a", color = -1), 7).colorIndex)
    }

    @Test
    fun plateSurvivesAJsonRoundTrip() {
        val json = Json { ignoreUnknownKeys = true }
        val s = server("a", badge = "3", color = 2)
        assertEquals(s, json.decodeFromString<Server>(json.encodeToString(Server.serializer(), s)))
    }

    @Test
    fun swipeOpensOnlyNearTheEnd() {
        val track = SwipeTrack(travel = 100f)
        track.drag(89f)
        assertFalse(track.release())
        assertEquals(0f, track.offset)

        track.drag(95f)
        assertTrue(track.release())
        assertEquals(0f, track.offset)
    }

    @Test
    fun swipeIsClampedToTheTrack() {
        val track = SwipeTrack(travel = 100f)
        track.drag(-30f)
        assertEquals(0f, track.offset)
        track.drag(500f)
        assertEquals(100f, track.offset)
        assertEquals(1f, track.progress)
    }

    @Test
    fun swipeWithNoRoomNeverOpens() {
        val track = SwipeTrack(travel = 0f)
        track.drag(50f)
        assertFalse(track.release())
    }

    @Test
    fun doorsFollowTheSavedOrderAndSkipUnconfigured() {
        val a = server("a")
        val unset = Server(name = "x")
        val b = server("b")
        val cards = listOf(
            DeviceCard(b, Device(id = "cam", kind = "camera")),
            DeviceCard(a, Device(id = "portero", kind = "doorbell")),
            DeviceCard(b, Device(id = "bell", kind = "doorbell")),
        )
        val doors = Door.group(listOf(a, unset, b), cards)
        assertEquals(listOf("https://a", "https://b"), doors.map { it.key })
        // The plate counts the saved position, including the unconfigured entry.
        assertEquals(listOf("1", "3"), doors.map { it.badge.label })
        assertEquals("portero", doors[0].doorbell?.device?.id)
        assertEquals(listOf("cam"), doors[1].cameras.map { it.device.id })
    }

    @Test
    fun doorWithoutDevicesStillShows() {
        val doors = Door.group(listOf(server("a")), emptyList())
        assertEquals(1, doors.size)
        assertNull(doors[0].doorbell)
    }

    @Test
    fun appearanceDefaultsToSystem() {
        assertEquals(Appearance.SYSTEM, Appearance.from(null))
        assertEquals(Appearance.SYSTEM, Appearance.from("bogus"))
        assertEquals(Appearance.DARK, Appearance.from("dark"))
        assertEquals(Appearance.LIGHT, Appearance.from("light"))
    }

    @Test
    fun talkClockPadsSecondsOnly() {
        assertEquals("0:00", talkClock(0))
        assertEquals("0:31", talkClock(31))
        assertEquals("1:05", talkClock(65))
        assertEquals("12:00", talkClock(720))
        assertEquals("0:00", talkClock(-3))
    }
}
