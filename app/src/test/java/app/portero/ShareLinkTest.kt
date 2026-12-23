package app.portero

import app.portero.data.Server
import app.portero.data.ShareLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ShareLinkTest {
    @Test
    fun roundTripCarriesOnlyTheDeviceToken() {
        val server = Server("Casa de Ana & Luis", "https://portero.example.com/", "tok+/=", adminToken = "secret-admin")
        val link = ShareLink.build(server)
        assertFalse(link.contains("secret-admin"))
        val back = ShareLink.parse(link)!!
        assertEquals("Casa de Ana & Luis", back.name)
        assertEquals("https://portero.example.com", back.baseUrl)
        assertEquals("tok+/=", back.token)
        assertEquals("", back.adminToken)
    }

    @Test
    fun badLinksAreRefused() {
        assertNull(ShareLink.parse(null))
        assertNull(ShareLink.parse("https://evil.example/add?url=x"))
        assertNull(ShareLink.parse("portero://add?url=https%3A%2F%2Fp.example"))
        assertNull(ShareLink.parse("portero://add?url=javascript%3Aalert(1)&token=t"))
        assertNull(ShareLink.parse("portero://add?url=file%3A%2F%2F%2Fetc&token=t"))
        assertNull(ShareLink.parse("portero://add?token=t"))
    }
}
