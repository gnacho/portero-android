package app.portero.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.portero.R
import app.portero.media.ClipRecorder
import app.portero.media.ClipState
import kotlinx.coroutines.delay

/**
 * Record button over a live view (#87): tap to record the stream with its audio, tap
 * again to stop. Leaving the screen stops and keeps what was recorded.
 */
@Composable
fun RecordControl(url: String, token: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recorder = remember(url, token) { ClipRecorder(context.applicationContext, scope) }
    DisposableEffect(recorder) {
        onDispose { recorder.stop() }
    }
    val state by recorder.state.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val savedText = (state as? ClipState.Saved)?.let { stringResource(R.string.record_saved, it.name) }
    val failedText = stringResource(R.string.record_failed)
    LaunchedEffect(state) {
        when (val s = state) {
            is ClipState.Recording -> while (true) {
                now = System.currentTimeMillis()
                delay(500)
            }
            is ClipState.Saved -> {
                Toast.makeText(context, savedText ?: s.name, Toast.LENGTH_LONG).show()
                recorder.acknowledge()
            }
            ClipState.Failed -> {
                Toast.makeText(context, failedText, Toast.LENGTH_LONG).show()
                recorder.acknowledge()
            }
            ClipState.Idle -> Unit
        }
    }
    val recording = state as? ClipState.Recording
    val label = if (recording != null) {
        stringResource(R.string.record_stop, ClipRecorder.elapsed(now - recording.startedAtMillis))
    } else {
        stringResource(R.string.record_start)
    }
    Row(
        modifier = modifier
            .padding(6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0x99000000))
            .clickable { if (recording != null) recorder.stop() else recorder.start(url, token) }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (recording != null) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFFE53935)))
        } else {
            Icon(Icons.Filled.FiberManualRecord, contentDescription = null, tint = Color(0xFFE53935), modifier = Modifier.size(14.dp))
        }
        Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
}
