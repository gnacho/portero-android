package app.portero.ui

import android.app.KeyguardManager
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.portero.CallViewModel
import app.portero.PorteroApp
import app.portero.data.Capabilities
import app.portero.data.PorteroApi
import app.portero.media.CallAudio
import app.portero.service.CallService
import app.portero.service.Ringing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** go2rtc stream used when the server does not name one for the doorbell. */
const val DEFAULT_DOORBELL_STREAM = "hikvision-doorbell"

/**
 * The call screen wired to one door. Leaving it, by a button or by the back
 * gesture, silences this door, turns the microphone off and stops asking the
 * server. Other doors that ring keep ringing.
 */
@Composable
fun DoorbellCall(
    api: PorteroApi,
    door: Door,
    stream: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    allDoors: List<Door> = emptyList(),
    onAttend: (Door) -> Unit = {},
    /** Over the lock screen: close by itself when the call is over and nobody does. */
    closeUnattended: Boolean = false,
) {
    val context = LocalContext.current
    val server = door.server
    val caps = Capabilities.of(server)
    val app = context.applicationContext as PorteroApp
    val vm = remember(server) { CallViewModel(api, server, sleeps = caps.sleeps, clips = app.replyClips::clip, alerts = !caps.limited) }
    val replies by app.settings.quickReplies.collectAsStateWithLifecycle(initialValue = emptyList())
    // A door that sleeps starts on its last picture, not on live video, and a
    // token that may only open never gets further than that picture.
    val still by produceState<Snapshot?>(null, door.key, caps.sleeps, caps.limited) {
        val device = door.doorbell?.device
        if ((caps.sleeps || caps.limited) && device != null) {
            value = withContext(Dispatchers.IO) { loadSnapshot(api, server, device, context.cacheDir) }
        }
    }
    DisposableEffect(vm) {
        onDispose { vm.close() }
    }
    val state by vm.state.collectAsStateWithLifecycle()
    // Communication mode and routing while the microphone is open (#59).
    val audio = remember { CallAudio(context.applicationContext) }
    var speaker by rememberSaveable { mutableStateOf(true) }
    val headset by audio.headset.collectAsStateWithLifecycle()
    LaunchedEffect(state.microphone) { if (state.microphone) audio.start() else audio.stop() }
    LaunchedEffect(speaker) { audio.setSpeaker(speaker) }
    DisposableEffect(audio) {
        onDispose { audio.stop() }
    }
    val ring by Ringing.state.collectAsStateWithLifecycle()
    val simulated = door.key in ring.simulated
    // The service hears the ring before the first poll of this screen does.
    val ringing = state.ringing || door.key in ring.doors
    val others = allDoors.filter { it.key != door.key && it.key in ring.doors }

    val silence = { CallService.dismiss(context, server) }
    val close = {
        silence()
        onClose()
    }
    BackHandler(onBack = close)
    if (closeUnattended) {
        LaunchedEffect(vm) {
            val keyguard = context.getSystemService(KeyguardManager::class.java)
            // The live values: what the composition collected stops with the screen off.
            awaitUnattended(
                locked = { keyguard?.isKeyguardLocked == true },
                inUse = { callInUse(vm.state.value, door.key in Ringing.state.value.doors) },
            )
            close()
        }
    }

    CallScreen(
        title = door.title,
        badge = door.badge,
        url = server.liveUrl(stream.ifBlank { DEFAULT_DOORBELL_STREAM }),
        token = server.token,
        state = state,
        ringing = ringing,
        simulated = simulated,
        others = others,
        onAttend = onAttend,
        // A test ring has nobody at the door: answering or rejecting it only
        // shows that the phone rings, the doorbell is never touched.
        onAnswer = {
            silence()
            if (simulated) onClose() else vm.answer()
        },
        onReject = {
            if (!simulated && !caps.limited) vm.reject()
            close()
        },
        onHangup = {
            // Talking through the intercom without a call has nothing to hang up.
            if (state.callState == "onCall") vm.hangup()
            close()
        },
        onToggleMic = vm::toggleMic,
        onOpenDoor = vm::openDoor,
        onClose = close,
        canTalk = caps.canTalk,
        sleeps = caps.sleeps,
        still = still,
        onOpenWhenAwake = vm::openWhenAwake,
        speaker = speaker,
        headset = headset,
        onToggleSpeaker = { speaker = !speaker },
        // A reply plays through the talk channel, which a token that may only open is refused.
        replies = if (caps.limited) emptyList() else replies,
        onReply = { reply ->
            // Replying to a ring answers it: the tone stops as with the answer button.
            if (ringing) silence()
            vm.reply(reply, ringing)
        },
        limited = caps.limited,
        modifier = modifier,
    )
}
