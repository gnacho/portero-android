package app.portero

import app.portero.media.ClipRecorder
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class ClipRecorderTest {
    @Test
    fun `clips are named after the moment they start`() {
        assertEquals("portero-20261226-090507.mp4", ClipRecorder.clipName(LocalDateTime.of(2026, 12, 26, 9, 5, 7)))
    }

    @Test
    fun `elapsed time reads as minutes and seconds`() {
        assertEquals("0:00", ClipRecorder.elapsed(-5))
        assertEquals("0:09", ClipRecorder.elapsed(9_999))
        assertEquals("1:05", ClipRecorder.elapsed(65_000))
        assertEquals("10:00", ClipRecorder.elapsed(600_000))
    }
}
