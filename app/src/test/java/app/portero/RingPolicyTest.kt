package app.portero

import app.portero.data.CallEvent
import app.portero.service.RingPolicy
import app.portero.service.RingPolicy.Decision
import org.junit.Assert.assertEquals
import org.junit.Test

class RingPolicyTest {

    private val a = "https://a.example"
    private val b = "https://b.example"

    private fun event(call: String) = CallEvent(call = call)

    @Test
    fun `ringing starts the tone`() {
        assertEquals(Decision.START, RingPolicy.decide(event("ringing"), a, null))
        assertEquals(Decision.START, RingPolicy.decide(event("ring"), a, null))
    }

    @Test
    fun `repeated ringing from the same server is ignored`() {
        assertEquals(Decision.IGNORE, RingPolicy.decide(event("ringing"), a, a))
    }

    @Test
    fun `answering anywhere stops the tone`() {
        // onCall is active but not ringing: the call was picked up elsewhere.
        assertEquals(Decision.STOP, RingPolicy.decide(event("onCall"), a, a))
        assertEquals(Decision.STOP, RingPolicy.decide(event("idle"), a, a))
    }

    @Test
    fun `another server going idle does not stop our tone`() {
        assertEquals(Decision.IGNORE, RingPolicy.decide(event("idle"), b, a))
        assertEquals(Decision.IGNORE, RingPolicy.decide(event("onCall"), b, a))
    }

    @Test
    fun `idle with nothing ringing is ignored`() {
        assertEquals(Decision.IGNORE, RingPolicy.decide(event("idle"), a, null))
    }

    @Test
    fun `a second doorbell takes over the tone`() {
        assertEquals(Decision.START, RingPolicy.decide(event("ringing"), b, a))
    }
}
