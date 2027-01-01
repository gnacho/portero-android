package app.portero

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.portero.data.CallAction
import app.portero.data.HttpStatusException
import app.portero.data.PorteroApi
import app.portero.data.QuickReply
import app.portero.data.Server
import app.portero.media.MicStreamer
import app.portero.media.ReplyAudio
import app.portero.media.ReplyEvent
import app.portero.media.ReplyMachine
import app.portero.media.TtsUnavailableException
import app.portero.service.RetryPolicy
import app.portero.ui.CallUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import kotlin.coroutines.resume

/**
 * After the answer action succeeded, open the microphone unless one is already
 * on or a quick reply holds the channel. Opening it with the answer, while the
 * station still reports ringing, is refused as busy and the visitor never hears
 * the phone (#113).
 */
internal fun shouldOpenTalkAfterAnswer(microphone: Boolean, replyActive: Boolean): Boolean =
    !microphone && !replyActive

class CallViewModel(
    private val api: PorteroApi,
    private val server: Server,
    /** The door sleeps (Wi-Box): a refused open means asleep, not a busy channel. */
    private val sleeps: Boolean = false,
    /** The audio of a quick reply (#60), 8 kHz µ-law; null where replies are off. */
    private val clips: (suspend (QuickReply) -> ByteArray)? = null,
    /** Follow the station alerts; a token that may only open is refused them. */
    private val alerts: Boolean = true,
) : ViewModel() {

    private val _state = MutableStateFlow(CallUiState())
    val state: StateFlow<CallUiState> = _state.asStateFlow()

    private val mic = MicStreamer()
    private var talkCall: Call? = null

    @Volatile
    private var talkId = 0

    private var replyJob: Job? = null
    private var replyCall: Call? = null
    private var pollJob: Job? = null
    private var alertsJob: Job? = null
    private var wasActive = false

    init {
        poll()
        if (alerts) followAlerts()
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
                    if (wasActive && !event.active) {
                        cancelReply("call ended")
                        stopTalk("call ended")
                    }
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
    // The answer goes first and the microphone opens once it succeeded: while
    // the station still reports ringing it refuses the two-way audio channel
    // (deviceBusy, 409) and nobody retries, so the call stayed up without the
    // microphone (#113). Quick replies already use this order: answer, then
    // audio. Audio setup itself is local and immediate and never blocks the
    // action (the mistake fixed on the web in gnacho/portero#57 was the
    // reverse: chaining the action behind audio setup).
    fun answer() {
        if (_state.value.busy) return
        app.portero.data.ActivityLog.markAnswered(server.normalizedBase())
        action(
            CallAction.ANSWER,
            // A microphone that will not open is worth saying, but it is not a
            // failed answer: the call is up and the visitor can be heard.
            success = "Llamada contestada",
            // An answer that did not arrive leaves no channel to talk into.
            onFailure = { stopTalk("answer failed") },
            onSuccess = {
                if (shouldOpenTalkAfterAnswer(_state.value.microphone, _state.value.reply.active)) {
                    if (!startTalk()) _state.value = _state.value.copy(message = "Llamada contestada, sin micrófono")
                }
            },
        )
    }

    fun hangup() {
        cancelReply("hangup")
        stopTalk("hangup")
        action(CallAction.HANGUP)
    }

    fun reject() {
        cancelReply("reject")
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

    private fun action(
        action: CallAction,
        success: String? = null,
        onFailure: (Throwable) -> Unit = {},
        onSuccess: () -> Unit = {},
    ) {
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
            if (error == null) onSuccess()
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
        if (_state.value.reply.active) {
            _state.value = _state.value.copy(message = "Espera a que termine el mensaje")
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
        // The talk channel carries one sound at a time: a reply that is
        // playing keeps the microphone off, whoever asks for it.
        if (_state.value.reply.active) {
            android.util.Log.i(TAG, "microphone kept off: a quick reply is playing")
            return false
        }
        if (!mic.start()) return false
        _state.value = _state.value.copy(microphone = true)
        val id = ++talkId
        talkCall = api.startTalk(server, mic.body()) { error ->
            // The end of an earlier talk says nothing about the one on now.
            if (id != talkId) return@startTalk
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

    /**
     * Plays a quick reply at the door (#60). A ringing door is answered first,
     * without the microphone; an open microphone is closed, given the time the
     * doorbell needs to let the channel go, and opened again afterwards. The
     * microphone never goes out while the clip does.
     */
    fun reply(reply: QuickReply, ringing: Boolean) {
        val source = clips ?: return
        if (_state.value.reply.active) return
        onReply(ReplyEvent.Pick(reply.id))
        _state.value = _state.value.copy(message = null)
        replyJob = viewModelScope.launch {
            val clip = try {
                source(reply)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w(TAG, "quick reply ${reply.id}: no clip", e)
                onReply(ReplyEvent.Error(e.message ?: "clip"))
                _state.value = _state.value.copy(
                    message = if (e is TtsUnavailableException) {
                        "Este móvil no tiene voz sintética: graba el mensaje con tu voz en Ajustes"
                    } else {
                        "No se pudo preparar el mensaje"
                    },
                )
                return@launch
            }
            val hadMic = _state.value.microphone
            if (hadMic) {
                stopTalk("quick reply")
                delay(MIC_RELEASE_MS)
            }
            if (ringing) {
                val error = runCatching {
                    withContext(Dispatchers.IO) { api.action(server, CallAction.ANSWER) }
                }.exceptionOrNull()
                if (error != null) {
                    onReply(ReplyEvent.Error(error.message ?: "answer"))
                    _state.value = _state.value.copy(message = friendlyError(error))
                    return@launch
                }
                app.portero.data.ActivityLog.markAnswered(server.normalizedBase())
            }
            if (!_state.value.reply.active) return@launch
            onReply(ReplyEvent.Ready)
            val audio = ReplyAudio.withTail(clip)
            android.util.Log.i(
                TAG,
                "quick reply ${reply.id}: sending ${audio.size} bytes (${ReplyAudio.durationMs(audio)} ms), microphone off=${!mic.isRunning}",
            )
            val error = sendClip(audio)
            val event = ReplyMachine.outcome(error)
            android.util.Log.i(TAG, "quick reply ${reply.id}: $event")
            onReply(event)
            _state.value = _state.value.copy(
                message = when (event) {
                    ReplyEvent.Sent -> "Mensaje enviado"
                    ReplyEvent.Cancel -> "Mensaje cancelado"
                    else -> error?.let { if (it is HttpStatusException) friendlyError(it) else "Mensaje: ${friendlyError(it)}" }
                },
            )
            if (hadMic && (event == ReplyEvent.Sent || event is ReplyEvent.Error)) startTalk()
        }
    }

    private fun onReply(event: ReplyEvent) {
        _state.value = _state.value.copy(reply = ReplyMachine.next(_state.value.reply, event))
    }

    private suspend fun sendClip(audio: ByteArray): Throwable? = suspendCancellableCoroutine { cont ->
        val call = api.startTalk(server, clipBody(audio)) { error ->
            replyCall = null
            if (cont.isActive) cont.resume(error)
        }
        replyCall = call
        cont.invokeOnCancellation { call.cancel() }
    }

    private fun cancelReply(reason: String) {
        if (!_state.value.reply.active) return
        android.util.Log.i(TAG, "quick reply cancelled: $reason")
        replyJob?.cancel()
        replyJob = null
        replyCall?.cancel()
        replyCall = null
        onReply(ReplyEvent.Cancel)
    }

    private companion object {
        const val TAG = "CallViewModel"
        const val POLL_MS = 1_000L
        const val ALERT_RETRY_MS = 5_000L

        /** stopTalk gives the mic request 1.5 s to end before it cancels it. */
        const val MIC_RELEASE_MS = 1_600L

        // The backend paces the audio at the codec rate, so the whole clip can
        // be handed over at once; the request ends when the door has played it.
        fun clipBody(audio: ByteArray): RequestBody = object : RequestBody() {
            override fun contentType() = "audio/basic".toMediaType()

            override fun isOneShot(): Boolean = true

            override fun writeTo(sink: BufferedSink) {
                var offset = 0
                while (offset < audio.size) {
                    val n = minOf(CHUNK, audio.size - offset)
                    sink.write(audio, offset, n)
                    sink.flush()
                    offset += n
                }
            }
        }

        const val CHUNK = 1_600
    }

    /**
     * Ends what the call screen started: microphone, polling and alerts. The
     * screen holds this object with remember(), not through a ViewModelStore,
     * so nobody calls onCleared for it. The scope stays alive on purpose:
     * stopTalk needs it to give the audio request time to finish cleanly.
     */
    fun close() {
        cancelReply("screen closed")
        stopTalk("screen closed")
        pollJob?.cancel()
        alertsJob?.cancel()
    }

    override fun onCleared() {
        close()
        super.onCleared()
    }
}
