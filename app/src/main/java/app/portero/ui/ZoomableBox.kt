package app.portero.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.portero.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Pinch to zoom and drag to pan, as the vendor app does. Pan stays within the picture,
 * double tap toggles 2x on the tapped point, and a reset button shows while zoomed.
 */
@Composable
fun ZoomableBox(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var state by remember { mutableStateOf(ZoomState()) }
    var size by remember { mutableStateOf(Size.Zero) }
    val scope = rememberCoroutineScope()
    var animation by remember { mutableStateOf<Job?>(null) }

    fun animateTo(target: ZoomState) {
        animation?.cancel()
        val from = state
        animation = scope.launch {
            animate(0f, 1f, animationSpec = tween(220)) { fraction, _ ->
                state = ZoomMath.lerp(from, target, fraction)
            }
            state = target
        }
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .onSizeChanged { size = Size(it.width.toFloat(), it.height.toFloat()) }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { tap -> animateTo(ZoomMath.doubleTap(state, size, tap)) })
            }
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    animation?.cancel()
                    state = ZoomMath.transform(state, size, centroid, pan, zoom)
                }
            },
    ) {
        Box(
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = state.scale
                scaleY = state.scale
                translationX = state.offset.x
                translationY = state.offset.y
            },
        ) {
            content()
        }
        if (state.zoomed) {
            IconButton(
                onClick = { animateTo(ZoomState()) },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color(0x99000000)),
            ) {
                Icon(
                    Icons.Filled.ZoomOutMap,
                    contentDescription = stringResource(R.string.zoom_reset),
                    tint = Color.White,
                )
            }
        }
    }
}
