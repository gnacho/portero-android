package app.portero.ui

import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.delay
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import app.portero.data.Device
import app.portero.data.PorteroApi
import app.portero.data.Server
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.res.stringResource
import app.portero.R

/** Live view of a plain camera: HLS when the device has a stream, snapshot otherwise. */
@Composable
fun CameraScreen(
    api: PorteroApi,
    server: Server,
    device: Device,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = Color.White)
            }
            Text(device.name, color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
        if (device.stream.isNotBlank()) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                ZoomableBox(Modifier.fillMaxSize()) {
                    PlayerSurface(url = server.liveUrl(device.stream), token = server.token)
                }
                RecordControl(server.liveUrl(device.stream), server.token, Modifier.align(Alignment.TopStart))
            }
        } else {
            val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null) {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching { api.snapshot(server, device.id) }.getOrNull()
                }
                value = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            }
            val image = bitmap
            Box(
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                if (image != null) {
                    ZoomableBox(Modifier.fillMaxSize()) {
                        Image(
                            bitmap = image.asImageBitmap(),
                            contentDescription = device.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    Text(stringResource(R.string.camera_no_image), color = Color(0xFF93A1B3))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.camera_zoom_hint),
            color = Color(0xFF93A1B3),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Arrangement.spacedBy(8.dp)
    }
}

/** Buffering longer than this counts as stuck: go2rtc drops the session after 5 s idle. */
private const val STALL_MS = 8_000L
private const val RETRY_MS = 2_000L

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun PlayerSurface(
    url: String,
    token: String,
    modifier: Modifier = Modifier,
    communication: Boolean = false,
    muted: Boolean = false,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // attempt bumps on every retry; each one asks go2rtc for a new HLS session.
    var attempt by remember(url, token) { mutableIntStateOf(0) }
    var failed by remember(url, token) { mutableStateOf(false) }
    var buffering by remember(url, token) { mutableStateOf(true) }
    val player = remember(url, token) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(500, 3000, 300, 300)
            .build()
        ExoPlayer.Builder(context).setLoadControl(loadControl).build().apply {
            playWhenReady = true
            // Silent until told otherwise: the stream carries the doorbell's
            // microphone, and a player that starts audible is heard before
            // anybody answered (#106).
            volume = if (muted) 0f else 1f
        }
    }
    // Never audible while the app is not in front: leaving the screen or
    // turning it off must not keep the street sounding in the room.
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val inFront = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(player, muted, inFront) {
        player.volume = if (muted || !inFront) 0f else 1f
    }
    // While the user talks, the door's voice plays as call audio: the echo canceller
    // only knows what to remove from the microphone when it hears it there (#59).
    LaunchedEffect(player, communication) {
        val attributes = if (communication) {
            AudioAttributes.Builder()
                .setUsage(C.USAGE_VOICE_COMMUNICATION)
                .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                .build()
        } else {
            AudioAttributes.DEFAULT
        }
        player.setAudioAttributes(attributes, false)
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Log.w("PlayerSurface", "live video failed, retrying", error)
                failed = true
            }

            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(player, attempt) {
        failed = false
        buffering = true
        val dataSource = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(mapOf("Authorization" to "Bearer $token"))
            .setAllowCrossProtocolRedirects(true)
        // Endless fragmented MP4: no live window, so nothing to fall behind.
        val source = ProgressiveMediaSource.Factory(dataSource)
            .createMediaSource(MediaItem.Builder().setUri(url).setMimeType(MimeTypes.VIDEO_MP4).build())
        player.setMediaSource(source)
        player.prepare()
    }
    // Retry after an error, or when buffering never ends (a stalled player stops
    // fetching segments and go2rtc closes the session).
    LaunchedEffect(failed, buffering, attempt) {
        if (failed) {
            // Back off a little when it keeps failing: 2, 4, 6, 8 and then 10 s.
            delay(RETRY_MS * minOf(attempt + 1, 5))
            attempt++
        } else if (buffering) {
            delay(STALL_MS)
            Log.w("PlayerSurface", "live video stalled, retrying")
            attempt++
        }
    }
    Box(modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (attempt > 0 && (failed || buffering)) {
            Text(
                stringResource(R.string.video_retrying),
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}
