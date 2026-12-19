package app.portero

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.portero.data.CallAction
import app.portero.data.HttpStatusException
import app.portero.data.PorteroApi
import app.portero.data.Server
import app.portero.media.MicStreamer
import app.portero.service.RetryPolicy
import app.portero.ui.CallUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call

class CallViewModel(
    private val api: PorteroApi,
    private val server: Server,
) : ViewModel() {

    private val _state = MutableStateFlow(CallUiState())
    val state: StateFlow<CallUiState> = _state.asStateFlow()

    private val mic = MicStreamer()
    private var talkCall: Call? = null
    private var pollJob: Job? = null
    private var wasActive = false

    init {
        poll()
    }

    private fun poll() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            var backoff = RetryPolicy.MIN_MS
            while (true) {
                // The cadence while things work is a second, which is what makes
                // the screen feel live. RetryPolicy.MIN_MS is the floor for
                // retries after a failure and is deliberately slower.
                var wait = POLL_MS
                val result = runCatching { withContext(Dispatchers.IO) { api.state(server) } }
                result.onSuccess { event ->
                    backoff = RetryPolicy.MIN_MS
                    _state.value = _state.value.copy(callState = event.call, ringing = event.ringing)
                    // Only end the microphone when a call that was active finishes.
                    // Talking while idle is allowed: it is the intercom.
                    if (wasActive && !event.active) stopTalk("call ended")
                    wasActive = event.active
                }.onFailure { error ->
                    // Asking once a second regardless of the answer is what
                    // turns a token that stopped working into a lockout: ten
                    // refusals is ten seconds, and the server blocks the whole
                    // address for fifteen minutes. The screen is open exactly
                    // when somebody is at the door.
                    when (val decision = RetryPolicy.decide(error, backoff)) {
                        // Nothing restarts this, and nothing needs to: the
                        // screen holds the view model with remember(server),
                        // and Server carries the token, so correcting it in
                        // settings builds a new one that polls from scratch.
                        RetryPolicy.Decision.GiveUp -> {
                            _state.value = _state.value.copy(
                                callState = "sin conexión",
                                message = friendlyError(error),
                            )
                            return@launch
                        }
                        is RetryPolicy.Decision.Wait -> {
                            wait = decision.waitMs
                            backoff = decision.nextBackoff
                            _state.value = _state.value.copy(
                                callState = "sin conexión",
                                message = if (error is HttpStatusException) {
                                    friendlyError(error)
                                } else {
                                    _state.value.message
                                },
                            )
                        }
                    }
                }
                delay(wait)
            }
        }
    }


    fun answer() = action(CallAction.ANSWER)

    fun hangup() {
        stopTalk("hangup")
        action(CallAction.HANGUP)
    }

    fun reject() {
        stopTalk("reject")
        action(CallAction.REJECT)
    }

    fun openDoor() = action(CallAction.OPEN)

    private fun action(action: CallAction) {
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, message = null)
        viewModelScope.launch {
            val error = runCatching {
                withContext(Dispatchers.IO) { api.action(server, action) }
            }.exceptionOrNull()
            _state.value = _state.value.copy(
                busy = false,
                message = when {
                    error != null -> friendlyError(error)
                    action == CallAction.OPEN -> "Puerta abierta"
                    action == CallAction.HANGUP -> "Llamada colgada"
                    action == CallAction.REJECT -> "Llamada rechazada"
                    else -> "Llamada contestada"
                },
            )
        }
    }

    private fun friendlyError(error: Throwable): String {
        val text = error.message.orEmpty()
        val status = error as? HttpStatusException
        return when {
            // The server distinguishes these on purpose, and a bare number
            // explains nothing: 409 is somebody else on the intercom, which is
            // a wait, and 401 is a settings problem, which is not.
            status?.isChannelBusy == true -> "Ya hay alguien hablando por el portero"
            status?.isAuthFailure == true -> "El servidor ha rechazado el token: revísalo en los ajustes"
            status?.isThrottled == true -> "El servidor ha bloqueado este teléfono un rato por intentos fallidos"
            text.contains("not verified") || text.contains("certificate") ->
                "Certificado no válido: el dominio apunta a otro servidor (DNS)"
            text.contains("Unable to resolve host") ->
                "No se pudo resolver el servidor"
            text.contains("Failed to connect") || text.contains("timeout") ->
                "No se pudo conectar con el servidor"
            text.isBlank() -> error::class.simpleName ?: "Error"
            else -> text.lineSequence().first().take(140)
        }
    }

    fun toggleMic() {
        if (_state.value.microphone) {
            stopTalk("user toggled off")
            return
        }
        if (!mic.start()) {
            _state.value = _state.value.copy(message = "No se pudo abrir el micrófono")
            return
        }
        _state.value = _state.value.copy(microphone = true, message = "Hablando…")
        talkCall = api.startTalk(server, mic.body()) { error ->
            mic.stop()
            talkCall = null
            _state.value = _state.value.copy(
                microphone = false,
                message = when {
                    error == null -> null
                    error.message == "Canceled" -> "Audio: cancelado"
                    // Already a sentence about the intercom: prefixing it with
                    // "Audio:" would read like a fault report.
                    error is HttpStatusException -> friendlyError(error)
                    else -> "Audio: ${friendlyError(error)}"
                },
            )
        }
    }

    private fun stopTalk(reason: String = "unknown") {
        android.util.Log.i("CallViewModel", "stopTalk: $reason")
        val call = talkCall
        talkCall = null
        // Stopping the recorder appends the end marker, so the request body
        // finishes by itself and the server closes the doorbell channel
        // cleanly. Cancel only as a fallback if the request does not end.
        mic.stop()
        if (call != null) {
            viewModelScope.launch {
                delay(1_500)
                call.cancel()
            }
        }
        if (_state.value.microphone) {
            _state.value = _state.value.copy(microphone = false)
        }
    }

    private companion object {
        const val POLL_MS = 1_000L
    }

    override fun onCleared() {
        android.util.Log.i("CallViewModel", "onCleared")
        stopTalk("viewmodel cleared")
        pollJob?.cancel()
        super.onCleared()
    }
}
