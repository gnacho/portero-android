package app.portero

import app.portero.data.AccessEvent
import app.portero.data.ActivityFeed
import app.portero.data.ActivityItem
import app.portero.data.ActivityKind
import app.portero.data.DoorCapabilities
import app.portero.data.LocalEvent
import app.portero.data.LocalKinds
import app.portero.data.Server
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ActivityFeedTest {
    private val madrid = ZoneId.of("Europe/Madrid")

    @Test
    fun `station time without zone is read in the phone zone`() {
        val at = ActivityFeed.parseTime("2026-12-25 16:47:07", madrid)
        assertEquals(ActivityFeed.parseTime("2026-12-25T16:47:07+01:00", madrid), at)
        assertNull(ActivityFeed.parseTime("ayer", madrid))
    }

    @Test
    fun `one opening of the station becomes one line`() {
        // The real sequence of one opening: 214, 25, 21, 22, 92.
        val events = listOf(92, 22, 21, 25, 214).map { AccessEvent(major = 5, minor = it, time = "2026-12-25 16:47:07") }
        val items = ActivityFeed.fromAccess("a", events, madrid)
        assertEquals(listOf(ActivityKind.OPENED), items.map { it.kind })
    }

    @Test
    fun `cards show the owner or the last digits`() {
        val events = listOf(
            AccessEvent(major = 5, minor = 1, time = "2026-12-25 10:00:00", name = "Lucía"),
            AccessEvent(major = 5, minor = 9, time = "2026-12-25 10:01:00", cardNo = "1234567890"),
            AccessEvent(major = 3, minor = 1024, time = "2026-12-25 10:02:00"),
        )
        val items = ActivityFeed.fromAccess("a", events, madrid)
        assertEquals(listOf(ActivityKind.CARD, ActivityKind.CARD_REJECTED), items.map { it.kind })
        assertEquals("Lucía", items[0].text)
        assertEquals("···· 7890", items[1].text)
    }

    @Test
    fun `days are newest first and doors mix inside a day`() {
        val d1 = LocalDate.of(2026, 12, 24).atTime(9, 0).atZone(madrid).toInstant().toEpochMilli()
        val d2 = LocalDate.of(2026, 12, 25).atTime(8, 0).atZone(madrid).toInstant().toEpochMilli()
        val d3 = LocalDate.of(2026, 12, 25).atTime(20, 0).atZone(madrid).toInstant().toEpochMilli()
        val local = ActivityFeed.fromLocal(
            listOf(LocalEvent("b", d3, LocalKinds.RING), LocalEvent("a", d1, LocalKinds.MOTION), LocalEvent("x", d1, "unknown")),
        )
        val days = ActivityFeed.byDay(local + ActivityItem("a", d2, ActivityKind.OPENED), madrid)
        assertEquals(listOf(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 24)), days.map { it.first })
        assertEquals(listOf("b", "a"), days[0].second.map { it.door })
        assertEquals(ActivityKind.MISSED_CALL, days[0].second[0].kind)
        assertEquals(listOf(ActivityKind.MOTION), days[1].second.map { it.kind })
    }

    @Test
    fun `an old backend gets every capability, cards only with an admin token`() {
        val plain = DoorCapabilities.defaults(Server("Casa", "http://x", "t"))
        assertTrue(plain.canTalk && plain.hasHistory && plain.hasMotion)
        assertFalse(plain.hasCards)
        assertTrue(DoorCapabilities.defaults(Server("Casa", "http://x", "t", adminToken = "adm")).hasCards)
    }
}
