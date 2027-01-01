package app.portero.ui

import kotlinx.coroutines.delay

/** How long a finished call may stay over the lock screen. */
const val UNATTENDED_MS = 30_000L

private const val CHECK_MS = 1_000L

/** Whether somebody may still be using the call: it rings, talks or waits for the door. */
fun callInUse(state: CallUiState, ringing: Boolean): Boolean =
    ringing || state.ringing || state.callState == "onCall" || state.microphone ||
        state.reply.active || state.busy || state.wibox?.opening == true

/** Returns once the phone has been locked with the call out of use for [UNATTENDED_MS] in a row. */
suspend fun awaitUnattended(locked: () -> Boolean, inUse: () -> Boolean) {
    var idle = 0L
    while (idle < UNATTENDED_MS) {
        delay(CHECK_MS)
        idle = if (locked() && !inUse()) idle + CHECK_MS else 0
    }
}
