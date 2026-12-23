package app.portero.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.PlayerView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.portero.R
import app.portero.data.DoorStatus
import androidx.annotation.StringRes

data class CallUiState(
    val callState: String = "unknown",
    val ringing: Boolean = false,
    val microphone: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
    val door: DoorStatus? = null,
    val lastAlert: String? = null,
)

/** Door mode and contact as one line; null when the device sends no door data. */
fun doorLabel(door: DoorStatus?): String? = door?.let {
    when {
        it.alwaysOpen -> "Puerta abierta (fija)"
        it.isOpen -> "Puerta abierta"
        else -> "Puerta cerrada"
    }
}

// callStateLabel keeps the device vocabulary out of the interface: the doorbell
// reports idle, ringing and onCall, which are not words for a user to read.
@StringRes
fun callStateLabel(raw: String): Int = when (raw) {
    "ringing" -> R.string.state_ringing
    "onCall" -> R.string.state_on_call
    "idle" -> R.string.state_idle
    else -> R.string.state_unknown
}

@Composable
fun CallScreen(
    url: String,
    token: String,
    state: CallUiState,
    onAnswer: () -> Unit,
    onHangup: () -> Unit,
    onBack: () -> Unit,
    onOpenDoor: () -> Unit,
    onToggleMic: () -> Unit,
    onKeepOpen: () -> Unit,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize().background(Color.Black)) {
        Box {
            ZoomableBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                PlayerSurface(url = url, token = token)
            }
            IconButton(
                onClick = onBack,
                modifier = Modifier.align(Alignment.TopStart).padding(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.action_close),
                    tint = Color.White,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(callStateLabel(state.callState)),
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        doorLabel(state.door)?.let {
            Text(
                text = it,
                color = if (state.door?.isOpen == true || state.door?.alwaysOpen == true) Color(0xFFE0A03A) else Color(0xFF93A1B3),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        state.lastAlert?.let {
            Text(
                text = it,
                color = Color(0xFF93A1B3),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        state.message?.let {
            Text(it, color = Color(0xFFFFB4A8), modifier = Modifier.padding(horizontal = 16.dp))
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ActionButton(stringResource(R.string.call_answer), Icons.Filled.Call, Color(0xFF2FBF71), enabled = !state.busy, onClick = onAnswer, modifier = Modifier.weight(1f))
            ActionButton(
                label = stringResource(if (state.ringing) R.string.call_reject else R.string.call_hangup),
                icon = Icons.Filled.CallEnd,
                color = Color(0xFFE0574F),
                enabled = !state.busy,
                onClick = onHangup,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ActionButton(stringResource(R.string.call_open_door), Icons.Filled.LockOpen, Color(0xFFE0A03A), enabled = !state.busy, onClick = onOpenDoor, modifier = Modifier.weight(1f))
            ActionButton(
                label = stringResource(R.string.call_video),
                icon = Icons.Filled.Videocam,
                color = Color(0xFF3F8CFF),
                enabled = true,
                onClick = onBack,
                modifier = Modifier.weight(1f),
            )
        }
        state.door?.let { door ->
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ActionButton(
                    label = stringResource(if (door.alwaysOpen) R.string.call_resume else R.string.call_keep_open),
                    icon = Icons.Filled.Lock,
                    color = Color(0xFFB07BFF),
                    enabled = !state.busy,
                    onClick = if (door.alwaysOpen) onResume else onKeepOpen,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            IconButton(
                onClick = onToggleMic,
                modifier = Modifier
                    .size(64.dp)
                    .background(
                        if (state.microphone) Color(0xFF2FBF71) else Color(0xFF1B232D),
                        CircleShape,
                    ),
            ) {
                Icon(
                    imageVector = if (state.microphone) Icons.Filled.Mic else Icons.Filled.MicOff,
                    contentDescription = stringResource(R.string.call_microphone),
                    tint = Color.White,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(if (state.microphone) R.string.call_mic_on else R.string.call_mic_off),
            color = Color(0xFF93A1B3),
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun ActionButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(60.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color.copy(alpha = 0.18f), contentColor = color),
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(8.dp))
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}
