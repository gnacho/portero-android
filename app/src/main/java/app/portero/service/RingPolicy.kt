package app.portero.service

import app.portero.data.CallEvent

/**
 * Decides what an incoming event means for the ringtone. Pure logic so it can
 * be tested without an Android runtime.
 */
object RingPolicy {

    enum class Decision { START, STOP, IGNORE }

    /**
     * @param event the state just received
     * @param from the server that sent it, normalised
     * @param ringingFrom the server the phone is currently ringing for, if any
     */
    fun decide(event: CallEvent, from: String, ringingFrom: String?): Decision = when {
        event.ringing -> if (from == ringingFrom) Decision.IGNORE else Decision.START
        // Anything that is not ringing ends the ringtone, including onCall:
        // the call may have been answered from the web UI or the indoor monitor.
        from == ringingFrom -> Decision.STOP
        else -> Decision.IGNORE
    }
}
