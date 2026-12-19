package app.portero.service

import app.portero.data.HttpStatusException

/**
 * What to do after the event stream fails.
 *
 * Kept apart from the service, like [RingPolicy], because the rule is the part
 * worth testing and the service around it needs a device to run.
 *
 * The loop used to reconnect every two seconds whatever had happened. Since the
 * backend started rate limiting failed logins, a phone with a rejected token
 * earned ten failures in twenty seconds, a fifteen minute block on its whole
 * address, and then another one as soon as that lapsed.
 */
object RetryPolicy {

    const val MIN_MS = 2_000L
    const val MAX_MS = 60_000L

    /**
     * Ceiling on a server-supplied delay. A block is fifteen minutes and
     * `Retry-After` reports what is left of it, but the number comes from
     * outside, so this is how far it is believed: the phone always comes back on
     * its own.
     */
    const val BLOCK_MAX_MS = 16 * 60 * 1_000L

    sealed interface Decision {
        /** Nothing will change by asking again. The user has to be told. */
        data object GiveUp : Decision

        /** Reconnect after [waitMs], with [nextBackoff] ready for the time after. */
        data class Wait(val waitMs: Long, val nextBackoff: Long) : Decision
    }

    /**
     * @param error what the stream failed with
     * @param backoff the delay this failure is entitled to, from the previous call
     */
    fun decide(error: Throwable?, backoff: Long): Decision {
        val status = error as? HttpStatusException
        return when {
            // A rejected token does not fix itself, and retrying is what turns
            // one bad credential into a blocked address.
            status?.isAuthFailure == true -> Decision.GiveUp

            // Already blocked or throttled: the server said how long, so waiting
            // it out beats spending the time earning more of it.
            status?.isThrottled == true -> Decision.Wait(
                waitMs = (status.retryAfterSeconds?.times(1_000) ?: MAX_MS)
                    .coerceIn(MIN_MS, BLOCK_MAX_MS),
                nextBackoff = MIN_MS,
            )

            // Anything else is the network, the tunnel or a restart: back off,
            // capped so a doorbell that comes back is picked up promptly.
            else -> Decision.Wait(
                waitMs = backoff.coerceIn(MIN_MS, MAX_MS),
                nextBackoff = (backoff * 2).coerceIn(MIN_MS, MAX_MS),
            )
        }
    }
}
