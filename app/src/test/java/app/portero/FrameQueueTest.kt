package app.portero

import app.portero.media.FrameQueue
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameQueueTest {

    private fun frame(n: Int) = byteArrayOf(n.toByte())

    @Test(timeout = 2_000)
    fun `the end comes after what was recorded`() {
        val queue = FrameQueue().apply { add(frame(1)); add(frame(2)); end() }
        assertArrayEquals(frame(1), queue.next())
        assertArrayEquals(frame(2), queue.next())
        assertNull(queue.next())
    }

    @Test(timeout = 2_000)
    fun `the end gets through a full queue`() {
        val queue = FrameQueue(2).apply { add(frame(1)); add(frame(2)); end() }
        assertArrayEquals(frame(2), queue.next())
        assertNull(queue.next())
    }

    @Test
    fun `a slow network loses the oldest audio`() {
        val queue = FrameQueue(2).apply { (1..5).forEach { add(frame(it)) } }
        assertArrayEquals(frame(4), queue.next())
        assertArrayEquals(frame(5), queue.next())
    }
}
