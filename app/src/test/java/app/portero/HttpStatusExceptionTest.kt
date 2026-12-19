package app.portero

import app.portero.data.HttpStatusException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpStatusExceptionTest {

    // The three kinds the app reacts to differently: a credential problem it
    // cannot fix by waiting, a block it has to wait out, and somebody else on
    // the intercom, which is neither.
    @Test
    fun `each status is classified once and only once`() {
        val cases = mapOf(
            401 to "auth",
            403 to "auth",
            409 to "busy",
            429 to "throttled",
            503 to "throttled",
            500 to "none",
            502 to "none",
            404 to "none",
        )
        for ((code, want) in cases) {
            val e = HttpStatusException(code)
            val got = listOfNotNull(
                "auth".takeIf { e.isAuthFailure },
                "busy".takeIf { e.isChannelBusy },
                "throttled".takeIf { e.isThrottled },
            )
            assertEquals("http $code", listOfNotNull(want.takeIf { it != "none" }), got)
        }
    }

    @Test
    fun `a conflict is not mistaken for a breakage`() {
        val busy = HttpStatusException(409)
        assertTrue(busy.isChannelBusy)
        assertFalse("waiting is the answer, not re-authenticating", busy.isAuthFailure)
        assertFalse("there is no Retry-After to honour here", busy.isThrottled)
    }

    @Test
    fun `Retry-After is read when present and absent otherwise`() {
        assertEquals(900L, HttpStatusException(429, retryAfterSeconds = 900).retryAfterSeconds)
        assertNull(HttpStatusException(429).retryAfterSeconds)
    }

    // The message is a fallback for logs, never the text shown to the user.
    @Test
    fun `the message names the status`() {
        assertEquals("http 409", HttpStatusException(409).message)
    }
}
