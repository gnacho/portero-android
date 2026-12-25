package app.portero.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.portero.CallViewModel
import app.portero.data.PorteroApi
import app.portero.data.Server

/** go2rtc stream used when the server does not name one for the doorbell. */
const val DEFAULT_DOORBELL_STREAM = "hikvision-doorbell"

/**
 * The call screen wired to one server. Leaving it, by the button or by the
 * back gesture, turns the microphone off and stops asking the server.
 */
@Composable
fun DoorbellCall(
    api: PorteroApi,
    server: Server,
    stream: String,
    onDismissRing: () -> Unit,
    onClose: () -> Unit,
) {
    val vm = remember(server) { CallViewModel(api, server) }
    DisposableEffect(vm) {
        onDispose { vm.close() }
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val close = {
        onDismissRing()
        onClose()
    }
    BackHandler(onBack = close)

    // The tone keeps playing while the call screen waits, like a phone call.
    // It stops when the user answers or rejects, or when the state stops being
    // ringing. #12
    CallScreen(
        url = server.hlsUrl(stream.ifBlank { DEFAULT_DOORBELL_STREAM }),
        token = server.token,
        state = state,
        onAnswer = { onDismissRing(); vm.answer() },
        onHangup = { onDismissRing(); vm.hangup() },
        onBack = close,
        onOpenDoor = vm::openDoor,
        onToggleMic = vm::toggleMic,
        onKeepOpen = vm::keepOpenDoor,
        onResume = vm::resumeDoor,
    )
}
