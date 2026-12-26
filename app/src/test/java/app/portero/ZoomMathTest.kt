package app.portero

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import app.portero.ui.ZoomMath
import app.portero.ui.ZoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomMathTest {
    private val box = Size(1600f, 900f)
    private val centre = Offset(800f, 450f)

    @Test
    fun `pan is clamped to the picture edges`() {
        val state = ZoomMath.clamp(ZoomState(2f, Offset(5000f, -5000f)), box)
        assertEquals(800f, state.offset.x, 0.01f)
        assertEquals(-450f, state.offset.y, 0.01f)
    }

    @Test
    fun `at 1x the offset is exactly zero`() {
        assertEquals(ZoomState(), ZoomMath.clamp(ZoomState(0.5f, Offset(30f, 40f)), box))
        val zoomed = ZoomState(3f, Offset(200f, 100f))
        val back = ZoomMath.transform(zoomed, box, centre, Offset(10f, 10f), 0.25f)
        assertEquals(ZoomState(), back)
        assertFalse(back.zoomed)
    }

    @Test
    fun `scale is limited to the maximum`() {
        val state = ZoomMath.transform(ZoomState(5f), box, centre, Offset.Zero, 4f)
        assertEquals(ZoomMath.MAX_SCALE, state.scale, 0.001f)
    }

    @Test
    fun `pinch keeps the point under the fingers in place`() {
        val finger = Offset(1000f, 500f)
        val state = ZoomMath.transform(ZoomState(), box, finger, Offset.Zero, 2f)
        // Box-relative point p maps to centre + (p - centre) * scale + offset.
        val mapped = centre + (finger - centre) * state.scale + state.offset
        assertEquals(finger.x, mapped.x, 0.01f)
        assertEquals(finger.y, mapped.y, 0.01f)
    }

    @Test
    fun `double tap zooms to 2x on the tapped point and back`() {
        val tap = Offset(1000f, 300f)
        val zoomed = ZoomMath.doubleTap(ZoomState(), box, tap)
        assertTrue(zoomed.zoomed)
        assertEquals(2f, zoomed.scale, 0.001f)
        val mapped = centre + (tap - centre) * zoomed.scale + zoomed.offset
        assertEquals(tap.x, mapped.x, 0.01f)
        assertEquals(tap.y, mapped.y, 0.01f)
        assertEquals(ZoomState(), ZoomMath.doubleTap(zoomed, box, tap))
    }

    @Test
    fun `double tap near a corner stays inside the picture`() {
        val zoomed = ZoomMath.doubleTap(ZoomState(), box, Offset(0f, 0f))
        assertEquals(800f, zoomed.offset.x, 0.01f)
        assertEquals(450f, zoomed.offset.y, 0.01f)
    }

    @Test
    fun `lerp reaches both ends`() {
        val from = ZoomState(3f, Offset(100f, -50f))
        assertEquals(from, ZoomMath.lerp(from, ZoomState(), 0f))
        assertEquals(ZoomState(), ZoomMath.lerp(from, ZoomState(), 1f))
    }
}
