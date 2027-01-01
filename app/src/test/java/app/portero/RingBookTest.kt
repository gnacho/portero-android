package app.portero

import app.portero.data.CallEvent
import app.portero.service.RingBook
import app.portero.service.RingBook.Change
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RingBookTest {

    private val a = "https://a.example"
    private val b = "https://b.example"

    private fun event(call: String) = CallEvent(call = call)

    @Test
    fun `ringing starts the tone`() {
        assertEquals(Change.FIRST, RingBook().onEvent(event("ringing"), a))
        assertEquals(Change.FIRST, RingBook().onEvent(event("ring"), a))
    }

    @Test
    fun `repeated ringing from the same server is ignored`() {
        val book = RingBook().apply { onEvent(event("ringing"), a) }
        assertEquals(Change.NONE, book.onEvent(event("ringing"), a))
    }

    @Test
    fun `answering anywhere stops the tone`() {
        for (state in listOf("onCall", "idle")) {
            val book = RingBook().apply { onEvent(event("ringing"), a) }
            assertEquals(Change.LAST_ENDED, book.onEvent(event(state), a))
        }
    }

    @Test
    fun `another server going idle does not stop our tone`() {
        val book = RingBook().apply { onEvent(event("ringing"), a) }
        assertEquals(Change.NONE, book.onEvent(event("idle"), b))
        assertEquals(Change.NONE, book.onEvent(event("onCall"), b))
        assertEquals(listOf(a), book.doors)
    }

    @Test
    fun `idle with nothing ringing is ignored`() {
        assertEquals(Change.NONE, RingBook().onEvent(event("idle"), a))
    }

    @Test
    fun `a second door rings alongside the first`() {
        val book = RingBook().apply { onEvent(event("ringing"), a) }
        assertEquals(Change.ANOTHER, book.onEvent(event("ringing"), b))
        assertEquals(listOf(a, b), book.doors)
        assertEquals(Change.ENDED, book.onEvent(event("idle"), a))
        assertEquals(listOf(b), book.doors)
        assertEquals(Change.LAST_ENDED, book.onEvent(event("idle"), b))
    }

    @Test
    fun `a test ring survives the doorbell reporting idle`() {
        val book = RingBook()
        assertEquals(Change.FIRST, book.startTest(a))
        assertEquals(Change.NONE, book.onEvent(event("idle"), a))
        assertEquals(setOf(a), book.simulated)
        assertEquals(Change.LAST_ENDED, book.remove(a))
    }

    @Test
    fun `a real ring during a test becomes real`() {
        val book = RingBook().apply { startTest(a) }
        assertEquals(Change.NONE, book.onEvent(event("ringing"), a))
        assertTrue(book.simulated.isEmpty())
        assertEquals(Change.LAST_ENDED, book.onEvent(event("idle"), a))
    }

    @Test
    fun `testing a door that already rings changes nothing`() {
        val book = RingBook().apply { onEvent(event("ringing"), a) }
        assertEquals(Change.NONE, book.startTest(a))
        assertTrue(book.simulated.isEmpty())
    }

    @Test
    fun `clear silences everything once`() {
        val book = RingBook().apply { onEvent(event("ringing"), a); startTest(b) }
        assertEquals(Change.LAST_ENDED, book.clear())
        assertEquals(Change.NONE, book.clear())
        assertEquals(Change.NONE, book.remove(a))
    }

    @Test
    fun `a dismissed ring does not start again until the door stops ringing`() {
        val book = RingBook().apply { onEvent(event("ringing"), a); remove(a) }
        assertEquals(Change.NONE, book.onEvent(event("ringing"), a))
        assertTrue(book.doors.isEmpty())
        assertEquals(Change.NONE, book.onEvent(event("idle"), a))
        assertEquals(Change.FIRST, book.onEvent(event("ringing"), a))
    }

    @Test
    fun `a ring nobody picked up does not start again either`() {
        val book = RingBook().apply { onEvent(event("ringing"), a); clear() }
        assertEquals(Change.NONE, book.onEvent(event("ringing"), a))
    }

    @Test
    fun `dismissing one door leaves the others alone`() {
        val book = RingBook().apply { onEvent(event("ringing"), a); remove(a) }
        assertEquals(Change.FIRST, book.onEvent(event("ringing"), b))
    }

    @Test
    fun `a missed end of the ring does not hide the next visitor`() {
        var time = 0L
        val book = RingBook { time }.apply { onEvent(event("ringing"), a); remove(a) }
        time = RingBook.DISMISSED_MS
        assertEquals(Change.FIRST, book.onEvent(event("ringing"), a))
    }

    @Test
    fun `dismissing a test does not hide a real ring`() {
        val book = RingBook().apply { startTest(a); remove(a) }
        assertEquals(Change.FIRST, book.onEvent(event("ringing"), a))
    }
}
