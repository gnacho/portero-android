package app.portero.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

/** Scale and translation of zoomed content, scaled around the centre of its box. */
data class ZoomState(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    val zoomed: Boolean get() = scale > 1f
}

/**
 * Pure zoom maths for [ZoomableBox]. Points are relative to the top-left corner of the
 * box, and the content fills the box, so pan is clamped to keep it covering the box.
 */
object ZoomMath {
    const val MIN_SCALE = 1f
    const val MAX_SCALE = 6f
    const val DOUBLE_TAP_SCALE = 2f

    /** Keeps the content edges outside the box; at 1x the offset is exactly zero. */
    fun clamp(state: ZoomState, size: Size): ZoomState {
        val scale = state.scale.coerceIn(MIN_SCALE, MAX_SCALE)
        if (scale <= MIN_SCALE) return ZoomState()
        val maxX = size.width * (scale - 1f) / 2f
        val maxY = size.height * (scale - 1f) / 2f
        return ZoomState(
            scale,
            Offset(state.offset.x.coerceIn(-maxX, maxX), state.offset.y.coerceIn(-maxY, maxY)),
        )
    }

    /** Applies one pinch/drag step, keeping the content under [centroid] in place. */
    fun transform(state: ZoomState, size: Size, centroid: Offset, pan: Offset, zoom: Float): ZoomState {
        val scale = (state.scale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
        val c = centroid - size.mid()
        val offset = c - (c - state.offset) * (scale / state.scale) + pan
        return clamp(ZoomState(scale, offset), size)
    }

    /** Double tap: back to the original framing when zoomed, otherwise 2x on [tap]. */
    fun doubleTap(state: ZoomState, size: Size, tap: Offset): ZoomState {
        if (state.zoomed) return ZoomState()
        val c = tap - size.mid()
        return clamp(ZoomState(DOUBLE_TAP_SCALE, c - c * DOUBLE_TAP_SCALE), size)
    }

    /** Linear interpolation used by the reset animation. */
    fun lerp(from: ZoomState, to: ZoomState, fraction: Float): ZoomState = ZoomState(
        from.scale + (to.scale - from.scale) * fraction,
        from.offset + (to.offset - from.offset) * fraction,
    )

    private fun Size.mid() = Offset(width / 2f, height / 2f)
}
