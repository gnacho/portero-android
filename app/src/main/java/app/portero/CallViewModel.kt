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
    /** The door sleeps (Wi-Box): a refused open means asleep, not a busy channel. */
    private val sleeps: Boolean = false,
) : ViewModel() {

    private val _state = MutableStateFlow(CallUiState())
    val state: StateFlow<CallUiState> = _state.asStateFlow()

    private val mic = MicStreamer()
    private var talkCall: Call? = null
    private var pollJob: Job? = null
    private var alertsJob: Job? = null
    private var wasActive = false

    init {
        poll()
        followAlerts()
    }

    // followAlerts shows the latest door or motion event while the screen is
    // open. It is best-effort: a server without /api/alerts closes the stream
    // and the retry waits five seconds, the rest of the screen is unaffected.
    private fun followAlerts() {
        alertsJob?.cancel()
        alertsJob = viewModelScope.launch {
            while (true) {
                val error = runCatching {
                    api.alerts(server).collect { alert ->
                        if (alert.heartbeat) return@collect
                        val line = buildString {
                            append(alert.label)
                            if (alert.clock.isNotBlank()) append(" · ").append(alert.clock)
                        }
                        _state.value = _state.value.copy(lastAlert = line)
                    }
                }.exceptionOrNull()
                if (error is HttpStatusException && (error.isAuthFailure || error.isThrottled)) return@launch
                delay(ALERT_RETRY_MS)
            }
        }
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
                    _state.value = _state.value.copy(
                        callState = event.call,
                        ringing = event.ringing,
                        door = event.door,
                        wibox = event.wibox,
                        // Awake again, or already waiting: the offer is moot.
                        asleep = _state.value.asleep && event.wibox?.awake != true && event.wibox?.opening != true,
                    )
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


    // Answering the door means talking to whoever is standing there, so it opens
    // the microphone with the call. Leaving that to a second button means the
    // visitor talks into a silent intercom while only this side knows the call
    // is up, and at the door nobody goes looking for a second button.
    //
    // Neither half waits for the other. startTalk is local and immediate: the
    // recorder opens or it does not, and the result only changes what the
    // screen says afterwards. Chaining the action behind audio setup was the
    // mistake made and fixed on the web in gnacho/portero#57.
    fun answer() {
        if (_state.value.busy) return
        val listening = _state.value.microphone || startTalk()
        app.portero.data.ActivityLog.markAnswered(server.normalizedBase())
        action(
            CallAction.ANSWER,
            // A microphone that will not open is worth saying, but it is not a
            // failed answer: the call is up and the visitor can be heard.
            success = if (listening) "Llamada contestada" else "Llamada contestada, sin micrófono",
            // An answer that did not arrive leaves no channel to talk into.
            onFailure = { stopTalk("answer failed") },
        )
    }

    fun hangup() {
        stopTalk("hangup")
        action(CallAction.HANGUP)
    }

    fun reject() {
        stopTalk("reject")
        action(CallAction.REJECT)
    }

    fun openDoor() = action(CallAction.OPEN, onFailure = { error ->
        if (sleeps && (error as? HttpStatusException)?.code == 409) {
            _state.value = _state.value.copy(asleep = true)
        }
    })

    /** Wi-Box: leave the open requested; the server opens when the doorbell wakes. */
    fun openWhenAwake() = action(CallAction.OPEN_WHEN_AWAKE, success = "Se abrirá en cuanto despierte")

    fun keepOpenDoor() = action(CallAction.ALWAYS_OPEN, success = "Puerta abierta hasta reanudar")

    fun resumeDoor() = action(CallAction.RESUME, success = "Puerta en control normal")

    fun closeDoor() = action(CallAction.CLOSE)

    private fun action(action: CallAction, success: String? = null, onFailure: (Throwable) -> Unit = {}) {
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, message = null)
        viewModelScope.launch {
            val error = runCatching {
                withContext(Dispatchers.IO) { api.action(server, action) }
            }.exceptionOrNull()
            if (error != null) onFailure(error)
            if (error == null && action == CallAction.OPEN_WHEN_AWAKE) _state.value = _state.value.copy(asleep = false)
            _state.value = _state.value.copy(
                busy = false,
                message = when {
                    error != null -> friendlyError(error)
                    success != null -> success
                    action == CallAction.OPEN -> "Puerta abierta"
                    action == CallAction.CLOSE -> "Puerta cerrada"
                    action == CallAction.ALWAYS_OPEN -> "Puerta abierta hasta reanudar"
                    action == CallAction.RESUME -> "Puerta en control normal"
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
            sleeps && status?.code == 409 -> "El portero está dormido"
            sleeps && status?.code == 429 -> "Se acaba de abrir: espera unos segundos"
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
        if (!startTalk()) {
            _state.value = _state.value.copy(message = "No se pudo abrir el micrófono")
            return
        }
        _state.value = _state.value.copy(message = "Hablando…")
    }

    // startTalk opens the recorder and streams it to the intercom. It says
    // whether the microphone is on and nothing else: the wording belongs to
    // whoever asked, because pressing the mic button and answering a call are
    // not the same piece of news.
    private fun startTalk(): Boolean {
        if (!mic.start()) return false
        _state.value = _state.value.copy(microphone = true)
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
        return true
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
        const val ALERT_RETRY_MS = 5_000L
    }

    /**
     * Ends what the call screen started: microphone, polling and alerts. The
     * screen holds this object with remember(), not through a ViewModelStore,
     * so nobody calls onCleared for it. The scope stays alive on purpose:
     * stopTalk needs it to give the audio request time to finish cleanly.
     */
    fun close() {
        stopTalk("screen closed")
        pollJob?.cancel()
        alertsJob?.cancel()
    }

    override fun onCleared() {
        close()
        super.onCleared()
    }
}
