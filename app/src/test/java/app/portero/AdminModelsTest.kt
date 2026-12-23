package app.portero

import app.portero.data.MotionConfig
import app.portero.data.Server
import app.portero.data.StationPeople
import app.portero.data.maskCard
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminModelsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun cardNumbersAreMasked() {
        assertEquals("\u2022\u2022\u2022\u2022 5678", maskCard("0012345678"))
        assertEquals("123", maskCard("123"))
    }

    @Test
    fun peopleDecodeWithValidity() {
        val people = json.decodeFromString<StationPeople>(
            """{"users":[{"employeeNo":"8","name":"Invitado","validFrom":"2026-12-24T00:00:00",
            "validTo":"2026-12-31T23:59:59","limited":true,"cards":["99887766"]},
            {"employeeNo":"1","name":"Ana","limited":false,"cards":[]}]}""",
        ).users
        assertEquals(2, people.size)
        assertEquals("hasta 31/12/2026", people[0].validity)
        assertEquals(listOf("99887766"), people[0].cards)
        assertEquals("", people[1].validity)
    }

    @Test
    fun adminNeedsItsOwnToken() {
        val plain = Server("Casa", "https://p.example/", "tok")
        assertFalse(plain.admin)
        val admin = plain.copy(adminToken = "adm")
        assertTrue(admin.admin)
        assertEquals("https://p.example/api/users/8/cards", admin.userCardsUrl("8"))
        assertEquals("https://p.example/api/cards/capture", admin.captureUrl())
        // Old saved servers have no adminToken field.
        val old = json.decodeFromString<Server>("""{"name":"Casa","baseUrl":"https://p.example","token":"t"}""")
        assertFalse(old.admin)
    }

    @Test
    fun motionRoundTrips() {
        val m = json.decodeFromString<MotionConfig>("""{"enabled":true,"sensitivity":5}""")
        assertEquals(MotionConfig(true, 5), m)
    }
}
