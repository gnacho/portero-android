package app.portero.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Where the thumb is and whether letting go there opens the door. Opening
 * needs the thumb at the end of the track, so a brush on the screen (or in a
 * pocket) does not open anything.
 */
class SwipeTrack(private val travel: Float, private val threshold: Float = THRESHOLD) {
    var offset: Float = 0f
        private set

    val progress: Float get() = if (travel <= 0f) 0f else offset / travel

    fun drag(delta: Float) {
        offset = (offset + delta).coerceIn(0f, travel.coerceAtLeast(0f))
    }

    /** True when released far enough to open; the thumb goes back either way. */
    fun release(): Boolean {
        val confirmed = travel > 0f && progress >= threshold
        offset = 0f
        return confirmed
    }

    companion object {
        const val THRESHOLD = 0.9f
    }
}

@Composable
fun SwipeToOpen(
    label: String,
    color: Color,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    val haptics = LocalHapticFeedback.current
    val isBusy by rememberUpdatedState(busy)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val thumb = 48.dp
    val pad = 4.dp

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(color.copy(alpha = if (enabled) 1f else 0.4f))
            // Screen readers cannot swipe: offer the same action as a tap.
            .semantics {
                role = Role.Button
                if (enabled && !busy) onClick(label) { onOpen(); true }
            },
    ) {
        val travel = with(density) { (maxWidth - thumb - pad * 2).toPx() }
        val track = remember(travel) { SwipeTrack(travel) }
        val position = remember { Animatable(0f) }
        LaunchedEffect(busy) { if (!busy) position.animateTo(0f) }

        Text(
            label,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(start = thumb)
                .alpha(1f - (position.value / travel.coerceAtLeast(1f)).coerceIn(0f, 1f)),
        )
        Box(
            Modifier
                .padding(pad)
                .offset { IntOffset(position.value.roundToInt(), 0) }
                .size(thumb)
                .clip(CircleShape)
                .background(Color.White)
                .draggable(
                    enabled = enabled && !busy,
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        track.drag(delta)
                        scope.launch { position.snapTo(track.offset) }
                    },
                    onDragStopped = {
                        if (track.release()) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            position.snapTo(travel)
                            onOpen()
                            // Callers that do not report busy still get the thumb back.
                            delay(600)
                            if (!isBusy) position.animateTo(0f)
                        } else {
                            position.animateTo(0f)
                        }
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(22.dp), color = color, strokeWidth = 2.dp)
            } else {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = color)
            }
        }
    }
}
